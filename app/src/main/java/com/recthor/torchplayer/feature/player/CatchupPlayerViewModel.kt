package com.recthor.torchplayer.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import com.recthor.torchplayer.data.local.EpgNowNext
import com.recthor.torchplayer.playback.MultiviewChannelIdentity
import com.recthor.torchplayer.playback.PlaybackRecoveryUiState
import com.recthor.torchplayer.playback.PlayerContentType
import com.recthor.torchplayer.playback.PlayerController
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

/** What a catch-up request resolves to: the program title and the archive URL. */
data class CatchupPlayback(val title: String, val url: String)

/**
 * Plays a past program from the provider archive. It behaves like a recording: seekable,
 * no channel zapping, no favorites and no saved progress.
 */
class CatchupPlayerViewModel(
    override val controller: PlayerController,
    private val resolve: suspend () -> CatchupPlayback?,
) : ViewModel(), PlayerScreenViewModel {
    private val mutableTitle = MutableStateFlow<String?>(null)
    override val title: StateFlow<String?> = mutableTitle.asStateFlow()
    override val contentType: StateFlow<PlayerContentType> = MutableStateFlow(PlayerContentType.MOVIE).asStateFlow()
    override val previousEpisodeId: StateFlow<Long?> = MutableStateFlow<Long?>(null).asStateFlow()
    override val nextEpisodeId: StateFlow<Long?> = MutableStateFlow<Long?>(null).asStateFlow()
    private val recoveryManager = PlayerRecoveryManager(viewModelScope, controller)
    override val recoveryState: StateFlow<PlaybackRecoveryUiState> = recoveryManager.state
    override val channelChange: StateFlow<ChannelChangeUiState?> = MutableStateFlow<ChannelChangeUiState?>(null).asStateFlow()
    override val resumePrompt: StateFlow<ResumePlaybackPrompt?> = MutableStateFlow<ResumePlaybackPrompt?>(null).asStateFlow()
    override val isFavorite: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()
    override val epgNowNext: StateFlow<EpgNowNext?> = MutableStateFlow<EpgNowNext?>(null).asStateFlow()
    override val multiviewEntry: StateFlow<MultiviewChannelIdentity?> = MutableStateFlow<MultiviewChannelIdentity?>(null).asStateFlow()
    override val liveChannelList: Flow<PagingData<LiveChannelListEntry>> = emptyFlow()
    override val currentLiveChannelId: StateFlow<Long?> = MutableStateFlow<Long?>(null).asStateFlow()

    private val mutableFailed = MutableStateFlow(false)
    /** True when no archive URL could be built for the request. */
    val failed: StateFlow<Boolean> = mutableFailed.asStateFlow()

    init {
        viewModelScope.launch {
            val playback = runCatching { resolve() }.getOrNull()
            if (playback == null) {
                mutableFailed.value = true
                return@launch
            }
            mutableTitle.value = playback.title
            recoveryManager.onMediaChanged()
            controller.play(playback.url)
        }
    }

    override fun previousLiveChannel() = Unit
    override fun nextLiveChannel() = Unit
    override fun selectLiveChannel(id: Long) = Unit
    override fun jumpToChannelNumber(number: Int) = Unit
    override fun lastLiveChannel() = Unit
    override fun onUserSeek() = recoveryManager.onUserSeek()
    override fun retryManually() = recoveryManager.retryManually()
    override fun toggleFavorite() = Unit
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

    class Factory(
        private val controllerProvider: () -> PlayerController,
        private val resolve: suspend () -> CatchupPlayback?,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            CatchupPlayerViewModel(controllerProvider(), resolve) as T
    }
}
