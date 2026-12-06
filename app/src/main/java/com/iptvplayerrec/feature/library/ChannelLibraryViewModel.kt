package com.iptvplayerrec.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.iptvplayerrec.data.local.ChannelCategory
import com.iptvplayerrec.data.local.ChannelListItem
import com.iptvplayerrec.data.epg.epgMinuteClock
import com.iptvplayerrec.data.local.PlaylistProfileEntity
import com.iptvplayerrec.data.m3u.ContentType
import com.iptvplayerrec.core.settings.DisplayPreferencesStore
import com.iptvplayerrec.data.repository.ChannelSortOrder
import com.iptvplayerrec.data.repository.PlaylistRepository
import com.iptvplayerrec.data.repository.PlaylistSyncState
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

enum class LibrarySection(val contentType: ContentType) {
    LIVE(ContentType.LIVE),
    MOVIES(ContentType.MOVIE),
    SERIES(ContentType.SERIES),
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class ChannelLibraryViewModel(
    private val repository: PlaylistRepository,
    val profileId: Long,
    private val displayPreferences: DisplayPreferencesStore,
) : ViewModel() {
    val channelSort: StateFlow<ChannelSortOrder> = displayPreferences.channelSort
    fun toggleChannelSort() = displayPreferences.setChannelSort(channelSort.value.toggled())

    val profiles: StateFlow<List<PlaylistProfileEntity>> = repository.observeProfiles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val profile: StateFlow<PlaylistProfileEntity?> = profiles
        .map { list -> list.firstOrNull { it.id == profileId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val syncState: StateFlow<PlaylistSyncState> = repository.syncStates
        .map { it[profileId] ?: PlaylistSyncState.Idle }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlaylistSyncState.Idle)

    val search = MutableStateFlow("")
    val selectedCategory = MutableStateFlow<String?>(null)
    val favoriteOnly = MutableStateFlow(false)
    val selectedSection = MutableStateFlow(LibrarySection.LIVE)
    private val mutableRefreshState = MutableStateFlow<RefreshUiState>(RefreshUiState.Idle)
    private val entryContextTracker = CatalogEntryContextTracker()
    val refreshState: StateFlow<RefreshUiState> = mutableRefreshState

    val categories: StateFlow<List<ChannelCategory>> = selectedSection
        .flatMapLatest { repository.observeCategories(profileId, it.contentType) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val contentCount: StateFlow<Int> = combine(
        selectedSection,
        selectedCategory,
        favoriteOnly,
    ) { section, category, favorites -> Triple(section, category, favorites) }
        .flatMapLatest { (section, category, favorites) ->
        repository.observeChannelCount(profileId, section.contentType, category, favorites)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val filter = combine(
        search.debounce(350).distinctUntilChanged(),
        selectedCategory,
        favoriteOnly,
        selectedSection,
    ) { query, category, favorites, section ->
        ChannelFilter(query, category, favorites, section)
    }

    val channels: Flow<PagingData<ChannelListItem>> = combine(filter, epgMinuteClock()) { value, nowMs ->
        value to nowMs
    }.flatMapLatest { (filter, nowMs) ->
        repository.pagedChannels(
            profileId = profileId,
            contentType = filter.section.contentType,
            category = filter.category,
            search = filter.query,
            favoriteOnly = filter.favorites,
            nowMs = nowMs,
        )
    }.cachedIn(viewModelScope)

    fun setSearch(value: String) { search.value = value }
    fun selectAll() {
        selectedCategory.value = null
        favoriteOnly.value = false
    }
    fun selectFavorites() {
        selectedCategory.value = null
        favoriteOnly.value = true
    }
    fun selectCategory(value: String) {
        favoriteOnly.value = false
        selectedCategory.value = value
    }
    fun setSection(value: LibrarySection) {
        selectedSection.value = value
        selectAll()
    }

    fun applyEntryContext(context: CatalogEntryContext) {
        if (context.profileId != profileId) return
        if (!entryContextTracker.shouldApply(context)) return
        selectedSection.value = context.section
        search.value = ""
        when (val filter = context.filter) {
            CatalogInitialFilter.All,
            CatalogInitialFilter.RecentlyAdded,
            -> selectAll()
            CatalogInitialFilter.Favorites -> selectFavorites()
            is CatalogInitialFilter.ProviderCategory -> selectCategory(filter.categoryId)
        }
    }

    fun toggleFavorite(item: ChannelListItem) {
        viewModelScope.launch {
            repository.setFavorite(profileId, item.providerKey, !item.isFavorite)
        }
    }

    fun refresh() {
        if (mutableRefreshState.value == RefreshUiState.Refreshing) return
        mutableRefreshState.value = RefreshUiState.Refreshing
        viewModelScope.launch {
            mutableRefreshState.value = if (runCatching { repository.refresh(profileId) }.isSuccess) {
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

    private data class ChannelFilter(
        val query: String,
        val category: String?,
        val favorites: Boolean,
        val section: LibrarySection,
    )

    class Factory(
        private val repository: PlaylistRepository,
        private val profileId: Long,
        private val displayPreferences: DisplayPreferencesStore,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ChannelLibraryViewModel(repository, profileId, displayPreferences) as T
    }
}
