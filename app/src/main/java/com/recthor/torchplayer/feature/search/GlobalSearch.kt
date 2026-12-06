package com.recthor.torchplayer.feature.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.map
import com.recthor.torchplayer.R
import com.recthor.torchplayer.data.local.SourceType
import com.recthor.torchplayer.data.m3u.ContentType
import com.recthor.torchplayer.data.repository.PlaylistRepository
import com.recthor.torchplayer.data.repository.XtreamRepository
import com.recthor.torchplayer.feature.library.CatalogEmptyState
import com.recthor.torchplayer.feature.library.CatalogSearchField
import com.recthor.torchplayer.ui.components.ChannelTile
import com.recthor.torchplayer.ui.components.PosterCard
import com.recthor.torchplayer.ui.components.SectionHeader
import com.recthor.torchplayer.ui.platform.DeviceFormFactor
import com.recthor.torchplayer.ui.platform.LocalDeviceFormFactor
import com.recthor.torchplayer.ui.theme.AppDimensions
import com.recthor.torchplayer.ui.theme.AppSpacing
import com.recthor.torchplayer.ui.theme.TvDimensions
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

enum class SearchKind { LIVE, MOVIE, SERIES }

/** One result; [id] is what the source's player/detail routes expect. */
data class SearchHit(val id: Long, val name: String, val imageUrl: String?, val kind: SearchKind)

/** Searches live TV, movies and series of one source at once. */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class GlobalSearchViewModel(
    private val playlistRepository: PlaylistRepository,
    private val xtreamRepository: XtreamRepository,
    private val profileId: Long,
    private val sourceType: SourceType,
) : ViewModel() {
    private val mutableQuery = MutableStateFlow("")
    val query: StateFlow<String> = mutableQuery.asStateFlow()
    private val effectiveQuery = mutableQuery.debounce(300).map { it.trim() }.distinctUntilChanged()

    val live = results(SearchKind.LIVE)
    val movies = results(SearchKind.MOVIE)
    val series = results(SearchKind.SERIES)

    fun setQuery(value: String) { mutableQuery.value = value }

    private fun results(kind: SearchKind): Flow<PagingData<SearchHit>> = effectiveQuery.flatMapLatest { query ->
        if (query.length < MIN_QUERY_LENGTH) flowOf(PagingData.empty()) else source(kind, query)
    }.cachedIn(viewModelScope)

    private fun source(kind: SearchKind, query: String): Flow<PagingData<SearchHit>> = when (sourceType) {
        SourceType.M3U -> playlistRepository.pagedChannels(
            profileId = profileId,
            contentType = when (kind) {
                SearchKind.LIVE -> ContentType.LIVE
                SearchKind.MOVIE -> ContentType.MOVIE
                SearchKind.SERIES -> ContentType.SERIES
            },
            category = null,
            search = query,
            favoriteOnly = false,
        ).map { page -> page.map { SearchHit(it.id, it.name, it.logoUrl, kind) } }
        SourceType.XTREAM -> when (kind) {
            SearchKind.LIVE -> xtreamRepository.pagedLive(profileId, null, query, false)
                .map { page -> page.map { SearchHit(it.providerStreamId, it.name, it.imageUrl, kind) } }
            SearchKind.MOVIE -> xtreamRepository.pagedMovies(profileId, null, query, false)
                .map { page -> page.map { SearchHit(it.providerStreamId, it.name, it.imageUrl, kind) } }
            SearchKind.SERIES -> xtreamRepository.pagedSeries(profileId, null, query, false)
                .map { page -> page.map { SearchHit(it.providerSeriesId, it.name, it.imageUrl, kind) } }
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
            GlobalSearchViewModel(playlistRepository, xtreamRepository, profileId, sourceType) as T
    }

    companion object {
        const val MIN_QUERY_LENGTH = 2
    }
}

@Composable
fun GlobalSearchScreen(
    viewModel: GlobalSearchViewModel,
    onOpen: (SearchHit) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val live = viewModel.live.collectAsLazyPagingItems()
    val movies = viewModel.movies.collectAsLazyPagingItems()
    val series = viewModel.series.collectAsLazyPagingItems()
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
    val searching = query.trim().length >= GlobalSearchViewModel.MIN_QUERY_LENGTH
    val loading = listOf(live, movies, series).any { it.loadState.refresh is LoadState.Loading }
    val nothingFound = searching && !loading && live.itemCount == 0 && movies.itemCount == 0 && series.itemCount == 0

    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = AppSpacing.screen, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back))
            }
            CatalogSearchField(
                value = query,
                label = stringResource(R.string.search_everything),
                onValueChange = viewModel::setQuery,
                modifier = Modifier.weight(1f).focusRequester(focusRequester),
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                !searching -> CatalogEmptyState(
                    icon = Icons.Outlined.Search,
                    title = stringResource(R.string.search_everything_hint_title),
                    description = stringResource(R.string.search_everything_hint),
                )
                nothingFound -> CatalogEmptyState(
                    icon = Icons.Outlined.Search,
                    title = stringResource(R.string.search_no_results, query.trim()),
                    description = stringResource(R.string.search_no_results_hint),
                )
                else -> LazyColumn(
                    contentPadding = PaddingValues(top = 8.dp, bottom = AppSpacing.section),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    resultRow(R.string.live_tv, live, onOpen)
                    resultRow(R.string.movies, movies, onOpen)
                    resultRow(R.string.series, series, onOpen)
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.resultRow(
    title: Int,
    items: LazyPagingItems<SearchHit>,
    onOpen: (SearchHit) -> Unit,
) {
    if (items.itemCount == 0) return
    item(key = "section-$title") {
        val isTv = LocalDeviceFormFactor.current == DeviceFormFactor.TELEVISION
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionHeader(stringResource(title))
            LazyRow(
                contentPadding = PaddingValues(horizontal = AppSpacing.screen),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.card),
            ) {
                items(count = items.itemCount, key = { index -> items[index]?.let { "${it.kind}-${it.id}" } ?: index }) { index ->
                    val hit = items[index] ?: return@items
                    if (hit.kind == SearchKind.LIVE) {
                        ChannelTile(
                            name = hit.name,
                            logoUrl = hit.imageUrl,
                            onClick = { onOpen(hit) },
                            modifier = Modifier.width(if (isTv) TvDimensions.liveCardWidth else AppDimensions.liveCardWidth),
                        )
                    } else {
                        PosterCard(
                            title = hit.name,
                            imageUrl = hit.imageUrl,
                            onClick = { onOpen(hit) },
                            modifier = Modifier.width(if (isTv) TvDimensions.posterWidth else AppDimensions.posterWidth),
                        )
                    }
                }
            }
        }
    }
}
