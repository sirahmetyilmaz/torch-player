package com.recthor.torchplayer.data.search

import java.text.Normalizer
import java.util.Locale

object SearchNormalizer {
    fun normalize(value: String): String {
        val turkishMapped = buildString(value.length) {
            value.trim().forEach { character ->
                append(
                    when (character) {
                        'ç', 'Ç' -> 'c'
                        'ğ', 'Ğ' -> 'g'
                        'ı', 'I', 'i', 'İ' -> 'i'
                        'ö', 'Ö' -> 'o'
                        'ş', 'Ş' -> 's'
                        'ü', 'Ü' -> 'u'
                        else -> character
                    },
                )
            }
        }
        val decomposed = Normalizer.normalize(
            turkishMapped.lowercase(Locale.ROOT),
            Normalizer.Form.NFD,
        )
        return buildString(decomposed.length) {
            var whitespacePending = false
            decomposed.forEach { character ->
                when {
                    Character.getType(character) == Character.NON_SPACING_MARK.toInt() -> Unit
                    character.isWhitespace() -> whitespacePending = isNotEmpty()
                    else -> {
                        if (whitespacePending) append(' ')
                        append(character)
                        whitespacePending = false
                    }
                }
            }
        }
    }
}
