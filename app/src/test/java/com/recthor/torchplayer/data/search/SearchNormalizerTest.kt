package com.recthor.torchplayer.data.search

import com.recthor.torchplayer.data.m3u.ChannelIdentity
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchNormalizerTest {
    @Test
    fun `Turkish letters and case normalize to canonical Latin search text`() {
        mapOf(
            "Şampiyon" to "sampiyon",
            "İSTANBUL" to "istanbul",
            "Gönül" to "gonul",
            "Çukur" to "cukur",
            "Üç Kız Kardeş" to "uc kiz kardes",
            "Dağ" to "dag",
            "  ŞAMPİYON   İstanbul  " to "sampiyon istanbul",
        ).forEach { (source, expected) ->
            assertEquals(expected, SearchNormalizer.normalize(source))
        }
    }

    @Test
    fun `M3U search names use the shared canonical normalizer`() {
        assertEquals("uc kiz kardes", ChannelIdentity.normalizedSearchName("Üç Kız Kardeş"))
    }

    @Test
    fun `combining marks are removed safely`() {
        assertEquals("dag", SearchNormalizer.normalize("Da\u0306g"))
    }
}
