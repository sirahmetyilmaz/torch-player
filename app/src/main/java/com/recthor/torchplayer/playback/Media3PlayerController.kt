package com.recthor.torchplayer.playback

import android.content.Context
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.AudioAttributes
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.recthor.torchplayer.BuildConfig
import com.recthor.torchplayer.playback.timeshift.LocalTimeshiftSession
import com.recthor.torchplayer.playback.timeshift.LocalTimeshiftSessionManager
import com.recthor.torchplayer.playback.timeshift.LocalTimeshiftSessionRequest
import com.recthor.torchplayer.playback.timeshift.LocalTimeshiftSessionState
import com.recthor.torchplayer.playback.timeshift.LocalTimeshiftStartResult
import com.recthor.torchplayer.playback.timeshift.TimeshiftChannelIdentity
import com.recthor.torchplayer.playback.timeshift.TimeshiftUpstreamRequest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class Media3PlayerController(
    context: Context,
    private val localTimeshiftManager: LocalTimeshiftSessionManager? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : PlayerController {
    private val mutableSnapshot = MutableStateFlow(PlaybackSnapshot())
    override val snapshot: StateFlow<PlaybackSnapshot> = mutableSnapshot.asStateFlow()
    private var audioOverrideActive = false
    private var textOverrideActive = false
    private var textTracksEnabled = true
    private var persistentPlaybackSpeed = 1f
    private val temporaryPlaybackSpeed = TemporaryPlaybackSpeedOverride()
    private val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val switchMutex = Mutex()
    private var selectionJob: Job? = null
    private var selectionGeneration = 0L
    private var activeMediaGeneration = 0L
    private var activeLiveRequest: LivePlaybackRequest? = null
    private var activeLocalSession: LocalTimeshiftSession? = null
    private var activeTimeshiftMode: TimeshiftMode? = null
    private var activeDetectedFormat = LiveStreamFormat.UNKNOWN
    private val localAttemptGate = LocalTimeshiftAttemptGate()
    private var localFallbackUsed = false
    private var released = false
    private var lastTimeshiftDiagnosticSignature: String? = null
    private var lastSelectionDiagnosticLine: String? = null

    private val httpFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(USER_AGENT)
        .setConnectTimeoutMs(NETWORK_TIMEOUT_MS)
        .setReadTimeoutMs(NETWORK_TIMEOUT_MS)
        .setAllowCrossProtocolRedirects(false)
        .setCrossProtocolRedirectsForceOriginal(false)

    private val dataSourceFactory = DefaultDataSource.Factory(
        context.applicationContext,
        SameProtocolRedirectDataSource.Factory(httpFactory),
    )

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (activeMediaGeneration != selectionGeneration) return
            if (playbackState == Player.STATE_ENDED && activeTimeshiftMode == TimeshiftMode.LOCAL_ROLLING &&
                scheduleDirectFallbackFromLocal()
            ) return
            val status = when (playbackState) {
                Player.STATE_IDLE -> if (mutableSnapshot.value.error == null) PlaybackStatus.IDLE else return
                Player.STATE_BUFFERING -> PlaybackStatus.BUFFERING
                Player.STATE_READY -> if (exoPlayer.isPlaying) PlaybackStatus.PLAYING else PlaybackStatus.READY
                Player.STATE_ENDED -> PlaybackStatus.ENDED
                else -> return
            }
            updateSnapshot(status)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            mutableSnapshot.update { current ->
                current.copy(
                    isPlaying = isPlaying,
                    status = when {
                        isPlaying -> PlaybackStatus.PLAYING
                        current.status == PlaybackStatus.PLAYING -> PlaybackStatus.PAUSED
                        else -> current.status
                    },
                )
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            updateSnapshot()
        }

        override fun onTracksChanged(tracks: Tracks) = updateSnapshot()

        override fun onTimelineChanged(timeline: Timeline, reason: Int) = updateSnapshot()

        override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) {
            mutableSnapshot.update { it.copy(playbackSpeed = playbackParameters.speed) }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (activeMediaGeneration != selectionGeneration) return
            if (activeTimeshiftMode == TimeshiftMode.LOCAL_ROLLING && scheduleDirectFallbackFromLocal()) {
                return
            }
            mutableSnapshot.update {
                it.copy(
                    status = PlaybackStatus.FAILED,
                    isPlaying = false,
                    shouldPlay = exoPlayer.playWhenReady,
                    positionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                    error = PlaybackErrorClassifier.classify(error),
                )
            }
        }
    }

    private val exoPlayer: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
        .build()
        .also { it.addListener(listener) }

    override val player: Player get() = exoPlayer

    override fun play(url: String) {
        endTemporaryPlaybackSpeed()
        mutableSnapshot.value = PlaybackSnapshot(status = PlaybackStatus.BUFFERING)
        scheduleSelection(liveRequest = null) { generation ->
            stopLocalSession()
            if (!isCurrentSelection(generation)) return@scheduleSelection
            activeTimeshiftMode = null
            startMediaItem(url = url, playWhenReady = true, generation = generation)
        }
    }

    override fun playLive(request: LivePlaybackRequest) {
        val currentRequest = activeLiveRequest
        if (!released && currentRequest != null && currentRequest.profileId == request.profileId &&
            currentRequest.channelId == request.channelId &&
            (selectionJob?.isActive == true || exoPlayer.mediaItemCount > 0)
        ) return
        endTemporaryPlaybackSpeed()
        mutableSnapshot.value = PlaybackSnapshot(status = PlaybackStatus.BUFFERING)
        scheduleSelection(liveRequest = request) { generation ->
            stopLocalSession()
            if (!isCurrentSelection(generation)) return@scheduleSelection
            activeLiveRequest = request
            activeTimeshiftMode = null
            localFallbackUsed = false
            localAttemptGate.reset()
            val initialFormat = classifyLiveStream(
                request.url,
                request.declaredMimeType,
                request.formatHint,
            )
            activeDetectedFormat = initialFormat
            recordSelectionDiagnostic(
                reason = "initial_classification",
                request = request,
                format = initialFormat,
                nativeSeekable = false,
                localAttempted = false,
                localSessionState = "none",
                finalMode = "SELECTING",
            )
            if (initialFormat == LiveStreamFormat.HLS || localTimeshiftManager == null) {
                startMediaItem(
                    request.url,
                    playWhenReady = true,
                    mimeType = request.declaredMimeType,
                    generation = generation,
                )
                recordSelectionDiagnostic(
                    reason = if (initialFormat == LiveStreamFormat.HLS) "hls_direct" else "local_engine_missing",
                    request = request,
                    format = initialFormat,
                    nativeSeekable = false,
                    localAttempted = false,
                    localSessionState = "none",
                    finalMode = "DIRECT",
                )
                return@scheduleSelection
            }

            if (
                selectInitialLivePlaybackPath(
                    format = initialFormat,
                    localTimeshiftAvailable = true,
                ) == LivePlaybackPath.LOCAL_TIMESHIFT && localAttemptGate.tryStart()
            ) {
                recordSelectionDiagnostic(
                    reason = "progressive_ts_direct_local",
                    request = request,
                    format = initialFormat,
                    nativeSeekable = false,
                    localAttempted = true,
                    localSessionState = "STARTING",
                    finalMode = "LOCAL_PREPARING",
                )
                switchDirectToLocal(request, generation)
                return@scheduleSelection
            }

            startMediaItem(
                request.url,
                playWhenReady = initialFormat == LiveStreamFormat.UNKNOWN,
                mimeType = request.declaredMimeType,
                generation = generation,
            )
            val probeSnapshot = withTimeoutOrNull(DIRECT_CAPABILITY_PROBE_TIMEOUT_MS) {
                snapshot.first { current ->
                    current.liveTimeshift.isSupported || current.status in setOf(
                        PlaybackStatus.READY,
                        PlaybackStatus.PLAYING,
                        PlaybackStatus.PAUSED,
                        PlaybackStatus.FAILED,
                        PlaybackStatus.ENDED,
                    )
                }
            }
            if (!isCurrentSelection(generation)) return@scheduleSelection
            val detectedFormat = if (initialFormat == LiveStreamFormat.UNKNOWN) {
                classifyLiveStream(
                    request.url,
                    detectedContainerMimeType(),
                    request.formatHint,
                )
            } else {
                initialFormat
            }
            activeDetectedFormat = detectedFormat
            val nativeSeekable = probeSnapshot?.liveTimeshift?.isSupported == true
            val path = selectPlaybackPathAfterDirectProbe(
                format = detectedFormat,
                directTimeshiftState = probeSnapshot?.liveTimeshift ?: LiveTimeshiftState(),
                directPlaybackReady = probeSnapshot?.status in setOf(
                    PlaybackStatus.READY,
                    PlaybackStatus.PLAYING,
                    PlaybackStatus.PAUSED,
                ),
                directPlaybackFailed = probeSnapshot?.status in setOf(
                    PlaybackStatus.FAILED,
                    PlaybackStatus.ENDED,
                ),
            )
            recordSelectionDiagnostic(
                reason = when {
                    nativeSeekable -> "native_dvr"
                    path == LivePlaybackPath.LOCAL_TIMESHIFT -> "native_missing_local_eligible"
                    detectedFormat == LiveStreamFormat.UNKNOWN -> "format_unknown_direct"
                    else -> "direct_kept"
                },
                request = request,
                format = detectedFormat,
                nativeSeekable = nativeSeekable,
                localAttempted = false,
                localSessionState = "none",
                finalMode = if (nativeSeekable) "NATIVE_DVR" else if (
                    path == LivePlaybackPath.LOCAL_TIMESHIFT
                ) "LOCAL_PREPARING" else "DIRECT_UNSUPPORTED",
            )
            if (path == LivePlaybackPath.DIRECT) {
                exoPlayer.play()
                updateSnapshot()
            } else if (localAttemptGate.tryStart()) {
                switchDirectToLocal(request, generation)
            } else {
                exoPlayer.play()
                updateSnapshot()
            }
        }
    }

    private fun scheduleSelection(
        liveRequest: LivePlaybackRequest?,
        block: suspend (Long) -> Unit,
    ) {
        val generation = ++selectionGeneration
        selectionJob?.cancel()
        selectionJob = controllerScope.launch {
            switchMutex.withLock {
                if (!isCurrentSelection(generation)) return@withLock
                if (liveRequest == null) activeLiveRequest = null
                block(generation)
            }
        }
    }

    private suspend fun switchDirectToLocal(request: LivePlaybackRequest, generation: Long) {
        val manager = localTimeshiftManager ?: return startMediaItem(
            request.url,
            playWhenReady = true,
            generation = generation,
        )
        val startResult = performDirectToLocalTransition(
            stopDirect = {
                exoPlayer.stop()
                exoPlayer.clearMediaItems()
                activeTimeshiftMode = null
                mutableSnapshot.value = PlaybackSnapshot(status = PlaybackStatus.BUFFERING)
            },
            startLocal = {
                withContext(ioDispatcher) {
                    manager.start(
                        LocalTimeshiftSessionRequest(
                            identity = TimeshiftChannelIdentity(request.profileId, request.channelId),
                            upstream = TimeshiftUpstreamRequest(request.url),
                        ),
                    )
                }
            },
        )
        if (!isCurrentSelection(generation)) return
        val session = when (startResult) {
            is LocalTimeshiftStartResult.Active -> startResult.session
            is LocalTimeshiftStartResult.Started -> startResult.session
            is LocalTimeshiftStartResult.Failed,
            LocalTimeshiftStartResult.Superseded,
            -> null
        }
        if (session == null) {
            val failure = (startResult as? LocalTimeshiftStartResult.Failed)
                ?.state as? LocalTimeshiftSessionState.Failed
            recordSelectionDiagnostic(
                reason = "local_start_failed",
                request = request,
                format = activeDetectedFormat,
                nativeSeekable = false,
                localAttempted = true,
                localSessionState = "FAILED",
                finalMode = "DIRECT_FALLBACK",
                failureStage = failure?.diagnostic?.stage?.name,
                failureCode = failure?.diagnostic?.safeCode,
            )
            fallbackToDirect(request, generation)
            return
        }
        activeLocalSession = session
        recordSelectionDiagnostic(
            reason = "local_session_started",
            request = request,
            format = activeDetectedFormat,
            nativeSeekable = false,
            localAttempted = true,
            localSessionState = session.state.value.javaClass.simpleName.uppercase(Locale.ROOT),
            finalMode = "LOCAL_PREPARING",
        )
        val readyState = withTimeoutOrNull(LOCAL_INITIAL_BUFFER_TIMEOUT_MS) {
            session.state.first { state ->
                state is LocalTimeshiftSessionState.Ready ||
                    state is LocalTimeshiftSessionState.Failed ||
                    state == LocalTimeshiftSessionState.Released
            }
        }
        if (!isCurrentSelection(generation)) return
        val endpoint = (readyState as? LocalTimeshiftSessionState.Ready)?.endpoint
        if (endpoint == null) {
            val failure = readyState as? LocalTimeshiftSessionState.Failed
            recordSelectionDiagnostic(
                reason = "local_not_ready",
                request = request,
                format = activeDetectedFormat,
                nativeSeekable = false,
                localAttempted = true,
                localSessionState = readyState?.javaClass?.simpleName?.uppercase(Locale.ROOT) ?: "TIMEOUT",
                finalMode = "DIRECT_FALLBACK",
                failureStage = failure?.diagnostic?.stage?.name
                    ?: if (readyState == null) "INITIAL_SEGMENTS_TIMEOUT" else null,
                failureCode = failure?.diagnostic?.safeCode
                    ?: if (readyState == null) "TIMEOUT" else null,
            )
            fallbackToDirect(request, generation)
            return
        }
        activeTimeshiftMode = TimeshiftMode.LOCAL_ROLLING
        recordSelectionDiagnostic(
            reason = "local_ready",
            request = request,
            format = activeDetectedFormat,
            nativeSeekable = false,
            localAttempted = true,
            localSessionState = "READY",
            finalMode = "LOCAL_ROLLING",
        )
        startMediaItem(
            url = endpoint,
            playWhenReady = true,
            mimeType = MimeTypes.APPLICATION_M3U8,
            generation = generation,
        )
    }

    private fun scheduleDirectFallbackFromLocal(): Boolean {
        val request = activeLiveRequest ?: return false
        if (localFallbackUsed || released) return false
        localFallbackUsed = true
        val failure = activeLocalSession?.state?.value as? LocalTimeshiftSessionState.Failed
        recordSelectionDiagnostic(
            reason = "local_playback_error",
            request = request,
            format = activeDetectedFormat,
            nativeSeekable = false,
            localAttempted = true,
            localSessionState = activeLocalSession?.state?.value?.javaClass?.simpleName
                ?.uppercase(Locale.ROOT) ?: "none",
            finalMode = "DIRECT_FALLBACK",
            failureStage = failure?.diagnostic?.stage?.name,
            failureCode = failure?.diagnostic?.safeCode,
        )
        val generation = selectionGeneration
        selectionJob?.cancel()
        selectionJob = controllerScope.launch {
            switchMutex.withLock {
                if (!isCurrentSelection(generation) || activeTimeshiftMode != TimeshiftMode.LOCAL_ROLLING) {
                    return@withLock
                }
                fallbackToDirect(request, generation)
            }
        }
        mutableSnapshot.value = PlaybackSnapshot(status = PlaybackStatus.BUFFERING)
        return true
    }

    private suspend fun fallbackToDirect(request: LivePlaybackRequest, generation: Long) {
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        stopLocalSession()
        if (!isCurrentSelection(generation)) return
        activeTimeshiftMode = null
        localFallbackUsed = true
        startMediaItem(
            request.url,
            playWhenReady = true,
            mimeType = request.declaredMimeType,
            generation = generation,
        )
    }

    private fun startMediaItem(
        url: String,
        playWhenReady: Boolean,
        mimeType: String? = null,
        generation: Long,
    ) {
        val mediaItem = MediaItem.Builder().setUri(url).apply {
            mimeType?.takeIf(String::isNotBlank)?.let { setMimeType(it) }
            if (activeTimeshiftMode == TimeshiftMode.LOCAL_ROLLING) {
                setLiveConfiguration(
                    MediaItem.LiveConfiguration.Builder()
                        .setTargetOffsetMs(LocalRollingLiveEdgePolicy.TARGET_LIVE_OFFSET_MS)
                        .build(),
                )
            }
        }.build()
        activeMediaGeneration = generation
        mutableSnapshot.value = PlaybackSnapshot(status = PlaybackStatus.BUFFERING)
        exoPlayer.setMediaItem(mediaItem)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = playWhenReady
        updateSnapshot(PlaybackStatus.BUFFERING)
    }

    private fun detectedContainerMimeType(): String? {
        exoPlayer.currentMediaItem?.localConfiguration?.mimeType?.takeIf(String::isNotBlank)?.let {
            return it
        }
        exoPlayer.currentTracks.groups.forEach { group ->
            repeat(group.length) { trackIndex ->
                group.getTrackFormat(trackIndex).containerMimeType?.takeIf(String::isNotBlank)?.let {
                    return it
                }
            }
        }
        return null
    }

    private fun recordSelectionDiagnostic(
        reason: String,
        request: LivePlaybackRequest,
        format: LiveStreamFormat,
        nativeSeekable: Boolean,
        localAttempted: Boolean,
        localSessionState: String,
        finalMode: String,
        failureStage: String? = null,
        failureCode: String? = null,
    ) {
        if (!BuildConfig.DEBUG) return
        val line = LiveSelectionDiagnostic(
            selectionReason = reason,
            sourceType = request.sourceType,
            detectedFormat = format,
            nativeSeekable = nativeSeekable,
            localEligible = format == LiveStreamFormat.PROGRESSIVE_MPEG_TS && !nativeSeekable,
            localAttempted = localAttempted,
            localSessionState = localSessionState,
            finalMode = finalMode,
            failureStage = failureStage,
            failureCode = failureCode,
        ).safeLogLine()
        if (line == lastSelectionDiagnosticLine) return
        lastSelectionDiagnosticLine = line
        Log.d(TIMESHIFT_SELECTION_TAG, line)
    }

    private suspend fun stopLocalSession() {
        activeLocalSession = null
        withContext(NonCancellable + ioDispatcher) {
            localTimeshiftManager?.stopActive()
        }
    }

    private fun isCurrentSelection(generation: Long): Boolean =
        !released && generation == selectionGeneration

    override fun togglePlayPause() {
        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
    }

    override fun seekTo(positionMs: Long) {
        val timeshift = readLiveTimeshiftState()
        val targetPositionMs = if (timeshift.isSupported) {
            clampTimeshiftPosition(positionMs, timeshift)
        } else {
            clampSeekPosition(positionMs, validDuration())
        }
        exoPlayer.seekTo(targetPositionMs)
        updateSnapshot()
    }

    override fun seekBy(deltaMs: Long) = seekTo(exoPlayer.currentPosition + deltaMs)

    override fun goLive() {
        val timeshift = readLiveTimeshiftState()
        if (!timeshift.isSupported) return
        if (timeshift.mode == TimeshiftMode.LOCAL_ROLLING) {
            exoPlayer.seekTo(timeshift.windowEndMs)
        } else {
            exoPlayer.seekToDefaultPosition()
        }
        exoPlayer.play()
        updateSnapshot()
    }

    override fun updatePosition() {
        mutableSnapshot.update {
            it.copy(
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                durationMs = validDuration(),
                isSeekable = exoPlayer.isCurrentMediaItemSeekable,
                shouldPlay = exoPlayer.playWhenReady,
                liveTimeshift = readLiveTimeshiftState(),
            )
        }
    }

    override fun setPlaybackSpeed(speed: Float) {
        if (speed !in SupportedPlaybackSpeeds) return
        persistentPlaybackSpeed = speed
        if (!temporaryPlaybackSpeed.isActive) exoPlayer.setPlaybackSpeed(speed)
    }

    override fun beginTemporaryPlaybackSpeed(speed: Float): Boolean {
        val temporarySpeed = temporaryPlaybackSpeed.begin(
            currentSpeed = persistentPlaybackSpeed,
            targetSpeed = speed,
            enabled = exoPlayer.isPlaying && exoPlayer.isCurrentMediaItemSeekable &&
                exoPlayer.playbackState == Player.STATE_READY,
        ) ?: return false
        exoPlayer.setPlaybackSpeed(temporarySpeed)
        return true
    }

    override fun endTemporaryPlaybackSpeed() {
        temporaryPlaybackSpeed.end()?.let(exoPlayer::setPlaybackSpeed)
    }

    override fun selectTrack(type: PlayerTrackType, groupIndex: Int, trackIndex: Int) {
        val trackType = type.media3Type()
        val group = exoPlayer.currentTracks.groups.getOrNull(groupIndex) ?: return
        if (group.type != trackType || trackIndex !in 0 until group.length) return
        val override = TrackSelectionOverride(group.mediaTrackGroup, listOf(trackIndex))
        if (type == PlayerTrackType.AUDIO) audioOverrideActive = true else {
            textOverrideActive = true
            textTracksEnabled = true
        }
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(trackType, false)
            .clearOverridesOfType(trackType)
            .addOverride(override)
            .build()
    }

    override fun clearTrackOverride(type: PlayerTrackType) {
        val trackType = type.media3Type()
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(trackType, false)
            .clearOverridesOfType(trackType)
            .build()
        if (type == PlayerTrackType.AUDIO) audioOverrideActive = false else {
            textOverrideActive = false
            textTracksEnabled = true
        }
        updateSnapshot()
    }

    override fun disableTextTracks() {
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        textOverrideActive = false
        textTracksEnabled = false
        updateSnapshot()
    }

    override fun retry() {
        recover(exoPlayer.currentPosition)
    }

    override fun recover(positionMs: Long) {
        mutableSnapshot.update { it.copy(status = PlaybackStatus.BUFFERING, error = null) }
        val safePosition = positionMs.coerceAtLeast(0L)
        if (safePosition > 0L && exoPlayer.isCurrentMediaItemSeekable) {
            exoPlayer.seekTo(safePosition)
        }
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        updateSnapshot(PlaybackStatus.BUFFERING)
    }

    override fun pause() = exoPlayer.pause()

    override suspend fun stopForRemotePlayback() {
        endTemporaryPlaybackSpeed()
        ++selectionGeneration
        selectionJob?.cancel()
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        activeLiveRequest = null
        activeTimeshiftMode = null
        activeLocalSession = null
        stopLocalSession()
        mutableSnapshot.value = PlaybackSnapshot()
    }

    override fun setAudioActive(active: Boolean) {
        exoPlayer.setAudioAttributes(MEDIA_AUDIO_ATTRIBUTES, active)
        exoPlayer.volume = if (active) 1f else 0f
    }

    override fun stop() {
        endTemporaryPlaybackSpeed()
        ++selectionGeneration
        selectionJob?.cancel()
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        activeLiveRequest = null
        activeTimeshiftMode = null
        activeLocalSession = null
        controllerScope.launch { stopLocalSession() }
        mutableSnapshot.value = PlaybackSnapshot()
    }

    override fun release() {
        if (released) return
        released = true
        endTemporaryPlaybackSpeed()
        ++selectionGeneration
        selectionJob?.cancel()
        exoPlayer.removeListener(listener)
        exoPlayer.release()
        CoroutineScope(SupervisorJob() + ioDispatcher).launch {
            try {
                localTimeshiftManager?.stopActive()
            } finally {
                cancel()
            }
        }
        controllerScope.cancel()
    }

    private fun updateSnapshot(status: PlaybackStatus? = null) {
        mutableSnapshot.update { current ->
            current.copy(
                status = status ?: current.status,
                isPlaying = exoPlayer.isPlaying,
                shouldPlay = exoPlayer.playWhenReady,
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                durationMs = validDuration(),
                isSeekable = exoPlayer.isCurrentMediaItemSeekable,
                playbackSpeed = exoPlayer.playbackParameters.speed,
                audioTracks = readTracks(C.TRACK_TYPE_AUDIO),
                textTracks = readTracks(C.TRACK_TYPE_TEXT),
                audioOverrideActive = audioOverrideActive,
                textOverrideActive = textOverrideActive,
                textTracksEnabled = textTracksEnabled,
                mediaInfo = readMediaInfo(),
                liveTimeshift = readLiveTimeshiftState(),
            )
        }
    }

    private fun readLiveTimeshiftState(): LiveTimeshiftState {
        if (exoPlayer.mediaItemCount == 0 || exoPlayer.currentTimeline.isEmpty) {
            return LiveTimeshiftState()
        }
        val window = exoPlayer.currentTimeline.getWindow(
            exoPlayer.currentMediaItemIndex,
            Timeline.Window(),
        )
        val mode = activeTimeshiftMode ?: TimeshiftMode.NATIVE_DVR
        val facts = LiveTimelineFacts(
            hasMediaItem = true,
            isLive = exoPlayer.isCurrentMediaItemLive && window.isLive,
            isDynamic = window.isDynamic,
            isSeekable = exoPlayer.isCurrentMediaItemSeekable && window.isSeekable,
            durationMs = window.durationMs.validMediaTime(),
            defaultPositionMs = window.defaultPositionMs.validMediaTime(allowZero = true),
            currentPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
            currentLiveOffsetMs = exoPlayer.currentLiveOffset.validMediaTime(allowZero = true),
            shouldPlay = exoPlayer.playWhenReady,
            localSeekWindowReady = activeTimeshiftMode != TimeshiftMode.LOCAL_ROLLING ||
                (activeLocalSession?.state?.value as? LocalTimeshiftSessionState.Ready)
                    ?.isSeekWindowReady == true,
        )
        val state = resolveLiveTimeshiftState(facts, mode)
        recordSafeTimeshiftDiagnostic(mode, facts, state)
        return state
    }

    private fun recordSafeTimeshiftDiagnostic(
        mode: TimeshiftMode,
        facts: LiveTimelineFacts,
        state: LiveTimeshiftState,
    ) {
        if (!BuildConfig.DEBUG) return
        val localSessionState = activeLocalSession?.state?.value?.javaClass?.simpleName ?: "none"
        val finalMode = state.mode?.name ?: "UNSUPPORTED"
        val signature = listOf(
            finalMode,
            facts.isLive,
            facts.isDynamic,
            facts.isSeekable,
            facts.durationMs,
            state.status,
            localSessionState,
        ).joinToString("|")
        if (signature == lastTimeshiftDiagnosticSignature) return
        lastTimeshiftDiagnosticSignature = signature
        Log.d(
            TIMESHIFT_DIAGNOSTIC_TAG,
            "mode=$finalMode isLive=${facts.isLive} isDynamic=${facts.isDynamic} " +
                "isSeekable=${facts.isSeekable} windowDurationMs=${facts.durationMs} " +
                "currentPositionMs=${facts.currentPositionMs} liveOffsetMs=${facts.currentLiveOffsetMs} " +
                "localSessionState=$localSessionState state=${state.status}",
        )
    }

    private fun readMediaInfo(): PlaybackMediaInfo {
        val video = selectedFormat(C.TRACK_TYPE_VIDEO)
        val audio = selectedFormat(C.TRACK_TYPE_AUDIO)
        val resolution = video?.takeIf { it.width > 0 && it.height > 0 }
            ?.let { it.width.toString() + "×" + it.height }
        val frameRate = video?.frameRate?.takeIf { it > 0f }?.let {
            if (it % 1f == 0f) it.toInt().toString() + " fps"
            else String.format(Locale.US, "%.1f fps", it)
        }
        val bitrate = sequenceOf(video?.bitrate, audio?.bitrate)
            .filterNotNull()
            .firstOrNull { it > 0 }
            ?.let { (it / 1_000).toString() + " kbps" }
        return PlaybackMediaInfo(
            resolution = resolution,
            videoCodec = video?.let(::codecLabel),
            audioCodec = audio?.let(::codecLabel),
            frameRate = frameRate,
            bitrate = bitrate,
            mimeType = video?.sampleMimeType ?: audio?.sampleMimeType,
        )
    }

    private fun selectedFormat(trackType: Int): Format? = exoPlayer.currentTracks.groups
        .firstOrNull { group ->
            group.type == trackType && (0 until group.length).any(group::isTrackSelected)
        }?.let { group ->
            (0 until group.length).firstOrNull(group::isTrackSelected)?.let(group::getTrackFormat)
        }

    private fun codecLabel(format: Format): String? {
        val codec = format.codecs?.substringBefore('.')?.trim()?.takeIf(String::isNotEmpty)
        return when {
            codec?.startsWith("avc", ignoreCase = true) == true -> "H.264"
            codec?.startsWith("hev", ignoreCase = true) == true ||
                codec?.startsWith("hvc", ignoreCase = true) == true -> "HEVC"
            codec?.startsWith("vp9", ignoreCase = true) == true -> "VP9"
            codec?.startsWith("av01", ignoreCase = true) == true -> "AV1"
            codec?.startsWith("mp4a", ignoreCase = true) == true -> "AAC"
            codec?.startsWith("ac-3", ignoreCase = true) == true -> "AC-3"
            codec?.startsWith("ec-3", ignoreCase = true) == true -> "E-AC-3"
            else -> codec ?: format.sampleMimeType
        }
    }

    private fun validDuration(): Long? = exoPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0L }

    private fun Long.validMediaTime(allowZero: Boolean = false): Long? =
        takeIf { it != C.TIME_UNSET && if (allowZero) it >= 0L else it > 0L }

    private fun readTracks(trackType: Int): List<PlayerTrackOption> = buildList {
        exoPlayer.currentTracks.groups.forEachIndexed { groupIndex, group ->
            if (group.type != trackType) return@forEachIndexed
            repeat(group.length) { trackIndex ->
                val format: Format = group.getTrackFormat(trackIndex)
                if (group.isTrackSupported(trackIndex)) {
                    add(
                        PlayerTrackOption(
                            groupIndex = groupIndex,
                            trackIndex = trackIndex,
                            label = trackDisplayLabel(format.label, format.language, format.codecs, size),
                            selected = group.isTrackSelected(trackIndex),
                        ),
                    )
                }
            }
        }
    }

    private fun PlayerTrackType.media3Type(): Int = when (this) {
        PlayerTrackType.AUDIO -> C.TRACK_TYPE_AUDIO
        PlayerTrackType.TEXT -> C.TRACK_TYPE_TEXT
    }

    private companion object {
        val MEDIA_AUDIO_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        const val USER_AGENT = "TorchPlayer/1.0 Media3"
        const val NETWORK_TIMEOUT_MS = 15_000
        const val DIRECT_CAPABILITY_PROBE_TIMEOUT_MS = 8_000L
        const val LOCAL_INITIAL_BUFFER_TIMEOUT_MS = 20_000L
        const val TIMESHIFT_DIAGNOSTIC_TAG = "TorchTimeshift"
        const val TIMESHIFT_SELECTION_TAG = "TorchTimeshiftSelect"
    }
}
