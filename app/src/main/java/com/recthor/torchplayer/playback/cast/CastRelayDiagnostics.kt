package com.recthor.torchplayer.playback.cast

import com.recthor.torchplayer.playback.timeshift.RollingTimeshiftStore
import com.recthor.torchplayer.playback.timeshift.TimeshiftUpstreamDiagnostic

internal enum class CastRelayHttpResource {
    PLAYLIST,
    SEGMENT,
    INVALID,
}

internal fun castRelayHttpDiagnosticLine(
    method: String,
    resource: CastRelayHttpResource,
    status: Int,
    segmentIndex: Int?,
    bytesServed: Long,
    elapsedMs: Long,
    playlistMetadata: RollingTimeshiftStore.RollingPlaylistMetadata? = null,
    upstreamGeneration: Int? = null,
    segmentGeneration: Int? = null,
): String = buildString {
    append("method=$method resource=$resource status=$status")
    segmentIndex?.let { append(" segmentIndex=$it") }
    playlistMetadata?.let { metadata ->
        append(" mediaSequence=${metadata.mediaSequence}")
        append(" playlistSegmentCount=${metadata.segmentCount}")
        metadata.firstSegmentIndex?.let { append(" firstSegmentIndex=$it") }
        metadata.lastSegmentIndex?.let { append(" lastSegmentIndex=$it") }
        metadata.producerLastSegmentIndex?.let { append(" producerLastSegmentIndex=$it") }
        metadata.lastSegmentGeneration?.let { append(" lastSegmentGeneration=$it") }
        append(" playlistRevision=${metadata.revision}")
    }
    upstreamGeneration?.let { append(" upstreamGeneration=$it") }
    segmentGeneration?.let { append(" segmentGeneration=$it") }
    append(" bytesServed=$bytesServed elapsedMs=$elapsedMs")
}

internal fun castRelayUpstreamDiagnosticLine(diagnostic: TimeshiftUpstreamDiagnostic): String =
    "event=${diagnostic.event.logValue} generation=${diagnostic.generation} elapsedMs=${diagnostic.elapsedMs}"

internal fun castRelayLoadDiagnosticLine(
    relayState: String,
    remoteLoadRequested: Boolean,
    remotePlayerState: Int,
    mediaItemTransitionOccurred: Boolean,
    playbackState: Int,
    playerErrorCode: Int?,
    elapsedMs: Long,
    startupSegmentCount: Int? = null,
): String =
    "relayState=$relayState remoteLoadRequested=$remoteLoadRequested " +
        "remotePlayerState=$remotePlayerState mediaItemTransitionOccurred=$mediaItemTransitionOccurred " +
        "playbackState=$playbackState playerErrorCode=${playerErrorCode ?: 0}" +
        (startupSegmentCount?.let { " startupSegmentCount=$it" } ?: "") +
        " elapsedMs=$elapsedMs"
