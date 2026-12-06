package com.iptvplayerrec.data.repository

/** How live channel lists (and channel up/down zapping) are ordered. */
enum class ChannelSortOrder {
    /** The provider's own order: Xtream channel number, or the position in the M3U playlist. */
    PROVIDER,

    /** Alphabetical by normalized channel name. */
    ALPHABETICAL,
    ;

    val isAlphabetical: Boolean get() = this == ALPHABETICAL

    fun toggled(): ChannelSortOrder = if (this == PROVIDER) ALPHABETICAL else PROVIDER
}

/** Sort key for channels without a provider position, so they sort after numbered ones. */
internal const val UNORDERED_POSITION: Long = Int.MAX_VALUE.toLong()
