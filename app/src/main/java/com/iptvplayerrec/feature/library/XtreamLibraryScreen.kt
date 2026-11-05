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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.iptvplayerrec.data.epg.EpgPolicy
import com.iptvplayerrec.feature.epg.formatEpgRange
import com.iptvplayerrec.feature.epg.formatEpgTime
import com.iptvplayerrec.data.repository.XtreamSyncStage
import com.iptvplayerrec.ui.theme.AppDimensions
import com.iptvplayerrec.ui.theme.AppSpacing
import com.iptvplayerrec.ui.theme.TvDimensions
import com.iptvplayerrec.playback.LiveBrowseContext
import com.iptvplayerrec.ui.platform.DeviceFormFactor
import com.iptvplayerrec.ui.platform.LocalDeviceFormFactor
import com.iptvplayerrec.ui.platform.tvFocusVisual

@Composable
fun XtreamLibraryScreen(
    viewModel: XtreamLibraryViewModel,
    section: LibrarySection,
    onLiveSelected: (Long, LiveBrowseContext) -> Unit,
    onMovieSelected: (Long) -> Unit,
    onSeriesSelected: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val formFactor = LocalDeviceFormFactor.current
    val isTv = formFactor == DeviceFormFactor.TELEVISION
    val posterWidth = if (isTv) TvDimensions.posterWidth else AppDimensions.posterWidth
    val category by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    val favoriteOnly by viewModel.favoriteOnly.collectAsStateWithLifecycle()
    val recentlyAddedOnly by viewModel.recentlyAddedOnly.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val count by viewModel.contentCount.collectAsStateWithLifecycle()
    val syncStage by viewModel.syncStage.collectAsStateWithLifecycle()
    val content = viewModel.items.collectAsLazyPagingItems()
    var categorySelectorOpen by rememberSaveable { mutableStateOf(false) }
    val liveContext = if (search.isBlank()) LiveBrowseContext(category, favoriteOnly) else LiveBrowseContext()

    val selectedCategoryName = categories.firstOrNull { it.providerCategoryId == category }?.name

    Column(modifier.fillMaxSize()) {
        if (isTv) {
            TvCatalogToolbar(
                icon = sectionIcon(section),
                title = sectionTitle(section),
                countText = sectionCountText(section, count),
                search = search,
                searchLabel = sectionSearchLabel(section),
                onSearchChange = viewModel::setSearch,
            ) {
                FilterChip(
                    selected = !favoriteOnly && !recentlyAddedOnly && category == null,
                    onClick = viewModel::selectAll,
                    label = { Text(stringResource(R.string.all)) },
                    modifier = Modifier.tvFocusVisual(),
                )
                FilterChip(
                    selected = favoriteOnly,
                    onClick = viewModel::selectFavorites,
                    label = { Text(stringResource(R.string.favorites)) },
                    modifier = Modifier.tvFocusVisual(),
                )
                if (section != LibrarySection.LIVE) {
                    FilterChip(
                        selected = recentlyAddedOnly,
                        onClick = viewModel::selectRecentlyAdded,
                        label = { Text(stringResource(R.string.recently_added)) },
                        modifier = Modifier.tvFocusVisual(),
                    )
                }
                CategoryFilterChip(selectedName = selectedCategoryName, onClick = { categorySelectorOpen = true })
            }
        } else Surface(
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
                Row(
                    modifier = Modifier.padding(horizontal = AppSpacing.screen, vertical = AppSpacing.compact),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.compact),
                ) {
                    FilterChip(
                        selected = !favoriteOnly && !recentlyAddedOnly && category == null,
                        onClick = viewModel::selectAll,
                        label = { Text(stringResource(R.string.all)) },
                        modifier = Modifier.tvFocusVisual(),
                    )
                    FilterChip(
                        selected = favoriteOnly,
                        onClick = viewModel::selectFavorites,
                        label = { Text(stringResource(R.string.favorites)) },
                        modifier = Modifier.tvFocusVisual(),
                    )
                    if (section != LibrarySection.LIVE) {
                        FilterChip(
                            selected = recentlyAddedOnly,
                            onClick = viewModel::selectRecentlyAdded,
                            label = { Text(stringResource(R.string.recently_added)) },
                            modifier = Modifier.tvFocusVisual(),
                        )
                    }
                    if (section == LibrarySection.LIVE) {
                        CategoryFilterChip(
                            selectedName = categories.firstOrNull { it.providerCategoryId == category }?.name,
                            onClick = { categorySelectorOpen = true },
                        )
                    }
                }
                if (section != LibrarySection.LIVE) {
                    Row(
                        modifier = Modifier.padding(
                            start = AppSpacing.screen,
                            end = AppSpacing.screen,
                            bottom = AppSpacing.compact,
                        ),
                    ) {
                        CategoryFilterChip(
                            selectedName = categories.firstOrNull { it.providerCategoryId == category }?.name,
                            onClick = { categorySelectorOpen = true },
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
                    columns = GridCells.Adaptive(posterWidth),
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
    if (categorySelectorOpen) {
        CategorySelectorSheet(
            categories = categories.map { CategorySelectorItem(it.providerCategoryId, it.name, it.contentCount) },
            selectedId = category,
            onSelected = {
                viewModel.selectCategory(it.id)
                categorySelectorOpen = false
            },
            onDismiss = { categorySelectorOpen = false },
        )
    }
}

@Composable
private fun CategoryFilterChip(selectedName: String?, onClick: () -> Unit) {
    FilterChip(
        selected = selectedName != null,
        onClick = onClick,
        modifier = Modifier.tvFocusVisual().widthIn(max = 180.dp),
        label = {
            Text(
                selectedName ?: stringResource(R.string.categories),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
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
    val isTv = LocalDeviceFormFactor.current == DeviceFormFactor.TELEVISION
    Surface(
        modifier = Modifier.tvFocusVisual().fillMaxWidth().clickable(onClick = onOpen),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            CatalogImage(item.imageUrl, item.name, Modifier.size(AppDimensions.liveLogo), ContentScale.Fit)
            Spacer(Modifier.width(AppSpacing.card))
            Column(Modifier.weight(1f)) {
                Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                val currentTitle = item.value.currentProgramTitle?.takeIf(String::isNotBlank)
                if (currentTitle != null) {
                    Text(
                        listOfNotNull(
                            currentTitle,
                            formatEpgRange(item.value.currentProgramStart, item.value.currentProgramEnd),
                        ).joinToString(" · "),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    EpgPolicy.progress(
                        item.value.currentProgramStart,
                        item.value.currentProgramEnd,
                        System.currentTimeMillis(),
                    )?.let { progress ->
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(3.dp),
                        )
                    }
                    val nextTitle = item.value.nextProgramTitle?.takeIf(String::isNotBlank)
                    val nextStart = item.value.nextProgramStart
                    if (nextTitle != null && nextStart != null) {
                        Text(
                            stringResource(R.string.epg_next_program, nextTitle, formatEpgTime(nextStart)),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (!isTv) CatalogFavoriteButton(item.isFavorite, onFavorite)
        }
    }
}

@Composable
private fun XtreamPosterCard(item: XtreamLibraryItem, onOpen: () -> Unit, onFavorite: () -> Unit) {
    val isTv = LocalDeviceFormFactor.current == DeviceFormFactor.TELEVISION
    Column(Modifier.tvFocusVisual().fillMaxWidth().clickable(onClick = onOpen)) {
        Box {
            CatalogImage(item.imageUrl, item.name, Modifier.fillMaxWidth().aspectRatio(0.68f))
            if (!isTv) Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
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
