package com.recthor.torchplayer.playback.cast

import com.recthor.torchplayer.playback.timeshift.RollingTimeshiftStore
import com.recthor.torchplayer.playback.timeshift.TimeshiftUpstreamDiagnostic
import com.recthor.torchplayer.playback.timeshift.TimeshiftUpstreamDiagnosticEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CastRelayUpstreamDiagnosticTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `upstream diagnostic line exposes only safe generation fields`() {
        val line = castRelayUpstreamDiagnosticLine(
            TimeshiftUpstreamDiagnostic(
                event = TimeshiftUpstreamDiagnosticEvent.RECONNECTED,
                generation = 2,
                elapsedMs = 12_345L,
            ),
        )

        assertEquals("event=reconnected generation=2 elapsedMs=12345", line)
        assertFalse(line.contains("http"))
        assertFalse(line.contains("token"))
        assertFalse(line.contains("password"))
    }

    @Test
    fun `completed segments retain their observed upstream generation in memory`() {
        val directory = temporaryFolder.newFolder("relay-generation")
        val store = RollingTimeshiftStore(directory, "diagnostic-session")
        assertTrue(store.prepare())

        directory.resolve("segment_00000.ts").writeBytes(byteArrayOf(1, 2, 3))
        store.playlistFile.writeText(playlist("segment_00000.ts"))
        store.refreshAndEvict(diagnosticUpstreamGeneration = 0)

        directory.resolve("segment_00001.ts").writeBytes(byteArrayOf(4, 5, 6))
        store.playlistFile.writeText(playlist("segment_00000.ts", "segment_00001.ts"))
        store.refreshAndEvict(diagnosticUpstreamGeneration = 1)

        val metadata = requireNotNull(store.playlistSnapshotWithMetadata()).metadata
        assertEquals(0, store.segmentGeneration("segment_00000.ts"))
        assertEquals(1, store.segmentGeneration("segment_00001.ts"))
        assertEquals(1, metadata.lastSegmentGeneration)

        val playlistLine = castRelayHttpDiagnosticLine(
            method = "GET",
            resource = CastRelayHttpResource.PLAYLIST,
            status = 200,
            segmentIndex = null,
            bytesServed = 128L,
            elapsedMs = 5L,
            playlistMetadata = metadata,
            upstreamGeneration = 1,
        )
        val segmentLine = castRelayHttpDiagnosticLine(
            method = "GET",
            resource = CastRelayHttpResource.SEGMENT,
            status = 200,
            segmentIndex = 1,
            bytesServed = 3L,
            elapsedMs = 2L,
            segmentGeneration = store.segmentGeneration("segment_00001.ts"),
        )

        assertTrue(playlistLine.contains("upstreamGeneration=1"))
        assertTrue(playlistLine.contains("lastSegmentGeneration=1"))
        assertTrue(segmentLine.contains("segmentGeneration=1"))
        listOf(playlistLine, segmentLine).forEach { line ->
            assertFalse(line.contains("http://"))
            assertFalse(line.contains("token="))
        }
    }

    private fun playlist(vararg segments: String): String = buildString {
        appendLine("#EXTM3U")
        appendLine("#EXT-X-TARGETDURATION:2")
        appendLine("#EXT-X-MEDIA-SEQUENCE:0")
        segments.forEach { segment ->
            appendLine("#EXTINF:2.0,")
            appendLine(segment)
        }
    }
}
