package com.recthor.torchplayer.feature.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.CastConnected
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.PlayerView
import androidx.media3.common.util.UnstableApi
import com.recthor.torchplayer.R
import com.recthor.torchplayer.playback.GestureDirection
import com.recthor.torchplayer.playback.LiveTimeshiftState
import com.recthor.torchplayer.playback.MultiviewChannelIdentity
import com.recthor.torchplayer.playback.TimeshiftStatus
import com.recthor.torchplayer.data.local.EpgNowNext
import com.recthor.torchplayer.data.epg.EpgPolicy
import com.recthor.torchplayer.feature.epg.formatEpgRange
import com.recthor.torchplayer.feature.epg.formatEpgTime
import com.recthor.torchplayer.feature.cast.TorchCastButton
import com.recthor.torchplayer.playback.PlaybackErrorType
import com.recthor.torchplayer.playback.PlaybackMediaInfo
import com.recthor.torchplayer.playback.PlaybackRecoveryUiState
import com.recthor.torchplayer.playback.PlaybackStatus
import com.recthor.torchplayer.playback.PlayerContentType
import com.recthor.torchplayer.playback.PlayerMenuPage
import com.recthor.torchplayer.playback.PlayerOrientationTarget
import com.recthor.torchplayer.playback.PlayerResizeMode
import com.recthor.torchplayer.playback.PlayerTrackOption
import com.recthor.torchplayer.playback.PlayerTrackType
import com.recthor.torchplayer.playback.SupportedPlaybackSpeeds
import com.recthor.torchplayer.playback.backDestination
import com.recthor.torchplayer.playback.clampSeekPosition
import com.recthor.torchplayer.playback.clampTimeshiftPosition
import com.recthor.torchplayer.playback.shouldExposeLiveTimeshiftControls
import com.recthor.torchplayer.playback.capabilities
import com.recthor.torchplayer.playback.formatMediaTime
import com.recthor.torchplayer.playback.formatPlaybackSpeed
import com.recthor.torchplayer.playback.resolveGestureDirection
import com.recthor.torchplayer.playback.nextOrientationTarget
import com.recthor.torchplayer.playback.toMedia3ResizeMode
import com.recthor.torchplayer.ui.platform.DeviceFormFactor
import com.recthor.torchplayer.ui.platform.LocalDeviceFormFactor
import com.recthor.torchplayer.ui.platform.tvFocusVisual
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import coil3.compose.AsyncImage

