package com.recthor.torchplayer.data.xtream

object DurationNormalizer {
    private const val MAX_DURATION_SECONDS = 24L * 60L * 60L

    fun normalizeSeconds(explicitSeconds: Long?, rawDuration: String?): Long? {
        explicitSeconds?.takeIf(::isValid)?.let { return it }
        val parts = rawDuration?.trim()?.takeIf(String::isNotEmpty)?.split(':') ?: return null
        val seconds = when (parts.size) {
            2 -> {
                val minutes = parts[0].toLongOrNull() ?: return null
                val remainingSeconds = parts[1].toLongOrNull()?.takeIf { it in 0..59 } ?: return null
                minutes * 60L + remainingSeconds
            }
            3 -> {
                val hours = parts[0].toLongOrNull() ?: return null
                val minutes = parts[1].toLongOrNull()?.takeIf { it in 0..59 } ?: return null
                val remainingSeconds = parts[2].toLongOrNull()?.takeIf { it in 0..59 } ?: return null
                hours * 3600L + minutes * 60L + remainingSeconds
            }
            else -> return null
        }
        return seconds.takeIf(::isValid)
    }

    private fun isValid(seconds: Long): Boolean = seconds in 1..MAX_DURATION_SECONDS
}
