package com.recthor.torchplayer.playback.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.recthor.torchplayer.playback.timeshift.BoundedTimeshiftStreamBridge
import com.recthor.torchplayer.playback.timeshift.LocalTimeshiftIngestor
import com.recthor.torchplayer.playback.timeshift.NativeTimeshiftSegmenter
import com.recthor.torchplayer.playback.timeshift.OkHttpLocalTimeshiftIngestor
import com.recthor.torchplayer.playback.timeshift.RollingBufferPolicy
import com.recthor.torchplayer.playback.timeshift.RollingTimeshiftStore
import com.recthor.torchplayer.playback.timeshift.TimeshiftIngestState
import com.recthor.torchplayer.playback.timeshift.TimeshiftSegmenter
import com.recthor.torchplayer.playback.timeshift.TimeshiftSegmenterInput
import com.recthor.torchplayer.playback.timeshift.TimeshiftSegmenterRequest
import com.recthor.torchplayer.playback.timeshift.TimeshiftSegmenterState
import com.recthor.torchplayer.playback.timeshift.TimeshiftSessionCleaner
import com.recthor.torchplayer.playback.timeshift.TimeshiftUpstreamRequest
import java.io.File
import java.net.InetAddress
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient

internal data class CastLiveRelayRequest(
    val mediaId: String,
    val upstream: TimeshiftUpstreamRequest,
)

internal sealed interface CastLiveRelayState {
    data object Idle : CastLiveRelayState
    data object Preparing : CastLiveRelayState
    data object Buffering : CastLiveRelayState
    data class Ready(
        val endpoint: String,
        val startupSegmentCount: Int,
    ) : CastLiveRelayState
    data class Failed(val error: CastLiveRelayError) : CastLiveRelayState
    data object Released : CastLiveRelayState
}

internal enum class CastLiveRelayError {
    LAN_UNAVAILABLE,
    STORAGE,
    SERVER,
    REMUX,
    INGEST,
    STARTUP_TIMEOUT,
    FOREGROUND_SERVICE,
}

internal sealed interface CastLiveRelayStartResult {
    data class Started(
        val endpoint: String,
        val startupSegmentCount: Int,
    ) : CastLiveRelayStartResult
    data class Failed(val error: CastLiveRelayError) : CastLiveRelayStartResult
    data object Superseded : CastLiveRelayStartResult
}

internal class CastRelayStartupLoadGate(
    private val requiredPublishedSegmentCount: Int,
) {
    private var loadAllowed = false
    private var stopped = false

    init {
        require(requiredPublishedSegmentCount > 0)
    }

    fun onPublishedSegmentCount(segmentCount: Int): Int? {
        if (stopped || loadAllowed || segmentCount < requiredPublishedSegmentCount) return null
        loadAllowed = true
        return segmentCount
    }

    fun stop() {
        stopped = true
    }
}

internal fun interface CastLanAddressProvider {
    fun resolve(): InetAddress?
}

internal class AndroidCastLanAddressProvider(context: Context) : CastLanAddressProvider {
    private val connectivity = context.applicationContext
        .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    override fun resolve(): InetAddress? {
        val network = connectivity.activeNetwork ?: return null
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return null
        if (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        ) {
            return null
        }
        return selectSafeCastLanAddress(
            connectivity.getLinkProperties(network)?.linkAddresses.orEmpty().map { it.address },
        )
    }
}

internal fun selectSafeCastLanAddress(addresses: List<InetAddress>): InetAddress? =
    addresses.firstOrNull(::isSafeCastRelayAddress)

internal interface CastRelayForegroundController {
    fun start(): Boolean
    fun stop()
}

internal class AndroidCastRelayForegroundController(private val context: Context) : CastRelayForegroundController {
    override fun start(): Boolean = runCatching {
        CastRelayForegroundService.start(context.applicationContext)
    }.isSuccess

    override fun stop() = CastRelayForegroundService.stop(context.applicationContext)
}

