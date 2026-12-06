package com.recthor.torchplayer.core.refresh

import com.recthor.torchplayer.core.settings.AppSettingsStore
import com.recthor.torchplayer.data.local.PlaylistProfileEntity
import com.recthor.torchplayer.data.local.SourceType
import com.recthor.torchplayer.data.repository.PlaylistRepository
import com.recthor.torchplayer.data.repository.XtreamRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps sources fresh while the app is open: channel lists older than the chosen interval are
 * synced again, and the TV guide is refreshed when it is older than its own freshness limit.
 * Failures are silent; the manual refresh button still reports errors.
 */
class AutoRefresher(
    private val settings: AppSettingsStore,
    private val playlistRepository: PlaylistRepository,
    private val xtreamRepository: XtreamRepository,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val running = Mutex()

    /** Checks now and then every [CHECK_INTERVAL_MS] until cancelled. */
    suspend fun runLoop() {
        delay(START_DELAY_MS)
        while (true) {
            runOnce()
            delay(CHECK_INTERVAL_MS)
        }
    }

    /** [force] runs even when automatic refresh is switched off (the "check now" button). */
    suspend fun runOnce(force: Boolean = false): Int {
        if (!force && !settings.autoRefresh.value) return 0
        if (!running.tryLock()) return 0
        return try {
            val now = clock()
            val maxAgeMs = settings.autoRefreshHours.value * HOUR_MS
            var refreshed = 0
            playlistRepository.observeProfiles().first().forEach { profile ->
                if (isDue(profile.lastUpdatedAt, now, maxAgeMs)) {
                    if (runCatching { syncCatalog(profile) }.isSuccess) refreshed++
                } else {
                    // The catalog is fresh; the guide may still be old (it is refreshed every 6 hours).
                    runCatching { refreshGuide(profile) }
                }
            }
            settings.markAutoRefreshed(now)
            refreshed
        } finally {
            running.unlock()
        }
    }

    private suspend fun syncCatalog(profile: PlaylistProfileEntity) = when (sourceType(profile)) {
        SourceType.M3U -> playlistRepository.refresh(profile.id)
        SourceType.XTREAM -> xtreamRepository.refresh(profile.id) {}
    }

    private suspend fun refreshGuide(profile: PlaylistProfileEntity) = when (sourceType(profile)) {
        SourceType.M3U -> playlistRepository.refreshEpg(profile.id)
        SourceType.XTREAM -> xtreamRepository.refreshEpg(profile.id)
    }

    private fun sourceType(profile: PlaylistProfileEntity) =
        runCatching { SourceType.valueOf(profile.sourceType) }.getOrDefault(SourceType.M3U)

    companion object {
        private const val HOUR_MS = 60L * 60L * 1_000L
        private const val START_DELAY_MS = 15_000L
        private const val CHECK_INTERVAL_MS = 30L * 60L * 1_000L

        fun isDue(lastUpdatedAt: Long?, nowMs: Long, maxAgeMs: Long): Boolean =
            lastUpdatedAt == null || lastUpdatedAt <= 0L || nowMs - lastUpdatedAt >= maxAgeMs
    }
}
