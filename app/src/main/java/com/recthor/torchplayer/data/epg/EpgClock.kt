package com.recthor.torchplayer.data.epg

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

fun epgMinuteClock(now: () -> Long = System::currentTimeMillis): Flow<Long> = flow {
    while (true) {
        emit(now())
        delay(60_000L)
    }
}
