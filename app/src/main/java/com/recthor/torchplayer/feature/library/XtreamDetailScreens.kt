package com.recthor.torchplayer.feature.library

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.recthor.torchplayer.R
import com.recthor.torchplayer.data.local.EpisodeListItem
import com.recthor.torchplayer.playback.WatchProgressPolicy
import com.recthor.torchplayer.ui.theme.AppDimensions
import com.recthor.torchplayer.ui.theme.AppSpacing
import com.recthor.torchplayer.ui.platform.DeviceFormFactor
import com.recthor.torchplayer.ui.platform.LocalDeviceFormFactor
import com.recthor.torchplayer.ui.platform.tvFocusVisual
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MovieDetailScreen(viewModel: MovieDetailViewModel, onBack: () -> Unit, onPlay: () -> Unit) {
    val formFactor = LocalDeviceFormFactor.current
    val playFocusRequester = remember { FocusRequester() }
    val movie by viewModel.movie.collectAsStateWithLifecycle()
    val detail by viewModel.detail.collectAsStateWithLifecycle()
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val loadFailed by viewModel.loadFailed.collectAsStateWithLifecycle()
    val favorite by viewModel.favorite.collectAsStateWithLifecycle()
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    LaunchedEffect(movie?.providerStreamId, formFactor) {
        if (formFactor == DeviceFormFactor.TELEVISION && movie != null) playFocusRequester.requestFocus()
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(movie?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = { CatalogFavoriteButton(favorite, viewModel::toggleFavorite) },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(AppSpacing.screen),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.card),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.section)) {
                    com.recthor.torchplayer.ui.components.Artwork(
                        movie?.streamIcon,
                        movie?.name.orEmpty(),
                        Modifier.width(150.dp).aspectRatio(0.68f),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        movie?.name?.takeIf(String::isNotBlank)?.let {
                            Text(it, style = MaterialTheme.typography.headlineSmall)
                        }
                        movie?.rating.safeRating()?.let { RatingText(it) }
                        detail?.releaseDate.safeYear()?.let { MetadataText(it) }
                        detail?.let { formattedDuration(it.durationSeconds, it.duration) }?.let { MetadataText(it) }
                        detail?.genre.safeMetadata()?.let { MetadataText(it) }
                        Button(
                            onClick = onPlay,
                            enabled = movie != null,
                            modifier = Modifier.tvFocusVisual().focusRequester(playFocusRequester),
                        ) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.play_movie))
                        }
                        progress?.let { state ->
                            WatchProgressPolicy.progressFraction(state.positionMs, state.durationMs)?.let { fraction ->
                                LinearProgressIndicator(
                                    progress = { fraction },
                                    modifier = Modifier.fillMaxWidth().height(4.dp),
                                )
                            }
                        }
                    }
                }
            }
            detail?.plot.safeMetadata()?.let { plot ->
                item {
                    Text(stringResource(R.string.about_movie), style = MaterialTheme.typography.titleMedium)
                    Text(plot, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (loading) item { CatalogLoadingBlock(Modifier.fillMaxWidth()) }
            if (loadFailed) item {
                Text(stringResource(R.string.movies_load_failed), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeriesDetailScreen(
    viewModel: SeriesDetailViewModel,
    onBack: () -> Unit,
    onEpisodeSelected: (Long) -> Unit,
) {
    var focusedEpisodeId by rememberSaveable { mutableStateOf<Long?>(null) }
    val series by viewModel.series.collectAsStateWithLifecycle()
    val seasons by viewModel.seasons.collectAsStateWithLifecycle()
    val selectedSeason by viewModel.selectedSeason.collectAsStateWithLifecycle()
    val episodes by viewModel.episodes.collectAsStateWithLifecycle()
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val loadFailed by viewModel.loadFailed.collectAsStateWithLifecycle()
    val favorite by viewModel.favorite.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(series?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = { CatalogFavoriteButton(favorite, viewModel::toggleFavorite) },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = AppSpacing.section),
        ) {
            item {
                Row(
                    Modifier.padding(AppSpacing.screen),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.section),
                ) {
                    com.recthor.torchplayer.ui.components.Artwork(
                        series?.cover,
                        series?.name.orEmpty(),
                        Modifier.width(138.dp).aspectRatio(0.68f),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        series?.name?.takeIf(String::isNotBlank)?.let {
                            Text(it, style = MaterialTheme.typography.headlineSmall)
                        }
                        series?.rating.safeRating()?.let { RatingText(it) }
                        series?.releaseDate.safeYear()?.let { MetadataText(it) }
                        series?.genre.safeMetadata()?.let { MetadataText(it) }
                    }
                }
            }
            series?.plot.safeMetadata()?.let { plot ->
                item {
                    Column(Modifier.padding(horizontal = AppSpacing.screen)) {
                        Text(stringResource(R.string.about_series), style = MaterialTheme.typography.titleMedium)
                        Text(plot, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            item {
                Text(
                    stringResource(R.string.seasons),
                    Modifier.padding(start = AppSpacing.screen, top = AppSpacing.section),
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = AppSpacing.screen, vertical = AppSpacing.compact),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.compact),
                ) {
                    items(seasons, key = { it.seasonNumber }) { season ->
                        FilterChip(
                            selected = selectedSeason == season.seasonNumber,
                            onClick = { viewModel.selectSeason(season.seasonNumber) },
                            label = { Text(stringResource(R.string.season_label, season.seasonNumber)) },
                            modifier = Modifier.tvFocusVisual(),
                        )
                    }
                }
            }
            when {
                loading -> item { CatalogLoadingBlock(Modifier.fillMaxWidth().padding(AppSpacing.screen)) }
                loadFailed -> item {
                    Text(
                        stringResource(R.string.series_load_failed),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(AppSpacing.screen),
                    )
                }
                episodes.isEmpty() -> item {
                    CatalogEmptyState(
                        icon = Icons.Outlined.PlayArrow,
                        title = stringResource(R.string.no_episodes),
                        description = stringResource(R.string.empty_state_description),
                        modifier = Modifier.fillParentMaxHeight(0.35f),
                    )
                }
                else -> items(episodes, key = { it.episode.providerEpisodeId }) { episode ->
                    EpisodeRow(
                        item = episode,
                        onClick = { onEpisodeSelected(episode.episode.providerEpisodeId) },
                        shouldRestoreFocus = focusedEpisodeId == episode.episode.providerEpisodeId,
                        onFocused = { focusedEpisodeId = episode.episode.providerEpisodeId },
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodeRow(
    item: EpisodeListItem,
    onClick: () -> Unit,
    shouldRestoreFocus: Boolean,
    onFocused: () -> Unit,
) {
    val episode = item.episode
    val isTv = LocalDeviceFormFactor.current == DeviceFormFactor.TELEVISION
    val focusRequester = remember(episode.providerEpisodeId) { FocusRequester() }
    LaunchedEffect(shouldRestoreFocus, isTv) {
        if (isTv && shouldRestoreFocus) focusRequester.requestFocus()
    }
    Row(
        Modifier.tvFocusVisual()
            .focusRequester(focusRequester)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .fillMaxWidth().clickable(onClick = onClick)
            .padding(horizontal = AppSpacing.screen, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
            Text(
                episode.episodeNumber?.takeIf { it > 0 }?.toString() ?: "•",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.width(AppSpacing.card))
        Column(Modifier.weight(1f)) {
            Text(episode.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            formattedDuration(episode.durationSeconds, episode.duration)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!item.watchCompleted) {
                WatchProgressPolicy.progressFraction(item.watchPositionMs, item.watchDurationMs)?.let { progress ->
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(3.dp),
                    )
                }
            }
        }
        Icon(
            if (item.watchCompleted) Icons.Outlined.CheckCircle else Icons.Outlined.PlayArrow,
            contentDescription = stringResource(
                if (item.watchCompleted) R.string.episode_completed else R.string.play_episode,
            ),
            tint = if (item.watchCompleted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun RatingText(rating: Double) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Star, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(4.dp))
        Text(String.format(Locale.US, "%.1f", rating))
    }
}

@Composable
private fun MetadataText(value: String) {
    Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun formattedDuration(explicitSeconds: Long?, rawDuration: String?): String? =
    DurationTextFormatter.format(
        explicitSeconds = explicitSeconds,
        rawDuration = rawDuration,
        hourUnit = stringResource(R.string.duration_hour_short),
        minuteUnit = stringResource(R.string.duration_minute_short),
    )

private fun Double?.safeRating(): Double? = this?.takeIf { it.isFinite() && it > 0.0 }

private fun String?.safeMetadata(): String? = this?.trim()
    ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) && !it.equals("n/a", ignoreCase = true) }

private fun String?.safeYear(): String? {
    val value = safeMetadata() ?: return null
    val year = Regex("(?:19|20)\\d{2}").find(value)?.value ?: return null
    return year.takeUnless { it == "1970" }
}
