package com.iptvplayerrec.playback

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class Media3PlayerController(context: Context) : PlayerController {
    private val mutableSnapshot = MutableStateFlow(PlaybackSnapshot())
    override val snapshot: StateFlow<PlaybackSnapshot> = mutableSnapshot.asStateFlow()
    private var audioOverrideActive = false
    private var textOverrideActive = false
    private var textTracksEnabled = true
    private var persistentPlaybackSpeed = 1f
    private val temporaryPlaybackSpeed = TemporaryPlaybackSpeedOverride()

    private val httpFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(USER_AGENT)
        .setConnectTimeoutMs(NETWORK_TIMEOUT_MS)
        .setReadTimeoutMs(NETWORK_TIMEOUT_MS)
        .setAllowCrossProtocolRedirects(false)
        .setCrossProtocolRedirectsForceOriginal(false)

    private val dataSourceFactory = DefaultDataSource.Factory(
        context.applicationContext,
        SameProtocolRedirectDataSource.Factory(httpFactory),
    )

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val status = when (playbackState) {
                Player.STATE_IDLE -> if (mutableSnapshot.value.error == null) PlaybackStatus.IDLE else return
                Player.STATE_BUFFERING -> PlaybackStatus.BUFFERING
                Player.STATE_READY -> if (exoPlayer.isPlaying) PlaybackStatus.PLAYING else PlaybackStatus.READY
                Player.STATE_ENDED -> PlaybackStatus.ENDED
                else -> return
            }
            updateSnapshot(status)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            mutableSnapshot.update { current ->
                current.copy(
                    isPlaying = isPlaying,
                    status = when {
                        isPlaying -> PlaybackStatus.PLAYING
                        current.status == PlaybackStatus.PLAYING -> PlaybackStatus.PAUSED
                        else -> current.status
                    },
                )
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            updateSnapshot()
        }

        override fun onTracksChanged(tracks: Tracks) = updateSnapshot()

        override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) {
            mutableSnapshot.update { it.copy(playbackSpeed = playbackParameters.speed) }
        }

        override fun onPlayerError(error: PlaybackException) {
            mutableSnapshot.update {
                it.copy(
                    status = PlaybackStatus.FAILED,
                    isPlaying = false,
                    shouldPlay = exoPlayer.playWhenReady,
                    positionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                    error = PlaybackErrorClassifier.classify(error),
                )
            }
        }
    }

    private val exoPlayer: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
        .build()
        .also { it.addListener(listener) }

    override val player: Player get() = exoPlayer

    override fun play(url: String) {
        endTemporaryPlaybackSpeed()
        mutableSnapshot.value = PlaybackSnapshot(status = PlaybackStatus.BUFFERING)
        exoPlayer.setMediaItem(MediaItem.fromUri(url))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        updateSnapshot(PlaybackStatus.BUFFERING)
    }

    override fun togglePlayPause() {
        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
    }

    override fun seekTo(positionMs: Long) {
        exoPlayer.seekTo(clampSeekPosition(positionMs, validDuration()))
        updateSnapshot()
    }

    override fun seekBy(deltaMs: Long) = seekTo(exoPlayer.currentPosition + deltaMs)

    override fun updatePosition() {
        mutableSnapshot.update {
            it.copy(
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                durationMs = validDuration(),
                isSeekable = exoPlayer.isCurrentMediaItemSeekable,
                shouldPlay = exoPlayer.playWhenReady,
            )
        }
    }

    override fun setPlaybackSpeed(speed: Float) {
        if (speed !in SupportedPlaybackSpeeds) return
        persistentPlaybackSpeed = speed
        if (!temporaryPlaybackSpeed.isActive) exoPlayer.setPlaybackSpeed(speed)
    }

    override fun beginTemporaryPlaybackSpeed(speed: Float): Boolean {
        val temporarySpeed = temporaryPlaybackSpeed.begin(
            currentSpeed = persistentPlaybackSpeed,
            targetSpeed = speed,
            enabled = exoPlayer.isPlaying && exoPlayer.isCurrentMediaItemSeekable &&
                exoPlayer.playbackState == Player.STATE_READY,
        ) ?: return false
        exoPlayer.setPlaybackSpeed(temporarySpeed)
        return true
    }

    override fun endTemporaryPlaybackSpeed() {
        temporaryPlaybackSpeed.end()?.let(exoPlayer::setPlaybackSpeed)
    }

    override fun selectTrack(type: PlayerTrackType, groupIndex: Int, trackIndex: Int) {
        val trackType = type.media3Type()
        val group = exoPlayer.currentTracks.groups.getOrNull(groupIndex) ?: return
        if (group.type != trackType || trackIndex !in 0 until group.length) return
        val override = TrackSelectionOverride(group.mediaTrackGroup, listOf(trackIndex))
        if (type == PlayerTrackType.AUDIO) audioOverrideActive = true else {
            textOverrideActive = true
            textTracksEnabled = true
        }
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(trackType, false)
            .clearOverridesOfType(trackType)
            .addOverride(override)
            .build()
    }

    override fun clearTrackOverride(type: PlayerTrackType) {
        val trackType = type.media3Type()
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(trackType, false)
            .clearOverridesOfType(trackType)
            .build()
        if (type == PlayerTrackType.AUDIO) audioOverrideActive = false else {
            textOverrideActive = false
            textTracksEnabled = true
        }
        updateSnapshot()
    }

    override fun disableTextTracks() {
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        textOverrideActive = false
        textTracksEnabled = false
        updateSnapshot()
    }

    override fun retry() {
        recover(exoPlayer.currentPosition)
    }

    override fun recover(positionMs: Long) {
        mutableSnapshot.update { it.copy(status = PlaybackStatus.BUFFERING, error = null) }
        val safePosition = positionMs.coerceAtLeast(0L)
        if (safePosition > 0L && exoPlayer.isCurrentMediaItemSeekable) {
            exoPlayer.seekTo(safePosition)
        }
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        updateSnapshot(PlaybackStatus.BUFFERING)
    }

    override fun pause() = exoPlayer.pause()

    override fun stop() {
        endTemporaryPlaybackSpeed()
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        mutableSnapshot.value = PlaybackSnapshot()
    }

    override fun release() {
        endTemporaryPlaybackSpeed()
        exoPlayer.removeListener(listener)
        exoPlayer.release()
    }

    private fun updateSnapshot(status: PlaybackStatus? = null) {
        mutableSnapshot.update { current ->
            current.copy(
                status = status ?: current.status,
                isPlaying = exoPlayer.isPlaying,
                shouldPlay = exoPlayer.playWhenReady,
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                durationMs = validDuration(),
                isSeekable = exoPlayer.isCurrentMediaItemSeekable,
                playbackSpeed = exoPlayer.playbackParameters.speed,
                audioTracks = readTracks(C.TRACK_TYPE_AUDIO),
                textTracks = readTracks(C.TRACK_TYPE_TEXT),
                audioOverrideActive = audioOverrideActive,
                textOverrideActive = textOverrideActive,
                textTracksEnabled = textTracksEnabled,
                mediaInfo = readMediaInfo(),
            )
        }
    }

    private fun readMediaInfo(): PlaybackMediaInfo {
        val video = selectedFormat(C.TRACK_TYPE_VIDEO)
        val audio = selectedFormat(C.TRACK_TYPE_AUDIO)
        val resolution = video?.takeIf { it.width > 0 && it.height > 0 }
            ?.let { it.width.toString() + "×" + it.height }
        val frameRate = video?.frameRate?.takeIf { it > 0f }?.let {
            if (it % 1f == 0f) it.toInt().toString() + " fps"
            else String.format(Locale.US, "%.1f fps", it)
        }
        val bitrate = sequenceOf(video?.bitrate, audio?.bitrate)
            .filterNotNull()
            .firstOrNull { it > 0 }
            ?.let { (it / 1_000).toString() + " kbps" }
        return PlaybackMediaInfo(
            resolution = resolution,
            videoCodec = video?.let(::codecLabel),
            audioCodec = audio?.let(::codecLabel),
            frameRate = frameRate,
            bitrate = bitrate,
            mimeType = video?.sampleMimeType ?: audio?.sampleMimeType,
        )
    }

    private fun selectedFormat(trackType: Int): Format? = exoPlayer.currentTracks.groups
        .firstOrNull { group ->
            group.type == trackType && (0 until group.length).any(group::isTrackSelected)
        }?.let { group ->
            (0 until group.length).firstOrNull(group::isTrackSelected)?.let(group::getTrackFormat)
        }

    private fun codecLabel(format: Format): String? {
        val codec = format.codecs?.substringBefore('.')?.trim()?.takeIf(String::isNotEmpty)
        return when {
            codec?.startsWith("avc", ignoreCase = true) == true -> "H.264"
            codec?.startsWith("hev", ignoreCase = true) == true ||
                codec?.startsWith("hvc", ignoreCase = true) == true -> "HEVC"
            codec?.startsWith("vp9", ignoreCase = true) == true -> "VP9"
            codec?.startsWith("av01", ignoreCase = true) == true -> "AV1"
            codec?.startsWith("mp4a", ignoreCase = true) == true -> "AAC"
            codec?.startsWith("ac-3", ignoreCase = true) == true -> "AC-3"
            codec?.startsWith("ec-3", ignoreCase = true) == true -> "E-AC-3"
            else -> codec ?: format.sampleMimeType
        }
    }

    private fun validDuration(): Long? = exoPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0L }

    private fun readTracks(trackType: Int): List<PlayerTrackOption> = buildList {
        exoPlayer.currentTracks.groups.forEachIndexed { groupIndex, group ->
            if (group.type != trackType) return@forEachIndexed
            repeat(group.length) { trackIndex ->
                val format: Format = group.getTrackFormat(trackIndex)
                if (group.isTrackSupported(trackIndex)) {
                    add(
                        PlayerTrackOption(
                            groupIndex = groupIndex,
                            trackIndex = trackIndex,
                            label = trackDisplayLabel(format.label, format.language, format.codecs, size),
                            selected = group.isTrackSelected(trackIndex),
                        ),
                    )
                }
            }
        }
    }

    private fun PlayerTrackType.media3Type(): Int = when (this) {
        PlayerTrackType.AUDIO -> C.TRACK_TYPE_AUDIO
        PlayerTrackType.TEXT -> C.TRACK_TYPE_TEXT
    }

    private companion object {
        const val USER_AGENT = "IPTVPlayerRec/0.1 Media3"
        const val NETWORK_TIMEOUT_MS = 15_000
    }
}
