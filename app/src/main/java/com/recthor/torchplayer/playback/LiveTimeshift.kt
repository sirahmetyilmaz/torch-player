package com.recthor.torchplayer.playback

enum class TimeshiftMode {
    NATIVE_DVR,
    LOCAL_ROLLING,
}

enum class TimeshiftStatus {
    PREPARING,
    UNSUPPORTED,
    LIVE,
    BEHIND_LIVE,
    PAUSED,
    ERROR,
}

data class LiveTimeshiftState(
    val status: TimeshiftStatus = TimeshiftStatus.PREPARING,
    val mode: TimeshiftMode? = null,
    val windowStartMs: Long = 0L,
    val windowEndMs: Long = 0L,
    val positionMs: Long = 0L,
    val behindLiveMs: Long = 0L,
    val currentLiveOffsetMs: Long? = null,
    val liveEdgeToleranceMs: Long = DEFAULT_LIVE_EDGE_TOLERANCE_MS,
) {
    val isSupported: Boolean
        get() = mode != null && status in setOf(
            TimeshiftStatus.LIVE,
            TimeshiftStatus.BEHIND_LIVE,
            TimeshiftStatus.PAUSED,
        )

    val isAtLiveEdge: Boolean
        get() = isSupported && behindLiveMs <= liveEdgeToleranceMs

    val shouldShowGoLive: Boolean
        get() = isSupported && behindLiveMs > liveEdgeToleranceMs
}

data class LiveTimelineFacts(
    val hasMediaItem: Boolean,
    val isLive: Boolean,
    val isDynamic: Boolean,
    val isSeekable: Boolean,
    val durationMs: Long?,
    val defaultPositionMs: Long?,
    val currentPositionMs: Long,
    val currentLiveOffsetMs: Long?,
    val shouldPlay: Boolean,
    val localSeekWindowReady: Boolean = true,
)

/**
 * Local HLS segments are two seconds long. Two fully published segments keep the target behind
 * the still-growing playlist edge without falling back to Media3's much larger generic live
 * offset. This is a local rolling-stream policy, not a provider DVR policy.
 */
object LocalRollingLiveEdgePolicy {
    const val SEGMENT_DURATION_MS = 2_000L
    const val TARGET_SEGMENT_COUNT = 2L
    const val TARGET_LIVE_OFFSET_MS = SEGMENT_DURATION_MS * TARGET_SEGMENT_COUNT
    const val LIVE_EDGE_TOLERANCE_MS = SEGMENT_DURATION_MS

    fun safePlayablePosition(durationMs: Long): Long =
        (durationMs - TARGET_LIVE_OFFSET_MS).coerceAtLeast(0L)
}

fun resolveLiveTimeshiftState(
    facts: LiveTimelineFacts,
    mode: TimeshiftMode = TimeshiftMode.NATIVE_DVR,
): LiveTimeshiftState {
    if (!facts.hasMediaItem) return LiveTimeshiftState()
    val timelineSupported = when (mode) {
        TimeshiftMode.NATIVE_DVR -> facts.isLive && facts.isDynamic && facts.isSeekable
        TimeshiftMode.LOCAL_ROLLING -> facts.isSeekable && facts.localSeekWindowReady
    }
    if (!timelineSupported) {
        return LiveTimeshiftState(status = TimeshiftStatus.UNSUPPORTED)
    }
    val durationMs = facts.durationMs?.takeIf { it > 0L }
        ?: return LiveTimeshiftState(status = TimeshiftStatus.PREPARING)
    val liveEdgeMs = when (mode) {
        TimeshiftMode.NATIVE_DVR -> facts.defaultPositionMs
            ?.takeIf { it >= 0L }
            ?.coerceAtMost(durationMs)
            ?: durationMs
        TimeshiftMode.LOCAL_ROLLING -> LocalRollingLiveEdgePolicy.safePlayablePosition(durationMs)
    }
    val positionMs = facts.currentPositionMs.coerceIn(0L, liveEdgeMs)
    val behindLiveMs = when (mode) {
        TimeshiftMode.NATIVE_DVR -> (liveEdgeMs - positionMs).coerceAtLeast(0L)
        // currentLiveOffset is relative to the physical HLS playlist end. For local rolling it
        // includes the intentional safety latency, so it must not make a safe-edge user look
        // behind live.
        TimeshiftMode.LOCAL_ROLLING -> (liveEdgeMs - positionMs).coerceAtLeast(0L)
    }
    val liveEdgeToleranceMs = when (mode) {
        TimeshiftMode.NATIVE_DVR -> DEFAULT_LIVE_EDGE_TOLERANCE_MS
        TimeshiftMode.LOCAL_ROLLING -> LocalRollingLiveEdgePolicy.LIVE_EDGE_TOLERANCE_MS
    }
    val status = when {
        !facts.shouldPlay -> TimeshiftStatus.PAUSED
        behindLiveMs > liveEdgeToleranceMs -> TimeshiftStatus.BEHIND_LIVE
        else -> TimeshiftStatus.LIVE
    }
    return LiveTimeshiftState(
        status = status,
        mode = mode,
        windowStartMs = 0L,
        windowEndMs = liveEdgeMs,
        positionMs = positionMs,
        behindLiveMs = behindLiveMs,
        currentLiveOffsetMs = facts.currentLiveOffsetMs?.takeIf { it >= 0L },
        liveEdgeToleranceMs = liveEdgeToleranceMs,
    )
}

fun clampTimeshiftPosition(positionMs: Long, state: LiveTimeshiftState): Long =
    positionMs.coerceIn(state.windowStartMs, state.windowEndMs.coerceAtLeast(state.windowStartMs))

fun shouldExposeLiveTimeshiftControls(
    contentType: PlayerContentType,
    state: LiveTimeshiftState,
): Boolean = contentType == PlayerContentType.LIVE && state.isSupported &&
    state.windowEndMs > state.windowStartMs

private const val DEFAULT_LIVE_EDGE_TOLERANCE_MS = 5_000L
