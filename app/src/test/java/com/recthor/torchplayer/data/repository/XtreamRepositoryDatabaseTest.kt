package com.recthor.torchplayer.data.repository

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.recthor.torchplayer.core.security.CredentialCipher
import com.recthor.torchplayer.data.local.IptvDatabase
import com.recthor.torchplayer.data.local.MovieListItem
import com.recthor.torchplayer.data.local.SeriesListItem
import com.recthor.torchplayer.data.local.SourceType
import com.recthor.torchplayer.data.local.XtreamLiveListItem
import com.recthor.torchplayer.data.m3u.ContentType
import com.recthor.torchplayer.data.xtream.XtreamAccount
import com.recthor.torchplayer.data.xtream.XtreamApiException
import com.recthor.torchplayer.data.xtream.XtreamCatalog
import com.recthor.torchplayer.data.xtream.XtreamCategory
import com.recthor.torchplayer.data.xtream.XtreamCredentials
import com.recthor.torchplayer.data.xtream.XtreamEpisode
import com.recthor.torchplayer.data.xtream.XtreamFailure
import com.recthor.torchplayer.data.xtream.XtreamLiveStream
import com.recthor.torchplayer.data.xtream.XtreamMovie
import com.recthor.torchplayer.data.xtream.XtreamMovieDetail
import com.recthor.torchplayer.data.xtream.XtreamSeason
import com.recthor.torchplayer.data.xtream.XtreamSeries
import com.recthor.torchplayer.data.xtream.XtreamSeriesInfo
import com.recthor.torchplayer.data.xtream.XtreamService
import com.recthor.torchplayer.playback.LiveBrowseContext
import com.recthor.torchplayer.playback.LiveChannelDirection
import com.recthor.torchplayer.playback.WatchProgressPolicy
import com.recthor.torchplayer.playback.WatchProgressContentType
import com.recthor.torchplayer.feature.home.HomeLanguagePolicy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayInputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class XtreamRepositoryDatabaseTest {
    private lateinit var database: IptvDatabase
    private lateinit var service: FakeXtreamService
    private lateinit var repository: XtreamRepository

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, IptvDatabase::class.java)
            .allowMainThreadQueries().build()
        service = FakeXtreamService()
        repository = XtreamRepository(database, service, FakeCipher())
    }

    @After fun tearDown() = database.close()

    @Test
    fun `source credentials are encrypted and catalogs remain profile isolated`() = runBlocking {
        val first = repository.addSource("Birinci", "http://example.test:8080/", "user-one", "pass-one")
        repository.refresh(first) {}
        val second = repository.addSource("İkinci", "https://other.test/panel", "user-two", "pass-two")
        service.catalog = service.catalog.copy(
            liveStreams = listOf(service.catalog.liveStreams.single().copy(name = "İkinci Kanal")),
        )
        repository.refresh(second) {}

        val firstProfile = requireNotNull(database.iptvDao().getProfile(first))
        assertEquals(SourceType.XTREAM.name, firstProfile.sourceType)
        assertNotEquals("user-one", firstProfile.usernameSecret)
        assertNotEquals("pass-one", firstProfile.passwordSecret)
        assertEquals(1, repository.count(first, ContentType.LIVE, null).first())
        assertEquals(1, repository.count(second, ContentType.LIVE, null).first())
        assertEquals("Canlı Kanal", loadLive(first).single().name)
        assertEquals("İkinci Kanal", loadLive(second).single().name)
    }

    @Test
    fun `category order counts paging and favorites survive refresh`() = runBlocking {
        val profileId = repository.addSource("Kaynak", "http://example.test", "user", "pass")
        repository.refresh(profileId) {}

        assertEquals(listOf("Spor", "Ulusal"), repository.categories(profileId, ContentType.LIVE).first().map { it.name })
        assertEquals(1, repository.count(profileId, ContentType.LIVE, "10").first())
        assertEquals(1, repository.count(profileId, ContentType.MOVIE, null).first())
        assertEquals(1, repository.count(profileId, ContentType.SERIES, null).first())
        assertEquals(1, loadMovies(profileId).size)
        assertEquals(1, loadSeries(profileId).size)

        repository.toggleFavorite(profileId, ContentType.MOVIE, 20, true)
        repository.refresh(profileId) {}
        assertTrue(loadMovies(profileId, favorites = true).single().isFavorite)
    }

    @Test
    fun `Xtream XMLTV maps exact epg channel id in profile scoped paging`() = runBlocking {
        val now = System.currentTimeMillis()
        service.xmltv = xmltv(now)
        val profileId = repository.addSource("EPG", "http://example.test", "user", "pass")
        repository.refresh(profileId) {}

        val rows = page(database.xtreamDao().pagingLive(profileId, null, "", false, now))
        assertEquals("Canlı Program", rows.single().currentProgramTitle)
        assertEquals("Sonraki Program", rows.single().nextProgramTitle)
        assertTrue(database.iptvDao().getProfile(profileId)?.epgUpdatedAt != null)
        assertFalse(repository.refreshEpg(profileId, force = false, nowMs = now + 1_000))
    }

    @Test
    fun `each viewer keeps their own favorites`() = runBlocking {
        val profileId = repository.addSource("Kaynak", "http://example.test", "user", "pass")
        repository.refresh(profileId) {}
        val swapper = com.recthor.torchplayer.data.local.UserStateSwapper(database)
        repository.toggleFavorite(profileId, ContentType.MOVIE, 20, true)

        swapper.switchTo(1)
        assertEquals(1L, swapper.checkedOutUser())
        assertTrue(loadMovies(profileId, favorites = true).isEmpty())
        repository.toggleFavorite(profileId, ContentType.LIVE, 10, true)

        swapper.switchTo(0)
        assertEquals(1, loadMovies(profileId, favorites = true).size)
        assertTrue(loadLive(profileId, favorites = true).isEmpty())

        swapper.switchTo(1)
        assertTrue(loadMovies(profileId, favorites = true).isEmpty())
        assertEquals(1, loadLive(profileId, favorites = true).size)

        swapper.switchTo(0)
        swapper.forget(1)
        swapper.switchTo(1)
        assertTrue("forgotten viewer starts empty", loadLive(profileId, favorites = true).isEmpty())
    }

    @Test
    fun `guide falls back to the per stream EPG when XMLTV has nothing`() = runBlocking {
        val now = System.currentTimeMillis()
        val profileId = repository.addSource("EPG", "http://example.test", "user", "pass")
        repository.refresh(profileId) {}
        service.shortEpg = listOf(
            com.recthor.torchplayer.data.xtream.XtreamEpgListing("Haberler", "Gündem", now - 600_000, now + 1_200_000),
            com.recthor.torchplayer.data.xtream.XtreamEpgListing("Film", null, now + 1_200_000, now + 5_000_000),
        )

        repository.ensureGuide(profileId, 10, now - 1_800_000, now + 14_400_000, nowMs = now)
        repository.ensureGuide(profileId, 10, now - 1_800_000, now + 14_400_000, nowMs = now + 1_000)

        assertEquals(1, service.shortEpgCalls)
        val row = repository.observeGuide(profileId, 10, now - 1_800_000, now + 14_400_000).first()
        assertEquals(listOf("Haberler", "Film"), row.map { it.title })
        assertEquals("Haberler", repository.observeLiveEpg(profileId, 10, now).first()?.currentTitle)
    }

    private fun xmltv(now: Long): String {
        fun stamp(value: Long) = java.time.Instant.ofEpochMilli(value)
            .atOffset(java.time.ZoneOffset.UTC)
            .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss XX"))
        return """
            <tv>
              <programme channel="epg-1" start="${stamp(now - 60_000)}" stop="${stamp(now + 60_000)}"><title>Canlı Program</title></programme>
              <programme channel="epg-1" start="${stamp(now + 60_000)}" stop="${stamp(now + 120_000)}"><title>Sonraki Program</title></programme>
            </tv>
        """.trimIndent()
    }

    @Test
    fun `failed catalog sync preserves previous library`() = runBlocking {
        val profileId = repository.addSource("Kaynak", "http://example.test", "user", "pass")
        repository.refresh(profileId) {}
        val before = loadLive(profileId)
        service.failCatalog = true

        val error = runCatching { repository.refresh(profileId) {} }.exceptionOrNull()

        assertTrue(error is XtreamSyncException)
        assertEquals(before, loadLive(profileId))
    }

    @Test
    fun `failed initial catalog sync does not create a source profile`() = runBlocking {
        service.failCatalog = true

        val error = runCatching {
            repository.addAndSyncSource(
                "Kaynak",
                "http://example.test",
                "user",
                "pass",
            ) {}
        }.exceptionOrNull()

        assertTrue(error is XtreamSyncException)
        assertTrue(database.iptvDao().observeProfiles().first().isEmpty())
    }

    @Test
    fun `failed source edit preserves prior credentials and playable library`() = runBlocking {
        val profileId = repository.addSource("Kaynak", "http://example.test", "user", "pass")
        repository.refresh(profileId) {}
        val profileBefore = requireNotNull(database.iptvDao().getProfile(profileId))
        val liveBefore = loadLive(profileId)
        service.failCatalog = true

        val error = runCatching {
            repository.updateAndSyncSource(
                profileId,
                "Yeni Kaynak",
                "https://new.example.test/panel",
                "new-user",
                "new-pass",
            ) {}
        }.exceptionOrNull()

        assertTrue(error is XtreamSyncException)
        assertEquals(profileBefore, database.iptvDao().getProfile(profileId))
        assertEquals(liveBefore, loadLive(profileId))
    }

    @Test
    fun `movie and series details are fetched lazily and cached`() = runBlocking {
        val profileId = repository.addSource("Kaynak", "http://example.test", "user", "pass")
        repository.refresh(profileId) {}
        assertEquals(0, service.movieDetailCalls)
        assertEquals(0, service.seriesInfoCalls)

        repository.ensureMovieDetail(profileId, 20)
        repository.ensureMovieDetail(profileId, 20)
        repository.ensureSeriesDetail(profileId, 30)
        repository.ensureSeriesDetail(profileId, 30)

        assertEquals(1, service.movieDetailCalls)
        assertEquals(1, service.seriesInfoCalls)
        assertEquals(listOf(1, 2), repository.observeSeasons(profileId, 30).first().map { it.seasonNumber })
        assertEquals(listOf(101L, 201L), repository.observeEpisodes(profileId, 30, null).first().map { it.providerEpisodeId })
        assertFalse(repository.moviePlayback(profileId, 20).url.contains(" "))
        assertTrue(repository.episodePlayback(profileId, 101).url.endsWith("/101.mkv"))
        assertEquals(null, repository.episodeNeighbors(profileId, 101).previousEpisodeId)
        assertEquals(201L, repository.episodeNeighbors(profileId, 101).nextEpisodeId)
        assertEquals(101L, repository.episodeNeighbors(profileId, 201).previousEpisodeId)
        assertEquals(null, repository.episodeNeighbors(profileId, 201).nextEpisodeId)
    }

    @Test
    fun `watch progress is profile aware, refresh safe and reset preserves favorite`() = runBlocking {
        val profileId = repository.addSource("İzleme", "http://example.test", "user", "pass")
        repository.refresh(profileId) {}
        repository.ensureSeriesDetail(profileId, 30)
        repository.toggleFavorite(profileId, ContentType.MOVIE, 20, true)

        repository.saveWatchProgress(profileId, WatchProgressContentType.MOVIE, 20, 5_000L, 5_400_000L)
        assertEquals(
            0L,
            requireNotNull(
                repository.observeWatchProgress(profileId, WatchProgressContentType.MOVIE, 20).first(),
            ).positionMs,
        )
        repository.saveWatchProgress(profileId, WatchProgressContentType.MOVIE, 20, 42_000L, 5_400_000L)
        repository.saveWatchProgress(profileId, WatchProgressContentType.EPISODE, 101, 90_000L, 600_000L)
        repository.saveWatchProgress(profileId, WatchProgressContentType.EPISODE, 201, 570_000L, 600_000L)

        val movieState = requireNotNull(
            repository.observeWatchProgress(profileId, WatchProgressContentType.MOVIE, 20).first(),
        )
        assertTrue(movieState.isFavorite)
        assertEquals(42_000L, movieState.positionMs)
        assertEquals(5_400_000L, movieState.durationMs)
        repository.toggleFavorite(profileId, ContentType.MOVIE, 20, false)
        assertEquals(
            42_000L,
            requireNotNull(
                repository.observeWatchProgress(profileId, WatchProgressContentType.MOVIE, 20).first(),
            ).positionMs,
        )
        repository.toggleFavorite(profileId, ContentType.MOVIE, 20, true)
        assertTrue(
            requireNotNull(
                repository.observeWatchProgress(profileId, WatchProgressContentType.EPISODE, 201).first(),
            ).isCompleted,
        )
        assertEquals(2, repository.observeContinueWatching(profileId, 10).first().size)

        repository.dismissContinueWatching(profileId, WatchProgressContentType.MOVIE, 20)
        assertEquals(1, repository.observeContinueWatching(profileId, 10).first().size)
        assertTrue(
            requireNotNull(
                repository.observeWatchProgress(profileId, WatchProgressContentType.MOVIE, 20).first(),
            ).isFavorite,
        )
        repository.saveWatchProgress(profileId, WatchProgressContentType.MOVIE, 20, 84_000L, 5_400_000L)
        assertEquals(2, repository.observeContinueWatching(profileId, 10).first().size)

        val otherProfile = repository.addSource("Diğer", "http://other.example.test", "other", "pass")
        assertEquals(
            null,
            repository.observeWatchProgress(otherProfile, WatchProgressContentType.MOVIE, 20).first(),
        )

        repository.refresh(profileId) {}
        assertEquals(
            84_000L,
            requireNotNull(
                repository.observeWatchProgress(profileId, WatchProgressContentType.MOVIE, 20).first(),
            ).positionMs,
        )

        repository.resetWatchProgress(profileId, WatchProgressContentType.MOVIE, 20)
        val reset = requireNotNull(
            repository.observeWatchProgress(profileId, WatchProgressContentType.MOVIE, 20).first(),
        )
        assertTrue(reset.isFavorite)
        assertEquals(0L, reset.positionMs)
        assertFalse(reset.isCompleted)
        assertTrue(WatchProgressPolicy.isMeaningful(42_000L, 5_400_000L))
    }

    @Test
    fun `recent Xtream live channels are profile scoped ordered and removable`() = runBlocking {
        val profileId = repository.addSource("Geçmiş", "http://example.test", "user", "pass")
        repository.refresh(profileId) {}

        repository.recordRecentLiveChannel(profileId, 10)
        repository.recordRecentLiveChannel(profileId, 10)
        assertEquals(listOf(10L), repository.observeRecentLiveChannels(profileId).first().map { it.contentId })

        repository.removeRecentLiveChannel(profileId, 10)
        assertEquals(emptyList<Long>(), repository.observeRecentLiveChannels(profileId).first().map { it.contentId })
        assertTrue(loadLive(profileId).isNotEmpty())

        val otherProfile = repository.addSource("Diğer", "http://other.example.test", "other", "pass")
        assertEquals(emptyList<Long>(), repository.observeRecentLiveChannels(otherProfile).first().map { it.contentId })
        repository.recordRecentLiveChannel(profileId, 10)
        assertEquals(listOf(10L), repository.observeRecentLiveChannels(profileId).first().map { it.contentId })
    }

    @Test
    fun `home previews use bounded database queries`() = runBlocking {
        val profileId = repository.addSource("Kaynak", "http://example.test", "user", "pass")
        repository.refresh(profileId) {}

        assertEquals(1, repository.observeLivePreview(profileId, limit = 1).first().size)
        assertEquals(1, repository.observeMoviePreview(profileId, limit = 1).first().size)
        assertEquals(1, repository.observeSeriesPreview(profileId, limit = 1).first().size)
    }

    @Test
    fun `home discovery excludes German categories while explicit favorites remain available`() = runBlocking {
        val live = service.catalog.liveStreams.single()
        val movie = service.catalog.movies.single()
        val series = service.catalog.series.single()
        service.catalog = service.catalog.copy(
            liveCategories = listOf(XtreamCategory("de-live", "[DE] Canlı"), XtreamCategory("tr-live", "Ulusal")),
            liveStreams = listOf(
                live.copy(providerStreamId = 10, name = "Deutsch Live", providerCategoryId = "de-live"),
                live.copy(providerStreamId = 11, name = "Türkçe Live", providerCategoryId = "tr-live"),
                live.copy(providerStreamId = 12, name = "DE | Başlık Live", providerCategoryId = "tr-live"),
            ),
            movieCategories = listOf(XtreamCategory("de-movie", "GERMAN"), XtreamCategory("tr-movie", "Aksiyon")),
            movies = listOf(
                movie.copy(providerStreamId = 20, name = "Deutsch Film", providerCategoryId = "de-movie"),
                movie.copy(providerStreamId = 21, name = "Türkçe Film", providerCategoryId = "tr-movie"),
                movie.copy(providerStreamId = 22, name = "[DE] Başlık Film", providerCategoryId = "tr-movie"),
            ),
            seriesCategories = listOf(XtreamCategory("de-series", "DEUTSCH"), XtreamCategory("tr-series", "Drama")),
            series = listOf(
                series.copy(providerSeriesId = 30, name = "Deutsch Serie", providerCategoryId = "de-series"),
                series.copy(providerSeriesId = 31, name = "Türkçe Dizi", providerCategoryId = "tr-series"),
                series.copy(providerSeriesId = 32, name = "GER - Başlık Dizi", providerCategoryId = "tr-series"),
            ),
        )
        val profileId = repository.addSource("Dil", "http://example.test", "user", "pass")
        repository.refresh(profileId) {}

        suspend fun excluded(type: ContentType) = repository.categories(profileId, type).first()
            .filter { HomeLanguagePolicy.isGermanCategory(it.name) }
            .map { it.providerCategoryId }

        assertEquals(
            listOf("Türkçe Live"),
            repository.observeLivePreview(profileId, excludedCategoryIds = excluded(ContentType.LIVE), excludeGermanTitlePrefixes = true).first().map { it.name },
        )
        assertEquals(
            listOf("Türkçe Film"),
            repository.observeMoviePreview(profileId, excludedCategoryIds = excluded(ContentType.MOVIE), excludeGermanTitlePrefixes = true).first().map { it.name },
        )
        assertEquals(
            listOf("Türkçe Dizi"),
            repository.observeSeriesPreview(profileId, excludedCategoryIds = excluded(ContentType.SERIES), excludeGermanTitlePrefixes = true).first().map { it.name },
        )

        repository.toggleFavorite(profileId, ContentType.LIVE, 10, true)
        assertEquals(
            listOf("Deutsch Live"),
            repository.observeLivePreview(profileId, favorites = true).first().map { it.name },
        )
    }

    @Test
    fun `Xtream live movie and series paging search uses Turkish canonical names`() = runBlocking {
        service.catalog = service.catalog.copy(
            liveStreams = listOf(service.catalog.liveStreams.single().copy(name = "Şampiyon")),
            movies = listOf(service.catalog.movies.single().copy(name = "Gönül")),
            series = listOf(service.catalog.series.single().copy(name = "Üç Kız Kardeş")),
        )
        val profileId = repository.addSource("Arama", "http://example.test", "user", "pass")
        repository.refresh(profileId) {}

        assertEquals(
            listOf("Şampiyon"),
            page(database.xtreamDao().pagingLive(profileId, null, "%sampiyon%", false)).map { it.name },
        )
        assertEquals(
            listOf("Gönül"),
            page(database.xtreamDao().pagingMovies(profileId, null, "%gonul%", false, false)).map { it.name },
        )
        assertEquals(
            listOf("Üç Kız Kardeş"),
            page(database.xtreamDao().pagingSeries(profileId, null, "%uc kiz kardes%", false, false)).map { it.name },
        )
    }

    @Test
    fun `Xtream adjacent live lookup respects category favorites and profile boundaries`() = runBlocking {
        val source = service.catalog.liveStreams.single()
        service.catalog = service.catalog.copy(
            liveStreams = listOf(
                source.copy(providerStreamId = 10, name = "Alfa", providerCategoryId = "10"),
                source.copy(providerStreamId = 11, name = "Beta", providerCategoryId = "10"),
                source.copy(providerStreamId = 12, name = "Gama", providerCategoryId = "10"),
                source.copy(providerStreamId = 13, name = "Zeta", providerCategoryId = "11"),
            ),
        )
        val profileId = repository.addSource("Komşular", "http://example.test", "user", "pass")
        repository.refresh(profileId) {}

        assertEquals(
            "Alfa",
            repository.adjacentLive(profileId, 11, LiveBrowseContext(categoryKey = "10"), LiveChannelDirection.PREVIOUS)
                ?.name,
        )
        assertEquals(
            "Gama",
            repository.adjacentLive(profileId, 11, LiveBrowseContext(categoryKey = "10"), LiveChannelDirection.NEXT)
                ?.name,
        )
        repository.toggleFavorite(profileId, ContentType.LIVE, 11, true)
        repository.toggleFavorite(profileId, ContentType.LIVE, 12, true)
        assertEquals(
            "Gama",
            repository.adjacentLive(profileId, 11, LiveBrowseContext(favorites = true), LiveChannelDirection.NEXT)
                ?.name,
        )
        assertEquals(
            null,
            repository.adjacentLive(profileId, 999_999L, LiveBrowseContext(), LiveChannelDirection.NEXT),
        )
    }

    @Test
    fun `provider sort follows channel numbers for lists and zapping`() = runBlocking {
        val sort = kotlinx.coroutines.flow.MutableStateFlow(ChannelSortOrder.PROVIDER)
        val sorted = XtreamRepository(database, service, FakeCipher(), channelSort = sort)
        val template = service.catalog.liveStreams.single()
        service.catalog = service.catalog.copy(
            liveStreams = listOf(
                template.copy(providerStreamId = 1, name = "Alfa", channelNumber = 3),
                template.copy(providerStreamId = 2, name = "Gama", channelNumber = 1),
                template.copy(providerStreamId = 3, name = "Beta", channelNumber = 2),
                template.copy(providerStreamId = 4, name = "Aaa Numarasız", channelNumber = null),
            ),
        )
        val profileId = sorted.addSource("Sıra", "http://example.test", "user", "pass")
        sorted.refresh(profileId) {}

        assertEquals(
            listOf("Gama", "Beta", "Alfa", "Aaa Numarasız"),
            page(database.xtreamDao().pagingLive(profileId, null, "", false, alphabetical = false)).map { it.name },
        )
        assertEquals("Beta", sorted.adjacentLive(profileId, 2, LiveBrowseContext(), LiveChannelDirection.NEXT)?.name)
        assertEquals("Gama", sorted.adjacentLive(profileId, 3, LiveBrowseContext(), LiveChannelDirection.PREVIOUS)?.name)
        assertEquals(
            "Aaa Numarasız",
            sorted.adjacentLive(profileId, 1, LiveBrowseContext(), LiveChannelDirection.NEXT)?.name,
        )

        sort.value = ChannelSortOrder.ALPHABETICAL
        assertEquals(
            listOf("Aaa Numarasız", "Alfa", "Beta", "Gama"),
            page(database.xtreamDao().pagingLive(profileId, null, "", false, alphabetical = true)).map { it.name },
        )
        assertEquals("Alfa", sorted.adjacentLive(profileId, 4, LiveBrowseContext(), LiveChannelDirection.NEXT)?.name)
    }

    @Test
    fun `user hidden categories drop out of counts, lists and zapping`() = runBlocking {
        val hidden = kotlinx.coroutines.flow.MutableStateFlow(emptySet<String>())
        val repo = XtreamRepository(
            database, service, FakeCipher(),
            userHiddenCategories = { _, type -> hidden.map { if (type == ContentType.LIVE) it else emptySet() } },
        )
        val template = service.catalog.liveStreams.single()
        service.catalog = service.catalog.copy(
            liveStreams = listOf(
                template.copy(providerStreamId = 1, name = "Spor 1", providerCategoryId = "10"),
                template.copy(providerStreamId = 2, name = "Haber", providerCategoryId = "11"),
                template.copy(providerStreamId = 3, name = "Spor 2", providerCategoryId = "10"),
            ),
        )
        val profileId = repo.addSource("Gizli", "http://example.test", "user", "pass")
        repo.refresh(profileId) {}
        assertEquals(3, repo.count(profileId, ContentType.LIVE, null).first())

        hidden.value = setOf("11")
        assertEquals(2, repo.count(profileId, ContentType.LIVE, null).first())
        assertEquals("Spor 2", repo.adjacentLive(profileId, 1, LiveBrowseContext(), LiveChannelDirection.NEXT)?.name)
        // Hidden categories stay listed so the user can bring them back.
        assertEquals(listOf("10", "11"), repo.categories(profileId, ContentType.LIVE).first().map { it.providerCategoryId })

        hidden.value = emptySet()
        assertEquals(3, repo.count(profileId, ContentType.LIVE, null).first())
    }

    @Test
    fun `typed channel numbers use provider numbers and fall back to position`() = runBlocking {
        val template = service.catalog.liveStreams.single()
        service.catalog = service.catalog.copy(
            liveStreams = listOf(
                template.copy(providerStreamId = 1, name = "Bir", channelNumber = 101),
                template.copy(providerStreamId = 2, name = "İki", channelNumber = 7),
                template.copy(providerStreamId = 3, name = "Üç", channelNumber = null),
            ),
        )
        val profileId = repository.addSource("Numara", "http://example.test", "user", "pass")
        repository.refresh(profileId) {}

        assertEquals("İki", repository.liveByNumber(profileId, 7)?.name)
        assertEquals("Bir", repository.liveByNumber(profileId, 101)?.name)
        // No channel carries number 2: take the 2nd channel in provider order (7, 101, unnumbered).
        assertEquals("Bir", repository.liveByNumber(profileId, 2)?.name)
        assertEquals(null, repository.liveByNumber(profileId, 0))
        assertEquals(null, repository.liveByNumber(profileId, 50))
    }

    @Test
    fun `my list holds favorited movies and series`() = runBlocking {
        val profileId = repository.addSource("Liste", "http://example.test", "user", "pass")
        repository.refresh(profileId) {}
        assertEquals(emptyList<MovieListItem>(), repository.observeFavoriteMovies(profileId).first())

        val movie = loadMovies(profileId).first()
        val series = loadSeries(profileId).first()
        repository.toggleFavorite(profileId, ContentType.MOVIE, movie.providerStreamId, true)
        repository.toggleFavorite(profileId, ContentType.SERIES, series.providerSeriesId, true)

        assertEquals(listOf(movie.providerStreamId), repository.observeFavoriteMovies(profileId).first().map { it.providerStreamId })
        assertEquals(listOf(series.providerSeriesId), repository.observeFavoriteSeries(profileId).first().map { it.providerSeriesId })
        assertTrue(repository.observeFavoriteMovies(profileId).first().single().isFavorite)
    }

    private suspend fun loadLive(profileId: Long, favorites: Boolean = false): List<XtreamLiveListItem> =
        page(database.xtreamDao().pagingLive(profileId, null, "", favorites))

    private suspend fun loadMovies(profileId: Long, favorites: Boolean = false): List<MovieListItem> =
        page(database.xtreamDao().pagingMovies(profileId, null, "", favorites, false))

    private suspend fun loadSeries(profileId: Long, favorites: Boolean = false): List<SeriesListItem> =
        page(database.xtreamDao().pagingSeries(profileId, null, "", favorites, false))

    private suspend fun <T : Any> page(source: PagingSource<Int, T>): List<T> {
        val result = source.load(PagingSource.LoadParams.Refresh(null, 20, false))
        return (result as PagingSource.LoadResult.Page<Int, T>).data
    }
}

