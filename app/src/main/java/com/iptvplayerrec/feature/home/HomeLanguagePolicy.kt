package com.iptvplayerrec.feature.home

import java.util.Locale

object HomeLanguagePolicy {
    private val germanToken = Regex("(?:^|[^A-Z0-9])(DE|GER|DEUTSCH|DEUTSCHLAND|GERMAN|GERMANY)(?:$|[^A-Z0-9])")

    fun isGermanCategory(name: String?): Boolean {
        val value = name?.uppercase(Locale.ROOT)?.trim().orEmpty()
        if (value.isBlank()) return false
        return germanToken.containsMatchIn(value)
    }
}
