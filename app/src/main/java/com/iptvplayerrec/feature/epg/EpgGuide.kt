package com.iptvplayerrec.feature.epg

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.map
import com.iptvplayerrec.R
import com.iptvplayerrec.data.local.EpgProgramEntity
import com.iptvplayerrec.data.local.SourceType
import com.iptvplayerrec.data.m3u.ContentType
import com.iptvplayerrec.data.repository.PlaylistRepository
import com.iptvplayerrec.data.repository.XtreamRepository
import com.iptvplayerrec.feature.library.CatalogEmptyState
import com.iptvplayerrec.feature.library.CatalogLoadingBlock
import com.iptvplayerrec.playback.LiveBrowseContext
import com.iptvplayerrec.ui.components.ChannelLogo
import com.iptvplayerrec.ui.platform.DeviceFormFactor
import com.iptvplayerrec.ui.platform.LocalDeviceFormFactor
import com.iptvplayerrec.ui.platform.tvFocusVisual
import com.iptvplayerrec.ui.theme.AppSpacing
import com.iptvplayerrec.ui.theme.RecTvColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

data class GuideChannel(val id: Long, val name: String, val logoUrl: String?)

/** Time window the guide shows: from the last half hour mark, [GUIDE_HOURS] ahead. */
internal data class GuideWindow(val startMs: Long, val endMs: Long) {
    val minutes: Int get() = ((endMs - startMs) / 60_000L).toInt()

    companion object {
        private const val HALF_HOUR_MS = 30 * 60_000L
        fun around(nowMs: Long) = (nowMs - nowMs % HALF_HOUR_MS).let { GuideWindow(it, it + GUIDE_HOURS * 2 * HALF_HOUR_MS) }
    }
}

/**
 * A program cell's place in the window, in minutes from the window start; programs are
 * clipped to the window so a show that began earlier still starts at the left edge.
 */
internal data class GuideSlot(val program: EpgProgramEntity, val startMinute: Int, val lengthMinutes: Int)

internal fun guideSlots(programs: List<EpgProgramEntity>, window: GuideWindow): List<GuideSlot> {
    var cursor = 0
    return programs.sortedBy { it.startTime }.mapNotNull { program ->
        val start = ((maxOf(program.startTime, window.startMs) - window.startMs) / 60_000L).toInt().coerceAtLeast(cursor)
        val end = ((minOf(program.endTime, window.endMs) - window.startMs) / 60_000L).toInt()
        if (end <= start) return@mapNotNull null
        cursor = end
        GuideSlot(program, start, end - start)
    }
}

internal const val GUIDE_HOURS = 4

@OptIn(ExperimentalCoroutinesApi::class)
class EpgGuideViewModel(
    private val playlistRepository: PlaylistRepository,
    private val xtreamRepository: XtreamRepository,
    private val profileId: Long,
    private val sourceType: SourceType,
) : ViewModel() {
    internal val window = GuideWindow.around(System.currentTimeMillis())
    private val mutableFavoritesOnly = MutableStateFlow(false)
    val favoritesOnly: StateFlow<Boolean> = mutableFavoritesOnly.asStateFlow()

    val channels: Flow<PagingData<GuideChannel>> = mutableFavoritesOnly.flatMapLatest { favorites ->
        when (sourceType) {
            SourceType.M3U -> playlistRepository.pagedChannels(profileId, ContentType.LIVE, null, "", favorites)
                .map { page -> page.map { GuideChannel(it.id, it.name, it.logoUrl) } }
            SourceType.XTREAM -> xtreamRepository.pagedLive(profileId, null, "", favorites)
                .map { page -> page.map { GuideChannel(it.providerStreamId, it.name, it.imageUrl) } }
        }
    }.cachedIn(viewModelScope)

    fun setFavoritesOnly(value: Boolean) { mutableFavoritesOnly.value = value }

    fun programs(channelId: Long): Flow<List<EpgProgramEntity>> = when (sourceType) {
        SourceType.M3U -> playlistRepository.observeGuide(channelId, window.startMs, window.endMs)
        SourceType.XTREAM -> xtreamRepository.observeGuide(profileId, channelId, window.startMs, window.endMs)
    }

    class Factory(
        private val playlistRepository: PlaylistRepository,
        private val xtreamRepository: XtreamRepository,
        private val profileId: Long,
        private val sourceType: SourceType,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            EpgGuideViewModel(playlistRepository, xtreamRepository, profileId, sourceType) as T
    }
}

private val timeFormat get() = SimpleDateFormat("HH:mm", Locale.getDefault())

