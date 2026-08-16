package com.iptvplayerrec.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import com.iptvplayerrec.R
import com.iptvplayerrec.data.repository.XtreamSyncStage
import com.iptvplayerrec.ui.theme.AppDimensions
import com.iptvplayerrec.ui.theme.AppSpacing
import com.iptvplayerrec.playback.LiveBrowseContext

@Composable
fun XtreamLibraryScreen(
    viewModel: XtreamLibraryViewModel,
    section: LibrarySection,
    onLiveSelected: (Long, LiveBrowseContext) -> Unit,
    onMovieSelected: (Long) -> Unit,
    onSeriesSelected: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val category by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    val favoriteOnly by viewModel.favoriteOnly.collectAsStateWithLifecycle()
    val recentlyAddedOnly by viewModel.recentlyAddedOnly.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val count by viewModel.contentCount.collectAsStateWithLifecycle()
    val syncStage by viewModel.syncStage.collectAsStateWithLifecycle()
    val content = viewModel.items.collectAsLazyPagingItems()
    val liveContext = if (search.isBlank()) LiveBrowseContext(category, favoriteOnly) else LiveBrowseContext()

    Column(modifier.fillMaxSize()) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.18f),
        ) {
            Column {
                CatalogHeader(section, count)
                CatalogSearchField(
                    value = search,
                    label = sectionSearchLabel(section),
                    onValueChange = viewModel::setSearch,
                    modifier = Modifier.padding(horizontal = AppSpacing.screen),
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = AppSpacing.screen, vertical = AppSpacing.compact),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.compact),
                ) {
                    item {
                        FilterChip(
                            selected = !favoriteOnly && !recentlyAddedOnly && category == null,
                            onClick = viewModel::selectAll,
                            label = { Text(stringResource(R.string.all_categories)) },
                        )
                    }
                    item {
                        FilterChip(
                            selected = favoriteOnly,
                            onClick = viewModel::selectFavorites,
                            label = { Text(stringResource(R.string.favorites)) },
                        )
                    }
                    if (section != LibrarySection.LIVE) {
                        item {
                            FilterChip(
                                selected = recentlyAddedOnly,
                                onClick = viewModel::selectRecentlyAdded,
                                label = { Text(stringResource(R.string.recently_added)) },
                            )
                        }
                    }
                    items(categories, key = { it.providerCategoryId }) { item ->
                        FilterChip(
                            selected = !favoriteOnly && !recentlyAddedOnly && category == item.providerCategoryId,
                            onClick = { viewModel.selectCategory(item.providerCategoryId) },
                            label = { Text(stringResource(R.string.category_with_count, item.name, item.contentCount)) },
                        )
                    }
                }
            }
        }
        XtreamSyncBanner(syncStage)
        Box(Modifier.fillMaxSize()) {
            if (section == LibrarySection.LIVE) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = AppSpacing.screen,
                        top = AppSpacing.compact,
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
                            XtreamLiveRow(
                                item,
                                onOpen = { onLiveSelected(item.contentId, liveContext) },
                                onFavorite = { viewModel.toggleFavorite(item) },
                            )
                        }
                    }
                    if (content.loadState.append is LoadState.Loading) {
                        items(2) { CatalogLoadingBlock(Modifier.padding(horizontal = AppSpacing.screen, vertical = 6.dp)) }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(AppDimensions.posterWidth),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(AppSpacing.screen),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.card),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.section),
                ) {
                    items(
                        count = content.itemCount,
                        key = { index -> content[index]?.contentId ?: index },
                    ) { index ->
                        content[index]?.let { item ->
                            XtreamPosterCard(
                                item = item,
                                onOpen = {
                                    when (item) {
                                        is XtreamLibraryItem.Movie -> onMovieSelected(item.contentId)
                                        is XtreamLibraryItem.Series -> onSeriesSelected(item.contentId)
                                        is XtreamLibraryItem.Live ->
                                            onLiveSelected(item.contentId, LiveBrowseContext())
                                    }
                                },
                                onFavorite = { viewModel.toggleFavorite(item) },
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
                    XtreamLoadingState(section)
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
        stage != null && stage !is XtreamSyncStage.Completed && stage !is XtreamSyncStage.Failed -> Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.screen, vertical = 4.dp),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Text(xtreamLibraryStageText(stage), Modifier.padding(12.dp))
        }
        stage is XtreamSyncStage.Failed -> Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.screen, vertical = 4.dp),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.errorContainer,
        ) {
            Text(stringResource(R.string.saved_content_displayed), Modifier.padding(12.dp))
        }
    }
}

@Composable
private fun XtreamLiveRow(
    item: XtreamLibraryItem.Live,
    onOpen: () -> Unit,
    onFavorite: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            CatalogImage(item.imageUrl, item.name, Modifier.size(AppDimensions.liveLogo), ContentScale.Fit)
            Spacer(Modifier.width(AppSpacing.card))
            Text(
                item.name,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.SemiBold,
            )
            CatalogFavoriteButton(item.isFavorite, onFavorite)
        }
    }
}

@Composable
private fun XtreamPosterCard(item: XtreamLibraryItem, onOpen: () -> Unit, onFavorite: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Box {
            CatalogImage(item.imageUrl, item.name, Modifier.fillMaxWidth().aspectRatio(0.68f))
            Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                CatalogFavoriteButton(item.isFavorite, onFavorite)
            }
        }
        item.watchProgress?.let { progress ->
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().padding(top = 5.dp).height(3.dp),
            )
        }
        Text(
            item.name,
            modifier = Modifier.padding(top = 8.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleSmall,
        )
        item.rating?.takeIf { it > 0.0 && it.isFinite() }?.let { rating ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.Star,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    String.format(java.util.Locale.US, "%.1f", rating),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun XtreamLoadingState(section: LibrarySection) {
    if (section == LibrarySection.LIVE) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = AppSpacing.screen),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.compact),
        ) { items(6) { CatalogLoadingBlock(Modifier.fillMaxWidth()) } }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(AppDimensions.posterWidth),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(AppSpacing.screen),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.card),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.card),
        ) { items(8) { CatalogLoadingBlock(Modifier.aspectRatio(0.68f)) } }
    }
}

private fun sectionIcon(section: LibrarySection) = when (section) {
    LibrarySection.LIVE -> Icons.Outlined.LiveTv
    LibrarySection.MOVIES -> Icons.Outlined.Movie
    LibrarySection.SERIES -> Icons.Outlined.Tv
}

@Composable
private fun emptyTitle(section: LibrarySection, favoriteOnly: Boolean, search: String): String = when {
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
