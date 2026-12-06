package com.recthor.torchplayer.playback.timeshift

import android.util.Log
import com.recthor.torchplayer.BuildConfig
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient

data class TimeshiftChannelIdentity(
    val profileId: Long,
    val channelId: String,
)

data class LocalTimeshiftSessionRequest(
    val identity: TimeshiftChannelIdentity,
    val upstream: TimeshiftUpstreamRequest,
)

sealed interface LocalTimeshiftSessionState {
    data object Idle : LocalTimeshiftSessionState
    data object Preparing : LocalTimeshiftSessionState
    data object Buffering : LocalTimeshiftSessionState
    data class Ready(
        val endpoint: String,
        val isSeekWindowReady: Boolean = false,
    ) : LocalTimeshiftSessionState
    data class Failed(
        val error: LocalTimeshiftSessionError,
        val diagnostic: LocalTimeshiftFailureDiagnostic = LocalTimeshiftFailureDiagnostic.unknown(),
    ) : LocalTimeshiftSessionState
    data object Stopping : LocalTimeshiftSessionState
    data object Released : LocalTimeshiftSessionState
}

internal fun isInitialLocalPlaybackReady(playableSegmentCount: Int): Boolean =
    playableSegmentCount >= MINIMUM_INITIAL_PLAYABLE_SEGMENTS

internal fun isLocalSeekWindowReady(playableSegmentCount: Int): Boolean =
    playableSegmentCount >= MINIMUM_SEEKABLE_SEGMENTS

enum class LocalTimeshiftSessionError {
    LOW_STORAGE,
    STORAGE,
    INGEST,
    NATIVE_REMUX,
    LOOPBACK_SERVER,
    INTERNAL,
}

/** Contains only bounded, credential-safe values suitable for debug diagnostics. */
enum class LocalTimeshiftFailureStage {
    UPSTREAM_OPEN,
    UPSTREAM_READ,
    PIPE_WRITE,
    NATIVE_INPUT,
    NATIVE_DEMUX,
    NATIVE_REMUX,
    SEGMENT_OUTPUT,
    PLAYLIST_OUTPUT,
    INITIAL_SEGMENTS_TIMEOUT,
    LOW_STORAGE,
    LOOPBACK_START,
    CANCELLED,
    UNKNOWN,
}

data class LocalTimeshiftFailureDiagnostic(
    val stage: LocalTimeshiftFailureStage,
    val safeCode: String? = null,
    val segmentCount: Int = 0,
    val playlistExists: Boolean = false,
    val bytesReceived: Long = 0L,
    val elapsedMs: Long = 0L,
    val nativeStep: NativeTimeshiftStep = NativeTimeshiftStep.NONE,
    val avErrorCode: Int? = null,
    val inputStreamCount: Int = 0,
    val videoStreamCount: Int = 0,
    val audioStreamCount: Int = 0,
    val mappedStreamCount: Int = 0,
    val inputFormatDetected: Boolean = false,
    val firstPacketSeen: Boolean = false,
    val firstKeyframeSeen: Boolean = false,
    val packetsRead: Long = 0L,
    val packetsWritten: Long = 0L,
    val videoCodecId: Int = 0,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val audioCodecId: Int = 0,
    val audioSampleRate: Int = 0,
    val timestampAdjustmentCount: Long = 0L,
) {
    fun safeLogLine(): String =
        "stage=$stage errorCode=${safeCode ?: "NONE"} segments=$segmentCount " +
            "playlistExists=$playlistExists bytesReceived=$bytesReceived elapsedMs=$elapsedMs " +
            "nativeStep=$nativeStep avErrorCode=${avErrorCode ?: 0} " +
            "inputStreamCount=$inputStreamCount videoStreamCount=$videoStreamCount " +
            "audioStreamCount=$audioStreamCount mappedStreamCount=$mappedStreamCount " +
            "inputFormatDetected=$inputFormatDetected firstPacketSeen=$firstPacketSeen " +
            "firstKeyframeSeen=$firstKeyframeSeen packetsRead=$packetsRead packetsWritten=$packetsWritten " +
            "videoCodecId=$videoCodecId videoWidth=$videoWidth videoHeight=$videoHeight " +
            "audioCodecId=$audioCodecId audioSampleRate=$audioSampleRate " +
            "timestampAdjustments=$timestampAdjustmentCount"

    companion object {
        fun unknown(): LocalTimeshiftFailureDiagnostic = LocalTimeshiftFailureDiagnostic(
            stage = LocalTimeshiftFailureStage.UNKNOWN,
        )
    }
}

