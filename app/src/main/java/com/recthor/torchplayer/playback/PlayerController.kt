package com.recthor.torchplayer.playback

import androidx.media3.common.Player
import com.recthor.torchplayer.playback.cast.CastMediaRequest
import com.recthor.torchplayer.playback.cast.CastPlaybackState
import com.recthor.torchplayer.playback.cast.CastProgressWriter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

private val LOCAL_CAST_STATE = MutableStateFlow(CastPlaybackState())

interface PlayerController {
    val player: Player
    val snapshot: StateFlow<PlaybackSnapshot>
    val castState: StateFlow<CastPlaybackState> get() = LOCAL_CAST_STATE
    val isRemotePlayback: Boolean get() = false

    fun play(url: String)
    fun playLive(request: LivePlaybackRequest) = play(request.url)
    fun togglePlayPause()
    fun seekTo(positionMs: Long)
    fun seekBy(deltaMs: Long)
    fun goLive()
    fun updatePosition()
    fun setPlaybackSpeed(speed: Float)
    fun beginTemporaryPlaybackSpeed(speed: Float): Boolean
    fun endTemporaryPlaybackSpeed()
    fun selectTrack(type: PlayerTrackType, groupIndex: Int, trackIndex: Int)
    fun clearTrackOverride(type: PlayerTrackType)
    fun disableTextTracks()
    fun retry()
    fun recover(positionMs: Long)
    fun pause()
    suspend fun stopForRemotePlayback() = stop()
    fun configureCast(request: CastMediaRequest, progressWriter: CastProgressWriter? = null) = Unit
    fun stopCasting() = Unit
    fun setAudioActive(active: Boolean) {
        player.volume = if (active) 1f else 0f
    }
    fun stop()
    fun release()
}

data class LivePlaybackRequest(
    val url: String,
    val profileId: Long,
    val channelId: String,
    val sourceType: LiveSourceType,
    val declaredMimeType: String? = null,
    val formatHint: LiveStreamFormat = LiveStreamFormat.UNKNOWN,
) {
    override fun toString(): String =
        "LivePlaybackRequest(profileId=$profileId, channelId=$channelId, sourceType=$sourceType, source=gizlendi)"
}
