package com.recthor.torchplayer.playback.timeshift

import java.nio.file.Files
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeshiftStorageTest {
    @Test fun firstPublishedSegmentStartsPlaybackWhileSecondEnablesSeekWindow() {
        assertFalse(isInitialLocalPlaybackReady(0))
        assertTrue(isInitialLocalPlaybackReady(1))
        assertFalse(isLocalSeekWindowReady(1))
        assertTrue(isLocalSeekWindowReady(2))
    }

    @Test fun playableSegmentCountRequiresPublishedExistingSegments() {
        val root = Files.createTempDirectory("timeshift-initial-buffer").toFile()
        val sessionId = "cccccccccccccccccccccccc"
        val session = root.resolve(sessionId)
        val store = RollingTimeshiftStore(session, sessionId)
        assertTrue(store.prepare())
        session.resolve("segment_00001.ts").writeBytes(byteArrayOf(1))
        session.resolve("index.m3u8").writeText(
            """
            #EXTM3U
            #EXT-X-TARGETDURATION:2
            #EXTINF:2.0,
            segment_00001.ts
            #EXTINF:2.0,
            segment_00002.ts
            """.trimIndent(),
        )

        store.refreshAndEvict()
        assertEquals(1, store.playableSegmentCount())

        session.resolve("segment_00002.ts").writeBytes(byteArrayOf(2))
        store.refreshAndEvict()
        assertEquals(2, store.playableSegmentCount())
    }

    @Test fun lowStoragePolicyUsesCapacityAwareReserve() {
        val policy = LowStoragePolicy()
        val tenGiB = 10L * 1024L * 1024L * 1024L
        val oneTiB = 1_024L * 1024L * 1024L * 1024L

        val normal = policy.evaluate(StorageSpaceSnapshot(tenGiB, 2L * 1024L * 1024L * 1024L))
        assertTrue(normal is TimeshiftStorageAvailability.Available)
        assertEquals(512L * 1024L * 1024L, (normal as TimeshiftStorageAvailability.Available).reserveBytes)

        val large = policy.evaluate(StorageSpaceSnapshot(oneTiB, 100L * 1024L * 1024L * 1024L))
        assertEquals(oneTiB / 20L, (large as TimeshiftStorageAvailability.Available).reserveBytes)

        val low = policy.evaluate(StorageSpaceSnapshot(tenGiB, 128L * 1024L * 1024L))
        assertEquals(
            TimeshiftStorageError.LOW_STORAGE,
            (low as TimeshiftStorageAvailability.Unavailable).error,
        )
    }

    @Test fun activeReaderDefersEvictionUntilResponseCloses() {
        val root = Files.createTempDirectory("rolling-timeshift-store").toFile()
        val session = root.resolve("123456789012345678901234")
        val store = RollingTimeshiftStore(
            sessionDirectory = session,
            sessionId = session.name,
            rollingPolicy = RollingBufferPolicy(maxDurationMs = 60_000L, maxBytes = 1_200L),
            publicationGraceMs = 0L,
        )
        assertTrue(store.prepare())
        val now = System.currentTimeMillis()
        (1..4).forEach { index ->
            session.resolve("segment_${index.toString().padStart(5, '0')}.ts").apply {
                writeBytes(ByteArray(600) { index.toByte() })
                setLastModified(now - 5_000L)
            }
        }
        session.resolve("index.m3u8").writeText(
            """
            #EXTM3U
            #EXT-X-TARGETDURATION:2
            #EXT-X-MEDIA-SEQUENCE:2
            #EXTINF:2.0,
            segment_00003.ts
            #EXTINF:2.0,
            segment_00004.ts
            """.trimIndent(),
        )
        val lease = requireNotNull(store.openSegment("segment_00001.ts"))

        val report = store.refreshAndEvict(now)

        assertEquals(listOf("segment_00002.ts"), report.deletedSegments)
        assertEquals(listOf("segment_00001.ts"), report.deferredSegments)
        assertTrue(session.resolve("segment_00001.ts").isFile)
        assertEquals(1, store.activeReaderCount("segment_00001.ts"))

        lease.close()

        assertFalse(session.resolve("segment_00001.ts").exists())
        assertEquals(0, store.activeReaderCount("segment_00001.ts"))
        assertTrue(session.resolve("segment_00003.ts").isFile)
        assertTrue(session.resolve("segment_00004.ts").isFile)
    }

    @Test fun staleCleanupPreservesActiveSessionAndRemovesAbandonedSession() {
        val root = Files.createTempDirectory("timeshift-cleaner").toFile()
        val activeId = "aaaaaaaaaaaaaaaaaaaaaaaa"
        val staleId = "bbbbbbbbbbbbbbbbbbbbbbbb"
        val active = RollingTimeshiftStore(root.resolve(activeId), activeId)
        val stale = RollingTimeshiftStore(root.resolve(staleId), staleId)
        assertTrue(active.prepare(nowMs = 1_000L))
        assertTrue(stale.prepare(nowMs = 1_000L))
        stale.sessionDirectory.resolve("segment_00001.ts").writeBytes(byteArrayOf(1, 2, 3))
        val cleaner = TimeshiftSessionCleaner(root, staleAfterMs = 1_000L)

        val removed = cleaner.cleanup(activeSessionIds = setOf(activeId), nowMs = 5_000L)

        assertEquals(listOf(staleId), removed)
        assertTrue(active.sessionDirectory.isDirectory)
        assertFalse(stale.sessionDirectory.exists())
    }

    @Test fun `thirty second synthetic live publication advances rolling playlist for receiver polling`() = runBlocking {
        val root = Files.createTempDirectory("cast-relay-long-publication").toFile()
        val session = root.resolve("dddddddddddddddddddddddd")
        val store = RollingTimeshiftStore(
            sessionDirectory = session,
            sessionId = session.name,
            rollingPolicy = RollingBufferPolicy(
                maxDurationMs = 8_000L,
                maxBytes = Long.MAX_VALUE,
                minimumRetainedSegments = 3,
            ),
            publicationGraceMs = 0L,
        )
        assertTrue(store.prepare())
        val observedLastIndexes = mutableListOf<Int>()

        repeat(16) { index ->
            val firstIndex = (index - 3).coerceAtLeast(0)
            val segmentName = segmentName(index)
            session.resolve(segmentName).writeBytes(ByteArray(128) { index.toByte() })
            session.resolve(RollingTimeshiftStore.PLAYLIST_NAME).writeText(
                buildString {
                    appendLine("#EXTM3U")
                    appendLine("#EXT-X-VERSION:6")
                    appendLine("#EXT-X-TARGETDURATION:2")
                    appendLine("#EXT-X-MEDIA-SEQUENCE:$firstIndex")
                    for (playlistIndex in firstIndex..index) {
                        appendLine("#EXTINF:2.000,")
                        appendLine(segmentName(playlistIndex))
                    }
                },
            )
            store.refreshAndEvict(nowMs = System.currentTimeMillis())
            val snapshot = requireNotNull(store.playlistSnapshotWithMetadata())
            val metadata = snapshot.metadata

            assertFalse(snapshot.content.toString(Charsets.UTF_8).contains("#EXT-X-ENDLIST"))
            assertEquals(index, metadata.lastSegmentIndex)
            assertEquals(index, metadata.producerLastSegmentIndex)
            assertEquals(firstIndex, metadata.mediaSequence)
            assertEquals(firstIndex, metadata.firstSegmentIndex)
            assertTrue(metadata.segmentCount in 1..4)
            requireNotNull(store.openSegment(segmentName)).use { lease ->
                assertEquals(128L, lease.contentLength)
            }
            observedLastIndexes += requireNotNull(metadata.lastSegmentIndex)
            delay(2_000L)
        }

        assertEquals((0..15).toList(), observedLastIndexes)
    }

    private fun segmentName(index: Int): String = "segment_${index.toString().padStart(5, '0')}.ts"
}
