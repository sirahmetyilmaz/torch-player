package com.recthor.torchplayer.playback

enum class WatchProgressContentType {
    MOVIE,
    EPISODE,
}

object WatchProgressPolicy {
    const val MIN_MEANINGFUL_POSITION_MS = 30_000L
    const val PERSIST_INTERVAL_MS = 15_000L
    private const val MIN_COMPLETION_DURATION_MS = 60_000L
    private const val COMPLETION_RATIO = 0.92f
    private const val COMPLETION_REMAINING_MS = 120_000L

    fun isSupported(contentType: PlayerContentType): Boolean = contentType != PlayerContentType.LIVE

    fun isMeaningful(positionMs: Long, durationMs: Long?): Boolean =
        positionMs >= MIN_MEANINGFUL_POSITION_MS && (durationMs == null || durationMs > positionMs)

    fun isCompleted(positionMs: Long, durationMs: Long?): Boolean {
        val duration = durationMs?.takeIf { it >= MIN_COMPLETION_DURATION_MS } ?: return false
        if (positionMs <= 0L) return false
        val ratio = positionMs.toFloat() / duration
        return ratio >= COMPLETION_RATIO || (ratio >= 0.5f && duration - positionMs <= COMPLETION_REMAINING_MS)
    }

    fun resumePosition(positionMs: Long, durationMs: Long?): Long? {
        if (positionMs < MIN_MEANINGFUL_POSITION_MS) return null
        if (isCompleted(positionMs, durationMs)) return null
        return durationMs?.takeIf { it > 0L }?.let { positionMs.coerceIn(0L, it - 1L) } ?: positionMs
    }

    fun progressFraction(positionMs: Long, durationMs: Long?): Float? {
        val duration = durationMs?.takeIf { it > 0L } ?: return null
        return (positionMs.toFloat() / duration).coerceIn(0f, 1f).takeIf { it > 0f }
    }

    fun shouldPersist(
        contentType: PlayerContentType,
        positionMs: Long,
        durationMs: Long?,
        lastPersistedAtMs: Long,
        nowMs: Long,
        force: Boolean = false,
    ): Boolean = isSupported(contentType) && isMeaningful(positionMs, durationMs) &&
        (force || nowMs - lastPersistedAtMs >= PERSIST_INTERVAL_MS)
}
