package com.recthor.torchplayer.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking

class LocalTimeshiftSelectionTest {
    @Test fun nativeDvrAlwaysKeepsDirectPlayback() {
        val nativeDvr = resolveLiveTimeshiftState(facts(isSeekable = true))

        assertEquals(
            LivePlaybackPath.DIRECT,
            selectPlaybackPathAfterDirectProbe(
                LiveStreamFormat.PROGRESSIVE_MPEG_TS,
                nativeDvr,
                directPlaybackReady = true,
                directPlaybackFailed = false,
            ),
        )
    }

    @Test fun readyUnseekableProgressiveTransportStreamSelectsLocalTimeshift() {
        val unsupported = resolveLiveTimeshiftState(facts(isSeekable = false))

        assertEquals(
            LivePlaybackPath.LOCAL_TIMESHIFT,
            selectPlaybackPathAfterDirectProbe(
                LiveStreamFormat.PROGRESSIVE_MPEG_TS,
                unsupported,
                directPlaybackReady = true,
                directPlaybackFailed = false,
            ),
        )
    }

    @Test fun hlsUnknownAndFailedDirectProbeRemainDirect() {
        val unsupported = resolveLiveTimeshiftState(facts(isSeekable = false))

        assertEquals(
            LivePlaybackPath.DIRECT,
            selectPlaybackPathAfterDirectProbe(
                LiveStreamFormat.HLS,
                unsupported,
                directPlaybackReady = true,
                directPlaybackFailed = false,
            ),
        )
        assertEquals(
            LivePlaybackPath.DIRECT,
            selectPlaybackPathAfterDirectProbe(
                LiveStreamFormat.UNKNOWN,
                unsupported,
                directPlaybackReady = true,
                directPlaybackFailed = false,
            ),
        )
        assertEquals(
            LivePlaybackPath.DIRECT,
            selectPlaybackPathAfterDirectProbe(
                LiveStreamFormat.PROGRESSIVE_MPEG_TS,
                unsupported,
                directPlaybackReady = false,
                directPlaybackFailed = true,
            ),
        )
    }

    @Test fun mimeTypeTakesPriorityAndUrlClassificationIgnoresQuery() {
        assertEquals(
            LiveStreamFormat.HLS,
            classifyLiveStream("https://example.invalid/live/channel.ts?token=gizli", "application/x-mpegURL"),
        )
        assertEquals(
            LiveStreamFormat.PROGRESSIVE_MPEG_TS,
            classifyLiveStream("https://example.invalid/live/channel.ts?token=gizli"),
        )
        assertEquals(
            LiveStreamFormat.HLS,
            classifyLiveStream("https://example.invalid/live/channel.m3u8#fragment"),
        )
    }

    @Test fun extensionlessXtreamLivePathAndExplicitHintsAreClassifiedSafely() {
        assertEquals(
            LiveStreamFormat.PROGRESSIVE_MPEG_TS,
            classifyLiveStream("https://example.invalid/live/user/password/12345?token=gizli"),
        )
        assertEquals(
            LiveStreamFormat.UNKNOWN,
            classifyLiveStream("https://example.invalid/watch/channel"),
        )
        assertEquals(
            LiveStreamFormat.HLS,
            classifyLiveStream(
                "https://example.invalid/live/user/password/12345.m3u8",
                formatHint = LiveStreamFormat.PROGRESSIVE_MPEG_TS,
            ),
        )
        assertEquals(LiveStreamFormat.PROGRESSIVE_MPEG_TS, liveStreamFormatHint(".TS"))
        assertEquals(LiveStreamFormat.HLS, liveStreamFormatHint("m3u8"))
    }

    @Test fun localRollingUsesSamePauseResumeSeekAndGoLiveSemantics() {
        val paused = resolveLiveTimeshiftState(
            facts(
                durationMs = 180_000L,
                defaultPositionMs = 170_000L,
                currentPositionMs = 60_000L,
                currentLiveOffsetMs = 120_000L,
                shouldPlay = false,
            ),
            mode = TimeshiftMode.LOCAL_ROLLING,
        )
        val resumed = resolveLiveTimeshiftState(
            facts(
                durationMs = 180_000L,
                defaultPositionMs = 170_000L,
                currentPositionMs = 60_000L,
                currentLiveOffsetMs = 120_000L,
                shouldPlay = true,
            ),
            mode = TimeshiftMode.LOCAL_ROLLING,
        )
        val atLiveEdge = resolveLiveTimeshiftState(
            facts(
                durationMs = 180_000L,
                defaultPositionMs = 170_000L,
                currentPositionMs = 177_000L,
                currentLiveOffsetMs = 3_000L,
                shouldPlay = true,
            ),
            mode = TimeshiftMode.LOCAL_ROLLING,
        )

        assertEquals(TimeshiftMode.LOCAL_ROLLING, paused.mode)
        assertEquals(TimeshiftStatus.PAUSED, paused.status)
        assertEquals(116_000L, paused.behindLiveMs)
        assertEquals(TimeshiftStatus.BEHIND_LIVE, resumed.status)
        assertEquals(60_000L, resumed.positionMs)
        assertEquals(176_000L, resumed.windowEndMs)
        assertEquals(116_000L, resumed.behindLiveMs)
        assertTrue(resumed.shouldShowGoLive)
        assertEquals(0L, clampTimeshiftPosition(-1L, resumed))
        assertEquals(176_000L, clampTimeshiftPosition(500_000L, resumed))
        assertEquals(TimeshiftStatus.LIVE, atLiveEdge.status)
        assertFalse(atLiveEdge.shouldShowGoLive)
    }

