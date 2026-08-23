package com.iptvplayerrec.feature.player

import android.view.KeyEvent

internal enum class PlayerRemoteAction {
    SHOW_CONTROLS,
    CLOSE_MENU,
    HIDE_CONTROLS,
    EXIT_PLAYER,
    SEEK_BACK,
    SEEK_FORWARD,
    PLAY_PAUSE,
    PLAY,
    PAUSE,
    NEXT_CHANNEL,
    PREVIOUS_CHANNEL,
}

internal data class TvPlayerInputContext(
    val controlsVisible: Boolean,
    val menuOpen: Boolean,
    val seekAllowed: Boolean,
)

internal object TvRemoteActionMapper {
    fun map(
        keyCode: Int,
        action: Int,
        repeatCount: Int,
        context: TvPlayerInputContext,
    ): PlayerRemoteAction? {
        if (action != KeyEvent.ACTION_DOWN) return null

        return when (keyCode) {
            KeyEvent.KEYCODE_BACK -> if (repeatCount == 0) {
                when {
                    context.menuOpen -> PlayerRemoteAction.CLOSE_MENU
                    context.controlsVisible -> PlayerRemoteAction.HIDE_CONTROLS
                    else -> PlayerRemoteAction.EXIT_PLAYER
                }
            } else null

            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            -> if (repeatCount == 0 && !context.controlsVisible) PlayerRemoteAction.SHOW_CONTROLS else null

            KeyEvent.KEYCODE_DPAD_LEFT -> if (
                !context.controlsVisible && context.seekAllowed && shouldHandleSeekRepeat(repeatCount)
            ) PlayerRemoteAction.SEEK_BACK else null

            KeyEvent.KEYCODE_DPAD_RIGHT -> if (
                !context.controlsVisible && context.seekAllowed && shouldHandleSeekRepeat(repeatCount)
            ) PlayerRemoteAction.SEEK_FORWARD else null

            KeyEvent.KEYCODE_MEDIA_REWIND -> if (
                context.seekAllowed && shouldHandleSeekRepeat(repeatCount)
            ) PlayerRemoteAction.SEEK_BACK else null

            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> if (
                context.seekAllowed && shouldHandleSeekRepeat(repeatCount)
            ) PlayerRemoteAction.SEEK_FORWARD else null

            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (repeatCount == 0) PlayerRemoteAction.PLAY_PAUSE else null
            KeyEvent.KEYCODE_MEDIA_PLAY -> if (repeatCount == 0) PlayerRemoteAction.PLAY else null
            KeyEvent.KEYCODE_MEDIA_PAUSE -> if (repeatCount == 0) PlayerRemoteAction.PAUSE else null
            KeyEvent.KEYCODE_CHANNEL_UP -> if (repeatCount == 0) PlayerRemoteAction.NEXT_CHANNEL else null
            KeyEvent.KEYCODE_CHANNEL_DOWN -> if (repeatCount == 0) PlayerRemoteAction.PREVIOUS_CHANNEL else null
            else -> null
        }
    }

    private fun shouldHandleSeekRepeat(repeatCount: Int): Boolean = repeatCount == 0 || repeatCount % 4 == 0
}

internal fun tvControlAutoHideDelayMs(isTelevision: Boolean): Long =
    if (isTelevision) 5_000L else 3_000L

