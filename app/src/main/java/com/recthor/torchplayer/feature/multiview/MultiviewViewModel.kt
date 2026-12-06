package com.recthor.torchplayer.feature.multiview

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.map
import com.recthor.torchplayer.data.m3u.ContentType
import com.recthor.torchplayer.data.repository.PlaylistRepository
import com.recthor.torchplayer.data.repository.XtreamRepository
import com.recthor.torchplayer.playback.LivePlaybackRequest
import com.recthor.torchplayer.playback.LiveSourceType
import com.recthor.torchplayer.playback.MultiviewChannel
import com.recthor.torchplayer.playback.MultiviewChannelAssignment
import com.recthor.torchplayer.playback.MultiviewChannelIdentity
import com.recthor.torchplayer.playback.MultiviewLayoutMode
import com.recthor.torchplayer.playback.MultiviewTilePlaybackState
import com.recthor.torchplayer.playback.MultiviewUiState
import com.recthor.torchplayer.playback.PlaybackStatus
import com.recthor.torchplayer.playback.PlayerController
import com.recthor.torchplayer.playback.assignMultiviewChannel
import com.recthor.torchplayer.playback.changeMultiviewLayout
import com.recthor.torchplayer.playback.liveStreamFormatHint
import com.recthor.torchplayer.playback.preserveMultiviewActiveAudioTile
import com.recthor.torchplayer.playback.shouldKeepMultiviewSession
import com.recthor.torchplayer.playback.shouldRecordMultiviewRecent
import com.recthor.torchplayer.playback.updateMultiviewTilePlayback
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MultiviewCategory(val id: String, val name: String)

