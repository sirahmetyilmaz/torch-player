package com.recthor.torchplayer.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import com.recthor.torchplayer.R
import com.recthor.torchplayer.data.epg.EpgPolicy
import com.recthor.torchplayer.data.repository.PlaylistSyncState
import com.recthor.torchplayer.feature.epg.formatEpgRange
import com.recthor.torchplayer.feature.epg.formatEpgTime
import com.recthor.torchplayer.feature.source.syncStageText
import com.recthor.torchplayer.playback.LiveBrowseContext
import com.recthor.torchplayer.ui.components.PosterCard
import com.recthor.torchplayer.ui.platform.DeviceFormFactor
import com.recthor.torchplayer.ui.platform.LocalDeviceFormFactor
import com.recthor.torchplayer.ui.theme.AppDimensions
import com.recthor.torchplayer.ui.theme.AppSpacing
import com.recthor.torchplayer.ui.theme.TvDimensions

@Composable
fun ChannelLibraryScreen(
    viewModel: ChannelLibraryViewModel,
    section: LibrarySection,
    onChannelSelected: (Long, LiveBrowseContext) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isTv = LocalDeviceFormFactor.current == DeviceFormFactor.TELEVISION
    val posterWidth = if (isTv) TvDimensions.posterWidth else AppDimensions.posterWidth
    val categories by viewModel.arrangedCategories.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val favoriteOnly by viewModel.favoriteOnly.collectAsStateWithLifecycle()
    val contentCount by viewModel.contentCount.collectAsStateWithLifecycle()
    val syncState by viewModel.syncState.collectAsStateWithLifecycle()
    val channelSort by viewModel.channelSort.collectAsStateWithLifecycle()
    val channels = viewModel.channels.collectAsLazyPagingItems()
    val liveContext = if (search.isBlank()) LiveBrowseContext(selectedCategory, favoriteOnly) else LiveBrowseContext()

    CatalogLayout(
        icon = sectionIcon(section),
        title = sectionTitle(section),
        countText = sectionCountText(section, contentCount),
        search = search,
        searchLabel = sectionSearchLabel(section),
        onSearchChange = viewModel::setSearch,
        quickFilters = listOf(
            QuickFilter(
                "all",
                stringResource(R.string.all),
                !favoriteOnly && selectedCategory == null,
                viewModel::selectAll,
            ),
            QuickFilter("favorites", stringResource(R.string.favorites), favoriteOnly, viewModel::selectFavorites),
        ),
        categories = categories,
        onToggleCategoryPinned = viewModel::toggleCategoryPinned,
        onSetCategoryHidden = viewModel::setCategoryHidden,
        selectedCategoryId = selectedCategory,
        onCategorySelected = viewModel::selectCategory,
        channelSort = if (section == LibrarySection.LIVE) channelSort else null,
        onToggleSort = viewModel::toggleChannelSort,
        modifier = modifier,
        banner = { SyncBanner(syncState) },
    ) {
        Box(Modifier.fillMaxSize()) {
            if (section == LibrarySection.LIVE) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = AppSpacing.screen,
                        top = 4.dp,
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
                            val nextTitle = item.nextProgramTitle?.takeIf(String::isNotBlank)
                            val nextStart = item.nextProgramStart
                            LiveChannelRow(
                                name = item.name,
                                logoUrl = item.logoUrl,
                                isFavorite = item.isFavorite,
                                currentProgram = item.currentProgramTitle?.takeIf(String::isNotBlank),
                                currentRange = formatEpgRange(item.currentProgramStart, item.currentProgramEnd),
                                progress = EpgPolicy.progress(
                                    item.currentProgramStart,
                                    item.currentProgramEnd,
                                    System.currentTimeMillis(),
                                ),
                                nextProgram = if (nextTitle != null && nextStart != null) {
                                    stringResource(R.string.epg_next_program, nextTitle, formatEpgTime(nextStart))
                                } else {
                                    null
                                },
                                // The group is already visible in the category strip when one is selected.
                                fallbackSubtitle = item.groupName?.takeIf { selectedCategory == null && it.isNotBlank() },
                                onOpen = { onChannelSelected(item.id, liveContext) },
                                onFavorite = { viewModel.toggleFavorite(item) },
                            )
                        }
                    }
                    if (channels.loadState.append is LoadState.Loading) {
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
                        count = channels.itemCount,
                        key = { index -> channels[index]?.id ?: index },
                    ) { index ->
                        channels[index]?.let { item ->
                            PosterCard(
                                title = item.name,
                                imageUrl = item.logoUrl,
                                onClick = { onChannelSelected(item.id, LiveBrowseContext()) },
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
                    if (channels.loadState.append is LoadState.Loading) {
                        items(4) { CatalogLoadingBlock(Modifier.aspectRatio(0.68f)) }
                    }
                }
            }
            when {
                channels.loadState.refresh is LoadState.Loading && channels.itemCount == 0 ->
                    CatalogLoadingState(section, posterWidth)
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
}

@Composable
private fun SyncBanner(syncState: PlaylistSyncState) {
    when (syncState) {
        PlaylistSyncState.Connecting,
        is PlaylistSyncState.Reading,
        is PlaylistSyncState.UpdatingLibrary,
        -> StatusBanner(syncStageText(syncState), isError = false)
        is PlaylistSyncState.Failed -> StatusBanner(stringResource(R.string.saved_content_displayed), isError = true)
        else -> Unit
    }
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
