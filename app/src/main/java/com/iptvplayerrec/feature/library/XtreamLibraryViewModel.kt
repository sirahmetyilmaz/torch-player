package com.iptvplayerrec.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.map
import com.iptvplayerrec.data.local.MovieListItem
import com.iptvplayerrec.data.local.SeriesListItem
import com.iptvplayerrec.data.local.XtreamCategoryItem
import com.iptvplayerrec.data.local.XtreamLiveListItem
import com.iptvplayerrec.data.epg.epgMinuteClock
import com.iptvplayerrec.core.settings.DisplayPreferencesStore
import com.iptvplayerrec.data.repository.ChannelSortOrder
import com.iptvplayerrec.data.repository.PlaylistRepository
import com.iptvplayerrec.data.repository.XtreamRepository
import com.iptvplayerrec.playback.WatchProgressPolicy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface XtreamLibraryItem {
    val contentId: Long
    val name: String
    val imageUrl: String?
    val isFavorite: Boolean
    val rating: Double?
    val watchProgress: Float?
    val watchCompleted: Boolean

    data class Live(val value: XtreamLiveListItem) : XtreamLibraryItem {
        override val contentId = value.providerStreamId
        override val name = value.name
        override val imageUrl = value.imageUrl
        override val isFavorite = value.isFavorite
        override val rating: Double? = null
        override val watchProgress: Float? = null
        override val watchCompleted = false
    }

    data class Movie(val value: MovieListItem) : XtreamLibraryItem {
        override val contentId = value.providerStreamId
        override val name = value.name
        override val imageUrl = value.imageUrl
        override val isFavorite = value.isFavorite
        override val rating = value.rating
        override val watchProgress = WatchProgressPolicy.progressFraction(
            value.watchPositionMs,
            value.watchDurationMs,
        )
        override val watchCompleted = value.watchCompleted
    }

    data class Series(val value: SeriesListItem) : XtreamLibraryItem {
        override val contentId = value.providerSeriesId
        override val name = value.name
        override val imageUrl = value.imageUrl
        override val isFavorite = value.isFavorite
        override val rating = value.rating
        override val watchProgress: Float? = null
        override val watchCompleted = false
    }
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class XtreamLibraryViewModel(
    private val playlistRepository: PlaylistRepository,
    private val repository: XtreamRepository,
    val profileId: Long,
    private val displayPreferences: DisplayPreferencesStore,
) : ViewModel() {
    val channelSort: StateFlow<ChannelSortOrder> = displayPreferences.channelSort
    fun toggleChannelSort() = displayPreferences.setChannelSort(channelSort.value.toggled())

    val profile = playlistRepository.observeProfiles().map { profiles -> profiles.firstOrNull { it.id == profileId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val selectedSection = MutableStateFlow(LibrarySection.LIVE)
    val selectedCategory = MutableStateFlow<String?>(null)
    val search = MutableStateFlow("")
    val favoriteOnly = MutableStateFlow(false)
    val recentlyAddedOnly = MutableStateFlow(false)
    private val mutableRefreshState = MutableStateFlow<RefreshUiState>(RefreshUiState.Idle)
    private val entryContextTracker = CatalogEntryContextTracker()
    val refreshState: StateFlow<RefreshUiState> = mutableRefreshState
    val syncStage = repository.syncStates.map { it[profileId] }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val categories: StateFlow<List<XtreamCategoryItem>> = selectedSection.flatMapLatest { section ->
        repository.categories(profileId, section.contentType).map { list -> list.filter { it.contentCount > 0 } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val contentCount: StateFlow<Int> = combine(
        selectedSection,
        selectedCategory,
        favoriteOnly,
        recentlyAddedOnly,
    ) { section, category, favorites, recent -> FilterCount(section, category, favorites, recent) }
        .flatMapLatest { filter ->
        repository.count(profileId, filter.section.contentType, filter.category, filter.favorites, filter.recent)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val filter = combine(
        search.debounce(350).distinctUntilChanged(),
        selectedCategory,
        favoriteOnly,
        recentlyAddedOnly,
        selectedSection,
    ) { query, category, favorites, recent, section -> Filter(query, category, favorites, recent, section) }

    val items: Flow<PagingData<XtreamLibraryItem>> = combine(filter, epgMinuteClock()) { value, nowMs ->
        value to nowMs
    }.flatMapLatest { (filter, nowMs) ->
        val source: Flow<PagingData<XtreamLibraryItem>> = when (filter.section) {
            LibrarySection.LIVE -> repository.pagedLive(
                profileId, filter.category, filter.query, filter.favorites, nowMs,
            ).map { paging -> paging.map { XtreamLibraryItem.Live(it) as XtreamLibraryItem } }
            LibrarySection.MOVIES -> repository.pagedMovies(
                profileId, filter.category, filter.query, filter.favorites, filter.recent,
            ).map { paging -> paging.map { XtreamLibraryItem.Movie(it) as XtreamLibraryItem } }
            LibrarySection.SERIES -> repository.pagedSeries(
                profileId, filter.category, filter.query, filter.favorites, filter.recent,
            ).map { paging -> paging.map { XtreamLibraryItem.Series(it) as XtreamLibraryItem } }
        }
        source
    }.cachedIn(viewModelScope)

    fun setSection(section: LibrarySection) {
        selectedSection.value = section
        selectAll()
    }
    fun setSearch(value: String) { search.value = value }
    fun selectAll() {
        selectedCategory.value = null
        favoriteOnly.value = false
        recentlyAddedOnly.value = false
    }
    fun selectFavorites() {
        selectedCategory.value = null
        favoriteOnly.value = true
        recentlyAddedOnly.value = false
    }
    fun selectRecentlyAdded() {
        selectedCategory.value = null
        favoriteOnly.value = false
        recentlyAddedOnly.value = true
    }
    fun selectCategory(categoryId: String) {
        selectedCategory.value = categoryId
        favoriteOnly.value = false
        recentlyAddedOnly.value = false
    }

    fun applyEntryContext(context: CatalogEntryContext) {
        if (context.profileId != profileId) return
        if (!entryContextTracker.shouldApply(context)) return
        selectedSection.value = context.section
        search.value = ""
        when (val filter = context.filter) {
            CatalogInitialFilter.All -> selectAll()
            CatalogInitialFilter.Favorites -> selectFavorites()
            CatalogInitialFilter.RecentlyAdded -> {
                if (context.section == LibrarySection.LIVE) selectAll() else selectRecentlyAdded()
            }
            is CatalogInitialFilter.ProviderCategory -> selectCategory(filter.categoryId)
        }
    }

    fun toggleFavorite(item: XtreamLibraryItem) {
        viewModelScope.launch {
            repository.toggleFavorite(profileId, selectedSection.value.contentType, item.contentId, !item.isFavorite)
        }
    }

    fun refresh() {
        if (mutableRefreshState.value == RefreshUiState.Refreshing) return
        mutableRefreshState.value = RefreshUiState.Refreshing
        viewModelScope.launch {
            mutableRefreshState.value = if (runCatching { repository.refresh(profileId) {} }.isSuccess) {
                RefreshUiState.Success
            } else {
                RefreshUiState.Error
            }
        }
    }

    fun consumeRefreshResult() {
        if (mutableRefreshState.value != RefreshUiState.Refreshing) {
            mutableRefreshState.value = RefreshUiState.Idle
        }
    }

    private data class Filter(
        val query: String,
        val category: String?,
        val favorites: Boolean,
        val recent: Boolean,
        val section: LibrarySection,
    )

    private data class FilterCount(
        val section: LibrarySection,
        val category: String?,
        val favorites: Boolean,
        val recent: Boolean,
    )

    class Factory(
        private val playlistRepository: PlaylistRepository,
        private val repository: XtreamRepository,
        private val profileId: Long,
        private val displayPreferences: DisplayPreferencesStore,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            XtreamLibraryViewModel(playlistRepository, repository, profileId, displayPreferences) as T
    }
}