private class FakeCipher : CredentialCipher {
    override fun encrypt(value: String) = "encrypted:$value"
    override fun decrypt(value: String) = value.removePrefix("encrypted:")
}

private class FakeXtreamService : XtreamService {
    var failCatalog = false
    var movieDetailCalls = 0
    var seriesInfoCalls = 0
    var xmltv: String? = null
    var shortEpg: List<com.recthor.torchplayer.data.xtream.XtreamEpgListing> = emptyList()
    var shortEpgCalls = 0
    val account = XtreamAccount(true, "Active", null, null, 1, 2, "Europe/Istanbul", listOf("ts"))
    var catalog = XtreamCatalog(
        account = account,
        liveCategories = listOf(XtreamCategory("10", "Spor"), XtreamCategory("11", "Ulusal")),
        liveStreams = listOf(
            XtreamLiveStream(10, "Canlı Kanal", "10", null, "epg-1", 1, null, true, 120, null, null, "ts"),
        ),
        movieCategories = listOf(XtreamCategory("20", "Aksiyon")),
        movies = listOf(XtreamMovie(20, "Film", "20", null, "mkv", 1_700_000_000_000L, 7.0, 3.5, null)),
        seriesCategories = listOf(XtreamCategory("30", "Drama")),
        series = listOf(
            XtreamSeries(
                30, "Dizi", "30", null, "Özet", null, null, "Drama", null, 8.0,
                null, 1_700_000_000_000L, null, null,
            ),
        ),
    )

