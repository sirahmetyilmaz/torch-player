package com.recthor.torchplayer.data.filter

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdultContentPolicyTest {
    @Test fun adultCategoriesAreDetected() {
        listOf(
            "XXX", "XXX | Adult", "VOD - XXX", "+18", "18+", "TR +18 Kanallar", "[18] Gece", "18 Yaş Üstü",
            "Adult", "FOR ADULTS", "Porn", "Erotik Filmler", "EROTİK", "Erotic", "Yetişkin", "YETİŞKİN",
            "yetişkinler", "Sex", "NSFW", "Playboy TV",
        ).forEach { assertTrue(it, AdultContentPolicy.isAdultCategory(it)) }
    }

    @Test fun normalCategoriesAreKept() {
        listOf(
            "Filmler", "Aksiyon", "Yerli Diziler", "TR | Spor", "Belgesel", "4K UHD", "Netflix 2018",
            "1080p", "Çocuk", "Adult Swim", "Young Adult", "Sussex", "Essex FC", "Top 180", "2018 Filmleri",
            "Box Office", "", "   ",
        ).forEach { assertFalse(it, AdultContentPolicy.isAdultCategory(it)) }
        assertFalse(AdultContentPolicy.isAdultCategory(null))
    }
}
