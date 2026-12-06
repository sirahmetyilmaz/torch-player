package com.recthor.torchplayer.core.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretRedactorTest {
    @Test
    fun removesFullStreamUrlAndCredentials() {
        val redacted = SecretRedactor.redact(
            "İstek başarısız: http://demo:secret@example.com/live/42.ts?token=abc123&username=demo",
        )

        assertFalse(redacted.contains("secret"))
        assertFalse(redacted.contains("abc123"))
        assertFalse(redacted.contains("example.com"))
        assertFalse(redacted.contains("username=demo"))
        assertTrue(redacted.contains("yayın adresi gizlendi"))
    }

    @Test
    fun removesStandaloneSecretsAndAuthorizationHeaders() {
        val redacted = SecretRedactor.redact(
            "password=hunter2 token:abc Authorization: Bearer eyJhbGciOiJIUzI1NiJ9",
        )

        assertFalse(redacted.contains("hunter2"))
        assertFalse(redacted.contains("token:abc"))
        assertFalse(redacted.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertTrue(redacted.contains("[gizlendi]"))
    }

    @Test
    fun removesArbitraryQueryValues() {
        val redacted = SecretRedactor.redact("İstek ?custom_secret=42&profile=private için başarısız")

        assertFalse(redacted.contains("custom_secret=42"))
        assertFalse(redacted.contains("profile=private"))
    }

    @Test
    fun removesXtreamPlayerApiCredentials() {
        val redacted = SecretRedactor.redact(
            "http://provider.example/player_api.php?username=sentetik-kullanici&password=sentetik-sifre&action=get_live_streams",
        )

        assertFalse(redacted.contains("sentetik-kullanici"))
        assertFalse(redacted.contains("sentetik-sifre"))
        assertFalse(redacted.contains("provider.example"))
    }
}
