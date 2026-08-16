package com.iptvplayerrec.playback

import androidx.media3.common.Player
import kotlinx.coroutines.flow.StateFlow

interface PlayerController {
    val player: Player
    val snapshot: StateFlow<PlaybackSnapshot>

    fun play(url: String)
    fun togglePlayPause()
    fun seekTo(positionMs: Long)
    fun seekBy(deltaMs: Long)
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
    fun stop()
    fun release()
}
