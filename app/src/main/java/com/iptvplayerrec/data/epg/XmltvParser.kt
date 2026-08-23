package com.iptvplayerrec.data.epg

import android.util.Xml
import com.iptvplayerrec.data.local.EpgProgramEntity
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import org.xmlpull.v1.XmlPullParser

class XmltvParser {
    suspend fun parse(input: InputStream, profileId: Long, onProgram: suspend (EpgProgramEntity) -> Unit) {
        val parser = Xml.newPullParser().apply { setInput(input, null) }
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "programme") {
                val programme = parseProgramme(parser, profileId)
                if (programme != null) onProgram(programme)
            }
        }
    }

    private fun parseProgramme(parser: XmlPullParser, profileId: Long): EpgProgramEntity? = runCatching {
        val channel = parser.getAttributeValue(null, "channel")?.trim().orEmpty()
        val start = parseTime(parser.getAttributeValue(null, "start"))
        val end = parseTime(parser.getAttributeValue(null, "stop"))
        var title: String? = null; var subtitle: String? = null; var desc: String? = null; var category: String? = null; var episode: String? = null
        while (!(parser.eventType == XmlPullParser.END_TAG && parser.name == "programme")) {
            if (parser.next() == XmlPullParser.START_TAG) when (parser.name) {
                "title" -> title = parser.nextText().trim().takeIf(String::isNotEmpty)
                "sub-title" -> subtitle = parser.nextText().trim().takeIf(String::isNotEmpty)
                "desc" -> desc = parser.nextText().trim().takeIf(String::isNotEmpty)
                "category" -> category = parser.nextText().trim().takeIf(String::isNotEmpty)
                "episode-num" -> episode = parser.nextText().trim().takeIf(String::isNotEmpty)
            }
        }
        if (channel.isBlank() || title == null || start == null || end == null || end <= start) null
        else EpgProgramEntity(profileId, channel, start, end, title, subtitle, desc, category, episode)
    }.getOrNull()

    private fun parseTime(value: String?): Long? = runCatching {
        val normalized = value?.trim()?.replace(Regex("\\s+"), " ")
            ?.replace(Regex(" Z$"), " +0000") ?: return null
        SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US).apply { isLenient = false }.parse(normalized)?.time
    }.getOrNull()
}