    override suspend fun authenticate(serverUrl: String, credentials: XtreamCredentials) = account
    override suspend fun withXmltvStream(
        serverUrl: String,
        credentials: XtreamCredentials,
        consume: suspend (java.io.InputStream) -> Unit,
    ) {
        consume(ByteArrayInputStream(requireNotNull(xmltv).toByteArray()))
    }
    override suspend fun fetchShortEpg(serverUrl: String, credentials: XtreamCredentials, streamId: Long, limit: Int) =
        shortEpg.also { shortEpgCalls++ }
    override suspend fun fetchCatalog(serverUrl: String, credentials: XtreamCredentials, account: XtreamAccount): XtreamCatalog {
        if (failCatalog) throw XtreamApiException(XtreamFailure.UNREACHABLE)
        return catalog
    }
    override suspend fun fetchMovieDetail(serverUrl: String, credentials: XtreamCredentials, streamId: Long): XtreamMovieDetail {
        movieDetailCalls++
        return XtreamMovieDetail("Konu", "Oyuncu", "Yönetmen", "Drama", "2025", "90 dk", 5400, null, null, "1")
    }
    override suspend fun fetchSeriesInfo(serverUrl: String, credentials: XtreamCredentials, seriesId: Long): XtreamSeriesInfo {
        seriesInfoCalls++
        return XtreamSeriesInfo(
            seasons = listOf(XtreamSeason(1, "Birinci", 1, 0), XtreamSeason(2, "İkinci", 1, 1)),
            episodes = listOf(
                XtreamEpisode(101, 1, 1, "Bölüm 1", "mkv", null, null, null, null, null, null, null, 0),
                XtreamEpisode(201, 2, 1, "Bölüm 2", "mkv", null, null, null, null, null, null, null, 0),
            ),
        )
    }
}
