package com.recthor.torchplayer.playback

import androidx.media3.ui.AspectRatioFrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerUiLogicTest {
    @Test fun mediaTimeFormattingHandlesShortAndLongContent() {
        assertEquals("00:42", formatMediaTime(42_000L))
        assertEquals("12:35", formatMediaTime(755_000L))
        assertEquals("01:25:17", formatMediaTime(5_117_000L))
    }

    @Test fun seekPositionIsClampedSafely() {
        assertEquals(0L, clampSeekPosition(-1_000L, 10_000L))
        assertEquals(5_000L, clampSeekPosition(5_000L, 10_000L))
        assertEquals(10_000L, clampSeekPosition(12_000L, 10_000L))
        assertEquals(12_000L, clampSeekPosition(12_000L, null))
    }

    @Test fun contentCapabilitiesSeparateLiveAndVod() {
        assertFalse(PlayerContentType.LIVE.capabilities().supportsSeekGestures)
        assertFalse(PlayerContentType.LIVE.capabilities().supportsPlaybackSpeed)
        assertTrue(PlayerContentType.MOVIE.capabilities().showsVodControls)
        assertTrue(PlayerContentType.EPISODE.capabilities().supportsSeekGestures)
    }

    @Test fun gestureDirectionUsesThresholdAndAxisLock() {
        assertNull(resolveGestureDirection(5f, 4f, 20f))
        assertEquals(GestureDirection.HORIZONTAL, resolveGestureDirection(30f, 4f, 20f))
        assertEquals(GestureDirection.VERTICAL, resolveGestureDirection(3f, 35f, 20f))
        assertNull(resolveGestureDirection(25f, 24f, 20f))
    }

    @Test fun resizeModesMapWithoutStretchMode() {
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT, PlayerResizeMode.FIT.toMedia3ResizeMode())
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FILL, PlayerResizeMode.FILL.toMedia3ResizeMode())
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, PlayerResizeMode.ZOOM.toMedia3ResizeMode())
    }

    @Test fun speedOptionsAndTrackLabelsAreStable() {
        assertEquals(listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f), SupportedPlaybackSpeeds)
        assertEquals("1x", formatPlaybackSpeed(1f))
        assertEquals("1.25x", formatPlaybackSpeed(1.25f))
        assertEquals("Turkish · mp4a", trackDisplayLabel(null, "tr", "mp4a.40.2", 0))
        assertEquals("Ana Ses · ac-3", trackDisplayLabel("Ana Ses", "tr", "ac-3", 0))
    }

    @Test fun nestedPlayerMenuBackReturnsToMainBeforeClosing() {
        assertNull(PlayerMenuPage.MAIN.backDestination())
        assertEquals(PlayerMenuPage.MAIN, PlayerMenuPage.AUDIO.backDestination())
        assertEquals(PlayerMenuPage.MAIN, PlayerMenuPage.SUBTITLES.backDestination())
        assertEquals(PlayerMenuPage.MAIN, PlayerMenuPage.SPEED.backDestination())
        assertEquals(PlayerMenuPage.MAIN, PlayerMenuPage.RESIZE.backDestination())
        assertEquals(PlayerMenuPage.MAIN, PlayerMenuPage.INFO.backDestination())
    }

    @Test fun temporarySpeedRestoresThePreviouslySelectedSpeed() {
        val fromNormal = TemporaryPlaybackSpeedOverride()
        assertEquals(2f, fromNormal.begin(1f, 2f, enabled = true))
        assertEquals(1f, fromNormal.end())

        val fromCustom = TemporaryPlaybackSpeedOverride()
        assertEquals(2f, fromCustom.begin(1.5f, 2f, enabled = true))
        assertEquals(1.5f, fromCustom.end())
    }

    @Test fun temporarySpeedDoesNotStartWhenPlaybackIsIneligible() {
        val override = TemporaryPlaybackSpeedOverride()
        assertNull(override.begin(1f, 2f, enabled = false))
        assertFalse(override.isActive)
        assertNull(override.end())
    }

    @Test fun orientationActionTogglesBetweenLandscapeAndPortrait() {
        assertEquals(PlayerOrientationTarget.LANDSCAPE, nextOrientationTarget(isLandscape = false))
        assertEquals(PlayerOrientationTarget.PORTRAIT, nextOrientationTarget(isLandscape = true))
    }

    @Test fun recoveryPolicyRetriesOnlyTransientFailuresWithBoundedBackoff() {
        val transient = PlaybackError(PlaybackErrorType.CONNECTION_RESET, technicalCode = 1)
        assertEquals(RecoveryAttempt(1, 750L), PlaybackRecoveryPolicy.nextAttempt(transient, 0))
        assertEquals(RecoveryAttempt(2, 1_500L), PlaybackRecoveryPolicy.nextAttempt(transient, 1))
        assertEquals(RecoveryAttempt(3, 3_000L), PlaybackRecoveryPolicy.nextAttempt(transient, 2))
        assertNull(PlaybackRecoveryPolicy.nextAttempt(transient, 3))

        val authorization = PlaybackError(
            PlaybackErrorType.HTTP_RESPONSE,
            technicalCode = 1,
            httpResponseCode = 401,
        )
        assertFalse(PlaybackRecoveryPolicy.isRetryable(authorization))
        assertFalse(
            PlaybackRecoveryPolicy.isRetryable(
                PlaybackError(PlaybackErrorType.FORMAT_UNSUPPORTED, technicalCode = 2),
            ),
        )
        assertTrue(
            PlaybackRecoveryPolicy.isRetryable(
                PlaybackError(PlaybackErrorType.HTTP_RESPONSE, technicalCode = 3, httpResponseCode = 503),
            ),
        )
    }

    @Test fun stallDetectorIgnoresShortBufferingAndTriggersAfterLongNoProgress() {
        val detector = PlaybackStallDetector(minimumBufferingMs = 10_000L, noProgressMs = 7_000L)
        assertFalse(detector.observe(PlaybackStatus.BUFFERING, true, 1_000L, 0L))
        assertFalse(detector.observe(PlaybackStatus.BUFFERING, true, 1_000L, 9_000L))
        assertTrue(detector.observe(PlaybackStatus.BUFFERING, true, 1_000L, 10_000L))
        assertFalse(detector.observe(PlaybackStatus.BUFFERING, true, 1_000L, 11_000L))
    }

    @Test fun stallDetectorResetsOnProgressSeekOrReleasedPlayback() {
        val detector = PlaybackStallDetector(minimumBufferingMs = 10_000L, noProgressMs = 7_000L)
        assertFalse(detector.observe(PlaybackStatus.BUFFERING, true, 1_000L, 0L))
        assertFalse(detector.observe(PlaybackStatus.BUFFERING, true, 2_000L, 9_000L))
        assertFalse(detector.observe(PlaybackStatus.BUFFERING, true, 2_000L, 12_000L))
        detector.reset()
        assertFalse(detector.observe(PlaybackStatus.BUFFERING, true, 2_000L, 20_000L))
        assertFalse(detector.observe(PlaybackStatus.IDLE, false, 2_000L, 40_000L))
    }

    @Test fun watchProgressPolicyExcludesTinyAndCompletedContentFromResume() {
        assertFalse(WatchProgressPolicy.isMeaningful(5_000L, 5_400_000L))
        assertTrue(WatchProgressPolicy.isMeaningful(42_000L, 5_400_000L))
        assertTrue(WatchProgressPolicy.isCompleted(5_000_000L, 5_400_000L))
        assertNull(WatchProgressPolicy.resumePosition(5_000L, 5_400_000L))
        assertNull(WatchProgressPolicy.resumePosition(5_000_000L, 5_400_000L))
        assertEquals(42_000L, WatchProgressPolicy.resumePosition(42_000L, 5_400_000L))
    }

    @Test fun watchProgressPersistenceIsThrottledAndLiveIsExcluded() {
        assertFalse(WatchProgressPolicy.shouldPersist(PlayerContentType.LIVE, 60_000L, null, 0L, 60_000L))
        assertFalse(WatchProgressPolicy.shouldPersist(PlayerContentType.MOVIE, 60_000L, 600_000L, 50_000L, 60_000L))
        assertTrue(WatchProgressPolicy.shouldPersist(PlayerContentType.MOVIE, 60_000L, 600_000L, 40_000L, 60_000L))
        assertTrue(
            WatchProgressPolicy.shouldPersist(
                PlayerContentType.EPISODE,
                60_000L,
                600_000L,
                59_999L,
                60_000L,
                force = true,
            ),
        )
    }

    @Test fun resumeExitBeforeReliablePlaybackKeepsPersistedProgress() {
        assertFalse(shouldReplacePersistedProgress(playbackStarted = false, positionMs = 0L, durationMs = null))
        assertFalse(shouldReplacePersistedProgress(playbackStarted = true, positionMs = 0L, durationMs = null))
        assertFalse(shouldReplacePersistedProgress(playbackStarted = true, positionMs = 5_000L, durationMs = 600_000L))
        assertTrue(shouldReplacePersistedProgress(playbackStarted = true, positionMs = 42_000L, durationMs = 600_000L))
    }
}
