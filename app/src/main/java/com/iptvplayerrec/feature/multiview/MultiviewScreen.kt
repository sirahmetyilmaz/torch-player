package com.iptvplayerrec.feature.multiview

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Cached
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import coil3.compose.AsyncImage
import com.iptvplayerrec.R
import com.iptvplayerrec.playback.MultiviewChannel
import com.iptvplayerrec.playback.MultiviewChannelIdentity
import com.iptvplayerrec.playback.MultiviewLayoutMode
import com.iptvplayerrec.playback.MultiviewTilePlaybackState
import com.iptvplayerrec.playback.MultiviewTileState

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@Composable
fun MultiviewScreen(
    viewModel: MultiviewViewModel,
    onBack: () -> Unit,
    onFullscreenChange: (Boolean) -> Unit,
    onOpenFullscreen: (MultiviewChannelIdentity) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val snackbarHostState = remember { SnackbarHostState() }

    fun exit() {
        viewModel.releaseAll()
        onBack()
    }

    BackHandler(onBack = ::exit)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (!viewModel.onForeground()) exit()
                Lifecycle.Event.ON_STOP -> viewModel.onBackground()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.dismissMessage()
        }
    }

    Scaffold(
        containerColor = Color.Black,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            MultiviewTopBar(
                layoutMode = state.layoutMode,
                isLandscape = isLandscape,
                onBack = ::exit,
                onLayout = viewModel::changeLayout,
                onOrientation = { onFullscreenChange(!isLandscape) },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).background(Color.Black)) {
            MultiviewGrid(
                tiles = state.visibleTiles,
                layoutMode = state.layoutMode,
                isLandscape = isLandscape,
                activeAudioTileId = state.activeAudioTileId,
                playerFor = viewModel::playerFor,
                onSelectAudio = viewModel::selectAudio,
                onChangeChannel = viewModel::openPicker,
                onFullscreen = { tileId ->
                    viewModel.fullscreenIdentity(tileId)?.let { identity ->
                        viewModel.releaseAll()
                        onOpenFullscreen(identity)
                    }
                },
            )
        }
    }

    state.pickerTileId?.let { tileId ->
        ChannelPickerSheet(
            viewModel = viewModel,
            onDismiss = viewModel::closePicker,
            onSelected = { viewModel.selectChannel(tileId, it) },
        )
    }
}

@Composable
private fun MultiviewTopBar(
    layoutMode: MultiviewLayoutMode,
    isLandscape: Boolean,
    onBack: () -> Unit,
    onLayout: (MultiviewLayoutMode) -> Unit,
    onOrientation: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.94f))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back), tint = Color.White)
        }
        Icon(Icons.Outlined.GridView, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(
            stringResource(R.string.multiview_title),
            Modifier.weight(1f).padding(start = 8.dp),
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        TextButton(onClick = { onLayout(MultiviewLayoutMode.TWO) }) {
            Text(
                stringResource(R.string.multiview_two_tiles),
                color = if (layoutMode == MultiviewLayoutMode.TWO) MaterialTheme.colorScheme.primary else Color.White,
            )
        }
        TextButton(onClick = { onLayout(MultiviewLayoutMode.FOUR) }) {
            Text(
                stringResource(R.string.multiview_four_tiles),
                color = if (layoutMode == MultiviewLayoutMode.FOUR) MaterialTheme.colorScheme.primary else Color.White,
            )
        }
        IconButton(onClick = onOrientation) {
            Icon(
                Icons.Outlined.ScreenRotation,
                stringResource(if (isLandscape) R.string.return_to_portrait else R.string.switch_to_landscape),
                tint = Color.White,
            )
        }
    }
}

@Composable
private fun MultiviewGrid(
    tiles: List<MultiviewTileState>,
    layoutMode: MultiviewLayoutMode,
    isLandscape: Boolean,
    activeAudioTileId: Int,
    playerFor: (Int) -> androidx.media3.common.Player?,
    onSelectAudio: (Int) -> Unit,
    onChangeChannel: (Int) -> Unit,
    onFullscreen: (Int) -> Unit,
) {
    if (layoutMode == MultiviewLayoutMode.TWO) {
        if (isLandscape) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                tiles.forEach { tile ->
                    MultiviewTile(tile, tile.tileId == activeAudioTileId, playerFor(tile.tileId), onSelectAudio,
                        onChangeChannel, onFullscreen, Modifier.weight(1f).fillMaxSize())
                }
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                tiles.forEach { tile ->
                    MultiviewTile(tile, tile.tileId == activeAudioTileId, playerFor(tile.tileId), onSelectAudio,
                        onChangeChannel, onFullscreen, Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
    } else {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            tiles.chunked(2).forEach { rowTiles ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    rowTiles.forEach { tile ->
                        MultiviewTile(tile, tile.tileId == activeAudioTileId, playerFor(tile.tileId), onSelectAudio,
                            onChangeChannel, onFullscreen, Modifier.weight(1f).fillMaxSize())
                    }
                }
            }
        }
    }
}

