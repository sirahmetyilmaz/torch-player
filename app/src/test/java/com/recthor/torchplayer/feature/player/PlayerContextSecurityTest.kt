package com.recthor.torchplayer.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PlayerContextSecurityTest {
    @Test fun xtreamTargetsCarryOnlyProfileAndProviderIds() {
        val targets = listOf(
            XtreamPlaybackTarget.Live(1L, 2L),
            XtreamPlaybackTarget.Movie(1L, 3L),
            XtreamPlaybackTarget.Episode(1L, 4L),
        )
        assertEquals(3, targets.size)
        targets.forEach { target ->
            val rendered = target.toString()
            assertFalse(rendered.contains("http", ignoreCase = true))
            assertFalse(rendered.contains("password", ignoreCase = true))
            assertFalse(rendered.contains("token", ignoreCase = true))
        }
    }
}
