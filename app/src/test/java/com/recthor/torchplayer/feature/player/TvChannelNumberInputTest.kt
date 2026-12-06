package com.recthor.torchplayer.feature.player

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TvChannelNumberInputTest {
    private val live = TvPlayerInputContext(
        controlsVisible = false,
        menuOpen = false,
        seekAllowed = false,
        liveChannelNavigation = true,
    )

    @Test
    fun `number keys become digits only on live playback without a menu`() {
        assertEquals(7, TvRemoteActionMapper.channelDigit(KeyEvent.KEYCODE_7, KeyEvent.ACTION_DOWN, 0, live))
        assertEquals(3, TvRemoteActionMapper.channelDigit(KeyEvent.KEYCODE_NUMPAD_3, KeyEvent.ACTION_DOWN, 0, live))
        assertNull(TvRemoteActionMapper.channelDigit(KeyEvent.KEYCODE_7, KeyEvent.ACTION_UP, 0, live))
        assertNull(TvRemoteActionMapper.channelDigit(KeyEvent.KEYCODE_7, KeyEvent.ACTION_DOWN, 1, live))
        assertNull(TvRemoteActionMapper.channelDigit(KeyEvent.KEYCODE_7, KeyEvent.ACTION_DOWN, 0, live.copy(menuOpen = true)))
        assertNull(
            TvRemoteActionMapper.channelDigit(KeyEvent.KEYCODE_7, KeyEvent.ACTION_DOWN, 0, live.copy(liveChannelNavigation = false)),
        )
        assertNull(TvRemoteActionMapper.channelDigit(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.ACTION_DOWN, 0, live))
    }

    @Test
    fun `typed digits drop leading zeros and keep the last four`() {
        assertEquals("", appendChannelDigit("", 0))
        assertEquals("1", appendChannelDigit("", 1))
        assertEquals("12", appendChannelDigit("1", 2))
        assertEquals("2345", appendChannelDigit("1234", 5))
    }

    @Test
    fun `last channel key goes back to the previous channel on live only`() {
        assertEquals(
            PlayerRemoteAction.LAST_CHANNEL,
            TvRemoteActionMapper.map(KeyEvent.KEYCODE_LAST_CHANNEL, KeyEvent.ACTION_DOWN, 0, live),
        )
        assertEquals(
            PlayerRemoteAction.LAST_CHANNEL,
            TvRemoteActionMapper.map(KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.ACTION_DOWN, 0, live),
        )
        assertNull(
            TvRemoteActionMapper.map(KeyEvent.KEYCODE_LAST_CHANNEL, KeyEvent.ACTION_DOWN, 0, live.copy(liveChannelNavigation = false)),
        )
    }
}