@OptIn(ExperimentalMaterial3Api::class)
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@Composable
fun ChannelPlayerScreen(
    viewModel: PlayerScreenViewModel,
    isFullscreen: Boolean,
    onBack: () -> Unit,
    onFullscreenChange: (Boolean) -> Unit,
    supportsPictureInPicture: Boolean,
    isInPictureInPicture: Boolean,
    onEnterPictureInPicture: () -> Unit,
    onPreviousEpisode: ((Long) -> Unit)? = null,
    onNextEpisode: ((Long) -> Unit)? = null,
    onOpenMultiview: ((MultiviewChannelIdentity) -> Unit)? = null,
) {
    val title by viewModel.title.collectAsStateWithLifecycle()
    val contentType by viewModel.contentType.collectAsStateWithLifecycle()
    val previousEpisodeId by viewModel.previousEpisodeId.collectAsStateWithLifecycle()
    val nextEpisodeId by viewModel.nextEpisodeId.collectAsStateWithLifecycle()
    val recoveryState by viewModel.recoveryState.collectAsStateWithLifecycle()
    val channelChange by viewModel.channelChange.collectAsStateWithLifecycle()
    val resumePrompt by viewModel.resumePrompt.collectAsStateWithLifecycle()
    val isFavorite by viewModel.isFavorite.collectAsStateWithLifecycle()
    val epgNowNext by viewModel.epgNowNext.collectAsStateWithLifecycle()
    val multiviewEntry by viewModel.multiviewEntry.collectAsStateWithLifecycle()
    val currentLiveChannelId by viewModel.currentLiveChannelId.collectAsStateWithLifecycle()
    val castState by viewModel.controller.castState.collectAsStateWithLifecycle()
    val snapshot by viewModel.controller.snapshot.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val formFactor = LocalDeviceFormFactor.current
    val isTelevision = formFactor == DeviceFormFactor.TELEVISION
    val activity = remember(context) { context.findActivity() }
    val originalWindowBrightness = remember(activity) { activity?.window?.attributes?.screenBrightness }
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val latestPictureInPicture by rememberUpdatedState(isInPictureInPicture)
    val capabilities = contentType.capabilities()
    val isVod = capabilities.showsVodControls
    val timeshift = snapshot.liveTimeshift
    val canVodSeek = isVod && snapshot.isSeekable && snapshot.durationMs != null
    val canTimeshiftSeek = shouldExposeLiveTimeshiftControls(contentType, timeshift)
    val canSeek = canVodSeek || canTimeshiftSeek
    val seekDurationMs = if (canTimeshiftSeek) timeshift.windowEndMs else snapshot.durationMs
    val isRecovering = recoveryState is PlaybackRecoveryUiState.Reconnecting
    val sleepTimer = LocalSleepTimer.current
    val sleepRemaining by (sleepTimer?.remainingMs ?: remember { kotlinx.coroutines.flow.MutableStateFlow<Long?>(null) })
        .collectAsStateWithLifecycle()

    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    var controlsLocked by rememberSaveable { mutableStateOf(false) }
    var autoHideToken by rememberSaveable { mutableIntStateOf(0) }
    var activeSheet by remember { mutableStateOf<PlayerMenuPage?>(null) }
    var channelListOpen by remember { mutableStateOf(false) }
    var typedChannelNumber by remember { mutableStateOf("") }
    var selectedResizeMode by rememberSaveable { mutableStateOf(PlayerResizeMode.FIT) }
    var scrubPositionMs by remember { mutableStateOf<Long?>(null) }
    var gestureFeedback by remember { mutableStateOf<GestureFeedback?>(null) }
    var feedbackToken by remember { mutableIntStateOf(0) }
    var temporarySpeedActive by remember { mutableStateOf(false) }
    var playerSize by remember { mutableStateOf(IntSize.Zero) }
    val playerSurfaceFocusRequester = remember { FocusRequester() }
    val playPauseFocusRequester = remember { FocusRequester() }
    val retryFocusRequester = remember { FocusRequester() }

    fun showControls() {
        if (!controlsLocked) controlsVisible = true
        autoHideToken++
    }

    fun showFeedback(feedback: GestureFeedback) {
        gestureFeedback = feedback
        feedbackToken++
    }

    fun handleBack() {
        viewModel.onPlayerLeaving()
        onBack()
    }

    if (sleepTimer != null) {
        val expiredAtOpen = remember { sleepTimer.expired.value }
        val expired by sleepTimer.expired.collectAsStateWithLifecycle()
        LaunchedEffect(expired) {
            if (expired != expiredAtOpen) {
                viewModel.controller.pause()
                handleBack()
            }
        }
    }

    fun handlePrioritizedBack() {
        when {
            channelListOpen -> channelListOpen = false
            activeSheet != null -> {
                activeSheet = activeSheet?.backDestination()
                showControls()
            }
            isTelevision && controlsVisible -> controlsVisible = false
            else -> handleBack()
        }
    }

    fun seekFromRemote(deltaMs: Long) {
        if (!canSeek) return
        viewModel.onUserSeek()
        if (canTimeshiftSeek) {
            viewModel.controller.seekTo(
                clampTimeshiftPosition(timeshift.positionMs + deltaMs, timeshift),
            )
        } else {
            viewModel.controller.seekBy(deltaMs)
        }
        showFeedback(GestureFeedback.Seek(deltaMs))
        showControls()
    }

    fun handleRemoteAction(action: PlayerRemoteAction) {
        when (action) {
            PlayerRemoteAction.SHOW_CONTROLS -> showControls()
            PlayerRemoteAction.CLOSE_MENU,
            PlayerRemoteAction.HIDE_CONTROLS,
            PlayerRemoteAction.EXIT_PLAYER,
            -> handlePrioritizedBack()
            PlayerRemoteAction.SEEK_BACK -> seekFromRemote(-SEEK_INCREMENT_MS)
            PlayerRemoteAction.SEEK_FORWARD -> seekFromRemote(SEEK_INCREMENT_MS)
            PlayerRemoteAction.PLAY_PAUSE -> if (isVod || canTimeshiftSeek) {
                viewModel.controller.togglePlayPause()
                showControls()
            }
            PlayerRemoteAction.PLAY -> if ((isVod || canTimeshiftSeek) && !snapshot.isPlaying) {
                viewModel.controller.togglePlayPause()
                showControls()
            }
            PlayerRemoteAction.PAUSE -> if ((isVod || canTimeshiftSeek) && snapshot.isPlaying) {
                viewModel.controller.pause()
                showControls()
            }
            PlayerRemoteAction.NEXT_CHANNEL -> if (contentType == PlayerContentType.LIVE) {
                viewModel.nextLiveChannel()
                showControls()
            }
            PlayerRemoteAction.PREVIOUS_CHANNEL -> if (contentType == PlayerContentType.LIVE) {
                viewModel.previousLiveChannel()
                showControls()
            }
            PlayerRemoteAction.OPEN_CHANNEL_LIST -> if (contentType == PlayerContentType.LIVE) {
                controlsVisible = false
                channelListOpen = true
            }
            PlayerRemoteAction.LAST_CHANNEL -> if (contentType == PlayerContentType.LIVE) {
                viewModel.lastLiveChannel()
            }
        }
    }

    fun commitTypedChannelNumber() {
        val number = typedChannelNumber.toIntOrNull()
        typedChannelNumber = ""
        if (number != null && contentType == PlayerContentType.LIVE) viewModel.jumpToChannelNumber(number)
    }

    // Typed digits jump once the viewer pauses; OK jumps right away.
    LaunchedEffect(typedChannelNumber) {
        if (typedChannelNumber.isNotEmpty()) {
            delay(CHANNEL_NUMBER_COMMIT_MS)
            commitTypedChannelNumber()
        }
    }

    BackHandler(onBack = ::handlePrioritizedBack)

    LaunchedEffect(Unit) {
        while (isActive) {
            viewModel.controller.updatePosition()
            delay(POSITION_UPDATE_MS)
        }
    }

    LaunchedEffect(controlsVisible, autoHideToken, activeSheet, scrubPositionMs, controlsLocked, snapshot.status) {
        val keepVisible = activeSheet != null || scrubPositionMs != null || controlsLocked ||
            snapshot.status in setOf(PlaybackStatus.PAUSED, PlaybackStatus.ENDED, PlaybackStatus.FAILED)
        if (controlsVisible && !keepVisible) {
            delay(tvControlAutoHideDelayMs(isTelevision))
            controlsVisible = false
        }
    }

    LaunchedEffect(snapshot.status) {
        if (snapshot.status in setOf(PlaybackStatus.PAUSED, PlaybackStatus.ENDED, PlaybackStatus.FAILED)) {
            showControls()
        }
    }

    LaunchedEffect(isInPictureInPicture) {
        viewModel.onPictureInPictureChanged(isInPictureInPicture)
    }

    LaunchedEffect(feedbackToken) {
        if (feedbackToken > 0) {
            delay(GESTURE_FEEDBACK_MS)
            gestureFeedback = null
        }
    }

    LaunchedEffect(isTelevision, controlsVisible, activeSheet, channelListOpen, snapshot.status, snapshot.error) {
        // The channel list owns focus while open; buffering on a channel switch must not steal it.
        if (!isTelevision || activeSheet != null || channelListOpen) return@LaunchedEffect
        when {
            snapshot.error != null -> retryFocusRequester.requestFocus()
            controlsVisible && (contentType != PlayerContentType.LIVE || snapshot.status != PlaybackStatus.BUFFERING) ->
                playPauseFocusRequester.requestFocus()
            else -> playerSurfaceFocusRequester.requestFocus()
        }
    }

    LaunchedEffect(isTelevision) {
        if (isTelevision && controlsLocked) {
            controlsLocked = false
            controlsVisible = true
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !latestPictureInPicture) viewModel.onAppBackgrounded()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.controller.endTemporaryPlaybackSpeed()
            originalWindowBrightness?.let { activity?.setRawWindowBrightness(it) }
        }
    }

    val televisionInputModifier = if (isTelevision) {
        Modifier
            .focusRequester(playerSurfaceFocusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                val nativeEvent = event.nativeKeyEvent
                if (
                    nativeEvent.action == android.view.KeyEvent.ACTION_DOWN && controlsVisible &&
                    nativeEvent.keyCode in TV_REMOTE_INTERACTION_KEYS
                ) {
                    autoHideToken++
                }
                val inputContext = TvPlayerInputContext(
                    controlsVisible = controlsVisible,
                    menuOpen = activeSheet != null || channelListOpen,
                    seekAllowed = canSeek,
                    liveChannelNavigation = contentType == PlayerContentType.LIVE,
                    playbackFailed = snapshot.error != null,
                )
                TvRemoteActionMapper.channelDigit(
                    nativeEvent.keyCode, nativeEvent.action, nativeEvent.repeatCount, inputContext,
                )?.let { digit ->
                    typedChannelNumber = appendChannelDigit(typedChannelNumber, digit)
                    return@onPreviewKeyEvent true
                }
                if (
                    typedChannelNumber.isNotEmpty() && nativeEvent.action == android.view.KeyEvent.ACTION_DOWN &&
                    nativeEvent.keyCode in CHANNEL_NUMBER_CONFIRM_KEYS
                ) {
                    commitTypedChannelNumber()
                    return@onPreviewKeyEvent true
                }
                TvRemoteActionMapper.map(
                    keyCode = nativeEvent.keyCode,
                    action = nativeEvent.action,
                    repeatCount = nativeEvent.repeatCount,
                    context = TvPlayerInputContext(
                        controlsVisible = controlsVisible,
                        menuOpen = activeSheet != null || channelListOpen,
                        seekAllowed = canSeek,
                        liveChannelNavigation = contentType == PlayerContentType.LIVE,
                        playbackFailed = snapshot.error != null,
                    ),
                )?.let {
                    handleRemoteAction(it)
                    true
                } ?: false
            }
    } else {
        Modifier
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black).onSizeChanged { playerSize = it }
            .then(televisionInputModifier),
    ) {
        AndroidView(
            factory = { viewContext ->
                PlayerView(viewContext).apply {
                    player = viewModel.controller.player
                    useController = false
                    resizeMode = selectedResizeMode.toMedia3ResizeMode()
                    contentDescription = viewContext.getString(R.string.player_surface_description)
                }
            },
            update = {
                it.player = viewModel.controller.player
                it.resizeMode = selectedResizeMode.toMedia3ResizeMode()
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (castState.isRemote || castState.isConnecting) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        Icons.Outlined.CastConnected,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(44.dp),
                    )
                    Text(
                        if (castState.isConnecting) {
                            stringResource(R.string.cast_connecting)
                        } else {
                            castState.deviceName?.let { stringResource(R.string.cast_playing_on_device, it) }
                                ?: stringResource(R.string.cast_playing_remotely)
                        },
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        if (!isTelevision && !isInPictureInPicture && !controlsLocked && activeSheet == null) {
            PlayerGestureLayer(
                modifier = Modifier.fillMaxSize().windowInsetsPadding(
                    WindowInsets.systemGestures.only(
                        WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                    ),
                ),
                seekGesturesEnabled = canSeek,
                canSeek = canSeek,
                holdToSpeedEnabled = isVod && canSeek && snapshot.isPlaying &&
                    snapshot.status == PlaybackStatus.PLAYING && activeSheet == null,
                playerSize = playerSize,
                currentPositionMs = if (canTimeshiftSeek) timeshift.positionMs else snapshot.positionMs,
                durationMs = seekDurationMs,
                audioManager = audioManager,
                activity = activity,
                onToggleControls = {
                    if (controlsVisible) controlsVisible = false else showControls()
                },
                onSeek = {
                    viewModel.onUserSeek()
                    viewModel.controller.seekTo(it)
                },
                onPreviewSeek = { scrubPositionMs = it },
                onSeekFinished = {
                    scrubPositionMs = null
                    showControls()
                },
                onFeedback = ::showFeedback,
                onTemporarySpeedStart = {
                    viewModel.controller.beginTemporaryPlaybackSpeed(TEMPORARY_PLAYBACK_SPEED).also {
                        temporarySpeedActive = it
                    }
                },
                onTemporarySpeedEnd = {
                    viewModel.controller.endTemporaryPlaybackSpeed()
                    temporarySpeedActive = false
                },
            )
        }

        if (
            snapshot.status == PlaybackStatus.BUFFERING && snapshot.error == null &&
            !isRecovering && channelChange == null
        ) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center).size(42.dp),
                color = Color.White,
            )
        }

        if (!isInPictureInPicture && controlsLocked) {
            Surface(
                modifier = Modifier.align(Alignment.TopEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(12.dp),
                shape = MaterialTheme.shapes.medium,
                color = Color.Black.copy(alpha = 0.7f),
            ) {
                IconButton(onClick = {
                    controlsLocked = false
                    showControls()
                }) {
                    Icon(Icons.Outlined.LockOpen, stringResource(R.string.unlock_controls), tint = Color.White)
                }
            }
        }

        AnimatedVisibility(
            visible = controlsVisible && !controlsLocked && !isInPictureInPicture,
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f))) {
                PlayerTopBar(
                    title = title.orEmpty(),
                    contentType = contentType,
                    isFullscreen = isFullscreen,
                    supportsPictureInPicture = supportsPictureInPicture && !isTelevision,
                    showOrientationControl = !isTelevision,
                    playbackSpeed = snapshot.playbackSpeed,
                    isFavorite = isFavorite,
                    isRemotePlayback = castState.isRemote,
                    epgNowNext = epgNowNext,
                    onBack = ::handleBack,
                    onPictureInPicture = onEnterPictureInPicture,
                    onPlaybackSpeed = { speed ->
                        viewModel.controller.setPlaybackSpeed(speed)
                        showControls()
                    },
                    onToggleFavorite = viewModel::toggleFavorite,
                    onStopCasting = viewModel.controller::stopCasting,
                    onFullscreen = {
                        showControls()
                        onFullscreenChange(
                            nextOrientationTarget(isFullscreen) == PlayerOrientationTarget.LANDSCAPE,
                        )
                    },
                    onMore = {
                        activeSheet = PlayerMenuPage.MAIN
                        showControls()
                    },
                    modifier = Modifier.align(Alignment.TopCenter),
                )

                if (contentType != PlayerContentType.LIVE || snapshot.status != PlaybackStatus.BUFFERING) {
                    PlayerCenterControls(
                        showSeekShortcuts = isVod || canTimeshiftSeek,
                        isPlaying = snapshot.isPlaying,
                        canSeek = canSeek,
                        onReplay = {
                            viewModel.onUserSeek()
                            if (canTimeshiftSeek) {
                                viewModel.controller.seekTo(
                                    clampTimeshiftPosition(timeshift.positionMs - SEEK_INCREMENT_MS, timeshift),
                                )
                            } else {
                                viewModel.controller.seekBy(-SEEK_INCREMENT_MS)
                            }
                            showFeedback(GestureFeedback.Seek(-SEEK_INCREMENT_MS))
                            showControls()
                        },
                        onPlayPause = {
                            viewModel.controller.togglePlayPause()
                            showControls()
                        },
                        onForward = {
                            viewModel.onUserSeek()
                            if (canTimeshiftSeek) {
                                viewModel.controller.seekTo(
                                    clampTimeshiftPosition(timeshift.positionMs + SEEK_INCREMENT_MS, timeshift),
                                )
                            } else {
                                viewModel.controller.seekBy(SEEK_INCREMENT_MS)
                            }
                            showFeedback(GestureFeedback.Seek(SEEK_INCREMENT_MS))
                            showControls()
                        },
                        playPauseFocusRequester = playPauseFocusRequester,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                PlayerBottomControls(
                    contentType = contentType,
                    positionMs = scrubPositionMs ?: if (canTimeshiftSeek) timeshift.positionMs else snapshot.positionMs,
                    durationMs = seekDurationMs,
                    canSeek = canSeek,
                    liveTimeshift = timeshift,
                    previousEpisodeId = previousEpisodeId,
                    nextEpisodeId = nextEpisodeId,
                    showLiveBadge = snapshot.status in setOf(
                        PlaybackStatus.PLAYING,
                        PlaybackStatus.READY,
                        PlaybackStatus.PAUSED,
                    ) && !isRecovering,
                    onScrub = {
                        scrubPositionMs = it
                        showControls()
                    },
                    onScrubFinished = {
                        viewModel.onUserSeek()
                        scrubPositionMs?.let(viewModel.controller::seekTo)
                        scrubPositionMs = null
                        showControls()
                    },
                    onPreviousEpisode = {
                        previousEpisodeId?.let {
                            viewModel.onPlayerLeaving()
                            onPreviousEpisode?.invoke(it)
                        }
                    },
                    onNextEpisode = {
                        nextEpisodeId?.let {
                            viewModel.onPlayerLeaving()
                            onNextEpisode?.invoke(it)
                        }
                    },
                    onPreviousLive = viewModel::previousLiveChannel,
                    onNextLive = viewModel::nextLiveChannel,
                    onGoLive = {
                        viewModel.onUserSeek()
                        viewModel.controller.goLive()
                        showControls()
                    },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }

        if (temporarySpeedActive) {
            TemporarySpeedOverlay(
                Modifier.align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                    .padding(top = 6.dp),
            )
        } else {
            gestureFeedback?.let {
                GestureFeedbackOverlay(it, Modifier.align(Alignment.Center))
            }
        }

        channelChange?.let {
            ChannelChangeOverlay(it, Modifier.align(Alignment.Center))
        }

        sleepRemaining?.takeIf { it <= 60_000L }?.let { left ->
            Surface(
                Modifier.align(Alignment.TopCenter).padding(top = 28.dp),
                shape = MaterialTheme.shapes.large,
                color = Color.Black.copy(alpha = 0.8f),
            ) {
                Row(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Bedtime, contentDescription = null, tint = Color.White)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        stringResource(R.string.sleep_timer_closing, (left / 1_000L).toInt()),
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
            }
        }

        if (typedChannelNumber.isNotEmpty()) {
            ChannelNumberOverlay(
                typedChannelNumber,
                Modifier.align(Alignment.TopEnd).padding(top = 32.dp, end = 40.dp),
            )
        }

        (recoveryState as? PlaybackRecoveryUiState.Reconnecting)?.let {
            RecoveryOverlay(it, Modifier.align(Alignment.Center))
        }

        snapshot.error?.takeIf { recoveryState is PlaybackRecoveryUiState.Idle && !channelListOpen }?.let { error ->
            PlayerErrorOverlay(
                message = playbackErrorText(error.type),
                httpResponseCode = error.httpResponseCode,
                onRetry = viewModel::retryManually,
                onBack = ::handleBack,
                retryFocusRequester = retryFocusRequester,
                modifier = Modifier.align(Alignment.Center),
                // A dead live channel is exactly when the viewer wants another one.
                onOpenChannelList = if (isTelevision && contentType == PlayerContentType.LIVE) {
                    { channelListOpen = true }
                } else null,
            )
        }

        // Drawn above the error overlay so a failed channel can be left by picking another one.
        if (isTelevision && channelListOpen && contentType == PlayerContentType.LIVE) {
            TvChannelListOverlay(
                channels = viewModel.liveChannelList,
                currentChannelId = currentLiveChannelId,
                onSelect = { id ->
                    channelListOpen = false
                    viewModel.selectLiveChannel(id)
                },
                modifier = Modifier.align(Alignment.CenterStart),
            )
        }

        castState.errorMessage?.let { message ->
            Surface(
                modifier = Modifier.align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                    .padding(top = 72.dp),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.94f),
            ) {
                Text(
                    message,
                    Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }

    activeSheet?.let { sheet ->
        PlayerOptionsSheet(
            sheet = sheet,
            isVod = isVod,
            speed = snapshot.playbackSpeed,
            resizeMode = selectedResizeMode,
            audioTracks = snapshot.audioTracks,
            textTracks = snapshot.textTracks,
            audioOverrideActive = snapshot.audioOverrideActive,
            textOverrideActive = snapshot.textOverrideActive,
            textTracksEnabled = snapshot.textTracksEnabled,
            mediaInfo = snapshot.mediaInfo,
            multiviewAvailable = contentType == PlayerContentType.LIVE &&
                multiviewEntry != null && onOpenMultiview != null,
            showLockAction = !isTelevision,
            onDismiss = {
                activeSheet = null
                showControls()
            },
            onOpenSheet = { activeSheet = it },
            onLock = {
                if (isTelevision) return@PlayerOptionsSheet
                activeSheet = null
                controlsLocked = true
                controlsVisible = false
            },
            onOpenMultiview = {
                multiviewEntry?.let { entry ->
                    activeSheet = null
                    viewModel.controller.stop()
                    viewModel.controller.release()
                    onOpenMultiview?.invoke(entry)
                }
            },
            onSpeed = {
                viewModel.controller.setPlaybackSpeed(it)
                activeSheet = null
                showControls()
            },
            onResizeMode = {
                selectedResizeMode = it
                activeSheet = null
                showControls()
            },
            onSelectTrack = { type, option ->
                viewModel.controller.selectTrack(type, option.groupIndex, option.trackIndex)
                activeSheet = null
                showControls()
            },
            onDefaultTrack = {
                viewModel.controller.clearTrackOverride(it)
                activeSheet = null
                showControls()
            },
            onSubtitlesOff = {
                viewModel.controller.disableTextTracks()
                activeSheet = null
                showControls()
            },
            sleepRemainingMs = sleepRemaining,
            sleepAvailable = sleepTimer != null,
            programEndMs = epgNowNext?.currentEnd?.takeIf { contentType == PlayerContentType.LIVE },
            onSleep = { choice ->
                when (choice) {
                    null -> sleepTimer?.cancel()
                    SLEEP_UNTIL_PROGRAM_END -> epgNowNext?.currentEnd?.let { sleepTimer?.startUntil(it) }
                    else -> sleepTimer?.start(choice)
                }
                activeSheet = null
                showControls()
            },
        )
    }
    resumePrompt?.let { prompt ->
        AlertDialog(
            onDismissRequest = ::handleBack,
            title = { Text(stringResource(R.string.resume_playback_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.resume_playback_message,
                        formatMediaTime(prompt.positionMs),
                    ),
                )
            },
            confirmButton = {
                Button(onClick = viewModel::resumePlayback) {
                    Text(stringResource(R.string.continue_playback))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::restartPlayback) {
                    Text(stringResource(R.string.restart_playback))
                }
            },
        )
    }
}

@Composable
private fun PlayerGestureLayer(
    modifier: Modifier,
    seekGesturesEnabled: Boolean,
    canSeek: Boolean,
    holdToSpeedEnabled: Boolean,
    playerSize: IntSize,
    currentPositionMs: Long,
    durationMs: Long?,
    audioManager: AudioManager,
    activity: Activity?,
    onToggleControls: () -> Unit,
    onSeek: (Long) -> Unit,
    onPreviewSeek: (Long) -> Unit,
    onSeekFinished: () -> Unit,
    onFeedback: (GestureFeedback) -> Unit,
    onTemporarySpeedStart: () -> Boolean,
    onTemporarySpeedEnd: () -> Unit,
) {
    val latestPositionMs by rememberUpdatedState(currentPositionMs)
    val latestDurationMs by rememberUpdatedState(durationMs)
    Box(
        modifier
            .pointerInput(seekGesturesEnabled, canSeek, holdToSpeedEnabled) {
                detectTapGestures(
                    onPress = {
                        if (!holdToSpeedEnabled) return@detectTapGestures
                        var speedStarted = false
                        try {
                            val releasedBeforeLongPress = withTimeoutOrNull(
                                viewConfiguration.longPressTimeoutMillis,
                            ) {
                                tryAwaitRelease()
                            }
                            if (releasedBeforeLongPress == null) {
                                speedStarted = onTemporarySpeedStart()
                                if (speedStarted) tryAwaitRelease()
                            }
                        } finally {
                            if (speedStarted) onTemporarySpeedEnd()
                        }
                    },
                    onLongPress = { },
                    onTap = { onToggleControls() },
                    onDoubleTap = { offset ->
                        if (!seekGesturesEnabled || !canSeek) return@detectTapGestures
                        val delta = if (offset.x < size.width / 2f) -SEEK_INCREMENT_MS else SEEK_INCREMENT_MS
                        onSeek(clampSeekPosition(latestPositionMs + delta, latestDurationMs))
                        onFeedback(GestureFeedback.Seek(delta))
                    },
                )
            }
            .pointerInput(seekGesturesEnabled, canSeek, playerSize) {
                var startOffset = Offset.Zero
                var totalDrag = Offset.Zero
                var direction: GestureDirection? = null
                var startPosition = 0L
                var targetPosition: Long? = null
                var startVolume = 0
                var startBrightness = 0.5f
                val threshold = GESTURE_THRESHOLD_DP.dp.toPx()
                detectDragGestures(
                    onDragStart = { offset ->
                        startOffset = offset
                        totalDrag = Offset.Zero
                        direction = null
                        startPosition = latestPositionMs
                        targetPosition = null
                        startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                        startBrightness = activity?.currentWindowBrightness() ?: 0.5f
                    },
                    onDrag = { change, amount ->
                        totalDrag += amount
                        if (direction == null) {
                            direction = resolveGestureDirection(totalDrag.x, totalDrag.y, threshold)
                        }
                        when (direction) {
                            GestureDirection.HORIZONTAL -> if (
                                seekGesturesEnabled && canSeek && latestDurationMs != null
                            ) {
                                change.consume()
                                val duration = requireNotNull(latestDurationMs)
                                val delta = (totalDrag.x / playerSize.width.coerceAtLeast(1) * duration * 0.65f).toLong()
                                targetPosition = clampSeekPosition(startPosition + delta, duration)
                                onPreviewSeek(requireNotNull(targetPosition))
                                onFeedback(GestureFeedback.HorizontalSeek(targetPosition!! - startPosition))
                            }
                            GestureDirection.VERTICAL -> {
                                change.consume()
                                val fraction = -totalDrag.y / playerSize.height.coerceAtLeast(1)
                                if (startOffset.x < playerSize.width / 2f) {
                                    val brightness = (startBrightness + fraction).coerceIn(0.05f, 1f)
                                    activity?.setWindowBrightness(brightness)
                                    onFeedback(GestureFeedback.Brightness((brightness * 100).roundToInt()))
                                } else {
                                    val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                    val volume = (startVolume + fraction * max).roundToInt().coerceIn(0, max)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
                                    onFeedback(GestureFeedback.Volume((volume * 100f / max).roundToInt()))
                                }
                            }
                            null -> Unit
                        }
                    },
                    onDragEnd = {
                        targetPosition?.let(onSeek)
                        onSeekFinished()
                    },
                    onDragCancel = onSeekFinished,
                )
            },
    )
}

@Composable
private fun PlayerTopBar(
    title: String,
    contentType: PlayerContentType,
    isFullscreen: Boolean,
    supportsPictureInPicture: Boolean,
    showOrientationControl: Boolean,
    playbackSpeed: Float,
    isFavorite: Boolean,
    isRemotePlayback: Boolean,
    epgNowNext: EpgNowNext?,
    onBack: () -> Unit,
    onPictureInPicture: () -> Unit,
    onPlaybackSpeed: (Float) -> Unit,
    onToggleFavorite: () -> Unit,
    onStopCasting: () -> Unit,
    onFullscreen: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.62f))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.tvFocusVisual()) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back), tint = Color.White)
        }
        Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
            Text(
                title,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (contentType == PlayerContentType.LIVE && epgNowNext != null) {
                val programme = requireNotNull(epgNowNext)
                Text(
                    listOfNotNull(
                        programme.currentTitle,
                        formatEpgRange(programme.currentStart, programme.currentEnd),
                    ).joinToString(" · "),
                    color = Color.White.copy(alpha = 0.82f),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                EpgPolicy.progress(
                    programme.currentStart,
                    programme.currentEnd,
                    System.currentTimeMillis(),
                )?.let { progress ->
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().padding(top = 3.dp).height(2.dp),
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.22f),
                    )
                }
                if (programme.nextTitle != null && programme.nextStart != null) {
                    Text(
                        stringResource(
                            R.string.epg_next_program,
                            programme.nextTitle,
                            formatEpgTime(programme.nextStart),
                        ),
                        color = Color.White.copy(alpha = 0.68f),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(
                    stringResource(contentType.labelResource()),
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        IconButton(onClick = onToggleFavorite, modifier = Modifier.tvFocusVisual()) {
            Icon(
                if (isFavorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                stringResource(if (isFavorite) R.string.remove_from_favorites else R.string.add_to_favorites),
                tint = Color.White,
            )
        }
        // The TV is a cast receiver, not a sender; Cast is not initialized there.
        if (contentType != PlayerContentType.LIVE && LocalDeviceFormFactor.current != DeviceFormFactor.TELEVISION) {
            TorchCastButton(Modifier.tvFocusVisual().size(48.dp))
        }
        if (isRemotePlayback) {
            TextButton(onClick = onStopCasting, modifier = Modifier.tvFocusVisual()) {
                Text(stringResource(R.string.stop_cast_playback), color = Color.White, maxLines = 1)
            }
        }
        if (contentType != PlayerContentType.LIVE) {
            var speedMenuExpanded by remember { mutableStateOf(false) }
            Box {
                TextButton(onClick = { speedMenuExpanded = true }, modifier = Modifier.tvFocusVisual()) {
                    Text(
                        formatPlaybackSpeed(playbackSpeed),
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                }
                DropdownMenu(
                    expanded = speedMenuExpanded,
                    onDismissRequest = { speedMenuExpanded = false },
                ) {
                    SupportedPlaybackSpeeds.forEach { speed ->
                        DropdownMenuItem(
                            text = { Text(formatPlaybackSpeed(speed)) },
                            onClick = {
                                onPlaybackSpeed(speed)
                                speedMenuExpanded = false
                            },
                            modifier = Modifier.tvFocusVisual(),
                        )
                    }
                }
            }
        }
        if (supportsPictureInPicture && !isRemotePlayback) {
            IconButton(onClick = onPictureInPicture, modifier = Modifier.tvFocusVisual()) {
                Icon(
                    Icons.Outlined.PictureInPictureAlt,
                    stringResource(R.string.enter_picture_in_picture),
                    tint = Color.White,
                )
            }
        }
        if (showOrientationControl) {
            IconButton(onClick = onFullscreen, modifier = Modifier.tvFocusVisual()) {
                Icon(
                    Icons.Outlined.ScreenRotation,
                    stringResource(
                        if (isFullscreen) R.string.return_to_portrait else R.string.switch_to_landscape,
                    ),
                    tint = Color.White,
                )
            }
        }
        IconButton(onClick = onMore, modifier = Modifier.tvFocusVisual()) {
            Icon(Icons.Outlined.MoreVert, stringResource(R.string.more_options), tint = Color.White)
        }
    }
}

@Composable
private fun PlayerCenterControls(
    showSeekShortcuts: Boolean,
    isPlaying: Boolean,
    canSeek: Boolean,
    onReplay: () -> Unit,
    onPlayPause: () -> Unit,
    onForward: () -> Unit,
    playPauseFocusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
        if (showSeekShortcuts && canSeek) {
            IconButton(onClick = onReplay, modifier = Modifier.tvFocusVisual().size(56.dp)) {
                Icon(Icons.Outlined.Replay10, stringResource(R.string.seek_back_10), tint = Color.White)
            }
        }
        Surface(shape = MaterialTheme.shapes.medium, color = Color.White.copy(alpha = 0.18f)) {
            IconButton(
                onClick = onPlayPause,
                modifier = Modifier.tvFocusVisual().focusRequester(playPauseFocusRequester).size(68.dp),
            ) {
                Icon(
                    if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    stringResource(if (isPlaying) R.string.pause else R.string.play),
                    tint = Color.White,
                    modifier = Modifier.size(38.dp),
                )
            }
        }
        if (showSeekShortcuts && canSeek) {
            IconButton(onClick = onForward, modifier = Modifier.tvFocusVisual().size(56.dp)) {
                Icon(Icons.Outlined.Forward10, stringResource(R.string.seek_forward_10), tint = Color.White)
            }
        }
    }
}

@Composable
private fun PlayerBottomControls(
    contentType: PlayerContentType,
    positionMs: Long,
    durationMs: Long?,
    canSeek: Boolean,
    liveTimeshift: LiveTimeshiftState,
    previousEpisodeId: Long?,
    nextEpisodeId: Long?,
    showLiveBadge: Boolean,
    onScrub: (Long) -> Unit,
    onScrubFinished: () -> Unit,
    onPreviousEpisode: () -> Unit,
    onNextEpisode: () -> Unit,
    onPreviousLive: () -> Unit,
    onNextLive: () -> Unit,
    onGoLive: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.66f))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        if (contentType == PlayerContentType.LIVE) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onPreviousLive, modifier = Modifier.tvFocusVisual()) {
                    Icon(
                        Icons.Outlined.SkipPrevious,
                        stringResource(R.string.previous_channel),
                        tint = Color.White,
                    )
                }
                if (showLiveBadge) {
                    val atLiveEdge = !liveTimeshift.isSupported || liveTimeshift.isAtLiveEdge
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (atLiveEdge) MaterialTheme.colorScheme.error else Color.White.copy(alpha = 0.18f),
                    ) {
                        Text(
                            when {
                                liveTimeshift.status == TimeshiftStatus.PAUSED &&
                                    liveTimeshift.isAtLiveEdge -> stringResource(R.string.timeshift_paused)
                                liveTimeshift.shouldShowGoLive -> stringResource(
                                    R.string.timeshift_behind_live,
                                    formatMediaTime(liveTimeshift.behindLiveMs),
                                )
                                else -> stringResource(R.string.live_badge)
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            color = if (atLiveEdge) MaterialTheme.colorScheme.onError else Color.White,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                } else {
                    Spacer(Modifier.size(1.dp))
                }
                IconButton(onClick = onNextLive, modifier = Modifier.tvFocusVisual()) {
                    Icon(
                        Icons.Outlined.SkipNext,
                        stringResource(R.string.next_channel),
                        tint = Color.White,
                    )
                }
            }
            if (showLiveBadge && liveTimeshift.isSupported && canSeek) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "-${formatMediaTime(liveTimeshift.windowEndMs - liveTimeshift.windowStartMs)}",
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Slider(
                        value = positionMs.coerceIn(
                            liveTimeshift.windowStartMs,
                            liveTimeshift.windowEndMs,
                        ).toFloat(),
                        onValueChange = { onScrub(it.toLong()) },
                        onValueChangeFinished = onScrubFinished,
                        valueRange = liveTimeshift.windowStartMs.toFloat()..
                            liveTimeshift.windowEndMs.toFloat().coerceAtLeast(
                                liveTimeshift.windowStartMs.toFloat() + 1f,
                            ),
                        modifier = Modifier.tvFocusVisual().weight(1f).padding(horizontal = 8.dp),
                    )
                    if (liveTimeshift.shouldShowGoLive) {
                        TextButton(onClick = onGoLive, modifier = Modifier.tvFocusVisual()) {
                            Text(stringResource(R.string.return_to_live), color = Color.White)
                        }
                    } else {
                        Text(
                            stringResource(R.string.live_badge),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
            return@Column
        }
        if (canSeek && durationMs != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(formatMediaTime(positionMs), color = Color.White, style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = positionMs.coerceIn(0L, durationMs).toFloat(),
                    onValueChange = { onScrub(it.toLong()) },
                    onValueChangeFinished = onScrubFinished,
                    valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                    modifier = Modifier.tvFocusVisual().weight(1f).padding(horizontal = 10.dp),
                )
                Text(formatMediaTime(durationMs), color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }
        if (contentType == PlayerContentType.EPISODE && (previousEpisodeId != null || nextEpisodeId != null)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(
                    onClick = onPreviousEpisode,
                    enabled = previousEpisodeId != null,
                    modifier = Modifier.tvFocusVisual(),
                ) {
                    Icon(Icons.Outlined.SkipPrevious, stringResource(R.string.previous_episode))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.previous_episode))
                }
                TextButton(
                    onClick = onNextEpisode,
                    enabled = nextEpisodeId != null,
                    modifier = Modifier.tvFocusVisual(),
                ) {
                    Text(stringResource(R.string.next_episode))
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Outlined.SkipNext, stringResource(R.string.next_episode))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerOptionsSheet(
    sheet: PlayerMenuPage,
    isVod: Boolean,
    speed: Float,
    resizeMode: PlayerResizeMode,
    audioTracks: List<PlayerTrackOption>,
    textTracks: List<PlayerTrackOption>,
    audioOverrideActive: Boolean,
    textOverrideActive: Boolean,
    textTracksEnabled: Boolean,
    mediaInfo: PlaybackMediaInfo,
    multiviewAvailable: Boolean,
    showLockAction: Boolean,
    onDismiss: () -> Unit,
    onOpenSheet: (PlayerMenuPage) -> Unit,
    onLock: () -> Unit,
    onOpenMultiview: () -> Unit,
    onSpeed: (Float) -> Unit,
    onResizeMode: (PlayerResizeMode) -> Unit,
    onSelectTrack: (PlayerTrackType, PlayerTrackOption) -> Unit,
    onDefaultTrack: (PlayerTrackType) -> Unit,
    onSubtitlesOff: () -> Unit,
    sleepRemainingMs: Long?,
    sleepAvailable: Boolean,
    programEndMs: Long?,
    onSleep: (Int?) -> Unit,
) {
    val maxContentHeight = (LocalConfiguration.current.screenHeightDp * 0.65f).dp
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        when (sheet) {
            PlayerMenuPage.MAIN -> {
                SheetTitle(stringResource(R.string.player_settings), false, {}, onDismiss)
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = maxContentHeight),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    if (audioTracks.isNotEmpty()) {
                        item {
                            SheetAction(Icons.Outlined.Audiotrack, stringResource(R.string.audio_options)) {
                                onOpenSheet(PlayerMenuPage.AUDIO)
                            }
                        }
                    }
                    if (textTracks.isNotEmpty()) {
                        item {
                            SheetAction(Icons.Outlined.Subtitles, stringResource(R.string.subtitle_options)) {
                                onOpenSheet(PlayerMenuPage.SUBTITLES)
                            }
                        }
                    }
                    if (isVod) {
                        item {
                            SheetAction(Icons.Outlined.Speed, stringResource(R.string.playback_speed)) {
                                onOpenSheet(PlayerMenuPage.SPEED)
                            }
                        }
                    }
                    if (multiviewAvailable) {
                        item {
                            SheetAction(Icons.Outlined.GridView, stringResource(R.string.multiview_title)) {
                                onOpenMultiview()
                            }
                        }
                    }
                    item {
                        SheetAction(Icons.Outlined.AspectRatio, stringResource(R.string.aspect_ratio)) {
                            onOpenSheet(PlayerMenuPage.RESIZE)
                        }
                    }
                    item {
                        SheetAction(Icons.Outlined.Info, stringResource(R.string.stream_information)) {
                            onOpenSheet(PlayerMenuPage.INFO)
                        }
                    }
                    if (sleepAvailable) {
                        item {
                            ListItem(
                                headlineContent = { Text(stringResource(R.string.sleep_timer)) },
                                supportingContent = sleepRemainingMs?.let { left ->
                                    { Text(stringResource(R.string.sleep_timer_left, formatMediaTime(left))) }
                                },
                                leadingContent = { Icon(Icons.Outlined.Bedtime, contentDescription = null) },
                                modifier = Modifier.tvFocusVisual().clickable { onOpenSheet(PlayerMenuPage.SLEEP) },
                            )
                        }
                    }
                    if (showLockAction) {
                        item { SheetAction(Icons.Outlined.Lock, stringResource(R.string.lock_controls), onLock) }
                    }
                }
            }
            PlayerMenuPage.AUDIO -> TrackSheet(
                title = stringResource(R.string.audio_options),
                tracks = audioTracks,
                defaultLabel = stringResource(R.string.default_track),
                defaultSelected = !audioOverrideActive,
                onDefault = { onDefaultTrack(PlayerTrackType.AUDIO) },
                onSelect = { onSelectTrack(PlayerTrackType.AUDIO, it) },
                onBack = { onOpenSheet(PlayerMenuPage.MAIN) },
                onClose = onDismiss,
                maxHeight = maxContentHeight,
            )
            PlayerMenuPage.SUBTITLES -> SubtitleSheet(
                tracks = textTracks,
                defaultSelected = textTracksEnabled && !textOverrideActive,
                subtitlesEnabled = textTracksEnabled,
                onOff = onSubtitlesOff,
                onDefault = { onDefaultTrack(PlayerTrackType.TEXT) },
                onSelect = { onSelectTrack(PlayerTrackType.TEXT, it) },
                onBack = { onOpenSheet(PlayerMenuPage.MAIN) },
                onClose = onDismiss,
                maxHeight = maxContentHeight,
            )
            PlayerMenuPage.SPEED -> ChoiceSheet(
                title = stringResource(R.string.playback_speed),
                entries = SupportedPlaybackSpeeds,
                selected = speed,
                label = { "${it}x" },
                onSelect = onSpeed,
                onBack = { onOpenSheet(PlayerMenuPage.MAIN) },
                onClose = onDismiss,
                maxHeight = maxContentHeight,
            )
            PlayerMenuPage.RESIZE -> ChoiceSheet(
                title = stringResource(R.string.aspect_ratio),
                entries = PlayerResizeMode.entries,
                selected = resizeMode,
                label = { stringResource(it.labelResource()) },
                onSelect = onResizeMode,
                onBack = { onOpenSheet(PlayerMenuPage.MAIN) },
                onClose = onDismiss,
                maxHeight = maxContentHeight,
            )
            PlayerMenuPage.SLEEP -> {
                SheetTitle(stringResource(R.string.sleep_timer), true, { onOpenSheet(PlayerMenuPage.MAIN) }, onDismiss)
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = maxContentHeight),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    item { RadioRow(stringResource(R.string.sleep_timer_off), sleepRemainingMs == null) { onSleep(null) } }
                    if (programEndMs != null && programEndMs > System.currentTimeMillis()) {
                        item {
                            RadioRow(stringResource(R.string.sleep_timer_program_end), false) { onSleep(SLEEP_UNTIL_PROGRAM_END) }
                        }
                    }
                    items(com.recthor.torchplayer.playback.SleepTimer.MINUTE_OPTIONS) { minutes ->
                        RadioRow(stringResource(R.string.minutes_short, minutes), false) { onSleep(minutes) }
                    }
                }
            }
            PlayerMenuPage.INFO -> MediaInfoSheet(
                mediaInfo = mediaInfo,
                onBack = { onOpenSheet(PlayerMenuPage.MAIN) },
                onClose = onDismiss,
                maxHeight = maxContentHeight,
            )
        }
        Spacer(
            Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .size(12.dp),
        )
    }
}