    @Test fun localRollingSeekableTimelineExposesControlsWithoutNativeDvrFlags() {
        val local = resolveLiveTimeshiftState(
            facts(
                isLive = false,
                isDynamic = false,
                isSeekable = true,
                durationMs = 90_000L,
                defaultPositionMs = 80_000L,
                currentPositionMs = 55_000L,
                currentLiveOffsetMs = 35_000L,
            ),
            mode = TimeshiftMode.LOCAL_ROLLING,
        )

        assertTrue(local.isSupported)
        assertEquals(TimeshiftMode.LOCAL_ROLLING, local.mode)
        assertEquals(0L, local.windowStartMs)
        assertEquals(86_000L, local.windowEndMs)
        assertEquals(31_000L, local.behindLiveMs)
        assertTrue(local.shouldShowGoLive)
        assertTrue(shouldExposeLiveTimeshiftControls(PlayerContentType.LIVE, local))
        assertFalse(shouldExposeLiveTimeshiftControls(PlayerContentType.MOVIE, local))
    }

    @Test fun localRollingUnseekableTimelineDoesNotFakeTimeshiftControls() {
        val local = resolveLiveTimeshiftState(
            facts(isLive = true, isDynamic = true, isSeekable = false),
            mode = TimeshiftMode.LOCAL_ROLLING,
        )

        assertFalse(local.isSupported)
        assertEquals(TimeshiftStatus.UNSUPPORTED, local.status)
        assertFalse(shouldExposeLiveTimeshiftControls(PlayerContentType.LIVE, local))
    }

    @Test fun liveRequestStringNeverContainsProviderUrl() {
        val request = LivePlaybackRequest(
            url = "http://example.invalid/user/password/10.ts?token=secret",
            profileId = 5L,
            channelId = "10",
            sourceType = LiveSourceType.M3U,
        )

        assertFalse(request.toString().contains("example.invalid"))
        assertFalse(request.toString().contains("password"))
        assertFalse(request.toString().contains("secret"))
    }

    @Test fun selectionDiagnosticContainsOnlySafeCapabilityFields() {
        val diagnostic = LiveSelectionDiagnostic(
            selectionReason = "native_missing_local_eligible",
            sourceType = LiveSourceType.XTREAM,
            detectedFormat = LiveStreamFormat.PROGRESSIVE_MPEG_TS,
            nativeSeekable = false,
            localEligible = true,
            localAttempted = true,
            localSessionState = "BUFFERING",
            finalMode = "LOCAL_PREPARING",
            failureStage = "NATIVE_REMUX",
            failureCode = "NATIVE_-3",
        ).safeLogLine()

        assertTrue(diagnostic.contains("detectedFormat=PROGRESSIVE_MPEG_TS"))
        assertTrue(diagnostic.contains("localAttempted=true"))
        assertTrue(diagnostic.contains("failureStage=NATIVE_REMUX"))
        assertTrue(diagnostic.contains("failureCode=NATIVE_-3"))
        assertFalse(diagnostic.contains("http"))
        assertFalse(diagnostic.contains("password"))
        assertFalse(diagnostic.contains("token"))
    }

    @Test fun localAttemptIsBoundedToOncePerSelection() {
        val gate = LocalTimeshiftAttemptGate()

        assertTrue(gate.tryStart())
        assertFalse(gate.tryStart())
        assertTrue(gate.attempted)

        gate.reset()
        assertTrue(gate.tryStart())
    }

    @Test fun knownProgressiveTsStartsLocalWithoutDirectCapabilityProbe() {
        assertEquals(
            LivePlaybackPath.LOCAL_TIMESHIFT,
            selectInitialLivePlaybackPath(
                format = LiveStreamFormat.PROGRESSIVE_MPEG_TS,
                localTimeshiftAvailable = true,
            ),
        )
        assertEquals(
            LivePlaybackPath.DIRECT,
            selectInitialLivePlaybackPath(LiveStreamFormat.HLS, localTimeshiftAvailable = true),
        )
        assertEquals(
            LivePlaybackPath.DIRECT,
            selectInitialLivePlaybackPath(
                LiveStreamFormat.PROGRESSIVE_MPEG_TS,
                localTimeshiftAvailable = false,
            ),
        )
    }

    @Test fun directConnectionIsStoppedBeforeLocalIngestStarts() = runBlocking {
        val events = mutableListOf<String>()

        performDirectToLocalTransition(
            stopDirect = { events += "direct_stopped" },
            startLocal = {
                events += "local_started"
                true
            },
        )

        assertEquals(listOf("direct_stopped", "local_started"), events)
    }

    private fun facts(
        isLive: Boolean = true,
        isDynamic: Boolean = true,
        isSeekable: Boolean = true,
        durationMs: Long = 190_000L,
        defaultPositionMs: Long = 120_000L,
        currentPositionMs: Long = 115_000L,
        currentLiveOffsetMs: Long? = 3_000L,
        shouldPlay: Boolean = true,
    ) = LiveTimelineFacts(
        hasMediaItem = true,
        isLive = isLive,
        isDynamic = isDynamic,
        isSeekable = isSeekable,
        durationMs = durationMs,
        defaultPositionMs = defaultPositionMs,
        currentPositionMs = currentPositionMs,
        currentLiveOffsetMs = currentLiveOffsetMs,
        shouldPlay = shouldPlay,
    )
}
