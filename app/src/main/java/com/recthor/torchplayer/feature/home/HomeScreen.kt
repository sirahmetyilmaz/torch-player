package com.recthor.torchplayer.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.recthor.torchplayer.R
import com.recthor.torchplayer.data.local.ContinueWatchingItem
import com.recthor.torchplayer.data.local.RecentLiveChannelItem
import com.recthor.torchplayer.data.local.SourceType
import com.recthor.torchplayer.feature.library.CatalogEntryContext
import com.recthor.torchplayer.feature.library.HomeCatalogTarget
import com.recthor.torchplayer.feature.library.homeCatalogContext
import com.recthor.torchplayer.playback.LiveBrowseContext
import com.recthor.torchplayer.playback.WatchProgressPolicy
import com.recthor.torchplayer.ui.components.Artwork
import com.recthor.torchplayer.ui.components.ChannelTile
import com.recthor.torchplayer.ui.components.OverlayIconSurface
import com.recthor.torchplayer.ui.components.PosterCard
import com.recthor.torchplayer.ui.components.SectionHeader
import com.recthor.torchplayer.ui.platform.DeviceFormFactor
import com.recthor.torchplayer.ui.platform.LocalDeviceFormFactor
import com.recthor.torchplayer.ui.platform.tvFocusVisual
import com.recthor.torchplayer.ui.theme.AppDimensions
import com.recthor.torchplayer.ui.theme.AppSpacing
import com.recthor.torchplayer.ui.theme.TorchColors
import com.recthor.torchplayer.ui.theme.TvDimensions
import kotlinx.coroutines.launch

/** What the hero banner at the top of home shows. */
private sealed interface HeroContent {
    val title: String
    val imageUrl: String?

    data class Resume(val item: ContinueWatchingItem) : HeroContent {
        override val title get() = item.title
        override val imageUrl get() = item.imageUrl
    }

