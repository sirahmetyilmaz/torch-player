package com.recthor.torchplayer.playback

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * App-wide sleep timer: it keeps running across channel changes and player screens. When it
 * runs out, [expired] ticks so the player on screen stops playback and closes.
 */
class SleepTimer(private val scope: CoroutineScope, private val clock: () -> Long = System::currentTimeMillis) {
    private val mutableEndsAt = MutableStateFlow<Long?>(null)
    /** Wall-clock end time, null when no timer is set. */
    val endsAt: StateFlow<Long?> = mutableEndsAt.asStateFlow()

    private val mutableRemaining = MutableStateFlow<Long?>(null)
    /** Milliseconds left, refreshed every second while a timer runs. */
    val remainingMs: StateFlow<Long?> = mutableRemaining.asStateFlow()

    private val mutableExpired = MutableStateFlow(0)
    /** Increments every time a timer runs out. */
    val expired: StateFlow<Int> = mutableExpired.asStateFlow()

    private var job: Job? = null

    fun start(minutes: Int) = startUntil(clock() + minutes * 60_000L)

    /** Used by "until the program ends". */
    fun startUntil(endMs: Long) {
        job?.cancel()
        mutableEndsAt.value = endMs
        job = scope.launch {
            while (isActive) {
                val left = endMs - clock()
                if (left <= 0) {
                    mutableRemaining.value = null
                    mutableEndsAt.value = null
                    mutableExpired.value++
                    return@launch
                }
                mutableRemaining.value = left
                delay(minOf(1_000L, left))
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        mutableEndsAt.value = null
        mutableRemaining.value = null
    }

    companion object {
        val MINUTE_OPTIONS = listOf(15, 30, 45, 60, 90, 120)
    }
}
