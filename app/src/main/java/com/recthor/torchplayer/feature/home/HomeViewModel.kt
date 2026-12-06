package com.recthor.torchplayer.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.recthor.torchplayer.data.local.ChannelListItem
import com.recthor.torchplayer.data.local.ContinueWatchingItem
import com.recthor.torchplayer.data.local.MovieListItem
import com.recthor.torchplayer.data.local.PlaylistProfileEntity
import com.recthor.torchplayer.data.local.RecentLiveChannelItem
import com.recthor.torchplayer.data.local.SeriesListItem
import com.recthor.torchplayer.data.local.SourceType
import com.recthor.torchplayer.data.local.XtreamLiveListItem
import com.recthor.torchplayer.data.m3u.ContentType
import com.recthor.torchplayer.data.repository.PlaylistRepository
import com.recthor.torchplayer.data.repository.XtreamRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface HomePreviewItem {
    val id: Long
    val name: String
    val imageUrl: String?
    val isFavorite: Boolean

    data class M3u(
        val value: ChannelListItem,
        val contentType: ContentType,
    ) : HomePreviewItem {
        override val id = value.id
        override val name = value.name
        override val imageUrl = value.logoUrl
        override val isFavorite = value.isFavorite
    }

    data class Live(val value: XtreamLiveListItem) : HomePreviewItem {
        override val id = value.providerStreamId
        override val name = value.name
        override val imageUrl = value.imageUrl
        override val isFavorite = value.isFavorite
    }

    data class Movie(val value: MovieListItem) : HomePreviewItem {
        override val id = value.providerStreamId
        override val name = value.name
        override val imageUrl = value.imageUrl
        override val isFavorite = value.isFavorite
    }

    data class Series(val value: SeriesListItem) : HomePreviewItem {
        override val id = value.providerSeriesId
        override val name = value.name
        override val imageUrl = value.imageUrl
        override val isFavorite = value.isFavorite
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val playlistRepository: PlaylistRepository,
    private val xtreamRepository: XtreamRepository,
    val profileId: Long,
    private val sourceType: SourceType,
) : ViewModel() {
    val profile: StateFlow<PlaylistProfileEntity?> = playlistRepository.observeProfiles()
        .map { profiles -> profiles.firstOrNull { it.id == profileId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val liveItems = previewFlow(ContentType.LIVE, favorites = false)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val favoriteLiveItems = previewFlow(ContentType.LIVE, favorites = true)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val movieItems = previewFlow(ContentType.MOVIE, favorites = false)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val seriesItems = previewFlow(ContentType.SERIES, favorites = false)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    /** "My list": favorited movies and series, so they can be watched later. */
    val myListItems: StateFlow<List<HomePreviewItem>> = when (sourceType) {
        SourceType.XTREAM -> combine(
            xtreamRepository.observeFavoriteMovies(profileId),
            xtreamRepository.observeFavoriteSeries(profileId),
        ) { movies, series -> movies.map(HomePreviewItem::Movie) + series.map(HomePreviewItem::Series) }
        SourceType.M3U -> combine(
            playlistRepository.observeChannelPreview(profileId, ContentType.MOVIE, favoriteOnly = true),
            playlistRepository.observeChannelPreview(profileId, ContentType.SERIES, favoriteOnly = true),
        ) { movies, series ->
            movies.map { HomePreviewItem.M3u(it, ContentType.MOVIE) } + series.map { HomePreviewItem.M3u(it, ContentType.SERIES) }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val continueWatching = if (sourceType == SourceType.XTREAM) {
        xtreamRepository.observeContinueWatching(profileId)
    } else {
        emptyFlow()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val recentLiveChannels: StateFlow<List<RecentLiveChannelItem>> = when (sourceType) {
        SourceType.M3U -> playlistRepository.observeRecentLiveChannels(profileId)
        SourceType.XTREAM -> xtreamRepository.observeRecentLiveChannels(profileId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun toggleFavorite(item: HomePreviewItem) {
        viewModelScope.launch {
            when (item) {
                is HomePreviewItem.M3u -> playlistRepository.setFavorite(
                    profileId,
                    item.value.providerKey,
                    !item.isFavorite,
                )
                is HomePreviewItem.Live -> xtreamRepository.toggleFavorite(
                    profileId,
                    ContentType.LIVE,
                    item.id,
                    !item.isFavorite,
                )
                is HomePreviewItem.Movie -> xtreamRepository.toggleFavorite(
                    profileId,
                    ContentType.MOVIE,
                    item.id,
                    !item.isFavorite,
                )
                is HomePreviewItem.Series -> xtreamRepository.toggleFavorite(
                    profileId,
                    ContentType.SERIES,
                    item.id,
                    !item.isFavorite,
                )
            }
        }
    }

    fun dismissContinueWatching(item: ContinueWatchingItem) {
        val type = runCatching {
            com.recthor.torchplayer.playback.WatchProgressContentType.valueOf(item.contentType)
        }.getOrNull() ?: return
        viewModelScope.launch {
            xtreamRepository.dismissContinueWatching(profileId, type, item.contentId)
        }
    }

    fun removeRecentLiveChannel(item: RecentLiveChannelItem) {
        viewModelScope.launch {
            when (sourceType) {
                SourceType.M3U -> playlistRepository.removeRecentLiveChannel(profileId, item.channelKey)
                SourceType.XTREAM -> xtreamRepository.removeRecentLiveChannel(profileId, item.contentId)
            }
        }
    }

    private fun previewFlow(type: ContentType, favorites: Boolean): Flow<List<HomePreviewItem>> =
        if (sourceType == SourceType.M3U) {
            playlistRepository.observeCategories(profileId, type).flatMapLatest { categories ->
                val excludedGroups = if (favorites) emptyList() else categories
                    .filter { HomeLanguagePolicy.isGermanCategory(it.name) }
                    .map { it.name }
                playlistRepository.observeChannelPreview(
                    profileId,
                    type,
                    favorites,
                    excludedGroups = excludedGroups,
                    excludeGermanTitlePrefixes = !favorites,
                )
            }.map { items ->
                items.map { HomePreviewItem.M3u(it, type) }
            }
        } else {
            xtreamRepository.categories(profileId, type).flatMapLatest { categories ->
                val excludedIds = if (favorites) emptyList() else categories
                    .filter { HomeLanguagePolicy.isGermanCategory(it.name) }
                    .map { it.providerCategoryId }
                when (type) {
                    ContentType.LIVE -> xtreamRepository.observeLivePreview(
                        profileId,
                        favorites,
                        excludedCategoryIds = excludedIds,
                        excludeGermanTitlePrefixes = !favorites,
                    ).map { items -> items.map(HomePreviewItem::Live) }
                    ContentType.MOVIE -> xtreamRepository.observeMoviePreview(
                        profileId,
                        excludedCategoryIds = excludedIds,
                        excludeGermanTitlePrefixes = !favorites,
                    ).map { items -> items.map(HomePreviewItem::Movie) }
                    ContentType.SERIES -> xtreamRepository.observeSeriesPreview(
                        profileId,
                        excludedCategoryIds = excludedIds,
                        excludeGermanTitlePrefixes = !favorites,
                    ).map { items -> items.map(HomePreviewItem::Series) }
                    ContentType.UNKNOWN -> error("UNKNOWN home preview is not supported")
                }
            }
        }

    class Factory(
        private val playlistRepository: PlaylistRepository,
        private val xtreamRepository: XtreamRepository,
        private val profileId: Long,
        private val sourceType: SourceType,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            HomeViewModel(playlistRepository, xtreamRepository, profileId, sourceType) as T
    }
}
