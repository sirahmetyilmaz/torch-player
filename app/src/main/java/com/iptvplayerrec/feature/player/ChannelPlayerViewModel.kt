package com.iptvplayerrec.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.iptvplayerrec.data.local.ChannelEntity
import com.iptvplayerrec.data.repository.PlaylistRepository
import com.iptvplayerrec.playback.PlayerController
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

interface PlayerScreenViewModel {
    val controller: PlayerController
    val title: StateFlow<String?>
    fun onAppBackgrounded()
}

class ChannelPlayerViewModel(
    override val controller: PlayerController,
    repository: PlaylistRepository,
    channelId: Long,
) : ViewModel(), PlayerScreenViewModel {
    val channel: StateFlow<ChannelEntity?> = repository.observeChannel(channelId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    override val title: StateFlow<String?> = channel.map { it?.name }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch {
            val selected = channel.filterNotNull().first()
            controller.play(selected.streamUrl)
        }
    }

    override fun onAppBackgrounded() = controller.pause()

    override fun onCleared() = controller.release()

    class Factory(
        private val controllerProvider: () -> PlayerController,
        private val repository: PlaylistRepository,
        private val channelId: Long,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ChannelPlayerViewModel(controllerProvider(), repository, channelId) as T
    }
}
