package com.recthor.torchplayer.feature.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DurationTextFormatterTest {
    @Test fun formatsTurkishShortUnits() {
        assertEquals("42 dk", DurationTextFormatter.format(2520L, null, "sa", "dk"))
        assertEquals("1 sa 25 dk", DurationTextFormatter.format(5100L, null, "sa", "dk"))
        assertEquals("2 sa", DurationTextFormatter.format(7200L, null, "sa", "dk"))
        assertEquals("42 dk", DurationTextFormatter.format(null, "00:42:00", "sa", "dk"))
        assertEquals("1 sa 25 dk", DurationTextFormatter.format(null, "01:25:00", "sa", "dk"))
    }

    @Test fun invalidDurationReturnsNull() {
        assertNull(DurationTextFormatter.format(null, null, "sa", "dk"))
        assertNull(DurationTextFormatter.format(0L, "", "sa", "dk"))
        assertNull(DurationTextFormatter.format(null, "bozuk", "sa", "dk"))
    }
}
