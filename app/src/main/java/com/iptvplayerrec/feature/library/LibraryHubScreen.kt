package com.iptvplayerrec.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Refresh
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iptvplayerrec.R
import com.iptvplayerrec.data.local.PlaylistProfileEntity
import com.iptvplayerrec.data.local.ContinueWatchingItem
import com.iptvplayerrec.data.local.SourceType
import com.iptvplayerrec.feature.home.HomePreviewItem
import com.iptvplayerrec.feature.home.HomeScreen
import com.iptvplayerrec.feature.home.HomeViewModel
import com.iptvplayerrec.playback.LiveBrowseContext
import com.iptvplayerrec.ui.platform.tvFocusVisual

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
    onProfileSelected: (Long) -> Unit,
    onManageSources: () -> Unit,
    onM3uSelected: (Long, LiveBrowseContext) -> Unit,
    onXtreamLiveSelected: (Long, LiveBrowseContext) -> Unit,
    onMovieSelected: (Long) -> Unit,
    onSeriesSelected: (Long) -> Unit,
    onContinueWatchingSelected: (ContinueWatchingItem) -> Unit,
) {
    var destination by rememberSaveable(profile.id) { mutableStateOf(MainDestination.HOME) }
    var entryContext by rememberSaveable(profile.id, stateSaver = CatalogEntryContextSaver) {
        mutableStateOf(CatalogEntryContext(profile.id, LibrarySection.LIVE, CatalogInitialFilter.All))
    }
    var sourceMenuExpanded by remember { mutableStateOf(false) }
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

    BackHandler(enabled = destination != MainDestination.HOME) {
        destination = MainDestination.HOME
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Box {
                        Surface(
                            onClick = { sourceMenuExpanded = true },
                            modifier = Modifier.tvFocusVisual().widthIn(max = 240.dp),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        ) {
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
                        DropdownMenu(
                            expanded = sourceMenuExpanded,
                            onDismissRequest = { sourceMenuExpanded = false },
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
                                        sourceMenuExpanded = false
                                        if (item.id != profile.id) onProfileSelected(item.id)
                                    },
                                )
                            }
                        }
                    }
                },
                actions = {
                    if (destination == MainDestination.HOME) {
                        IconButton(
                            onClick = {
                                openCatalog(CatalogEntryContext(profile.id, LibrarySection.LIVE, CatalogInitialFilter.All))
                            },
                            modifier = Modifier.tvFocusVisual(),
                        ) {
                            Icon(Icons.Outlined.Search, contentDescription = stringResource(R.string.search))
                        }
                    }
                    IconButton(
                        onClick = {
                            if (sourceType == SourceType.M3U) channelViewModel?.refresh()
                            else xtreamViewModel?.refresh()
                        },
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
                        Icon(Icons.Outlined.ManageAccounts, contentDescription = stringResource(R.string.sources))
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                MainDestination.entries.forEach { item ->
                    NavigationBarItem(
                        selected = destination == item,
                        onClick = {
                            if (item == MainDestination.HOME) {
                                destination = item
                            } else {
                                openCatalog(
                                    CatalogEntryContext(profile.id, item.toLibrarySection(), CatalogInitialFilter.All),
                                )
                            }
                        },
                        icon = {
                            Icon(
                                imageVector = when (item) {
                                    MainDestination.HOME -> Icons.Outlined.Home
                                    MainDestination.LIVE -> Icons.Outlined.LiveTv
                                    MainDestination.MOVIES -> Icons.Outlined.Movie
                                    MainDestination.SERIES -> Icons.Outlined.Tv
                                },
                                contentDescription = null,
                            )
                        },
                        label = { Text(destinationTitle(item)) },
                        modifier = Modifier.tvFocusVisual(),
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        val stateKey = if (destination == MainDestination.HOME) {
            destination.name
        } else {
            "${destination.name}-${entryContext.filter.stateKey()}"
        }
        stateHolder.SaveableStateProvider(stateKey) {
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
                    modifier = Modifier.padding(padding),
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
                            modifier = Modifier.padding(padding),
                        )
                    } else {
                        requireNotNull(xtreamViewModel)
                        XtreamLibraryScreen(
                            viewModel = xtreamViewModel,
                            section = section,
                            onLiveSelected = onXtreamLiveSelected,
                            onMovieSelected = onMovieSelected,
                            onSeriesSelected = onSeriesSelected,
                            modifier = Modifier.padding(padding),
                        )
                    }
                }
            }
        }
    }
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
