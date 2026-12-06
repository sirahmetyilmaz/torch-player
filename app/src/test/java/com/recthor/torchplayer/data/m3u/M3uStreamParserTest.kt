package com.recthor.torchplayer.data.m3u

import java.io.ByteArrayInputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class M3uStreamParserTest {
    private val parser = M3uStreamParser()

    @Test
    fun `BOM, quoted comma and common attributes are parsed`() = runBlocking {
        val input = """
            \uFEFF#EXTM3U
            #EXTINF:-1 tvg-id="trt-1" tvg-name="TRT 1" group-title="Ulusal, HD" tvg-logo="https://logo.example/trt.png" tvg-chno="1" catchup="append" catchup-days="7",TRT 1 HD
            http://stream.example/live/1.ts?token=secret
        """.trimIndent().replace("\\uFEFF", "\uFEFF")
        val channels = mutableListOf<M3uChannelDraft>()

        val result = parser.parse(ByteArrayInputStream(input.toByteArray()), channels::add)

        assertEquals(1, result.channelCount)
        assertEquals(0, result.malformedEntryCount)
        assertEquals("TRT 1 HD", channels.single().name)
        assertEquals("Ulusal, HD", channels.single().groupName)
        assertEquals("append", channels.single().catchupType)
        assertEquals(7, channels.single().catchupDays)
    }

    @Test
    fun `malformed entries are skipped without losing following channels`() = runBlocking {
        val input = """
            #EXTM3U
            #EXTINF:bozuk
            geçersiz-adres
            #EXTINF:-1 group-title="Haber",Geçerli Kanal
            https://stream.example/valid.ts
            #EXTINF:-1,Adresi Eksik Kanal
        """.trimIndent()
        val channels = mutableListOf<M3uChannelDraft>()

        val result = parser.parse(ByteArrayInputStream(input.toByteArray()), channels::add)

        assertEquals(1, result.channelCount)
        assertEquals(2, result.malformedEntryCount)
        assertEquals("Geçerli Kanal", channels.single().name)
        assertNull(channels.single().tvgId)
    }

    @Test
    fun `stable identity ignores credential and stream URL changes when tvg id exists`() {
        val first = M3uChannelDraft("Kanal", "http://host/eski/parola/1.ts?token=a", tvgId = "Provider-42")
        val refreshed = M3uChannelDraft("Yeni Kanal Adı", "https://other/yeni/parola/9.ts?token=b", tvgId = "provider-42")
        val other = refreshed.copy(tvgId = "provider-43")

        assertEquals(ChannelIdentity.providerKey(first), ChannelIdentity.providerKey(refreshed))
        assertNotEquals(ChannelIdentity.providerKey(first), ChannelIdentity.providerKey(other))
    }

    @Test
    fun `large playlists are consumed through callback`() = runBlocking {
        val expected = 50_000
        var count = 0
        val result = parser.parse(
            ByteArrayInputStream(SyntheticM3uFactory.create(expected).toByteArray()),
        ) { count++ }

        assertEquals(expected, count)
        assertEquals(expected, result.channelCount)
    }

    @Test
    fun `relative stream paths are accepted for repository resolution`() = runBlocking {
        val channels = mutableListOf<M3uChannelDraft>()
        val result = parser.parse(
            ByteArrayInputStream("#EXTM3U\n#EXTINF:-1,Yerel\nstreams/1.ts\n".toByteArray()),
            channels::add,
        )

        assertEquals(1, result.channelCount)
        assertEquals("streams/1.ts", channels.single().streamUrl)
    }
}
