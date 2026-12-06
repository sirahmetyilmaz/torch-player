package com.recthor.torchplayer.core.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.recthor.torchplayer.data.m3u.ContentType
import com.recthor.torchplayer.data.repository.mergeExclusions
import com.recthor.torchplayer.data.local.NO_CATEGORY_EXCLUSIONS
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CategoryPreferencesStoreTest {
    private val store = CategoryPreferencesStore(ApplicationProvider.getApplicationContext<Context>())

    @Test
    fun `choices are kept per profile and section and survive a new store`() = runBlocking {
        store.setPinned(1, ContentType.LIVE, "spor", true)
        store.setPinned(1, ContentType.LIVE, "haber", true)
        store.setHidden(1, ContentType.LIVE, "xxx", true)
        store.setLastCategory(1, ContentType.LIVE, "haber")

        val reloaded = CategoryPreferencesStore(ApplicationProvider.getApplicationContext<Context>())
        assertEquals(listOf("spor", "haber"), reloaded.pinnedCategories(1, ContentType.LIVE).first())
        assertEquals(setOf("xxx"), reloaded.hiddenCategories(1, ContentType.LIVE).first())
        assertEquals("haber", reloaded.lastCategory(1, ContentType.LIVE))
        // Other profiles and sections are untouched.
        assertEquals(emptyList<String>(), reloaded.pinnedNow(2, ContentType.LIVE))
        assertEquals(emptySet<String>(), reloaded.hiddenNow(1, ContentType.MOVIE))
        assertNull(reloaded.lastCategory(1, ContentType.SERIES))
    }

    @Test
    fun `hiding a category unpins it and forgets it as last category`() {
        store.setPinned(3, ContentType.MOVIE, "aksiyon", true)
        store.setLastCategory(3, ContentType.MOVIE, "aksiyon")
        store.setHidden(3, ContentType.MOVIE, "aksiyon", true)

        assertEquals(emptyList<String>(), store.pinnedNow(3, ContentType.MOVIE))
        assertNull(store.lastCategory(3, ContentType.MOVIE))

        store.setHidden(3, ContentType.MOVIE, "aksiyon", false)
        assertEquals(emptySet<String>(), store.hiddenNow(3, ContentType.MOVIE))
    }

    @Test
    fun `exclusions merge adult and hidden ids and keep the sentinel only when empty`() {
        assertEquals(NO_CATEGORY_EXCLUSIONS, mergeExclusions(NO_CATEGORY_EXCLUSIONS, emptySet()))
        assertEquals(listOf("b"), mergeExclusions(NO_CATEGORY_EXCLUSIONS, setOf("b")))
        assertEquals(listOf("a", "b"), mergeExclusions(listOf("a"), setOf("a", "b")))
    }
}