@Composable
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
private fun MultiviewTile(
    tile: MultiviewTileState,
    isAudioActive: Boolean,
    player: androidx.media3.common.Player?,
    onSelectAudio: (Int) -> Unit,
    onChangeChannel: (Int) -> Unit,
    onFullscreen: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier.background(Color.Black)
            .border(
                width = if (isAudioActive && tile.channel != null) 2.dp else 0.dp,
                color = if (isAudioActive) MaterialTheme.colorScheme.primary else Color.Transparent,
            )
            .pointerInput(tile.tileId, tile.channel?.identity) {
                detectTapGestures(
                    onTap = { onSelectAudio(tile.tileId) },
                    onDoubleTap = { if (tile.channel != null) onFullscreen(tile.tileId) },
                )
            },
    ) {
        if (player != null && tile.playerAttached) {
            AndroidView(
                factory = { context ->
                    PlayerView(context).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        this.player = player
                    }
                },
                update = { it.player = player },
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (tile.channel == null) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.Add, contentDescription = null, tint = Color.White.copy(alpha = 0.76f))
                TextButton(onClick = { onChangeChannel(tile.tileId) }) {
                    Text(stringResource(R.string.multiview_select_channel))
                }
            }
        } else {
            Surface(
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                color = Color.Black.copy(alpha = 0.68f),
                shape = MaterialTheme.shapes.small,
            ) {
                Row(
                    Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isAudioActive) {
                        Icon(
                            Icons.AutoMirrored.Outlined.VolumeUp,
                            stringResource(R.string.multiview_active_audio),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.size(5.dp))
                    }
                    Column {
                        Text(
                            tile.channel.name,
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        tile.channel.currentProgramTitle?.let {
                            Text(
                                it,
                                color = Color.White.copy(alpha = 0.72f),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            Row(
                Modifier.align(Alignment.TopEnd).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                IconButton(onClick = { onChangeChannel(tile.tileId) }) {
                    Icon(Icons.Outlined.Cached, stringResource(R.string.multiview_change_channel), tint = Color.White)
                }
                IconButton(onClick = { onFullscreen(tile.tileId) }) {
                    Icon(Icons.Outlined.Fullscreen, stringResource(R.string.multiview_open_fullscreen), tint = Color.White)
                }
            }
        }
        when (tile.playbackState) {
            MultiviewTilePlaybackState.LOADING -> CircularProgressIndicator(
                Modifier.align(Alignment.Center).size(34.dp),
                color = Color.White,
            )
            MultiviewTilePlaybackState.ERROR -> Surface(
                modifier = Modifier.align(Alignment.Center).padding(16.dp),
                color = Color.Black.copy(alpha = 0.74f),
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(
                    stringResource(R.string.multiview_channel_error),
                    Modifier.padding(12.dp),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            else -> Unit
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChannelPickerSheet(
    viewModel: MultiviewViewModel,
    onDismiss: () -> Unit,
    onSelected: (MultiviewChannel) -> Unit,
) {
    val query by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedCategoryId.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val channels = viewModel.pickerChannels.collectAsLazyPagingItems()

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.multiview_choose_channel),
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            IconButton(onClick = onDismiss) {
                Icon(Icons.Outlined.Close, stringResource(R.string.close))
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = viewModel::updateSearch,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            label = { Text(stringResource(R.string.search)) },
            singleLine = true,
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
            contentPadding = PaddingValues(bottom = 20.dp),
        ) {
            item {
                LazyRow(
                    Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { viewModel.updateCategory(null) },
                            label = { Text(stringResource(R.string.all)) },
                        )
                    }
                    items(categories, key = MultiviewCategory::id) { category ->
                        FilterChip(
                            selected = selectedCategory == category.id,
                            onClick = { viewModel.updateCategory(category.id) },
                            label = { Text(category.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }
            items(
                count = channels.itemCount,
                key = channels.itemKey { "${it.identity.sourceType}-${it.identity.contentId}" },
            ) { index ->
                channels[index]?.let { channel ->
                    ListItem(
                        headlineContent = { Text(channel.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = channel.currentProgramTitle?.let { title ->
                            { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        },
                        leadingContent = channel.imageUrl?.let { imageUrl ->
                            {
                                AsyncImage(
                                    model = imageUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.size(42.dp),
                                )
                            }
                        },
                        modifier = Modifier.clickable { onSelected(channel) },
                    )
                }
            }
        }
        Spacer(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)))
    }
}
