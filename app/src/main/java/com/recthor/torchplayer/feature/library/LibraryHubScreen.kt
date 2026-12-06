package com.recthor.torchplayer.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.recthor.torchplayer.R
import com.recthor.torchplayer.data.local.PlaylistProfileEntity
import com.recthor.torchplayer.data.local.ContinueWatchingItem
import com.recthor.torchplayer.data.local.SourceType
import com.recthor.torchplayer.feature.home.HomePreviewItem
import com.recthor.torchplayer.feature.home.HomeScreen
import com.recthor.torchplayer.feature.home.HomeViewModel
import com.recthor.torchplayer.playback.LiveBrowseContext
import com.recthor.torchplayer.ui.platform.DeviceFormFactor
import com.recthor.torchplayer.ui.platform.LocalDeviceFormFactor
import com.recthor.torchplayer.ui.platform.tvFocusVisual

enum class MainDestination {
    HOME,
    LIVE,
    MOVIES,
    SERIES,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryHubScreen(
    profile: PlaylistProfileEntity,
    profiles: List<PlaylistProfileEntity>,
    homeViewModel: HomeViewModel,
    channelViewModel: ChannelLibraryViewModel?,
    xtreamViewModel: XtreamLibraryViewModel?,
    searchViewModel: com.recthor.torchplayer.feature.search.GlobalSearchViewModel,
    guideViewModel: com.recthor.torchplayer.feature.epg.EpgGuideViewModel,
    onProfileSelected: (Long) -> Unit,
    onManageSources: () -> Unit,
    onM3uSelected: (Long, LiveBrowseContext) -> Unit,
    onXtreamLiveSelected: (Long, LiveBrowseContext) -> Unit,
    onMovieSelected: (Long) -> Unit,
    onSeriesSelected: (Long) -> Unit,
    onContinueWatchingSelected: (ContinueWatchingItem) -> Unit,
    onCatchupSelected: (channelId: Long, startMs: Long, endMs: Long) -> Unit = { _, _, _ -> },
) {
    var destination by rememberSaveable(profile.id) { mutableStateOf(MainDestination.HOME) }
    var entryContext by rememberSaveable(profile.id, stateSaver = CatalogEntryContextSaver) {
        mutableStateOf(CatalogEntryContext(profile.id, LibrarySection.LIVE, CatalogInitialFilter.All))
    }
    var sourceMenuExpanded by remember { mutableStateOf(false) }
    var searchOpen by rememberSaveable(profile.id) { mutableStateOf(false) }
    var guideOpen by rememberSaveable(profile.id) { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val stateHolder = rememberSaveableStateHolder()
    val sourceType = runCatching { SourceType.valueOf(profile.sourceType) }.getOrDefault(SourceType.M3U)
    val refreshSuccessMessage = stringResource(R.string.source_refreshed)
    val refreshErrorMessage = stringResource(R.string.saved_content_displayed)
    val refreshingDescription = stringResource(R.string.refreshing)
    val refreshState = when (sourceType) {
        SourceType.M3U -> channelViewModel?.refreshState?.collectAsStateWithLifecycle()?.value ?: RefreshUiState.Idle
        SourceType.XTREAM -> xtreamViewModel?.refreshState?.collectAsStateWithLifecycle()?.value ?: RefreshUiState.Idle
    }

    fun openCatalog(context: CatalogEntryContext) {
        entryContext = context
        destination = context.section.toDestination()
    }

    LaunchedEffect(refreshState) {
        when (refreshState) {
            RefreshUiState.Success -> {
                snackbarHostState.showSnackbar(refreshSuccessMessage)
                if (sourceType == SourceType.M3U) channelViewModel?.consumeRefreshResult()
                else xtreamViewModel?.consumeRefreshResult()
            }
            RefreshUiState.Error -> {
                snackbarHostState.showSnackbar(refreshErrorMessage)
                if (sourceType == SourceType.M3U) channelViewModel?.consumeRefreshResult()
                else xtreamViewModel?.consumeRefreshResult()
            }
            else -> Unit
        }
    }

    BackHandler(enabled = destination != MainDestination.HOME && !searchOpen) {
        destination = MainDestination.HOME
    }
    BackHandler(enabled = searchOpen) { searchOpen = false }
    BackHandler(enabled = guideOpen) { guideOpen = false }

    fun refresh() {
        if (sourceType == SourceType.M3U) channelViewModel?.refresh()
        else xtreamViewModel?.refresh()
    }

    fun selectDestination(item: MainDestination) {
        searchOpen = false
        guideOpen = false
        if (item == MainDestination.HOME) {
            destination = item
        } else {
            openCatalog(CatalogEntryContext(profile.id, item.toLibrarySection(), CatalogInitialFilter.All))
        }
    }

    val sourceSelector: @Composable (compact: Boolean) -> Unit = { compact ->
        SourceSelector(
            profile = profile,
            profiles = profiles,
            sourceType = sourceType,
            expanded = sourceMenuExpanded,
            onExpandedChange = { sourceMenuExpanded = it },
            onProfileSelected = onProfileSelected,
            compact = compact,
        )
    }

    val body: @Composable (Modifier) -> Unit = { bodyModifier ->
        val stateKey = if (destination == MainDestination.HOME) {
            destination.name
        } else {
            "${destination.name}-${entryContext.filter.stateKey()}"
        }
        if (guideOpen) {
            com.recthor.torchplayer.feature.epg.EpgGuideScreen(
                viewModel = guideViewModel,
                onOpenChannel = { id, liveContext ->
                    if (sourceType == SourceType.M3U) onM3uSelected(id, liveContext) else onXtreamLiveSelected(id, liveContext)
                },
                onCatchup = onCatchupSelected,
                onClose = { guideOpen = false },
                modifier = bodyModifier,
            )
        } else if (searchOpen) {
            com.recthor.torchplayer.feature.search.GlobalSearchScreen(
                viewModel = searchViewModel,
                onOpen = { hit ->
                    when {
                        sourceType == SourceType.M3U -> onM3uSelected(hit.id, LiveBrowseContext())
                        hit.kind == com.recthor.torchplayer.feature.search.SearchKind.LIVE ->
                            onXtreamLiveSelected(hit.id, LiveBrowseContext())
                        hit.kind == com.recthor.torchplayer.feature.search.SearchKind.MOVIE -> onMovieSelected(hit.id)
                        else -> onSeriesSelected(hit.id)
                    }
                },
                onClose = { searchOpen = false },
                modifier = bodyModifier,
            )
        } else stateHolder.SaveableStateProvider(stateKey) {
            when (destination) {
                MainDestination.HOME -> HomeScreen(
                    viewModel = homeViewModel,
                    sourceType = sourceType,
                    onOpenItem = { item, liveContext ->
                        when (item) {
                            is HomePreviewItem.M3u -> onM3uSelected(item.id, liveContext ?: LiveBrowseContext())
                            is HomePreviewItem.Live ->
                                onXtreamLiveSelected(item.id, liveContext ?: LiveBrowseContext())
                            is HomePreviewItem.Movie -> onMovieSelected(item.id)
                            is HomePreviewItem.Series -> onSeriesSelected(item.id)
                        }
                    },
                    onOpenContinueWatching = onContinueWatchingSelected,
                    onShowAll = ::openCatalog,
                    modifier = bodyModifier,
                )
                else -> {
                    val section = destination.toLibrarySection()
                    LaunchedEffect(entryContext, sourceType) {
                        if (sourceType == SourceType.M3U) channelViewModel?.applyEntryContext(entryContext)
                        else xtreamViewModel?.applyEntryContext(entryContext)
                    }
                    if (sourceType == SourceType.M3U) {
                        requireNotNull(channelViewModel)
                        ChannelLibraryScreen(
                            viewModel = channelViewModel,
                            section = section,
                            onChannelSelected = onM3uSelected,
                            modifier = bodyModifier,
                        )
                    } else {
                        requireNotNull(xtreamViewModel)
                        XtreamLibraryScreen(
                            viewModel = xtreamViewModel,
                            section = section,
                            onLiveSelected = onXtreamLiveSelected,
                            onMovieSelected = onMovieSelected,
                            onSeriesSelected = onSeriesSelected,
                            modifier = bodyModifier,
                        )
                    }
                }
            }
        }
    }

    if (LocalDeviceFormFactor.current == DeviceFormFactor.TELEVISION) {
        // Ten-foot layout: a left navigation rail instead of phone top/bottom bars, so the
        // full screen height is available for content and nothing is hidden under a bar.
        // Surface (not a plain background) so text gets onBackground content color, as the
        // phone Scaffold provides.
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Row(Modifier.fillMaxSize()) {
            NavigationRail(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                header = {
                    Box(Modifier.padding(top = 12.dp, bottom = 8.dp)) { sourceSelector(true) }
                },
            ) {
                MainDestination.entries.forEach { item ->
                    NavigationRailItem(
                        selected = destination == item,
                        onClick = { selectDestination(item) },
                        icon = { Icon(destinationIcon(item), contentDescription = null) },
                        label = { Text(destinationTitle(item), maxLines = 1) },
                        modifier = Modifier.tvFocusVisual(),
                    )
                }
                NavigationRailItem(
                    selected = false,
                    onClick = { guideOpen = false; searchOpen = true },
                    icon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    label = { Text(stringResource(R.string.search), maxLines = 1) },
                    modifier = Modifier.tvFocusVisual(),
                )
                NavigationRailItem(
                    selected = guideOpen,
                    onClick = {
                        searchOpen = false
                        guideOpen = true
                    },
                    icon = { Icon(Icons.Outlined.CalendarMonth, contentDescription = null) },
                    label = { Text(stringResource(R.string.tv_guide_short), maxLines = 1) },
                    modifier = Modifier.tvFocusVisual(),
                )
                Spacer(Modifier.weight(1f))
                NavigationRailItem(
                    selected = false,
                    onClick = { refresh() },
                    enabled = refreshState != RefreshUiState.Refreshing,
                    icon = {
                        if (refreshState == RefreshUiState.Refreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp).semantics {
                                    contentDescription = refreshingDescription
                                },
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(Icons.Outlined.Refresh, contentDescription = null)
                        }
                    },
                    label = { Text(stringResource(R.string.refresh), maxLines = 1) },
                    modifier = Modifier.tvFocusVisual(),
                )
                NavigationRailItem(
                    selected = false,
                    onClick = onManageSources,
                    icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                    label = { Text(stringResource(R.string.settings), maxLines = 1) },
                    modifier = Modifier.tvFocusVisual().padding(bottom = 12.dp),
                )
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                body(Modifier.fillMaxSize())
                SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
            }
        } }
        return
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { sourceSelector(false) },
                colors = androidx.compose.material3.TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                actions = {
                    if (destination == MainDestination.HOME) {
                        IconButton(
                            onClick = { guideOpen = false; searchOpen = true },
                            modifier = Modifier.tvFocusVisual(),
                        ) {
                            Icon(Icons.Outlined.Search, contentDescription = stringResource(R.string.search))
                        }
                    }
                    IconButton(
                        onClick = {
                            searchOpen = false
                            guideOpen = true
                        },
                        modifier = Modifier.tvFocusVisual(),
                    ) {
                        Icon(Icons.Outlined.CalendarMonth, contentDescription = stringResource(R.string.tv_guide))
                    }
                    IconButton(
                        onClick = { refresh() },
                        enabled = refreshState != RefreshUiState.Refreshing,
                        modifier = Modifier.tvFocusVisual(),
                    ) {
                        if (refreshState == RefreshUiState.Refreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.padding(12.dp).semantics {
                                    contentDescription = refreshingDescription
                                },
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.refresh))
                        }
                    }
                    IconButton(onClick = onManageSources, modifier = Modifier.tvFocusVisual()) {
                        Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.settings))
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                MainDestination.entries.forEach { item ->
                    NavigationBarItem(
                        selected = destination == item,
                        onClick = { selectDestination(item) },
                        icon = { Icon(imageVector = destinationIcon(item), contentDescription = null) },
                        label = { Text(destinationTitle(item)) },
                        modifier = Modifier.tvFocusVisual(),
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        body(Modifier.padding(padding))
    }
}

