package com.iptvplayerrec.feature.player

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.iptvplayerrec.data.repository.XtreamRepository
import com.iptvplayerrec.playback.PlayerController
import com.iptvplayerrec.playback.PlayerContentType
import com.iptvplayerrec.playback.LiveBrowseContext
import com.iptvplayerrec.playback.LiveChannelDirection
import com.iptvplayerrec.playback.PlaybackRecoveryUiState
import com.iptvplayerrec.playback.PlaybackSnapshot
import com.iptvplayerrec.playback.PlaybackStatus
import com.iptvplayerrec.playback.WatchProgressContentType
import com.iptvplayerrec.playback.WatchProgressPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

class XtreamPlayerViewModel(
    override val controller: PlayerController,
    private val repository: XtreamRepository,
    private val target: XtreamPlaybackTarget,
    private val liveContext: LiveBrowseContext = LiveBrowseContext(),
) : ViewModel(), PlayerScreenViewModel {
    private val mutableTitle = MutableStateFlow<String?>(null)
    override val title: StateFlow<String?> = mutableTitle.asStateFlow()
    override val contentType = MutableStateFlow(
        when (target) {
            is XtreamPlaybackTarget.Live -> PlayerContentType.LIVE
            is XtreamPlaybackTarget.Movie -> PlayerContentType.MOVIE
            is XtreamPlaybackTarget.Episode -> PlayerContentType.EPISODE
        },
    ).asStateFlow()
    private val mutablePreviousEpisodeId = MutableStateFlow<Long?>(null)
    override val previousEpisodeId: StateFlow<Long?> = mutablePreviousEpisodeId.asStateFlow()
    private val mutableNextEpisodeId = MutableStateFlow<Long?>(null)
    override val nextEpisodeId: StateFlow<Long?> = mutableNextEpisodeId.asStateFlow()
    private val recoveryManager = PlayerRecoveryManager(viewModelScope, controller)
    override val recoveryState: StateFlow<PlaybackRecoveryUiState> = recoveryManager.state
    private val mutableChannelChange = MutableStateFlow<ChannelChangeUiState?>(null)
    override val channelChange: StateFlow<ChannelChangeUiState?> = mutableChannelChange.asStateFlow()
    private val mutableResumePrompt = MutableStateFlow<ResumePlaybackPrompt?>(null)
    override val resumePrompt: StateFlow<ResumePlaybackPrompt?> = mutableResumePrompt.asStateFlow()
    private val currentLiveId = MutableStateFlow((target as? XtreamPlaybackTarget.Live)?.streamId)
    private var channelChangeJob: Job? = null
    private var selectionGeneration = 0L
    private val progressIdentity = target.progressIdentity()
    private val progressWriteMutex = Mutex()
    private var progressWriteSequence = 0L
    private var lastPersistedAtMs = 0L
    private var lastPersistedPositionMs = -1L
    private var playbackStarted = false
    private var pendingPlayback: PendingPlayback? = null
    private var pendingInitialSeekMs: Long? = null

    init {
        viewModelScope.launch {
            val generation = ++selectionGeneration
            runCatching {
                val playback = when (target) {
                    is XtreamPlaybackTarget.Live -> repository.livePlayback(target.profileId, target.streamId)
                    is XtreamPlaybackTarget.Movie -> repository.moviePlayback(target.profileId, target.streamId)
                    is XtreamPlaybackTarget.Episode -> repository.episodePlayback(target.profileId, target.episodeId)
                }
                if (generation != selectionGeneration) return@runCatching
                mutableTitle.value = playback.title
                if (target is XtreamPlaybackTarget.Episode) {
                    val neighbors = repository.episodeNeighbors(target.profileId, target.episodeId)
                    mutablePreviousEpisodeId.value = neighbors.previousEpisodeId
                    mutableNextEpisodeId.value = neighbors.nextEpisodeId
                }
                val resumePosition = progressIdentity?.let { identity ->
                    repository.observeWatchProgress(identity.profileId, identity.type, identity.contentId)
                        .first()
                        ?.takeUnless { it.isCompleted }
                        ?.let { WatchProgressPolicy.resumePosition(it.positionMs, it.durationMs) }
                }
                if (resumePosition != null) {
                    pendingPlayback = PendingPlayback(playback.url, resumePosition)
                    mutableResumePrompt.value = ResumePlaybackPrompt(resumePosition)
                } else {
                    startPlayback(PendingPlayback(playback.url, 0L), 0L)
                }
            }
        }
        if (progressIdentity != null) {
            viewModelScope.launch {
                controller.snapshot.collect { snapshot ->
                    applyPendingInitialSeek(snapshot)
                    when (snapshot.status) {
                        PlaybackStatus.PLAYING -> persistProgress(snapshot, force = false)
                        PlaybackStatus.PAUSED,
                        PlaybackStatus.ENDED,
                        -> persistProgress(snapshot, force = true)
                        else -> Unit
                    }
                }
            }
        }
    }

    override fun previousLiveChannel() = changeLiveChannel(LiveChannelDirection.PREVIOUS)
    override fun nextLiveChannel() = changeLiveChannel(LiveChannelDirection.NEXT)
    override fun onUserSeek() = recoveryManager.onUserSeek()
    override fun retryManually() = recoveryManager.retryManually()
    override fun resumePlayback() {
        val pending = pendingPlayback ?: return
        startPlayback(pending, pending.resumePositionMs)
    }

    override fun restartPlayback() {
        val pending = pendingPlayback ?: return
        scheduleProgressReset(durable = false)
        startPlayback(pending, 0L)
    }

    private fun changeLiveChannel(direction: LiveChannelDirection) {
        val liveTarget = target as? XtreamPlaybackTarget.Live ?: return
        val currentId = currentLiveId.value ?: liveTarget.streamId
        val generation = ++selectionGeneration
        channelChangeJob?.cancel()
        channelChangeJob = viewModelScope.launch {
            val adjacent = repository.adjacentLive(liveTarget.profileId, currentId, liveContext, direction)
                ?: return@launch
            val playback = repository.livePlayback(liveTarget.profileId, adjacent.providerStreamId)
            if (generation != selectionGeneration) return@launch
            recoveryManager.onMediaChanged()
            currentLiveId.value = adjacent.providerStreamId
            mutableTitle.value = playback.title
            mutableChannelChange.value = ChannelChangeUiState(adjacent.name, adjacent.streamIcon)
            controller.play(playback.url)
            delay(CHANNEL_CHANGE_FEEDBACK_MS)
            if (generation == selectionGeneration) mutableChannelChange.value = null
        }
    }

    override fun onAppBackgrounded() {
        persistProgress(controller.snapshot.value, force = true, durable = true)
        controller.pause()
    }

    override fun onPictureInPictureChanged(isInPictureInPicture: Boolean) {
        if (isInPictureInPicture) {
            persistProgress(controller.snapshot.value, force = true, durable = true)
        }
    }

    override fun onPlayerLeaving() {
        persistProgress(controller.snapshot.value, force = true, durable = true)
    }

    override fun onCleared() {
        persistProgress(controller.snapshot.value, force = true, durable = true)
        recoveryManager.cancel()
        controller.release()
    }

    private fun startPlayback(playback: PendingPlayback, startPositionMs: Long) {
        pendingPlayback = null
        mutableResumePrompt.value = null
        playbackStarted = true
        pendingInitialSeekMs = startPositionMs.takeIf { it > 0L }
        recoveryManager.onMediaChanged()
        controller.play(playback.url)
    }

    private fun applyPendingInitialSeek(snapshot: PlaybackSnapshot) {
        val savedPosition = pendingInitialSeekMs ?: return
        when (snapshot.status) {
            PlaybackStatus.READY,
            PlaybackStatus.PLAYING,
            PlaybackStatus.PAUSED,
            -> Unit
            else -> return
        }
        val actualDuration = snapshot.durationMs ?: return
        pendingInitialSeekMs = null
        WatchProgressPolicy.resumePosition(savedPosition, actualDuration)?.let { safePosition ->
            recoveryManager.onUserSeek()
            controller.seekTo(safePosition)
        }
    }

    private fun persistProgress(
        snapshot: PlaybackSnapshot,
        force: Boolean,
        durable: Boolean = false,
    ) {
        val identity = progressIdentity ?: return
        if (!playbackStarted) return
        val now = SystemClock.elapsedRealtime()
        if (!WatchProgressPolicy.isMeaningful(snapshot.positionMs, snapshot.durationMs)) {
            if (force && snapshot.positionMs < WatchProgressPolicy.MIN_MEANINGFUL_POSITION_MS) {
                scheduleProgressReset(durable)
            }
            return
        }
        if (!WatchProgressPolicy.shouldPersist(
                contentType = contentType.value,
                positionMs = snapshot.positionMs,
                durationMs = snapshot.durationMs,
                lastPersistedAtMs = lastPersistedAtMs,
                nowMs = now,
                force = force,
            )
        ) return
        if (now - lastPersistedAtMs < DUPLICATE_WRITE_WINDOW_MS &&
            abs(snapshot.positionMs - lastPersistedPositionMs) < DUPLICATE_POSITION_DELTA_MS
        ) return
        lastPersistedAtMs = now
        lastPersistedPositionMs = snapshot.positionMs
        val sequence = ++progressWriteSequence
        val writeContext = if (durable) NonCancellable + Dispatchers.IO else Dispatchers.IO
        viewModelScope.launch(writeContext) {
            progressWriteMutex.withLock {
                if (sequence != progressWriteSequence) return@withLock
                repository.saveWatchProgress(
                    identity.profileId,
                    identity.type,
                    identity.contentId,
                    snapshot.positionMs,
                    snapshot.durationMs,
                )
            }
        }
    }

    private fun scheduleProgressReset(durable: Boolean) {
        val identity = progressIdentity ?: return
        val sequence = ++progressWriteSequence
        lastPersistedAtMs = SystemClock.elapsedRealtime()
        lastPersistedPositionMs = 0L
        val writeContext = if (durable) NonCancellable + Dispatchers.IO else Dispatchers.IO
        viewModelScope.launch(writeContext) {
            progressWriteMutex.withLock {
                if (sequence != progressWriteSequence) return@withLock
                repository.resetWatchProgress(identity.profileId, identity.type, identity.contentId)
            }
        }
    }

    class Factory(
        private val controllerProvider: () -> PlayerController,
        private val repository: XtreamRepository,
        private val target: XtreamPlaybackTarget,
        private val liveContext: LiveBrowseContext = LiveBrowseContext(),
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            XtreamPlayerViewModel(controllerProvider(), repository, target, liveContext) as T
    }

    private companion object {
        const val CHANNEL_CHANGE_FEEDBACK_MS = 1_200L
        const val DUPLICATE_WRITE_WINDOW_MS = 1_000L
        const val DUPLICATE_POSITION_DELTA_MS = 1_000L
    }
}

sealed interface XtreamPlaybackTarget {
    data class Live(val profileId: Long, val streamId: Long) : XtreamPlaybackTarget
    data class Movie(val profileId: Long, val streamId: Long) : XtreamPlaybackTarget
    data class Episode(val profileId: Long, val episodeId: Long) : XtreamPlaybackTarget
}

private data class ProgressIdentity(
    val profileId: Long,
    val type: WatchProgressContentType,
    val contentId: Long,
)

private data class PendingPlayback(val url: String, val resumePositionMs: Long)

private fun XtreamPlaybackTarget.progressIdentity(): ProgressIdentity? = when (this) {
    is XtreamPlaybackTarget.Live -> null
    is XtreamPlaybackTarget.Movie -> ProgressIdentity(profileId, WatchProgressContentType.MOVIE, streamId)
    is XtreamPlaybackTarget.Episode -> ProgressIdentity(profileId, WatchProgressContentType.EPISODE, episodeId)
}
