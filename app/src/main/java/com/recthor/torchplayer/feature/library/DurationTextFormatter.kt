package com.recthor.torchplayer.feature.library

import com.recthor.torchplayer.data.xtream.DurationNormalizer

object DurationTextFormatter {
    fun format(
        explicitSeconds: Long?,
        rawDuration: String?,
        hourUnit: String,
        minuteUnit: String,
    ): String? {
        val totalSeconds = DurationNormalizer.normalizeSeconds(explicitSeconds, rawDuration) ?: return null
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        return when {
            hours > 0L && minutes > 0L -> "$hours $hourUnit $minutes $minuteUnit"
            hours > 0L -> "$hours $hourUnit"
            minutes > 0L -> "$minutes $minuteUnit"
            else -> null
        }
    }
}
