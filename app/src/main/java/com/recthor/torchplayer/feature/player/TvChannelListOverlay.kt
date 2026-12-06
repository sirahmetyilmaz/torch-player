package com.recthor.torchplayer.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.compose.collectAsLazyPagingItems
import coil3.compose.AsyncImage
import com.recthor.torchplayer.R
import com.recthor.torchplayer.ui.platform.tvFocusVisual
import kotlinx.coroutines.flow.Flow
import androidx.paging.PagingData

/**
 * Left-side TV channel list shown over live playback. The current channel is scrolled into view
 * and focused so the remote immediately moves relative to what is playing.
 */
@Composable
internal fun TvChannelListOverlay(
    channels: Flow<PagingData<LiveChannelListEntry>>,
    currentChannelId: Long?,
    onSelect: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val items = channels.collectAsLazyPagingItems()
    val listState = rememberLazyListState()
    val currentRequester = remember { FocusRequester() }
    val firstRequester = remember { FocusRequester() }
    var initialFocusDone by remember { mutableStateOf(false) }

    LaunchedEffect(items.itemCount) {
        if (initialFocusDone || items.itemCount == 0) return@LaunchedEffect
        val index = items.itemSnapshotList.indexOfFirst { it?.id == currentChannelId }
        if (index >= 0) {
            listState.scrollToItem((index - 3).coerceAtLeast(0))
            initialFocusDone = runCatching { currentRequester.requestFocus() }.isSuccess
        } else {
            // Current channel is not among the loaded rows (deep in a large list): start at the top.
            initialFocusDone = runCatching { firstRequester.requestFocus() }.isSuccess
        }
    }

    Box(
        modifier
            .fillMaxHeight()
            .width(PANEL_WIDTH)
            .background(
                Brush.horizontalGradient(
                    listOf(Color.Black.copy(alpha = 0.92f), Color.Black.copy(alpha = 0.78f)),
                ),
            ),
    ) {
        Column(Modifier.fillMaxHeight()) {
            Text(
                stringResource(R.string.live_tv),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                modifier = Modifier.padding(start = 24.dp, top = 20.dp, bottom = 8.dp),
            )
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(
                    count = items.itemCount,
                    key = { index -> items.peek(index)?.id ?: -index - 1L },
                ) { index ->
                    val entry = items[index] ?: return@items
                    val requester = when {
                        entry.id == currentChannelId -> currentRequester
                        index == 0 -> firstRequester
                        else -> null
                    }
                    ChannelListRow(
                        entry = entry,
                        isCurrent = entry.id == currentChannelId,
                        onClick = { onSelect(entry.id) },
                        modifier = if (requester != null) Modifier.focusRequester(requester) else Modifier,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChannelListRow(
    entry: LiveChannelListEntry,
    isCurrent: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.tvFocusVisual().fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (isCurrent) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
        } else {
            Color.White.copy(alpha = 0.06f)
        },
        contentColor = Color.White,
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center,
            ) {
                if (!entry.imageUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = entry.imageUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(40.dp),
                    )
                } else {
                    Text(entry.name.take(1).uppercase(), fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    entry.name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                )
                entry.currentProgramTitle?.takeIf(String::isNotBlank)?.let {
                    Text(
                        it,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.7f),
                    )
                }
            }
        }
    }
}

private val PANEL_WIDTH = 380.dp
