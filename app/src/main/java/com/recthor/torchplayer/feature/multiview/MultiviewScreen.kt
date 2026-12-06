package com.recthor.torchplayer.feature.multiview

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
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
import com.recthor.torchplayer.R
import com.recthor.torchplayer.playback.MultiviewChannel
import com.recthor.torchplayer.playback.MultiviewChannelIdentity
import com.recthor.torchplayer.playback.MultiviewLayoutMode
import com.recthor.torchplayer.playback.MultiviewTilePlaybackState
import com.recthor.torchplayer.playback.MultiviewTileState
import com.recthor.torchplayer.ui.platform.DeviceFormFactor
import com.recthor.torchplayer.ui.platform.LocalDeviceFormFactor
import com.recthor.torchplayer.ui.platform.tvFocusVisual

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
    val isTelevision = LocalDeviceFormFactor.current == DeviceFormFactor.TELEVISION
    val tileFocusRequesters = remember { List(MultiviewLayoutMode.FOUR.tileCount) { FocusRequester() } }
    val layoutFocusRequester = remember { FocusRequester() }
    var focusedTileId by rememberSaveable { mutableIntStateOf(0) }
    var tileActionOverlayId by rememberSaveable { mutableStateOf<Int?>(null) }

    fun exit() {
        viewModel.releaseAll()
        onBack()
    }

    fun restoreTileFocus(tileId: Int) {
        focusedTileId = restoredMultiviewFocusTile(tileId, state.layoutMode)
    }

    fun openPicker(tileId: Int) {
        tileActionOverlayId = null
        restoreTileFocus(tileId)
        viewModel.openPicker(tileId)
    }

    fun handleBack() {
        when {
            isTelevision && state.pickerTileId != null -> viewModel.closePicker()
            isTelevision && tileActionOverlayId != null -> tileActionOverlayId = null
            else -> exit()
        }
    }

    BackHandler(onBack = ::handleBack)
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
    val duplicateChannelText = stringResource(R.string.multiview_duplicate_channel)
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(if (it == DUPLICATE_CHANNEL_MESSAGE) duplicateChannelText else it)
            viewModel.dismissMessage()
        }
    }
    LaunchedEffect(state.layoutMode) {
        restoreTileFocus(focusedTileId)
        tileActionOverlayId = tileActionOverlayId?.takeIf { it < state.layoutMode.tileCount }
    }
    LaunchedEffect(isTelevision, state.pickerTileId, tileActionOverlayId, focusedTileId, state.layoutMode) {
        if (isTelevision && state.pickerTileId == null && tileActionOverlayId == null) {
            tileFocusRequesters[restoredMultiviewFocusTile(focusedTileId, state.layoutMode)].requestFocus()
        }
    }

    Scaffold(
        containerColor = Color.Black,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            MultiviewTopBar(
                layoutMode = state.layoutMode,
                isLandscape = isLandscape,
                isTelevision = isTelevision,
                layoutFocusRequester = layoutFocusRequester,
                onBack = ::handleBack,
                onLayout = {
                    viewModel.changeLayout(it)
                    restoreTileFocus(focusedTileId)
                },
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
                isTelevision = isTelevision,
                focusedTileId = focusedTileId,
                tileActionOverlayId = tileActionOverlayId,
                tileFocusRequesters = tileFocusRequesters,
                playerFor = viewModel::playerFor,
                onSelectAudio = viewModel::selectAudio,
                onChangeChannel = ::openPicker,
                onTileFocused = { focusedTileId = it },
                onTileCenter = { tile ->
                    if (tile.channel == null) {
                        openPicker(tile.tileId)
                    } else if (tile.tileId != state.activeAudioTileId) {
                        viewModel.selectAudio(tile.tileId)
                    } else {
                        tileActionOverlayId = tile.tileId
                    }
                },
                onMoveFocus = { tileId, direction ->
                    val target = tvMultiviewNeighbor(state.layoutMode, isLandscape, tileId, direction)
                    if (target != tileId) {
                        focusedTileId = target
                        tileFocusRequesters[target].requestFocus()
                    } else if (direction == TvGridDirection.UP && tileId < 2) {
                        layoutFocusRequester.requestFocus()
                    }
                },
                onCloseTileActions = { tileActionOverlayId = null },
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
            onSelected = {
                restoreTileFocus(tileId)
                viewModel.selectChannel(tileId, it, preserveActiveAudio = isTelevision)
            },
        )
    }
}

