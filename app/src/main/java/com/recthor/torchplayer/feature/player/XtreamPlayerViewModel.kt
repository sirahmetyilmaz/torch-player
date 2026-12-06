package com.recthor.torchplayer.feature.player

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.recthor.torchplayer.data.repository.XtreamRepository
import com.recthor.torchplayer.data.local.EpgNowNext
import com.recthor.torchplayer.data.epg.epgMinuteClock
import com.recthor.torchplayer.data.m3u.ContentType
import com.recthor.torchplayer.playback.PlayerController
import com.recthor.torchplayer.playback.PlayerContentType
import com.recthor.torchplayer.playback.LivePlaybackRequest
import com.recthor.torchplayer.playback.LiveSourceType
import com.recthor.torchplayer.playback.liveStreamFormatHint
import com.recthor.torchplayer.playback.LiveBrowseContext
import com.recthor.torchplayer.playback.LiveChannelDirection
import com.recthor.torchplayer.playback.MultiviewChannelIdentity
import com.recthor.torchplayer.playback.PlaybackRecoveryUiState
import com.recthor.torchplayer.playback.PlaybackSnapshot
import com.recthor.torchplayer.playback.PlaybackStatus
import com.recthor.torchplayer.playback.WatchProgressContentType
import com.recthor.torchplayer.playback.WatchProgressPolicy
import com.recthor.torchplayer.playback.shouldReplacePersistedProgress
import com.recthor.torchplayer.playback.cast.CastContentType
import com.recthor.torchplayer.playback.cast.CastMediaMetadata
import com.recthor.torchplayer.playback.cast.CastMediaRequest
import com.recthor.torchplayer.playback.cast.CastProgressWriter
import com.recthor.torchplayer.playback.cast.castMimeType
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.map
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

