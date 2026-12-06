package com.iptvplayerrec.playback.cast

import android.util.Log
import com.iptvplayerrec.BuildConfig
import com.iptvplayerrec.playback.timeshift.TimeshiftUpstreamDiagnostic
import com.iptvplayerrec.playback.timeshift.TimeshiftUpstreamDiagnosticObserver
import java.util.concurrent.atomic.AtomicInteger

internal class CastRelayUpstreamDiagnosticTracker : TimeshiftUpstreamDiagnosticObserver {
    private val generation = AtomicInteger(NO_GENERATION)

    val currentGeneration: Int?
        get() = generation.get().takeIf { it >= 0 }

    override fun onEvent(diagnostic: TimeshiftUpstreamDiagnostic) {
        generation.set(diagnostic.generation)
        if (BuildConfig.DEBUG) {
            Log.d(UPSTREAM_LOG_TAG, castRelayUpstreamDiagnosticLine(diagnostic))
        }
    }

    private companion object {
        const val NO_GENERATION = -1
        const val UPSTREAM_LOG_TAG = "TorchCastRelayUpstream"
    }
}