@Composable
private fun MultiviewTopBar(
    layoutMode: MultiviewLayoutMode,
    isLandscape: Boolean,
    isTelevision: Boolean,
    layoutFocusRequester: FocusRequester,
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
        IconButton(onClick = onBack, modifier = Modifier.tvFocusVisual()) {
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
        TextButton(
            onClick = { onLayout(MultiviewLayoutMode.TWO) },
            modifier = Modifier.tvFocusVisual().focusRequester(layoutFocusRequester),
        ) {
            Text(
                stringResource(R.string.multiview_two_tiles),
                color = if (layoutMode == MultiviewLayoutMode.TWO) MaterialTheme.colorScheme.primary else Color.White,
            )
        }
        TextButton(onClick = { onLayout(MultiviewLayoutMode.FOUR) }, modifier = Modifier.tvFocusVisual()) {
            Text(
                stringResource(R.string.multiview_four_tiles),
                color = if (layoutMode == MultiviewLayoutMode.FOUR) MaterialTheme.colorScheme.primary else Color.White,
            )
        }
        if (!isTelevision) {
            IconButton(onClick = onOrientation, modifier = Modifier.tvFocusVisual()) {
                Icon(
                    Icons.Outlined.ScreenRotation,
                    stringResource(if (isLandscape) R.string.return_to_portrait else R.string.switch_to_landscape),
                    tint = Color.White,
                )
            }
        }
    }
}

