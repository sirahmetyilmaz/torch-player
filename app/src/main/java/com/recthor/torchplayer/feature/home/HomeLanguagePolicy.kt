package com.recthor.torchplayer.feature.home

import java.util.Locale

object HomeLanguagePolicy {
    private val germanToken = Regex("(?:^|[^A-Z0-9])(DE|GER|DEUTSCH|DEUTSCHLAND|GERMAN|GERMANY)(?:$|[^A-Z0-9])")
    private val germanTitlePrefix = Regex("^(?:DE|GER)(?:\\s*[|:-]|\\s+-)|^\\[(?:DE|GER)]|^\\((?:DE|GER)\\)")

    fun isGermanCategory(name: String?): Boolean {
        val value = name?.uppercase(Locale.ROOT)?.trim().orEmpty()
        if (value.isBlank()) return false
        return germanToken.containsMatchIn(value)
    }

    fun isGermanTitlePrefix(name: String?): Boolean {
        val value = name?.uppercase(Locale.ROOT)?.trim().orEmpty()
        if (value.isBlank()) return false
        return germanTitlePrefix.containsMatchIn(value)
    }
}
