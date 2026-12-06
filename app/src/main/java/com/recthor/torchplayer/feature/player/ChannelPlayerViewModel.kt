package com.recthor.torchplayer.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.recthor.torchplayer.data.local.ChannelEntity
import com.recthor.torchplayer.data.local.EpgNowNext
import com.recthor.torchplayer.data.epg.epgMinuteClock
import com.recthor.torchplayer.data.repository.PlaylistRepository
import com.recthor.torchplayer.playback.PlayerController
import com.recthor.torchplayer.playback.PlayerContentType
import com.recthor.torchplayer.playback.LivePlaybackRequest
import com.recthor.torchplayer.playback.LiveSourceType
import com.recthor.torchplayer.playback.LiveBrowseContext
import com.recthor.torchplayer.playback.LiveChannelDirection
import com.recthor.torchplayer.playback.MultiviewChannelIdentity
import com.recthor.torchplayer.playback.PlaybackRecoveryUiState
import com.recthor.torchplayer.playback.classifyLiveStream
import com.recthor.torchplayer.playback.cast.CastContentType
import com.recthor.torchplayer.playback.cast.CastMediaMetadata
import com.recthor.torchplayer.playback.cast.CastMediaRequest
import com.recthor.torchplayer.playback.cast.castMimeType
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.map
import com.recthor.torchplayer.data.m3u.ContentType
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

interface PlayerScreenViewModel {
    val controller: PlayerController
    val title: StateFlow<String?>
    val contentType: StateFlow<PlayerContentType>
    val previousEpisodeId: StateFlow<Long?>
    val nextEpisodeId: StateFlow<Long?>
    val recoveryState: StateFlow<PlaybackRecoveryUiState>
    val channelChange: StateFlow<ChannelChangeUiState?>
    val resumePrompt: StateFlow<ResumePlaybackPrompt?>
    val isFavorite: StateFlow<Boolean>
    val epgNowNext: StateFlow<EpgNowNext?>
    val multiviewEntry: StateFlow<MultiviewChannelIdentity?>
    /** Live channels of the browse context playback was started from (empty for VOD). */
    val liveChannelList: Flow<PagingData<LiveChannelListEntry>>
    val currentLiveChannelId: StateFlow<Long?>
    fun previousLiveChannel()
    fun nextLiveChannel()
    fun selectLiveChannel(id: Long)
    /** Remote number entry (1-based channel number). */
    fun jumpToChannelNumber(number: Int)
    /** Back to the channel watched before the current one. */
    fun lastLiveChannel()
    fun onUserSeek()
    fun retryManually()
    fun toggleFavorite()
    fun onAppBackgrounded()
    fun onPictureInPictureChanged(isInPictureInPicture: Boolean)
    fun resumePlayback()
    fun restartPlayback()
    fun onPlayerLeaving()
}

data class ResumePlaybackPrompt(val positionMs: Long)

