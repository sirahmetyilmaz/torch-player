package com.iptvplayerrec.playback

import androidx.media3.common.Player
import kotlinx.coroutines.flow.StateFlow

interface PlayerController {
    val player: Player
    val snapshot: StateFlow<PlaybackSnapshot>

    fun play(url: String)
    fun togglePlayPause()
    fun pause()
    fun stop()
    fun release()
}
