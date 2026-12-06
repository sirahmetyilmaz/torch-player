package com.recthor.torchplayer.feature.library

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogEntryContextTrackerTest {
    @Test fun detailReturnKeepsSearchStateForEveryCatalogSection() {
        LibrarySection.entries.forEach { section ->
            val tracker = CatalogEntryContextTracker()
            val context = CatalogEntryContext(7L, section, CatalogInitialFilter.All)
            assertTrue(tracker.shouldApply(context))
            assertFalse(tracker.shouldApply(context))
        }
    }

    @Test fun aDifferentCatalogContextStillAppliesItsInitialFilter() {
        val tracker = CatalogEntryContextTracker()
        assertTrue(tracker.shouldApply(CatalogEntryContext(7L, LibrarySection.LIVE, CatalogInitialFilter.All)))
        assertTrue(tracker.shouldApply(CatalogEntryContext(7L, LibrarySection.MOVIES, CatalogInitialFilter.All)))
        assertTrue(tracker.shouldApply(CatalogEntryContext(7L, LibrarySection.SERIES, CatalogInitialFilter.Favorites)))
    }
}
