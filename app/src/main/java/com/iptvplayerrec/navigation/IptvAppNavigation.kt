package com.iptvplayerrec.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.iptvplayerrec.core.di.AppContainer
import com.iptvplayerrec.data.local.PlaylistProfileEntity
import com.iptvplayerrec.data.local.SourceType
import com.iptvplayerrec.feature.library.ChannelLibraryViewModel
import com.iptvplayerrec.feature.library.LibraryHubScreen
import com.iptvplayerrec.feature.library.MovieDetailScreen
import com.iptvplayerrec.feature.library.MovieDetailViewModel
import com.iptvplayerrec.feature.library.SeriesDetailScreen
import com.iptvplayerrec.feature.library.SeriesDetailViewModel
import com.iptvplayerrec.feature.library.XtreamLibraryViewModel
import com.iptvplayerrec.feature.home.HomeViewModel
import com.iptvplayerrec.feature.player.ChannelPlayerScreen
import com.iptvplayerrec.feature.player.ChannelPlayerViewModel
import com.iptvplayerrec.feature.player.XtreamPlaybackTarget
import com.iptvplayerrec.feature.player.XtreamPlayerViewModel
import com.iptvplayerrec.feature.source.SourceEditorScreen
import com.iptvplayerrec.feature.source.SourceEditorViewModel
import com.iptvplayerrec.feature.source.SourceManagementScreen
import com.iptvplayerrec.feature.source.SourceManagementViewModel

@Composable
fun IptvAppNavigation(
    container: AppContainer,
    isFullscreen: Boolean,
    onFullscreenChange: (Boolean) -> Unit,
) {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = Routes.STARTUP) {
        composable(Routes.STARTUP) {
            val profiles by produceState<List<PlaylistProfileEntity>?>(null) {
                container.playlistRepository.observeProfiles().collect { value = it }
            }
            LaunchedEffect(profiles) {
                val loaded = profiles ?: return@LaunchedEffect
                val destination = loaded.firstOrNull()?.let { Routes.library(it.id) } ?: Routes.SOURCE_ADD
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
            val profiles by produceState<List<PlaylistProfileEntity>>(emptyList(), profileId) {
                container.playlistRepository.observeProfiles().collect { value = it }
            }
            val profile = profiles.firstOrNull { it.id == profileId }
            if (profile == null) {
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
                    factory = ChannelLibraryViewModel.Factory(container.playlistRepository, profileId),
                )
            } else null
            val xtreamLibrary = if (sourceType == SourceType.XTREAM) {
                viewModel<XtreamLibraryViewModel>(
                    key = "xtream-library-$profileId",
                    factory = XtreamLibraryViewModel.Factory(
                        container.playlistRepository,
                        container.xtreamRepository,
                        profileId,
                    ),
                )
            } else null
            LibraryHubScreen(
                profile = profile,
                profiles = profiles,
                homeViewModel = home,
                channelViewModel = channelLibrary,
                xtreamViewModel = xtreamLibrary,
                onProfileSelected = { selectedProfileId ->
                    navController.navigate(Routes.library(selectedProfileId)) {
                        popUpTo(entry.destination.id) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onManageSources = { navController.navigate(Routes.SOURCES) },
                onM3uSelected = { navController.navigate(Routes.player(it)) },
                onXtreamLiveSelected = { navController.navigate(Routes.xtreamLivePlayer(profileId, it)) },
                onMovieSelected = { navController.navigate(Routes.movieDetail(profileId, it)) },
                onSeriesSelected = { navController.navigate(Routes.seriesDetail(profileId, it)) },
            )
        }

        composable(Routes.SOURCES) {
            val sources: SourceManagementViewModel = viewModel(
                factory = SourceManagementViewModel.Factory(
                    container.playlistRepository,
                    container.xtreamRepository,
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
                    navController.navigate(Routes.library(it)) {
                        popUpTo(Routes.SOURCES) { inclusive = true }
                    }
                },
            )
        }

        composable(
            route = Routes.PLAYER,
            arguments = listOf(navArgument("channelId") { type = NavType.LongType }),
        ) { entry ->
            val channelId = requireNotNull(entry.arguments).getLong("channelId")
            val player: ChannelPlayerViewModel = viewModel(
                key = "player-$channelId",
                factory = ChannelPlayerViewModel.Factory(
                    container::createPlayerController,
                    container.playlistRepository,
                    channelId,
                ),
            )
            ChannelPlayerScreen(
                viewModel = player,
                isFullscreen = isFullscreen,
                onBack = {
                    if (isFullscreen) onFullscreenChange(false)
                    navController.popBackStack()
                },
                onFullscreenChange = onFullscreenChange,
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
            arguments = xtreamPlayerArguments("streamId"),
        ) { entry ->
            val profileId = requireNotNull(entry.arguments).getLong("profileId")
            val streamId = requireNotNull(entry.arguments).getLong("streamId")
            val player: XtreamPlayerViewModel = viewModel(
                key = "xtream-live-$profileId-$streamId",
                factory = XtreamPlayerViewModel.Factory(
                    container::createPlayerController,
                    container.xtreamRepository,
                    XtreamPlaybackTarget.Live(profileId, streamId),
                ),
            )
            ChannelPlayerScreen(player, isFullscreen, {
                if (isFullscreen) onFullscreenChange(false) else navController.popBackStack()
            }, onFullscreenChange)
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
            ChannelPlayerScreen(player, isFullscreen, {
                if (isFullscreen) onFullscreenChange(false) else navController.popBackStack()
            }, onFullscreenChange)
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
            ChannelPlayerScreen(player, isFullscreen, {
                if (isFullscreen) onFullscreenChange(false) else navController.popBackStack()
            }, onFullscreenChange)
        }
    }
}

private fun xtreamPlayerArguments(contentIdName: String) = listOf(
    navArgument("profileId") { type = NavType.LongType },
    navArgument(contentIdName) { type = NavType.LongType },
)

private object Routes {
    const val STARTUP = "startup"
    const val SOURCE_ADD = "source/add"
    const val SOURCES = "sources"
    const val LIBRARY = "library/{profileId}"
    const val SOURCE_EDIT = "source/edit/{profileId}"
    const val PLAYER = "player/{channelId}"
    const val MOVIE_DETAIL = "movie/{profileId}/{streamId}"
    const val SERIES_DETAIL = "series/{profileId}/{seriesId}"
    const val XTREAM_LIVE_PLAYER = "player/xtream/live/{profileId}/{streamId}"
    const val XTREAM_MOVIE_PLAYER = "player/xtream/movie/{profileId}/{streamId}"
    const val XTREAM_EPISODE_PLAYER = "player/xtream/episode/{profileId}/{episodeId}"

    fun library(profileId: Long) = "library/$profileId"
    fun sourceEdit(profileId: Long) = "source/edit/$profileId"
    fun player(channelId: Long) = "player/$channelId"
    fun movieDetail(profileId: Long, streamId: Long) = "movie/$profileId/$streamId"
    fun seriesDetail(profileId: Long, seriesId: Long) = "series/$profileId/$seriesId"
    fun xtreamLivePlayer(profileId: Long, streamId: Long) = "player/xtream/live/$profileId/$streamId"
    fun xtreamMoviePlayer(profileId: Long, streamId: Long) = "player/xtream/movie/$profileId/$streamId"
    fun xtreamEpisodePlayer(profileId: Long, episodeId: Long) = "player/xtream/episode/$profileId/$episodeId"
}