internal class CastLiveRelaySession(
    val sessionToken: String,
    val mediaId: String,
    relayRoot: File,
    lanAddress: InetAddress,
    private val ingestor: LocalTimeshiftIngestor,
    private val upstreamDiagnostics: CastRelayUpstreamDiagnosticTracker = CastRelayUpstreamDiagnosticTracker(),
    private val segmenter: TimeshiftSegmenter = NativeTimeshiftSegmenter(),
    private val isLanAddressCurrent: () -> Boolean = { true },
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val monitorIntervalMs: Long = MONITOR_INTERVAL_MS,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val shutdownMutex = Mutex()
    private val started = AtomicBoolean(false)
    private val shutdown = AtomicBoolean(false)
    private val bridge = BoundedTimeshiftStreamBridge()
    private val rollingPolicy = RollingBufferPolicy(
        maxDurationMs = RELAY_WINDOW_DURATION_MS,
        maxBytes = RELAY_MAX_BYTES,
        minimumRetainedSegments = RELAY_MINIMUM_SEGMENTS,
    )
    private val startupLoadGate = CastRelayStartupLoadGate(MINIMUM_STARTUP_SEGMENTS)
    private val store = RollingTimeshiftStore(
        sessionDirectory = File(relayRoot, sessionToken),
        sessionId = sessionToken,
        rollingPolicy = rollingPolicy,
    )
    private val server = CastLiveRelayServer(
        store = store,
        sessionToken = sessionToken,
        lanAddress = lanAddress,
        upstreamGenerationProvider = { upstreamDiagnostics.currentGeneration },
        dispatcher = dispatcher,
    )
    private val mutableState = MutableStateFlow<CastLiveRelayState>(CastLiveRelayState.Idle)
    val state: StateFlow<CastLiveRelayState> = mutableState.asStateFlow()
    val upstreamConnectionAttempts: Int get() = ingestor.connectionAttempts
    private var monitorJob: Job? = null

    fun start(upstream: TimeshiftUpstreamRequest): Boolean {
        if (!started.compareAndSet(false, true)) return false
        mutableState.value = CastLiveRelayState.Preparing
        if (!store.prepare()) return failStart(CastLiveRelayError.STORAGE)
        val endpoint = server.start() ?: return failStart(CastLiveRelayError.SERVER)
        val nativeStarted = segmenter.start(
            TimeshiftSegmenterRequest(
                input = TimeshiftSegmenterInput.BoundedStream(bridge.input),
                outputDirectory = store.sessionDirectory,
                segmentDurationSeconds = SEGMENT_DURATION_SECONDS,
                playlistSegmentCount = RELAY_PLAYLIST_SEGMENTS,
            ),
        )
        if (!nativeStarted) return failStart(CastLiveRelayError.REMUX)
        if (!ingestor.start(upstream, bridge.output)) return failStart(CastLiveRelayError.INGEST)
        mutableState.value = CastLiveRelayState.Buffering
        monitorJob = scope.launch { monitor(endpoint) }
        return true
    }

    suspend fun stop() {
        if (mutableState.value == CastLiveRelayState.Released) return
        shutdownResources()
        mutableState.value = CastLiveRelayState.Released
        scope.cancel()
    }

    private fun failStart(error: CastLiveRelayError): Boolean {
        mutableState.value = CastLiveRelayState.Failed(error)
        scope.launch { shutdownResources() }
        return false
    }

    private suspend fun monitor(endpoint: String) {
        var lastNetworkCheckMs = 0L
        while (currentCoroutineContext().isActive && !shutdown.get()) {
            val nowMs = System.currentTimeMillis()
            if (nowMs - lastNetworkCheckMs >= NETWORK_CHECK_INTERVAL_MS) {
                if (!isLanAddressCurrent()) {
                    fail(CastLiveRelayError.LAN_UNAVAILABLE)
                    return
                }
                lastNetworkCheckMs = nowMs
            }
            store.refreshAndEvict(
                diagnosticUpstreamGeneration = upstreamDiagnostics.currentGeneration,
            )
            val publishedSegmentCount = store.playableSegmentCount()
            startupLoadGate.onPublishedSegmentCount(publishedSegmentCount)?.let { startupSegmentCount ->
                mutableState.value = CastLiveRelayState.Ready(endpoint, startupSegmentCount)
            }
            when (ingestor.state.value) {
                is TimeshiftIngestState.Failed,
                TimeshiftIngestState.Completed,
                -> {
                    fail(CastLiveRelayError.INGEST)
                    return
                }
                else -> Unit
            }
            when (segmenter.state.value) {
                is TimeshiftSegmenterState.Failed -> {
                    fail(CastLiveRelayError.REMUX)
                    return
                }
                is TimeshiftSegmenterState.Completed -> {
                    fail(CastLiveRelayError.REMUX)
                    return
                }
                else -> Unit
            }
            delay(monitorIntervalMs)
        }
    }

    private fun fail(error: CastLiveRelayError) {
        if (shutdown.get()) return
        mutableState.value = CastLiveRelayState.Failed(error)
        scope.launch { shutdownResources() }
    }

    private suspend fun shutdownResources() = shutdownMutex.withLock {
        if (!shutdown.compareAndSet(false, true)) return@withLock
        startupLoadGate.stop()
        monitorJob?.cancel()
        ingestor.requestStop()
        segmenter.stop()
        bridge.close()
        ingestor.stop()
        ingestor.release()
        segmenter.release()
        server.stop()
        store.deleteSessionDirectory()
    }

    private companion object {
        const val SEGMENT_DURATION_SECONDS = 2
        const val RELAY_PLAYLIST_SEGMENTS = 6
        const val MINIMUM_STARTUP_SEGMENTS = 3
        const val RELAY_MINIMUM_SEGMENTS = 3
        const val RELAY_WINDOW_DURATION_MS = 24_000L
        const val RELAY_MAX_BYTES = 64L * 1024L * 1024L
        const val MONITOR_INTERVAL_MS = 500L
        const val NETWORK_CHECK_INTERVAL_MS = 5_000L
    }
}

