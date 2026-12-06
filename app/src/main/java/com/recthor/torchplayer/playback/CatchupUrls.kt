package com.recthor.torchplayer.playback

import com.recthor.torchplayer.data.xtream.XtreamApiClient
import com.recthor.torchplayer.data.xtream.XtreamCredentials
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** A past program to replay from the provider's archive. */
data class CatchupWindow(val startMs: Long, val endMs: Long) {
    val durationSeconds: Long get() = ((endMs - startMs) / 1_000L).coerceAtLeast(60L)
    val durationMinutes: Long get() = (durationSeconds + 59L) / 60L
}

/**
 * Builds archive URLs the way IPTV panels expect them: the Xtream `timeshift/` path and the
 * M3U `catchup` modes (default/append templates, shift, flussonic, xc).
 */
object CatchupUrls {
    const val DEFAULT_M3U_DAYS = 7

    /** Can [window] still be replayed from an archive that keeps [days] days? */
    fun isAvailable(days: Int?, window: CatchupWindow, nowMs: Long): Boolean {
        val keep = days ?: return false
        if (keep <= 0) return false
        return window.startMs < nowMs && window.startMs >= nowMs - keep * DAY_MS
    }

    fun xtream(
        serverUrl: String,
        credentials: XtreamCredentials,
        streamId: Long,
        window: CatchupWindow,
        serverTimeZone: String?,
    ): String = XtreamApiClient.normalizeServerUrl(serverUrl).toHttpUrl().newBuilder()
        .addPathSegment("timeshift")
        .addPathSegment(credentials.username)
        .addPathSegment(credentials.password)
        .addPathSegment(window.durationMinutes.toString())
        .addPathSegment(format("yyyy-MM-dd:HH-mm", window.startMs, timeZone(serverTimeZone)))
        .addPathSegment("$streamId.ts")
        .build()
        .toString()

    /** Returns null when the playlist entry has no usable catch-up description. */
    fun m3u(
        streamUrl: String,
        catchupType: String?,
        catchupSource: String?,
        window: CatchupWindow,
        nowMs: Long,
        zone: TimeZone = TimeZone.getDefault(),
    ): String? {
        val type = catchupType?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val source = catchupSource?.trim().orEmpty()
        return when (type) {
            "append" -> source.takeIf(String::isNotEmpty)?.let { streamUrl + fill(it, window, nowMs, zone) }
            "shift", "timeshift" -> streamUrl + (if ('?' in streamUrl) "&" else "?") +
                "utc=${window.startMs / 1_000L}&lutc=${nowMs / 1_000L}"
            "flussonic", "flussonic-hls", "flussonic-ts", "fs" -> flussonic(streamUrl, window)
            "xc" -> xtreamFromStreamUrl(streamUrl, window, zone)
            else -> when {
                source.isEmpty() -> null
                source.startsWith("http", ignoreCase = true) -> fill(source, window, nowMs, zone)
                // A relative template means "append to the live URL".
                else -> streamUrl + fill(source, window, nowMs, zone)
            }
        }
    }

    internal fun fill(template: String, window: CatchupWindow, nowMs: Long, zone: TimeZone): String {
        val start = window.startMs / 1_000L
        val end = window.endMs / 1_000L
        val now = nowMs / 1_000L
        var result = Regex("""\$?\{(utc|start|lutc|now|utcend|end|timestamp):([^}]+)}""").replace(template) { match ->
            val epoch = when (match.groupValues[1]) {
                "lutc", "now", "timestamp" -> nowMs
                "utcend", "end" -> window.endMs
                else -> window.startMs
            }
            formatPattern(match.groupValues[2], epoch, zone)
        }
        result = Regex("""\$?\{duration:(\d+)}""").replace(result) { match ->
            (window.durationSeconds / match.groupValues[1].toLong().coerceAtLeast(1)).toString()
        }
        val simple = mapOf(
            "utc" to start, "start" to start, "lutc" to now, "now" to now, "timestamp" to now,
            "utcend" to end, "end" to end, "duration" to window.durationSeconds, "offset" to (now - start),
        )
        simple.forEach { (key, value) ->
            result = result.replace("\${$key}", value.toString()).replace("{$key}", value.toString())
        }
        val parts = mapOf("Y" to "yyyy", "m" to "MM", "d" to "dd", "H" to "HH", "M" to "mm", "S" to "ss")
        parts.forEach { (key, pattern) -> result = result.replace("{$key}", format(pattern, window.startMs, zone)) }
        return result
    }

    private fun flussonic(streamUrl: String, window: CatchupWindow): String? {
        val url = streamUrl.toHttpUrlOrNull() ?: return null
        val segments = url.pathSegments.filter(String::isNotEmpty)
        if (segments.isEmpty()) return null
        val last = segments.last()
        val channelPath = segments.dropLast(1)
        val start = window.startMs / 1_000L
        val replacement = if (last.endsWith(".m3u8")) {
            "archive-$start-${window.durationSeconds}.m3u8"
        } else {
            "timeshift_abs-$start.ts"
        }
        return url.newBuilder().encodedPath("/").apply {
            channelPath.forEach(::addPathSegment)
            addPathSegment(replacement)
        }.build().toString()
    }

    private fun xtreamFromStreamUrl(streamUrl: String, window: CatchupWindow, zone: TimeZone): String? {
        val url = streamUrl.toHttpUrlOrNull() ?: return null
        val segments = url.pathSegments.filter(String::isNotEmpty)
        // .../live/{user}/{pass}/{id}.ts or .../{user}/{pass}/{id}
        val live = segments.lastIndexOf("live")
        val first = if (live >= 0 && live + 3 < segments.size) live + 1 else segments.size - 3
        if (first < 0) return null
        val user = segments[first]
        val pass = segments[first + 1]
        val id = segments[first + 2].substringBefore('.')
        return url.newBuilder().encodedPath("/")
            .addPathSegment("timeshift").addPathSegment(user).addPathSegment(pass)
            .addPathSegment(window.durationMinutes.toString())
            .addPathSegment(format("yyyy-MM-dd:HH-mm", window.startMs, zone))
            .addPathSegment("$id.ts")
            .query(null)
            .build().toString()
    }

    private fun formatPattern(pattern: String, epochMs: Long, zone: TimeZone): String {
        if (pattern == "U" || pattern == "X") return (epochMs / 1_000L).toString()
        val java = buildString {
            pattern.forEach { char ->
                append(
                    when (char) {
                        'Y' -> "yyyy"; 'm' -> "MM"; 'd' -> "dd"; 'H' -> "HH"; 'M' -> "mm"; 'S' -> "ss"
                        in 'a'..'z', in 'A'..'Z' -> "'$char'"
                        else -> char.toString()
                    },
                )
            }
        }
        return runCatching { format(java, epochMs, zone) }.getOrDefault((epochMs / 1_000L).toString())
    }

    private fun format(pattern: String, epochMs: Long, zone: TimeZone): String =
        SimpleDateFormat(pattern, Locale.US).apply { timeZone = zone }.format(Date(epochMs))

    private fun timeZone(id: String?): TimeZone =
        id?.trim()?.takeIf(String::isNotEmpty)?.let(TimeZone::getTimeZone) ?: TimeZone.getDefault()

    private const val DAY_MS = 24L * 60L * 60L * 1_000L
}
