package com.iptvplayerrec.feature.home

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.iptvplayerrec.R
import com.iptvplayerrec.data.local.SourceType
import com.iptvplayerrec.data.local.ContinueWatchingItem
import com.iptvplayerrec.data.local.RecentLiveChannelItem
import com.iptvplayerrec.feature.library.CatalogEntryContext
import com.iptvplayerrec.feature.library.HomeCatalogTarget
import com.iptvplayerrec.feature.library.homeCatalogContext
import com.iptvplayerrec.ui.theme.AppDimensions
import com.iptvplayerrec.ui.theme.AppSpacing
import com.iptvplayerrec.ui.theme.TvDimensions
import com.iptvplayerrec.playback.LiveBrowseContext
import com.iptvplayerrec.playback.WatchProgressPolicy
import com.iptvplayerrec.ui.platform.DeviceFormFactor
import com.iptvplayerrec.ui.platform.LocalDeviceFormFactor
import com.iptvplayerrec.ui.platform.tvFocusVisual
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    sourceType: SourceType,
    onOpenItem: (HomePreviewItem, LiveBrowseContext?) -> Unit,
    onOpenContinueWatching: (ContinueWatchingItem) -> Unit,
    onShowAll: (CatalogEntryContext) -> Unit,
    modifier: Modifier = Modifier,
) {
    val formFactor = LocalDeviceFormFactor.current
    var focusedItemKey by rememberSaveable { mutableStateOf<String?>(null) }
    var initialFocusAssigned by rememberSaveable { mutableStateOf(false) }
    val live by viewModel.liveItems.collectAsStateWithLifecycle()
    val favorites by viewModel.favoriteLiveItems.collectAsStateWithLifecycle()
    val movies by viewModel.movieItems.collectAsStateWithLifecycle()
    val series by viewModel.seriesItems.collectAsStateWithLifecycle()
    val continueWatching by viewModel.continueWatching.collectAsStateWithLifecycle()
    val recentLiveChannels by viewModel.recentLiveChannels.collectAsStateWithLifecycle()
    var pendingContinueWatchingRemoval by remember { mutableStateOf<ContinueWatchingItem?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val recentChannelRemovedMessage = stringResource(R.string.recent_channel_removed)

    val isTv = formFactor == DeviceFormFactor.TELEVISION
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            // TV: top padding leaves room for the focus scale; the welcome copy is omitted so
            // the first content row is visible immediately.
            contentPadding = PaddingValues(top = if (isTv) 20.dp else 0.dp, bottom = AppSpacing.section),
            verticalArrangement = Arrangement.spacedBy(if (isTv) 18.dp else AppSpacing.section),
        ) {
        if (!isTv) item {
            Column(Modifier.padding(horizontal = AppSpacing.screen, vertical = AppSpacing.compact)) {
                Text(stringResource(R.string.home_welcome), style = MaterialTheme.typography.headlineSmall)
                Text(
                    stringResource(R.string.home_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (continueWatching.isNotEmpty()) {
            item {
                ContinueWatchingSection(
                    items = continueWatching,
                    onOpen = onOpenContinueWatching,
                    onRemove = { pendingContinueWatchingRemoval = it },
                    focusedKey = focusedItemKey,
                    onFocused = { focusedItemKey = it },
                    claimInitialFocus = { if (!initialFocusAssigned) { initialFocusAssigned = true; true } else false },
                )
            }
        }
        if (recentLiveChannels.isNotEmpty()) {
            item {
                RecentLiveChannelsSection(
                    items = recentLiveChannels,
                    onOpen = { channel ->
                        onOpenItem(
                            if (sourceType == SourceType.M3U) {
                                HomePreviewItem.M3u(
                                    com.iptvplayerrec.data.local.ChannelListItem(
                                        id = channel.contentId,
                                        providerKey = channel.channelKey,
                                        name = channel.name,
                                        groupName = null,
                                        logoUrl = channel.imageUrl,
                                        isFavorite = false,
                                    ),
                                    com.iptvplayerrec.data.m3u.ContentType.LIVE,
                                )
                            } else {
                                HomePreviewItem.Live(
                                    com.iptvplayerrec.data.local.XtreamLiveListItem(
                                        providerStreamId = channel.contentId,
                                        name = channel.name,
                                        imageUrl = channel.imageUrl,
                                        isFavorite = false,
                                    ),
                                )
                            },
                            LiveBrowseContext(),
                        )
                    },
                    onRemove = { channel ->
                        viewModel.removeRecentLiveChannel(channel)
                        scope.launch { snackbarHostState.showSnackbar(recentChannelRemovedMessage) }
                    },
                    focusedKey = focusedItemKey,
                    onFocused = { focusedItemKey = it },
                    claimInitialFocus = { if (!initialFocusAssigned) { initialFocusAssigned = true; true } else false },
                )
            }
        }
        if (live.isNotEmpty()) {
            item {
                LiveSection(
                    title = stringResource(R.string.live_tv),
                    items = live,
                    onShowAll = {
                        onShowAll(homeCatalogContext(viewModel.profileId, sourceType, HomeCatalogTarget.LIVE))
                    },
                    onOpen = { onOpenItem(it, LiveBrowseContext()) },
                    onFavorite = viewModel::toggleFavorite,
                    focusedKey = focusedItemKey,
                    onFocused = { focusedItemKey = it },
                    claimInitialFocus = { if (!initialFocusAssigned) { initialFocusAssigned = true; true } else false },
                )
            }
        }
        if (favorites.isNotEmpty()) {
            item {
                LiveSection(
                    title = stringResource(R.string.favorite_channels),
                    items = favorites,
                    onShowAll = {
                        onShowAll(homeCatalogContext(viewModel.profileId, sourceType, HomeCatalogTarget.FAVORITE_LIVE))
                    },
                    onOpen = { onOpenItem(it, LiveBrowseContext(favorites = true)) },
                    onFavorite = viewModel::toggleFavorite,
                    focusedKey = focusedItemKey,
                    onFocused = { focusedItemKey = it },
                    claimInitialFocus = { if (!initialFocusAssigned) { initialFocusAssigned = true; true } else false },
                )
            }
        }
        if (movies.isNotEmpty()) {
            item {
                PosterSection(
                    title = stringResource(
                        if (sourceType == SourceType.XTREAM) R.string.recent_movies else R.string.movies,
                    ),
                    icon = { Icon(Icons.Outlined.Movie, contentDescription = null) },
                    items = movies,
                    onShowAll = {
                        onShowAll(homeCatalogContext(viewModel.profileId, sourceType, HomeCatalogTarget.MOVIES))
                    },
                    onOpen = { onOpenItem(it, null) },
                    onFavorite = viewModel::toggleFavorite,
                    focusedKey = focusedItemKey,
                    onFocused = { focusedItemKey = it },
                    claimInitialFocus = { if (!initialFocusAssigned) { initialFocusAssigned = true; true } else false },
                )
            }
        }
        if (series.isNotEmpty()) {
            item {
                PosterSection(
                    title = stringResource(
                        if (sourceType == SourceType.XTREAM) R.string.recent_series else R.string.series,
                    ),
                    icon = { Icon(Icons.Outlined.Tv, contentDescription = null) },
                    items = series,
                    onShowAll = {
                        onShowAll(homeCatalogContext(viewModel.profileId, sourceType, HomeCatalogTarget.SERIES))
                    },
                    onOpen = { onOpenItem(it, null) },
                    onFavorite = viewModel::toggleFavorite,
                    focusedKey = focusedItemKey,
                    onFocused = { focusedItemKey = it },
                    claimInitialFocus = { if (!initialFocusAssigned) { initialFocusAssigned = true; true } else false },
                )
            }
        }
        if (continueWatching.isEmpty() && recentLiveChannels.isEmpty() && live.isEmpty() && movies.isEmpty() && series.isEmpty()) {
            item {
                HomeEmptyState(Modifier.fillParentMaxHeight(0.7f))
            }
        }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
    pendingContinueWatchingRemoval?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingContinueWatchingRemoval = null },
            title = { Text(stringResource(R.string.dismiss_continue_watching_title)) },
            text = { Text(stringResource(R.string.dismiss_continue_watching_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.dismissContinueWatching(item)
                        pendingContinueWatchingRemoval = null
                    },
                ) { Text(stringResource(R.string.remove)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingContinueWatchingRemoval = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun ContinueWatchingSection(
    items: List<ContinueWatchingItem>,
    onOpen: (ContinueWatchingItem) -> Unit,
    onRemove: (ContinueWatchingItem) -> Unit,
    focusedKey: String?,
    onFocused: (String) -> Unit,
    claimInitialFocus: () -> Boolean,
) {
    val formFactor = LocalDeviceFormFactor.current
    val posterWidth = if (formFactor == DeviceFormFactor.TELEVISION) TvDimensions.posterWidth else AppDimensions.posterWidth
    Row(
        Modifier.fillMaxWidth().padding(horizontal = AppSpacing.screen),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.PlayArrow, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(
            stringResource(R.string.continue_watching),
            style = MaterialTheme.typography.titleLarge,
        )
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = AppSpacing.screen),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.card),
    ) {
        items(items, key = { "continue-${it.contentType}-${it.contentId}" }) { item ->
            val key = "continue-${item.contentType}-${item.contentId}"
            Column(
                homeFocusModifier(key, focusedKey, onFocused, claimInitialFocus)
                    .width(posterWidth)
                    .clickable { onOpen(item) },
            ) {
                Box {
                    MediaImage(
                        item.imageUrl,
                        item.title,
                        Modifier.fillMaxWidth().aspectRatio(0.68f),
                        ContentScale.Crop,
                    )
                    if (formFactor != DeviceFormFactor.TELEVISION) IconButton(
                        onClick = { onRemove(item) },
                        modifier = Modifier.align(Alignment.TopEnd),
                    ) {
                        Surface(
                            shape = MaterialTheme.shapes.extraLarge,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                        ) {
                            Icon(
                                Icons.Outlined.Close,
                                contentDescription = stringResource(R.string.reset_watch_progress),
                                modifier = Modifier.padding(7.dp).size(18.dp),
                            )
                        }
                    }
                }
                WatchProgressPolicy.progressFraction(item.positionMs, item.durationMs)?.let { progress ->
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().padding(top = 5.dp).height(3.dp),
                    )
                }
                Text(
                    item.title,
                    modifier = Modifier.padding(top = 7.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                )
                item.secondaryTitle?.let { secondary ->
                    val episodeLabel = if (item.seasonNumber != null && item.episodeNumber != null) {
                        stringResource(R.string.season_episode_short, item.seasonNumber, item.episodeNumber)
                    } else {
                        null
                    }
                    Text(
                        listOfNotNull(episodeLabel, secondary).joinToString(" · "),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentLiveChannelsSection(
    items: List<RecentLiveChannelItem>,
    onOpen: (RecentLiveChannelItem) -> Unit,
    onRemove: (RecentLiveChannelItem) -> Unit,
    focusedKey: String?,
    onFocused: (String) -> Unit,
    claimInitialFocus: () -> Boolean,
) {
    val formFactor = LocalDeviceFormFactor.current
    val cardWidth = if (formFactor == DeviceFormFactor.TELEVISION) TvDimensions.liveCardWidth else 236.dp
    val logoSize = if (formFactor == DeviceFormFactor.TELEVISION) TvDimensions.liveLogo else AppDimensions.liveLogo
    Row(
        Modifier.fillMaxWidth().padding(horizontal = AppSpacing.screen),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.LiveTv, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(
            stringResource(R.string.recent_live_channels),
            style = MaterialTheme.typography.titleLarge,
        )
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = AppSpacing.screen),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.card),
    ) {
        items(items, key = { "recent-live-${it.channelKey}" }) { item ->
            Surface(
                modifier = homeFocusModifier("recent-live-${item.channelKey}", focusedKey, onFocused, claimInitialFocus)
                    .width(cardWidth).clickable { onOpen(item) },
                shape = RoundedCornerShape(AppDimensions.cardRadius),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Row(Modifier.padding(AppSpacing.card), verticalAlignment = Alignment.CenterVertically) {
                    MediaImage(item.imageUrl, item.name, Modifier.size(logoSize), ContentScale.Fit)
                    Spacer(Modifier.width(AppSpacing.card))
                    Text(
                        item.name,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (formFactor != DeviceFormFactor.TELEVISION) IconButton(onClick = { onRemove(item) }) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.remove_from_history),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveSection(
    title: String,
    items: List<HomePreviewItem>,
    onShowAll: () -> Unit,
    onOpen: (HomePreviewItem) -> Unit,
    onFavorite: (HomePreviewItem) -> Unit,
    focusedKey: String?,
    onFocused: (String) -> Unit,
    claimInitialFocus: () -> Boolean,
) {
    val formFactor = LocalDeviceFormFactor.current
    val cardWidth = if (formFactor == DeviceFormFactor.TELEVISION) TvDimensions.liveCardWidth else 236.dp
    val logoSize = if (formFactor == DeviceFormFactor.TELEVISION) TvDimensions.liveLogo else AppDimensions.liveLogo
    HomeSectionHeader(title, onShowAll, { Icon(Icons.Outlined.LiveTv, contentDescription = null) })
    LazyRow(
        contentPadding = PaddingValues(horizontal = AppSpacing.screen),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.card),
    ) {
        items(items, key = { "live-${it.id}" }) { item ->
            Surface(
                modifier = homeFocusModifier("live-${item.id}", focusedKey, onFocused, claimInitialFocus)
                    .width(cardWidth).clickable { onOpen(item) },
                shape = RoundedCornerShape(AppDimensions.cardRadius),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Row(Modifier.padding(AppSpacing.card), verticalAlignment = Alignment.CenterVertically) {
                    MediaImage(item.imageUrl, item.name, Modifier.size(logoSize), ContentScale.Fit)
                    Spacer(Modifier.width(AppSpacing.card))
                    Text(
                        item.name,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (formFactor != DeviceFormFactor.TELEVISION) FavoriteButton(item, onFavorite)
                }
            }
        }
    }
}

@Composable
private fun PosterSection(
    title: String,
    icon: @Composable () -> Unit,
    items: List<HomePreviewItem>,
    onShowAll: () -> Unit,
    onOpen: (HomePreviewItem) -> Unit,
    onFavorite: (HomePreviewItem) -> Unit,
    focusedKey: String?,
    onFocused: (String) -> Unit,
    claimInitialFocus: () -> Boolean,
) {
    val formFactor = LocalDeviceFormFactor.current
    val posterWidth = if (formFactor == DeviceFormFactor.TELEVISION) TvDimensions.posterWidth else AppDimensions.posterWidth
    HomeSectionHeader(title, onShowAll, icon)
    LazyRow(
        contentPadding = PaddingValues(horizontal = AppSpacing.screen),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.card),
    ) {
        items(items, key = { "poster-${it.id}" }) { item ->
            Column(
                homeFocusModifier("poster-${item.id}", focusedKey, onFocused, claimInitialFocus)
                    .width(posterWidth).clickable { onOpen(item) },
            ) {
                Box {
                    MediaImage(
                        item.imageUrl,
                        item.name,
                        Modifier.fillMaxWidth().aspectRatio(0.68f),
                        ContentScale.Crop,
                    )
                    if (formFactor != DeviceFormFactor.TELEVISION) Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                        FavoriteButton(item, onFavorite)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    item.name,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                )
            }
        }
    }
}

@Composable
private fun homeFocusModifier(
    key: String,
    focusedKey: String?,
    onFocused: (String) -> Unit,
    claimInitialFocus: () -> Boolean,
): Modifier {
    if (LocalDeviceFormFactor.current != DeviceFormFactor.TELEVISION) return Modifier
    val requester = remember(key) { FocusRequester() }
    LaunchedEffect(key, focusedKey) {
        if (focusedKey == key || (focusedKey == null && claimInitialFocus())) requester.requestFocus()
    }
    return Modifier
        .focusRequester(requester)
        .onFocusChanged { if (it.isFocused) onFocused(key) }
        .tvFocusVisual()
}

@Composable
private fun HomeSectionHeader(title: String, onShowAll: () -> Unit, icon: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = AppSpacing.screen),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Spacer(Modifier.width(8.dp))
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        TextButton(onClick = onShowAll, modifier = Modifier.tvFocusVisual()) { Text(stringResource(R.string.show_all)) }
    }
}

@Composable
private fun FavoriteButton(item: HomePreviewItem, onFavorite: (HomePreviewItem) -> Unit) {
    IconButton(onClick = { onFavorite(item) }) {
        Icon(
            imageVector = if (item.isFavorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
            contentDescription = stringResource(
                if (item.isFavorite) R.string.remove_from_favorites else R.string.add_to_favorites,
            ),
            tint = if (item.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MediaImage(
    imageUrl: String?,
    name: String,
    modifier: Modifier,
    contentScale: ContentScale,
) {
    Box(
        modifier.clip(RoundedCornerShape(AppDimensions.cardRadius))
            .background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center,
    ) {
        if (!imageUrl.isNullOrBlank()) {
            AsyncImage(
                model = imageUrl,
                contentDescription = stringResource(R.string.content_image, name),
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale,
            )
        } else {
            Text(name.take(1).uppercase(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun HomeEmptyState(modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(AppSpacing.screen),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Outlined.LiveTv, contentDescription = null, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.library_not_synced), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.library_not_synced_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