@Composable
private fun SourceSelector(
    profile: PlaylistProfileEntity,
    profiles: List<PlaylistProfileEntity>,
    sourceType: SourceType,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onProfileSelected: (Long) -> Unit,
    compact: Boolean,
) {
    Box {
        Surface(
            onClick = { onExpandedChange(true) },
            modifier = Modifier.tvFocusVisual().widthIn(max = if (compact) 72.dp else 240.dp),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        ) {
            if (compact) {
                // Rail header: the source initial plus a dropdown hint keeps the rail narrow.
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        profile.name.take(1).uppercase(),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        profile.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            } else {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(
                            profile.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            stringResource(
                                if (sourceType == SourceType.XTREAM) {
                                    R.string.source_type_xtream
                                } else {
                                    R.string.source_type_m3u_short
                                },
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        Icons.Outlined.ArrowDropDown,
                        contentDescription = stringResource(R.string.change_source),
                    )
                }
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
        ) {
            profiles.forEach { item ->
                DropdownMenuItem(
                    text = {
                        ListItem(
                            headlineContent = { Text(item.name) },
                            supportingContent = {
                                Text(
                                    stringResource(
                                        if (item.sourceType == SourceType.XTREAM.name) {
                                            R.string.source_type_xtream
                                        } else {
                                            R.string.source_type_m3u
                                        },
                                    ),
                                )
                            },
                            trailingContent = {
                                if (item.id == profile.id) {
                                    Text(
                                        stringResource(R.string.active_source),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            },
                        )
                    },
                    onClick = {
                        onExpandedChange(false)
                        if (item.id != profile.id) onProfileSelected(item.id)
                    },
                )
            }
        }
    }
}

private fun destinationIcon(destination: MainDestination): ImageVector = when (destination) {
    MainDestination.HOME -> Icons.Outlined.Home
    MainDestination.LIVE -> Icons.Outlined.LiveTv
    MainDestination.MOVIES -> Icons.Outlined.Movie
    MainDestination.SERIES -> Icons.Outlined.Tv
}

@Composable
private fun destinationTitle(destination: MainDestination): String = stringResource(
    when (destination) {
        MainDestination.HOME -> R.string.home
        MainDestination.LIVE -> R.string.live_tv
        MainDestination.MOVIES -> R.string.movies
        MainDestination.SERIES -> R.string.series
    },
)

private fun MainDestination.toLibrarySection(): LibrarySection = when (this) {
    MainDestination.LIVE -> LibrarySection.LIVE
    MainDestination.MOVIES -> LibrarySection.MOVIES
    MainDestination.SERIES -> LibrarySection.SERIES
    MainDestination.HOME -> error("Home is not a catalog section")
}

private fun LibrarySection.toDestination(): MainDestination = when (this) {
    LibrarySection.LIVE -> MainDestination.LIVE
    LibrarySection.MOVIES -> MainDestination.MOVIES
    LibrarySection.SERIES -> MainDestination.SERIES
}

private val CatalogEntryContextSaver = listSaver<CatalogEntryContext, String>(
    save = { context ->
        val filterType = when (context.filter) {
            CatalogInitialFilter.All -> "ALL"
            CatalogInitialFilter.Favorites -> "FAVORITES"
            CatalogInitialFilter.RecentlyAdded -> "RECENT"
            is CatalogInitialFilter.ProviderCategory -> "CATEGORY"
        }
        val categoryId = (context.filter as? CatalogInitialFilter.ProviderCategory)?.categoryId.orEmpty()
        listOf(context.profileId.toString(), context.section.name, filterType, categoryId)
    },
    restore = { values ->
        val filter = when (values[2]) {
            "FAVORITES" -> CatalogInitialFilter.Favorites
            "RECENT" -> CatalogInitialFilter.RecentlyAdded
            "CATEGORY" -> CatalogInitialFilter.ProviderCategory(values[3])
            else -> CatalogInitialFilter.All
        }
        CatalogEntryContext(values[0].toLong(), LibrarySection.valueOf(values[1]), filter)
    },
)

private fun CatalogInitialFilter.stateKey(): String = when (this) {
    CatalogInitialFilter.All -> "all"
    CatalogInitialFilter.Favorites -> "favorites"
    CatalogInitialFilter.RecentlyAdded -> "recent"
    is CatalogInitialFilter.ProviderCategory -> "category-$categoryId"
}
