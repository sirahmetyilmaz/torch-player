package com.recthor.torchplayer.data.m3u

import java.util.Locale

enum class ContentType {
    LIVE,
    MOVIE,
    SERIES,
    UNKNOWN,
}

object ContentTypeClassifier {
    fun classify(metadataType: String?, streamUrl: String): ContentType {
        explicitType(metadataType)?.let { return it }
        val path = pathOnly(streamUrl).lowercase(Locale.ROOT)
        return when {
            path.hasSegment("live") -> ContentType.LIVE
            path.hasSegment("movie") -> ContentType.MOVIE
            path.hasSegment("series") -> ContentType.SERIES
            else -> ContentType.UNKNOWN
        }
    }

    private fun explicitType(value: String?): ContentType? = when (
        value?.trim()?.lowercase(Locale.ROOT)
    ) {
        "live", "tv", "channel", "linear" -> ContentType.LIVE
        "movie", "vod", "film" -> ContentType.MOVIE
        "series", "tv-series", "show" -> ContentType.SERIES
        else -> null
    }

    private fun pathOnly(url: String): String {
        val scheme = url.indexOf("://")
        val pathStart = if (scheme >= 0) url.indexOf('/', scheme + 3) else 0
        if (pathStart < 0) return ""
        val queryStart = url.indexOfAny(charArrayOf('?', '#'), pathStart)
        return url.substring(pathStart, if (queryStart >= 0) queryStart else url.length)
    }

    private fun String.hasSegment(segment: String): Boolean {
        var start = 0
        while (start < length) {
            while (start < length && this[start] == '/') start++
            val end = indexOf('/', start).let { if (it < 0) length else it }
            if (end > start && regionMatches(start, segment, 0, segment.length) && end - start == segment.length) {
                return true
            }
            start = end + 1
        }
        return false
    }
}
