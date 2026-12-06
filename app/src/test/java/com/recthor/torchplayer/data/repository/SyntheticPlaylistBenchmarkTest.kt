package com.recthor.torchplayer.data.repository

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.recthor.torchplayer.data.local.ChannelListItem
import com.recthor.torchplayer.data.local.IptvDatabase
import com.recthor.torchplayer.data.m3u.SyntheticM3uFactory
import com.recthor.torchplayer.data.m3u.ContentType
import kotlin.system.measureTimeMillis
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SyntheticPlaylistBenchmarkTest {
    private lateinit var database: IptvDatabase
    private lateinit var server: MockWebServer
    private lateinit var repository: PlaylistRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, IptvDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        server = MockWebServer().apply { start() }
        repository = PlaylistRepository(database, OkHttpClient())
    }

    @After
    fun tearDown() {
        database.close()
        server.shutdown()
    }

    @Test
    fun `measure streaming import and first database page`() = runBlocking {
        for (count in listOf(1_000, 5_000, 20_000, 50_000, 61_272)) {
            server.enqueue(MockResponse().setBody(SyntheticM3uFactory.create(count)))
            val profileId = repository.addSource("Sentetik $count", server.url("/playlist-$count.m3u").toString())
            val importMs = measureTimeMillis { repository.refresh(profileId) }
            lateinit var result: PagingSource.LoadResult<Int, ChannelListItem>
            val queryMs = measureTimeMillis {
                result = database.iptvDao().pagingChannels(
                    profileId = profileId,
                    contentType = ContentType.LIVE.name,
                    category = null,
                    searchLike = "",
                    favoriteOnly = false,
                ).load(PagingSource.LoadParams.Refresh(null, 60, false))
            }
            val page = result as PagingSource.LoadResult.Page<Int, ChannelListItem>
            assertEquals(60.coerceAtMost(count), page.data.size)
            assertEquals(count, database.iptvDao().getProfile(profileId)?.channelCount)
            println("M3U_BENCHMARK channels=$count importMs=$importMs firstPageQueryMs=$queryMs")
        }
    }

    @Test
    fun `compare batch sizes with exact large playlist`() = runBlocking {
        val count = 61_272
        for (batchSize in listOf(500, 1_000, 2_000)) {
            val measuredRepository = PlaylistRepository(database, OkHttpClient(), batchSize = batchSize)
            server.enqueue(MockResponse().setBody(SyntheticM3uFactory.create(count)))
            val profileId = measuredRepository.addSource(
                "Batch $batchSize",
                server.url("/batch-$batchSize.m3u").toString(),
            )
            lateinit var importResult: PlaylistImportResult
            val totalMs = measureTimeMillis { importResult = measuredRepository.refresh(profileId) }
            val timing = importResult.performance
            assertEquals(count, importResult.channelCount)
            println(
                "M3U_BATCH_BENCHMARK channels=$count batchSize=$batchSize totalMs=$totalMs " +
                    "connectMs=${timing.connectMs} readParseMs=${timing.readParseMs} " +
                    "identityMs=${timing.identityAndMappingMs} stagingMs=${timing.stagingInsertMs} " +
                    "activationMs=${timing.activationMs} cleanupMs=${timing.staleCleanupMs}",
            )
            measuredRepository.deleteSource(profileId)
        }
    }
}