@Composable
private fun SheetTitle(
    title: String,
    canNavigateBack: Boolean,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (canNavigateBack) {
            IconButton(onClick = onBack, modifier = Modifier.tvFocusVisual()) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
            }
        }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        IconButton(onClick = onClose, modifier = Modifier.tvFocusVisual()) {
            Icon(Icons.Outlined.Close, stringResource(R.string.close))
        }
    }
    HorizontalDivider()
}

@Composable
private fun SheetAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { Icon(icon, contentDescription = null) },
        modifier = Modifier.tvFocusVisual().clickable(onClick = onClick),
    )
}

@Composable
private fun TrackSheet(
    title: String,
    tracks: List<PlayerTrackOption>,
    defaultLabel: String,
    defaultSelected: Boolean,
    onDefault: () -> Unit,
    onSelect: (PlayerTrackOption) -> Unit,
    onBack: () -> Unit,
    onClose: () -> Unit,
    maxHeight: androidx.compose.ui.unit.Dp,
) {
    SheetTitle(title, true, onBack, onClose)
    LazyColumn(
        modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight),
        contentPadding = PaddingValues(bottom = 12.dp),
    ) {
        item { RadioRow(defaultLabel, selected = defaultSelected, onClick = onDefault) }
        items(tracks, key = { "${it.groupIndex}-${it.trackIndex}" }) { track ->
            RadioRow(track.label, track.selected) { onSelect(track) }
        }
    }
}

