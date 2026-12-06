package com.recthor.torchplayer.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTimeshiftTest {
    @Test fun nativeSeekableLiveTimelineEnablesDvrTimeshift() {
        val state = resolveLiveTimeshiftState(facts(currentPositionMs = 595_000L))

        assertTrue(state.isSupported)
        assertEquals(TimeshiftMode.NATIVE_DVR, state.mode)
        assertEquals(TimeshiftStatus.LIVE, state.status)
        assertEquals(600_000L, state.windowEndMs)
    }

    @Test fun unseekableOrNonDynamicLiveTimelineIsUnsupported() {
        val unseekable = resolveLiveTimeshiftState(facts(isSeekable = false))
        val static = resolveLiveTimeshiftState(facts(isDynamic = false))

        assertEquals(TimeshiftStatus.UNSUPPORTED, unseekable.status)
        assertEquals(TimeshiftStatus.UNSUPPORTED, static.status)
        assertFalse(unseekable.isSupported)
        assertNull(unseekable.mode)
    }

    @Test fun pausedPositionFallsBehindAsLiveEdgeAdvances() {
        val initiallyPaused = resolveLiveTimeshiftState(
            facts(defaultPositionMs = 90_000L, currentPositionMs = 90_000L, shouldPlay = false),
        )
        val afterTwoMinutes = resolveLiveTimeshiftState(
            facts(defaultPositionMs = 210_000L, currentPositionMs = 90_000L, shouldPlay = false),
        )

        assertEquals(TimeshiftStatus.PAUSED, initiallyPaused.status)
        assertEquals(0L, initiallyPaused.behindLiveMs)
        assertEquals(TimeshiftStatus.PAUSED, afterTwoMinutes.status)
        assertEquals(120_000L, afterTwoMinutes.behindLiveMs)
        assertTrue(afterTwoMinutes.shouldShowGoLive)
    }

    @Test fun resumeKeepsPlaybackBehindLiveInsteadOfJumpingToEdge() {
        val resumed = resolveLiveTimeshiftState(
            facts(defaultPositionMs = 210_000L, currentPositionMs = 90_000L, shouldPlay = true),
        )

        assertEquals(TimeshiftStatus.BEHIND_LIVE, resumed.status)
        assertEquals(90_000L, resumed.positionMs)
        assertEquals(120_000L, resumed.behindLiveMs)
    }

    @Test fun backwardAndForwardSeekStayInsideAvailableWindow() {
        val state = resolveLiveTimeshiftState(facts(currentPositionMs = 300_000L))

        assertEquals(0L, clampTimeshiftPosition(-10_000L, state))
        assertEquals(240_000L, clampTimeshiftPosition(240_000L, state))
        assertEquals(600_000L, clampTimeshiftPosition(900_000L, state))
    }

    @Test fun goLiveTargetResolvesToLiveState() {
        val atEdge = resolveLiveTimeshiftState(facts(currentPositionMs = 600_000L))

        assertEquals(TimeshiftStatus.LIVE, atEdge.status)
        assertTrue(atEdge.isAtLiveEdge)
        assertFalse(atEdge.shouldShowGoLive)
    }

    @Test fun rollingTimelineClampsExpiredPositionToCurrentWindow() {
        val rolled = resolveLiveTimeshiftState(
            facts(durationMs = 300_000L, defaultPositionMs = 295_000L, currentPositionMs = -15_000L),
        )

        assertEquals(0L, rolled.positionMs)
        assertEquals(295_000L, rolled.behindLiveMs)
    }

    @Test fun localRollingUsesSafePlayableEdgeInsteadOfTimelineEnd() {
        val state = resolveLiveTimeshiftState(
            facts(
                durationMs = 180_000L,
                defaultPositionMs = 151_000L,
                currentPositionMs = 176_000L,
                currentLiveOffsetMs = 4_000L,
            ),
            mode = TimeshiftMode.LOCAL_ROLLING,
        )

        assertEquals(176_000L, state.windowEndMs)
        assertEquals(176_000L, clampTimeshiftPosition(180_000L, state))
        assertTrue(state.isAtLiveEdge)
        assertEquals(TimeshiftStatus.LIVE, state.status)
    }

    @Test fun localRollingBehindStateIsMeasuredFromSafePlayableEdgeNotPhysicalPlaylistEnd() {
        val behind = resolveLiveTimeshiftState(
            facts(
                durationMs = 180_000L,
                currentPositionMs = 150_000L,
                currentLiveOffsetMs = 30_000L,
            ),
            mode = TimeshiftMode.LOCAL_ROLLING,
        )

        assertEquals(26_000L, behind.behindLiveMs)
        assertEquals(TimeshiftStatus.BEHIND_LIVE, behind.status)
        assertTrue(behind.shouldShowGoLive)
    }

    @Test fun localRollingForwardSeekClampsToSafePlayableEdgeAndReturnsLiveState() {
        val state = resolveLiveTimeshiftState(
            facts(durationMs = 180_000L, currentPositionMs = 170_000L),
            mode = TimeshiftMode.LOCAL_ROLLING,
        )
        val target = clampTimeshiftPosition(state.positionMs + 10_000L, state)
        val atEdge = resolveLiveTimeshiftState(
            facts(durationMs = 180_000L, currentPositionMs = target),
            mode = TimeshiftMode.LOCAL_ROLLING,
        )

        assertEquals(176_000L, target)
        assertEquals(TimeshiftStatus.LIVE, atEdge.status)
        assertFalse(atEdge.shouldShowGoLive)
    }

    @Test fun localRollingDoesNotExposeSeekWindowUntilSecondPublishedSegment() {
        val preparingSeekWindow = resolveLiveTimeshiftState(
            facts(localSeekWindowReady = false),
            mode = TimeshiftMode.LOCAL_ROLLING,
        )

        assertEquals(TimeshiftStatus.UNSUPPORTED, preparingSeekWindow.status)
        assertFalse(preparingSeekWindow.isSupported)
    }

    @Test fun mediaChannelProfileOrSourceResetReturnsPreparingState() {
        val reset = resolveLiveTimeshiftState(facts(hasMediaItem = false))

        assertEquals(TimeshiftStatus.PREPARING, reset.status)
        assertFalse(reset.isSupported)
        assertEquals(LiveTimeshiftState(), reset)
    }

    @Test fun unsupportedTimelineDoesNotExposeSeekWindowOrBreakBasePlaybackState() {
        val unsupported = resolveLiveTimeshiftState(facts(isLive = false))
        val snapshot = PlaybackSnapshot(
            status = PlaybackStatus.PLAYING,
            isPlaying = true,
            liveTimeshift = unsupported,
        )

        assertEquals(PlaybackStatus.PLAYING, snapshot.status)
        assertTrue(snapshot.isPlaying)
        assertFalse(snapshot.liveTimeshift.isSupported)
    }

    private fun facts(
        hasMediaItem: Boolean = true,
        isLive: Boolean = true,
        isDynamic: Boolean = true,
        isSeekable: Boolean = true,
        durationMs: Long? = 610_000L,
        defaultPositionMs: Long? = 600_000L,
        currentPositionMs: Long = 450_000L,
        currentLiveOffsetMs: Long? = 3_000L,
        shouldPlay: Boolean = true,
        localSeekWindowReady: Boolean = true,
    ) = LiveTimelineFacts(
        hasMediaItem = hasMediaItem,
        isLive = isLive,
        isDynamic = isDynamic,
        isSeekable = isSeekable,
        durationMs = durationMs,
        defaultPositionMs = defaultPositionMs,
        currentPositionMs = currentPositionMs,
        currentLiveOffsetMs = currentLiveOffsetMs,
        shouldPlay = shouldPlay,
        localSeekWindowReady = localSeekWindowReady,
    )
}
