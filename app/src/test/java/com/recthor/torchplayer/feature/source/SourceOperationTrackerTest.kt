package com.recthor.torchplayer.feature.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceOperationTrackerTest {
    @Test
    fun `same source operation is single flight while other source remains independent`() {
        val tracker = SourceOperationTracker()
        assertTrue(tracker.start(10))
        assertFalse(tracker.start(10))
        assertTrue(tracker.start(11))
        assertEquals(setOf(10L, 11L), tracker.snapshot())
        assertEquals(setOf(11L), tracker.finish(10))
        assertTrue(tracker.start(10))
    }
}
