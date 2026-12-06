package com.recthor.torchplayer.data.m3u

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

class M3uStreamParser {
    suspend fun parse(
        input: InputStream,
        onChannel: suspend (M3uChannelDraft) -> Unit,
    ): M3uParseResult {
        var pending: ExtInf? = null
        var count = 0
        var malformed = 0
        var discardNextPayload = false
        var xmltvUrl: String? = null

        BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).use { reader ->
            var firstLine = true
            while (true) {
                var line = reader.readLine() ?: break
                if (firstLine) {
                    line = line.removePrefix("\uFEFF")
                    firstLine = false
                }
                line = line.trim()
                when {
                    line.startsWith("#EXTM3U", ignoreCase = true) -> {
                        Regex("(?:url-tvg|x-tvg-url)\\s*=\\s*\\\"([^\\\"]+)\\\"", RegexOption.IGNORE_CASE)
                            .find(line)?.groupValues?.getOrNull(1)?.trim()?.takeIf(String::isNotEmpty)?.let { xmltvUrl = it }
                    }
                    line.startsWith("#EXTINF:", ignoreCase = true) -> {
                        pending = parseExtInf(line)
                        if (pending == null) {
                            malformed++
                            discardNextPayload = true
                        }
                    }

                    line.isBlank() || line.startsWith('#') -> Unit

                    discardNextPayload -> discardNextPayload = false

                    pending != null -> {
                        val metadata = requireNotNull(pending)
                        pending = null
                        val name = metadata.displayName.trim()
                        if (name.isBlank() || !isSupportedStreamUrl(line)) {
                            malformed++
                            continue
                        }
                        onChannel(
                            M3uChannelDraft(
                                name = name,
                                streamUrl = line,
                                groupName = metadata.attributes.value("group-title"),
                                logoUrl = metadata.attributes.value("tvg-logo"),
                                tvgId = metadata.attributes.value("tvg-id"),
                                tvgName = metadata.attributes.value("tvg-name"),
                                channelNumber = metadata.attributes.firstValue(
                                    "tvg-chno",
                                    "channel-number",
                                    "ch-number",
                                ),
                                catchupType = metadata.attributes.value("catchup"),
                                catchupSource = metadata.attributes.value("catchup-source"),
                                catchupDays = metadata.attributes.firstValue(
                                    "catchup-days",
                                    "timeshift",
                                )?.toIntOrNull(),
                                contentTypeHint = metadata.attributes.firstValue(
                                    "content-type",
                                    "media-type",
                                    "stream-type",
                                    "type",
                                ),
                            ),
                        )
                        count++
                    }

                    else -> malformed++
                }
            }
        }
        if (pending != null) malformed++
        return M3uParseResult(count, malformed, xmltvUrl)
    }

    private fun parseExtInf(line: String): ExtInf? {
        val payload = line.substringAfter(':', missingDelimiterValue = "")
        if (payload.isBlank()) return null
        val comma = findUnquotedComma(payload)
        if (comma < 0) return null
        val displayName = payload.substring(comma + 1).trim()
        val attributePart = payload.substring(0, comma)
        val attributes = parseAttributes(attributePart)
        val resolvedName = displayName.ifBlank { attributes.value("tvg-name").orEmpty() }
        if (resolvedName.isBlank()) return null
        return ExtInf(resolvedName, attributes)
    }

    private fun findUnquotedComma(value: String): Int {
        var quoted = false
        for (index in value.indices) {
            when (value[index]) {
                '"' -> quoted = !quoted
                ',' -> if (!quoted) return index
            }
        }
        return -1
    }

    private fun parseAttributes(value: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        var index = 0
        while (index < value.length) {
            while (index < value.length && value[index].isWhitespace()) index++
            val nameStart = index
            while (index < value.length && (value[index].isLetterOrDigit() || value[index] in "-_")) index++
            if (nameStart == index || index >= value.length || value[index] != '=') {
                while (index < value.length && !value[index].isWhitespace()) index++
                continue
            }
            val name = value.substring(nameStart, index).lowercase()
            index++
            val parsed = if (index < value.length && value[index] == '"') {
                index++
                val start = index
                while (index < value.length && value[index] != '"') index++
                value.substring(start, index).also { if (index < value.length) index++ }
            } else {
                val start = index
                while (index < value.length && !value[index].isWhitespace()) index++
                value.substring(start, index)
            }
            parsed.trim().takeIf(String::isNotEmpty)?.let { result[name] = it }
        }
        return result
    }

    private fun isSupportedStreamUrl(value: String): Boolean {
        val scheme = value.substringBefore(':', missingDelimiterValue = "").lowercase()
        return if (scheme.isBlank()) {
            value.isNotBlank() && !value.any(Char::isWhitespace)
        } else {
            scheme in SUPPORTED_SCHEMES
        }
    }

    private data class ExtInf(
        val displayName: String,
        val attributes: Map<String, String>,
    )

    private companion object {
        val SUPPORTED_SCHEMES = setOf("http", "https", "rtsp", "udp", "rtp")
    }
}

private fun Map<String, String>.value(name: String): String? =
    get(name)?.trim()?.takeIf(String::isNotEmpty)

private fun Map<String, String>.firstValue(vararg names: String): String? =
    names.firstNotNullOfOrNull(::value)
