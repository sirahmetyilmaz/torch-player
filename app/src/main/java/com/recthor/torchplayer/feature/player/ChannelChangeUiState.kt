package com.recthor.torchplayer.feature.player

data class ChannelChangeUiState(
    val title: String,
    val imageUrl: String? = null,
)

/** Row of the in-player TV channel list; [id] is what [PlayerScreenViewModel.selectLiveChannel] takes. */
data class LiveChannelListEntry(
    val id: Long,
    val name: String,
    val imageUrl: String?,
    val currentProgramTitle: String?,
)
