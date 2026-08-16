package com.iptvplayerrec.feature.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.PlayerView
import com.iptvplayerrec.R
import com.iptvplayerrec.playback.PlaybackErrorType
import com.iptvplayerrec.playback.PlaybackStatus
import kotlinx.coroutines.delay

@Composable
fun ChannelPlayerScreen(
    viewModel: PlayerScreenViewModel,
    isFullscreen: Boolean,
    onBack: () -> Unit,
    onFullscreenChange: (Boolean) -> Unit,
) {
    val title by viewModel.title.collectAsStateWithLifecycle()
    val snapshot by viewModel.controller.snapshot.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestFullscreen by rememberUpdatedState(isFullscreen)
    var controlsVisible by rememberSaveable { androidx.compose.runtime.mutableStateOf(true) }
    var autoHideToken by rememberSaveable { mutableIntStateOf(0) }

    fun showControls() {
        controlsVisible = true
        autoHideToken++
    }

    fun handleBack() {
        if (isFullscreen) onFullscreenChange(false) else onBack()
    }

    BackHandler(onBack = ::handleBack)

    LaunchedEffect(controlsVisible, autoHideToken) {
        if (controlsVisible) {
            delay(CONTROL_AUTO_HIDE_MS)
            controlsVisible = false
        }
    }

    LaunchedEffect(snapshot.status) {
        if (snapshot.status in setOf(PlaybackStatus.PAUSED, PlaybackStatus.ENDED, PlaybackStatus.FAILED)) {
            showControls()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) viewModel.onAppBackgrounded()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (latestFullscreen) onFullscreenChange(false)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures {
                    if (controlsVisible) controlsVisible = false else showControls()
                }
            },
    ) {
        AndroidView(
            factory = { context ->
                PlayerView(context).apply {
                    player = viewModel.controller.player
                    useController = false
                    contentDescription = context.getString(R.string.player_surface_description)
                }
            },
            update = { it.player = viewModel.controller.player },
            modifier = Modifier.fillMaxSize(),
        )
        if (title == null || snapshot.status == PlaybackStatus.BUFFERING) {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
        AnimatedVisibility(
            visible = controlsVisible,
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.62f))
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                PlayerTopControls(
                        channelName = title.orEmpty(),
                    isFullscreen = isFullscreen,
                    onBack = {
                        showControls()
                        handleBack()
                    },
                    onFullscreen = {
                        showControls()
                        onFullscreenChange(!isFullscreen)
                    },
                )
            }
        }
        AnimatedVisibility(
            visible = controlsVisible,
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.62f))
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                Button(onClick = {
                    viewModel.controller.togglePlayPause()
                    showControls()
                }) {
                    Text(stringResource(if (snapshot.isPlaying) R.string.pause else R.string.play))
                }
            }
        }
        snapshot.error?.let { error ->
            Column(
                modifier = Modifier.align(Alignment.Center).padding(24.dp)
                    .background(MaterialTheme.colorScheme.errorContainer).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(playbackErrorText(error.type), color = MaterialTheme.colorScheme.onErrorContainer)
                error.httpResponseCode?.let {
                    Text(stringResource(R.string.technical_http_response_code, it))
                }
            }
        }
    }
}

@Composable
private fun PlayerTopControls(
    channelName: String,
    isFullscreen: Boolean,
    onBack: () -> Unit,
    onFullscreen: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < COMPACT_PLAYER_WIDTH) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayerBackButton(onBack)
                    PlayerFullscreenButton(isFullscreen, onFullscreen)
                }
                PlayerChannelTitle(channelName, Modifier.fillMaxWidth().padding(horizontal = 8.dp))
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlayerBackButton(onBack)
                PlayerChannelTitle(channelName, Modifier.weight(1f).padding(horizontal = 8.dp))
                PlayerFullscreenButton(isFullscreen, onFullscreen)
            }
        }
    }
}

@Composable
private fun PlayerBackButton(onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Text(stringResource(R.string.back), maxLines = 1, softWrap = false)
    }
}

@Composable
private fun PlayerFullscreenButton(isFullscreen: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Text(
            stringResource(if (isFullscreen) R.string.exit_fullscreen else R.string.enter_fullscreen),
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun PlayerChannelTitle(channelName: String, modifier: Modifier) {
    Text(
        text = channelName,
        color = Color.White,
        style = MaterialTheme.typography.titleMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
private fun playbackErrorText(type: PlaybackErrorType): String = when (type) {
    PlaybackErrorType.CLEARTEXT_NOT_PERMITTED -> stringResource(R.string.error_cleartext_not_permitted)
    PlaybackErrorType.DNS_LOOKUP_FAILED -> stringResource(R.string.error_dns_lookup_failed)
    PlaybackErrorType.CONNECTION_REFUSED -> stringResource(R.string.error_connection_refused)
    PlaybackErrorType.CONNECTION_RESET -> stringResource(R.string.error_connection_reset)
    PlaybackErrorType.NETWORK_CONNECTION -> stringResource(R.string.error_network_connection)
    PlaybackErrorType.NETWORK_TIMEOUT -> stringResource(R.string.error_network_timeout)
    PlaybackErrorType.TLS_CONNECTION -> stringResource(R.string.error_tls_connection)
    PlaybackErrorType.SOCKET -> stringResource(R.string.error_socket)
    PlaybackErrorType.HTTP_RESPONSE -> stringResource(R.string.error_http_response)
    PlaybackErrorType.HTTP_DATA_SOURCE -> stringResource(R.string.error_http_data_source)
    PlaybackErrorType.DECODER -> stringResource(R.string.error_decoder)
    PlaybackErrorType.FORMAT_UNSUPPORTED -> stringResource(R.string.error_format_unsupported)
    PlaybackErrorType.UNKNOWN -> stringResource(R.string.error_playback_generic)
}

private const val CONTROL_AUTO_HIDE_MS = 3_000L
private val COMPACT_PLAYER_WIDTH = 360.dp