@Composable
private fun SubtitleSheet(
    tracks: List<PlayerTrackOption>,
    defaultSelected: Boolean,
    subtitlesEnabled: Boolean,
    onOff: () -> Unit,
    onDefault: () -> Unit,
    onSelect: (PlayerTrackOption) -> Unit,
    onBack: () -> Unit,
    onClose: () -> Unit,
    maxHeight: androidx.compose.ui.unit.Dp,
) {
    SheetTitle(stringResource(R.string.subtitle_options), true, onBack, onClose)
    LazyColumn(
        modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight),
        contentPadding = PaddingValues(bottom = 12.dp),
    ) {
        item { RadioRow(stringResource(R.string.subtitles_off), selected = !subtitlesEnabled, onClick = onOff) }
        item { RadioRow(stringResource(R.string.default_track), selected = defaultSelected, onClick = onDefault) }
        items(tracks, key = { "${it.groupIndex}-${it.trackIndex}" }) { track ->
            RadioRow(track.label, track.selected) { onSelect(track) }
        }
    }
}

@Composable
private fun <T> ChoiceSheet(
    title: String,
    entries: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    onBack: () -> Unit,
    onClose: () -> Unit,
    maxHeight: androidx.compose.ui.unit.Dp,
) {
    SheetTitle(title, true, onBack, onClose)
    LazyColumn(
        modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight),
        contentPadding = PaddingValues(bottom = 12.dp),
    ) {
        items(entries) { entry ->
            RadioRow(label(entry), entry == selected) { onSelect(entry) }
        }
    }
}

