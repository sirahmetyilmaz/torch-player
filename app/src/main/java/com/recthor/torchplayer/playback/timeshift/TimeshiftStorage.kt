package com.recthor.torchplayer.playback.timeshift

import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

data class StorageSpaceSnapshot(
    val totalBytes: Long,
    val usableBytes: Long,
)

fun interface StorageSpaceProvider {
    fun snapshot(directory: File): StorageSpaceSnapshot
}

object FileStorageSpaceProvider : StorageSpaceProvider {
    override fun snapshot(directory: File): StorageSpaceSnapshot = StorageSpaceSnapshot(
        totalBytes = directory.totalSpace.coerceAtLeast(0L),
        usableBytes = directory.usableSpace.coerceAtLeast(0L),
    )
}

data class LowStoragePolicy(
    val minimumReserveBytes: Long = 512L * 1024L * 1024L,
    val reservePercent: Int = 5,
    val minimumWorkingSetBytes: Long = 64L * 1024L * 1024L,
) {
    init {
        require(minimumReserveBytes > 0L)
        require(reservePercent in 1..50)
        require(minimumWorkingSetBytes > 0L)
    }

    fun evaluate(snapshot: StorageSpaceSnapshot): TimeshiftStorageAvailability {
        if (snapshot.totalBytes <= 0L || snapshot.usableBytes < 0L) {
            return TimeshiftStorageAvailability.Unavailable(TimeshiftStorageError.UNKNOWN_CAPACITY)
        }
        val percentageReserve = snapshot.totalBytes / 100L * reservePercent +
            snapshot.totalBytes % 100L * reservePercent / 100L
        val uncappedReserve = max(minimumReserveBytes, percentageReserve)
        val reserve = uncappedReserve.coerceAtMost(snapshot.totalBytes / 2L)
        val required = (reserve + minimumWorkingSetBytes).coerceAtMost(snapshot.totalBytes)
        return if (snapshot.usableBytes >= required) {
            TimeshiftStorageAvailability.Available(reserveBytes = reserve, usableBytes = snapshot.usableBytes)
        } else {
            TimeshiftStorageAvailability.Unavailable(TimeshiftStorageError.LOW_STORAGE)
        }
    }
}

sealed interface TimeshiftStorageAvailability {
    data class Available(val reserveBytes: Long, val usableBytes: Long) : TimeshiftStorageAvailability
    data class Unavailable(val error: TimeshiftStorageError) : TimeshiftStorageAvailability
}

enum class TimeshiftStorageError {
    LOW_STORAGE,
    UNKNOWN_CAPACITY,
    DIRECTORY_UNAVAILABLE,
}

