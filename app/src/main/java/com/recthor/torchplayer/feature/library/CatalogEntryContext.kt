package com.recthor.torchplayer.feature.library

import com.recthor.torchplayer.data.local.SourceType

sealed interface CatalogInitialFilter {
    data object All : CatalogInitialFilter
    data object Favorites : CatalogInitialFilter
    data object RecentlyAdded : CatalogInitialFilter
    data class ProviderCategory(val categoryId: String) : CatalogInitialFilter
}

data class CatalogEntryContext(
    val profileId: Long,
    val section: LibrarySection,
    val filter: CatalogInitialFilter,
)

class CatalogEntryContextTracker {
    private var lastContext: CatalogEntryContext? = null

    fun shouldApply(context: CatalogEntryContext): Boolean {
        if (lastContext == context) return false
        lastContext = context
        return true
    }
}

enum class HomeCatalogTarget {
    LIVE,
    FAVORITE_LIVE,
    MOVIES,
    FAVORITE_MOVIES,
    SERIES,
    FAVORITE_SERIES,
}

fun homeCatalogContext(profileId: Long, sourceType: SourceType, target: HomeCatalogTarget): CatalogEntryContext {
    val section = when (target) {
        HomeCatalogTarget.LIVE,
        HomeCatalogTarget.FAVORITE_LIVE,
        -> LibrarySection.LIVE
        HomeCatalogTarget.MOVIES,
        HomeCatalogTarget.FAVORITE_MOVIES,
        -> LibrarySection.MOVIES
        HomeCatalogTarget.SERIES,
        HomeCatalogTarget.FAVORITE_SERIES,
        -> LibrarySection.SERIES
    }
    val filter = when (target) {
        HomeCatalogTarget.FAVORITE_LIVE,
        HomeCatalogTarget.FAVORITE_MOVIES,
        HomeCatalogTarget.FAVORITE_SERIES,
        -> CatalogInitialFilter.Favorites
        HomeCatalogTarget.MOVIES,
        HomeCatalogTarget.SERIES,
        -> if (sourceType == SourceType.XTREAM) CatalogInitialFilter.RecentlyAdded else CatalogInitialFilter.All
        HomeCatalogTarget.LIVE -> CatalogInitialFilter.All
    }
    return CatalogEntryContext(profileId, section, filter)
}

fun providerCategoryContext(profileId: Long, section: LibrarySection, categoryId: String): CatalogEntryContext =
    CatalogEntryContext(profileId, section, CatalogInitialFilter.ProviderCategory(categoryId))

sealed interface RefreshUiState {
    data object Idle : RefreshUiState
    data object Refreshing : RefreshUiState
    data object Success : RefreshUiState
    data object Error : RefreshUiState
}
