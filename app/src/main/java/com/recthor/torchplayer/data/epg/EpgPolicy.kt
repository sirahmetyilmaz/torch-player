package com.recthor.torchplayer.data.epg

object EpgPolicy {
    const val FRESHNESS_MS = 6L * 60L * 60L * 1_000L
    const val RETENTION_MS = 24L * 60L * 60L * 1_000L

    fun shouldRefresh(updatedAt: Long?, nowMs: Long, force: Boolean): Boolean =
        force || updatedAt == null || updatedAt <= 0L || nowMs - updatedAt >= FRESHNESS_MS

    fun progress(startMs: Long?, endMs: Long?, nowMs: Long): Float? {
        val start = startMs ?: return null
        val end = endMs ?: return null
        if (end <= start) return null
        return ((nowMs - start).toDouble() / (end - start).toDouble()).coerceIn(0.0, 1.0).toFloat()
    }
}
