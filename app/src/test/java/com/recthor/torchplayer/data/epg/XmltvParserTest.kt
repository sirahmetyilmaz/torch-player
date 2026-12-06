package com.recthor.torchplayer.data.epg

import java.io.ByteArrayInputStream
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class XmltvParserTest {
    @Test
    fun `streaming parser reads programme fields and timezone offset`() = runBlocking {
        val parsed = mutableListOf<com.recthor.torchplayer.data.local.EpgProgramEntity>()
        XmltvParser().parse(xml(validXml()), profileId = 7, parsed::add)

        assertEquals(2, parsed.size)
        val current = parsed.first()
        assertEquals(7, current.profileId)
        assertEquals("trt-1", current.channelId)
        assertEquals("Ana Haber", current.title)
        assertEquals("Akşam", current.subtitle)
        assertEquals("Günün gelişmeleri", current.description)
        assertEquals("Haber", current.category)
        assertEquals("S01E02", current.episodeNum)
        assertEquals(epoch("20260816210000 +0300"), current.startTime)
        assertEquals(epoch("20260816215500 +0300"), current.endTime)
        assertNull(parsed.last().subtitle)
    }

    @Test
    fun `malformed programme is skipped without losing valid programme`() = runBlocking {
        val parsed = mutableListOf<com.recthor.torchplayer.data.local.EpgProgramEntity>()
        val source = """
            <tv>
              <programme channel="bad" start="bozuk" stop="20260816215500 +0300"><title>Bozuk</title></programme>
              <programme channel="bad" start="20260816220000 +0300" stop="20260816210000 +0300"><title>Ters</title></programme>
              <programme channel="good" start="20260816220000 +0300" stop="20260816223000 +0300"><title>Geçerli</title></programme>
            </tv>
        """.trimIndent()
        XmltvParser().parse(xml(source), profileId = 1, parsed::add)
        assertEquals(listOf("Geçerli"), parsed.map { it.title })
    }

    @Test
    fun `time formats seen in the wild are all understood`() {
        val parser = XmltvParser()
        val expected = epoch("20260816210000 +0300")
        assertEquals(expected, parser.parseTime("20260816210000 +0300"))
        assertEquals(expected, parser.parseTime("20260816210000+0300"))
        assertEquals(expected, parser.parseTime("20260816210000 +03:00"))
        assertEquals(expected, parser.parseTime("202608161800 Z"))
        assertEquals(expected, parser.parseTime("20260816180000"))
        assertNull(parser.parseTime("bozuk"))
    }

    @Test
    fun `gzipped XMLTV is unpacked transparently`() = runBlocking {
        val packed = java.io.ByteArrayOutputStream().also { out ->
            java.util.zip.GZIPOutputStream(out).use { it.write(validXml().toByteArray()) }
        }.toByteArray()
        val parsed = mutableListOf<com.recthor.torchplayer.data.local.EpgProgramEntity>()
        XmltvParser().parse(ByteArrayInputStream(packed).maybeGunzip(), profileId = 1, parsed::add)
        assertEquals(2, parsed.size)
    }

    private fun xml(value: String) = ByteArrayInputStream(value.toByteArray())
    private fun epoch(value: String): Long =
        OffsetDateTime.parse(value, DateTimeFormatter.ofPattern("yyyyMMddHHmmss XX")).toInstant().toEpochMilli()

    private fun validXml() = """
        <tv>
          <channel id="trt-1"><display-name>TRT 1</display-name></channel>
          <programme channel="trt-1" start="20260816210000 +0300" stop="20260816215500 +0300">
            <title>Ana Haber</title><sub-title>Akşam</sub-title><desc>Günün gelişmeleri</desc>
            <category>Haber</category><episode-num>S01E02</episode-num>
          </programme>
          <programme channel="trt-1" start="20260816215500 +0300" stop="20260816223000 +0300"><title>Sıradaki</title></programme>
        </tv>
    """.trimIndent()
}
