package com.recthor.torchplayer.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import com.recthor.torchplayer.R
import com.recthor.torchplayer.data.epg.EpgPolicy
import com.recthor.torchplayer.data.repository.XtreamSyncStage
import com.recthor.torchplayer.feature.epg.formatEpgRange
import com.recthor.torchplayer.feature.epg.formatEpgTime
import com.recthor.torchplayer.playback.LiveBrowseContext
import com.recthor.torchplayer.ui.components.PosterCard
import com.recthor.torchplayer.ui.platform.DeviceFormFactor
import com.recthor.torchplayer.ui.platform.LocalDeviceFormFactor
import com.recthor.torchplayer.ui.theme.AppDimensions
import com.recthor.torchplayer.ui.theme.AppSpacing
import com.recthor.torchplayer.ui.theme.TvDimensions

@Composable
fun XtreamLibraryScreen(
    viewModel: XtreamLibraryViewModel,
    section: LibrarySection,
    onLiveSelected: (Long, LiveBrowseContext) -> Unit,
    onMovieSelected: (Long) -> Unit,
    onSeriesSelected: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isTv = LocalDeviceFormFactor.current == DeviceFormFactor.TELEVISION
    val posterWidth = if (isTv) TvDimensions.posterWidth else AppDimensions.posterWidth
    val category by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    val favoriteOnly by viewModel.favoriteOnly.collectAsStateWithLifecycle()
    val recentlyAddedOnly by viewModel.recentlyAddedOnly.collectAsStateWithLifecycle()
    val categories by viewModel.arrangedCategories.collectAsStateWithLifecycle()
    val count by viewModel.contentCount.collectAsStateWithLifecycle()
    val syncStage by viewModel.syncStage.collectAsStateWithLifecycle()
    val channelSort by viewModel.channelSort.collectAsStateWithLifecycle()
    val content = viewModel.items.collectAsLazyPagingItems()
    val liveContext = if (search.isBlank()) LiveBrowseContext(category, favoriteOnly) else LiveBrowseContext()

    val quickFilters = buildList {
        add(
            QuickFilter(
                "all",
                stringResource(R.string.all),
                !favoriteOnly && !recentlyAddedOnly && category == null,
                viewModel::selectAll,
            ),
        )
        add(QuickFilter("favorites", stringResource(R.string.favorites), favoriteOnly, viewModel::selectFavorites))
        if (section != LibrarySection.LIVE) {
            add(
                QuickFilter(
                    "recent",
                    stringResource(R.string.recently_added),
                    recentlyAddedOnly,
                    viewModel::selectRecentlyAdded,
                ),
            )
        }
    }

    CatalogLayout(
        icon = sectionIcon(section),
        title = sectionTitle(section),
        countText = sectionCountText(section, count),
        search = search,
        searchLabel = sectionSearchLabel(section),
        onSearchChange = viewModel::setSearch,
        quickFilters = quickFilters,
        categories = categories,
        onToggleCategoryPinned = viewModel::toggleCategoryPinned,
        onSetCategoryHidden = viewModel::setCategoryHidden,
        selectedCategoryId = category,
        onCategorySelected = viewModel::selectCategory,
        channelSort = if (section == LibrarySection.LIVE) channelSort else null,
        onToggleSort = viewModel::toggleChannelSort,
        modifier = modifier,
        banner = { XtreamSyncBanner(syncStage) },
    ) {
        Box(Modifier.fillMaxSize()) {
            if (section == LibrarySection.LIVE) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = AppSpacing.screen,
                        top = 4.dp,
                        end = AppSpacing.screen,
                        bottom = AppSpacing.section,
                    ),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.compact),
                ) {
                    items(
                        count = content.itemCount,
                        key = { index -> content[index]?.contentId ?: index },
                    ) { index ->
                        (content[index] as? XtreamLibraryItem.Live)?.let { item ->
                            val value = item.value
                            val nextTitle = value.nextProgramTitle?.takeIf(String::isNotBlank)
                            val nextStart = value.nextProgramStart
                            LiveChannelRow(
                                name = item.name,
                                logoUrl = item.imageUrl,
                                isFavorite = item.isFavorite,
                                currentProgram = value.currentProgramTitle?.takeIf(String::isNotBlank),
                                currentRange = formatEpgRange(value.currentProgramStart, value.currentProgramEnd),
                                progress = EpgPolicy.progress(
                                    value.currentProgramStart,
                                    value.currentProgramEnd,
                                    System.currentTimeMillis(),
                                ),
                                nextProgram = if (nextTitle != null && nextStart != null) {
                                    stringResource(R.string.epg_next_program, nextTitle, formatEpgTime(nextStart))
                                } else {
                                    null
                                },
                                fallbackSubtitle = null,
                                onOpen = { onLiveSelected(item.contentId, liveContext) },
                                onFavorite = { viewModel.toggleFavorite(item) },
                            )
                        }
                    }
                    if (content.loadState.append is LoadState.Loading) {
                        items(2) { CatalogLoadingBlock(Modifier.fillMaxWidth()) }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(posterWidth),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = AppSpacing.screen,
                        top = 4.dp,
                        end = AppSpacing.screen,
                        bottom = AppSpacing.section,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.card),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    items(
                        count = content.itemCount,
                        key = { index -> content[index]?.contentId ?: index },
                    ) { index ->
                        content[index]?.let { item ->
                            PosterCard(
                                title = item.name,
                                imageUrl = item.imageUrl,
                                rating = item.rating,
                                progress = item.watchProgress,
                                onClick = {
                                    when (item) {
                                        is XtreamLibraryItem.Movie -> onMovieSelected(item.contentId)
                                        is XtreamLibraryItem.Series -> onSeriesSelected(item.contentId)
                                        is XtreamLibraryItem.Live ->
                                            onLiveSelected(item.contentId, LiveBrowseContext())
                                    }
                                },
                                overlay = if (isTv) {
                                    null
                                } else {
                                    {
                                        PosterFavoriteButton(
                                            item.isFavorite,
                                            { viewModel.toggleFavorite(item) },
                                            Modifier.align(Alignment.TopEnd),
                                        )
                                    }
                                },
                            )
                        }
                    }
                    if (content.loadState.append is LoadState.Loading) {
                        items(4) { CatalogLoadingBlock(Modifier.aspectRatio(0.68f)) }
                    }
                }
            }
            when {
                content.loadState.refresh is LoadState.Loading && content.itemCount == 0 ->
                    CatalogLoadingState(section, posterWidth)
                content.loadState.refresh is LoadState.Error && content.itemCount == 0 ->
                    CatalogEmptyState(
                        icon = sectionIcon(section),
                        title = when (section) {
                            LibrarySection.MOVIES -> stringResource(R.string.movies_load_failed)
                            LibrarySection.SERIES -> stringResource(R.string.series_load_failed)
                            else -> stringResource(R.string.error_channel_list)
                        },
                        description = stringResource(R.string.empty_state_description),
                        action = stringResource(R.string.retry),
                        onAction = content::retry,
                    )
                content.itemCount == 0 -> CatalogEmptyState(
                    icon = sectionIcon(section),
                    title = emptyTitle(section, favoriteOnly, search),
                    description = stringResource(R.string.empty_state_description),
                )
            }
        }
    }
}