@Composable
private fun MediaInfoSheet(
    mediaInfo: PlaybackMediaInfo,
    onBack: () -> Unit,
    onClose: () -> Unit,
    maxHeight: androidx.compose.ui.unit.Dp,
) {
    val entries = listOfNotNull(
        mediaInfo.resolution?.let { stringResource(R.string.media_resolution) to it },
        mediaInfo.videoCodec?.let { stringResource(R.string.media_video_codec) to it },
        mediaInfo.audioCodec?.let { stringResource(R.string.media_audio_codec) to it },
        mediaInfo.frameRate?.let { stringResource(R.string.media_frame_rate) to it },
        mediaInfo.bitrate?.let { stringResource(R.string.media_bitrate) to it },
        mediaInfo.mimeType?.let { stringResource(R.string.media_type) to it },
    )
    SheetTitle(stringResource(R.string.stream_information), true, onBack, onClose)
    LazyColumn(
        modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight),
        contentPadding = PaddingValues(bottom = 12.dp),
    ) {
        if (entries.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.media_information_unavailable),
                    modifier = Modifier.padding(20.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(entries) { (label, value) ->
                ListItem(
                    headlineContent = { Text(label) },
                    supportingContent = { Text(value) },
                )
            }
        }
    }
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        trailingContent = { RadioButton(selected = selected, onClick = null) },
        modifier = Modifier.tvFocusVisual().clickable(onClick = onClick),
    )
}

