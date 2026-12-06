package com.recthor.torchplayer.data.repository

import android.util.Log
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.room.withTransaction
import com.recthor.torchplayer.BuildConfig
import com.recthor.torchplayer.data.local.ChannelCategory
import com.recthor.torchplayer.data.local.ChannelEntity
import com.recthor.torchplayer.data.local.ChannelListItem
import com.recthor.torchplayer.data.local.ChannelStagingEntity
import com.recthor.torchplayer.data.local.ChannelUserStateEntity
import com.recthor.torchplayer.data.local.IptvDatabase
import com.recthor.torchplayer.data.local.PlaylistProfileEntity
import com.recthor.torchplayer.data.local.RecentLiveChannelEntity
import com.recthor.torchplayer.data.epg.EpgCacheWriter
import com.recthor.torchplayer.data.epg.EpgPolicy
import com.recthor.torchplayer.data.epg.EpgChannelMatcher
import com.recthor.torchplayer.data.local.EpgNowNext
import com.recthor.torchplayer.data.m3u.ChannelIdentity
import com.recthor.torchplayer.data.m3u.ContentType
import com.recthor.torchplayer.data.m3u.ContentTypeClassifier
import com.recthor.torchplayer.data.m3u.M3uChannelDraft
import com.recthor.torchplayer.data.m3u.M3uStreamParser
import com.recthor.torchplayer.playback.LiveBrowseContext
import com.recthor.torchplayer.playback.LiveChannelDirection
import java.io.IOException
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.recthor.torchplayer.data.filter.AdultContentPolicy
import com.recthor.torchplayer.data.local.NO_CATEGORY_EXCLUSIONS
import com.recthor.torchplayer.data.local.RecentLiveChannelItem
import okhttp3.OkHttpClient
import okhttp3.Request

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistRepository(
    private val database: IptvDatabase,
    private val httpClient: OkHttpClient,
    private val parser: M3uStreamParser = M3uStreamParser(),
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
    private val hideAdultContent: StateFlow<Boolean> = MutableStateFlow(false),
    private val channelSort: StateFlow<ChannelSortOrder> = MutableStateFlow(ChannelSortOrder.ALPHABETICAL),
    /** Group names the user chose to hide, per profile and section. */
    private val userHiddenCategories: (Long, ContentType) -> Flow<Set<String>> = { _, _ -> flowOf(emptySet()) },
) {
    init {
        require(batchSize in 100..5_000)
    }

    private val dao = database.iptvDao()
    private val epgWriter = EpgCacheWriter(database)
    private val profileLocks = ConcurrentHashMap<Long, Mutex>()
    private val mutableSyncStates = MutableStateFlow<Map<Long, PlaylistSyncState>>(emptyMap())
    val syncStates = mutableSyncStates.asStateFlow()

    fun observeProfiles(): Flow<List<PlaylistProfileEntity>> = dao.observeProfiles()

    /** Groups visible to the user; adult groups are dropped while the +18 filter is on. */
    fun observeCategories(profileId: Long, contentType: ContentType): Flow<List<ChannelCategory>> =
        combine(dao.observeCategories(profileId, contentType.name), hideAdultContent) { categories, hideAdult ->
            if (hideAdult) categories.filterNot { AdultContentPolicy.isAdultCategory(it.name) } else categories
        }

    /**
     * Group names to exclude from every list: +18 groups while that filter is on, plus the
     * groups the user hid. A sentinel-only list when nothing is excluded.
     */
    private fun adultGroups(profileId: Long, contentType: ContentType): Flow<List<String>> =
        combine(adultOnlyGroups(profileId, contentType), userHiddenCategories(profileId, contentType)) { adult, hidden ->
            mergeExclusions(adult, hidden)
        }.distinctUntilChanged()

    private fun adultOnlyGroups(profileId: Long, contentType: ContentType): Flow<List<String>> =
        hideAdultContent.flatMapLatest { hideAdult ->
            if (!hideAdult) {
                flowOf(NO_CATEGORY_EXCLUSIONS)
            } else {
                dao.observeCategories(profileId, contentType.name).map { categories ->
                    categories.map { it.name }
                        .filter(AdultContentPolicy::isAdultCategory)
                        .ifEmpty { NO_CATEGORY_EXCLUSIONS }
                }
            }
        }.distinctUntilChanged()

    fun observeChannelCount(
        profileId: Long,
        contentType: ContentType,
        category: String?,
        favoriteOnly: Boolean = false,
    ): Flow<Int> = adultGroups(profileId, contentType).flatMapLatest { excluded ->
        dao.observeChannelCount(profileId, contentType.name, category, favoriteOnly, excluded)
    }

    fun observeChannel(channelId: Long): Flow<ChannelEntity?> = dao.observeChannel(channelId)

    suspend fun getChannel(channelId: Long): ChannelEntity? = dao.getChannel(channelId)

    /** Programs of one channel overlapping the guide window. */
    fun observeGuide(channelId: Long, fromMs: Long, toMs: Long): Flow<List<com.recthor.torchplayer.data.local.EpgProgramEntity>> = flow {
        val channel = dao.getChannel(channelId)
        val epgId = EpgChannelMatcher.m3u(channel?.tvgId)
        if (channel == null || epgId == null) emit(emptyList())
        else emitAll(database.epgDao().observeRange(channel.profileId, epgId, fromMs, toMs))
    }

    /** EPG title of the program starting at [startMs] on a channel, if cached. */
    suspend fun programTitle(channelId: Long, startMs: Long): String? {
        val channel = dao.getChannel(channelId) ?: return null
        val epgId = EpgChannelMatcher.m3u(channel.tvgId) ?: return null
        return database.epgDao().program(channel.profileId, epgId, startMs)?.title
    }

    /** Days of archive the playlist advertises for this channel, or null when it has no catch-up. */
    suspend fun catchupDays(channelId: Long): Int? = dao.getChannel(channelId)
        ?.takeIf { !it.catchupType.isNullOrBlank() || !it.catchupSource.isNullOrBlank() }
        ?.let { it.catchupDays?.takeIf { days -> days > 0 } ?: com.recthor.torchplayer.playback.CatchupUrls.DEFAULT_M3U_DAYS }

    /** Title and archive URL for a past program of [channelId], or null when it cannot be built. */
    suspend fun catchupPlayback(
        channelId: Long,
        window: com.recthor.torchplayer.playback.CatchupWindow,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<String, String>? {
        val channel = dao.getChannel(channelId) ?: return null
        val url = com.recthor.torchplayer.playback.CatchupUrls.m3u(channel.streamUrl, channel.catchupType, channel.catchupSource, window, nowMs)
            ?: return null
        return channel.name to url
    }

    /** Channel typed on the remote: the n-th live channel of the playlist (1-based). */
    suspend fun liveChannelByNumber(profileId: Long, number: Int): ChannelEntity? {
        if (number < 1) return null
        return dao.liveChannelAtIndex(profileId, number - 1, adultGroups(profileId, ContentType.LIVE).first())
    }

    suspend fun adjacentLiveChannel(
        channelId: Long,
        context: LiveBrowseContext,
        direction: LiveChannelDirection,
    ): ChannelEntity? {
        val current = dao.getChannel(channelId) ?: return null
        val excluded = adultGroups(current.profileId, ContentType.LIVE).first()
        val alphabetical = channelSort.value.isAlphabetical
        val currentKey = if (alphabetical) 0L else current.playlistPosition.toLong()
        return when (direction) {
            LiveChannelDirection.PREVIOUS -> dao.previousLiveChannel(
                current.profileId,
                current.id,
                current.normalizedName,
                context.categoryKey,
                context.favorites,
                excluded,
                alphabetical,
                currentKey,
            )
            LiveChannelDirection.NEXT -> dao.nextLiveChannel(
                current.profileId,
                current.id,
                current.normalizedName,
                context.categoryKey,
                context.favorites,
                excluded,
                alphabetical,
                currentKey,
            )
        }
    }

    fun observeChannelPreview(
        profileId: Long,
        contentType: ContentType,
        favoriteOnly: Boolean = false,
        excludedGroups: List<String> = emptyList(),
        excludeGermanTitlePrefixes: Boolean = false,
        limit: Int = HOME_PREVIEW_LIMIT,
    ): Flow<List<ChannelListItem>> {
        require(limit in 1..50)
        return adultGroups(profileId, contentType).flatMapLatest { adult ->
            dao.observeChannelPreview(
                profileId,
                contentType.name,
                favoriteOnly,
                (excludedGroups + adult).distinct().ifEmpty { listOf(HOME_FILTER_SENTINEL) },
                excludeGermanTitlePrefixes,
                limit,
            )
        }
    }

    fun observeChannelFavorite(channelId: Long): Flow<Boolean> = dao.observeChannelFavorite(channelId)

    fun observeRecentLiveChannels(profileId: Long, limit: Int = RECENT_LIVE_LIMIT): Flow<List<RecentLiveChannelItem>> {
        require(limit in 1..RECENT_LIVE_LIMIT)
        return adultGroups(profileId, ContentType.LIVE).flatMapLatest { excluded ->
            dao.observeRecentM3uLiveChannels(profileId, limit, excluded)
        }
    }

    suspend fun recordRecentLiveChannel(profileId: Long, providerKey: String) {
        database.withTransaction {
            dao.upsertRecentLiveChannel(
                RecentLiveChannelEntity(profileId, providerKey, System.currentTimeMillis()),
            )
            dao.trimRecentLiveChannels(profileId, RECENT_LIVE_LIMIT)
        }
    }

    suspend fun removeRecentLiveChannel(profileId: Long, providerKey: String) {
        dao.deleteRecentLiveChannel(profileId, providerKey)
    }

    fun observeChannelEpg(channelId: Long, nowMs: Long): Flow<EpgNowNext?> = flow {
        val channel = dao.getChannel(channelId)
        val epgId = EpgChannelMatcher.m3u(channel?.tvgId)
        if (channel == null || epgId == null) emit(null)
        else emitAll(database.epgDao().observeNowNext(channel.profileId, epgId, nowMs))
    }

    suspend fun getProfile(profileId: Long): PlaylistProfileEntity? = dao.getProfile(profileId)

    fun pagedChannels(
        profileId: Long,
        contentType: ContentType,
        category: String?,
        search: String,
        favoriteOnly: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): Flow<PagingData<ChannelListItem>> = combine(adultGroups(profileId, contentType), channelSort) { excluded, sort ->
        excluded to sort
    }.flatMapLatest { (excluded, sort) ->
        Pager(
            config = PagingConfig(pageSize = 60, prefetchDistance = 20, enablePlaceholders = false),
            pagingSourceFactory = {
                dao.pagingChannels(
                    profileId = profileId,
                    contentType = contentType.name,
                    category = category,
                    searchLike = search.toSearchLike(),
                    favoriteOnly = favoriteOnly,
                    nowMs = nowMs,
                    excludedGroups = excluded,
                    // Movies/series catalogs stay alphabetical; the provider order only matters for channels.
                    alphabetical = contentType != ContentType.LIVE || sort.isAlphabetical,
                )
            },
        ).flow
    }

    suspend fun addSource(name: String, sourceUrl: String): Long {
        val normalizedName = name.trim()
        val unchangedUrl = sourceUrl.trim()
        if (normalizedName.isBlank()) throw PlaylistSyncException(PlaylistSyncFailure.INVALID_NAME)
        if (!isHttpUrl(unchangedUrl)) throw PlaylistSyncException(PlaylistSyncFailure.INVALID_URL)
        return dao.insertProfile(
            PlaylistProfileEntity(
                name = normalizedName,
                sourceUrl = unchangedUrl,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun updateSource(profileId: Long, name: String, sourceUrl: String) {
        val profile = dao.getProfile(profileId) ?: return
        val normalizedName = name.trim()
        val unchangedUrl = sourceUrl.trim()
        if (normalizedName.isBlank()) throw PlaylistSyncException(PlaylistSyncFailure.INVALID_NAME)
        if (!isHttpUrl(unchangedUrl)) throw PlaylistSyncException(PlaylistSyncFailure.INVALID_URL)
        dao.updateProfile(profile.copy(name = normalizedName, sourceUrl = unchangedUrl))
    }

    suspend fun deleteSource(profileId: Long) {
        lockFor(profileId).withLock { dao.deleteProfile(profileId) }
        mutableSyncStates.update { it - profileId }
    }

    suspend fun refresh(profileId: Long): PlaylistImportResult = lockFor(profileId).withLock {
        withContext(Dispatchers.IO) {
            val result = importLocked(profileId)
            runCatching { refreshEpg(profileId, force = true) }
            result
        }
    }

    suspend fun refreshEpg(
        profileId: Long,
        force: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean = withContext(Dispatchers.IO) {
        val profile = dao.getProfile(profileId) ?: return@withContext false
        if (!EpgPolicy.shouldRefresh(profile.epgUpdatedAt, nowMs, force)) return@withContext false
        val xmltvUrl = profile.xmltvUrl?.trim()?.takeIf(::isHttpUrl) ?: return@withContext false
        val request = Request.Builder().url(xmltvUrl).header("User-Agent", PLAYLIST_USER_AGENT).build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("EPG HTTP ${response.code}")
            epgWriter.refresh(profileId, response.body.byteStream(), nowMs)
        }
        true
    }

    suspend fun setFavorite(profileId: Long, providerKey: String, favorite: Boolean) {
        dao.upsertUserState(
            ChannelUserStateEntity(
                profileId = profileId,
                providerKey = providerKey,
                isFavorite = favorite,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    private suspend fun importLocked(profileId: Long): PlaylistImportResult {
        val profile = dao.getProfile(profileId)
            ?: throw PlaylistSyncException(PlaylistSyncFailure.SOURCE_NOT_FOUND)
        val generation = UUID.randomUUID().toString()
        setSyncState(profileId, PlaylistSyncState.Connecting)
        dao.clearStaging(profileId)
        val connectStarted = System.nanoTime()
        try {
            val request = Request.Builder()
                .url(profile.sourceUrl)
                .header("User-Agent", PLAYLIST_USER_AGENT)
                .build()
            httpClient.newCall(request).execute().use { response ->
                val connectNanos = System.nanoTime() - connectStarted
                if (!response.isSuccessful) {
                    throw PlaylistSyncException(
                        PlaylistSyncFailure.HTTP_STATUS,
                        httpStatus = response.code,
                    )
                }
                setSyncState(profileId, PlaylistSyncState.Reading(0))
                val batch = ArrayList<ChannelStagingEntity>(batchSize)
                val duplicateCounts = HashMap<String, Int>()
                val groupOrders = LinkedHashMap<String, Int>()
                var imported = 0
                var identityNanos = 0L
                var stagingNanos = 0L
                val collectDetailedTiming = BuildConfig.DEBUG
                val readStarted = System.nanoTime()
                val result = parser.parse(response.body.byteStream()) { draft ->
                    currentCoroutineContext().ensureActive()
                    val resolvedStreamUrl = resolveUrl(response.request.url, draft.streamUrl)
                    val resolvedLogoUrl = draft.logoUrl?.let {
                        resolveUrl(response.request.url, it)
                    }
                    val groupName = draft.groupName?.trim()?.takeIf(String::isNotEmpty)
                    val groupOrder = groupName?.let {
                        groupOrders[it] ?: groupOrders.size.also { order -> groupOrders[it] = order }
                    } ?: Int.MAX_VALUE
                    val identityStarted = if (collectDetailedTiming) System.nanoTime() else 0L
                    val baseKey = ChannelIdentity.providerKey(draft, resolvedStreamUrl)
                    val occurrence = duplicateCounts[baseKey] ?: 0
                    duplicateCounts[baseKey] = occurrence + 1
                    val providerKey = if (occurrence == 0) baseKey else "$baseKey-$occurrence"
                    val contentType = ContentTypeClassifier.classify(
                        draft.contentTypeHint,
                        resolvedStreamUrl,
                    )
                    batch += draft.toStaging(
                        profileId = profileId,
                        generation = generation,
                        providerKey = providerKey,
                        streamUrl = resolvedStreamUrl,
                        logoUrl = resolvedLogoUrl,
                        groupName = groupName,
                        groupOrder = groupOrder,
                        contentType = contentType,
                        playlistPosition = imported,
                    )
                    if (collectDetailedTiming) identityNanos += System.nanoTime() - identityStarted
                    imported++
                    if (batch.size == batchSize) {
                        val stagingStarted = if (collectDetailedTiming) System.nanoTime() else 0L
                        dao.insertStaging(batch)
                        if (collectDetailedTiming) stagingNanos += System.nanoTime() - stagingStarted
                        batch.clear()
                        setSyncState(profileId, PlaylistSyncState.Reading(imported))
                    }
                }
                if (batch.isNotEmpty()) {
                    val stagingStarted = if (collectDetailedTiming) System.nanoTime() else 0L
                    dao.insertStaging(batch)
                    if (collectDetailedTiming) stagingNanos += System.nanoTime() - stagingStarted
                    batch.clear()
                    setSyncState(profileId, PlaylistSyncState.Reading(imported))
                }
                val readParseNanos = System.nanoTime() - readStarted
                if (imported == 0) throw PlaylistSyncException(PlaylistSyncFailure.EMPTY_PLAYLIST)
                setSyncState(profileId, PlaylistSyncState.UpdatingLibrary(imported))
                val finalizeTiming = finalizeImport(profileId, generation, imported)
                result.xmltvUrl
                    ?.let { resolveUrl(response.request.url, it) }
                    ?.takeIf(::isHttpUrl)
                    ?.let { dao.updateXmltvUrl(profileId, it) }
                val performance = RefreshPerformance(
                    connectMs = connectNanos.toMillis(),
                    readParseMs = readParseNanos.toMillis(),
                    identityAndMappingMs = identityNanos.toMillis(),
                    stagingInsertMs = stagingNanos.toMillis(),
                    activationMs = finalizeTiming.activationNanos.toMillis(),
                    staleCleanupMs = finalizeTiming.cleanupNanos.toMillis(),
                    batchSize = batchSize,
                )
                if (BuildConfig.DEBUG) {
                    Log.d(
                        LOG_TAG,
                        "Refresh timing: channels=$imported, connectMs=${performance.connectMs}, " +
                            "readParseMs=${performance.readParseMs}, identityMs=${performance.identityAndMappingMs}, " +
                            "stagingMs=${performance.stagingInsertMs}, activationMs=${performance.activationMs}, " +
                            "cleanupMs=${performance.staleCleanupMs}, batchSize=$batchSize",
                    )
                }
                setSyncState(profileId, PlaylistSyncState.Completed(imported, result.malformedEntryCount))
                return PlaylistImportResult(imported, result.malformedEntryCount, performance)
            }
        } catch (error: CancellationException) {
            setSyncState(profileId, PlaylistSyncState.Idle)
            throw error
        } catch (error: PlaylistSyncException) {
            setSyncState(profileId, PlaylistSyncState.Failed(error.failure, error.httpStatus))
            throw error
        } catch (error: IOException) {
            val wrapped = PlaylistSyncException(PlaylistSyncFailure.NETWORK, cause = error)
            setSyncState(profileId, PlaylistSyncState.Failed(wrapped.failure))
            throw wrapped
        } catch (error: Exception) {
            val wrapped = PlaylistSyncException(PlaylistSyncFailure.IMPORT, cause = error)
            setSyncState(profileId, PlaylistSyncState.Failed(wrapped.failure))
            throw wrapped
        } finally {
            withContext(NonCancellable) { dao.clearStaging(profileId) }
        }
    }

    private suspend fun finalizeImport(
        profileId: Long,
        generation: String,
        count: Int,
    ): FinalizeTiming {
        var activationNanos = 0L
        var cleanupNanos = 0L
        database.withTransaction {
            val activationStarted = System.nanoTime()
            dao.activateStaging(profileId, generation)
            activationNanos = System.nanoTime() - activationStarted
            val cleanupStarted = System.nanoTime()
            dao.deleteInactiveChannels(profileId, generation)
            dao.markSyncSuccessful(profileId, generation, count, System.currentTimeMillis())
            dao.clearStaging(profileId)
            cleanupNanos = System.nanoTime() - cleanupStarted
        }
        return FinalizeTiming(activationNanos, cleanupNanos)
    }

    private fun setSyncState(profileId: Long, state: PlaylistSyncState) {
        mutableSyncStates.update { it + (profileId to state) }
    }

    private fun lockFor(profileId: Long): Mutex = profileLocks.getOrPut(profileId) { Mutex() }

    private fun M3uChannelDraft.toStaging(
        profileId: Long,
        generation: String,
        providerKey: String,
        streamUrl: String,
        logoUrl: String?,
        groupName: String?,
        groupOrder: Int,
        contentType: ContentType,
        playlistPosition: Int,
    ) = ChannelStagingEntity(
        profileId = profileId,
        syncGeneration = generation,
        providerKey = providerKey,
        name = name.trim(),
        normalizedName = ChannelIdentity.normalizedSearchName(name),
        streamUrl = streamUrl.trim(),
        groupName = groupName,
        groupOrder = groupOrder,
        contentType = contentType.name,
        logoUrl = logoUrl?.trim()?.takeIf(::isHttpUrl),
        tvgId = tvgId?.trim()?.takeIf(String::isNotEmpty),
        tvgName = tvgName?.trim()?.takeIf(String::isNotEmpty),
        channelNumber = channelNumber?.trim()?.takeIf(String::isNotEmpty),
        catchupType = catchupType?.trim()?.takeIf(String::isNotEmpty),
        catchupSource = catchupSource?.trim()?.takeIf(String::isNotEmpty),
        catchupDays = catchupDays,
        playlistPosition = playlistPosition,
    )

    private data class FinalizeTiming(
        val activationNanos: Long,
        val cleanupNanos: Long,
    )

    companion object {
        const val DEFAULT_BATCH_SIZE = 2_000
        const val HOME_PREVIEW_LIMIT = 14
        const val RECENT_LIVE_LIMIT = 20
        private const val HOME_FILTER_SENTINEL = "__home_filter_none__"
        private const val PLAYLIST_USER_AGENT = "TorchPlayer/1.0"
        private const val LOG_TAG = "PlaylistRefresh"

        fun isHttpUrl(value: String): Boolean = runCatching {
            val uri = URI(value)
            uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank()
        }.getOrDefault(false)
    }
}

sealed interface PlaylistSyncState {
    data object Idle : PlaylistSyncState
    data object Connecting : PlaylistSyncState
    data class Reading(val processedChannels: Int) : PlaylistSyncState
    data class UpdatingLibrary(val channelCount: Int) : PlaylistSyncState
    data class Completed(val channelCount: Int, val malformedEntries: Int) : PlaylistSyncState
    data class Failed(val failure: PlaylistSyncFailure, val httpStatus: Int? = null) : PlaylistSyncState
}

data class PlaylistImportResult(
    val channelCount: Int,
    val malformedEntryCount: Int,
    val performance: RefreshPerformance,
)

data class RefreshPerformance(
    val connectMs: Long,
    val readParseMs: Long,
    val identityAndMappingMs: Long,
    val stagingInsertMs: Long,
    val activationMs: Long,
    val staleCleanupMs: Long,
    val batchSize: Int,
)

enum class PlaylistSyncFailure {
    INVALID_NAME,
    INVALID_URL,
    SOURCE_NOT_FOUND,
    HTTP_STATUS,
    NETWORK,
    EMPTY_PLAYLIST,
    IMPORT,
}

class PlaylistSyncException(
    val failure: PlaylistSyncFailure,
    val httpStatus: Int? = null,
    cause: Throwable? = null,
) : Exception(failure.name, cause)

private fun String.toSearchLike(): String {
    val normalized = ChannelIdentity.normalizedSearchName(trim())
    if (normalized.isBlank()) return ""
    val escaped = normalized
        .replace("\\", "\\\\")
        .replace("%", "\\%")
        .replace("_", "\\_")
    return "%$escaped%"
}

private fun Long.toMillis(): Long = this / 1_000_000L

private fun resolveUrl(baseUrl: okhttp3.HttpUrl, value: String): String =
    if (value.indexOf("://") > 0) value else baseUrl.resolve(value)?.toString() ?: value