@OptIn(ExperimentalCoroutinesApi::class)
class ChannelPlayerViewModel(
    override val controller: PlayerController,
    private val repository: PlaylistRepository,
    channelId: Long,
    private val liveContext: LiveBrowseContext = LiveBrowseContext(),
) : ViewModel(), PlayerScreenViewModel {
    private val currentChannelId = MutableStateFlow(channelId)
    val channel: StateFlow<ChannelEntity?> = currentChannelId.flatMapLatest(repository::observeChannel)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    override val title: StateFlow<String?> = channel.map { it?.name }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    override val contentType: StateFlow<PlayerContentType> = channel.map { selected ->
        when (selected?.contentType) {
            "MOVIE" -> PlayerContentType.MOVIE
            "SERIES" -> PlayerContentType.EPISODE
            else -> PlayerContentType.LIVE
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlayerContentType.LIVE)
    override val previousEpisodeId = kotlinx.coroutines.flow.MutableStateFlow<Long?>(null)
    override val nextEpisodeId = kotlinx.coroutines.flow.MutableStateFlow<Long?>(null)
    private val recoveryManager = PlayerRecoveryManager(viewModelScope, controller)
    override val recoveryState: StateFlow<PlaybackRecoveryUiState> = recoveryManager.state
    private val mutableChannelChange = MutableStateFlow<ChannelChangeUiState?>(null)
    override val channelChange: StateFlow<ChannelChangeUiState?> = mutableChannelChange.asStateFlow()
    override val resumePrompt = MutableStateFlow<ResumePlaybackPrompt?>(null).asStateFlow()
    override val isFavorite: StateFlow<Boolean> = currentChannelId
        .flatMapLatest(repository::observeChannelFavorite)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    override val epgNowNext: StateFlow<EpgNowNext?> = combine(
        currentChannelId,
        epgMinuteClock(),
    ) { selectedId, nowMs -> selectedId to nowMs }
        .flatMapLatest { (selectedId, nowMs) -> repository.observeChannelEpg(selectedId, nowMs) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    override val multiviewEntry: StateFlow<MultiviewChannelIdentity?> = channel.map { selected ->
        selected?.takeIf { it.contentType in LIVE_CONTENT_TYPES }?.let {
            MultiviewChannelIdentity(it.profileId, LiveSourceType.M3U, it.id)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    override val liveChannelList: Flow<PagingData<LiveChannelListEntry>> = channel.filterNotNull()
        .map { it.profileId }
        .distinctUntilChanged()
        .flatMapLatest { profileId ->
            repository.pagedChannels(
                profileId = profileId,
                contentType = ContentType.LIVE,
                category = liveContext.categoryKey,
                search = "",
                favoriteOnly = liveContext.favorites,
            )
        }
        .map { page ->
            page.map { LiveChannelListEntry(it.id, it.name, it.logoUrl, it.currentProgramTitle) }
        }
        .cachedIn(viewModelScope)
    override val currentLiveChannelId: StateFlow<Long?> = currentChannelId.asStateFlow()
    private var channelChangeJob: Job? = null
    private var selectionGeneration = 0L

    init {
        viewModelScope.launch {
            val generation = ++selectionGeneration
            val selected = channel.filterNotNull().first()
            if (generation != selectionGeneration) return@launch
            recoveryManager.onMediaChanged()
            recordRecentLiveChannel(selected)
            playChannel(selected)
        }
    }

    override fun previousLiveChannel() = changeLiveChannel(LiveChannelDirection.PREVIOUS)
    override fun nextLiveChannel() = changeLiveChannel(LiveChannelDirection.NEXT)
    override fun onUserSeek() = recoveryManager.onUserSeek()
    override fun retryManually() = recoveryManager.retryManually()
    override fun toggleFavorite() {
        val selected = channel.value ?: return
        viewModelScope.launch {
            repository.setFavorite(selected.profileId, selected.providerKey, !isFavorite.value)
        }
    }

    private fun changeLiveChannel(direction: LiveChannelDirection) =
        switchLiveChannel { repository.adjacentLiveChannel(currentChannelId.value, liveContext, direction) }

    override fun selectLiveChannel(id: Long) {
        if (id == currentChannelId.value) return
        switchLiveChannel { repository.getChannel(id) }
    }

    override fun jumpToChannelNumber(number: Int) {
        val profileId = channel.value?.profileId ?: return
        switchLiveChannel { repository.liveChannelByNumber(profileId, number)?.takeIf { it.id != currentChannelId.value } }
    }

    override fun lastLiveChannel() {
        val previous = previousChannelId ?: return
        selectLiveChannel(previous)
    }

    private var previousChannelId: Long? = null

    private fun switchLiveChannel(resolve: suspend () -> ChannelEntity?) {
        if (contentType.value != PlayerContentType.LIVE) return
        val generation = ++selectionGeneration
        channelChangeJob?.cancel()
        channelChangeJob = viewModelScope.launch {
            val adjacent = resolve() ?: return@launch
            if (generation != selectionGeneration) return@launch
            recoveryManager.onMediaChanged()
            previousChannelId = currentChannelId.value
            currentChannelId.value = adjacent.id
            mutableChannelChange.value = ChannelChangeUiState(adjacent.name, adjacent.logoUrl)
            recordRecentLiveChannel(adjacent)
            playChannel(adjacent)
            delay(CHANNEL_CHANGE_FEEDBACK_MS)
            if (generation == selectionGeneration) mutableChannelChange.value = null
        }
    }

    override fun onAppBackgrounded() {
        if (!controller.isRemotePlayback) controller.pause()
    }
    override fun onPictureInPictureChanged(isInPictureInPicture: Boolean) = Unit
    override fun resumePlayback() = Unit
    override fun restartPlayback() = Unit
    override fun onPlayerLeaving() = Unit

    override fun onCleared() {
        recoveryManager.cancel()
        controller.release()
    }

    private fun recordRecentLiveChannel(channel: ChannelEntity) {
        if (channel.contentType !in LIVE_CONTENT_TYPES) return
        viewModelScope.launch(Dispatchers.IO) {
            repository.recordRecentLiveChannel(channel.profileId, channel.providerKey)
        }
    }

    private fun playChannel(channel: ChannelEntity) {
        val castContentType = when (channel.contentType) {
            "MOVIE" -> CastContentType.MOVIE
            "SERIES" -> CastContentType.EPISODE
            else -> CastContentType.LIVE
        }
        controller.configureCast(
            CastMediaRequest(
                mediaId = "torch:m3u:${channel.profileId}:${castContentType.name}:${channel.id}",
                playbackUrl = channel.streamUrl,
                mimeType = castMimeType(
                    contentType = castContentType,
                    extension = channel.streamUrl.substringBefore('?').substringAfterLast('.', ""),
                    liveFormat = classifyLiveStream(channel.streamUrl),
                ),
                contentType = castContentType,
                metadata = CastMediaMetadata(channel.name, artworkUrl = channel.logoUrl),
            ),
        )
        if (channel.contentType in LIVE_CONTENT_TYPES) {
            controller.playLive(
                LivePlaybackRequest(
                    url = channel.streamUrl,
                    profileId = channel.profileId,
                    channelId = channel.providerKey,
                    sourceType = LiveSourceType.M3U,
                ),
            )
        } else {
            controller.play(channel.streamUrl)
        }
    }

    class Factory(
        private val controllerProvider: () -> PlayerController,
        private val repository: PlaylistRepository,
        private val channelId: Long,
        private val liveContext: LiveBrowseContext = LiveBrowseContext(),
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ChannelPlayerViewModel(controllerProvider(), repository, channelId, liveContext) as T
    }

    private companion object {
        const val CHANNEL_CHANGE_FEEDBACK_MS = 1_200L
        val LIVE_CONTENT_TYPES = setOf("LIVE", "UNKNOWN")
    }
}