class RollingTimeshiftStore(
    val sessionDirectory: File,
    private val sessionId: String,
    private val rollingPolicy: RollingBufferPolicy = RollingBufferPolicy(),
    private val publicationGraceMs: Long = DEFAULT_READER_SAFETY_DELAY_MS,
) {
    private val lock = Any()
    private val readers = mutableMapOf<String, Int>()
    private val pendingEviction = mutableSetOf<String>()
    private val trackedSegments = mutableMapOf<String, TrackedSegment>()
    private val segmentGenerations = mutableMapOf<String, Int>()
    private val removedFromPlaylistAt = mutableMapOf<String, Long>()
    private var activePlaylistSegments: Set<String> = emptySet()
    private var publishedPlaylist: ByteArray? = null
    private var publishedPlaylistMetadata = RollingPlaylistMetadata.empty()
    private var lastProducedSegmentIndex = -1

    val playlistFile: File get() = File(sessionDirectory, PLAYLIST_NAME)
    val leaseFile: File get() = File(sessionDirectory, LEASE_NAME)

    fun prepare(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!sessionDirectory.exists() && !sessionDirectory.mkdirs()) return false
        if (!sessionDirectory.isDirectory) return false
        return runCatching {
            leaseFile.writeText("session=$sessionId\n", Charsets.UTF_8)
            leaseFile.setLastModified(nowMs)
        }.isSuccess
    }

    fun heartbeat(nowMs: Long = System.currentTimeMillis()) {
        if (leaseFile.isFile) leaseFile.setLastModified(nowMs)
    }

    fun playlistSnapshot(): ByteArray? = playlistSnapshotWithMetadata()?.content

    fun playlistSnapshotWithMetadata(): RollingPlaylistSnapshot? = synchronized(lock) {
        publishedPlaylist?.copyOf()?.let { content ->
            RollingPlaylistSnapshot(content, publishedPlaylistMetadata)
        }
    }

    fun hasPlayablePlaylist(): Boolean {
        return playableSegmentCount() > 0
    }

    fun playableSegmentCount(): Int {
        val snapshot = playlistSnapshot()?.toString(Charsets.UTF_8) ?: return 0
        val playlist = parsePlaylist(snapshot)
        return playlist.segmentDurationsMs.keys.count { File(sessionDirectory, it).isFile }
    }

    fun openSegment(name: String): SegmentReadLease? = synchronized(lock) {
        if (!SEGMENT_NAME.matches(name)) return null
        val file = File(sessionDirectory, name)
        if (!file.isFile || file.parentFile?.canonicalFile != sessionDirectory.canonicalFile) return null
        val input = runCatching { FileInputStream(file) }.getOrNull() ?: return null
        readers[name] = (readers[name] ?: 0) + 1
        SegmentReadLease(
            input = input,
            contentLength = file.length(),
            onClose = { releaseReader(name) },
        )
    }

    fun refreshAndEvict(
        nowMs: Long = System.currentTimeMillis(),
        diagnosticUpstreamGeneration: Int? = null,
    ): EvictionReport = synchronized(lock) {
        val playlist = playlistFile.takeIf(File::isFile)
            ?.let { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }
            ?.let(::parsePlaylist)
            ?: ParsedPlaylist(emptyMap(), DEFAULT_SEGMENT_DURATION_MS)

        val files = sessionDirectory.listFiles().orEmpty()
            .filter { it.isFile && SEGMENT_NAME.matches(it.name) }
        files.map { file -> segmentNumber(file.name) }.filter { it != Int.MAX_VALUE }.maxOrNull()?.let { newest ->
            lastProducedSegmentIndex = maxOf(lastProducedSegmentIndex, newest)
        }
        files.forEach { file ->
            if (
                diagnosticUpstreamGeneration != null &&
                file.name in playlist.segmentDurationsMs &&
                file.name !in segmentGenerations
            ) {
                segmentGenerations[file.name] = diagnosticUpstreamGeneration
            }
            val duration = playlist.segmentDurationsMs[file.name]
                ?: trackedSegments[file.name]?.durationMs
                ?: playlist.targetDurationMs
            trackedSegments[file.name] = TrackedSegment(
                name = file.name,
                durationMs = duration.coerceAtLeast(1L),
                sizeBytes = file.length().coerceAtLeast(0L),
                lastModifiedMs = file.lastModified(),
            )
        }
        trackedSegments.keys.retainAll(files.mapTo(mutableSetOf()) { it.name })

        val ordered = trackedSegments.values.sortedBy { segmentNumber(it.name) }
        val candidates = rollingPolicy.evictionCandidates(
            ordered.map { BufferedTimeshiftSegment(it.name, it.durationMs, it.sizeBytes) },
        )
        val candidateNames = candidates.mapTo(mutableSetOf()) { it.id }
        val publishedSegments = playlist.segmentDurationsMs.filterKeys { name ->
            name !in candidateNames && File(sessionDirectory, name).isFile
        }
        val previousActive = activePlaylistSegments
        activePlaylistSegments = publishedSegments.keys
        (previousActive - activePlaylistSegments).forEach { removed ->
            if (removed !in removedFromPlaylistAt) removedFromPlaylistAt[removed] = nowMs
        }
        activePlaylistSegments.forEach(removedFromPlaylistAt::remove)
        val nextPlaylist = buildPublishedPlaylist(playlist, publishedSegments).toByteArray(Charsets.UTF_8)
        val playlistChanged = !nextPlaylist.contentEquals(publishedPlaylist)
        if (playlistChanged) {
            publishedPlaylist = nextPlaylist
        }
        publishedPlaylistMetadata = RollingPlaylistMetadata(
            revision = publishedPlaylistMetadata.revision + if (playlistChanged) 1L else 0L,
            mediaSequence = publishedSegments.keys.firstOrNull()?.let(::segmentNumber)
                ?.takeIf { it != Int.MAX_VALUE }
                ?: 0,
            segmentCount = publishedSegments.size,
            firstSegmentIndex = publishedSegments.keys.firstOrNull()?.let(::segmentNumber)
                ?.takeIf { it != Int.MAX_VALUE },
            lastSegmentIndex = publishedSegments.keys.lastOrNull()?.let(::segmentNumber)
                ?.takeIf { it != Int.MAX_VALUE },
            producerLastSegmentIndex = lastProducedSegmentIndex.takeIf { it >= 0 },
            lastSegmentGeneration = publishedSegments.keys.lastOrNull()?.let(segmentGenerations::get),
        )

        val deleted = mutableListOf<String>()
        val deferred = mutableListOf<String>()
        candidates.forEach { candidate ->
            trackedSegments[candidate.id] ?: return@forEach
            val removedAt = removedFromPlaylistAt.getOrPut(candidate.id) { nowMs }
            val safeByPublication = candidate.id !in activePlaylistSegments &&
                nowMs - removedAt >= publicationGraceMs
            if (!safeByPublication) return@forEach
            if ((readers[candidate.id] ?: 0) > 0) {
                pendingEviction += candidate.id
                deferred += candidate.id
            } else if (deleteSegment(candidate.id)) {
                deleted += candidate.id
            }
        }
        EvictionReport(deleted, deferred)
    }

    fun activeReaderCount(name: String): Int = synchronized(lock) { readers[name] ?: 0 }

    fun segmentGeneration(name: String): Int? = synchronized(lock) { segmentGenerations[name] }

    fun deleteSessionDirectory(): Boolean = synchronized(lock) {
        if (readers.values.any { it > 0 }) return false
        deleteKnownSessionDirectory(sessionDirectory)
    }

    private fun releaseReader(name: String) = synchronized(lock) {
        val remaining = ((readers[name] ?: 1) - 1).coerceAtLeast(0)
        if (remaining == 0) readers.remove(name) else readers[name] = remaining
        if (remaining == 0 && name in pendingEviction && name !in activePlaylistSegments) {
            if (deleteSegment(name)) pendingEviction.remove(name)
        }
    }

    private fun deleteSegment(name: String): Boolean {
        val file = File(sessionDirectory, name)
        val deleted = !file.exists() || file.delete()
        if (deleted) trackedSegments.remove(name)
        if (deleted) removedFromPlaylistAt.remove(name)
        if (deleted) segmentGenerations.remove(name)
        return deleted
    }

    private data class TrackedSegment(
        val name: String,
        val durationMs: Long,
        val sizeBytes: Long,
        val lastModifiedMs: Long,
    )

    data class EvictionReport(
        val deletedSegments: List<String>,
        val deferredSegments: List<String>,
    )

    data class RollingPlaylistSnapshot(
        val content: ByteArray,
        val metadata: RollingPlaylistMetadata,
    )

    data class RollingPlaylistMetadata(
        val revision: Long,
        val mediaSequence: Int,
        val segmentCount: Int,
        val firstSegmentIndex: Int?,
        val lastSegmentIndex: Int?,
        val producerLastSegmentIndex: Int?,
        val lastSegmentGeneration: Int? = null,
    ) {
        companion object {
            fun empty() = RollingPlaylistMetadata(
                revision = 0L,
                mediaSequence = 0,
                segmentCount = 0,
                firstSegmentIndex = null,
                lastSegmentIndex = null,
                producerLastSegmentIndex = null,
                lastSegmentGeneration = null,
            )
        }
    }

    class SegmentReadLease internal constructor(
        input: InputStream,
        val contentLength: Long,
        onClose: () -> Unit,
    ) : FilterInputStream(input) {
        private val closed = AtomicBoolean(false)
        private val closeCallback = onClose

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            try {
                super.close()
            } finally {
                closeCallback()
            }
        }
    }

    private data class ParsedPlaylist(
        val segmentDurationsMs: Map<String, Long>,
        val targetDurationMs: Long,
        val hasEndList: Boolean = false,
    )

    private fun parsePlaylist(text: String): ParsedPlaylist {
        var pendingDurationMs: Long? = null
        var targetDurationMs = DEFAULT_SEGMENT_DURATION_MS
        val durations = linkedMapOf<String, Long>()
        text.lineSequence().map(String::trim).forEach { line ->
            when {
                line.startsWith("#EXT-X-TARGETDURATION:") -> {
                    targetDurationMs = line.substringAfter(':').toLongOrNull()?.times(1_000L)
                        ?: targetDurationMs
                }
                line.startsWith("#EXTINF:") -> {
                    pendingDurationMs = line.substringAfter(':').substringBefore(',').toDoubleOrNull()
                        ?.times(1_000.0)?.toLong()
                }
                SEGMENT_NAME.matches(line) -> {
                    durations[line] = pendingDurationMs ?: targetDurationMs
                    pendingDurationMs = null
                }
            }
        }
        return ParsedPlaylist(durations, targetDurationMs, text.lineSequence().any { it.trim() == "#EXT-X-ENDLIST" })
    }

    private fun buildPublishedPlaylist(
        source: ParsedPlaylist,
        segments: Map<String, Long>,
    ): String = buildString {
        appendLine("#EXTM3U")
        appendLine("#EXT-X-VERSION:6")
        appendLine("#EXT-X-TARGETDURATION:${(source.targetDurationMs + 999L) / 1_000L}")
        val firstSequence = segments.keys.firstOrNull()?.let(::segmentNumber)?.takeIf { it != Int.MAX_VALUE } ?: 0
        appendLine("#EXT-X-MEDIA-SEQUENCE:$firstSequence")
        appendLine("#EXT-X-INDEPENDENT-SEGMENTS")
        segments.forEach { (name, durationMs) ->
            appendLine("#EXTINF:${"%.3f".format(java.util.Locale.US, durationMs / 1_000.0)},")
            appendLine(name)
        }
        if (source.hasEndList) appendLine("#EXT-X-ENDLIST")
    }

    private fun segmentNumber(name: String): Int = name.removePrefix("segment_")
        .removeSuffix(".ts")
        .toIntOrNull() ?: Int.MAX_VALUE

    companion object {
        const val PLAYLIST_NAME = "index.m3u8"
        const val LEASE_NAME = ".lease"
        val SEGMENT_NAME = Regex("^segment_[0-9]{5,10}\\.ts$")
        private const val DEFAULT_SEGMENT_DURATION_MS = 2_000L
        private const val DEFAULT_READER_SAFETY_DELAY_MS = 10_000L

        internal fun deleteKnownSessionDirectory(directory: File): Boolean {
            if (!directory.isDirectory) return !directory.exists()
            val children = directory.listFiles().orEmpty()
            if (children.any { it.isDirectory }) return false
            children.forEach { child ->
                val known = child.name == PLAYLIST_NAME || child.name == LEASE_NAME ||
                    child.name.endsWith(".tmp") || SEGMENT_NAME.matches(child.name)
                if (!known || (child.exists() && !child.delete())) return false
            }
            return directory.delete()
        }
    }
}

class TimeshiftSessionCleaner(
    private val timeshiftRoot: File,
    private val staleAfterMs: Long = DEFAULT_STALE_AFTER_MS,
) {
    fun cleanup(activeSessionIds: Set<String>, nowMs: Long = System.currentTimeMillis()): List<String> {
        if (!timeshiftRoot.isDirectory) return emptyList()
        val removed = mutableListOf<String>()
        timeshiftRoot.listFiles().orEmpty().filter(File::isDirectory).forEach { directory ->
            if (!SESSION_ID.matches(directory.name) || directory.name in activeSessionIds) return@forEach
            val lease = File(directory, RollingTimeshiftStore.LEASE_NAME)
            val lastLeaseMs = lease.takeIf(File::isFile)?.lastModified() ?: directory.lastModified()
            if (nowMs - lastLeaseMs < staleAfterMs) return@forEach
            if (RollingTimeshiftStore.deleteKnownSessionDirectory(directory)) removed += directory.name
        }
        return removed
    }

    companion object {
        const val DEFAULT_STALE_AFTER_MS = 6L * 60L * 60L * 1_000L
        val SESSION_ID = Regex("^[A-Za-z0-9_-]{20,64}$")
    }
}
