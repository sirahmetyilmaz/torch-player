package com.iptvplayerrec.playback

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class Media3PlayerController(context: Context) : PlayerController {
    private val mutableSnapshot = MutableStateFlow(PlaybackSnapshot())
    override val snapshot: StateFlow<PlaybackSnapshot> = mutableSnapshot.asStateFlow()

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
            mutableSnapshot.update { it.copy(status = status, isPlaying = exoPlayer.isPlaying) }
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

        override fun onPlayerError(error: PlaybackException) {
            mutableSnapshot.value = PlaybackSnapshot(
                status = PlaybackStatus.FAILED,
                error = PlaybackErrorClassifier.classify(error),
            )
        }
    }

    private val exoPlayer: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
        .build()
        .also { it.addListener(listener) }

    override val player: Player get() = exoPlayer

    override fun play(url: String) {
        mutableSnapshot.value = PlaybackSnapshot(status = PlaybackStatus.BUFFERING)
        exoPlayer.setMediaItem(MediaItem.fromUri(url))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    override fun togglePlayPause() {
        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
    }

    override fun pause() = exoPlayer.pause()

    override fun stop() {
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        mutableSnapshot.value = PlaybackSnapshot()
    }

    override fun release() {
        exoPlayer.removeListener(listener)
        exoPlayer.release()
    }

    private companion object {
        const val USER_AGENT = "IPTVPlayerRec/0.1 Media3"
        const val NETWORK_TIMEOUT_MS = 15_000
    }
}
