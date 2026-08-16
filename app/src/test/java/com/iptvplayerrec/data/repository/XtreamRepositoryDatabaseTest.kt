package com.iptvplayerrec.data.repository

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.iptvplayerrec.core.security.CredentialCipher
import com.iptvplayerrec.data.local.IptvDatabase
import com.iptvplayerrec.data.local.MovieListItem
import com.iptvplayerrec.data.local.SeriesListItem
import com.iptvplayerrec.data.local.SourceType
import com.iptvplayerrec.data.local.XtreamLiveListItem
import com.iptvplayerrec.data.m3u.ContentType
import com.iptvplayerrec.data.xtream.XtreamAccount
import com.iptvplayerrec.data.xtream.XtreamApiException
import com.iptvplayerrec.data.xtream.XtreamCatalog
import com.iptvplayerrec.data.xtream.XtreamCategory
import com.iptvplayerrec.data.xtream.XtreamCredentials
import com.iptvplayerrec.data.xtream.XtreamEpisode
import com.iptvplayerrec.data.xtream.XtreamFailure
import com.iptvplayerrec.data.xtream.XtreamLiveStream
import com.iptvplayerrec.data.xtream.XtreamMovie
import com.iptvplayerrec.data.xtream.XtreamMovieDetail
import com.iptvplayerrec.data.xtream.XtreamSeason
import com.iptvplayerrec.data.xtream.XtreamSeries
import com.iptvplayerrec.data.xtream.XtreamSeriesInfo
import com.iptvplayerrec.data.xtream.XtreamService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
    }

    @Test
    fun `home previews use bounded database queries`() = runBlocking {
        val profileId = repository.addSource("Kaynak", "http://example.test", "user", "pass")
        repository.refresh(profileId) {}

        assertEquals(1, repository.observeLivePreview(profileId, limit = 1).first().size)
        assertEquals(1, repository.observeMoviePreview(profileId, limit = 1).first().size)
        assertEquals(1, repository.observeSeriesPreview(profileId, limit = 1).first().size)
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