@Composable
fun EpgGuideScreen(
    viewModel: EpgGuideViewModel,
    onOpenChannel: (Long, LiveBrowseContext) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isTv = LocalDeviceFormFactor.current == DeviceFormFactor.TELEVISION
    val channelColumn = if (isTv) 220.dp else 132.dp
    val dpPerMinute = if (isTv) 5.dp else 4.dp
    val rowHeight = if (isTv) 68.dp else 64.dp
    val window = viewModel.window
    val favoritesOnly by viewModel.favoritesOnly.collectAsStateWithLifecycle()
    val channels = viewModel.channels.collectAsLazyPagingItems()
    val timeline = rememberScrollState()
    val density = LocalDensity.current
    val nowMinute = ((System.currentTimeMillis() - window.startMs) / 60_000L).toInt()
    LaunchedEffect(Unit) {
        // Start with "now" near the left edge, keeping a little of what just ran.
        timeline.scrollTo(with(density) { (dpPerMinute * (nowMinute - 15).coerceAtLeast(0)).roundToPx() })
    }
    val context = LiveBrowseContext(favorites = favoritesOnly)

    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = AppSpacing.screen, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose, modifier = Modifier.tvFocusVisual()) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back))
            }
            Text(
                stringResource(R.string.tv_guide),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            FilterChip(
                selected = !favoritesOnly,
                onClick = { viewModel.setFavoritesOnly(false) },
                label = { Text(stringResource(R.string.all)) },
                modifier = Modifier.tvFocusVisual(),
            )
            Spacer(Modifier.width(8.dp))
            FilterChip(
                selected = favoritesOnly,
                onClick = { viewModel.setFavoritesOnly(true) },
                label = { Text(stringResource(R.string.favorites)) },
                modifier = Modifier.tvFocusVisual(),
            )
        }
        // Time ruler
        Row(Modifier.fillMaxWidth().height(28.dp)) {
            Spacer(Modifier.width(channelColumn))
            Box(Modifier.weight(1f).horizontalScroll(timeline)) {
                Box(Modifier.width(dpPerMinute * window.minutes).fillMaxHeight()) {
                    for (half in 0 until GUIDE_HOURS * 2) {
                        Text(
                            timeFormat.format(Date(window.startMs + half * 30 * 60_000L)),
                            modifier = Modifier.offset(x = dpPerMinute * (half * 30)).padding(start = 6.dp, top = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    NowMarker(dpPerMinute * nowMinute)
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                contentPadding = PaddingValues(bottom = AppSpacing.section),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(count = channels.itemCount, key = { index -> channels[index]?.id ?: index }) { index ->
                    val channel = channels[index] ?: return@items
                    GuideRow(
                        channel = channel,
                        programs = remember(channel.id) { viewModel.programs(channel.id) },
                        window = window,
                        timeline = timeline,
                        channelColumn = channelColumn,
                        dpPerMinute = dpPerMinute,
                        rowHeight = rowHeight,
                        nowMinute = nowMinute,
                        onOpen = { onOpenChannel(channel.id, context) },
                    )
                }
            }
            when {
                channels.loadState.refresh is LoadState.Loading && channels.itemCount == 0 ->
                    CatalogLoadingBlock(Modifier.fillMaxWidth().height(rowHeight).padding(horizontal = AppSpacing.screen))
                channels.itemCount == 0 -> CatalogEmptyState(
                    icon = Icons.Outlined.CalendarMonth,
                    title = stringResource(if (favoritesOnly) R.string.guide_no_favorites else R.string.guide_empty),
                    description = stringResource(R.string.guide_empty_hint),
                )
            }
        }
    }
}

@Composable
private fun NowMarker(x: Dp) {
    Box(
        Modifier
            .offset(x = x)
            .width(2.dp)
            .fillMaxHeight()
            .background(RecTvColors.LiveRed),
    )
}

@Composable
private fun GuideRow(
    channel: GuideChannel,
    programs: Flow<List<EpgProgramEntity>>,
    window: GuideWindow,
    timeline: ScrollState,
    channelColumn: Dp,
    dpPerMinute: Dp,
    rowHeight: Dp,
    nowMinute: Int,
    onOpen: () -> Unit,
) {
    val list by programs.collectAsState(initial = emptyList())
    val slots = remember(list) { guideSlots(list, window) }
    Row(Modifier.fillMaxWidth().height(rowHeight)) {
        Row(
            Modifier
                .width(channelColumn)
                .fillMaxHeight()
                .padding(start = 8.dp, end = 6.dp)
                .tvFocusVisual()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onOpen)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelLogo(channel.logoUrl, channel.name, 36.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                channel.name,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.weight(1f).fillMaxHeight().horizontalScroll(timeline)) {
            Box(Modifier.width(dpPerMinute * window.minutes).fillMaxHeight()) {
                if (slots.isEmpty()) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .padding(2.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            stringResource(R.string.guide_no_info),
                            modifier = Modifier.padding(start = 12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                slots.forEach { slot ->
                    val airing = nowMinute in slot.startMinute until slot.startMinute + slot.lengthMinutes
                    ProgramCell(
                        slot = slot,
                        airing = airing,
                        modifier = Modifier
                            .offset(x = dpPerMinute * slot.startMinute)
                            .width(dpPerMinute * slot.lengthMinutes)
                            .fillMaxHeight(),
                        onClick = onOpen,
                    )
                }
                NowMarker(dpPerMinute * nowMinute)
            }
        }
    }
}

@Composable
private fun ProgramCell(slot: GuideSlot, airing: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .padding(2.dp)
            .tvFocusVisual()
            .clip(shape)
            .background(
                if (airing) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            )
            .then(if (airing) Modifier.border(1.dp, RecTvColors.Violet.copy(alpha = 0.6f), shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Column {
            Text(
                slot.program.title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (airing) FontWeight.Bold else FontWeight.Medium,
                color = if (airing) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${timeFormat.format(Date(slot.program.startTime))} – ${timeFormat.format(Date(slot.program.endTime))}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
