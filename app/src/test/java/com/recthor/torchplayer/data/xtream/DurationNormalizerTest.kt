package com.recthor.torchplayer.data.xtream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DurationNormalizerTest {
    @Test fun explicitSecondsArePreferredAndNormalized() {
        assertEquals(2520L, DurationNormalizer.normalizeSeconds(2520L, null))
        assertEquals(5100L, DurationNormalizer.normalizeSeconds(5100L, "00:01:00"))
        assertNull(DurationNormalizer.normalizeSeconds(0L, null))
        assertNull(DurationNormalizer.normalizeSeconds(-5L, null))
    }

    @Test fun clockFormatsAreParsed() {
        assertEquals(2520L, DurationNormalizer.normalizeSeconds(null, "00:42:00"))
        assertEquals(5100L, DurationNormalizer.normalizeSeconds(null, "01:25:00"))
        assertEquals(125L, DurationNormalizer.normalizeSeconds(null, "02:05"))
    }

    @Test fun invalidValuesAreHidden() {
        assertNull(DurationNormalizer.normalizeSeconds(null, null))
        assertNull(DurationNormalizer.normalizeSeconds(null, ""))
        assertNull(DurationNormalizer.normalizeSeconds(null, "N/A"))
        assertNull(DurationNormalizer.normalizeSeconds(null, "bozuk"))
        assertNull(DurationNormalizer.normalizeSeconds(null, "-01:00"))
        assertNull(DurationNormalizer.normalizeSeconds(null, "99:99:99"))
    }
}
