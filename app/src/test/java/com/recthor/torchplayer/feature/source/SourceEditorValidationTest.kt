package com.recthor.torchplayer.feature.source

import androidx.compose.foundation.gestures.BringIntoViewSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceEditorValidationTest {
    @Test
    fun `new Xtream source validates required fields before network`() {
        assertEquals(XtreamFormError.NAME_REQUIRED, validateXtreamForm(SourceEditorState(), false))
        assertEquals(
            XtreamFormError.SERVER_REQUIRED,
            validateXtreamForm(SourceEditorState(name = "Ev IPTV"), false),
        )
        assertEquals(
            XtreamFormError.USERNAME_REQUIRED,
            validateXtreamForm(SourceEditorState(name = "Ev IPTV", serverUrl = "http://example.test"), false),
        )
        assertEquals(
            XtreamFormError.PASSWORD_REQUIRED,
            validateXtreamForm(
                SourceEditorState(name = "Ev IPTV", serverUrl = "http://example.test", username = "user"),
                false,
            ),
        )
        assertNull(
            validateXtreamForm(
                SourceEditorState(
                    name = "Ev IPTV",
                    serverUrl = "http://example.test",
                    username = "user",
                    password = "pass",
                ),
                false,
            ),
        )
    }

    @Test
    fun `editing Xtream source may keep existing credentials`() {
        assertNull(
            validateXtreamForm(
                SourceEditorState(name = "Ev IPTV", serverUrl = "http://example.test"),
                true,
            ),
        )
    }

    @Test
    fun `password visibility toggles without changing password value`() {
        assertTrue(toggledPasswordVisibility(false))
        assertFalse(toggledPasswordVisibility(true))
    }

    @Test
    fun `password draft stays outside root state until submit`() {
        val rootState = SourceEditorState(sourceType = com.recthor.torchplayer.data.local.SourceType.XTREAM)
        assertEquals("", rootState.password)
        assertEquals("secret", prepareSourceSubmit(rootState, "secret").password)
        assertEquals("", rootState.password)
    }

    @Test
    fun `password relocation allows initial focus then blocks value change scroll`() {
        var locked = false
        val delegate = object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 32f
        }
        val spec = PasswordBringIntoViewSpec(delegate) { locked }

        assertEquals(32f, spec.calculateScrollDistance(10f, 20f, 100f))
        locked = true
        assertEquals(0f, spec.calculateScrollDistance(10f, 20f, 100f))
        locked = false
        assertEquals(32f, spec.calculateScrollDistance(10f, 20f, 100f))
    }
}
