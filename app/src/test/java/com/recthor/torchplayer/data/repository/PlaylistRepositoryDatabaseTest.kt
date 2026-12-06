package com.recthor.torchplayer.data.repository

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.InvalidationTracker
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.recthor.torchplayer.data.local.ChannelListItem
import com.recthor.torchplayer.data.local.IptvDatabase
import com.recthor.torchplayer.data.m3u.ContentType
import com.recthor.torchplayer.playback.LiveBrowseContext
import com.recthor.torchplayer.playback.LiveChannelDirection
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlaylistRepositoryDatabaseTest {
    private lateinit var database: IptvDatabase
    private lateinit var server: MockWebServer
    private lateinit var repository: PlaylistRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, IptvDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        server = MockWebServer()
        server.start()
        repository = PlaylistRepository(database, OkHttpClient())
    }

    @After
    fun tearDown() {
        database.close()
        server.shutdown()
    }

    @Test
    fun `refresh keeps favorite by provider identity and removes stale channels`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody(initialPlaylist()))
        val profileId = repository.addSource("Ana Kaynak", server.url("/liste.m3u").toString())
        repository.refresh(profileId)
        val initial = database.iptvDao().getChannels(profileId)
        assertEquals(2, initial.size)
        repository.setFavorite(profileId, initial.first { it.tvgId == "stable-1" }.providerKey, true)

        server.enqueue(MockResponse().setResponseCode(200).setBody(refreshedPlaylist()))
        repository.refresh(profileId)

        val refreshed = database.iptvDao().getChannels(profileId)
        assertEquals(1, refreshed.size)
        assertEquals("Yenilenmiş Haber", refreshed.single().name)
        assertTrue(
            requireNotNull(
                database.iptvDao().getUserState(profileId, refreshed.single().providerKey),
            ).isFavorite,
        )
        assertEquals(1, repository.observeCategories(profileId, ContentType.LIVE).first().single().channelCount)
    }

    @Test
    fun `provider sort keeps playlist order for lists and zapping`() = runBlocking {
        val sort = kotlinx.coroutines.flow.MutableStateFlow(ChannelSortOrder.PROVIDER)
        val sorted = PlaylistRepository(database, OkHttpClient(), channelSort = sort)
        server.enqueue(
            MockResponse().setBody(
                """
                #EXTM3U
                #EXTINF:-1 tvg-id="z" group-title="Ulusal",Zeta TV
                http://example.test/z.ts
                #EXTINF:-1 tvg-id="a" group-title="Ulusal",Alfa TV
                http://example.test/a.ts
                #EXTINF:-1 tvg-id="m" group-title="Ulusal",Mega TV
                http://example.test/m.ts
                """.trimIndent(),
            ),
        )
        val profileId = sorted.addSource("Sıralı", server.url("/sira.m3u").toString())
        sorted.refresh(profileId)

        fun names(alphabetical: Boolean) = runBlocking {
            (database.iptvDao().pagingChannels(
                profileId = profileId,
                contentType = ContentType.LIVE.name,
                category = null,
                searchLike = "",
                favoriteOnly = false,
                alphabetical = alphabetical,
            ).load(PagingSource.LoadParams.Refresh(null, 20, false)) as PagingSource.LoadResult.Page<Int, ChannelListItem>)
                .data.map { it.name }
        }
        assertEquals(listOf("Zeta TV", "Alfa TV", "Mega TV"), names(alphabetical = false))
        assertEquals(listOf("Alfa TV", "Mega TV", "Zeta TV"), names(alphabetical = true))

        val zeta = database.iptvDao().getChannels(profileId).first { it.name == "Zeta TV" }
        assertEquals(
            "Alfa TV",
            sorted.adjacentLiveChannel(zeta.id, LiveBrowseContext(), LiveChannelDirection.NEXT)?.name,
        )
        sort.value = ChannelSortOrder.ALPHABETICAL
        assertEquals(null, sorted.adjacentLiveChannel(zeta.id, LiveBrowseContext(), LiveChannelDirection.NEXT))
    }

    @Test
    fun `failed refresh leaves existing library intact`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody(initialPlaylist()))
        val profileId = repository.addSource("Ana Kaynak", server.url("/liste.m3u").toString())
        repository.refresh(profileId)
        val before = database.iptvDao().getChannels(profileId)

        server.enqueue(MockResponse().setResponseCode(503))
        runCatching { repository.refresh(profileId) }

        val after = database.iptvDao().getChannels(profileId)
        assertEquals(before, after)
    }

    @Test
    fun `database search category and favorites are paged`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody(initialPlaylist()))
        val profileId = repository.addSource("Ana Kaynak", server.url("/liste.m3u").toString())
        repository.refresh(profileId)
        val news = database.iptvDao().getChannels(profileId).first { it.groupName == "Haber" }
        repository.setFavorite(profileId, news.providerKey, true)

        val result = database.iptvDao().pagingChannels(
            profileId = profileId,
            contentType = ContentType.LIVE.name,
            category = "Haber",
            searchLike = "%haber%",
            favoriteOnly = true,
        ).load(PagingSource.LoadParams.Refresh(key = null, loadSize = 20, placeholdersEnabled = false))

        val page = result as PagingSource.LoadResult.Page<Int, ChannelListItem>
        assertEquals(listOf("Haber Kanalı"), page.data.map { it.name })
        assertTrue(page.data.single().isFavorite)
    }

    @Test
    fun `M3U paging search uses Turkish canonical names`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """
                #EXTM3U
                #EXTINF:-1 group-title="Spor",Şampiyon
                http://stream.example/live/10.ts
                """.trimIndent(),
            ),
        )
        val profileId = repository.addSource("Arama", server.url("/search.m3u").toString())
        repository.refresh(profileId)

        val result = database.iptvDao().pagingChannels(
            profileId = profileId,
            contentType = ContentType.LIVE.name,
            category = null,
            searchLike = "%sampiyon%",
            favoriteOnly = false,
        ).load(PagingSource.LoadParams.Refresh(key = null, loadSize = 20, placeholdersEnabled = false))

        val page = result as PagingSource.LoadResult.Page<Int, ChannelListItem>
        assertEquals(listOf("Şampiyon"), page.data.map { it.name })
    }

    @Test
    fun `M3U XMLTV refresh uses stored header URL exact tvg id and fresh cache`() = runBlocking {
        val now = System.currentTimeMillis()
        val guideUrl = server.url("/guide.xml").toString()
        server.enqueue(
            MockResponse().setBody(
                """
                #EXTM3U url-tvg="$guideUrl"
                #EXTINF:-1 tvg-id="stable-epg" group-title="Ulusal",Eşleşen
                http://stream.example/live/1.ts
                #EXTINF:-1 group-title="Ulusal",Kimliksiz
                http://stream.example/live/2.ts
                """.trimIndent(),
            ),
        )
        server.enqueue(MockResponse().setBody(xmltv(now)))
        val profileId = repository.addSource("EPG", server.url("/list.m3u").toString())

        repository.refresh(profileId)

        val page = database.iptvDao().pagingChannels(
            profileId,
            ContentType.LIVE.name,
            null,
            "",
            false,
            now,
        ).load(PagingSource.LoadParams.Refresh(null, 20, false)) as PagingSource.LoadResult.Page<Int, ChannelListItem>
        assertEquals("Haber", page.data.first { it.name == "Eşleşen" }.currentProgramTitle)
        assertEquals(null, page.data.first { it.name == "Kimliksiz" }.currentProgramTitle)
        assertEquals(guideUrl, database.iptvDao().getProfile(profileId)?.xmltvUrl)
        assertTrue(database.iptvDao().getProfile(profileId)?.epgUpdatedAt != null)
        assertEquals(false, repository.refreshEpg(profileId, force = false, nowMs = now + 1_000))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `M3U adjacent live lookup respects category favorites and profile boundaries`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """
                #EXTM3U
                #EXTINF:-1 group-title="Spor",Alfa
                http://stream.example/live/1.ts
                #EXTINF:-1 group-title="Spor",Beta
                http://stream.example/live/2.ts
                #EXTINF:-1 group-title="Spor",Gama
                http://stream.example/live/3.ts
                #EXTINF:-1 group-title="Haber",Zeta
                http://stream.example/live/4.ts
                """.trimIndent(),
            ),
        )
        val profileId = repository.addSource("Komşular", server.url("/adjacent.m3u").toString())
        repository.refresh(profileId)
        val channels = database.iptvDao().getChannels(profileId).associateBy { it.name }
        val beta = requireNotNull(channels["Beta"])

        assertEquals(
            "Alfa",
            repository.adjacentLiveChannel(
                beta.id,
                LiveBrowseContext(categoryKey = "Spor"),
                LiveChannelDirection.PREVIOUS,
            )?.name,
        )
        assertEquals(
            "Gama",
            repository.adjacentLiveChannel(
                beta.id,
                LiveBrowseContext(categoryKey = "Spor"),
                LiveChannelDirection.NEXT,
            )?.name,
        )
        repository.setFavorite(profileId, beta.providerKey, true)
        repository.setFavorite(profileId, requireNotNull(channels["Gama"]).providerKey, true)
        assertEquals(
            "Gama",
            repository.adjacentLiveChannel(
                beta.id,
                LiveBrowseContext(favorites = true),
                LiveChannelDirection.NEXT,
            )?.name,
        )
        assertEquals(
            null,
            repository.adjacentLiveChannel(
                999_999L,
                LiveBrowseContext(),
                LiveChannelDirection.NEXT,
            ),
        )
    }

    @Test
    fun `recent M3U live channels are ordered bounded profile scoped and removable`() = runBlocking {
        val playlist = buildString {
            appendLine("#EXTM3U")
            (1..21).forEach { index ->
                appendLine("#EXTINF:-1 group-title=\"Haber\",Kanal $index")
                appendLine("http://stream.example/live/$index.ts")
            }
        }
        server.enqueue(MockResponse().setBody(playlist))
        val profileId = repository.addSource("Geçmiş", server.url("/recent.m3u").toString())
        repository.refresh(profileId)

        database.iptvDao().getChannels(profileId).forEach { channel ->
            repository.recordRecentLiveChannel(profileId, channel.providerKey)
            delay(2)
        }
        val recent = repository.observeRecentLiveChannels(profileId).first()
        assertEquals(20, recent.size)
        assertEquals("Kanal 9", recent.first().name)
        assertTrue(recent.none { it.name == "Kanal 1" })

        repository.removeRecentLiveChannel(profileId, recent.first().channelKey)
        assertEquals(19, repository.observeRecentLiveChannels(profileId).first().size)
        assertEquals(21, database.iptvDao().getChannels(profileId).size)

        server.enqueue(MockResponse().setBody(initialPlaylist()))
        val otherProfile = repository.addSource("Diğer", server.url("/recent-other.m3u").toString())
        repository.refresh(otherProfile)
        assertEquals(emptyList<String>(), repository.observeRecentLiveChannels(otherProfile).first().map { it.name })
    }

    @Test
    fun `categories preserve provider order after refresh`() = runBlocking {
        server.enqueue(MockResponse().setBody(initialPlaylist()))
        val profileId = repository.addSource("Sıralı Kaynak", server.url("/ordered.m3u").toString())
        repository.refresh(profileId)
        server.enqueue(MockResponse().setBody(orderedCategoryPlaylist()))

        repository.refresh(profileId)

        assertEquals(
            listOf("Spor", "Ulusal", "Haber"),
            repository.observeCategories(profileId, ContentType.LIVE).first().map { it.name },
        )
    }

    @Test
    fun `unknown content remains accessible in live fallback`() = runBlocking {
        server.enqueue(MockResponse().setBody(initialPlaylist()))
        val profileId = repository.addSource("Bilinmeyen Tür", server.url("/unknown.m3u").toString())
        repository.refresh(profileId)

        assertTrue(database.iptvDao().getChannels(profileId).all { it.contentType == ContentType.UNKNOWN.name })
        val result = database.iptvDao().pagingChannels(
            profileId = profileId,
            contentType = ContentType.LIVE.name,
            category = null,
            searchLike = "",
            favoriteOnly = false,
        ).load(PagingSource.LoadParams.Refresh(key = null, loadSize = 20, placeholdersEnabled = false))

        val page = result as PagingSource.LoadResult.Page<Int, ChannelListItem>
        assertEquals(2, page.data.size)
    }

    @Test
    fun `content type survives activation and every section paging query returns rows`() = runBlocking {
        val channelsInvalidated = CompletableDeferred<Unit>()
        val observer = object : InvalidationTracker.Observer("channels") {
            override fun onInvalidated(tables: Set<String>) {
                channelsInvalidated.complete(Unit)
            }
        }
        database.invalidationTracker.addObserver(observer)
        try {
            server.enqueue(MockResponse().setBody(contentTypePlaylist()))
            val profileId = repository.addSource("Tür Testi", server.url("/types.m3u").toString())

            repository.refresh(profileId)
            withTimeout(2_000) { channelsInvalidated.await() }

            assertEquals(
                mapOf(
                    "Canlı" to ContentType.LIVE.name,
                    "Film" to ContentType.MOVIE.name,
                    "Dizi" to ContentType.SERIES.name,
                    "Metadata Dizisi" to ContentType.SERIES.name,
                    "Bilinmeyen" to ContentType.UNKNOWN.name,
                ),
                database.iptvDao().getChannels(profileId).associate { it.name to it.contentType },
            )
            assertEquals(2, loadSection(profileId, ContentType.LIVE).size)
            assertEquals(1, loadSection(profileId, ContentType.MOVIE).size)
            assertEquals(2, loadSection(profileId, ContentType.SERIES).size)
        } finally {
            database.invalidationTracker.removeObserver(observer)
        }
    }

    @Test
    fun `home preview is limited and keeps favorite ordering`() = runBlocking {
        server.enqueue(MockResponse().setBody(initialPlaylist()))
        val profileId = repository.addSource("Ana Kaynak", server.url("/home.m3u").toString())
        repository.refresh(profileId)
        val channels = database.iptvDao().getChannels(profileId)
        repository.setFavorite(profileId, channels.last().providerKey, true)

        val preview = repository.observeChannelPreview(profileId, ContentType.LIVE, limit = 1).first()

        assertEquals(1, preview.size)
        assertTrue(preview.single().isFavorite)
    }

    @Test
    fun `cancelled refresh leaves active library and favorites intact`() = runBlocking {
        server.enqueue(MockResponse().setBody(initialPlaylist()))
        val profileId = repository.addSource("Kesinti Kaynağı", server.url("/cancel.m3u").toString())
        repository.refresh(profileId)
        val before = database.iptvDao().getChannels(profileId)
        val favorite = before.first().providerKey
        repository.setFavorite(profileId, favorite, true)
        repository = PlaylistRepository(database, OkHttpClient(), batchSize = 100)
        server.enqueue(
            MockResponse()
                .setBody(SyntheticPlaylistFixtures.create(5_000))
                .throttleBody(12_000, 100, TimeUnit.MILLISECONDS),
        )

        val refreshJob = launch { repository.refresh(profileId) }
        withTimeout(5_000) {
            repository.syncStates.map { it[profileId] }.first {
                it is PlaylistSyncState.Reading && it.processedChannels >= 100
            }
        }
        refreshJob.cancelAndJoin()

        assertEquals(before, database.iptvDao().getChannels(profileId))
        assertTrue(requireNotNull(database.iptvDao().getUserState(profileId, favorite)).isFavorite)
        assertEquals(PlaylistSyncState.Idle, repository.syncStates.value[profileId])
    }

    private fun initialPlaylist() = """
        #EXTM3U
        #EXTINF:-1 tvg-id="stable-1" group-title="Haber",Haber Kanalı
        http://stream.example/account/password/1.ts?token=secret
        #EXTINF:-1 tvg-id="stale-2" group-title="Spor",Spor Kanalı
        http://stream.example/account/password/2.ts?token=secret
    """.trimIndent()

    private fun xmltv(now: Long): String {
        fun stamp(value: Long) = java.time.Instant.ofEpochMilli(value)
            .atOffset(java.time.ZoneOffset.UTC)
            .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss XX"))
        return """
            <tv>
              <programme channel="stable-epg" start="${stamp(now - 60_000)}" stop="${stamp(now + 60_000)}"><title>Haber</title></programme>
              <programme channel="stable-epg" start="${stamp(now + 60_000)}" stop="${stamp(now + 120_000)}"><title>Sonraki</title></programme>
            </tv>
        """.trimIndent()
    }

    private fun refreshedPlaylist() = """
        #EXTM3U
        #EXTINF:-1 tvg-id="stable-1" group-title="Haber",Yenilenmiş Haber
        http://other.example/new/account/1.ts?token=changed
    """.trimIndent()

    private fun orderedCategoryPlaylist() = """
        #EXTM3U
        #EXTINF:-1 group-title="Spor",Spor 1
        http://stream.example/live/1.ts
        #EXTINF:-1 group-title="Ulusal",Ulusal 1
        http://stream.example/live/2.ts
        #EXTINF:-1 group-title="Spor",Spor 2
        http://stream.example/live/3.ts
        #EXTINF:-1 group-title="Haber",Haber 1
        http://stream.example/live/4.ts
    """.trimIndent()

    private fun contentTypePlaylist() = """
        #EXTM3U
        #EXTINF:-1,Canlı
        http://stream.example/LiVe/user/password/1.ts?token=secret
        #EXTINF:-1,Film
        http://stream.example/MOVIE/user/password/2.mkv?token=secret
        #EXTINF:-1,Dizi
        http://stream.example/SeRiEs/user/password/3.mkv?token=secret
        #EXTINF:-1 content-type="series",Metadata Dizisi
        http://stream.example/content/user/password/4.mkv?token=secret
        #EXTINF:-1,Bilinmeyen
        http://stream.example/content/user/password/5.ts?token=secret
    """.trimIndent()

    private suspend fun loadSection(profileId: Long, contentType: ContentType): List<ChannelListItem> {
        val result = database.iptvDao().pagingChannels(
            profileId = profileId,
            contentType = contentType.name,
            category = null,
            searchLike = "",
            favoriteOnly = false,
        ).load(PagingSource.LoadParams.Refresh(key = null, loadSize = 20, placeholdersEnabled = false))
        return (result as PagingSource.LoadResult.Page<Int, ChannelListItem>).data
    }
}

private object SyntheticPlaylistFixtures {
    fun create(count: Int): String = buildString(count * 80) {
        appendLine("#EXTM3U")
        repeat(count) { index ->
            appendLine("#EXTINF:-1 tvg-id=\"interrupt-$index\",Kanal $index")
            appendLine("http://stream.example/live/$index.ts")
        }
    }
}