    data class Featured(val item: HomePreviewItem) : HeroContent {
        override val title get() = item.name
        override val imageUrl get() = item.imageUrl
    }
}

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
    val myList by viewModel.myListItems.collectAsStateWithLifecycle()
    var pendingContinueWatchingRemoval by remember { mutableStateOf<ContinueWatchingItem?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val recentChannelRemovedMessage = stringResource(R.string.recent_channel_removed)
    val claimInitialFocus = { if (!initialFocusAssigned) { initialFocusAssigned = true; true } else false }
    val onFocused: (String) -> Unit = { focusedItemKey = it }

    val hero: HeroContent? = continueWatching.firstOrNull()?.let(HeroContent::Resume)
        ?: movies.firstOrNull()?.let(HeroContent::Featured)
        ?: series.firstOrNull()?.let(HeroContent::Featured)

    val isTv = formFactor == DeviceFormFactor.TELEVISION
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            // TV: top padding leaves room for the focus scale.
            contentPadding = PaddingValues(top = if (isTv) 20.dp else 4.dp, bottom = AppSpacing.section),
            verticalArrangement = Arrangement.spacedBy(if (isTv) 22.dp else 26.dp),
        ) {
            if (!isTv) item {
                Column(Modifier.padding(horizontal = AppSpacing.screen)) {
                    Text(
                        stringResource(R.string.home_welcome),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        stringResource(R.string.home_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            hero?.let { content ->
                item(key = "hero") {
                    HeroBanner(
                        content = content,
                        onOpen = {
                            when (content) {
                                is HeroContent.Resume -> onOpenContinueWatching(content.item)
                                is HeroContent.Featured -> onOpenItem(content.item, null)
                            }
                        },
                        modifier = homeFocusModifier("hero", focusedItemKey, onFocused, claimInitialFocus),
                    )
                }
            }
            if (continueWatching.isNotEmpty()) {
                item(key = "continue") {
                    ContinueWatchingSection(
                        items = continueWatching,
                        onOpen = onOpenContinueWatching,
                        onRemove = { pendingContinueWatchingRemoval = it },
                        focusedKey = focusedItemKey,
                        onFocused = onFocused,
                        claimInitialFocus = claimInitialFocus,
                    )
                }
            }
            if (myList.isNotEmpty()) {
                item(key = "my-list") {
                    PosterSection(
                        title = stringResource(R.string.my_list),
                        items = myList,
                        onShowAll = null,
                        onOpen = { onOpenItem(it, null) },
                        onFavorite = viewModel::toggleFavorite,
                        keyPrefix = "mylist",
                        focusedKey = focusedItemKey,
                        onFocused = onFocused,
                        claimInitialFocus = claimInitialFocus,
                    )
                }
            }
            if (favorites.isNotEmpty()) {
                item(key = "favorites") {
                    LiveSection(
                        title = stringResource(R.string.favorite_channels),
                        items = favorites,
                        onShowAll = {
                            onShowAll(homeCatalogContext(viewModel.profileId, sourceType, HomeCatalogTarget.FAVORITE_LIVE))
                        },
                        onOpen = { onOpenItem(it, LiveBrowseContext(favorites = true)) },
                        onFavorite = viewModel::toggleFavorite,
                        keyPrefix = "fav",
                        focusedKey = focusedItemKey,
                        onFocused = onFocused,
                        claimInitialFocus = claimInitialFocus,
                    )
                }
            }
            if (recentLiveChannels.isNotEmpty()) {
                item(key = "recent-live") {
                    RecentLiveChannelsSection(
                        items = recentLiveChannels,
                        onOpen = { channel ->
                            onOpenItem(
                                if (sourceType == SourceType.M3U) {
                                    HomePreviewItem.M3u(
                                        com.recthor.torchplayer.data.local.ChannelListItem(
                                            id = channel.contentId,
                                            providerKey = channel.channelKey,
                                            name = channel.name,
                                            groupName = null,
                                            logoUrl = channel.imageUrl,
                                            isFavorite = false,
                                        ),
                                        com.recthor.torchplayer.data.m3u.ContentType.LIVE,
                                    )
                                } else {
                                    HomePreviewItem.Live(
                                        com.recthor.torchplayer.data.local.XtreamLiveListItem(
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
                        onFocused = onFocused,
                        claimInitialFocus = claimInitialFocus,
                    )
                }
            }
            if (live.isNotEmpty()) {
                item(key = "live") {
                    LiveSection(
                        title = stringResource(R.string.live_tv),
                        items = live,
                        onShowAll = {
                            onShowAll(homeCatalogContext(viewModel.profileId, sourceType, HomeCatalogTarget.LIVE))
                        },
                        onOpen = { onOpenItem(it, LiveBrowseContext()) },
                        onFavorite = viewModel::toggleFavorite,
                        keyPrefix = "live",
                        focusedKey = focusedItemKey,
                        onFocused = onFocused,
                        claimInitialFocus = claimInitialFocus,
                    )
                }
            }
            if (movies.isNotEmpty()) {
                item(key = "movies") {
                    PosterSection(
                        title = stringResource(
                            if (sourceType == SourceType.XTREAM) R.string.recent_movies else R.string.movies,
                        ),
                        items = movies,
                        onShowAll = {
                            onShowAll(homeCatalogContext(viewModel.profileId, sourceType, HomeCatalogTarget.MOVIES))
                        },
                        onOpen = { onOpenItem(it, null) },
                        onFavorite = viewModel::toggleFavorite,
                        keyPrefix = "movie",
                        focusedKey = focusedItemKey,
                        onFocused = onFocused,
                        claimInitialFocus = claimInitialFocus,
                    )
                }
            }
            if (series.isNotEmpty()) {
                item(key = "series") {
                    PosterSection(
                        title = stringResource(
                            if (sourceType == SourceType.XTREAM) R.string.recent_series else R.string.series,
                        ),
                        items = series,
                        onShowAll = {
                            onShowAll(homeCatalogContext(viewModel.profileId, sourceType, HomeCatalogTarget.SERIES))
                        },
                        onOpen = { onOpenItem(it, null) },
                        onFavorite = viewModel::toggleFavorite,
                        keyPrefix = "series",
                        focusedKey = focusedItemKey,
                        onFocused = onFocused,
                        claimInitialFocus = claimInitialFocus,
                    )
                }
            }
            if (continueWatching.isEmpty() && recentLiveChannels.isEmpty() && live.isEmpty() &&
                movies.isEmpty() && series.isEmpty()
            ) {
                item { HomeEmptyState(Modifier.fillParentMaxHeight(0.7f)) }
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
private fun HeroBanner(content: HeroContent, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val isTv = LocalDeviceFormFactor.current == DeviceFormFactor.TELEVISION
    val height = if (isTv) TvDimensions.heroHeight else AppDimensions.heroHeight
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier
            .padding(horizontal = AppSpacing.screen)
            .fillMaxWidth()
            .height(height)
            .tvFocusVisual()
            .clip(shape)
            .clickable(onClick = onOpen),
    ) {
        // Blown-up, dimmed artwork as the backdrop.
        Artwork(
            content.imageUrl,
            content.title,
            Modifier.fillMaxSize().alpha(0.45f),
            shape = RoundedCornerShape(0.dp),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    listOf(TorchColors.Night, TorchColors.Night.copy(alpha = 0.75f), Color.Transparent),
                ),
            ),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color.Transparent, TorchColors.VioletDeep.copy(alpha = 0.35f))),
            ),
        )
        Row(
            Modifier.fillMaxSize().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Artwork(
                content.imageUrl,
                content.title,
                Modifier.fillMaxHeight().aspectRatio(0.68f),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = TorchColors.Violet.copy(alpha = 0.22f),
                    contentColor = TorchColors.Violet,
                ) {
                    Text(
                        stringResource(
                            if (content is HeroContent.Resume) R.string.continue_watching else R.string.featured,
                        ).uppercase(),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    content.title,
                    style = if (isTv) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (content is HeroContent.Resume) {
                    WatchProgressPolicy.progressFraction(content.item.positionMs, content.item.durationMs)?.let { p ->
                        Box(
                            Modifier
                                .fillMaxWidth(0.7f)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.2f)),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(p.coerceIn(0f, 1f))
                                    .background(TorchColors.Violet),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Surface(
                    shape = CircleShape,
                    color = Color.White,
                    contentColor = TorchColors.Night,
                ) {
                    Row(
                        Modifier.padding(start = 12.dp, end = 16.dp, top = 7.dp, bottom = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            stringResource(R.string.watch_now),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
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
    val isTv = LocalDeviceFormFactor.current == DeviceFormFactor.TELEVISION
    val posterWidth = if (isTv) TvDimensions.posterWidth else AppDimensions.posterWidth
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(stringResource(R.string.continue_watching))
        LazyRow(
            contentPadding = PaddingValues(horizontal = AppSpacing.screen),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.card),
        ) {
            items(items, key = { "continue-${it.contentType}-${it.contentId}" }) { item ->
                val key = "continue-${item.contentType}-${item.contentId}"
                val episodeLabel = if (item.seasonNumber != null && item.episodeNumber != null) {
                    stringResource(R.string.season_episode_short, item.seasonNumber, item.episodeNumber)
                } else {
                    null
                }
                PosterCard(
                    title = item.title,
                    imageUrl = item.imageUrl,
                    onClick = { onOpen(item) },
                    modifier = homeFocusModifier(key, focusedKey, onFocused, claimInitialFocus).width(posterWidth),
                    subtitle = item.secondaryTitle?.let { listOfNotNull(episodeLabel, it).joinToString(" · ") },
                    progress = WatchProgressPolicy.progressFraction(item.positionMs, item.durationMs),
                    overlay = if (isTv) {
                        null
                    } else {
                        {
                            IconButton(onClick = { onRemove(item) }, modifier = Modifier.align(Alignment.TopEnd)) {
                                OverlayIconSurface {
                                    Icon(
                                        Icons.Outlined.Close,
                                        contentDescription = stringResource(R.string.reset_watch_progress),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    },
                )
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
    val isTv = LocalDeviceFormFactor.current == DeviceFormFactor.TELEVISION
    val cardWidth = if (isTv) TvDimensions.liveCardWidth else AppDimensions.liveCardWidth
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(stringResource(R.string.recent_live_channels))
        LazyRow(
            contentPadding = PaddingValues(horizontal = AppSpacing.screen),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.card),
        ) {
            items(items, key = { "recent-live-${it.channelKey}" }) { item ->
                ChannelTile(
                    name = item.name,
                    logoUrl = item.imageUrl,
                    onClick = { onOpen(item) },
                    modifier = homeFocusModifier("recent-live-${item.channelKey}", focusedKey, onFocused, claimInitialFocus)
                        .width(cardWidth),
                    overlay = if (isTv) {
                        null
                    } else {
                        {
                            IconButton(onClick = { onRemove(item) }, modifier = Modifier.align(Alignment.TopEnd)) {
                                OverlayIconSurface {
                                    Icon(
                                        Icons.Outlined.Close,
                                        contentDescription = stringResource(R.string.remove_from_history),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    },
                )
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
    keyPrefix: String,
    focusedKey: String?,
    onFocused: (String) -> Unit,
    claimInitialFocus: () -> Boolean,
) {
    val isTv = LocalDeviceFormFactor.current == DeviceFormFactor.TELEVISION
    val cardWidth = if (isTv) TvDimensions.liveCardWidth else AppDimensions.liveCardWidth
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(title, actionLabel = stringResource(R.string.show_all), onAction = onShowAll)
        LazyRow(
            contentPadding = PaddingValues(horizontal = AppSpacing.screen),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.card),
        ) {
            items(items, key = { "$keyPrefix-${it.id}" }) { item ->
                ChannelTile(
                    name = item.name,
                    logoUrl = item.imageUrl,
                    onClick = { onOpen(item) },
                    modifier = homeFocusModifier("$keyPrefix-${item.id}", focusedKey, onFocused, claimInitialFocus)
                        .width(cardWidth),
                    overlay = if (isTv) null else ({ FavoriteOverlay(item, onFavorite) }),
                )
            }
        }
    }
}

@Composable
private fun PosterSection(
    title: String,
    items: List<HomePreviewItem>,
    onShowAll: (() -> Unit)?,
    onOpen: (HomePreviewItem) -> Unit,
    onFavorite: (HomePreviewItem) -> Unit,
    keyPrefix: String,
    focusedKey: String?,
    onFocused: (String) -> Unit,
    claimInitialFocus: () -> Boolean,
) {
    val isTv = LocalDeviceFormFactor.current == DeviceFormFactor.TELEVISION
    val posterWidth = if (isTv) TvDimensions.posterWidth else AppDimensions.posterWidth
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            title,
            actionLabel = onShowAll?.let { stringResource(R.string.show_all) },
            onAction = onShowAll,
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = AppSpacing.screen),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.card),
        ) {
            items(items, key = { "$keyPrefix-${it.javaClass.simpleName}-${it.id}" }) { item ->
                PosterCard(
                    title = item.name,
                    imageUrl = item.imageUrl,
                    onClick = { onOpen(item) },
                    modifier = homeFocusModifier("$keyPrefix-${item.id}", focusedKey, onFocused, claimInitialFocus)
                        .width(posterWidth),
                    overlay = if (isTv) null else ({ FavoriteOverlay(item, onFavorite) }),
                )
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.FavoriteOverlay(
    item: HomePreviewItem,
    onFavorite: (HomePreviewItem) -> Unit,
) {
    IconButton(onClick = { onFavorite(item) }, modifier = Modifier.align(Alignment.TopEnd)) {
        OverlayIconSurface {
            Icon(
                imageVector = if (item.isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                contentDescription = stringResource(
                    if (item.isFavorite) R.string.remove_from_favorites else R.string.add_to_favorites,
                ),
                tint = if (item.isFavorite) TorchColors.Pink else Color.White,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * TV focus restoration only. The cards draw their own focus visual, so this must not
 * add another one.
 */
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
        .onFocusChanged { if (it.hasFocus) onFocused(key) }
}

@Composable
private fun HomeEmptyState(modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(AppSpacing.screen),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Icon(Icons.Outlined.LiveTv, contentDescription = null, modifier = Modifier.padding(20.dp).size(40.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.library_not_synced), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.library_not_synced_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