@Composable
private fun GestureFeedbackOverlay(feedback: GestureFeedback, modifier: Modifier = Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.medium, color = Color.Black.copy(alpha = 0.78f)) {
        Column(Modifier.padding(horizontal = 22.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                when (feedback) {
                    is GestureFeedback.Brightness -> Icons.Outlined.Brightness6
                    is GestureFeedback.Volume -> Icons.AutoMirrored.Outlined.VolumeUp
                    is GestureFeedback.Seek -> if (feedback.deltaMs < 0) Icons.Outlined.Replay10 else Icons.Outlined.Forward10
                    is GestureFeedback.HorizontalSeek -> Icons.Outlined.Replay
                },
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(32.dp),
            )
            Text(feedback.label(), color = Color.White, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun TemporarySpeedOverlay(modifier: Modifier = Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.extraLarge, color = Color.Black.copy(alpha = 0.68f)) {
        Text(
            stringResource(R.string.temporary_2x_badge),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun ChannelNumberOverlay(number: String, modifier: Modifier = Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.large, color = Color.Black.copy(alpha = 0.8f)) {
        Column(
            Modifier.padding(horizontal = 26.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(R.string.channel_number_label),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.7f),
            )
            Text(
                number,
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
        }
    }
}

@Composable
private fun ChannelChangeOverlay(state: ChannelChangeUiState, modifier: Modifier = Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.medium, color = Color.Black.copy(alpha = 0.78f)) {
        Row(
            Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            state.imageUrl?.takeIf(String::isNotBlank)?.let {
                AsyncImage(
                    model = it,
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                    contentScale = ContentScale.Fit,
                )
            }
            Column {
                Text(
                    stringResource(R.string.changing_channel),
                    color = Color.White.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(
                    state.title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun RecoveryOverlay(state: PlaybackRecoveryUiState.Reconnecting, modifier: Modifier = Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.medium, color = Color.Black.copy(alpha = 0.78f)) {
        Row(
            Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = Color.White)
            Text(
                stringResource(R.string.reconnecting_attempt, state.attempt, state.maxAttempts),
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun PlayerErrorOverlay(
    message: String,
    httpResponseCode: Int?,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    retryFocusRequester: FocusRequester,
    modifier: Modifier = Modifier,
    onOpenChannelList: (() -> Unit)? = null,
) {
    Surface(
        modifier.padding(24.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Column(Modifier.padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.playback_failed), style = MaterialTheme.typography.titleLarge)
            Text(message, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
            httpResponseCode?.let {
                Text(stringResource(R.string.technical_http_response_code, it), style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(onClick = onBack, modifier = Modifier.tvFocusVisual()) {
                    Text(stringResource(R.string.return_back))
                }
                onOpenChannelList?.let {
                    TextButton(onClick = it, modifier = Modifier.tvFocusVisual()) {
                        Text(stringResource(R.string.live_tv))
                    }
                }
                Button(
                    onClick = onRetry,
                    modifier = Modifier.tvFocusVisual().focusRequester(retryFocusRequester),
                ) {
                    Text(stringResource(R.string.retry))
                }
            }
        }
    }
}

@Composable
private fun GestureFeedback.label(): String = when (this) {
    is GestureFeedback.Brightness -> stringResource(R.string.brightness_percent, percent)
    is GestureFeedback.Volume -> stringResource(R.string.volume_percent, percent)
    is GestureFeedback.Seek -> stringResource(R.string.seek_seconds, kotlin.math.abs(deltaMs / 1000L))
    is GestureFeedback.HorizontalSeek -> {
        val prefix = if (deltaMs >= 0L) "+" else "-"
        "$prefix${formatMediaTime(kotlin.math.abs(deltaMs))}"
    }
}

private fun PlayerContentType.labelResource(): Int = when (this) {
    PlayerContentType.LIVE -> R.string.live_tv
    PlayerContentType.MOVIE -> R.string.movie_content
    PlayerContentType.EPISODE -> R.string.episode_content
}

private fun PlayerResizeMode.labelResource(): Int = when (this) {
    PlayerResizeMode.FIT -> R.string.resize_fit
    PlayerResizeMode.FILL -> R.string.resize_fill
    PlayerResizeMode.ZOOM -> R.string.resize_zoom
}

private fun Activity.currentWindowBrightness(): Float {
    val windowValue = window.attributes.screenBrightness
    if (windowValue >= 0f) return windowValue.coerceIn(0.05f, 1f)
    val systemValue = runCatching {
        Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS)
    }.getOrDefault(128)
    return (systemValue / 255f).coerceIn(0.05f, 1f)
}

private fun Activity.setWindowBrightness(value: Float) {
    window.attributes = window.attributes.apply { screenBrightness = value.coerceIn(0.05f, 1f) }
}

private fun Activity.setRawWindowBrightness(value: Float) {
    window.attributes = window.attributes.apply { screenBrightness = value }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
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

private sealed interface GestureFeedback {
    data class Seek(val deltaMs: Long) : GestureFeedback
    data class HorizontalSeek(val deltaMs: Long) : GestureFeedback
    data class Volume(val percent: Int) : GestureFeedback
    data class Brightness(val percent: Int) : GestureFeedback
}

private const val POSITION_UPDATE_MS = 350L
private const val GESTURE_FEEDBACK_MS = 850L
private const val SEEK_INCREMENT_MS = 10_000L
private const val GESTURE_THRESHOLD_DP = 20
private const val TEMPORARY_PLAYBACK_SPEED = 2f

private const val CHANNEL_NUMBER_COMMIT_MS = 1_800L

private val CHANNEL_NUMBER_CONFIRM_KEYS = setOf(
    android.view.KeyEvent.KEYCODE_DPAD_CENTER,
    android.view.KeyEvent.KEYCODE_ENTER,
    android.view.KeyEvent.KEYCODE_NUMPAD_ENTER,
)

private val TV_REMOTE_INTERACTION_KEYS = setOf(
    android.view.KeyEvent.KEYCODE_DPAD_CENTER,
    android.view.KeyEvent.KEYCODE_ENTER,
    android.view.KeyEvent.KEYCODE_NUMPAD_ENTER,
    android.view.KeyEvent.KEYCODE_DPAD_LEFT,
    android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
    android.view.KeyEvent.KEYCODE_DPAD_UP,
    android.view.KeyEvent.KEYCODE_DPAD_DOWN,
    android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
    android.view.KeyEvent.KEYCODE_MEDIA_PLAY,
    android.view.KeyEvent.KEYCODE_MEDIA_PAUSE,
    android.view.KeyEvent.KEYCODE_MEDIA_REWIND,
    android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
    android.view.KeyEvent.KEYCODE_CHANNEL_UP,
    android.view.KeyEvent.KEYCODE_CHANNEL_DOWN,
)

/** Sleep-timer choice meaning "when the current program ends". */
private const val SLEEP_UNTIL_PROGRAM_END = -1

/** The app-wide sleep timer; null in previews and tests. */
val LocalSleepTimer = androidx.compose.runtime.staticCompositionLocalOf<com.recthor.torchplayer.playback.SleepTimer?> { null }
