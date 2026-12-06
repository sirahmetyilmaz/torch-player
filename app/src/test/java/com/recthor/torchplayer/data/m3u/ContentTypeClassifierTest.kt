package com.recthor.torchplayer.data.m3u

import org.junit.Assert.assertEquals
import org.junit.Test

class ContentTypeClassifierTest {
    @Test
    fun `strong metadata takes precedence over URL path`() {
        assertEquals(
            ContentType.MOVIE,
            ContentTypeClassifier.classify("vod", "http://example.test/live/42.ts"),
        )
    }

    @Test
    fun `exact URL path segments classify supported content types`() {
        assertEquals(ContentType.LIVE, ContentTypeClassifier.classify(null, "http://example.test/live/u/p/1.ts"))
        assertEquals(ContentType.MOVIE, ContentTypeClassifier.classify(null, "http://example.test/movie/u/p/2.mkv"))
        assertEquals(ContentType.SERIES, ContentTypeClassifier.classify(null, "http://example.test/series/u/p/3.mkv"))
        assertEquals(ContentType.LIVE, ContentTypeClassifier.classify(null, "http://example.test/LiVe/u/p/4.ts"))
        assertEquals(ContentType.MOVIE, ContentTypeClassifier.classify(null, "http://example.test/MOVIE/u/p/5.mkv"))
        assertEquals(ContentType.SERIES, ContentTypeClassifier.classify(null, "http://example.test/SeRiEs/u/p/6.mkv"))
    }

    @Test
    fun `names and similar path words do not cause guessing`() {
        assertEquals(ContentType.UNKNOWN, ContentTypeClassifier.classify(null, "http://example.test/lively/1.ts"))
        assertEquals(ContentType.UNKNOWN, ContentTypeClassifier.classify(null, "http://example.test/content/1.ts"))
    }
}
