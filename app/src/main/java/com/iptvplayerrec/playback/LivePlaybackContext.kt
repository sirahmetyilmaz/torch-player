package com.iptvplayerrec.playback

data class LiveBrowseContext(
    val categoryKey: String? = null,
    val favorites: Boolean = false,
)

enum class LiveChannelDirection {
    PREVIOUS,
    NEXT,
}
