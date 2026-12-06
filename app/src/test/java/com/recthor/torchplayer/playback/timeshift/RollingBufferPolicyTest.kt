package com.recthor.torchplayer.playback.timeshift

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RollingBufferPolicyTest {
    @Test fun durationLimitEvictsOldestSegmentsFirst() {
        val policy = RollingBufferPolicy(maxDurationMs = 10_000L, maxBytes = Long.MAX_VALUE)
        val segments = (1..7).map { BufferedTimeshiftSegment("segment-$it", 2_000L, 100L) }

        assertEquals(listOf("segment-1", "segment-2"), policy.evictionCandidates(segments).map { it.id })
    }

    @Test fun sizeLimitEvictsUntilBothLimitsAreSatisfied() {
        val policy = RollingBufferPolicy(maxDurationMs = 60_000L, maxBytes = 1_000L)
        val segments = (1..5).map { BufferedTimeshiftSegment("segment-$it", 2_000L, 300L) }

        assertEquals(listOf("segment-1", "segment-2"), policy.evictionCandidates(segments).map { it.id })
    }

    @Test fun defaultPolicyUsesThirtyMinutesAndOneGigabyte() {
        val policy = RollingBufferPolicy()

        assertEquals(30L * 60L * 1_000L, policy.maxDurationMs)
        assertEquals(1_000_000_000L, policy.maxBytes)
    }

    @Test fun policyAlwaysKeepsMinimumPlayableTail() {
        val policy = RollingBufferPolicy(maxDurationMs = 1L, maxBytes = 1L, minimumRetainedSegments = 2)
        val segments = (1..3).map { BufferedTimeshiftSegment("segment-$it", 2_000L, 300L) }

        assertEquals(listOf("segment-1"), policy.evictionCandidates(segments).map { it.id })
        assertTrue(policy.evictionCandidates(emptyList()).isEmpty())
    }
}
