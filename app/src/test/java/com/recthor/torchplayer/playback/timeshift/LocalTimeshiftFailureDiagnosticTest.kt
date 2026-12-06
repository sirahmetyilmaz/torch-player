package com.recthor.torchplayer.playback.timeshift

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalTimeshiftFailureDiagnosticTest {
    @Test fun failureDiagnosticContainsOnlySafeBoundedFields() {
        val line = LocalTimeshiftFailureDiagnostic(
            stage = LocalTimeshiftFailureStage.NATIVE_REMUX,
            safeCode = "NATIVE_-209",
            segmentCount = 0,
            playlistExists = false,
            bytesReceived = 1_234_567L,
            elapsedMs = 5_012L,
            nativeStep = NativeTimeshiftStep.WRITE_PACKET,
            avErrorCode = -22,
            inputStreamCount = 3,
            videoStreamCount = 1,
            audioStreamCount = 1,
            mappedStreamCount = 2,
            inputFormatDetected = true,
            firstPacketSeen = true,
            firstKeyframeSeen = true,
            packetsRead = 8,
            packetsWritten = 7,
            videoCodecId = 27,
            videoWidth = 1_920,
            videoHeight = 1_080,
            audioCodecId = 86_018,
            audioSampleRate = 48_000,
            timestampAdjustmentCount = 2,
        ).safeLogLine()

        assertTrue(line.contains("stage=NATIVE_REMUX"))
        assertTrue(line.contains("errorCode=NATIVE_-209"))
        assertTrue(line.contains("segments=0"))
        assertTrue(line.contains("playlistExists=false"))
        assertTrue(line.contains("bytesReceived=1234567"))
        assertTrue(line.contains("elapsedMs=5012"))
        assertTrue(line.contains("nativeStep=WRITE_PACKET"))
        assertTrue(line.contains("avErrorCode=-22"))
        assertTrue(line.contains("inputStreamCount=3"))
        assertTrue(line.contains("mappedStreamCount=2"))
        assertTrue(line.contains("packetsRead=8"))
        assertTrue(line.contains("packetsWritten=7"))
        assertTrue(line.contains("timestampAdjustments=2"))
        assertFalse(line.contains("http"))
        assertFalse(line.contains("password"))
        assertFalse(line.contains("token"))
    }

    @Test fun nativeFailureCodeIsRetainedBySegmenterState() {
        val state = TimeshiftSegmenterState.Failed(
            error = TimeshiftSegmenterError.MUX_FAILED,
            nativeErrorCode = -3,
        )

        assertEquals(TimeshiftSegmenterError.MUX_FAILED, state.error)
        assertEquals(-3, state.nativeErrorCode)
    }

    @Test fun nativeDiagnosticRetainsExactLibavStepAndSafeMediaMetadata() {
        val diagnostic = NativeTimeshiftDiagnostic.fromNative(
            longArrayOf(
                206,
                -22,
                3,
                1,
                1,
                2,
                1,
                1,
                1,
                42,
                37,
                27,
                1_920,
                1_080,
                86_018,
                48_000,
                4,
            ),
        )

        assertEquals(NativeTimeshiftStep.WRITE_HEADER, diagnostic.step)
        assertEquals(-22, diagnostic.avErrorCode)
        assertEquals(3, diagnostic.inputStreamCount)
        assertEquals(2, diagnostic.mappedStreamCount)
        assertTrue(diagnostic.inputFormatDetected)
        assertTrue(diagnostic.firstPacketSeen)
        assertTrue(diagnostic.firstKeyframeSeen)
        assertEquals(42L, diagnostic.packetsRead)
        assertEquals(37L, diagnostic.packetsWritten)
        assertEquals(27, diagnostic.videoCodecId)
        assertEquals(1_920, diagnostic.videoWidth)
        assertEquals(1_080, diagnostic.videoHeight)
        assertEquals(86_018, diagnostic.audioCodecId)
        assertEquals(48_000, diagnostic.audioSampleRate)
        assertEquals(4L, diagnostic.timestampAdjustmentCount)
    }

    @Test fun malformedNativeDiagnosticFallsBackWithoutThrowing() {
        assertEquals(NativeTimeshiftDiagnostic(), NativeTimeshiftDiagnostic.fromNative(longArrayOf(206, -22)))
        assertEquals(NativeTimeshiftStep.UNKNOWN, NativeTimeshiftStep.fromNativeCode(999))
    }
}
