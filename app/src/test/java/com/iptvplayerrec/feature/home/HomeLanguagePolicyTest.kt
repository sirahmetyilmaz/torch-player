package com.iptvplayerrec.feature.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLanguagePolicyTest {
    @Test fun germanCategoryTokensAreExcludedFromDiscovery() {
        listOf("DE", "[DE] Filmler", "DE | Spor", "DE: Serien", "DE - Kids", "DEUTSCH", "GERMAN", "GER")
            .forEach { assertTrue(it, HomeLanguagePolicy.isGermanCategory(it)) }
    }

    @Test fun ordinaryTurkishNamesAreNotMisclassified() {
        listOf("Evde Tek Başına", "Derin", "Dede", "Gerilim", "Türkiye")
            .forEach { assertFalse(it, HomeLanguagePolicy.isGermanCategory(it)) }
    }
}
