package com.recthor.torchplayer.playback

import com.recthor.torchplayer.data.xtream.XtreamCredentials
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatchupUrlsTest {
    private val utc = TimeZone.getTimeZone("UTC")
    // 2026-08-16 18:00:00 UTC, one hour long
    private val start = 1_786_903_200_000L
    private val window = CatchupWindow(start, start + 3_600_000L)
    private val now = start + 7_200_000L

    @Test
    fun `xtream archive path uses server time zone and minutes`() {
        val url = CatchupUrls.xtream("http://panel.test:8080", XtreamCredentials("u", "p"), 42, window, "Europe/Istanbul")
        assertEquals("http://panel.test:8080/timeshift/u/p/60/2026-08-16:21-00/42.ts", url)
    }

    @Test
    fun `m3u templates are filled`() {
        assertEquals(
            "http://a.test/ch.m3u8?utc=1786903200&lutc=1786910400",
            CatchupUrls.m3u("http://a.test/ch.m3u8", "shift", null, window, now, utc),
        )
        assertEquals(
            "http://a.test/live?start=1786903200&dur=3600",
            CatchupUrls.m3u("http://a.test/live", "append", "?start={utc}&dur={duration}", window, now, utc),
        )
        assertEquals(
            "http://b.test/rec/20260816-1800/60.ts",
            CatchupUrls.m3u("http://a.test/live", "default", "http://b.test/rec/{Y}{m}{d}-{H}{M}/{duration:60}.ts", window, now, utc),
        )
        assertEquals(
            "http://b.test/x?s=2026-08-16-18&o=7200",
            CatchupUrls.m3u("http://a.test/live", null, "http://b.test/x?s=\${start:Y-m-d-H}&o=\${offset}", window, now, utc),
        )
        assertNull(CatchupUrls.m3u("http://a.test/live", null, null, window, now, utc))
    }

    @Test
    fun `flussonic and xc styles rewrite the live url`() {
        assertEquals(
            "http://f.test/channel/archive-1786903200-3600.m3u8",
            CatchupUrls.m3u("http://f.test/channel/index.m3u8", "flussonic", null, window, now, utc),
        )
        assertEquals(
            "http://f.test/channel/timeshift_abs-1786903200.ts",
            CatchupUrls.m3u("http://f.test/channel/mpegts", "flussonic", null, window, now, utc),
        )
        assertEquals(
            "http://x.test/timeshift/u/p/60/2026-08-16:18-00/7.ts",
            CatchupUrls.m3u("http://x.test/live/u/p/7.ts", "xc", null, window, now, utc),
        )
    }

    @Test
    fun `availability honours archive length`() {
        assertTrue(CatchupUrls.isAvailable(1, window, now))
        assertFalse(CatchupUrls.isAvailable(null, window, now))
        assertFalse(CatchupUrls.isAvailable(1, window, now + 2 * 24 * 3_600_000L))
        assertFalse(CatchupUrls.isAvailable(3, CatchupWindow(now + 60_000, now + 120_000), now))
    }
}
