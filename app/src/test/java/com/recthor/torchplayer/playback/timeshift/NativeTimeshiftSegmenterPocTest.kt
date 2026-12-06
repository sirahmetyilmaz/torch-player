package com.recthor.torchplayer.playback.timeshift

import java.io.File
import java.nio.file.Files
import kotlin.io.path.outputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class NativeTimeshiftSegmenterPocTest {
    @Test fun generatedMpegTsVariantsAreActuallyRemuxedToRollingHlsWithoutTranscoding() = runBlocking {
        assumeTrue(System.getenv(POC_ENABLED_ENV) == "true")
        FIXTURES.forEach { fixture -> verifyFixture(fixture) }
    }

    private suspend fun verifyFixture(fixture: String) {
        val root = Files.createTempDirectory("torch-timeshift-poc")
        val input = root.resolve(fixture)
        requireNotNull(javaClass.getResourceAsStream("/timeshift/$fixture")).use { source ->
            input.outputStream().use(source::copyTo)
        }
        val output = root.resolve("output").toFile()
        val segmenter = NativeTimeshiftSegmenter()

        assertTrue(
            segmenter.start(
                TimeshiftSegmenterRequest(
                    inputFile = input.toFile(),
                    outputDirectory = output,
                    segmentDurationSeconds = 2,
                    playlistSegmentCount = 4,
                ),
            ),
        )
        assertFalse(segmenter.start(TimeshiftSegmenterRequest(input.toFile(), output)))
        val terminal = withTimeout(30_000L) {
            segmenter.state.first {
                it is TimeshiftSegmenterState.Completed || it is TimeshiftSegmenterState.Failed
            }
        }
        assertTrue("Native remux failed for $fixture: $terminal", terminal is TimeshiftSegmenterState.Completed)
        val completed = terminal as TimeshiftSegmenterState.Completed
        assertEquals(EXPECTED_COPIED_STREAMS.getValue(fixture), completed.copiedStreamCount)
        assertEquals(0, completed.transcodedStreamCount)
        assertEquals(EXPECTED_COPIED_STREAMS.getValue(fixture), completed.diagnostic.mappedStreamCount)
        if (fixture == "h264-aac-data.ts") {
            assertEquals(3, completed.diagnostic.inputStreamCount)
        }
        if (fixture == "h264-aac.ts") {
            assertTrue(completed.diagnostic.timestampAdjustmentCount > 0L)
        }

        val playlist = completed.playlistFile.readLines()
        assertEquals("#EXTM3U", playlist.first())
        assertTrue(playlist.any { it.startsWith("#EXT-X-TARGETDURATION:") })
        val mediaSequence = playlist.first { it.startsWith("#EXT-X-MEDIA-SEQUENCE:") }
            .substringAfter(':').toInt()
        if (fixture == "synthetic.ts") {
            assertTrue(mediaSequence > 0)
        } else {
            assertTrue(mediaSequence >= 0)
        }
        val durations = playlist.filter { it.startsWith("#EXTINF:") }
            .map { it.substringAfter(':').substringBefore(',').toDouble() }
        assertTrue(durations.size >= 3)
        assertTrue(durations.all { it in 0.5..5.0 })
        val listedSegments = playlist.filter { it.endsWith(".ts") }
        assertEquals(durations.size, listedSegments.size)
        assertTrue(listedSegments.all { File(output, it).isFile })
        assertTrue(output.listFiles().orEmpty().count { it.extension == "ts" } >= 3)

        segmenter.stop()
        segmenter.release()
        segmenter.release()
        assertEquals(TimeshiftSegmenterState.Released, segmenter.state.value)
    }

    private companion object {
        const val POC_ENABLED_ENV = "TORCH_TIMESHIFT_POC_ENABLED"
        val FIXTURES = listOf(
            "synthetic.ts",
            "h264-aac.ts",
            "h264-ac3.ts",
            "h264-multi-audio.ts",
            "h264-aac-data.ts",
        )
        val EXPECTED_COPIED_STREAMS = mapOf(
            "synthetic.ts" to 2,
            "h264-aac.ts" to 2,
            "h264-ac3.ts" to 2,
            "h264-multi-audio.ts" to 3,
            "h264-aac-data.ts" to 2,
        )
    }
}
