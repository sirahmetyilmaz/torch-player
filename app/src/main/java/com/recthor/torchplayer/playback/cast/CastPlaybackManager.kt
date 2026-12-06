package com.recthor.torchplayer.playback.cast

import android.content.Context
import com.recthor.torchplayer.core.settings.AppLanguage
import com.recthor.torchplayer.R
import android.os.SystemClock
import android.util.Log
import androidx.media3.cast.Cast
import androidx.media3.cast.RemoteCastPlayer
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.recthor.torchplayer.playback.LivePlaybackRequest
import com.recthor.torchplayer.playback.LiveTimelineFacts
import com.recthor.torchplayer.playback.PlaybackError
import com.recthor.torchplayer.playback.PlaybackErrorType
import com.recthor.torchplayer.playback.PlaybackSnapshot
import com.recthor.torchplayer.playback.PlaybackStatus
import com.recthor.torchplayer.playback.PlayerController
import com.recthor.torchplayer.playback.PlayerTrackType
import com.recthor.torchplayer.playback.TimeshiftMode
import com.recthor.torchplayer.playback.WatchProgressPolicy
import com.recthor.torchplayer.playback.resolveLiveTimeshiftState
import com.recthor.torchplayer.BuildConfig
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
internal class CastPlaybackManager(
    context: Context,
    private val liveRelayManager: CastLiveRelaySessionManager,
) {
    private val appContext = context.applicationContext
    private val castPlaybackError get() = AppLanguage.wrap(appContext).getString(R.string.cast_playback_error)
    private val castLiveRelayError get() = AppLanguage.wrap(appContext).getString(R.string.cast_live_relay_error)
    private val cast = Cast.getSingletonInstance(appContext)
    private val remotePlayer = RemoteCastPlayer.Builder(appContext).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableState = MutableStateFlow(CastPlaybackState())
    val state: StateFlow<CastPlaybackState> = mutableState.asStateFlow()
    private val mutableRemoteSnapshot = MutableStateFlow(PlaybackSnapshot())
    internal val remoteSnapshot: StateFlow<PlaybackSnapshot> = mutableRemoteSnapshot.asStateFlow()
    private var activeController: CastAwarePlayerController? = null
    private var currentRequest: CastMediaRequest? = null
    private var progressWriter: CastProgressWriter? = null
    private var castSessionConnected = cast.currentCastSession != null
    private var remotePlaybackActive = false
    private var remoteHandoffInProgress = false
    private var pendingRemoteMediaId: String? = null
    private var explicitStopPending = false
    private var explicitRestoreDelivered = false
    private var lastProgressWriteMs = 0L
    private var progressJob: Job? = null
    private var remoteLoadTimeoutJob: Job? = null
    private var relayLoadDiagnosticActive = false
    private var remoteLoadRequested = false
    private var remoteLoadRequestedAtMs = 0L
    private var mediaItemTransitionOccurred = false
    private var relayStartupSegmentCount: Int? = null
    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) {
            // A session may exist before Torch Player has loaded anything on it. Do not change local UI yet.
        }

        override fun onSessionStarted(session: CastSession, sessionId: String) {
            castSessionConnected = true
            explicitStopPending = false
            activeController?.onCastSessionStarted()
        }

        override fun onSessionStartFailed(session: CastSession, error: Int) {
            handleSessionDisconnected()
        }

        override fun onSessionEnding(session: CastSession) = Unit
        override fun onSessionEnded(session: CastSession, error: Int) = handleSessionDisconnected()

        override fun onSessionResuming(session: CastSession, sessionId: String) {
            if (remotePlaybackActive) {
                mutableState.value = reduceCastSessionState(CastSessionEvent.CONNECTING, currentDeviceName())
            }
        }

        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
            castSessionConnected = true
            restoreOwnedRemotePlaybackIfPresent()
            updateRemoteSnapshot()
        }

        override fun onSessionResumeFailed(session: CastSession, error: Int) = handleSessionDisconnected()

        override fun onSessionSuspended(session: CastSession, reason: Int) {
            if (remotePlaybackActive || pendingRemoteMediaId != null) {
                mutableState.value = reduceCastSessionState(CastSessionEvent.SUSPENDED, currentDeviceName())
            }
        }
    }

    init {
        cast.addSessionManagerListener(sessionListener)
        remotePlayer.addListener(object : Player.Listener {
            override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) {
                if (!isRemoteDevice(deviceInfo) && (remotePlaybackActive || pendingRemoteMediaId != null)) {
                    handleSessionDisconnected()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                updateRemoteSnapshot()
                logRelayLoad("playback_state")
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) = updateRemoteSnapshot()
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = updateRemoteSnapshot()
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                restoreOwnedRemotePlaybackIfPresent()
                updateRemoteSnapshot()
                logRelayLoad("timeline")
            }

            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                mediaItemTransitionOccurred = true
                logRelayLoad("media_item_transition")
            }

            override fun onPlayerError(error: PlaybackException) {
                mutableRemoteSnapshot.value = remoteSnapshot.value.copy(
                    status = PlaybackStatus.FAILED,
                    error = PlaybackError(PlaybackErrorType.UNKNOWN, error.errorCode),
                )
                logRelayLoad("player_error")
                handleRemoteFailure(activeController)
            }
        })
        scope.launch {
            liveRelayManager.state.collect { relayState ->
                if (relayState is CastLiveRelayState.Failed &&
                    (remoteHandoffInProgress || remotePlaybackActive)
                ) {
                    handleRemoteFailure(activeController, castLiveRelayError)
                }
            }
        }
        restoreOwnedRemotePlaybackIfPresent()
    }

    fun wrap(localController: PlayerController): PlayerController =
        CastAwarePlayerController(localController, this).also(::bind)

    internal fun bind(controller: CastAwarePlayerController) {
        activeController = controller
        restoreOwnedRemotePlaybackIfPresent()
        controller.onManagerStateChanged(mutableState.value)
    }

    internal fun unbind(controller: CastAwarePlayerController) {
        if (activeController === controller) {
            activeController = null
            if (remoteHandoffInProgress && !remotePlaybackActive) {
                remoteHandoffInProgress = false
                pendingRemoteMediaId = null
                remoteLoadTimeoutJob?.cancel()
                runCatching {
                    remotePlayer.stop()
                    remotePlayer.clearMediaItems()
                }
                scope.launch { liveRelayManager.stopActive() }
                mutableState.value = reduceCastSessionState(CastSessionEvent.DISCONNECTED)
            }
        }
    }

    internal fun isRemotePlaybackActive(): Boolean = remotePlaybackActive

    internal fun remotePlayer(): Player = remotePlayer

    internal fun load(
        owner: CastAwarePlayerController,
        request: CastMediaRequest,
        startPositionMs: Long?,
        writer: CastProgressWriter?,
    ) {
        if (!isCastSupported(request.contentType)) return
        if (activeController !== owner || !castSessionConnected) return
        if (!isRemoteCastUrlAllowed(request.playbackUrl)) {
            handleRemoteFailure(owner)
            return
        }
        currentRequest = request
        progressWriter = writer
        pendingRemoteMediaId = request.mediaId
        if (relayLoadDiagnosticActive) {
            remoteLoadRequested = true
            remoteLoadRequestedAtMs = SystemClock.elapsedRealtime()
            mediaItemTransitionOccurred = false
            logRelayLoad("load_requested")
        }
        remoteLoadTimeoutJob?.cancel()
        remoteLoadTimeoutJob = scope.launch {
            delay(REMOTE_LOAD_TIMEOUT_MS)
            if (pendingRemoteMediaId == request.mediaId) {
                logRelayLoad("load_timeout")
                handleRemoteFailure(owner, if (request.contentType == CastContentType.LIVE) {
                    castLiveRelayError
                } else {
                    castPlaybackError
                })
            }
        }
        lastProgressWriteMs = SystemClock.elapsedRealtime()
        val shouldLoad = shouldLoadCastMedia(remotePlayer.currentMediaItem?.mediaId, request.mediaId)
        runCatching {
            if (shouldLoad) {
                val item = request.toMediaItem()
                if (startPositionMs == null) remotePlayer.setMediaItem(item)
                else remotePlayer.setMediaItem(item, startPositionMs)
                remotePlayer.prepare()
            }
            remotePlayer.play()
        }.onSuccess {
            updateRemoteSnapshot()
        }.onFailure {
            handleRemoteFailure(owner)
        }
    }

    internal fun markConnecting() {
        remoteHandoffInProgress = true
        mutableState.value = reduceCastSessionState(CastSessionEvent.CONNECTING, currentDeviceName())
    }

    internal suspend fun prepareRemoteRequest(
        owner: CastAwarePlayerController,
        request: CastMediaRequest,
    ): CastMediaRequest? {
        if (!isCastSupported(request.contentType)) return null
        val useRelay = shouldUseLiveCastRelay(request.contentType, request.mimeType)
        relayLoadDiagnosticActive = useRelay
        relayStartupSegmentCount = null
        remoteLoadRequested = false
        mediaItemTransitionOccurred = false
        remoteLoadRequestedAtMs = if (useRelay) SystemClock.elapsedRealtime() else 0L
        if (!useRelay) {
            liveRelayManager.stopActive()
            return request
        }
        return when (
            val result = liveRelayManager.start(
                CastLiveRelayRequest(
                    mediaId = request.mediaId,
                    upstream = com.recthor.torchplayer.playback.timeshift.TimeshiftUpstreamRequest(request.playbackUrl),
                ),
            )
        ) {
            is CastLiveRelayStartResult.Started -> {
                relayStartupSegmentCount = result.startupSegmentCount
                logRelayLoad("relay_ready")
                request.withPlaybackSource(result.endpoint, HLS_MIME_TYPE)
            }
            is CastLiveRelayStartResult.Failed -> {
                logRelayLoad("relay_start_failed")
                handleRemoteFailure(owner, castLiveRelayError)
                null
            }
            CastLiveRelayStartResult.Superseded -> null
        }
    }

    fun stopCasting() {
        if (!remotePlaybackActive && !remoteHandoffInProgress && pendingRemoteMediaId == null &&
            !liveRelayManager.hasActiveSession()
        ) return
        explicitStopPending = true
        explicitRestoreDelivered = false
        flushProgress(force = true)
        remoteLoadTimeoutJob?.cancel()
        scope.launch { liveRelayManager.stopActive() }
        val lastPosition = remotePlayer.currentPosition.coerceAtLeast(0L)
        runCatching {
            remotePlayer.stop()
            remotePlayer.clearMediaItems()
            cast.endCurrentSession(true)
        }
        activeController?.onExplicitCastStopped(lastPosition)
        explicitRestoreDelivered = activeController != null
        currentRequest = null
        progressWriter = null
        pendingRemoteMediaId = null
        remotePlaybackActive = false
        remoteHandoffInProgress = false
        mutableState.value = reduceCastSessionState(CastSessionEvent.DISCONNECTED)
    }

    private fun handleSessionDisconnected() {
        if (!castSessionConnected && !remotePlaybackActive && pendingRemoteMediaId == null) return
        val lastPosition = remotePlayer.currentPosition.coerceAtLeast(0L)
        val shouldRestoreLocal = remotePlaybackActive || remoteHandoffInProgress || pendingRemoteMediaId != null
        flushProgress(force = true)
        progressJob?.cancel()
        remoteLoadTimeoutJob?.cancel()
        scope.launch { liveRelayManager.stopActive() }
        castSessionConnected = false
        remotePlaybackActive = false
        remoteHandoffInProgress = false
        pendingRemoteMediaId = null
        val wasExplicit = explicitStopPending
        explicitStopPending = false
        mutableState.value = reduceCastSessionState(CastSessionEvent.DISCONNECTED)
        if (shouldRestoreLocal && (!wasExplicit || !explicitRestoreDelivered)) {
            activeController?.onRemoteUnavailable(lastPosition, wasExplicit)
        }
        explicitRestoreDelivered = false
        currentRequest = null
        progressWriter = null
        mutableRemoteSnapshot.value = PlaybackSnapshot()
    }

    private fun startProgressUpdates() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (isActive && remotePlaybackActive) {
                updateRemoteSnapshot()
                if (activeController == null) flushProgress(force = false)
                delay(REMOTE_POSITION_UPDATE_MS)
            }
        }
    }

    private fun flushProgress(force: Boolean) {
        val request = currentRequest ?: return
        if (request.contentType == CastContentType.LIVE) return
        val writer = progressWriter ?: return
        val snapshot = mutableRemoteSnapshot.value
        val now = SystemClock.elapsedRealtime()
        val shouldWrite = WatchProgressPolicy.shouldPersist(
            contentType = request.contentType.toPlayerContentType(),
            positionMs = snapshot.positionMs,
            durationMs = snapshot.durationMs,
            lastPersistedAtMs = lastProgressWriteMs,
            nowMs = now,
            force = force,
        )
        if (!shouldWrite) return
        lastProgressWriteMs = now
        scope.launch(Dispatchers.IO) {
            writer.write(CastProgressUpdate(snapshot.positionMs, snapshot.durationMs, force))
        }
    }

    private fun handleRemoteFailure(
        owner: CastAwarePlayerController?,
        message: String = castPlaybackError,
    ) {
        logRelayLoad("remote_failure")
        progressJob?.cancel()
        remoteLoadTimeoutJob?.cancel()
        scope.launch { liveRelayManager.stopActive() }
        pendingRemoteMediaId = null
        remotePlaybackActive = false
        remoteHandoffInProgress = false
        currentRequest = null
        progressWriter = null
        mutableState.value = reduceCastSessionState(
            CastSessionEvent.LOAD_FAILED,
            currentDeviceName(),
            message,
        )
        owner?.onRemoteLoadFailed()
        relayLoadDiagnosticActive = false
        relayStartupSegmentCount = null
    }

    private fun updateRemoteSnapshot() {
        val previousStatus = mutableRemoteSnapshot.value.status
        val state = when (remotePlayer.playbackState) {
            Player.STATE_BUFFERING -> PlaybackStatus.BUFFERING
            Player.STATE_READY -> if (remotePlayer.isPlaying) PlaybackStatus.PLAYING else PlaybackStatus.READY
            Player.STATE_ENDED -> PlaybackStatus.ENDED
            else -> PlaybackStatus.IDLE
        }
        val duration = remotePlayer.duration.takeIf { it != C.TIME_UNSET && it > 0L }
        val isLive = currentRequest?.contentType == CastContentType.LIVE
        val liveState = if (isLive && remotePlayer.isCurrentMediaItemSeekable && duration != null) {
            resolveLiveTimeshiftState(
                LiveTimelineFacts(
                    hasMediaItem = remotePlayer.currentMediaItem != null,
                    isLive = true,
                    isDynamic = true,
                    isSeekable = true,
                    durationMs = duration,
                    defaultPositionMs = duration,
                    currentPositionMs = remotePlayer.currentPosition,
                    currentLiveOffsetMs = null,
                    shouldPlay = remotePlayer.playWhenReady,
                ),
                TimeshiftMode.NATIVE_DVR,
            )
        } else {
            com.recthor.torchplayer.playback.LiveTimeshiftState()
        }
        mutableRemoteSnapshot.value = PlaybackSnapshot(
            status = state,
            isPlaying = remotePlayer.isPlaying,
            shouldPlay = remotePlayer.playWhenReady,
            positionMs = remotePlayer.currentPosition.coerceAtLeast(0L),
            durationMs = duration,
            isSeekable = remotePlayer.isCurrentMediaItemSeekable,
            playbackSpeed = remotePlayer.playbackParameters.speed,
            liveTimeshift = liveState,
            error = remotePlayer.playerError?.let {
                PlaybackError(PlaybackErrorType.UNKNOWN, it.errorCode)
            },
        )
        if (
            shouldActivateRemotePlayback(
                pendingMediaId = pendingRemoteMediaId,
                remoteMediaId = remotePlayer.currentMediaItem?.mediaId,
                remoteReady = state in setOf(PlaybackStatus.READY, PlaybackStatus.PLAYING),
            )
        ) {
            pendingRemoteMediaId = null
            remoteLoadTimeoutJob?.cancel()
            remotePlaybackActive = true
            remoteHandoffInProgress = false
            logRelayLoad("remote_ready")
            mutableState.value = reduceCastSessionState(CastSessionEvent.CONNECTED, currentDeviceName())
            startProgressUpdates()
        }
        if (state == PlaybackStatus.ENDED && previousStatus != PlaybackStatus.ENDED) {
            flushProgress(force = true)
        }
    }

    private fun restoreOwnedRemotePlaybackIfPresent() {
        if (
            !remotePlaybackActive &&
            pendingRemoteMediaId == null &&
            shouldRestoreTorchRemotePlayback(
                castSessionConnected = castSessionConnected,
                remoteMediaId = remotePlayer.currentMediaItem?.mediaId,
            )
        ) {
            remotePlaybackActive = true
            mutableState.value = reduceCastSessionState(CastSessionEvent.CONNECTED, currentDeviceName())
            startProgressUpdates()
        }
    }

    private fun currentDeviceName(): String? =
        runCatching { cast.currentCastSession?.castDevice?.friendlyName }.getOrNull()

    private fun logRelayLoad(event: String) {
        if (!BuildConfig.DEBUG || !relayLoadDiagnosticActive) return
        val elapsedMs = if (remoteLoadRequestedAtMs > 0L) {
            (SystemClock.elapsedRealtime() - remoteLoadRequestedAtMs).coerceAtLeast(0L)
        } else {
            0L
        }
        Log.d(
            LOAD_LOG_TAG,
            "event=$event " + castRelayLoadDiagnosticLine(
                relayState = liveRelayManager.state.value::class.simpleName ?: "UNKNOWN",
                remoteLoadRequested = remoteLoadRequested,
                remotePlayerState = remotePlayer.deviceInfo.playbackType,
                mediaItemTransitionOccurred = mediaItemTransitionOccurred,
                playbackState = remotePlayer.playbackState,
                playerErrorCode = remotePlayer.playerError?.errorCode,
                elapsedMs = elapsedMs,
                startupSegmentCount = relayStartupSegmentCount,
            ),
        )
    }

    private companion object {
        const val REMOTE_POSITION_UPDATE_MS = 1_000L
        const val REMOTE_LOAD_TIMEOUT_MS = 20_000L
        const val LOAD_LOG_TAG = "TorchCastRelayLoad"
        fun isRemoteDevice(info: DeviceInfo): Boolean = info.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
    }
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
internal class CastAwarePlayerController(
    private val local: PlayerController,
    private val manager: CastPlaybackManager,
) : PlayerController {
    private sealed interface LocalPlayback {
        data class Vod(val url: String) : LocalPlayback
        data class Live(val request: LivePlaybackRequest) : LocalPlayback
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableSnapshot = MutableStateFlow(local.snapshot.value)
    override val snapshot: StateFlow<PlaybackSnapshot> = mutableSnapshot.asStateFlow()
    private val mutableCastState = MutableStateFlow(manager.state.value)
    override val castState: StateFlow<CastPlaybackState> = mutableCastState.asStateFlow()
    override val isRemotePlayback: Boolean get() = mutableCastState.value.isRemote
    override val player: Player get() = if (isRemotePlayback) manager.remotePlayer() else local.player
    private var castRequest: CastMediaRequest? = null
    private var progressWriter: CastProgressWriter? = null
    private var localPlayback: LocalPlayback? = null
    private var handoffPositionMs = 0L
    private var released = false
    private var remoteFailureHandled = false
    private val handoffGeneration = AtomicLong(0L)

    init {
        scope.launch {
            local.snapshot.collect { if (!isRemotePlayback) mutableSnapshot.value = it }
        }
        scope.launch {
            manager.remoteSnapshot.collect { if (isRemotePlayback) mutableSnapshot.value = it }
        }
        scope.launch {
            manager.state.collect(::onManagerStateChanged)
        }
    }

    override fun play(url: String) {
        localPlayback = LocalPlayback.Vod(url)
        if (manager.isRemotePlaybackActive() && castRequest != null) onRemoteAvailable() else local.play(url)
    }

    override fun playLive(request: LivePlaybackRequest) {
        localPlayback = LocalPlayback.Live(request)
        if (manager.isRemotePlaybackActive() && castRequest != null) onRemoteAvailable() else local.playLive(request)
    }

    override fun configureCast(request: CastMediaRequest, progressWriter: CastProgressWriter?) {
        if (isCastSupported(request.contentType)) {
            castRequest = request
            this.progressWriter = progressWriter
        } else {
            castRequest = null
            this.progressWriter = null
        }
    }

    internal fun onRemoteAvailable() {
        val request = castRequest ?: return
        if (released || !isCastSupported(request.contentType)) return
        val generation = handoffGeneration.incrementAndGet()
        remoteFailureHandled = false
        handoffPositionMs = local.snapshot.value.positionMs.coerceAtLeast(0L)
        manager.markConnecting()
        scope.launch {
            local.stopForRemotePlayback()
            if (released || generation != handoffGeneration.get()) return@launch
            val preparedRequest = manager.prepareRemoteRequest(this@CastAwarePlayerController, request)
                ?: return@launch
            if (released || generation != handoffGeneration.get()) return@launch
            manager.load(
                this@CastAwarePlayerController,
                preparedRequest,
                castStartPosition(preparedRequest.contentType, handoffPositionMs),
                progressWriter,
            )
        }
    }

    internal fun onCastSessionStarted() {
        if (castRequest != null && localPlayback != null && !released) onRemoteAvailable()
    }

    internal fun onRemoteLoadFailed() {
        if (released || remoteFailureHandled) return
        remoteFailureHandled = true
        restoreLocal(handoffPositionMs, playWhenReady = true)
    }

    internal fun onRemoteUnavailable(lastRemotePositionMs: Long, explicit: Boolean) {
        if (released) return
        restoreLocal(lastRemotePositionMs, playWhenReady = !explicit)
    }

    internal fun onExplicitCastStopped(lastRemotePositionMs: Long) {
        if (!released) restoreLocal(lastRemotePositionMs, playWhenReady = false)
    }

    internal fun onManagerStateChanged(state: CastPlaybackState) {
        mutableCastState.value = state
        mutableSnapshot.value = if (state.isRemote) manager.remoteSnapshot.value else local.snapshot.value
    }

    private fun restoreLocal(positionMs: Long, playWhenReady: Boolean) {
        handoffGeneration.incrementAndGet()
        when (val playback = localPlayback) {
            is LocalPlayback.Live -> local.playLive(playback.request)
            is LocalPlayback.Vod -> {
                local.play(playback.url)
                if (positionMs > 0L) {
                    scope.launch {
                        while (isActive) {
                            val status = local.snapshot.value.status
                            if (status in setOf(PlaybackStatus.READY, PlaybackStatus.PLAYING, PlaybackStatus.PAUSED)) {
                                local.seekTo(positionMs)
                                if (!playWhenReady) local.pause()
                                break
                            }
                            if (status == PlaybackStatus.FAILED) break
                            delay(100L)
                        }
                    }
                } else if (!playWhenReady) {
                    local.pause()
                }
            }
            null -> Unit
        }
    }

    private fun activePlayer(): Player = if (isRemotePlayback) manager.remotePlayer() else local.player

    override fun togglePlayPause() {
        if (isRemotePlayback) {
            activePlayer().let { if (it.isPlaying) it.pause() else it.play() }
        } else local.togglePlayPause()
    }

    override fun seekTo(positionMs: Long) {
        if (isRemotePlayback) activePlayer().seekTo(positionMs.coerceAtLeast(0L)) else local.seekTo(positionMs)
    }

    override fun seekBy(deltaMs: Long) {
        if (isRemotePlayback) activePlayer().seekTo((activePlayer().currentPosition + deltaMs).coerceAtLeast(0L))
        else local.seekBy(deltaMs)
    }

    override fun goLive() {
        if (isRemotePlayback) activePlayer().seekToDefaultPosition() else local.goLive()
    }

    override fun updatePosition() {
        if (isRemotePlayback) mutableSnapshot.value = manager.remoteSnapshot.value else local.updatePosition()
    }

    override fun setPlaybackSpeed(speed: Float) {
        if (isRemotePlayback) activePlayer().setPlaybackSpeed(speed) else local.setPlaybackSpeed(speed)
    }

    override fun beginTemporaryPlaybackSpeed(speed: Float): Boolean =
        if (isRemotePlayback) false else local.beginTemporaryPlaybackSpeed(speed)

    override fun endTemporaryPlaybackSpeed() {
        if (!isRemotePlayback) local.endTemporaryPlaybackSpeed()
    }

    override fun selectTrack(type: PlayerTrackType, groupIndex: Int, trackIndex: Int) {
        if (!isRemotePlayback) local.selectTrack(type, groupIndex, trackIndex)
    }

    override fun clearTrackOverride(type: PlayerTrackType) {
        if (!isRemotePlayback) local.clearTrackOverride(type)
    }

    override fun disableTextTracks() {
        if (!isRemotePlayback) local.disableTextTracks()
    }

    override fun retry() {
        if (isRemotePlayback) onRemoteAvailable() else local.retry()
    }

    override fun recover(positionMs: Long) {
        if (isRemotePlayback) onRemoteAvailable() else local.recover(positionMs)
    }

    override fun pause() {
        if (isRemotePlayback) manager.remotePlayer().pause() else local.pause()
    }

    override suspend fun stopForRemotePlayback() = local.stopForRemotePlayback()

    override fun stopCasting() = manager.stopCasting()

    override fun setAudioActive(active: Boolean) {
        if (!isRemotePlayback) local.setAudioActive(active)
    }

    override fun stop() {
        if (isRemotePlayback) manager.stopCasting() else local.stop()
    }

    override fun release() {
        if (released) return
        released = true
        handoffGeneration.incrementAndGet()
        manager.unbind(this)
        local.release()
        scope.cancel()
    }
}

private fun CastContentType.toPlayerContentType() = when (this) {
    CastContentType.LIVE -> com.recthor.torchplayer.playback.PlayerContentType.LIVE
    CastContentType.MOVIE -> com.recthor.torchplayer.playback.PlayerContentType.MOVIE
    CastContentType.EPISODE -> com.recthor.torchplayer.playback.PlayerContentType.EPISODE
}