@OptIn(ExperimentalCoroutinesApi::class)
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
    private val favoriteIdentity = MutableStateFlow(target.initialFavoriteIdentity())
    override val isFavorite: StateFlow<Boolean> = favoriteIdentity.flatMapLatest { identity ->
        if (identity == null) flowOf(false) else repository
            .observeFavorite(identity.profileId, identity.type, identity.contentId)
            .map { it?.isFavorite == true }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    override val epgNowNext: StateFlow<EpgNowNext?> = if (target is XtreamPlaybackTarget.Live) {
        combine(currentLiveId.filterNotNull(), epgMinuteClock()) { streamId, nowMs -> streamId to nowMs }
            .flatMapLatest { (streamId, nowMs) -> repository.observeLiveEpg(target.profileId, streamId, nowMs) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    } else {
        MutableStateFlow<EpgNowNext?>(null).asStateFlow()
    }
    override val multiviewEntry: StateFlow<MultiviewChannelIdentity?> = if (target is XtreamPlaybackTarget.Live) {
        currentLiveId.map { streamId ->
            streamId?.let { MultiviewChannelIdentity(target.profileId, LiveSourceType.XTREAM, it) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    } else {
        MutableStateFlow<MultiviewChannelIdentity?>(null).asStateFlow()
    }
    override val liveChannelList: Flow<PagingData<LiveChannelListEntry>> = if (target is XtreamPlaybackTarget.Live) {
        repository.pagedLive(
            profileId = target.profileId,
            categoryId = liveContext.categoryKey,
            search = "",
            favorites = liveContext.favorites,
        ).map { page ->
            page.map { LiveChannelListEntry(it.providerStreamId, it.name, it.imageUrl, it.currentProgramTitle) }
        }.cachedIn(viewModelScope)
    } else {
        emptyFlow()
    }
    override val currentLiveChannelId: StateFlow<Long?> = currentLiveId.asStateFlow()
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
                configureCast(playback)
                if (target is XtreamPlaybackTarget.Episode) {
                    favoriteIdentity.value = repository.episodeSeriesId(target.profileId, target.episodeId)?.let {
                        FavoriteIdentity(target.profileId, ContentType.SERIES, it)
                    }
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
                    pendingPlayback = PendingPlayback(
                        playback.url,
                        resumePosition,
                        playback.containerExtension,
                    )
                    mutableResumePrompt.value = ResumePlaybackPrompt(resumePosition)
                } else {
                    startPlayback(
                        PendingPlayback(playback.url, 0L, playback.containerExtension),
                        0L,
                    )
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
    override fun toggleFavorite() {
        val identity = favoriteIdentity.value ?: return
        viewModelScope.launch {
            repository.toggleFavorite(identity.profileId, identity.type, identity.contentId, !isFavorite.value)
        }
    }
    override fun resumePlayback() {
        val pending = pendingPlayback ?: return
        startPlayback(pending, pending.resumePositionMs)
    }

    override fun restartPlayback() {
        val pending = pendingPlayback ?: return
        scheduleProgressReset(durable = true)
        startPlayback(pending, 0L)
    }

    private fun changeLiveChannel(direction: LiveChannelDirection) {
        val liveTarget = target as? XtreamPlaybackTarget.Live ?: return
        val currentId = currentLiveId.value ?: liveTarget.streamId
        switchLiveChannel(liveTarget) {
            repository.adjacentLive(liveTarget.profileId, currentId, liveContext, direction)
                ?.let { it.providerStreamId to it.name.takeIf(String::isNotBlank) }
        }
    }

    override fun selectLiveChannel(id: Long) {
        val liveTarget = target as? XtreamPlaybackTarget.Live ?: return
        if (id == (currentLiveId.value ?: liveTarget.streamId)) return
        switchLiveChannel(liveTarget) { id to null }
    }

    override fun jumpToChannelNumber(number: Int) {
        val liveTarget = target as? XtreamPlaybackTarget.Live ?: return
        val currentId = currentLiveId.value ?: liveTarget.streamId
        switchLiveChannel(liveTarget) {
            repository.liveByNumber(liveTarget.profileId, number)
                ?.takeIf { it.providerStreamId != currentId }
                ?.let { it.providerStreamId to it.name.takeIf(String::isNotBlank) }
        }
    }

    override fun lastLiveChannel() {
        val previous = previousLiveId ?: return
        selectLiveChannel(previous)
    }

    private var previousLiveId: Long? = null

    /** [resolve] yields the stream id to play plus an optional display name for the overlay. */
    private fun switchLiveChannel(
        liveTarget: XtreamPlaybackTarget.Live,
        resolve: suspend () -> Pair<Long, String?>?,
    ) {
        val generation = ++selectionGeneration
        channelChangeJob?.cancel()
        channelChangeJob = viewModelScope.launch {
            val (streamId, name) = resolve() ?: return@launch
            val playback = repository.livePlayback(liveTarget.profileId, streamId)
            if (generation != selectionGeneration) return@launch
            recoveryManager.onMediaChanged()
            previousLiveId = currentLiveId.value ?: liveTarget.streamId
            currentLiveId.value = streamId
            favoriteIdentity.value = FavoriteIdentity(liveTarget.profileId, ContentType.LIVE, streamId)
            mutableTitle.value = playback.title
            mutableChannelChange.value = ChannelChangeUiState(name ?: playback.title, playback.artworkUrl)
            recordRecentLiveChannel(streamId)
            configureCast(playback, streamId)
            controller.playLive(
                LivePlaybackRequest(
                    url = playback.url,
                    profileId = liveTarget.profileId,
                    channelId = streamId.toString(),
                    sourceType = LiveSourceType.XTREAM,
                    formatHint = liveStreamFormatHint(playback.containerExtension),
                ),
            )
            delay(CHANNEL_CHANGE_FEEDBACK_MS)
            if (generation == selectionGeneration) mutableChannelChange.value = null
        }
    }

    override fun onAppBackgrounded() {
        persistProgress(controller.snapshot.value, force = true, durable = true)
        if (!controller.isRemotePlayback) controller.pause()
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
        if (target is XtreamPlaybackTarget.Live) {
            recordRecentLiveChannel(currentLiveId.value ?: target.streamId)
        }
        if (target is XtreamPlaybackTarget.Live) {
            controller.playLive(
                LivePlaybackRequest(
                    url = playback.url,
                    profileId = target.profileId,
                    channelId = (currentLiveId.value ?: target.streamId).toString(),
                    sourceType = LiveSourceType.XTREAM,
                    formatHint = liveStreamFormatHint(playback.containerExtension),
                ),
            )
        } else {
            controller.play(playback.url)
        }
    }

    private fun configureCast(
        playback: com.recthor.torchplayer.data.repository.XtreamPlayback,
        liveStreamId: Long? = null,
    ) {
        val castType = when (target) {
            is XtreamPlaybackTarget.Live -> CastContentType.LIVE
            is XtreamPlaybackTarget.Movie -> CastContentType.MOVIE
            is XtreamPlaybackTarget.Episode -> CastContentType.EPISODE
        }
        val contentId = when (target) {
            is XtreamPlaybackTarget.Live -> liveStreamId ?: currentLiveId.value ?: target.streamId
            is XtreamPlaybackTarget.Movie -> target.streamId
            is XtreamPlaybackTarget.Episode -> target.episodeId
        }
        val profileId = when (target) {
            is XtreamPlaybackTarget.Live -> target.profileId
            is XtreamPlaybackTarget.Movie -> target.profileId
            is XtreamPlaybackTarget.Episode -> target.profileId
        }
        val writer = progressIdentity?.let { identity ->
            CastProgressWriter { update ->
                repository.saveWatchProgress(
                    identity.profileId,
                    identity.type,
                    identity.contentId,
                    update.positionMs,
                    update.durationMs,
                )
            }
        }
        controller.configureCast(
            CastMediaRequest(
                mediaId = "torch:xtream:$profileId:${castType.name}:$contentId",
                playbackUrl = playback.url,
                mimeType = castMimeType(
                    contentType = castType,
                    extension = playback.containerExtension,
                    liveFormat = liveStreamFormatHint(playback.containerExtension),
                ),
                contentType = castType,
                metadata = CastMediaMetadata(
                    title = playback.title,
                    subtitle = playback.seriesTitle?.let { series ->
                        listOfNotNull(
                            series,
                            playback.seasonNumber?.let { "Sezon $it" },
                            playback.episodeNumber?.let { "Bölüm $it" },
                        ).joinToString(" · ")
                    },
                    artworkUrl = playback.artworkUrl,
                    seriesTitle = playback.seriesTitle,
                    seasonNumber = playback.seasonNumber,
                    episodeNumber = playback.episodeNumber,
                ),
            ),
            writer,
        )
    }

    private fun recordRecentLiveChannel(streamId: Long) {
        val liveTarget = target as? XtreamPlaybackTarget.Live ?: return
        viewModelScope.launch(Dispatchers.IO) {
            repository.recordRecentLiveChannel(liveTarget.profileId, streamId)
        }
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
        if (!shouldReplacePersistedProgress(playbackStarted, snapshot.positionMs, snapshot.durationMs)) return
        val now = SystemClock.elapsedRealtime()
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

private data class PendingPlayback(
    val url: String,
    val resumePositionMs: Long,
    val containerExtension: String?,
)

private data class FavoriteIdentity(val profileId: Long, val type: ContentType, val contentId: Long)

private fun XtreamPlaybackTarget.initialFavoriteIdentity(): FavoriteIdentity? = when (this) {
    is XtreamPlaybackTarget.Live -> FavoriteIdentity(profileId, ContentType.LIVE, streamId)
    is XtreamPlaybackTarget.Movie -> FavoriteIdentity(profileId, ContentType.MOVIE, streamId)
    is XtreamPlaybackTarget.Episode -> null
}

private fun XtreamPlaybackTarget.progressIdentity(): ProgressIdentity? = when (this) {
    is XtreamPlaybackTarget.Live -> null
    is XtreamPlaybackTarget.Movie -> ProgressIdentity(profileId, WatchProgressContentType.MOVIE, streamId)
    is XtreamPlaybackTarget.Episode -> ProgressIdentity(profileId, WatchProgressContentType.EPISODE, episodeId)
}
