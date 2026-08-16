package com.iptvplayerrec.playback

enum class PlaybackStatus {
    IDLE,
    BUFFERING,
    READY,
    PLAYING,
    PAUSED,
    ENDED,
    FAILED,
}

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
    val error: PlaybackError? = null,
)