@Composable
private fun XtreamSyncBanner(stage: XtreamSyncStage?) {
    when {
        stage != null && stage !is XtreamSyncStage.Completed && stage !is XtreamSyncStage.Failed ->
            StatusBanner(xtreamLibraryStageText(stage), isError = false)
        stage is XtreamSyncStage.Failed -> StatusBanner(stringResource(R.string.saved_content_displayed), isError = true)
    }
}

@Composable
internal fun StatusBanner(text: String, isError: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.screen, vertical = 4.dp),
        shape = MaterialTheme.shapes.medium,
        color = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
    ) {
        Text(text, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun CatalogLoadingState(section: LibrarySection, posterWidth: androidx.compose.ui.unit.Dp) {
    if (section == LibrarySection.LIVE) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = AppSpacing.screen, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.compact),
        ) { items(6) { CatalogLoadingBlock(Modifier.fillMaxWidth()) } }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(posterWidth),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = AppSpacing.screen, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.card),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.card),
        ) { items(8) { CatalogLoadingBlock(Modifier.aspectRatio(0.68f)) } }
    }
}

internal fun sectionIcon(section: LibrarySection) = when (section) {
    LibrarySection.LIVE -> Icons.Outlined.LiveTv
    LibrarySection.MOVIES -> Icons.Outlined.Movie
    LibrarySection.SERIES -> Icons.Outlined.Tv
}

@Composable
internal fun emptyTitle(section: LibrarySection, favoriteOnly: Boolean, search: String): String = when {
    favoriteOnly -> stringResource(R.string.no_favorites_title)
    search.isNotBlank() -> stringResource(R.string.no_search_results)
    section == LibrarySection.LIVE -> stringResource(R.string.no_live_in_category)
    section == LibrarySection.MOVIES -> stringResource(R.string.no_movies_in_category)
    else -> stringResource(R.string.no_series_in_category)
}

@Composable
private fun xtreamLibraryStageText(stage: XtreamSyncStage?): String = when (stage) {
    XtreamSyncStage.ValidatingAccount -> stringResource(R.string.authenticating_account)
    XtreamSyncStage.LoadingCategories -> stringResource(R.string.loading_categories)
    is XtreamSyncStage.LoadingLive -> stringResource(R.string.loading_live_tv)
    is XtreamSyncStage.LoadingMovies -> stringResource(R.string.loading_movies)
    is XtreamSyncStage.LoadingSeries -> stringResource(R.string.loading_series)
    XtreamSyncStage.UpdatingLibrary -> stringResource(R.string.library_updating)
    else -> stringResource(R.string.connecting_to_server)
}