class LocalTimeshiftSession(
    val sessionId: String,
    val identity: TimeshiftChannelIdentity,
    timeshiftRoot: File,
    private val ingestor: LocalTimeshiftIngestor,
    private val segmenter: TimeshiftSegmenter = NativeTimeshiftSegmenter(),
    private val rollingPolicy: RollingBufferPolicy = RollingBufferPolicy(),
    private val lowStoragePolicy: LowStoragePolicy = LowStoragePolicy(),
    private val storageSpaceProvider: StorageSpaceProvider = FileStorageSpaceProvider,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val monitorIntervalMs: Long = 1_000L,
    private val storageCheckIntervalMs: Long = 10_000L,
    private val heartbeatIntervalMs: Long = 30_000L,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val shutdownMutex = Mutex()
    private val started = AtomicBoolean(false)
    private val shutdown = AtomicBoolean(false)
    private val bridge = BoundedTimeshiftStreamBridge()
    private val store = RollingTimeshiftStore(
        sessionDirectory = File(timeshiftRoot, sessionId),
        sessionId = sessionId,
        rollingPolicy = rollingPolicy,
    )
    private val server = LoopbackHlsServer(store, sessionId, dispatcher)
    private val mutableState = MutableStateFlow<LocalTimeshiftSessionState>(LocalTimeshiftSessionState.Idle)
    val state: StateFlow<LocalTimeshiftSessionState> = mutableState.asStateFlow()
    val sessionDirectory: File get() = store.sessionDirectory
    val loopbackEndpoint: String? get() = server.endpoint
    val upstreamConnectionAttempts: Int get() = ingestor.connectionAttempts
    private var monitorJob: Job? = null
    private var startedAtElapsedMs: Long = 0L

    fun start(upstream: TimeshiftUpstreamRequest): Boolean {
        if (!started.compareAndSet(false, true)) return false
        startedAtElapsedMs = elapsedRealtimeMs()
        mutableState.value = LocalTimeshiftSessionState.Preparing
        if (!store.prepare()) {
            publishFailure(
                error = LocalTimeshiftSessionError.STORAGE,
                stage = LocalTimeshiftFailureStage.SEGMENT_OUTPUT,
                safeCode = "STORE_PREPARE",
            )
            return false
        }
        val availability = storageSpaceProvider.snapshot(store.sessionDirectory)
            .let(lowStoragePolicy::evaluate)
        if (availability is TimeshiftStorageAvailability.Unavailable) {
            val error = if (availability.error == TimeshiftStorageError.LOW_STORAGE) {
                    LocalTimeshiftSessionError.LOW_STORAGE
                } else {
                    LocalTimeshiftSessionError.STORAGE
                }
            publishFailure(
                error = error,
                stage = if (error == LocalTimeshiftSessionError.LOW_STORAGE) {
                    LocalTimeshiftFailureStage.LOW_STORAGE
                } else {
                    LocalTimeshiftFailureStage.SEGMENT_OUTPUT
                },
                safeCode = availability.error.name,
            )
            store.deleteSessionDirectory()
            return false
        }
        val endpoint = server.start()
        if (endpoint == null || server.boundAddress?.isLoopbackAddress != true) {
            publishFailure(
                error = LocalTimeshiftSessionError.LOOPBACK_SERVER,
                stage = LocalTimeshiftFailureStage.LOOPBACK_START,
                safeCode = "BIND_FAILED",
            )
            store.deleteSessionDirectory()
            return false
        }
        val segmentDurationSeconds = DEFAULT_SEGMENT_DURATION_SECONDS
        val playlistSegmentCount = (
            rollingPolicy.maxDurationMs / (segmentDurationSeconds * 1_000L) + PLAYLIST_SAFETY_SEGMENTS
        ).coerceIn(2L, 10_000L).toInt()
        val nativeStarted = segmenter.start(
            TimeshiftSegmenterRequest(
                input = TimeshiftSegmenterInput.BoundedStream(bridge.input),
                outputDirectory = store.sessionDirectory,
                segmentDurationSeconds = segmentDurationSeconds,
                playlistSegmentCount = playlistSegmentCount,
            ),
        )
        if (!nativeStarted) {
            val failure = segmenter.state.value as? TimeshiftSegmenterState.Failed
            publishFailure(
                error = LocalTimeshiftSessionError.INTERNAL,
                stage = failure?.error?.toFailureStage() ?: LocalTimeshiftFailureStage.NATIVE_INPUT,
                safeCode = failure?.safeCode() ?: "START_REJECTED",
                nativeDiagnostic = failure?.diagnostic,
            )
            scope.launch { shutdownResources(deleteFiles = true) }
            return false
        }
        if (!ingestor.start(upstream, bridge.output)) {
            publishFailure(
                error = LocalTimeshiftSessionError.INTERNAL,
                stage = LocalTimeshiftFailureStage.UPSTREAM_OPEN,
                safeCode = "INGEST_START_REJECTED",
            )
            scope.launch { shutdownResources(deleteFiles = true) }
            return false
        }
        mutableState.value = LocalTimeshiftSessionState.Buffering
        monitorJob = scope.launch { monitor(endpoint) }
        return true
    }

    suspend fun stop() {
        if (mutableState.value == LocalTimeshiftSessionState.Released) return
        mutableState.value = LocalTimeshiftSessionState.Stopping
        shutdownResources(deleteFiles = true)
        mutableState.value = LocalTimeshiftSessionState.Released
        scope.cancel()
    }

    suspend fun release() = stop()

    private suspend fun monitor(endpoint: String) {
        var lastStorageCheckMs = 0L
        var lastHeartbeatMs = 0L
        while (currentCoroutineContext().isActive && !shutdown.get()) {
            val nowMs = System.currentTimeMillis()
            store.refreshAndEvict(nowMs)
            val playableSegmentCount = store.playableSegmentCount()
            when (val currentState = mutableState.value) {
                LocalTimeshiftSessionState.Buffering -> {
                    if (isInitialLocalPlaybackReady(playableSegmentCount)) {
                        mutableState.value = LocalTimeshiftSessionState.Ready(
                            endpoint = endpoint,
                            isSeekWindowReady = isLocalSeekWindowReady(playableSegmentCount),
                        )
                    }
                }
                is LocalTimeshiftSessionState.Ready -> {
                    if (!currentState.isSeekWindowReady && isLocalSeekWindowReady(playableSegmentCount)) {
                        mutableState.value = currentState.copy(isSeekWindowReady = true)
                    }
                }
                else -> Unit
            }
            if (nowMs - lastHeartbeatMs >= heartbeatIntervalMs) {
                store.heartbeat(nowMs)
                lastHeartbeatMs = nowMs
            }
            if (nowMs - lastStorageCheckMs >= storageCheckIntervalMs) {
                val availability = storageSpaceProvider.snapshot(store.sessionDirectory)
                    .let(lowStoragePolicy::evaluate)
                if (availability is TimeshiftStorageAvailability.Unavailable) {
                    fail(
                        error = LocalTimeshiftSessionError.LOW_STORAGE,
                        stage = LocalTimeshiftFailureStage.LOW_STORAGE,
                        safeCode = availability.error.name,
                    )
                    return
                }
                lastStorageCheckMs = nowMs
            }
            when (val ingestState = ingestor.state.value) {
                is TimeshiftIngestState.Failed -> {
                    if (mutableState.value !is LocalTimeshiftSessionState.Ready ||
                        !store.hasPlayablePlaylist()
                    ) {
                        fail(
                            error = LocalTimeshiftSessionError.INGEST,
                            stage = ingestState.stage,
                            safeCode = ingestState.safeCode ?: ingestState.error.name,
                        )
                    }
                    return
                }
                else -> Unit
            }
            when (val segmenterState = segmenter.state.value) {
                is TimeshiftSegmenterState.Failed -> {
                    fail(
                        error = LocalTimeshiftSessionError.NATIVE_REMUX,
                        stage = segmenterState.error.toFailureStage(),
                        safeCode = segmenterState.safeCode(),
                        nativeDiagnostic = segmenterState.diagnostic,
                    )
                    return
                }
                is TimeshiftSegmenterState.Completed -> {
                    if (!store.hasPlayablePlaylist()) {
                        fail(
                            error = LocalTimeshiftSessionError.NATIVE_REMUX,
                            stage = LocalTimeshiftFailureStage.PLAYLIST_OUTPUT,
                            safeCode = "NO_PLAYABLE_PLAYLIST",
                            nativeDiagnostic = segmenterState.diagnostic,
                        )
                    }
                    return
                }
                else -> Unit
            }
            delay(monitorIntervalMs)
        }
    }

    private fun fail(
        error: LocalTimeshiftSessionError,
        stage: LocalTimeshiftFailureStage,
        safeCode: String? = null,
        nativeDiagnostic: NativeTimeshiftDiagnostic? = null,
    ) {
        if (shutdown.get()) return
        publishFailure(error, stage, safeCode, nativeDiagnostic)
        scope.launch { shutdownResources(deleteFiles = true) }
    }

    private fun publishFailure(
        error: LocalTimeshiftSessionError,
        stage: LocalTimeshiftFailureStage,
        safeCode: String? = null,
        nativeDiagnostic: NativeTimeshiftDiagnostic? = null,
    ) {
        val native = nativeDiagnostic ?: NativeTimeshiftDiagnostic()
        val diagnostic = LocalTimeshiftFailureDiagnostic(
            stage = stage,
            safeCode = safeCode,
            segmentCount = store.playableSegmentCount(),
            playlistExists = store.playlistFile.isFile,
            bytesReceived = ingestor.bytesReceived,
            elapsedMs = (elapsedRealtimeMs() - startedAtElapsedMs).coerceAtLeast(0L),
            nativeStep = native.step,
            avErrorCode = native.avErrorCode,
            inputStreamCount = native.inputStreamCount,
            videoStreamCount = native.videoStreamCount,
            audioStreamCount = native.audioStreamCount,
            mappedStreamCount = native.mappedStreamCount,
            inputFormatDetected = native.inputFormatDetected,
            firstPacketSeen = native.firstPacketSeen,
            firstKeyframeSeen = native.firstKeyframeSeen,
            packetsRead = native.packetsRead,
            packetsWritten = native.packetsWritten,
            videoCodecId = native.videoCodecId,
            videoWidth = native.videoWidth,
            videoHeight = native.videoHeight,
            audioCodecId = native.audioCodecId,
            audioSampleRate = native.audioSampleRate,
            timestampAdjustmentCount = native.timestampAdjustmentCount,
        )
        mutableState.value = LocalTimeshiftSessionState.Failed(error, diagnostic)
        if (BuildConfig.DEBUG) {
            Log.d(FAILURE_LOG_TAG, "sessionError=$error ${diagnostic.safeLogLine()}")
        }
    }

    private fun TimeshiftSegmenterError.toFailureStage(): LocalTimeshiftFailureStage = when (this) {
        TimeshiftSegmenterError.OPEN_FAILED,
        TimeshiftSegmenterError.UNSUPPORTED_INPUT,
        -> LocalTimeshiftFailureStage.NATIVE_INPUT
        TimeshiftSegmenterError.TIMESTAMP_ERROR -> LocalTimeshiftFailureStage.NATIVE_DEMUX
        TimeshiftSegmenterError.MUX_FAILED -> LocalTimeshiftFailureStage.NATIVE_REMUX
        TimeshiftSegmenterError.STORAGE_ERROR -> LocalTimeshiftFailureStage.SEGMENT_OUTPUT
        TimeshiftSegmenterError.INTERNAL_ERROR -> LocalTimeshiftFailureStage.UNKNOWN
    }

    private fun TimeshiftSegmenterState.Failed.safeCode(): String =
        nativeErrorCode?.let { "NATIVE_$it" } ?: error.name

    private fun elapsedRealtimeMs(): Long = System.nanoTime() / NANOS_PER_MILLISECOND

    private suspend fun shutdownResources(deleteFiles: Boolean) = shutdownMutex.withLock {
        if (!shutdown.compareAndSet(false, true)) return@withLock
        monitorJob?.cancel()
        ingestor.requestStop()
        segmenter.stop()
        bridge.close()
        ingestor.stop()
        ingestor.release()
        segmenter.release()
        server.stop()
        if (deleteFiles) store.deleteSessionDirectory()
    }

    private companion object {
        const val DEFAULT_SEGMENT_DURATION_SECONDS = 2
        const val PLAYLIST_SAFETY_SEGMENTS = 2L
        const val NANOS_PER_MILLISECOND = 1_000_000L
        const val FAILURE_LOG_TAG = "TorchTimeshiftFail"
    }
}

