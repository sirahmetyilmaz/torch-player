package com.recthor.torchplayer.feature.player

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TvPlayerRemoteInputTest {
    @Test
    fun `center shows a hidden overlay but leaves visible focused controls alone`() {
        assertEquals(PlayerRemoteAction.SHOW_CONTROLS, map(KeyEvent.KEYCODE_DPAD_CENTER, visible = false))
        assertNull(map(KeyEvent.KEYCODE_DPAD_CENTER, visible = true))
    }

    @Test
    fun `back follows menu overlay and exit priority`() {
        assertEquals(PlayerRemoteAction.CLOSE_MENU, map(KeyEvent.KEYCODE_BACK, visible = true, menu = true))
        assertEquals(PlayerRemoteAction.HIDE_CONTROLS, map(KeyEvent.KEYCODE_BACK, visible = true))
        assertEquals(PlayerRemoteAction.EXIT_PLAYER, map(KeyEvent.KEYCODE_BACK, visible = false))
    }

    @Test
    fun `dpad seek works only while overlay is hidden and content is seekable`() {
        assertEquals(PlayerRemoteAction.SEEK_BACK, map(KeyEvent.KEYCODE_DPAD_LEFT, visible = false, seek = true))
        assertEquals(PlayerRemoteAction.SEEK_FORWARD, map(KeyEvent.KEYCODE_DPAD_RIGHT, visible = false, seek = true))
        assertNull(map(KeyEvent.KEYCODE_DPAD_LEFT, visible = true, seek = true))
        assertNull(map(KeyEvent.KEYCODE_DPAD_RIGHT, visible = false, seek = false))
    }

    @Test
    fun `media and channel keys map to semantic actions`() {
        assertEquals(PlayerRemoteAction.SEEK_BACK, map(KeyEvent.KEYCODE_MEDIA_REWIND, seek = true))
        assertEquals(PlayerRemoteAction.SEEK_FORWARD, map(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, seek = true))
        assertEquals(PlayerRemoteAction.PLAY_PAUSE, map(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertEquals(PlayerRemoteAction.PLAY, map(KeyEvent.KEYCODE_MEDIA_PLAY))
        assertEquals(PlayerRemoteAction.PAUSE, map(KeyEvent.KEYCODE_MEDIA_PAUSE))
        assertEquals(PlayerRemoteAction.NEXT_CHANNEL, map(KeyEvent.KEYCODE_CHANNEL_UP))
        assertEquals(PlayerRemoteAction.PREVIOUS_CHANNEL, map(KeyEvent.KEYCODE_CHANNEL_DOWN))
    }

    @Test
    fun `repeat filtering prevents duplicate center zap and excessive seeks`() {
        assertNull(map(KeyEvent.KEYCODE_DPAD_CENTER, repeat = 1))
        assertNull(map(KeyEvent.KEYCODE_CHANNEL_UP, repeat = 1))
        assertNull(map(KeyEvent.KEYCODE_DPAD_RIGHT, visible = false, seek = true, repeat = 1))
        assertEquals(
            PlayerRemoteAction.SEEK_FORWARD,
            map(KeyEvent.KEYCODE_DPAD_RIGHT, visible = false, seek = true, repeat = 4),
        )
    }

    @Test
    fun `key up and unknown keys remain available to the system`() {
        assertNull(
            TvRemoteActionMapper.map(
                keyCode = KeyEvent.KEYCODE_DPAD_LEFT,
                action = KeyEvent.ACTION_UP,
                repeatCount = 0,
                context = TvPlayerInputContext(false, false, true),
            ),
        )
        assertNull(map(KeyEvent.KEYCODE_VOLUME_UP))
    }

    @Test
    fun `live dpad up and down zap channels only while overlay is hidden`() {
        assertEquals(PlayerRemoteAction.NEXT_CHANNEL, map(KeyEvent.KEYCODE_DPAD_UP, visible = false, live = true))
        assertEquals(PlayerRemoteAction.PREVIOUS_CHANNEL, map(KeyEvent.KEYCODE_DPAD_DOWN, visible = false, live = true))
        assertNull(map(KeyEvent.KEYCODE_DPAD_UP, visible = true, live = true))
        assertNull(map(KeyEvent.KEYCODE_DPAD_UP, visible = false, live = false))
        assertNull(map(KeyEvent.KEYCODE_DPAD_DOWN, visible = false, live = true, repeat = 1))
    }

    @Test
    fun `failed live playback still zaps with the error dialog visible`() {
        assertEquals(
            PlayerRemoteAction.NEXT_CHANNEL,
            TvRemoteActionMapper.map(
                keyCode = KeyEvent.KEYCODE_DPAD_UP,
                action = KeyEvent.ACTION_DOWN,
                repeatCount = 0,
                context = TvPlayerInputContext(
                    controlsVisible = true,
                    menuOpen = false,
                    seekAllowed = false,
                    liveChannelNavigation = true,
                    playbackFailed = true,
                ),
            ),
        )
    }

    @Test
    fun `live left opens channel list unless timeshift seeking owns it`() {
        assertEquals(PlayerRemoteAction.OPEN_CHANNEL_LIST, map(KeyEvent.KEYCODE_DPAD_LEFT, visible = false, live = true))
        assertEquals(
            PlayerRemoteAction.SEEK_BACK,
            map(KeyEvent.KEYCODE_DPAD_LEFT, visible = false, seek = true, live = true),
        )
        assertEquals(PlayerRemoteAction.OPEN_CHANNEL_LIST, map(KeyEvent.KEYCODE_GUIDE, seek = true, live = true))
        assertNull(map(KeyEvent.KEYCODE_DPAD_LEFT, visible = false, live = false))
    }

    @Test
    fun `open menu or channel list keeps dpad and center for its own navigation`() {
        assertNull(map(KeyEvent.KEYCODE_DPAD_CENTER, visible = false, menu = true, live = true))
        assertNull(map(KeyEvent.KEYCODE_DPAD_UP, visible = false, menu = true, live = true))
        assertNull(map(KeyEvent.KEYCODE_DPAD_LEFT, visible = false, menu = true, seek = true, live = true))
        assertEquals(PlayerRemoteAction.CLOSE_MENU, map(KeyEvent.KEYCODE_BACK, visible = false, menu = true))
    }

    @Test
    fun `television auto hide is extended without changing phone timeout`() {
        assertEquals(3_000L, tvControlAutoHideDelayMs(isTelevision = false))
        assertEquals(5_000L, tvControlAutoHideDelayMs(isTelevision = true))
    }

    private fun map(
        keyCode: Int,
        visible: Boolean = true,
        menu: Boolean = false,
        seek: Boolean = false,
        repeat: Int = 0,
        live: Boolean = false,
    ): PlayerRemoteAction? = TvRemoteActionMapper.map(
        keyCode = keyCode,
        action = KeyEvent.ACTION_DOWN,
        repeatCount = repeat,
        context = TvPlayerInputContext(visible, menu, seek, liveChannelNavigation = live),
    )
}

