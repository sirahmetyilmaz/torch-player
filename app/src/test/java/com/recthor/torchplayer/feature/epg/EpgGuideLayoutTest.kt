package com.recthor.torchplayer.feature.epg

import com.recthor.torchplayer.data.local.EpgProgramEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class EpgGuideLayoutTest {
    private val minute = 60_000L
    private val base = 1_700_000_000_000L - 1_700_000_000_000L % (30 * minute)

    private fun program(startMin: Int, endMin: Int, title: String) =
        EpgProgramEntity(1, "ch", base + startMin * minute, base + endMin * minute, title)

    @Test
    fun `window starts at the last half hour and spans the guide hours`() {
        val window = GuideWindow.around(base + 17 * minute)
        assertEquals(base, window.startMs)
        assertEquals(GUIDE_HOURS * 60, window.minutes)
    }

    @Test
    fun `programs are clipped to the window and never overlap`() {
        val window = GuideWindow(base, base + 120 * minute)
        val slots = guideSlots(
            listOf(
                program(-20, 30, "Started earlier"),
                program(25, 60, "Overlaps previous"),
                program(90, 200, "Runs past the end"),
                program(200, 260, "Outside"),
            ),
            window,
        )
        assertEquals(listOf("Started earlier", "Overlaps previous", "Runs past the end"), slots.map { it.program.title })
        assertEquals(listOf(0, 30, 90), slots.map { it.startMinute })
        assertEquals(listOf(30, 30, 30), slots.map { it.lengthMinutes })
    }
}
