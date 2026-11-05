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
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import com.iptvplayerrec.R
import com.iptvplayerrec.data.local.ChannelListItem
import com.iptvplayerrec.data.epg.EpgPolicy
import com.iptvplayerrec.feature.epg.formatEpgRange
import com.iptvplayerrec.feature.epg.formatEpgTime
import com.iptvplayerrec.data.repository.PlaylistSyncState
import com.iptvplayerrec.feature.source.syncStageText
import com.iptvplayerrec.ui.theme.AppDimensions
import com.iptvplayerrec.ui.theme.AppSpacing
import com.iptvplayerrec.ui.theme.TvDimensions
import com.iptvplayerrec.playback.LiveBrowseContext
import com.iptvplayerrec.ui.platform.DeviceFormFactor
import com.iptvplayerrec.ui.platform.LocalDeviceFormFactor
import com.iptvplayerrec.ui.platform.tvFocusVisual

@Composable
fun ChannelLibraryScreen(
    viewModel: ChannelLibraryViewModel,
    section: LibrarySection,
    onChannelSelected: (Long, LiveBrowseContext) -> Unit,
    modifier: Modifier = Modifier,
) {
    val formFactor = LocalDeviceFormFactor.current
    val isTv = formFactor == DeviceFormFactor.TELEVISION
    val posterWidth = if (isTv) TvDimensions.posterWidth else AppDimensions.posterWidth
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val favoriteOnly by viewModel.favoriteOnly.collectAsStateWithLifecycle()
    val contentCount by viewModel.contentCount.collectAsStateWithLifecycle()
    val syncState by viewModel.syncState.collectAsStateWithLifecycle()
    val channels = viewModel.channels.collectAsLazyPagingItems()
    var categorySelectorOpen by rememberSaveable { mutableStateOf(false) }
    val liveContext = if (search.isBlank()) {
        LiveBrowseContext(selectedCategory, favoriteOnly)
    } else {
        LiveBrowseContext()
    }

    Column(modifier.fillMaxSize()) {
        if (isTv) {
            val selectedName = categories.firstOrNull { it.name == selectedCategory }?.name
            TvCatalogToolbar(
                icon = sectionIcon(section),
                title = sectionTitle(section),
                countText = sectionCountText(section, contentCount),
                search = search,
                searchLabel = sectionSearchLabel(section),
                onSearchChange = viewModel::setSearch,
            ) {
                FilterChip(
                    selected = !favoriteOnly && selectedCategory == null,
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
                FilterChip(
                    selected = selectedName != null,
                    onClick = { categorySelectorOpen = true },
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
        } else Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.18f),
        ) {
            Column {
                CatalogHeader(section, contentCount)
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
                        selected = !favoriteOnly && selectedCategory == null,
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
                    val selectedName = categories.firstOrNull { it.name == selectedCategory }?.name
                    FilterChip(
                        selected = selectedName != null,
                        onClick = { categorySelectorOpen = true },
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
            }
        }
        SyncBanner(syncState)
        Box(Modifier.fillMaxSize()) {
            if (section == LibrarySection.LIVE) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = AppSpacing.screen,
                        top = AppSpacing.compact,
                        end = AppSpacing.screen,
                        bottom = AppSpacing.section,
                    ),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.compact),
                ) {
                    items(
                        count = channels.itemCount,
                        key = { index -> channels[index]?.id ?: index },
                    ) { index ->
                        channels[index]?.let { item ->
                            M3uLiveRow(item, { onChannelSelected(item.id, liveContext) }) {
                                viewModel.toggleFavorite(item)
                            }
                        }
                    }
                    if (channels.loadState.append is LoadState.Loading) {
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
                        count = channels.itemCount,
                        key = { index -> channels[index]?.id ?: index },
                    ) { index ->
                        channels[index]?.let { item ->
                            M3uPosterCard(item, { onChannelSelected(item.id, LiveBrowseContext()) }) {
                                viewModel.toggleFavorite(item)
                            }
                        }
                    }
                    if (channels.loadState.append is LoadState.Loading) {
                        items(4) { CatalogLoadingBlock(Modifier.aspectRatio(0.68f)) }
                    }
                }
            }
            when {
                channels.loadState.refresh is LoadState.Loading && channels.itemCount == 0 ->
                    CatalogLoadingState(section)
                channels.loadState.refresh is LoadState.Error && channels.itemCount == 0 ->
                    CatalogEmptyState(
                        icon = sectionIcon(section),
                        title = stringResource(R.string.error_channel_list),
                        description = stringResource(R.string.empty_state_description),
                        action = stringResource(R.string.retry),
                        onAction = channels::retry,
                    )
                channels.itemCount == 0 -> CatalogEmptyState(
                    icon = sectionIcon(section),
                    title = emptyTitle(section, favoriteOnly, search),
                    description = stringResource(R.string.empty_state_description),
                )
            }
        }
    }
    if (categorySelectorOpen) {
        CategorySelectorSheet(
            categories = categories.map { CategorySelectorItem(it.name, it.name, it.channelCount) },
            selectedId = selectedCategory,
            onSelected = {
                viewModel.selectCategory(it.id)
                categorySelectorOpen = false
            },
            onDismiss = { categorySelectorOpen = false },
        )
    }
}

