package com.recthor.torchplayer.playback

enum class LiveStreamFormat {
    PROGRESSIVE_MPEG_TS,
    HLS,
    UNKNOWN,
}

enum class LiveSourceType {
    M3U,
    XTREAM,
}

enum class LivePlaybackPath {
    DIRECT,
    LOCAL_TIMESHIFT,
}

fun classifyLiveStream(
    url: String,
    declaredMimeType: String? = null,
    formatHint: LiveStreamFormat = LiveStreamFormat.UNKNOWN,
): LiveStreamFormat {
    val mimeType = declaredMimeType?.substringBefore(';')?.trim()?.lowercase()
    when (mimeType) {
        "video/mp2t", "video/mpegts", "video/mpeg-ts" -> return LiveStreamFormat.PROGRESSIVE_MPEG_TS
        "application/vnd.apple.mpegurl", "application/x-mpegurl", "audio/mpegurl" -> {
            return LiveStreamFormat.HLS
        }
    }
    val path = url.substringBefore('?').substringBefore('#').trimEnd('/').lowercase()
    return when {
        path.endsWith(".ts") -> LiveStreamFormat.PROGRESSIVE_MPEG_TS
        path.endsWith(".m3u8") -> LiveStreamFormat.HLS
        formatHint != LiveStreamFormat.UNKNOWN -> formatHint
        path.looksLikeExtensionlessXtreamLiveStream() -> LiveStreamFormat.PROGRESSIVE_MPEG_TS
        else -> LiveStreamFormat.UNKNOWN
    }
}

fun liveStreamFormatHint(extension: String?): LiveStreamFormat = when (
    extension.orEmpty().trim().trimStart('.').lowercase()
) {
    "ts", "mpegts", "mpeg-ts" -> LiveStreamFormat.PROGRESSIVE_MPEG_TS
    "m3u8", "hls" -> LiveStreamFormat.HLS
    else -> LiveStreamFormat.UNKNOWN
}

private fun String.looksLikeExtensionlessXtreamLiveStream(): Boolean {
    val withoutSchemeAndAuthority = substringAfter("://", this).substringAfter('/', "")
    val segments = withoutSchemeAndAuthority.split('/').filter(String::isNotBlank)
    val liveIndex = segments.indexOfLast { it.equals("live", ignoreCase = true) }
    if (liveIndex < 0 || segments.size - liveIndex < 4) return false
    return segments.last().toLongOrNull() != null
}

data class LiveSelectionDiagnostic(
    val selectionReason: String,
    val sourceType: LiveSourceType,
    val detectedFormat: LiveStreamFormat,
    val nativeSeekable: Boolean,
    val localEligible: Boolean,
    val localAttempted: Boolean,
    val localSessionState: String,
    val finalMode: String,
    val failureStage: String? = null,
    val failureCode: String? = null,
) {
    fun safeLogLine(): String =
        "selectionReason=$selectionReason sourceType=$sourceType detectedFormat=$detectedFormat " +
            "nativeSeekable=$nativeSeekable localEligible=$localEligible " +
            "localAttempted=$localAttempted localSessionState=$localSessionState finalMode=$finalMode " +
            "failureStage=${failureStage ?: "NONE"} failureCode=${failureCode ?: "NONE"}"
}

class LocalTimeshiftAttemptGate {
    var attempted: Boolean = false
        private set

    fun reset() {
        attempted = false
    }

    fun tryStart(): Boolean {
        if (attempted) return false
        attempted = true
        return true
    }
}

suspend fun <T> performDirectToLocalTransition(
    stopDirect: () -> Unit,
    startLocal: suspend () -> T,
): T {
    stopDirect()
    return startLocal()
}

/**
 * A positively classified progressive TS cannot gain native DVR by first opening it in Media3.
 * Starting the local path immediately avoids a visible direct-player probe and still leaves the
 * existing one-shot direct fallback available if local startup fails.
 */
fun selectInitialLivePlaybackPath(
    format: LiveStreamFormat,
    localTimeshiftAvailable: Boolean,
): LivePlaybackPath = if (
    localTimeshiftAvailable && format == LiveStreamFormat.PROGRESSIVE_MPEG_TS
) {
    LivePlaybackPath.LOCAL_TIMESHIFT
} else {
    LivePlaybackPath.DIRECT
}

fun selectPlaybackPathAfterDirectProbe(
    format: LiveStreamFormat,
    directTimeshiftState: LiveTimeshiftState,
    directPlaybackReady: Boolean,
    directPlaybackFailed: Boolean,
): LivePlaybackPath = when {
    directTimeshiftState.isSupported -> LivePlaybackPath.DIRECT
    format != LiveStreamFormat.PROGRESSIVE_MPEG_TS -> LivePlaybackPath.DIRECT
    directPlaybackFailed || !directPlaybackReady -> LivePlaybackPath.DIRECT
    else -> LivePlaybackPath.LOCAL_TIMESHIFT
}
