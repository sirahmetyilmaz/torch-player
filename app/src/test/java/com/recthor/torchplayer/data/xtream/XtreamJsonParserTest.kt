package com.recthor.torchplayer.data.xtream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class XtreamJsonParserTest {
    private val parser = XtreamJsonParser()

    @Test
    fun `auth fields accept mixed scalar types`() {
        val account = parser.parseAccount(
            """{"user_info":{"auth":"1","status":"Active","exp_date":2000000000,"active_cons":"2","max_connections":4,"allowed_output_formats":["ts","m3u8"]},"server_info":{"timezone":"Europe/Istanbul"}}""",
        )

        assertTrue(account.authenticated)
        assertEquals(2, account.activeConnections)
        assertEquals(4, account.maxConnections)
        assertEquals(listOf("ts", "m3u8"), account.allowedOutputFormats)
    }

    @Test
    fun `active status is accepted when auth field is omitted`() {
        assertTrue(parser.parseAccount("""{"user_info":{"status":"Active"}}""").authenticated)
    }

    @Test
    fun `malformed list records are skipped without dropping valid records`() {
        val live = parser.parseLiveStreams(
            """[{"stream_id":"10","name":"Kanal","category_id":5,"tv_archive":"1"},{"name":"Kimliksiz"},null,{"stream_id":11,"name":null}]""",
        )

        assertEquals(1, live.size)
        assertEquals(10L, live.single().providerStreamId)
        assertTrue(live.single().tvArchive)
        assertEquals("5", live.single().providerCategoryId)
    }

    @Test
    fun `category and catalog mappings keep provider order`() {
        val categories = parser.parseCategories(
            """[{"category_id":"9","category_name":"Spor"},{"category_id":2,"category_name":"Ulusal"},{"category_id":"3","category_name":"Haber"}]""",
        )
        val movies = parser.parseMovies(
            """[{"stream_id":"20","name":"Film","rating":"7.4","rating_5based":4,"container_extension":"mkv"}]""",
        )
        val series = parser.parseSeries(
            """[{"series_id":30,"name":"Dizi","rating":"8.1","last_modified":"1700000000"}]""",
        )

        assertEquals(listOf("Spor", "Ulusal", "Haber"), categories.map { it.name })
        assertEquals(7.4, movies.single().rating ?: 0.0, 0.001)
        assertEquals(30L, series.single().providerSeriesId)
    }

    @Test
    fun `multi season episode map preserves season and episode order`() {
        val info = parser.parseSeriesInfo(
            """{"seasons":[{"season_number":2,"name":"İkinci"},{"season_number":"1","name":"Birinci"}],"episodes":{"2":[{"id":"201","episode_num":"2","title":"S2 B2"},{"id":202,"episode_num":3,"title":"S2 B3"}],"1":[{"id":101,"episode_num":"1","title":"S1 B1"}]}}""",
        )

        assertEquals(listOf(2, 1), info.seasons.map { it.seasonNumber })
        assertEquals(listOf(201L, 202L, 101L), info.episodes.map { it.providerEpisodeId })
        assertEquals(listOf(0, 1, 0), info.episodes.map { it.sortOrder })
    }

    @Test
    fun `flat episode array is normalized with season metadata`() {
        val info = parser.parseSeriesInfo(
            """{"seasons":[{"season_number":1,"name":"Birinci"},{"season_number":2,"name":"İkinci"}],"episodes":[{"id":101,"season":1,"title":"B1"},{"id":201,"season":2,"title":"B2"}]}""",
        )

        assertEquals(listOf(1, 2), info.seasons.map { it.seasonNumber })
        assertEquals(listOf(101L, 201L), info.episodes.map { it.providerEpisodeId })
        assertEquals(listOf(0, 0), info.episodes.map { it.sortOrder })
    }

    @Test
    fun `credential bearing direct source is discarded`() {
        val live = parser.parseLiveStreams(
            """[{"stream_id":1,"name":"Kanal","direct_source":"http://host/live/u/p/1.ts?token=secret"}]""",
        )
        val safe = parser.parseLiveStreams(
            """[{"stream_id":2,"name":"Kanal 2","direct_source":"https://cdn.example/stream.ts"}]""",
        )

        assertNull(live.single().directSource)
        assertEquals("https://cdn.example/stream.ts", safe.single().directSource)
        assertFalse(safe.single().directSource.orEmpty().contains("token"))
    }
}
