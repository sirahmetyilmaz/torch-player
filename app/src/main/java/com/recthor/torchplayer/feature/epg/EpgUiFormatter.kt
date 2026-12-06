package com.recthor.torchplayer.feature.epg

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

fun formatEpgTime(timeMs: Long, timeZone: TimeZone = TimeZone.getDefault()): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).apply { this.timeZone = timeZone }.format(Date(timeMs))

fun formatEpgRange(startMs: Long?, endMs: Long?, timeZone: TimeZone = TimeZone.getDefault()): String? {
    val start = startMs ?: return null
    val end = endMs ?: return null
    if (end <= start) return null
    return "${formatEpgTime(start, timeZone)}–${formatEpgTime(end, timeZone)}"
}
