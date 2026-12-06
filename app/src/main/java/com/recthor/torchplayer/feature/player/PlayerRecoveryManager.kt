package com.recthor.torchplayer.feature.player

import android.os.SystemClock
import com.recthor.torchplayer.playback.PlaybackRecoveryPolicy
import com.recthor.torchplayer.playback.PlaybackRecoveryUiState
import com.recthor.torchplayer.playback.PlaybackSnapshot
import com.recthor.torchplayer.playback.PlaybackStallDetector
import com.recthor.torchplayer.playback.PlaybackStatus
import com.recthor.torchplayer.playback.PlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class PlayerRecoveryManager(
    private val scope: CoroutineScope,
    private val controller: PlayerController,
    private val nowMs: () -> Long = SystemClock::elapsedRealtime,
) {
    private val mutableState = MutableStateFlow<PlaybackRecoveryUiState>(PlaybackRecoveryUiState.Idle)
    val state: StateFlow<PlaybackRecoveryUiState> = mutableState.asStateFlow()
    private val stallDetector = PlaybackStallDetector()
    private var completedAttempts = 0
    private var mediaGeneration = 0L
    private var recoveryJob: Job? = null

    init {
        scope.launch {
            controller.snapshot.collect(::handleSnapshot)
        }
    }

    fun onMediaChanged() {
        mediaGeneration++
        recoveryJob?.cancel()
        recoveryJob = null
        completedAttempts = 0
        stallDetector.reset()
        mutableState.value = PlaybackRecoveryUiState.Idle
    }

    fun onUserSeek() {
        stallDetector.reset()
    }

    fun retryManually() {
        recoveryJob?.cancel()
        recoveryJob = null
        completedAttempts = 0
        stallDetector.reset()
        mutableState.value = PlaybackRecoveryUiState.Reconnecting(
            attempt = 1,
            maxAttempts = PlaybackRecoveryPolicy.maxAttempts,
        )
        controller.retry()
    }

    fun cancel() {
        mediaGeneration++
        recoveryJob?.cancel()
        recoveryJob = null
        stallDetector.reset()
        mutableState.value = PlaybackRecoveryUiState.Idle
    }

    private fun handleSnapshot(snapshot: PlaybackSnapshot) {
        when (snapshot.status) {
            PlaybackStatus.PLAYING,
            PlaybackStatus.READY,
            -> {
                stallDetector.reset()
                mutableState.value = PlaybackRecoveryUiState.Idle
            }

            PlaybackStatus.FAILED -> {
                stallDetector.reset()
                snapshot.error?.let { scheduleRecovery(it, snapshot.positionMs) }
            }

            PlaybackStatus.BUFFERING -> {
                val stalled = stallDetector.observe(
                    status = snapshot.status,
                    shouldPlay = snapshot.shouldPlay,
                    positionMs = snapshot.positionMs,
                    nowMs = nowMs(),
                )
                if (stalled) scheduleRecovery(error = null, positionMs = snapshot.positionMs)
            }

            else -> stallDetector.reset()
        }
    }

    private fun scheduleRecovery(
        error: com.recthor.torchplayer.playback.PlaybackError?,
        positionMs: Long,
    ) {
        if (recoveryJob?.isActive == true) return
        val attempt = PlaybackRecoveryPolicy.nextAttempt(error, completedAttempts) ?: run {
            mutableState.value = PlaybackRecoveryUiState.Idle
            return
        }
        completedAttempts = attempt.number
        val generation = mediaGeneration
        mutableState.value = PlaybackRecoveryUiState.Reconnecting(
            attempt = attempt.number,
            maxAttempts = PlaybackRecoveryPolicy.maxAttempts,
        )
        recoveryJob = scope.launch {
            delay(attempt.delayMs)
            if (generation != mediaGeneration) return@launch
            stallDetector.reset()
            controller.recover(positionMs)
            recoveryJob = null
        }
    }
}
