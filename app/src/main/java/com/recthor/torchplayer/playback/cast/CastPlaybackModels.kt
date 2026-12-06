package com.recthor.torchplayer.playback.cast

import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import com.recthor.torchplayer.playback.LiveStreamFormat
import java.net.URI

enum class CastContentType {
    LIVE,
    MOVIE,
    EPISODE,
}

fun isCastSupported(contentType: CastContentType): Boolean =
    contentType == CastContentType.MOVIE || contentType == CastContentType.EPISODE

const val TORCH_CAST_MEDIA_ID_PREFIX = "torch:"

fun isTorchCastMediaId(mediaId: String?): Boolean =
    mediaId?.startsWith(TORCH_CAST_MEDIA_ID_PREFIX) == true

fun shouldRestoreTorchRemotePlayback(
    castSessionConnected: Boolean,
    remoteMediaId: String?,
): Boolean = castSessionConnected && isTorchCastMediaId(remoteMediaId)

fun shouldActivateRemotePlayback(
    pendingMediaId: String?,
    remoteMediaId: String?,
    remoteReady: Boolean,
): Boolean = pendingMediaId != null && pendingMediaId == remoteMediaId && remoteReady

enum class CastConnectionState {
    LOCAL,
    CONNECTING,
    REMOTE,
    ERROR,
}

enum class CastSessionEvent {
    CONNECTING,
    CONNECTED,
    SUSPENDED,
    DISCONNECTED,
    LOAD_FAILED,
}

data class CastPlaybackState(
    val connectionState: CastConnectionState = CastConnectionState.LOCAL,
    val deviceName: String? = null,
    val errorMessage: String? = null,
) {
    val isRemote: Boolean get() = connectionState == CastConnectionState.REMOTE
    val isConnecting: Boolean get() = connectionState == CastConnectionState.CONNECTING
}

fun reduceCastSessionState(
    event: CastSessionEvent,
    deviceName: String? = null,
    playbackErrorMessage: String? = null,
): CastPlaybackState = when (event) {
    CastSessionEvent.CONNECTING,
    CastSessionEvent.SUSPENDED,
    -> CastPlaybackState(CastConnectionState.CONNECTING, deviceName)
    CastSessionEvent.CONNECTED -> CastPlaybackState(CastConnectionState.REMOTE, deviceName)
    CastSessionEvent.DISCONNECTED -> CastPlaybackState()
    CastSessionEvent.LOAD_FAILED -> CastPlaybackState(
        CastConnectionState.ERROR,
        deviceName,
        playbackErrorMessage,
    )
}

data class CastMediaMetadata(
    val title: String,
    val subtitle: String? = null,
    val artworkUrl: String? = null,
    val seriesTitle: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
)

class CastMediaRequest(
    val mediaId: String,
    internal val playbackUrl: String,
    val mimeType: String?,
    val contentType: CastContentType,
    val metadata: CastMediaMetadata,
) {
    init {
        require(mediaId.isNotBlank())
        require(playbackUrl.isNotBlank())
    }

    override fun toString(): String =
        "CastMediaRequest(mediaId=$mediaId, contentType=$contentType, source=gizlendi)"

    internal fun withPlaybackSource(url: String, mimeType: String?): CastMediaRequest = CastMediaRequest(
        mediaId = mediaId,
        playbackUrl = url,
        mimeType = mimeType,
        contentType = contentType,
        metadata = metadata,
    )
}

data class CastProgressUpdate(
    val positionMs: Long,
    val durationMs: Long?,
    val force: Boolean,
)

fun interface CastProgressWriter {
    suspend fun write(update: CastProgressUpdate)
}

fun castMimeType(
    contentType: CastContentType,
    extension: String? = null,
    liveFormat: LiveStreamFormat = LiveStreamFormat.UNKNOWN,
    declaredMimeType: String? = null,
): String? {
    declaredMimeType?.substringBefore(';')?.trim()?.takeIf(String::isNotBlank)?.let { return it }
    if (contentType == CastContentType.LIVE) {
        return when (liveFormat) {
            LiveStreamFormat.HLS -> MimeTypes.APPLICATION_M3U8
            LiveStreamFormat.PROGRESSIVE_MPEG_TS -> MimeTypes.VIDEO_MP2T
            LiveStreamFormat.UNKNOWN -> extension.castExtensionMimeType()
        }
    }
    return extension.castExtensionMimeType()
}

private fun String?.castExtensionMimeType(): String? = when (orEmpty().trim().trimStart('.').lowercase()) {
    "m3u8", "hls" -> MimeTypes.APPLICATION_M3U8
    "ts", "mpegts", "mpeg-ts" -> MimeTypes.VIDEO_MP2T
    "mp4", "m4v" -> MimeTypes.VIDEO_MP4
    "mkv" -> "video/x-matroska"
    "webm" -> MimeTypes.VIDEO_WEBM
    "mp3" -> MimeTypes.AUDIO_MPEG
    "aac" -> MimeTypes.AUDIO_AAC
    else -> null
}

fun isRemoteCastUrlAllowed(url: String): Boolean = runCatching {
    val uri = URI(url)
    val host = uri.host?.trim()?.lowercase() ?: return@runCatching false
    uri.scheme?.lowercase() in setOf("http", "https") && host !in LOOPBACK_HOSTS
}.getOrDefault(false)

fun sanitizedArtworkUrl(url: String?) = url?.takeIf { candidate ->
    runCatching {
        val uri = URI(candidate)
        uri.scheme?.lowercase() in setOf("http", "https") &&
            uri.host != null && uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null
    }.getOrDefault(false)
}

fun sanitizedArtworkUri(url: String?) = sanitizedArtworkUrl(url)?.toUri()

fun CastMediaRequest.toMediaItem(): MediaItem {
    val mediaMetadata = MediaMetadata.Builder()
        .setTitle(metadata.title)
        .setSubtitle(metadata.subtitle)
        .setArtist(metadata.seriesTitle)
        .setArtworkUri(sanitizedArtworkUri(metadata.artworkUrl))
        .build()
    return MediaItem.Builder()
        .setMediaId(mediaId)
        .setUri(playbackUrl)
        .setMimeType(mimeType)
        .setMediaMetadata(mediaMetadata)
        .apply {
            if (contentType == CastContentType.LIVE) {
                setLiveConfiguration(MediaItem.LiveConfiguration.Builder().build())
            }
        }
        .build()
}

fun castStartPosition(contentType: CastContentType, localPositionMs: Long): Long? =
    if (contentType == CastContentType.LIVE) null else localPositionMs.coerceAtLeast(0L)

fun shouldLoadCastMedia(currentMediaId: String?, requestedMediaId: String): Boolean =
    currentMediaId != requestedMediaId

fun shouldUseLiveCastRelay(contentType: CastContentType, mimeType: String?): Boolean {
    if (!isCastSupported(contentType)) return false
    return contentType == CastContentType.LIVE &&
        mimeType?.substringBefore(';')?.trim()?.lowercase() == TS_MIME_TYPE
}

inline fun performCastHandoff(
    stopLocal: () -> Unit,
    loadRemote: () -> Unit,
    restoreLocal: () -> Unit,
): Boolean = runCatching {
    stopLocal()
    loadRemote()
}.fold(
    onSuccess = { true },
    onFailure = {
        restoreLocal()
        false
    },
)

private val LOOPBACK_HOSTS = setOf("localhost", "127.0.0.1", "::1", "0:0:0:0:0:0:0:1")
