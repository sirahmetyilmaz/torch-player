package com.iptvplayerrec.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.iptvplayerrec.data.repository.XtreamRepository
import com.iptvplayerrec.playback.PlayerController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class XtreamPlayerViewModel(
    override val controller: PlayerController,
    private val repository: XtreamRepository,
    private val target: XtreamPlaybackTarget,
) : ViewModel(), PlayerScreenViewModel {
    private val mutableTitle = MutableStateFlow<String?>(null)
    override val title: StateFlow<String?> = mutableTitle.asStateFlow()

    init {
        viewModelScope.launch {
            runCatching {
                val playback = when (target) {
                    is XtreamPlaybackTarget.Live -> repository.livePlayback(target.profileId, target.streamId)
                    is XtreamPlaybackTarget.Movie -> repository.moviePlayback(target.profileId, target.streamId)
                    is XtreamPlaybackTarget.Episode -> repository.episodePlayback(target.profileId, target.episodeId)
                }
                mutableTitle.value = playback.title
                controller.play(playback.url)
            }
        }
    }

    override fun onAppBackgrounded() = controller.pause()
    override fun onCleared() = controller.release()

    class Factory(
        private val controllerProvider: () -> PlayerController,
        private val repository: XtreamRepository,
        private val target: XtreamPlaybackTarget,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            XtreamPlayerViewModel(controllerProvider(), repository, target) as T
    }
}

sealed interface XtreamPlaybackTarget {
    data class Live(val profileId: Long, val streamId: Long) : XtreamPlaybackTarget
    data class Movie(val profileId: Long, val streamId: Long) : XtreamPlaybackTarget
    data class Episode(val profileId: Long, val episodeId: Long) : XtreamPlaybackTarget
}