@Composable
internal fun CatalogHeader(section: LibrarySection, count: Int) {
    Row(
        Modifier.padding(horizontal = AppSpacing.screen, vertical = AppSpacing.card),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Icon(
            sectionIcon(section),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(28.dp),
        )
        Column(Modifier.padding(start = AppSpacing.card)) {
            Text(sectionTitle(section), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(
                sectionCountText(section, count),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SyncBanner(syncState: PlaylistSyncState) {
    when (syncState) {
        PlaylistSyncState.Connecting,
        is PlaylistSyncState.Reading,
        is PlaylistSyncState.UpdatingLibrary,
        -> Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.screen, vertical = 4.dp),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Text(syncStageText(syncState), Modifier.padding(12.dp))
        }
        is PlaylistSyncState.Failed -> Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.screen, vertical = 4.dp),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.errorContainer,
        ) {
            Text(stringResource(R.string.saved_content_displayed), Modifier.padding(12.dp))
        }
        else -> Unit
    }
}

@Composable
private fun M3uLiveRow(item: ChannelListItem, onOpen: () -> Unit, onFavorite: () -> Unit) {
    val isTv = LocalDeviceFormFactor.current == DeviceFormFactor.TELEVISION
    Surface(
        modifier = Modifier.tvFocusVisual().fillMaxWidth().clickable(onClick = onOpen),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            CatalogImage(item.logoUrl, item.name, Modifier.size(AppDimensions.liveLogo), ContentScale.Fit)
            Spacer(Modifier.width(AppSpacing.card))
            Column(Modifier.weight(1f)) {
                Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                val currentTitle = item.currentProgramTitle?.takeIf(String::isNotBlank)
                if (currentTitle != null) {
                    val timeRange = formatEpgRange(item.currentProgramStart, item.currentProgramEnd)
                    Text(
                        listOfNotNull(currentTitle, timeRange).joinToString(" · "),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    EpgPolicy.progress(
                        item.currentProgramStart,
                        item.currentProgramEnd,
                        System.currentTimeMillis(),
                    )?.let { progress ->
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(3.dp),
                        )
                    }
                    val nextTitle = item.nextProgramTitle?.takeIf(String::isNotBlank)
                    val nextStart = item.nextProgramStart
                    if (nextTitle != null && nextStart != null) {
                        Text(
                            stringResource(R.string.epg_next_program, nextTitle, formatEpgTime(nextStart)),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else item.groupName?.takeIf(String::isNotBlank)?.let {
                    Text(
                        it,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (!isTv) CatalogFavoriteButton(item.isFavorite, onFavorite)
        }
    }
}

@Composable
private fun M3uPosterCard(item: ChannelListItem, onOpen: () -> Unit, onFavorite: () -> Unit) {
    val isTv = LocalDeviceFormFactor.current == DeviceFormFactor.TELEVISION
    Column(Modifier.tvFocusVisual().fillMaxWidth().clickable(onClick = onOpen)) {
        Box {
            CatalogImage(item.logoUrl, item.name, Modifier.fillMaxWidth().aspectRatio(0.68f))
            if (!isTv) Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                CatalogFavoriteButton(item.isFavorite, onFavorite)
            }
        }
        Text(
            item.name,
            modifier = Modifier.padding(top = 8.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleSmall,
        )
    }
}

@Composable
private fun CatalogLoadingState(section: LibrarySection) {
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
internal fun sectionTitle(section: LibrarySection): String = stringResource(
    when (section) {
        LibrarySection.LIVE -> R.string.live_tv
        LibrarySection.MOVIES -> R.string.movies
        LibrarySection.SERIES -> R.string.series
    },
)

@Composable
internal fun sectionCountText(section: LibrarySection, count: Int): String = when (section) {
    LibrarySection.LIVE -> pluralStringResource(R.plurals.live_content_count, count, count)
    LibrarySection.MOVIES -> pluralStringResource(R.plurals.movie_content_count, count, count)
    LibrarySection.SERIES -> pluralStringResource(R.plurals.series_content_count, count, count)
}

@Composable
internal fun sectionSearchLabel(section: LibrarySection): String = stringResource(
    when (section) {
        LibrarySection.LIVE -> R.string.search_channels
        LibrarySection.MOVIES -> R.string.search_movies
        LibrarySection.SERIES -> R.string.search_series
    },
)

@Composable
private fun emptyTitle(section: LibrarySection, favoriteOnly: Boolean, search: String): String = when {
    favoriteOnly -> stringResource(R.string.no_favorites_title)
    search.isNotBlank() -> stringResource(R.string.no_search_results)
    section == LibrarySection.LIVE -> stringResource(R.string.no_live_in_category)
    section == LibrarySection.MOVIES -> stringResource(R.string.no_movies_in_category)
    else -> stringResource(R.string.no_series_in_category)
}
