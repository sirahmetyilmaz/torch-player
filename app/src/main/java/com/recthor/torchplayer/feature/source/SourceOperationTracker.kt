package com.recthor.torchplayer.feature.source

/** Keeps per-source destructive operations single-flight without blocking other source cards. */
internal class SourceOperationTracker {
    private val activeIds = linkedSetOf<Long>()

    fun start(profileId: Long): Boolean = activeIds.add(profileId)

    fun finish(profileId: Long): Set<Long> {
        activeIds.remove(profileId)
        return activeIds.toSet()
    }

    fun snapshot(): Set<Long> = activeIds.toSet()
}
