package com.recthor.torchplayer.data.repository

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
/** Joins +18 and user-hidden exclusions, keeping the DAO's sentinel only when both are empty. */
internal fun mergeExclusions(adult: List<String>, hidden: Set<String>): List<String> =
    (adult.filterNot { it in com.recthor.torchplayer.data.local.NO_CATEGORY_EXCLUSIONS } + hidden)
        .distinct()
        .ifEmpty { com.recthor.torchplayer.data.local.NO_CATEGORY_EXCLUSIONS }

internal const val UNORDERED_POSITION: Long = Int.MAX_VALUE.toLong()