@Composable
private fun MultiviewGrid(
    tiles: List<MultiviewTileState>,
    layoutMode: MultiviewLayoutMode,
    isLandscape: Boolean,
    activeAudioTileId: Int,
    isTelevision: Boolean,
    focusedTileId: Int,
    tileActionOverlayId: Int?,
    tileFocusRequesters: List<FocusRequester>,
    playerFor: (Int) -> androidx.media3.common.Player?,
    onSelectAudio: (Int) -> Unit,
    onChangeChannel: (Int) -> Unit,
    onTileFocused: (Int) -> Unit,
    onTileCenter: (MultiviewTileState) -> Unit,
    onMoveFocus: (Int, TvGridDirection) -> Unit,
    onCloseTileActions: () -> Unit,
    onFullscreen: (Int) -> Unit,
) {
    if (layoutMode == MultiviewLayoutMode.TWO) {
        if (isLandscape) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                tiles.forEach { tile ->
                    MultiviewTile(tile, tile.tileId == activeAudioTileId, playerFor(tile.tileId), onSelectAudio,
                        onChangeChannel, onFullscreen, isTelevision, tile.tileId == focusedTileId,
                        tile.tileId == tileActionOverlayId, tileFocusRequesters[tile.tileId], onTileFocused,
                        onTileCenter, onMoveFocus, onCloseTileActions, Modifier.weight(1f).fillMaxSize())
                }
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                tiles.forEach { tile ->
                    MultiviewTile(tile, tile.tileId == activeAudioTileId, playerFor(tile.tileId), onSelectAudio,
                        onChangeChannel, onFullscreen, isTelevision, tile.tileId == focusedTileId,
                        tile.tileId == tileActionOverlayId, tileFocusRequesters[tile.tileId], onTileFocused,
                        onTileCenter, onMoveFocus, onCloseTileActions, Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
    } else {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            tiles.chunked(2).forEach { rowTiles ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    rowTiles.forEach { tile ->
                        MultiviewTile(tile, tile.tileId == activeAudioTileId, playerFor(tile.tileId), onSelectAudio,
                            onChangeChannel, onFullscreen, isTelevision, tile.tileId == focusedTileId,
                            tile.tileId == tileActionOverlayId, tileFocusRequesters[tile.tileId], onTileFocused,
                            onTileCenter, onMoveFocus, onCloseTileActions, Modifier.weight(1f).fillMaxSize())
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
    isTelevision: Boolean,
    isFocused: Boolean,
    showTileActions: Boolean,
    focusRequester: FocusRequester,
    onTileFocused: (Int) -> Unit,
    onTileCenter: (MultiviewTileState) -> Unit,
    onMoveFocus: (Int, TvGridDirection) -> Unit,
    onCloseTileActions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val actionFocusRequester = remember(tile.tileId) { FocusRequester() }
    LaunchedEffect(isTelevision, showTileActions) {
        if (isTelevision && showTileActions) actionFocusRequester.requestFocus()
    }
    val televisionFocusModifier = if (isTelevision) {
        Modifier
            .tvFocusVisual()
            .focusRequester(focusRequester)
            .onFocusChanged { if (it.isFocused) onTileFocused(tile.tileId) }
            .focusable()
            .onPreviewKeyEvent { event ->
                if (showTileActions) return@onPreviewKeyEvent false
                val nativeEvent = event.nativeKeyEvent
                if (nativeEvent.action != android.view.KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                when (nativeEvent.keyCode) {
                    android.view.KeyEvent.KEYCODE_DPAD_LEFT -> {
                        onMoveFocus(tile.tileId, TvGridDirection.LEFT)
                        true
                    }
                    android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        onMoveFocus(tile.tileId, TvGridDirection.RIGHT)
                        true
                    }
                    android.view.KeyEvent.KEYCODE_DPAD_UP -> {
                        onMoveFocus(tile.tileId, TvGridDirection.UP)
                        true
                    }
                    android.view.KeyEvent.KEYCODE_DPAD_DOWN -> {
                        onMoveFocus(tile.tileId, TvGridDirection.DOWN)
                        true
                    }
                    android.view.KeyEvent.KEYCODE_DPAD_CENTER,
                    android.view.KeyEvent.KEYCODE_ENTER,
                    android.view.KeyEvent.KEYCODE_NUMPAD_ENTER,
                    -> if (nativeEvent.repeatCount == 0) {
                        onTileCenter(tile)
                        true
                    } else {
                        true
                    }
                    else -> false
                }
            }
    } else {
        Modifier
    }
    Box(
        modifier.then(televisionFocusModifier).background(Color.Black)
            .border(
                width = if (isAudioActive && tile.channel != null) 2.dp else 0.dp,
                color = if (isAudioActive) MaterialTheme.colorScheme.primary else Color.Transparent,
            )
            .then(
                if (!isTelevision) {
                    Modifier.pointerInput(tile.tileId, tile.channel?.identity) {
                        detectTapGestures(
                            onTap = { onSelectAudio(tile.tileId) },
                            onDoubleTap = { if (tile.channel != null) onFullscreen(tile.tileId) },
                        )
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        if (player != null && tile.playerAttached) {
            AndroidView(
                factory = { context ->
                    PlayerView(context).apply {
                        useController = false
                        if (isTelevision) {
                            isFocusable = false
                            isFocusableInTouchMode = false
                        }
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
                if (isTelevision) {
                    Text(stringResource(R.string.multiview_select_channel), color = Color.White)
                } else {
                    TextButton(onClick = { onChangeChannel(tile.tileId) }) {
                        Text(stringResource(R.string.multiview_select_channel))
                    }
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
            if (!isTelevision) {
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
            if (isTelevision && showTileActions) {
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
                    color = Color.Black.copy(alpha = 0.86f),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Row(
                        Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TextButton(
                            onClick = { onFullscreen(tile.tileId) },
                            modifier = Modifier.tvFocusVisual().focusRequester(actionFocusRequester),
                        ) {
                            Text(stringResource(R.string.multiview_open_fullscreen), color = Color.White)
                        }
                        TextButton(onClick = { onChangeChannel(tile.tileId) }, modifier = Modifier.tvFocusVisual()) {
                            Text(stringResource(R.string.multiview_change_channel), color = Color.White)
                        }
                        TextButton(onClick = onCloseTileActions, modifier = Modifier.tvFocusVisual()) {
                            Text(stringResource(R.string.close), color = Color.White)
                        }
                    }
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
    val isTelevision = LocalDeviceFormFactor.current == DeviceFormFactor.TELEVISION
    val searchFocusRequester = remember { FocusRequester() }
    val query by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedCategoryId.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val channels = viewModel.pickerChannels.collectAsLazyPagingItems()
    LaunchedEffect(isTelevision) {
        if (isTelevision) searchFocusRequester.requestFocus()
    }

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
            IconButton(onClick = onDismiss, modifier = Modifier.tvFocusVisual()) {
                Icon(Icons.Outlined.Close, stringResource(R.string.close))
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = viewModel::updateSearch,
            modifier = Modifier.tvFocusVisual().focusRequester(searchFocusRequester)
                .fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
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
                            modifier = Modifier.tvFocusVisual(),
                        )
                    }
                    items(categories, key = MultiviewCategory::id) { category ->
                        FilterChip(
                            selected = selectedCategory == category.id,
                            onClick = { viewModel.updateCategory(category.id) },
                            label = { Text(category.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.tvFocusVisual(),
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
                        modifier = Modifier.tvFocusVisual().clickable { onSelected(channel) },
                    )
                }
            }
        }
        Spacer(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)))
    }
}
