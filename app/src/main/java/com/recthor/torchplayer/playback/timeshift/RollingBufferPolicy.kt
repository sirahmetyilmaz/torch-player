package com.recthor.torchplayer.playback.timeshift

data class BufferedTimeshiftSegment(
    val id: String,
    val durationMs: Long,
    val sizeBytes: Long,
)

data class RollingBufferPolicy(
    val maxDurationMs: Long = DEFAULT_MAX_DURATION_MS,
    val maxBytes: Long = DEFAULT_MAX_BYTES,
    val minimumRetainedSegments: Int = 2,
) {
    init {
        require(maxDurationMs > 0L)
        require(maxBytes > 0L)
        require(minimumRetainedSegments >= 1)
    }

    fun evictionCandidates(segmentsOldestFirst: List<BufferedTimeshiftSegment>): List<BufferedTimeshiftSegment> {
        var durationMs = segmentsOldestFirst.sumOf { it.durationMs.coerceAtLeast(0L) }
        var bytes = segmentsOldestFirst.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        val maximumEvictions = (segmentsOldestFirst.size - minimumRetainedSegments).coerceAtLeast(0)
        val candidates = mutableListOf<BufferedTimeshiftSegment>()
        for (segment in segmentsOldestFirst.take(maximumEvictions)) {
            if (durationMs <= maxDurationMs && bytes <= maxBytes) break
            candidates += segment
            durationMs -= segment.durationMs.coerceAtLeast(0L)
            bytes -= segment.sizeBytes.coerceAtLeast(0L)
        }
        return candidates
    }

    companion object {
        const val DEFAULT_MAX_DURATION_MS = 30L * 60L * 1_000L
        const val DEFAULT_MAX_BYTES = 1_000_000_000L
    }
}
