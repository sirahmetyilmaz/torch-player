package com.recthor.torchplayer.playback

enum class PlaybackStatus {
    IDLE,
    BUFFERING,
    READY,
    PLAYING,
    PAUSED,
    ENDED,
    FAILED,
}

enum class PlayerContentType {
    LIVE,
    MOVIE,
    EPISODE,
}

enum class PlayerTrackType {
    AUDIO,
    TEXT,
}

data class PlayerTrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val selected: Boolean,
)

data class PlaybackMediaInfo(
    val resolution: String? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val frameRate: String? = null,
    val bitrate: String? = null,
    val mimeType: String? = null,
)

enum class PlaybackErrorType {
    CLEARTEXT_NOT_PERMITTED,
    DNS_LOOKUP_FAILED,
    CONNECTION_REFUSED,
    CONNECTION_RESET,
    NETWORK_CONNECTION,
    NETWORK_TIMEOUT,
    TLS_CONNECTION,
    SOCKET,
    HTTP_RESPONSE,
    HTTP_DATA_SOURCE,
    DECODER,
    FORMAT_UNSUPPORTED,
    UNKNOWN,
}

data class PlaybackError(
    val type: PlaybackErrorType,
    val technicalCode: Int,
    val httpResponseCode: Int? = null,
    val causeChain: List<String> = emptyList(),
    val safeCauseMessages: List<String> = emptyList(),
)

data class PlaybackSnapshot(
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val isPlaying: Boolean = false,
    val shouldPlay: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long? = null,
    val isSeekable: Boolean = false,
    val playbackSpeed: Float = 1f,
    val audioTracks: List<PlayerTrackOption> = emptyList(),
    val textTracks: List<PlayerTrackOption> = emptyList(),
    val audioOverrideActive: Boolean = false,
    val textOverrideActive: Boolean = false,
    val textTracksEnabled: Boolean = true,
    val mediaInfo: PlaybackMediaInfo = PlaybackMediaInfo(),
    val liveTimeshift: LiveTimeshiftState = LiveTimeshiftState(),
    val error: PlaybackError? = null,
)