internal class CastLiveRelaySessionManager(
    private val cacheDirectory: File,
    private val httpClient: OkHttpClient,
    private val lanAddressProvider: CastLanAddressProvider,
    private val foregroundController: CastRelayForegroundController,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val startupTimeoutMs: Long = DEFAULT_STARTUP_TIMEOUT_MS,
) {
    private val relayRoot = File(cacheDirectory, ROOT_DIRECTORY_NAME)
    private val cleaner = TimeshiftSessionCleaner(relayRoot)
    private val generation = AtomicLong(0L)
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutableState = MutableStateFlow<CastLiveRelayState>(CastLiveRelayState.Idle)
    val state: StateFlow<CastLiveRelayState> = mutableState.asStateFlow()
    private var stateJob: Job? = null
    @Volatile
    private var activeSession: CastLiveRelaySession? = null

    suspend fun start(request: CastLiveRelayRequest): CastLiveRelayStartResult {
        val selection = generation.incrementAndGet()
        val address = lanAddressProvider.resolve()
            ?: return CastLiveRelayStartResult.Failed(CastLiveRelayError.LAN_UNAVAILABLE)
        val session = mutex.withLock {
            activeSession?.stop()
            activeSession = null
            foregroundController.stop()
            cleaner.cleanup(emptySet())
            if (selection != generation.get()) return@withLock null
            if (!foregroundController.start()) return@withLock null
            val upstreamDiagnostics = CastRelayUpstreamDiagnosticTracker()
            CastLiveRelaySession(
                sessionToken = secureSessionToken(),
                mediaId = request.mediaId,
                relayRoot = relayRoot,
                lanAddress = address,
                ingestor = OkHttpLocalTimeshiftIngestor(
                    httpClient = httpClient,
                    reconnectOnEndOfStream = true,
                    diagnosticObserver = upstreamDiagnostics,
                    dispatcher = dispatcher,
                ),
                upstreamDiagnostics = upstreamDiagnostics,
                isLanAddressCurrent = { lanAddressProvider.resolve() == address },
                dispatcher = dispatcher,
            ).also { created ->
                activeSession = created
                stateJob?.cancel()
                stateJob = scope.launch {
                    created.state.collect { mutableState.value = it }
                }
            }
        } ?: return if (selection != generation.get()) {
            CastLiveRelayStartResult.Superseded
        } else {
            CastLiveRelayStartResult.Failed(CastLiveRelayError.FOREGROUND_SERVICE)
        }

        if (!session.start(request.upstream)) {
            stopIfCurrent(session)
            val error = (session.state.value as? CastLiveRelayState.Failed)?.error ?: CastLiveRelayError.INGEST
            return CastLiveRelayStartResult.Failed(error)
        }
        val terminal = withTimeoutOrNull(startupTimeoutMs) {
            session.state.first {
                it is CastLiveRelayState.Ready || it is CastLiveRelayState.Failed || it == CastLiveRelayState.Released
            }
        }
        if (selection != generation.get()) {
            session.stop()
            return CastLiveRelayStartResult.Superseded
        }
        return when (terminal) {
            is CastLiveRelayState.Ready -> CastLiveRelayStartResult.Started(
                endpoint = terminal.endpoint,
                startupSegmentCount = terminal.startupSegmentCount,
            )
            is CastLiveRelayState.Failed -> {
                stopIfCurrent(session)
                CastLiveRelayStartResult.Failed(terminal.error)
            }
            else -> {
                stopIfCurrent(session)
                CastLiveRelayStartResult.Failed(CastLiveRelayError.STARTUP_TIMEOUT)
            }
        }
    }

    suspend fun stopActive() {
        generation.incrementAndGet()
        val session = mutex.withLock {
            activeSession.also { activeSession = null }
        }
        stateJob?.cancel()
        session?.stop()
        foregroundController.stop()
        cleaner.cleanup(emptySet())
        mutableState.value = CastLiveRelayState.Idle
    }

    fun hasActiveSession(): Boolean = activeSession != null

    private suspend fun stopIfCurrent(session: CastLiveRelaySession) {
        mutex.withLock {
            if (activeSession === session) activeSession = null
        }
        stateJob?.cancel()
        session.stop()
        foregroundController.stop()
        mutableState.value = CastLiveRelayState.Idle
    }

    private fun secureSessionToken(): String {
        val bytes = ByteArray(24)
        SECURE_RANDOM.nextBytes(bytes)
        return buildString(bytes.size * 2) {
            bytes.forEach { value -> append("%02x".format(value.toInt() and 0xff)) }
        }
    }

    private companion object {
        const val ROOT_DIRECTORY_NAME = "cast_live_relay"
        const val DEFAULT_STARTUP_TIMEOUT_MS = 15_000L
        val SECURE_RANDOM = SecureRandom()
    }
}
