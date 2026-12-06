package com.recthor.torchplayer.data.epg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpgPolicyTest {
    @Test
    fun `freshness is profile timestamp based and force bypasses it`() {
        val now = 1_000_000_000L
        assertTrue(EpgPolicy.shouldRefresh(null, now, false))
        assertFalse(EpgPolicy.shouldRefresh(now - EpgPolicy.FRESHNESS_MS + 1, now, false))
        assertTrue(EpgPolicy.shouldRefresh(now - EpgPolicy.FRESHNESS_MS, now, false))
        assertTrue(EpgPolicy.shouldRefresh(now, now, true))
    }

    @Test
    fun `programme progress clamps and rejects invalid intervals`() {
        assertEquals(0f, EpgPolicy.progress(100, 200, 50))
        assertEquals(0.5f, EpgPolicy.progress(100, 200, 150))
        assertEquals(1f, EpgPolicy.progress(100, 200, 250))
        assertNull(EpgPolicy.progress(null, 200, 150))
        assertNull(EpgPolicy.progress(200, 100, 150))
    }

    @Test
    fun `stable matching never guesses from display name`() {
        assertEquals("trt-1", EpgChannelMatcher.m3u(" trt-1 "))
        assertEquals("provider.42", EpgChannelMatcher.xtream(" provider.42 "))
        assertNull(EpgChannelMatcher.m3u(" "))
        assertNull(EpgChannelMatcher.xtream(null))
    }
}
