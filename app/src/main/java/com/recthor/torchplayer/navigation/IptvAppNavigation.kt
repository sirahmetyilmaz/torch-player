package com.recthor.torchplayer.navigation

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Close
import com.recthor.torchplayer.ui.platform.tvFocusVisual
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.recthor.torchplayer.core.di.AppContainer
import com.recthor.torchplayer.data.local.PlaylistProfileEntity
import com.recthor.torchplayer.data.local.SourceType
import com.recthor.torchplayer.feature.library.ChannelLibraryViewModel
import com.recthor.torchplayer.feature.library.LibraryHubScreen
import com.recthor.torchplayer.feature.library.MovieDetailScreen
import com.recthor.torchplayer.feature.library.MovieDetailViewModel
import com.recthor.torchplayer.feature.library.SeriesDetailScreen
import com.recthor.torchplayer.feature.library.SeriesDetailViewModel
import com.recthor.torchplayer.feature.library.XtreamLibraryViewModel
import com.recthor.torchplayer.feature.home.HomeViewModel
import com.recthor.torchplayer.feature.multiview.MultiviewScreen
import com.recthor.torchplayer.feature.multiview.MultiviewViewModel
import com.recthor.torchplayer.feature.player.ChannelPlayerScreen
import com.recthor.torchplayer.feature.player.ChannelPlayerViewModel
import com.recthor.torchplayer.feature.player.XtreamPlaybackTarget
import com.recthor.torchplayer.feature.player.XtreamPlayerViewModel
import com.recthor.torchplayer.feature.source.SourceEditorScreen
import com.recthor.torchplayer.feature.source.SourceEditorViewModel
import com.recthor.torchplayer.feature.source.SourceManagementScreen
import com.recthor.torchplayer.feature.source.SourceManagementViewModel
import com.recthor.torchplayer.playback.LiveBrowseContext
import com.recthor.torchplayer.playback.LiveSourceType
import com.recthor.torchplayer.playback.MultiviewChannelIdentity
import com.recthor.torchplayer.playback.WatchProgressContentType

