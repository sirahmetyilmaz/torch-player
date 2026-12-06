package com.recthor.torchplayer.feature.library

import com.recthor.torchplayer.data.local.SourceType
import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogEntryContextTest {
    @Test fun xtreamHomeTargetsKeepSemanticFilters() {
        val context = homeCatalogContext(7L, SourceType.XTREAM, HomeCatalogTarget.MOVIES)
        assertEquals(7L, context.profileId)
        assertEquals(LibrarySection.MOVIES, context.section)
        assertEquals(CatalogInitialFilter.RecentlyAdded, context.filter)
        assertEquals(
            CatalogInitialFilter.RecentlyAdded,
            homeCatalogContext(7L, SourceType.XTREAM, HomeCatalogTarget.SERIES).filter,
        )
        assertEquals(
            CatalogInitialFilter.Favorites,
            homeCatalogContext(7L, SourceType.XTREAM, HomeCatalogTarget.FAVORITE_LIVE).filter,
        )
        assertEquals(
            CatalogInitialFilter.Favorites,
            homeCatalogContext(7L, SourceType.XTREAM, HomeCatalogTarget.FAVORITE_MOVIES).filter,
        )
        assertEquals(
            CatalogInitialFilter.Favorites,
            homeCatalogContext(7L, SourceType.XTREAM, HomeCatalogTarget.FAVORITE_SERIES).filter,
        )
    }

    @Test fun m3uDoesNotInventRecentlyAddedMetadata() {
        assertEquals(
            CatalogInitialFilter.All,
            homeCatalogContext(7L, SourceType.M3U, HomeCatalogTarget.MOVIES).filter,
        )
        assertEquals(
            CatalogInitialFilter.All,
            homeCatalogContext(7L, SourceType.M3U, HomeCatalogTarget.SERIES).filter,
        )
    }

    @Test fun providerCategoryUsesStableIdInsteadOfName() {
        val context = providerCategoryContext(7L, LibrarySection.SERIES, "42")
        assertEquals(CatalogInitialFilter.ProviderCategory("42"), context.filter)
    }
}
