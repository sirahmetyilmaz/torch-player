package com.recthor.torchplayer.playback

import java.util.Locale
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.common.util.UnstableApi
import kotlin.math.abs

enum class PlayerResizeMode {
    FIT,
    FILL,
    ZOOM,
}

enum class PlayerOrientationTarget {
    LANDSCAPE,
    PORTRAIT,
}

fun nextOrientationTarget(isLandscape: Boolean): PlayerOrientationTarget =
    if (isLandscape) PlayerOrientationTarget.PORTRAIT else PlayerOrientationTarget.LANDSCAPE

enum class GestureDirection {
    HORIZONTAL,
    VERTICAL,
}

enum class PlayerMenuPage {
    MAIN,
    AUDIO,
    SUBTITLES,
    SPEED,
    RESIZE,
    INFO,
    SLEEP,
}

fun PlayerMenuPage.backDestination(): PlayerMenuPage? = when (this) {
    PlayerMenuPage.MAIN -> null
    else -> PlayerMenuPage.MAIN
}

class TemporaryPlaybackSpeedOverride {
    private var restoreSpeed: Float? = null

    val isActive: Boolean get() = restoreSpeed != null

    fun begin(currentSpeed: Float, targetSpeed: Float, enabled: Boolean): Float? {
        if (!enabled || isActive || currentSpeed <= 0f || targetSpeed <= 0f) return null
        restoreSpeed = currentSpeed
        return targetSpeed
    }

    fun end(): Float? = restoreSpeed.also { restoreSpeed = null }
}

sealed interface PlaybackRecoveryUiState {
    data object Idle : PlaybackRecoveryUiState
    data class Reconnecting(val attempt: Int, val maxAttempts: Int) : PlaybackRecoveryUiState
}

data class RecoveryAttempt(
    val number: Int,
    val delayMs: Long,
)

object PlaybackRecoveryPolicy {
    const val maxAttempts = 3

    fun nextAttempt(error: PlaybackError?, completedAttempts: Int): RecoveryAttempt? {
        if (completedAttempts >= maxAttempts || !isRetryable(error)) return null
        return RecoveryAttempt(completedAttempts + 1, retryDelaysMs[completedAttempts])
    }

    fun isRetryable(error: PlaybackError?): Boolean = when (error?.type) {
        null,
        PlaybackErrorType.DNS_LOOKUP_FAILED,
        PlaybackErrorType.CONNECTION_RESET,
        PlaybackErrorType.NETWORK_CONNECTION,
        PlaybackErrorType.NETWORK_TIMEOUT,
        PlaybackErrorType.SOCKET,
        PlaybackErrorType.HTTP_DATA_SOURCE,
        -> true

        PlaybackErrorType.HTTP_RESPONSE -> error.httpResponseCode == null || error.httpResponseCode >= 500
        PlaybackErrorType.CLEARTEXT_NOT_PERMITTED,
        PlaybackErrorType.CONNECTION_REFUSED,
        PlaybackErrorType.TLS_CONNECTION,
        PlaybackErrorType.DECODER,
        PlaybackErrorType.FORMAT_UNSUPPORTED,
        PlaybackErrorType.UNKNOWN,
        -> false
    }

    private val retryDelaysMs = listOf(750L, 1_500L, 3_000L)
}

class PlaybackStallDetector(
    private val minimumBufferingMs: Long = MINIMUM_BUFFERING_MS,
    private val noProgressMs: Long = NO_PROGRESS_MS,
) {
    private var bufferingStartedAt: Long? = null
    private var lastProgressAt: Long? = null
    private var lastPositionMs: Long? = null
    private var reported = false

    fun observe(status: PlaybackStatus, shouldPlay: Boolean, positionMs: Long, nowMs: Long): Boolean {
        if (status != PlaybackStatus.BUFFERING || !shouldPlay) {
            reset()
            return false
        }
        val previousPosition = lastPositionMs
        if (previousPosition == null || positionMs > previousPosition) {
            lastPositionMs = positionMs
            lastProgressAt = nowMs
        }
        if (bufferingStartedAt == null) bufferingStartedAt = nowMs
        if (lastProgressAt == null) lastProgressAt = nowMs
        val stalled = nowMs - requireNotNull(bufferingStartedAt) >= minimumBufferingMs &&
            nowMs - requireNotNull(lastProgressAt) >= noProgressMs
        return stalled && !reported.also { if (stalled) reported = true }
    }

    fun reset() {
        bufferingStartedAt = null
        lastProgressAt = null
        lastPositionMs = null
        reported = false
    }

    private companion object {
        const val MINIMUM_BUFFERING_MS = 12_000L
        const val NO_PROGRESS_MS = 8_000L
    }
}

val SupportedPlaybackSpeeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

fun shouldReplacePersistedProgress(playbackStarted: Boolean, positionMs: Long, durationMs: Long?): Boolean =
    playbackStarted && WatchProgressPolicy.isMeaningful(positionMs, durationMs)

fun formatPlaybackSpeed(speed: Float): String =
    if (speed % 1f == 0f) "${speed.toInt()}x" else "${speed}x"

data class PlayerCapabilities(
    val showsVodControls: Boolean,
    val supportsSeekGestures: Boolean,
    val supportsPlaybackSpeed: Boolean,
)

fun PlayerContentType.capabilities(): PlayerCapabilities = when (this) {
    PlayerContentType.LIVE -> PlayerCapabilities(false, false, false)
    PlayerContentType.MOVIE,
    PlayerContentType.EPISODE,
    -> PlayerCapabilities(true, true, true)
}

fun formatMediaTime(positionMs: Long): String {
    val totalSeconds = positionMs.coerceAtLeast(0L) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

fun clampSeekPosition(positionMs: Long, durationMs: Long?): Long = when {
    durationMs == null || durationMs <= 0L -> positionMs.coerceAtLeast(0L)
    else -> positionMs.coerceIn(0L, durationMs)
}

fun resolveGestureDirection(deltaX: Float, deltaY: Float, thresholdPx: Float): GestureDirection? {
    if (abs(deltaX) < thresholdPx && abs(deltaY) < thresholdPx) return null
    return if (abs(deltaX) > abs(deltaY) * 1.2f) {
        GestureDirection.HORIZONTAL
    } else if (abs(deltaY) > abs(deltaX) * 1.2f) {
        GestureDirection.VERTICAL
    } else {
        null
    }
}

fun trackDisplayLabel(label: String?, language: String?, codecs: String?, fallbackIndex: Int): String {
    val cleanLabel = label?.trim()?.takeIf(String::isNotEmpty)
    val languageLabel = language?.trim()?.takeIf { it.isNotEmpty() && it != "und" }
        ?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.forLanguageTag("tr-TR")) }
        ?.takeIf(String::isNotEmpty)
    val codec = codecs?.substringBefore('.')?.trim()?.takeIf(String::isNotEmpty)
    val base = cleanLabel ?: languageLabel ?: codec ?: (fallbackIndex + 1).toString()
    return if (codec != null && !base.contains(codec, ignoreCase = true)) "$base · $codec" else base
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
fun PlayerResizeMode.toMedia3ResizeMode(): Int = when (this) {
    PlayerResizeMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    PlayerResizeMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    PlayerResizeMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
}