@Composable
fun IptvAppNavigation(
    container: AppContainer,
    isFullscreen: Boolean,
    onFullscreenChange: (Boolean) -> Unit,
    supportsPictureInPicture: Boolean,
    isInPictureInPicture: Boolean,
    onEnterPictureInPicture: () -> Unit,
    onPlayerExited: () -> Unit,
) {
    val navController = rememberNavController()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(Unit) { container.autoRefresher.runLoop() }
    fun switchUser(userId: Long) {
        scope.launch {
            runCatching { container.userStateSwapper.switchTo(userId) }
                .onSuccess { container.userProfileStore.setActive(userId) }
            SessionFlags.userChosen = true
            // Rebuild every screen so lists, favorites and categories follow the new viewer.
            navController.navigate(Routes.STARTUP) {
                popUpTo(navController.graph.id) { inclusive = true }
                launchSingleTop = true
            }
        }
    }
    com.recthor.torchplayer.ui.components.ProvideParentalLock(container.parentalLockStore) {
    androidx.compose.runtime.CompositionLocalProvider(
        com.recthor.torchplayer.feature.player.LocalSleepTimer provides container.sleepTimer,
    ) {
    Box(Modifier.fillMaxSize()) {
    NavHost(navController = navController, startDestination = Routes.STARTUP) {
        composable(Routes.STARTUP) {
            val users by container.userProfileStore.profiles.collectAsState()
            if (users.size > 1 && !SessionFlags.userChosen) {
                val activeId by container.userProfileStore.activeId.collectAsState()
                val pinGate = com.recthor.torchplayer.ui.components.rememberPinGate()
                com.recthor.torchplayer.feature.settings.WhoIsWatchingScreen(
                    users = users,
                    activeId = activeId,
                    onSelect = { user ->
                        val leavingKid = container.userProfileStore.activeIsKid.value && user.id != activeId
                        if (leavingKid) pinGate.run { switchUser(user.id) } else switchUser(user.id)
                    },
                )
                return@composable
            }
            SessionFlags.userChosen = true
            val profiles by produceState<List<PlaylistProfileEntity>?>(null) {
                container.playlistRepository.observeProfiles().collect { value = it }
            }
            LaunchedEffect(profiles) {
                val loaded = profiles ?: return@LaunchedEffect
                val selected = container.activeProfileStore.activeProfileId()
                    ?.let { selectedId -> loaded.firstOrNull { it.id == selectedId } }
                    ?: loaded.firstOrNull()
                selected?.let { container.activeProfileStore.setActiveProfileId(it.id) }
                val destination = selected?.let { Routes.library(it.id) } ?: Routes.SOURCE_ADD
                navController.navigate(destination) {
                    popUpTo(Routes.STARTUP) { inclusive = true }
                    launchSingleTop = true
                }
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }

        composable(Routes.SOURCE_ADD) {
            val editor: SourceEditorViewModel = viewModel(
                factory = SourceEditorViewModel.Factory(
                    container.playlistRepository,
                    container.xtreamRepository,
                    null,
                ),
            )
            SourceEditorScreen(
                viewModel = editor,
                isEditing = false,
                onBack = { navController.popBackStack() },
                onCompleted = { profileId ->
                    container.activeProfileStore.setActiveProfileId(profileId)
                    navController.navigate(Routes.library(profileId)) {
                        popUpTo(Routes.SOURCE_ADD) { inclusive = true }
                    }
                },
            )
        }

        composable(
            route = Routes.LIBRARY,
            arguments = listOf(navArgument("profileId") { type = NavType.LongType }),
        ) { entry ->
            val profileId = requireNotNull(entry.arguments).getLong("profileId")
            val profiles by produceState<List<PlaylistProfileEntity>?>(null, profileId) {
                container.playlistRepository.observeProfiles().collect { value = it }
            }
            val loadedProfiles = profiles ?: run {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                return@composable
            }
            val profile = loadedProfiles.firstOrNull { it.id == profileId }
            if (profile == null) {
                LaunchedEffect(profileId) {
                    navController.navigate(Routes.STARTUP) {
                        popUpTo(navController.graph.id) { inclusive = true }
                        launchSingleTop = true
                    }
                }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                return@composable
            }
            val sourceType = runCatching { SourceType.valueOf(profile.sourceType) }.getOrDefault(SourceType.M3U)
            val home: HomeViewModel = viewModel(
                key = "home-$profileId",
                factory = HomeViewModel.Factory(
                    container.playlistRepository,
                    container.xtreamRepository,
                    profileId,
                    sourceType,
                ),
            )
            val channelLibrary = if (sourceType == SourceType.M3U) {
                viewModel<ChannelLibraryViewModel>(
                    key = "library-$profileId",
                    factory = ChannelLibraryViewModel.Factory(
                        container.playlistRepository,
                        profileId,
                        container.displayPreferencesStore,
                        container.categoryPreferencesStore,
                    ),
                )
            } else null
            val xtreamLibrary = if (sourceType == SourceType.XTREAM) {
                viewModel<XtreamLibraryViewModel>(
                    key = "xtream-library-$profileId",
                    factory = XtreamLibraryViewModel.Factory(
                        container.playlistRepository,
                        container.xtreamRepository,
                        profileId,
                        container.displayPreferencesStore,
                        container.categoryPreferencesStore,
                    ),
                )
            } else null
            val globalSearch = viewModel<com.recthor.torchplayer.feature.search.GlobalSearchViewModel>(
                key = "search-$profileId",
                factory = com.recthor.torchplayer.feature.search.GlobalSearchViewModel.Factory(
                    container.playlistRepository,
                    container.xtreamRepository,
                    profileId,
                    sourceType,
                ),
            )
            val epgGuide = viewModel<com.recthor.torchplayer.feature.epg.EpgGuideViewModel>(
                key = "guide-$profileId",
                factory = com.recthor.torchplayer.feature.epg.EpgGuideViewModel.Factory(
                    container.playlistRepository,
                    container.xtreamRepository,
                    profileId,
                    sourceType,
                    com.recthor.torchplayer.feature.epg.GuideReminders(
                        container.reminderStore,
                        container.reminderScheduler,
                    ) { container.appSettingsStore.reminderLeadMinutes.value },
                ),
            )
            LibraryHubScreen(
                profile = profile,
                profiles = loadedProfiles,
                homeViewModel = home,
                channelViewModel = channelLibrary,
                xtreamViewModel = xtreamLibrary,
                searchViewModel = globalSearch,
                guideViewModel = epgGuide,
                onProfileSelected = { selectedProfileId ->
                    container.activeProfileStore.setActiveProfileId(selectedProfileId)
                    navController.navigate(Routes.library(selectedProfileId)) {
                        popUpTo(entry.destination.id) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onManageSources = { navController.navigate(Routes.SETTINGS) },
                onM3uSelected = { id, context -> navController.navigate(Routes.player(id, context)) },
                onXtreamLiveSelected = { id, context ->
                    navController.navigate(Routes.xtreamLivePlayer(profileId, id, context))
                },
                onMovieSelected = { navController.navigate(Routes.movieDetail(profileId, it)) },
                onSeriesSelected = { navController.navigate(Routes.seriesDetail(profileId, it)) },
                onCatchupSelected = { channelId, startMs, endMs ->
                    navController.navigate(Routes.catchup(profileId, sourceType, channelId, startMs, endMs))
                },
                onContinueWatchingSelected = { item ->
                    when (runCatching { WatchProgressContentType.valueOf(item.contentType) }.getOrNull()) {
                        WatchProgressContentType.MOVIE ->
                            navController.navigate(Routes.xtreamMoviePlayer(profileId, item.contentId))
                        WatchProgressContentType.EPISODE ->
                            navController.navigate(Routes.xtreamEpisodePlayer(profileId, item.contentId))
                        null -> Unit
                    }
                },
            )
        }

        composable(Routes.SETTINGS) {
            com.recthor.torchplayer.feature.settings.SettingsScreen(
                container = container,
                onBack = { navController.popBackStack() },
                onManageSources = { navController.navigate(Routes.SOURCES) },
                onSwitchUser = ::switchUser,
            )
        }

        composable(Routes.SOURCES) {
            val sources: SourceManagementViewModel = viewModel(
                factory = SourceManagementViewModel.Factory(
                    container.playlistRepository,
                    container.xtreamRepository,
                    container.contentFilterStore,
                ),
            )
            SourceManagementScreen(
                viewModel = sources,
                onBack = {
                    navController.navigate(Routes.STARTUP) {
                        popUpTo(navController.graph.id) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onAdd = { navController.navigate(Routes.SOURCE_ADD) },
                onEdit = { navController.navigate(Routes.sourceEdit(it)) },
                onOpen = { profileId ->
                    navController.navigate(Routes.library(profileId)) {
                        popUpTo(Routes.SOURCES) { inclusive = true }
                    }
                },
            )
        }

        composable(
            route = Routes.SOURCE_EDIT,
            arguments = listOf(navArgument("profileId") { type = NavType.LongType }),
        ) { entry ->
            val profileId = requireNotNull(entry.arguments).getLong("profileId")
            val editor: SourceEditorViewModel = viewModel(
                key = "source-editor-$profileId",
                factory = SourceEditorViewModel.Factory(
                    container.playlistRepository,
                    container.xtreamRepository,
                    profileId,
                ),
            )
            SourceEditorScreen(
                viewModel = editor,
                isEditing = true,
                onBack = { navController.popBackStack() },
                onCompleted = {
                    container.activeProfileStore.setActiveProfileId(it)
                    navController.navigate(Routes.library(it)) {
                        popUpTo(Routes.SOURCES) { inclusive = true }
                    }
                },
            )
        }

        composable(
            route = Routes.PLAYER,
            arguments = listOf(navArgument("channelId") { type = NavType.LongType }) + liveContextArguments(),
        ) { entry ->
            val channelId = requireNotNull(entry.arguments).getLong("channelId")
            val liveContext = entry.liveBrowseContext()
            val player: ChannelPlayerViewModel = viewModel(
                key = "player-$channelId",
                factory = ChannelPlayerViewModel.Factory(
                    container::createPlayerController,
                    container.playlistRepository,
                    channelId,
                    liveContext,
                ),
            )
            ChannelPlayerScreen(
                viewModel = player,
                isFullscreen = isFullscreen,
                onBack = {
                    onPlayerExited()
                    navController.popBackStack()
                },
                onFullscreenChange = onFullscreenChange,
                supportsPictureInPicture = supportsPictureInPicture,
                isInPictureInPicture = isInPictureInPicture,
                onEnterPictureInPicture = onEnterPictureInPicture,
                onOpenMultiview = { identity ->
                    navController.navigate(Routes.multiview(identity)) {
                        popUpTo(entry.destination.id) { inclusive = true }
                    }
                },
            )
        }

        composable(
            route = Routes.MULTIVIEW,
            arguments = listOf(
                navArgument("profileId") { type = NavType.LongType },
                navArgument("sourceType") { type = NavType.StringType },
                navArgument("contentId") { type = NavType.LongType },
            ),
        ) { entry ->
            val arguments = requireNotNull(entry.arguments)
            val profileId = arguments.getLong("profileId")
            val sourceType = runCatching {
                LiveSourceType.valueOf(requireNotNull(arguments.getString("sourceType")))
            }.getOrNull()
            val contentId = arguments.getLong("contentId")
            if (sourceType == null) {
                LaunchedEffect(Unit) { navController.popBackStack() }
                return@composable
            }
            val identity = MultiviewChannelIdentity(profileId, sourceType, contentId)
            val multiview: MultiviewViewModel = viewModel(
                key = "multiview-$profileId-$sourceType-$contentId",
                factory = MultiviewViewModel.Factory(
                    container::createDirectPlayerController,
                    container.playlistRepository,
                    container.xtreamRepository,
                    identity,
                    container.activeProfileStore::activeProfileId,
                ),
            )
            MultiviewScreen(
                viewModel = multiview,
                onBack = {
                    onPlayerExited()
                    navController.popBackStack()
                },
                onFullscreenChange = onFullscreenChange,
                onOpenFullscreen = { selected ->
                    val destination = when (selected.sourceType) {
                        LiveSourceType.M3U -> Routes.player(selected.contentId)
                        LiveSourceType.XTREAM -> Routes.xtreamLivePlayer(
                            selected.profileId,
                            selected.contentId,
                        )
                    }
                    navController.navigate(destination) {
                        popUpTo(entry.destination.id) { inclusive = true }
                    }
                },
            )
        }

        composable(
            route = Routes.MOVIE_DETAIL,
            arguments = listOf(
                navArgument("profileId") { type = NavType.LongType },
                navArgument("streamId") { type = NavType.LongType },
            ),
        ) { entry ->
            val profileId = requireNotNull(entry.arguments).getLong("profileId")
            val streamId = requireNotNull(entry.arguments).getLong("streamId")
            val movie: MovieDetailViewModel = viewModel(
                key = "movie-$profileId-$streamId",
                factory = MovieDetailViewModel.Factory(container.xtreamRepository, profileId, streamId),
            )
            MovieDetailScreen(
                viewModel = movie,
                onBack = { navController.popBackStack() },
                onPlay = { navController.navigate(Routes.xtreamMoviePlayer(profileId, streamId)) },
            )
        }

        composable(
            route = Routes.SERIES_DETAIL,
            arguments = listOf(
                navArgument("profileId") { type = NavType.LongType },
                navArgument("seriesId") { type = NavType.LongType },
            ),
        ) { entry ->
            val profileId = requireNotNull(entry.arguments).getLong("profileId")
            val seriesId = requireNotNull(entry.arguments).getLong("seriesId")
            val series: SeriesDetailViewModel = viewModel(
                key = "series-$profileId-$seriesId",
                factory = SeriesDetailViewModel.Factory(container.xtreamRepository, profileId, seriesId),
            )
            SeriesDetailScreen(
                viewModel = series,
                onBack = { navController.popBackStack() },
                onEpisodeSelected = { navController.navigate(Routes.xtreamEpisodePlayer(profileId, it)) },
            )
        }

        composable(
            route = Routes.XTREAM_LIVE_PLAYER,
            arguments = xtreamPlayerArguments("streamId") + liveContextArguments(),
        ) { entry ->
            val profileId = requireNotNull(entry.arguments).getLong("profileId")
            val streamId = requireNotNull(entry.arguments).getLong("streamId")
            val liveContext = entry.liveBrowseContext()
            val player: XtreamPlayerViewModel = viewModel(
                key = "xtream-live-$profileId-$streamId",
                factory = XtreamPlayerViewModel.Factory(
                    container::createPlayerController,
                    container.xtreamRepository,
                    XtreamPlaybackTarget.Live(profileId, streamId),
                    liveContext,
                ),
            )
            ChannelPlayerScreen(
                viewModel = player,
                isFullscreen = isFullscreen,
                onBack = {
                    onPlayerExited()
                    navController.popBackStack()
                },
                onFullscreenChange = onFullscreenChange,
                supportsPictureInPicture = supportsPictureInPicture,
                isInPictureInPicture = isInPictureInPicture,
                onEnterPictureInPicture = onEnterPictureInPicture,
                onOpenMultiview = { identity ->
                    navController.navigate(Routes.multiview(identity)) {
                        popUpTo(entry.destination.id) { inclusive = true }
                    }
                },
            )
        }

        composable(
            route = Routes.CATCHUP,
            arguments = listOf(
                navArgument("profileId") { type = NavType.LongType },
                navArgument("sourceType") { type = NavType.StringType },
                navArgument("channelId") { type = NavType.LongType },
                navArgument("startMs") { type = NavType.LongType },
                navArgument("endMs") { type = NavType.LongType },
            ),
        ) { entry ->
            val arguments = requireNotNull(entry.arguments)
            val profileId = arguments.getLong("profileId")
            val catchupSource = arguments.getString("sourceType")
            val channelId = arguments.getLong("channelId")
            val window = com.recthor.torchplayer.playback.CatchupWindow(arguments.getLong("startMs"), arguments.getLong("endMs"))
            val player: com.recthor.torchplayer.feature.player.CatchupPlayerViewModel = viewModel(
                key = "catchup-$profileId-$channelId-${window.startMs}",
                factory = com.recthor.torchplayer.feature.player.CatchupPlayerViewModel.Factory(container::createPlayerController) {
                    if (catchupSource == SourceType.XTREAM.name) {
                        val programTitle = container.xtreamRepository.programTitle(profileId, channelId, window.startMs)
                        val playback = container.xtreamRepository.catchupPlayback(profileId, channelId, window)
                        com.recthor.torchplayer.feature.player.CatchupPlayback(programTitle ?: playback.title, playback.url)
                    } else {
                        val programTitle = container.playlistRepository.programTitle(channelId, window.startMs)
                        container.playlistRepository.catchupPlayback(channelId, window)?.let { (name, url) ->
                            com.recthor.torchplayer.feature.player.CatchupPlayback(programTitle ?: name, url)
                        }
                    }
                },
            )
            val failed by player.failed.collectAsState()
            val context = androidx.compose.ui.platform.LocalContext.current
            LaunchedEffect(failed) {
                if (failed) {
                    android.widget.Toast.makeText(context, com.recthor.torchplayer.R.string.catchup_unavailable, android.widget.Toast.LENGTH_LONG).show()
                    onPlayerExited()
                    navController.popBackStack()
                }
            }
            ChannelPlayerScreen(
                viewModel = player,
                isFullscreen = isFullscreen,
                onBack = {
                    onPlayerExited()
                    navController.popBackStack()
                },
                onFullscreenChange = onFullscreenChange,
                supportsPictureInPicture = supportsPictureInPicture,
                isInPictureInPicture = isInPictureInPicture,
                onEnterPictureInPicture = onEnterPictureInPicture,
            )
        }

        composable(
            route = Routes.XTREAM_MOVIE_PLAYER,
            arguments = xtreamPlayerArguments("streamId"),
        ) { entry ->
            val profileId = requireNotNull(entry.arguments).getLong("profileId")
            val streamId = requireNotNull(entry.arguments).getLong("streamId")
            val player: XtreamPlayerViewModel = viewModel(
                key = "xtream-movie-$profileId-$streamId",
                factory = XtreamPlayerViewModel.Factory(
                    container::createPlayerController,
                    container.xtreamRepository,
                    XtreamPlaybackTarget.Movie(profileId, streamId),
                ),
            )
            ChannelPlayerScreen(
                viewModel = player,
                isFullscreen = isFullscreen,
                onBack = {
                    onPlayerExited()
                    navController.popBackStack()
                },
                onFullscreenChange = onFullscreenChange,
                supportsPictureInPicture = supportsPictureInPicture,
                isInPictureInPicture = isInPictureInPicture,
                onEnterPictureInPicture = onEnterPictureInPicture,
            )
        }

        composable(
            route = Routes.XTREAM_EPISODE_PLAYER,
            arguments = xtreamPlayerArguments("episodeId"),
        ) { entry ->
            val profileId = requireNotNull(entry.arguments).getLong("profileId")
            val episodeId = requireNotNull(entry.arguments).getLong("episodeId")
            val player: XtreamPlayerViewModel = viewModel(
                key = "xtream-episode-$profileId-$episodeId",
                factory = XtreamPlayerViewModel.Factory(
                    container::createPlayerController,
                    container.xtreamRepository,
                    XtreamPlaybackTarget.Episode(profileId, episodeId),
                ),
            )
            fun openEpisode(targetEpisodeId: Long) {
                navController.navigate(Routes.xtreamEpisodePlayer(profileId, targetEpisodeId)) {
                    popUpTo(entry.destination.id) { inclusive = true }
                }
            }
            ChannelPlayerScreen(
                viewModel = player,
                isFullscreen = isFullscreen,
                onBack = {
                    onPlayerExited()
                    navController.popBackStack()
                },
                onFullscreenChange = onFullscreenChange,
                supportsPictureInPicture = supportsPictureInPicture,
                isInPictureInPicture = isInPictureInPicture,
                onEnterPictureInPicture = onEnterPictureInPicture,
                onPreviousEpisode = ::openEpisode,
                onNextEpisode = ::openEpisode,
            )
        }
    }
    ReminderBanner(
        modifier = Modifier.align(Alignment.TopCenter),
        onWatch = { reminder ->
            container.activeProfileStore.setActiveProfileId(reminder.profileId)
            val destination = if (reminder.sourceType == SourceType.XTREAM.name) {
                Routes.xtreamLivePlayer(reminder.profileId, reminder.channelId)
            } else {
                Routes.player(reminder.channelId)
            }
            navController.navigate(destination)
        },
    )
    }
    }
    }
}

/** Set once the viewer has been picked in this process, so the picker only shows on start. */
private object SessionFlags { var userChosen = false }

@Composable
private fun ReminderBanner(modifier: Modifier, onWatch: (com.recthor.torchplayer.core.reminders.ProgramReminder) -> Unit) {
    val due by com.recthor.torchplayer.core.reminders.ReminderBus.due.collectAsState()
    val reminder = due ?: return
    LaunchedEffect(reminder) {
        kotlinx.coroutines.delay(90_000L)
        com.recthor.torchplayer.core.reminders.ReminderBus.consume()
    }
    androidx.compose.material3.Surface(
        modifier = modifier.padding(top = 24.dp, start = 16.dp, end = 16.dp),
        shape = androidx.compose.material3.MaterialTheme.shapes.extraLarge,
        color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHighest,
        shadowElevation = 8.dp,
    ) {
        androidx.compose.foundation.layout.Row(
            Modifier.padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.material3.Icon(
                androidx.compose.material.icons.Icons.Outlined.NotificationsActive,
                contentDescription = null,
                tint = com.recthor.torchplayer.ui.theme.TorchColors.Gold,
            )
            androidx.compose.foundation.layout.Spacer(Modifier.width(12.dp))
            androidx.compose.foundation.layout.Column(Modifier.widthIn(max = 420.dp)) {
                androidx.compose.material3.Text(
                    reminder.title,
                    style = androidx.compose.material3.MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                )
                androidx.compose.material3.Text(
                    androidx.compose.ui.res.stringResource(com.recthor.torchplayer.R.string.reminder_starting, reminder.channelName),
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                )
            }
            androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))
            androidx.compose.material3.Button(
                onClick = {
                    com.recthor.torchplayer.core.reminders.ReminderBus.consume()
                    onWatch(reminder)
                },
                modifier = Modifier.tvFocusVisual(),
            ) { androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(com.recthor.torchplayer.R.string.reminder_watch)) }
            androidx.compose.material3.IconButton(
                onClick = com.recthor.torchplayer.core.reminders.ReminderBus::consume,
                modifier = Modifier.tvFocusVisual(),
            ) {
                androidx.compose.material3.Icon(
                    androidx.compose.material.icons.Icons.Outlined.Close,
                    contentDescription = androidx.compose.ui.res.stringResource(com.recthor.torchplayer.R.string.close),
                )
            }
        }
    }
}

private fun xtreamPlayerArguments(contentIdName: String) = listOf(
    navArgument("profileId") { type = NavType.LongType },
    navArgument(contentIdName) { type = NavType.LongType },
)

private fun liveContextArguments() = listOf(
    navArgument("category") {
        type = NavType.StringType
        nullable = true
        defaultValue = null
    },
    navArgument("favorites") {
        type = NavType.BoolType
        defaultValue = false
    },
)

private fun androidx.navigation.NavBackStackEntry.liveBrowseContext() = LiveBrowseContext(
    categoryKey = arguments?.getString("category"),
    favorites = arguments?.getBoolean("favorites") ?: false,
)

private object Routes {
    const val STARTUP = "startup"
    const val SOURCE_ADD = "source/add"
    const val SOURCES = "sources"
    const val SETTINGS = "settings"
    const val LIBRARY = "library/{profileId}"
    const val SOURCE_EDIT = "source/edit/{profileId}"
    const val PLAYER = "player/{channelId}?category={category}&favorites={favorites}"
    const val MULTIVIEW = "multiview/{profileId}/{sourceType}/{contentId}"
    const val MOVIE_DETAIL = "movie/{profileId}/{streamId}"
    const val SERIES_DETAIL = "series/{profileId}/{seriesId}"
    const val XTREAM_LIVE_PLAYER =
        "player/xtream/live/{profileId}/{streamId}?category={category}&favorites={favorites}"
    const val XTREAM_MOVIE_PLAYER = "player/xtream/movie/{profileId}/{streamId}"
    const val XTREAM_EPISODE_PLAYER = "player/xtream/episode/{profileId}/{episodeId}"
    const val CATCHUP = "player/catchup/{profileId}/{sourceType}/{channelId}/{startMs}/{endMs}"

    fun library(profileId: Long) = "library/$profileId"
    fun sourceEdit(profileId: Long) = "source/edit/$profileId"
    fun player(channelId: Long, context: LiveBrowseContext = LiveBrowseContext()) =
        "player/$channelId" + context.query()
    fun multiview(identity: MultiviewChannelIdentity) =
        "multiview/${identity.profileId}/${identity.sourceType.name}/${identity.contentId}"
    fun movieDetail(profileId: Long, streamId: Long) = "movie/$profileId/$streamId"
    fun seriesDetail(profileId: Long, seriesId: Long) = "series/$profileId/$seriesId"
    fun xtreamLivePlayer(
        profileId: Long,
        streamId: Long,
        context: LiveBrowseContext = LiveBrowseContext(),
    ) = "player/xtream/live/$profileId/$streamId" + context.query()
    fun xtreamMoviePlayer(profileId: Long, streamId: Long) = "player/xtream/movie/$profileId/$streamId"
    fun xtreamEpisodePlayer(profileId: Long, episodeId: Long) = "player/xtream/episode/$profileId/$episodeId"
    fun catchup(profileId: Long, sourceType: SourceType, channelId: Long, startMs: Long, endMs: Long) =
        "player/catchup/$profileId/${sourceType.name}/$channelId/$startMs/$endMs"
}

private fun LiveBrowseContext.query(): String = buildString {
    append("?favorites=")
    append(favorites)
    categoryKey?.takeIf(String::isNotBlank)?.let {
        append("&category=")
        append(Uri.encode(it))
    }
}