private const val MINIMUM_INITIAL_PLAYABLE_SEGMENTS = 1
private const val MINIMUM_SEEKABLE_SEGMENTS = 2

class LocalTimeshiftSessionManager(
    cacheDirectory: File,
    private val httpClient: OkHttpClient,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val sessionFactory: ((String, LocalTimeshiftSessionRequest, File) -> LocalTimeshiftSession)? = null,
) {
    private val timeshiftRoot = File(cacheDirectory, ROOT_DIRECTORY_NAME)
    private val cleaner = TimeshiftSessionCleaner(timeshiftRoot)
    private val selectionGeneration = AtomicLong(0L)
    private val mutex = Mutex()
    private val mutableActiveSession = MutableStateFlow<LocalTimeshiftSession?>(null)
    val activeSession: StateFlow<LocalTimeshiftSession?> = mutableActiveSession.asStateFlow()

    suspend fun initialize(): List<String> = kotlinx.coroutines.withContext(dispatcher) {
        cleaner.cleanup(activeSessionIds = setOfNotNull(mutableActiveSession.value?.sessionId))
    }

    suspend fun start(request: LocalTimeshiftSessionRequest): LocalTimeshiftStartResult {
        val generation = selectionGeneration.incrementAndGet()
        return mutex.withLock {
            if (generation != selectionGeneration.get()) return@withLock LocalTimeshiftStartResult.Superseded
            val existing = mutableActiveSession.value
            if (existing != null && existing.identity == request.identity &&
                existing.state.value !is LocalTimeshiftSessionState.Failed &&
                existing.state.value != LocalTimeshiftSessionState.Released
            ) {
                return@withLock LocalTimeshiftStartResult.Active(existing)
            }
            existing?.release()
            mutableActiveSession.value = null
            initialize()
            if (generation != selectionGeneration.get()) return@withLock LocalTimeshiftStartResult.Superseded
            val sessionId = secureSessionId()
            val session = sessionFactory?.invoke(sessionId, request, timeshiftRoot)
                ?: LocalTimeshiftSession(
                    sessionId = sessionId,
                    identity = request.identity,
                    timeshiftRoot = timeshiftRoot,
                    ingestor = OkHttpLocalTimeshiftIngestor(httpClient, dispatcher = dispatcher),
                    dispatcher = dispatcher,
                )
            mutableActiveSession.value = session
            if (session.start(request.upstream)) {
                LocalTimeshiftStartResult.Started(session)
            } else {
                val failedState = session.state.value
                mutableActiveSession.value = null
                session.release()
                LocalTimeshiftStartResult.Failed(failedState)
            }
        }
    }

    suspend fun stopActive() {
        selectionGeneration.incrementAndGet()
        mutex.withLock {
            mutableActiveSession.value?.release()
            mutableActiveSession.value = null
        }
    }

    private fun secureSessionId(): String {
        val bytes = ByteArray(18)
        SECURE_RANDOM.nextBytes(bytes)
        return buildString(bytes.size * 2) {
            bytes.forEach { value -> append("%02x".format(value.toInt() and 0xff)) }
        }
    }

    private companion object {
        const val ROOT_DIRECTORY_NAME = "timeshift"
        val SECURE_RANDOM = SecureRandom()
    }
}

sealed interface LocalTimeshiftStartResult {
    data class Started(val session: LocalTimeshiftSession) : LocalTimeshiftStartResult
    data class Active(val session: LocalTimeshiftSession) : LocalTimeshiftStartResult
    data class Failed(val state: LocalTimeshiftSessionState) : LocalTimeshiftStartResult
    data object Superseded : LocalTimeshiftStartResult
}
