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
    OPEN_CHANNEL_LIST,
}

internal data class TvPlayerInputContext(
    val controlsVisible: Boolean,
    val menuOpen: Boolean,
    val seekAllowed: Boolean,
    /** Live playback: D-pad up/down zap channels and left opens the channel list. */
    val liveChannelNavigation: Boolean = false,
)

internal object TvRemoteActionMapper {
    fun map(
        keyCode: Int,
        action: Int,
        repeatCount: Int,
        context: TvPlayerInputContext,
    ): PlayerRemoteAction? {
        if (action != KeyEvent.ACTION_DOWN) return null
        // An open menu or channel list owns D-pad navigation and selection.
        if (context.menuOpen && keyCode in MENU_NAVIGATION_KEYS) return null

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

            KeyEvent.KEYCODE_DPAD_UP -> if (
                repeatCount == 0 && !context.controlsVisible && !context.menuOpen && context.liveChannelNavigation
            ) PlayerRemoteAction.NEXT_CHANNEL else null

            KeyEvent.KEYCODE_DPAD_DOWN -> if (
                repeatCount == 0 && !context.controlsVisible && !context.menuOpen && context.liveChannelNavigation
            ) PlayerRemoteAction.PREVIOUS_CHANNEL else null

            KeyEvent.KEYCODE_DPAD_LEFT -> when {
                context.controlsVisible -> null
                context.seekAllowed && shouldHandleSeekRepeat(repeatCount) -> PlayerRemoteAction.SEEK_BACK
                // Timeshift-capable live streams keep left for seeking; others get the list.
                !context.seekAllowed && repeatCount == 0 && !context.menuOpen && context.liveChannelNavigation ->
                    PlayerRemoteAction.OPEN_CHANNEL_LIST
                else -> null
            }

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
            KeyEvent.KEYCODE_GUIDE -> if (repeatCount == 0 && !context.menuOpen && context.liveChannelNavigation) {
                PlayerRemoteAction.OPEN_CHANNEL_LIST
            } else null
            else -> null
        }
    }

    private fun shouldHandleSeekRepeat(repeatCount: Int): Boolean = repeatCount == 0 || repeatCount % 4 == 0

    private val MENU_NAVIGATION_KEYS = setOf(
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER,
        KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER,
    )
}

internal fun tvControlAutoHideDelayMs(isTelevision: Boolean): Long =
    if (isTelevision) 5_000L else 3_000L

