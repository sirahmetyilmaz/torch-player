package com.recthor.torchplayer.data.epg

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.recthor.torchplayer.data.local.IptvDatabase
import com.recthor.torchplayer.data.local.PlaylistProfileEntity
import java.io.ByteArrayInputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EpgCacheDatabaseTest {
    private lateinit var database: IptvDatabase
    private lateinit var writer: EpgCacheWriter

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, IptvDatabase::class.java).allowMainThreadQueries().build()
        writer = EpgCacheWriter(database)
    }

    @After fun tearDown() = database.close()

    @Test
    fun `atomic refresh supports current next boundaries and profile isolation`() = runBlocking {
        val firstProfile = profile("Bir")
        val secondProfile = profile("İki")
        val now = 2_000_000L
        writer.refresh(firstProfile, stream(xml("Kanal A", now - 1_000, now + 1_000, "Sıradaki A")), now)
        writer.refresh(secondProfile, stream(xml("Kanal B", now - 1_000, now + 1_000, "Sıradaki B")), now)

        val first = database.epgDao().observeNowNext(firstProfile, "stable-id", now).first()
        val second = database.epgDao().observeNowNext(secondProfile, "stable-id", now).first()
        assertEquals("Kanal A", first?.currentTitle)
        assertEquals("Sıradaki A", first?.nextTitle)
        assertEquals("Kanal B", second?.currentTitle)
        assertEquals("Sıradaki B", second?.nextTitle)
        assertEquals("Sıradaki A", database.epgDao().observeNowNext(firstProfile, "stable-id", now + 1_000).first()?.currentTitle)
        assertNull(database.epgDao().observeNowNext(firstProfile, "stable-id", now + 3_000).first())
        assertEquals(now, database.iptvDao().getProfile(firstProfile)?.epgUpdatedAt)
    }

    @Test
    fun `failed refresh preserves active cache and successful refresh cleans retention`() = runBlocking {
        val profileId = profile("Atomic")
        val now = 100L * EpgPolicy.RETENTION_MS
        writer.refresh(profileId, stream(xml("Eski Aktif", now - 1_000, now + 1_000, "Sonraki")), now)
        val beforeTimestamp = database.iptvDao().getProfile(profileId)?.epgUpdatedAt

        val failure = runCatching { writer.refresh(profileId, stream("<tv><programme channel=\"bad\" start=\"x\" stop=\"y\"><title>Bozuk</title></programme></tv>"), now + 50) }
        assertTrue(failure.isFailure)
        assertEquals("Eski Aktif", database.epgDao().observeNowNext(profileId, "stable-id", now).first()?.currentTitle)
        assertEquals(beforeTimestamp, database.iptvDao().getProfile(profileId)?.epgUpdatedAt)

        val oldStart = now - EpgPolicy.RETENTION_MS - 5_000
        writer.refresh(profileId, stream(xmlWithOld("Yeni Aktif", now, oldStart)), now + 100)
        assertEquals(2, database.epgDao().countPrograms(profileId))
        assertEquals("Yeni Aktif", database.epgDao().observeNowNext(profileId, "stable-id", now).first()?.currentTitle)
    }

    private suspend fun profile(name: String): Long = database.iptvDao().insertProfile(
        PlaylistProfileEntity(name = name, sourceUrl = "https://example.invalid/list.m3u", createdAt = 1),
    )

    private fun stream(value: String) = ByteArrayInputStream(value.toByteArray())
    private fun xml(current: String, start: Long, end: Long, next: String) = """
        <tv>
          <programme channel="stable-id" start="${stamp(start)}" stop="${stamp(end)}"><title>$current</title></programme>
          <programme channel="stable-id" start="${stamp(end)}" stop="${stamp(end + 2_000)}"><title>$next</title></programme>
        </tv>
    """.trimIndent()

    private fun xmlWithOld(current: String, now: Long, oldStart: Long) = """
        <tv>
          <programme channel="stable-id" start="${stamp(oldStart)}" stop="${stamp(oldStart + 1_000)}"><title>Çok Eski</title></programme>
          <programme channel="stable-id" start="${stamp(now - 1_000)}" stop="${stamp(now + 1_000)}"><title>$current</title></programme>
          <programme channel="stable-id" start="${stamp(now + 1_000)}" stop="${stamp(now + 2_000)}"><title>Sonraki</title></programme>
        </tv>
    """.trimIndent()

    private fun stamp(epochMs: Long): String = java.time.Instant.ofEpochMilli(epochMs)
        .atOffset(java.time.ZoneOffset.UTC)
        .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss XX"))
}
