package com.recthor.torchplayer.data.m3u

import com.recthor.torchplayer.data.search.SearchNormalizer
import java.net.URI
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

object ChannelIdentity {
    private val turkishLocale = Locale.forLanguageTag("tr-TR")
    private val digest = object : ThreadLocal<MessageDigest>() {
        override fun initialValue(): MessageDigest = MessageDigest.getInstance("SHA-256")
    }
    private val hexDigits = "0123456789abcdef".toCharArray()

    fun providerKey(channel: M3uChannelDraft, resolvedStreamUrl: String = channel.streamUrl): String {
        val canonical = when {
            !channel.tvgId.isNullOrBlank() -> "tvg-id|" + normalize(channel.tvgId)
            !channel.tvgName.isNullOrBlank() -> buildString {
                append("metadata|")
                append(normalize(channel.tvgName))
                append('|')
                append(normalize(channel.groupName))
                append('|')
                append(normalize(channel.channelNumber))
            }
            else -> buildString {
                append("fallback|")
                append(normalize(channel.name))
                append('|')
                append(normalize(channel.groupName))
                append('|')
                append(normalize(channel.channelNumber))
                append('|')
                append(safeUrlShape(resolvedStreamUrl))
            }
        }
        val bytes = requireNotNull(digest.get()).digest(canonical.toByteArray(Charsets.UTF_8))
        val result = CharArray(bytes.size * 2)
        bytes.forEachIndexed { index, byte ->
            val value = byte.toInt() and 0xff
            result[index * 2] = hexDigits[value ushr 4]
            result[index * 2 + 1] = hexDigits[value and 0x0f]
        }
        return result.concatToString()
    }

    fun normalizedSearchName(value: String): String = SearchNormalizer.normalize(value)

    private fun normalize(value: String?): String {
        val normalized = Normalizer.normalize(value.orEmpty().trim(), Normalizer.Form.NFKC)
            .lowercase(turkishLocale)
        if (normalized.none(Char::isWhitespace)) return normalized
        return buildString(normalized.length) {
            var whitespacePending = false
            for (character in normalized) {
                if (character.isWhitespace()) {
                    whitespacePending = isNotEmpty()
                } else {
                    if (whitespacePending) append(' ')
                    append(character)
                    whitespacePending = false
                }
            }
        }
    }

    private fun safeUrlShape(value: String): String = runCatching {
        val uri = URI(value)
        val path = uri.path.orEmpty().trimEnd('/')
        buildString {
            append(uri.scheme.orEmpty().lowercase(Locale.ROOT))
            append('|')
            append(uri.host.orEmpty().lowercase(Locale.ROOT))
            append('|')
            if (uri.port >= 0) append(uri.port)
            append('|')
            append(path.substringAfterLast('/', ""))
        }
    }.getOrDefault("")
}
