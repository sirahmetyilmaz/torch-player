package com.recthor.torchplayer.data.epg

/** Stable provider identifiers only: never guesses from ambiguous display names. */
object EpgChannelMatcher {
    fun m3u(tvgId: String?): String? = tvgId?.trim()?.takeIf { it.isNotEmpty() }
    fun xtream(epgChannelId: String?): String? = epgChannelId?.trim()?.takeIf { it.isNotEmpty() }
}
