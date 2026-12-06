package com.recthor.torchplayer.data.filter

import java.text.Normalizer
import java.util.Locale

/**
 * Recognises adult (+18 / erotic) categories by name. Providers rarely flag adult
 * content explicitly, but they almost always group it under categories such as
 * "XXX", "+18", "Adult" or "Yetişkin", so filtering is category based: normal
 * movies, series and channels are never matched by their own titles.
 */
object AdultContentPolicy {
    private val adultWord = Regex(
        "(?:^|[^A-Z0-9])(" +
            "XXX+|ADULTS?|FOR ADULTS|PORNO?|PORN|EROTI[CK]A?|EROTICS|EROTIZM|EROTISM|" +
            "YETISKIN(?:LER)?|SEX|SEXY|NSFW|HENTAI|PLAYBOY|BRAZZERS|HUSTLER|PRIVATE XXX" +
            ")(?:$|[^A-Z0-9])",
    )
    private val eighteenPlus = Regex("(?:^|[^0-9])(?:\\+\\s*18|18\\s*\\+|18\\s*YAS|\\(18\\)|\\[18])(?:$|[^0-9])")
    private val safeExceptions = Regex("ADULT SWIM|YOUNG ADULT")

    fun isAdultCategory(name: String?): Boolean {
        val value = normalize(name)
        if (value.isBlank()) return false
        if (safeExceptions.containsMatchIn(value)) return false
        return adultWord.containsMatchIn(value) || eighteenPlus.containsMatchIn(value)
    }

    private fun normalize(name: String?): String {
        val raw = name?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        val withoutMarks = Normalizer.normalize(raw.replace('ı', 'i'), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return withoutMarks.uppercase(Locale.ROOT)
    }
}
