package com.recthor.torchplayer.ui.platform

import android.content.res.Configuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceFormFactorTest {
    @Test
    fun `television ui mode is detected by the central form factor source`() {
        assertEquals(
            DeviceFormFactor.TELEVISION,
            DeviceFormFactorDetector.fromUiMode(
                Configuration.UI_MODE_NIGHT_YES or Configuration.UI_MODE_TYPE_TELEVISION,
            ),
        )
    }

    @Test
    fun `normal ui modes remain phone`() {
        assertEquals(DeviceFormFactor.PHONE, DeviceFormFactorDetector.fromUiMode(Configuration.UI_MODE_TYPE_NORMAL))
        assertEquals(DeviceFormFactor.PHONE, DeviceFormFactorDetector.fromUiMode(Configuration.UI_MODE_TYPE_UNDEFINED))
    }

    @Test
    fun `television never requests portrait or landscape player orientation`() {
        assertNull(playerOrientationRequest(DeviceFormFactor.TELEVISION, fullscreen = true))
        assertNull(playerOrientationRequest(DeviceFormFactor.TELEVISION, fullscreen = false))
        assertFalse(shouldSyncFullscreenFromDeviceOrientation(DeviceFormFactor.TELEVISION))
    }

    @Test
    fun `phone orientation behavior remains unchanged`() {
        assertEquals(
            PlayerOrientationRequest.SENSOR_LANDSCAPE,
            playerOrientationRequest(DeviceFormFactor.PHONE, fullscreen = true),
        )
        assertEquals(
            PlayerOrientationRequest.SENSOR_PORTRAIT,
            playerOrientationRequest(DeviceFormFactor.PHONE, fullscreen = false),
        )
        assertTrue(shouldSyncFullscreenFromDeviceOrientation(DeviceFormFactor.PHONE))
    }

    @Test
    fun `tv focus visual state is neutral on phone and visible when television focus is active`() {
        assertEquals(
            TvFocusVisualState(scale = 1f, borderWidthDp = 0, borderAlpha = 0f),
            tvFocusVisualState(DeviceFormFactor.PHONE, isFocused = true),
        )
        assertEquals(
            TvFocusVisualState(scale = 1.06f, borderWidthDp = 3, borderAlpha = 1f),
            tvFocusVisualState(DeviceFormFactor.TELEVISION, isFocused = true),
        )
    }

    @Test
    fun `television focus restores a visible stable item and phone never claims focus`() {
        val keys = listOf("movie-91", "movie-92")
        assertEquals(
            "movie-92",
            resolveTvFocusKey(DeviceFormFactor.TELEVISION, "movie-92", keys),
        )
        assertEquals(
            "movie-91",
            resolveTvFocusKey(DeviceFormFactor.TELEVISION, "missing", keys),
        )
        assertNull(resolveTvFocusKey(DeviceFormFactor.PHONE, "movie-92", keys))
    }
}