private data class ResolvedMultiviewChannel(
    val channel: MultiviewChannel,
    val request: LivePlaybackRequest,
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class MultiviewViewModel(
    private val playerControllerProvider: () -> PlayerController,
    private val playlistRepository: PlaylistRepository,
    private val xtreamRepository: XtreamRepository,
    val initialIdentity: MultiviewChannelIdentity,
    private val activeProfileIdProvider: () -> Long?,
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(MultiviewUiState())
    val uiState: StateFlow<MultiviewUiState> = mutableUiState.asStateFlow()
    private val search = MutableStateFlow("")
    private val categoryId = MutableStateFlow<String?>(null)
    val searchQuery: StateFlow<String> = search.asStateFlow()
    val selectedCategoryId: StateFlow<String?> = categoryId.asStateFlow()
    private val playbackJobs = mutableMapOf<Int, Job>()
    private val generations = LongArray(MAX_TILES)
    private var lastRecentIdentity: MultiviewChannelIdentity? = null
    private var released = false

    private val playerRegistry = MultiviewPlayerRegistry(
        create = playerControllerProvider,
        release = { controller ->
            controller.stop()
            controller.release()
        },
        setVolume = { controller, volume -> controller.setAudioActive(volume > 0f) },
    )

    val categories: StateFlow<List<MultiviewCategory>> = when (initialIdentity.sourceType) {
        LiveSourceType.M3U -> playlistRepository
            .observeCategories(initialIdentity.profileId, ContentType.LIVE)
            .map { values -> values.map { MultiviewCategory(it.name, it.name) } }
        LiveSourceType.XTREAM -> xtreamRepository
            .categories(initialIdentity.profileId, ContentType.LIVE)
            .map { values -> values.map { MultiviewCategory(it.providerCategoryId, it.name) } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val pickerChannels: Flow<PagingData<MultiviewChannel>> = combine(
        search.debounce(250).distinctUntilChanged(),
        categoryId,
    ) { query, category -> query to category }
        .flatMapLatest { (query, category) ->
            when (initialIdentity.sourceType) {
                LiveSourceType.M3U -> playlistRepository.pagedChannels(
                    initialIdentity.profileId,
                    ContentType.LIVE,
                    category,
                    query,
                    false,
                ).map { paging ->
                    paging.map { item ->
                        MultiviewChannel(
                            identity = MultiviewChannelIdentity(
                                initialIdentity.profileId,
                                LiveSourceType.M3U,
                                item.id,
                            ),
                            name = item.name,
                            imageUrl = item.logoUrl,
                            currentProgramTitle = item.currentProgramTitle,
                        )
                    }
                }
                LiveSourceType.XTREAM -> xtreamRepository.pagedLive(
                    initialIdentity.profileId,
                    category,
                    query,
                    false,
                ).map { paging ->
                    paging.map { item ->
                        MultiviewChannel(
                            identity = MultiviewChannelIdentity(
                                initialIdentity.profileId,
                                LiveSourceType.XTREAM,
                                item.providerStreamId,
                            ),
                            name = item.name,
                            imageUrl = item.imageUrl,
                            currentProgramTitle = item.currentProgramTitle,
                        )
                    }
                }
            }
        }
        .cachedIn(viewModelScope)

    init {
        viewModelScope.launch { resolveChannel(initialIdentity)?.let { selectResolved(0, it) } }
    }

    fun playerFor(tileId: Int) = playerRegistry.get(tileId)?.player

    fun openPicker(tileId: Int) {
        if (tileId !in 0 until mutableUiState.value.layoutMode.tileCount) return
        mutableUiState.value = mutableUiState.value.copy(pickerTileId = tileId, message = null)
    }

    fun closePicker() {
        mutableUiState.value = mutableUiState.value.copy(pickerTileId = null)
    }

    fun updateSearch(value: String) {
        search.value = value
    }

    fun updateCategory(value: String?) {
        categoryId.value = value
    }

    fun selectChannel(
        tileId: Int,
        channel: MultiviewChannel,
        preserveActiveAudio: Boolean = false,
    ) {
        if (released) return
        if (applyChannelAssignment(tileId, channel, preserveActiveAudio)) {
            startTile(tileId, channel, preserveActiveAudio)
        }
    }

    fun dismissMessage() {
        mutableUiState.value = mutableUiState.value.copy(message = null)
    }

    fun selectAudio(tileId: Int) {
        val channel = mutableUiState.value.tiles.getOrNull(tileId)?.channel ?: return
        mutableUiState.value = mutableUiState.value.copy(activeAudioTileId = tileId)
        playerRegistry.setActiveAudio(tileId)
        recordRecent(channel.identity)
    }

    fun changeLayout(layoutMode: MultiviewLayoutMode) {
        if (layoutMode == mutableUiState.value.layoutMode) return
        val retained = (0 until layoutMode.tileCount).toSet()
        playbackJobs.keys.filterNot(retained::contains).toList().forEach { tileId ->
            playbackJobs.remove(tileId)?.cancel()
            generations[tileId]++
        }
        playerRegistry.releaseOutside(retained)
        mutableUiState.value = changeMultiviewLayout(mutableUiState.value, layoutMode)
        val activeTile = mutableUiState.value.activeAudioTileId
        playerRegistry.setActiveAudio(activeTile)
    }

    fun fullscreenIdentity(tileId: Int): MultiviewChannelIdentity? =
        mutableUiState.value.tiles.getOrNull(tileId)?.channel?.identity

    fun onForeground(): Boolean {
        if (!shouldKeepMultiviewSession(initialIdentity.profileId, activeProfileIdProvider())) {
            releaseAll()
            return false
        }
        if (!released) {
            mutableUiState.value.visibleTiles
                .filter { it.playbackState != MultiviewTilePlaybackState.ERROR }
                .forEach { tile -> playerRegistry.get(tile.tileId)?.player?.play() }
        }
        return true
    }

    fun onBackground() {
        if (!released) playerRegistry.forEach(PlayerController::pause)
    }

    fun releaseAll() {
        if (released) return
        released = true
        playbackJobs.values.forEach(Job::cancel)
        playbackJobs.clear()
        generations.indices.forEach { generations[it]++ }
        playerRegistry.releaseAll()
    }

    private fun startTile(
        tileId: Int,
        channel: MultiviewChannel,
        preserveActiveAudio: Boolean,
    ) {
        playbackJobs.remove(tileId)?.cancel()
        playerRegistry.release(tileId)
        val generation = ++generations[tileId]
        viewModelScope.launch {
            val resolved = runCatching { resolveChannel(channel.identity) }.getOrNull()
            if (released || generation != generations[tileId]) return@launch
            if (resolved == null) {
                mutableUiState.value = updateMultiviewTilePlayback(
                    mutableUiState.value,
                    tileId,
                    MultiviewTilePlaybackState.ERROR,
                    false,
                )
                return@launch
            }
            selectResolved(tileId, resolved.copy(channel = channel), preserveActiveAudio)
        }
    }

    private fun selectResolved(
        tileId: Int,
        resolved: ResolvedMultiviewChannel,
        preserveActiveAudio: Boolean = false,
    ) {
        if (released) return
        if (!applyChannelAssignment(tileId, resolved.channel, preserveActiveAudio)) return
        val generation = generations[tileId]
        val controller = runCatching { playerRegistry.replace(tileId) }.getOrElse {
            mutableUiState.value = updateMultiviewTilePlayback(
                mutableUiState.value,
                tileId,
                MultiviewTilePlaybackState.ERROR,
                false,
            )
            return
        }
        playerRegistry.setActiveAudio(mutableUiState.value.activeAudioTileId)
        mutableUiState.value = updateMultiviewTilePlayback(
            mutableUiState.value,
            tileId,
            MultiviewTilePlaybackState.LOADING,
            true,
        )
        playbackJobs[tileId] = viewModelScope.launch {
            controller.snapshot.collect { snapshot ->
                if (released || generation != generations[tileId]) return@collect
                val state = when (snapshot.status) {
                    PlaybackStatus.PLAYING, PlaybackStatus.READY -> MultiviewTilePlaybackState.PLAYING
                    PlaybackStatus.PAUSED -> MultiviewTilePlaybackState.PAUSED
                    PlaybackStatus.FAILED, PlaybackStatus.ENDED -> MultiviewTilePlaybackState.ERROR
                    PlaybackStatus.IDLE, PlaybackStatus.BUFFERING -> MultiviewTilePlaybackState.LOADING
                }
                mutableUiState.value = updateMultiviewTilePlayback(mutableUiState.value, tileId, state, true)
            }
        }
        runCatching { controller.playLive(resolved.request) }.onFailure {
            if (generation == generations[tileId]) {
                mutableUiState.value = updateMultiviewTilePlayback(
                    mutableUiState.value,
                    tileId,
                    MultiviewTilePlaybackState.ERROR,
                    true,
                )
            }
        }
        recordRecent(resolved.channel.identity)
    }

    private fun applyChannelAssignment(
        tileId: Int,
        channel: MultiviewChannel,
        preserveActiveAudio: Boolean,
    ): Boolean {
        val previousActiveAudioTileId = mutableUiState.value.activeAudioTileId
        return when (val assignment = assignMultiviewChannel(mutableUiState.value, tileId, channel)) {
            is MultiviewChannelAssignment.Accepted -> {
                mutableUiState.value = preserveMultiviewActiveAudioTile(
                    previousState = mutableUiState.value.copy(activeAudioTileId = previousActiveAudioTileId),
                    assignedState = assignment.state,
                    preserveActiveAudio = preserveActiveAudio,
                )
                true
            }
            MultiviewChannelAssignment.Duplicate -> {
                mutableUiState.value = mutableUiState.value.copy(message = DUPLICATE_CHANNEL_MESSAGE)
                false
            }
            MultiviewChannelAssignment.InvalidTile -> false
        }
    }

    private suspend fun resolveChannel(identity: MultiviewChannelIdentity): ResolvedMultiviewChannel? {
        if (identity.profileId != initialIdentity.profileId || identity.sourceType != initialIdentity.sourceType) {
            return null
        }
        return when (identity.sourceType) {
            LiveSourceType.M3U -> {
                val channel = playlistRepository.getChannel(identity.contentId)
                    ?.takeIf { it.profileId == identity.profileId && it.contentType in LIVE_CONTENT_TYPES }
                    ?: return null
                ResolvedMultiviewChannel(
                    MultiviewChannel(identity, channel.name, channel.logoUrl),
                    LivePlaybackRequest(
                        channel.streamUrl,
                        channel.profileId,
                        channel.providerKey,
                        LiveSourceType.M3U,
                    ),
                )
            }
            LiveSourceType.XTREAM -> {
                val channel = xtreamRepository.getLiveChannel(identity.profileId, identity.contentId) ?: return null
                val playback = xtreamRepository.livePlayback(identity.profileId, identity.contentId)
                ResolvedMultiviewChannel(
                    MultiviewChannel(identity, channel.name, channel.streamIcon),
                    LivePlaybackRequest(
                        playback.url,
                        identity.profileId,
                        identity.contentId.toString(),
                        LiveSourceType.XTREAM,
                        formatHint = liveStreamFormatHint(playback.containerExtension),
                    ),
                )
            }
        }
    }

    private fun recordRecent(identity: MultiviewChannelIdentity) {
        if (!shouldRecordMultiviewRecent(lastRecentIdentity, identity)) return
        lastRecentIdentity = identity
        viewModelScope.launch(Dispatchers.IO) {
            when (identity.sourceType) {
                LiveSourceType.M3U -> playlistRepository.getChannel(identity.contentId)?.let { channel ->
                    playlistRepository.recordRecentLiveChannel(identity.profileId, channel.providerKey)
                }
                LiveSourceType.XTREAM -> xtreamRepository.recordRecentLiveChannel(
                    identity.profileId,
                    identity.contentId,
                )
            }
        }
    }

    override fun onCleared() {
        releaseAll()
    }

    class Factory(
        private val playerControllerProvider: () -> PlayerController,
        private val playlistRepository: PlaylistRepository,
        private val xtreamRepository: XtreamRepository,
        private val initialIdentity: MultiviewChannelIdentity,
        private val activeProfileIdProvider: () -> Long?,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = MultiviewViewModel(
            playerControllerProvider,
            playlistRepository,
            xtreamRepository,
            initialIdentity,
            activeProfileIdProvider,
        ) as T
    }

    private companion object {
        const val MAX_TILES = 4
        val LIVE_CONTENT_TYPES = setOf("LIVE", "UNKNOWN")
    }
}

/** Message key for a channel that is already open in another tile; the screen shows the localized text. */
internal const val DUPLICATE_CHANNEL_MESSAGE = "duplicate_channel"
