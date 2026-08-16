package com.iptvplayerrec.feature.source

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
}
