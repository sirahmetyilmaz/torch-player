package com.recthor.torchplayer.data.repository

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.room.withTransaction
import com.recthor.torchplayer.core.security.CredentialCipher
import com.recthor.torchplayer.data.local.ContentCategoryEntity
import com.recthor.torchplayer.data.local.ContinueWatchingItem
import com.recthor.torchplayer.data.local.RecentLiveChannelItem
import com.recthor.torchplayer.data.local.EpisodeEntity
import com.recthor.torchplayer.data.local.IptvDatabase
import com.recthor.torchplayer.data.local.MovieDetailEntity
import com.recthor.torchplayer.data.local.MovieEntity
import com.recthor.torchplayer.data.local.MovieListItem
import com.recthor.torchplayer.data.local.PlaylistProfileEntity
import com.recthor.torchplayer.data.local.RecentLiveChannelEntity
import com.recthor.torchplayer.data.local.SeasonEntity
import com.recthor.torchplayer.data.local.SeriesDetailCacheEntity
import com.recthor.torchplayer.data.local.SeriesEntity
import com.recthor.torchplayer.data.local.SeriesListItem
import com.recthor.torchplayer.data.local.SourceType
import com.recthor.torchplayer.data.local.XtreamAccountEntity
import com.recthor.torchplayer.data.local.XtreamCategoryItem
import com.recthor.torchplayer.data.local.XtreamLiveEntity
import com.recthor.torchplayer.data.local.XtreamLiveListItem
import com.recthor.torchplayer.data.m3u.ChannelIdentity
import com.recthor.torchplayer.data.m3u.ContentType
import com.recthor.torchplayer.data.xtream.XtreamApiClient
import com.recthor.torchplayer.data.xtream.XtreamApiException
import com.recthor.torchplayer.data.xtream.XtreamCatalog
import com.recthor.torchplayer.data.xtream.XtreamCredentials
import com.recthor.torchplayer.data.xtream.XtreamFailure
import com.recthor.torchplayer.data.xtream.XtreamSeriesInfo
import com.recthor.torchplayer.data.xtream.XtreamStreamUrlFactory
import com.recthor.torchplayer.data.xtream.XtreamService
import com.recthor.torchplayer.data.epg.EpgCacheWriter
import com.recthor.torchplayer.data.epg.EpgPolicy
import com.recthor.torchplayer.data.epg.EpgChannelMatcher
import com.recthor.torchplayer.data.local.EpgNowNext
import com.recthor.torchplayer.data.local.EpgProgramEntity
import com.recthor.torchplayer.playback.LiveBrowseContext
import com.recthor.torchplayer.playback.LiveChannelDirection
import com.recthor.torchplayer.playback.WatchProgressPolicy
import com.recthor.torchplayer.playback.WatchProgressContentType
import com.recthor.torchplayer.data.filter.AdultContentPolicy
import com.recthor.torchplayer.data.local.NO_CATEGORY_EXCLUSIONS
import java.util.UUID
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

@OptIn(ExperimentalCoroutinesApi::class)
class XtreamRepository(
    private val database: IptvDatabase,
    private val apiClient: XtreamService,
    private val credentialCipher: CredentialCipher,
    private val hideAdultContent: StateFlow<Boolean> = MutableStateFlow(false),
    private val channelSort: StateFlow<ChannelSortOrder> = MutableStateFlow(ChannelSortOrder.ALPHABETICAL),
    /** Category ids the user chose to hide, per profile and section. */
    private val userHiddenCategories: (Long, ContentType) -> Flow<Set<String>> = { _, _ -> flowOf(emptySet()) },
) {
    private val epgWriter = EpgCacheWriter(database)
    private val dao = database.xtreamDao()
    private val profileDao = database.iptvDao()
    private val mutableSyncStates = MutableStateFlow<Map<Long, XtreamSyncStage>>(emptyMap())
    val syncStates = mutableSyncStates.asStateFlow()

    suspend fun refreshEpg(
        profileId: Long,
        force: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val profile = requireXtreamProfile(profileId)
        if (!EpgPolicy.shouldRefresh(profile.epgUpdatedAt, nowMs, force)) return false
        apiClient.withXmltvStream(requireNotNull(profile.serverUrl), credentials(profile)) { stream ->
            epgWriter.refresh(profileId, stream, nowMs)
        }
        return true
    }

    suspend fun addSource(name: String, serverUrl: String, username: String, password: String): Long {
        val normalizedName = name.trim()
        if (normalizedName.isBlank()) throw PlaylistSyncException(PlaylistSyncFailure.INVALID_NAME)
        if (username.isBlank() || password.isBlank()) throw XtreamSyncException(XtreamFailure.AUTH_REJECTED)
        val normalizedServer = XtreamApiClient.normalizeServerUrl(serverUrl)
        val credentials = XtreamCredentials(username.trim(), password)
        val account = authenticate(normalizedServer, credentials)
        return database.withTransaction {
            val profileId = profileDao.insertProfile(
                PlaylistProfileEntity(
                    name = normalizedName,
                    sourceUrl = "",
                    createdAt = System.currentTimeMillis(),
                    sourceType = SourceType.XTREAM.name,
                    serverUrl = normalizedServer,
                    usernameSecret = credentialCipher.encrypt(credentials.username),
                    passwordSecret = credentialCipher.encrypt(credentials.password),
                ),
            )
            dao.upsertAccount(account.toEntity(profileId))
            profileId
        }
    }

    suspend fun addAndSyncSource(
        name: String,
        serverUrl: String,
        username: String,
        password: String,
        onStage: (XtreamSyncStage) -> Unit,
    ): Long {
        val normalizedName = name.trim()
        if (normalizedName.isBlank()) throw PlaylistSyncException(PlaylistSyncFailure.INVALID_NAME)
        if (username.isBlank() || password.isBlank()) throw XtreamSyncException(XtreamFailure.AUTH_REJECTED)
        val normalizedServer = XtreamApiClient.normalizeServerUrl(serverUrl)
        val credentials = XtreamCredentials(username.trim(), password)
        onStage(XtreamSyncStage.ValidatingAccount)
        val account = authenticate(normalizedServer, credentials)
        val catalog = loadCatalog(normalizedServer, credentials, account, onStage)
        onStage(XtreamSyncStage.UpdatingLibrary)
        val profileId = database.withTransaction {
            val id = profileDao.insertProfile(
                PlaylistProfileEntity(
                    name = normalizedName,
                    sourceUrl = "",
                    createdAt = System.currentTimeMillis(),
                    sourceType = SourceType.XTREAM.name,
                    serverUrl = normalizedServer,
                    usernameSecret = credentialCipher.encrypt(credentials.username),
                    passwordSecret = credentialCipher.encrypt(credentials.password),
                ),
            )
            activateCatalogInTransaction(id, catalog)
            id
        }
        onStage(XtreamSyncStage.Completed)
        runCatching { refreshEpg(profileId, force = true) }
        return profileId
    }

    suspend fun updateSource(profileId: Long, name: String, serverUrl: String, username: String?, password: String?) {
        val profile = requireXtreamProfile(profileId)
        val existingCredentials = credentials(profile)
        val credentials = XtreamCredentials(
            username?.trim()?.takeIf(String::isNotEmpty) ?: existingCredentials.username,
            password?.takeIf(String::isNotEmpty) ?: existingCredentials.password,
        )
        if (name.isBlank()) throw PlaylistSyncException(PlaylistSyncFailure.INVALID_NAME)
        val normalizedServer = XtreamApiClient.normalizeServerUrl(serverUrl)
        val account = authenticate(normalizedServer, credentials)
        database.withTransaction {
            profileDao.updateProfile(
                profile.copy(
                    name = name.trim(),
                    serverUrl = normalizedServer,
                    usernameSecret = credentialCipher.encrypt(credentials.username),
                    passwordSecret = credentialCipher.encrypt(credentials.password),
                ),
            )
            dao.upsertAccount(account.toEntity(profileId))
        }
    }

    suspend fun updateAndSyncSource(
        profileId: Long,
        name: String,
        serverUrl: String,
        username: String?,
        password: String?,
        onStage: (XtreamSyncStage) -> Unit,
    ) {
        val profile = requireXtreamProfile(profileId)
        val existingCredentials = credentials(profile)
        val nextCredentials = XtreamCredentials(
            username?.trim()?.takeIf(String::isNotEmpty) ?: existingCredentials.username,
            password?.takeIf(String::isNotEmpty) ?: existingCredentials.password,
        )
        if (name.isBlank()) throw PlaylistSyncException(PlaylistSyncFailure.INVALID_NAME)
        val normalizedServer = XtreamApiClient.normalizeServerUrl(serverUrl)
        onStage(XtreamSyncStage.ValidatingAccount)
        val account = authenticate(normalizedServer, nextCredentials)
        val catalog = loadCatalog(normalizedServer, nextCredentials, account, onStage)
        onStage(XtreamSyncStage.UpdatingLibrary)
        database.withTransaction {
            profileDao.updateProfile(
                profile.copy(
                    name = name.trim(),
                    serverUrl = normalizedServer,
                    usernameSecret = credentialCipher.encrypt(nextCredentials.username),
                    passwordSecret = credentialCipher.encrypt(nextCredentials.password),
                ),
            )
            activateCatalogInTransaction(profileId, catalog)
        }
        onStage(XtreamSyncStage.Completed)
        runCatching { refreshEpg(profileId, force = true) }
    }

    suspend fun refresh(profileId: Long, onStage: (XtreamSyncStage) -> Unit): XtreamSyncResult = try {
        refreshInternal(profileId, onStage)
    } catch (error: XtreamSyncException) {
        val failed = XtreamSyncStage.Failed(error.failure)
        mutableSyncStates.update { it + (profileId to failed) }
        onStage(failed)
        throw error
    }

    private suspend fun refreshInternal(
        profileId: Long,
        onStage: (XtreamSyncStage) -> Unit,
    ): XtreamSyncResult {
        val profile = requireXtreamProfile(profileId)
        val credentials = credentials(profile)
        fun stage(value: XtreamSyncStage) {
            mutableSyncStates.update { it + (profileId to value) }
            onStage(value)
        }
        stage(XtreamSyncStage.ValidatingAccount)
        val account = authenticate(requireNotNull(profile.serverUrl), credentials)
        val catalog = loadCatalog(requireNotNull(profile.serverUrl), credentials, account, ::stage)
        stage(XtreamSyncStage.UpdatingLibrary)
        activateCatalog(profileId, catalog)
        runCatching { refreshEpg(profileId, force = true) }
        stage(XtreamSyncStage.Completed)
        return XtreamSyncResult(catalog.liveStreams.size, catalog.movies.size, catalog.series.size)
    }

    private suspend fun activateCatalog(profileId: Long, catalog: XtreamCatalog) {
        val generation = UUID.randomUUID().toString()
        database.withTransaction { activateCatalogInTransaction(profileId, catalog, generation) }
    }

    private suspend fun activateCatalogInTransaction(
        profileId: Long,
        catalog: XtreamCatalog,
        generation: String = UUID.randomUUID().toString(),
    ) {
        dao.upsertAccount(catalog.account.toEntity(profileId))
        dao.upsertCategories(
                buildList {
                    addAll(catalog.liveCategories.toEntities(profileId, ContentType.LIVE, generation))
                    addAll(catalog.movieCategories.toEntities(profileId, ContentType.MOVIE, generation))
                    addAll(catalog.seriesCategories.toEntities(profileId, ContentType.SERIES, generation))
                },
        )
        dao.upsertLive(catalog.liveStreams.map { stream ->
                XtreamLiveEntity(
                    profileId, stream.providerStreamId, stream.name, normalize(stream.name),
                    stream.providerCategoryId, stream.streamIcon, stream.epgChannelId, stream.channelNumber,
                    stream.addedAt, stream.tvArchive, stream.tvArchiveDuration, stream.customSid,
                    stream.directSource, stream.containerExtension, generation,
                )
        })
        dao.upsertMovies(catalog.movies.map { movie ->
                MovieEntity(
                    profileId, movie.providerStreamId, movie.name, normalize(movie.name),
                    movie.providerCategoryId, movie.streamIcon, movie.containerExtension, movie.addedAt,
                    movie.rating, movie.rating5Based, movie.directSource, generation,
                )
        })
        dao.upsertSeries(catalog.series.map { series ->
                SeriesEntity(
                    profileId, series.providerSeriesId, series.name, normalize(series.name),
                    series.providerCategoryId, series.cover, series.plot, series.cast, series.director,
                    series.genre, series.releaseDate, series.rating, series.backdrop, series.lastModified,
                    series.tmdbId, series.youtubeTrailer, generation,
                )
        })
        dao.deleteStaleCategories(profileId, generation)
        dao.deleteStaleLive(profileId, generation)
        dao.deleteStaleMovies(profileId, generation)
        dao.deleteStaleSeries(profileId, generation)
        profileDao.markSyncSuccessful(
                profileId,
                generation,
                catalog.liveStreams.size + catalog.movies.size + catalog.series.size,
                System.currentTimeMillis(),
        )
    }

    private suspend fun loadCatalog(
        serverUrl: String,
        credentials: XtreamCredentials,
        account: com.recthor.torchplayer.data.xtream.XtreamAccount,
        onStage: (XtreamSyncStage) -> Unit,
    ): XtreamCatalog {
        onStage(XtreamSyncStage.LoadingCategories)
        val catalog = try {
            apiClient.fetchCatalog(serverUrl, credentials, account)
        } catch (error: XtreamApiException) {
            throw XtreamSyncException(error.failure, error)
        }
        onStage(XtreamSyncStage.LoadingLive(catalog.liveStreams.size))
        onStage(XtreamSyncStage.LoadingMovies(catalog.movies.size))
        onStage(XtreamSyncStage.LoadingSeries(catalog.series.size))
        return catalog
    }

    fun pagedLive(
        profileId: Long,
        categoryId: String?,
        search: String,
        favorites: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): Flow<PagingData<XtreamLiveListItem>> =
        combine(adultCategoryIds(profileId, ContentType.LIVE), channelSort) { excluded, sort -> excluded to sort }
            .flatMapLatest { (excluded, sort) ->
                Pager(pagingConfig) {
                    dao.pagingLive(
                        profileId, categoryId, search.toSearchLike(), favorites, nowMs, excluded, sort.isAlphabetical,
                    )
                }.flow
            }

    fun pagedMovies(
        profileId: Long,
        categoryId: String?,
        search: String,
        favorites: Boolean,
        recentlyAdded: Boolean = false,
    ): Flow<PagingData<MovieListItem>> = adultCategoryIds(profileId, ContentType.MOVIE).flatMapLatest { excluded ->
        Pager(pagingConfig) {
            dao.pagingMovies(profileId, categoryId, search.toSearchLike(), favorites, recentlyAdded, excluded)
        }.flow
    }

    fun pagedSeries(
        profileId: Long,
        categoryId: String?,
        search: String,
        favorites: Boolean,
        recentlyAdded: Boolean = false,
    ): Flow<PagingData<SeriesListItem>> = adultCategoryIds(profileId, ContentType.SERIES).flatMapLatest { excluded ->
        Pager(pagingConfig) {
            dao.pagingSeries(profileId, categoryId, search.toSearchLike(), favorites, recentlyAdded, excluded)
        }.flow
    }

    /** Categories visible to the user; adult categories are dropped while the +18 filter is on. */
    fun categories(profileId: Long, type: ContentType): Flow<List<XtreamCategoryItem>> =
        combine(allCategories(profileId, type), hideAdultContent) { categories, hideAdult ->
            if (hideAdult) categories.filterNot { AdultContentPolicy.isAdultCategory(it.name) } else categories
        }

    private fun allCategories(profileId: Long, type: ContentType): Flow<List<XtreamCategoryItem>> = when (type) {
        ContentType.LIVE -> dao.observeLiveCategories(profileId)
        ContentType.MOVIE -> dao.observeMovieCategories(profileId)
        ContentType.SERIES -> dao.observeSeriesCategories(profileId)
        ContentType.UNKNOWN -> error("UNKNOWN has no Xtream category endpoint")
    }

    /**
     * Provider category ids to exclude from every list: +18 categories while that filter is on,
     * plus the categories the user hid. A sentinel-only list when nothing is excluded.
     */
    private fun adultCategoryIds(profileId: Long, type: ContentType): Flow<List<String>> =
        combine(adultOnlyCategoryIds(profileId, type), userHiddenCategories(profileId, type)) { adult, hidden ->
            mergeExclusions(adult, hidden)
        }.distinctUntilChanged()

    private fun adultOnlyCategoryIds(profileId: Long, type: ContentType): Flow<List<String>> =
        hideAdultContent.flatMapLatest { hideAdult ->
            if (!hideAdult) {
                flowOf(NO_CATEGORY_EXCLUSIONS)
            } else {
                allCategories(profileId, type).map { categories ->
                    categories.filter { AdultContentPolicy.isAdultCategory(it.name) }
                        .map { it.providerCategoryId }
                        .ifEmpty { NO_CATEGORY_EXCLUSIONS }
                }
            }
        }.distinctUntilChanged()

    fun count(
        profileId: Long,
        type: ContentType,
        categoryId: String?,
        favorites: Boolean = false,
        recentlyAdded: Boolean = false,
    ): Flow<Int> = adultCategoryIds(profileId, type).flatMapLatest { excluded ->
        when (type) {
            ContentType.LIVE -> dao.observeLiveCount(profileId, categoryId, favorites, excluded)
            ContentType.MOVIE -> dao.observeMovieCount(profileId, categoryId, favorites, recentlyAdded, excluded)
            ContentType.SERIES -> dao.observeSeriesCount(profileId, categoryId, favorites, recentlyAdded, excluded)
            ContentType.UNKNOWN -> error("UNKNOWN has no Xtream catalog")
        }
    }

    fun observeAccount(profileId: Long) = dao.observeAccount(profileId)
    suspend fun getLiveChannel(profileId: Long, streamId: Long): XtreamLiveEntity? =
        dao.getLive(profileId, streamId)
    fun observeLiveEpg(profileId: Long, streamId: Long, nowMs: Long): Flow<EpgNowNext?> = flow {
        emitAll(database.epgDao().observeNowNext(profileId, guideChannelId(dao.getLive(profileId, streamId), streamId), nowMs))
    }

    /** EPG key of a live stream: its XMLTV id, or a per-stream key for listings fetched one by one. */
    private fun guideChannelId(live: XtreamLiveEntity?, streamId: Long): String =
        EpgChannelMatcher.xtream(live?.epgChannelId) ?: "$SHORT_EPG_PREFIX$streamId"

    private val shortEpgAttempts = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * Fills a guide row from the provider's per-stream EPG when the XMLTV file has nothing for it
     * (missing or mismatched epg_channel_id, or an XMLTV download that failed). Tried at most once
     * every [SHORT_EPG_RETRY_MS] per stream.
     */
    suspend fun ensureGuide(profileId: Long, streamId: Long, fromMs: Long, toMs: Long, nowMs: Long = System.currentTimeMillis()) {
        val key = "$profileId:$streamId"
        val last = shortEpgAttempts[key]
        if (last != null && nowMs - last < SHORT_EPG_RETRY_MS) return
        val epgDao = database.epgDao()
        val live = dao.getLive(profileId, streamId) ?: return
        val channelId = guideChannelId(live, streamId)
        if (epgDao.countInRange(profileId, channelId, fromMs, toMs) > 0) return
        shortEpgAttempts[key] = nowMs
        val profile = requireXtreamProfile(profileId)
        val listings = runCatching {
            apiClient.fetchShortEpg(requireNotNull(profile.serverUrl), credentials(profile), streamId, SHORT_EPG_LIMIT)
        }.getOrDefault(emptyList())
        if (listings.isEmpty()) return
        epgDao.upsertPrograms(
            listings.map { EpgProgramEntity(profileId, channelId, it.startMs, it.endMs, it.title, null, it.description) },
        )
    }
    fun observeLivePreview(
        profileId: Long,
        favorites: Boolean = false,
        limit: Int = HOME_PREVIEW_LIMIT,
        excludedCategoryIds: List<String> = emptyList(),
        excludeGermanTitlePrefixes: Boolean = false,
    ): Flow<List<XtreamLiveListItem>> {
        require(limit in 1..50)
        return withAdultExclusions(profileId, ContentType.LIVE, excludedCategoryIds).flatMapLatest { excluded ->
            dao.observeLivePreview(profileId, favorites, excluded, excludeGermanTitlePrefixes, limit)
        }
    }
    fun observeMoviePreview(
        profileId: Long,
        limit: Int = HOME_PREVIEW_LIMIT,
        excludedCategoryIds: List<String> = emptyList(),
        excludeGermanTitlePrefixes: Boolean = false,
    ): Flow<List<MovieListItem>> {
        require(limit in 1..50)
        return withAdultExclusions(profileId, ContentType.MOVIE, excludedCategoryIds).flatMapLatest { excluded ->
            dao.observeMoviePreview(profileId, excluded, excludeGermanTitlePrefixes, limit)
        }
    }
    fun observeSeriesPreview(
        profileId: Long,
        limit: Int = HOME_PREVIEW_LIMIT,
        excludedCategoryIds: List<String> = emptyList(),
        excludeGermanTitlePrefixes: Boolean = false,
    ): Flow<List<SeriesListItem>> {
        require(limit in 1..50)
        return withAdultExclusions(profileId, ContentType.SERIES, excludedCategoryIds).flatMapLatest { excluded ->
            dao.observeSeriesPreview(profileId, excluded, excludeGermanTitlePrefixes, limit)
        }
    }

    /** Favorited movies for the "My list" rail. */
    fun observeFavoriteMovies(profileId: Long, limit: Int = HOME_PREVIEW_LIMIT): Flow<List<MovieListItem>> =
        adultCategoryIds(profileId, ContentType.MOVIE).flatMapLatest { dao.observeFavoriteMovies(profileId, it, limit) }

    /** Favorited series for the "My list" rail. */
    fun observeFavoriteSeries(profileId: Long, limit: Int = HOME_PREVIEW_LIMIT): Flow<List<SeriesListItem>> =
        adultCategoryIds(profileId, ContentType.SERIES).flatMapLatest { dao.observeFavoriteSeries(profileId, it, limit) }

    private fun withAdultExclusions(
        profileId: Long,
        type: ContentType,
        excludedCategoryIds: List<String>,
    ): Flow<List<String>> = adultCategoryIds(profileId, type).map { adult ->
        (excludedCategoryIds + adult).distinct().ifEmpty { listOf(HOME_FILTER_SENTINEL) }
    }
    fun observeFavorite(profileId: Long, type: ContentType, contentId: Long) =
        dao.observeContentUserState(profileId, type.name, contentId)
    fun observeWatchProgress(profileId: Long, type: WatchProgressContentType, contentId: Long) =
        dao.observeWatchProgress(profileId, type.name, contentId)
    fun observeContinueWatching(profileId: Long, limit: Int = HOME_PREVIEW_LIMIT): Flow<List<ContinueWatchingItem>> {
        require(limit in 1..50)
        return combine(
            adultCategoryIds(profileId, ContentType.MOVIE),
            adultCategoryIds(profileId, ContentType.SERIES),
        ) { movies, series -> movies to series }
            .flatMapLatest { (movies, series) ->
                dao.observeContinueWatching(
                    profileId,
                    WatchProgressPolicy.MIN_MEANINGFUL_POSITION_MS,
                    limit,
                    movies,
                    series,
                )
            }
    }
    fun observeRecentLiveChannels(profileId: Long, limit: Int = RECENT_LIVE_LIMIT): Flow<List<RecentLiveChannelItem>> {
        require(limit in 1..RECENT_LIVE_LIMIT)
        return adultCategoryIds(profileId, ContentType.LIVE).flatMapLatest { excluded ->
            dao.observeRecentXtreamLiveChannels(profileId, limit, excluded)
        }
    }
    fun observeMovie(profileId: Long, streamId: Long) = dao.observeMovie(profileId, streamId)
    fun observeMovieDetail(profileId: Long, streamId: Long) = dao.observeMovieDetail(profileId, streamId)
    fun observeSeries(profileId: Long, seriesId: Long) = dao.observeSeries(profileId, seriesId)
    fun observeSeasons(profileId: Long, seriesId: Long) = dao.observeSeasons(profileId, seriesId)
    fun observeEpisodes(profileId: Long, seriesId: Long, seasonNumber: Int?) =
        dao.observeEpisodes(profileId, seriesId, seasonNumber)
    fun observeEpisodesWithProgress(profileId: Long, seriesId: Long, seasonNumber: Int?) =
        dao.observeEpisodesWithProgress(profileId, seriesId, seasonNumber)

    suspend fun ensureMovieDetail(profileId: Long, streamId: Long, force: Boolean = false) {
        if (!force && dao.getMovieDetail(profileId, streamId) != null) return
        val profile = requireXtreamProfile(profileId)
        val detail = try {
            apiClient.fetchMovieDetail(requireNotNull(profile.serverUrl), credentials(profile), streamId)
        } catch (error: XtreamApiException) {
            throw XtreamSyncException(error.failure, error)
        }
        dao.upsertMovieDetail(
            MovieDetailEntity(
                profileId, streamId, detail.plot, detail.cast, detail.director, detail.genre,
                detail.releaseDate, detail.duration, detail.durationSeconds, detail.youtubeTrailer,
                detail.backdrop, detail.tmdbId, System.currentTimeMillis(),
            ),
        )
    }

    suspend fun ensureSeriesDetail(profileId: Long, seriesId: Long, force: Boolean = false) {
        if (!force && dao.getSeriesDetailCache(profileId, seriesId) != null) return
        val profile = requireXtreamProfile(profileId)
        val info = try {
            apiClient.fetchSeriesInfo(requireNotNull(profile.serverUrl), credentials(profile), seriesId)
        } catch (error: XtreamApiException) {
            throw XtreamSyncException(error.failure, error)
        }
        cacheSeriesInfo(profileId, seriesId, info)
    }

    private suspend fun cacheSeriesInfo(profileId: Long, seriesId: Long, info: XtreamSeriesInfo) {
        database.withTransaction {
            dao.deleteEpisodes(profileId, seriesId)
            dao.deleteSeasons(profileId, seriesId)
            dao.upsertSeasons(info.seasons.map {
                SeasonEntity(profileId, seriesId, it.seasonNumber, it.name, it.episodeCount, it.sortOrder)
            })
            dao.upsertEpisodes(info.episodes.map {
                EpisodeEntity(
                    profileId, it.providerEpisodeId, seriesId, it.seasonNumber, it.episodeNumber,
                    it.title, it.containerExtension, it.duration, it.durationSeconds, it.directSource,
                    it.image, it.rating, it.releaseDate, it.plot, it.sortOrder,
                )
            })
            dao.upsertSeriesDetailCache(SeriesDetailCacheEntity(profileId, seriesId, System.currentTimeMillis()))
        }
    }

    suspend fun toggleFavorite(profileId: Long, type: ContentType, contentId: Long, favorite: Boolean) {
        dao.setFavoritePreservingProgress(profileId, type.name, contentId, favorite, System.currentTimeMillis())
    }

    suspend fun saveWatchProgress(
        profileId: Long,
        type: WatchProgressContentType,
        contentId: Long,
        positionMs: Long,
        durationMs: Long?,
    ) {
        if (!WatchProgressPolicy.isMeaningful(positionMs, durationMs)) return
        val now = System.currentTimeMillis()
        dao.saveWatchProgress(
            profileId,
            type.name,
            contentId,
            positionMs.coerceAtLeast(0L),
            durationMs?.takeIf { it > 0L },
            now,
            WatchProgressPolicy.isCompleted(positionMs, durationMs),
            now,
        )
    }

    suspend fun resetWatchProgress(profileId: Long, type: WatchProgressContentType, contentId: Long) =
        dao.resetWatchProgress(profileId, type.name, contentId, System.currentTimeMillis())

    suspend fun dismissContinueWatching(profileId: Long, type: WatchProgressContentType, contentId: Long) =
        dao.dismissWatchProgress(profileId, type.name, contentId, System.currentTimeMillis())

    suspend fun recordRecentLiveChannel(profileId: Long, streamId: Long) {
        database.withTransaction {
            profileDao.upsertRecentLiveChannel(
                RecentLiveChannelEntity(profileId, streamId.toString(), System.currentTimeMillis()),
            )
            profileDao.trimRecentLiveChannels(profileId, RECENT_LIVE_LIMIT)
        }
    }

    suspend fun removeRecentLiveChannel(profileId: Long, streamId: Long) {
        profileDao.deleteRecentLiveChannel(profileId, streamId.toString())
    }

    /** EPG title of the program starting at [startMs] on a stream, if cached. */
    suspend fun programTitle(profileId: Long, streamId: Long, startMs: Long): String? =
        database.epgDao().program(profileId, guideChannelId(dao.getLive(profileId, streamId), streamId), startMs)?.title

    /** Days the provider keeps this channel's archive, or null when it has none. */
    suspend fun catchupDays(profileId: Long, streamId: Long): Int? =
        dao.getLive(profileId, streamId)?.takeIf { it.tvArchive }?.let { (it.tvArchiveDuration ?: 0).takeIf { days -> days > 0 } ?: 1 }

    suspend fun catchupPlayback(profileId: Long, streamId: Long, window: com.recthor.torchplayer.playback.CatchupWindow): XtreamPlayback {
        val profile = requireXtreamProfile(profileId)
        val stream = requireNotNull(dao.getLive(profileId, streamId))
        return XtreamPlayback(
            title = stream.name,
            url = com.recthor.torchplayer.playback.CatchupUrls.xtream(
                requireNotNull(profile.serverUrl), credentials(profile), streamId, window, dao.getAccount(profileId)?.serverTimezone,
            ),
            containerExtension = "ts",
            artworkUrl = stream.streamIcon,
        )
    }

    suspend fun livePlayback(profileId: Long, streamId: Long): XtreamPlayback {
        val profile = requireXtreamProfile(profileId)
        val stream = requireNotNull(dao.getLive(profileId, streamId))
        val account = dao.getAccount(profileId)
        return XtreamPlayback(
            title = stream.name,
            url = XtreamStreamUrlFactory.live(
                requireNotNull(profile.serverUrl), credentials(profile), streamId,
                account?.allowedOutputFormats?.split(',').orEmpty(), stream.directSource,
            ),
            containerExtension = stream.containerExtension ?: if (stream.directSource == null) {
                XtreamStreamUrlFactory.selectLiveExtension(
                    account?.allowedOutputFormats?.split(',').orEmpty(),
                )
            } else {
                null
            },
            artworkUrl = stream.streamIcon,
        )
    }

    /** Programs of one live stream overlapping the guide window. */
    fun observeGuide(profileId: Long, streamId: Long, fromMs: Long, toMs: Long): Flow<List<EpgProgramEntity>> = flow {
        val channelId = guideChannelId(dao.getLive(profileId, streamId), streamId)
        emitAll(database.epgDao().observeRange(profileId, channelId, fromMs, toMs))
    }

    /** Channel typed on the remote: the provider number first, else the n-th channel in provider order. */
    suspend fun liveByNumber(profileId: Long, number: Int): XtreamLiveEntity? {
        if (number < 1) return null
        val excluded = adultCategoryIds(profileId, ContentType.LIVE).first()
        return dao.liveByNumber(profileId, number, excluded) ?: dao.liveAtIndex(profileId, number - 1, excluded)
    }

    suspend fun adjacentLive(
        profileId: Long,
        streamId: Long,
        context: LiveBrowseContext,
        direction: LiveChannelDirection,
    ): XtreamLiveEntity? {
        val current = dao.getLive(profileId, streamId) ?: return null
        val excluded = adultCategoryIds(profileId, ContentType.LIVE).first()
        val alphabetical = channelSort.value.isAlphabetical
        val currentKey = if (alphabetical) 0L else current.channelNumber?.toLong() ?: UNORDERED_POSITION
        return when (direction) {
            LiveChannelDirection.PREVIOUS -> dao.previousLive(
                profileId,
                current.providerStreamId,
                current.normalizedName,
                context.categoryKey,
                context.favorites,
                excluded,
                alphabetical,
                currentKey,
            )
            LiveChannelDirection.NEXT -> dao.nextLive(
                profileId,
                current.providerStreamId,
                current.normalizedName,
                context.categoryKey,
                context.favorites,
                excluded,
                alphabetical,
                currentKey,
            )
        }
    }

    suspend fun moviePlayback(profileId: Long, streamId: Long): XtreamPlayback {
        val profile = requireXtreamProfile(profileId)
        val movie = requireNotNull(dao.getMovie(profileId, streamId))
        return XtreamPlayback(
            movie.name,
            XtreamStreamUrlFactory.movie(
                requireNotNull(profile.serverUrl), credentials(profile), streamId,
                movie.containerExtension, movie.directSource,
            ),
            containerExtension = movie.containerExtension,
            artworkUrl = movie.streamIcon,
        )
    }

    suspend fun episodePlayback(profileId: Long, episodeId: Long): XtreamPlayback {
        val profile = requireXtreamProfile(profileId)
        val episode = requireNotNull(dao.getEpisode(profileId, episodeId))
        val series = dao.getSeries(profileId, episode.providerSeriesId)
        return XtreamPlayback(
            episode.title,
            XtreamStreamUrlFactory.episode(
                requireNotNull(profile.serverUrl), credentials(profile), episodeId,
                episode.containerExtension, episode.directSource,
            ),
            containerExtension = episode.containerExtension,
            artworkUrl = episode.image ?: series?.cover,
            seriesTitle = series?.name,
            seasonNumber = episode.seasonNumber,
            episodeNumber = episode.episodeNumber,
        )
    }

    suspend fun episodeNeighbors(profileId: Long, episodeId: Long): EpisodeNeighbors {
        val episode = requireNotNull(dao.getEpisode(profileId, episodeId))
        return EpisodeNeighbors(
            previousEpisodeId = dao.getPreviousEpisodeId(
                profileId,
                episode.providerSeriesId,
                episode.seasonNumber,
                episode.sortOrder,
            ),
            nextEpisodeId = dao.getNextEpisodeId(
                profileId,
                episode.providerSeriesId,
                episode.seasonNumber,
                episode.sortOrder,
            ),
        )
    }

    suspend fun episodeSeriesId(profileId: Long, episodeId: Long): Long? =
        dao.getEpisode(profileId, episodeId)?.providerSeriesId

    private suspend fun authenticate(server: String, credentials: XtreamCredentials) = try {
        apiClient.authenticate(server, credentials)
    } catch (error: XtreamApiException) {
        throw XtreamSyncException(error.failure, error)
    }

    private suspend fun requireXtreamProfile(profileId: Long): PlaylistProfileEntity =
        profileDao.getProfile(profileId)?.takeIf { it.sourceType == SourceType.XTREAM.name }
            ?: throw PlaylistSyncException(PlaylistSyncFailure.SOURCE_NOT_FOUND)

    private fun credentials(profile: PlaylistProfileEntity): XtreamCredentials = XtreamCredentials(
        credentialCipher.decrypt(requireNotNull(profile.usernameSecret)),
        credentialCipher.decrypt(requireNotNull(profile.passwordSecret)),
    )

    private fun com.recthor.torchplayer.data.xtream.XtreamAccount.toEntity(profileId: Long) = XtreamAccountEntity(
        profileId, status, expiresAt, createdAt, activeConnections, maxConnections, serverTimezone,
        allowedOutputFormats.joinToString(","),
    )

    private fun List<com.recthor.torchplayer.data.xtream.XtreamCategory>.toEntities(
        profileId: Long,
        type: ContentType,
        generation: String,
    ) = mapIndexed { index, category ->
        ContentCategoryEntity(profileId, type.name, category.providerCategoryId, category.name, index, generation)
    }

    private fun normalize(value: String) = ChannelIdentity.normalizedSearchName(value)

    private fun String.toSearchLike(): String {
        val normalized = normalize(trim())
        if (normalized.isBlank()) return ""
        return "%" + normalized
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_") + "%"
    }

    private companion object {
        const val SHORT_EPG_PREFIX = "xs:"
        const val SHORT_EPG_LIMIT = 16
        const val SHORT_EPG_RETRY_MS = 30L * 60L * 1_000L
        const val HOME_PREVIEW_LIMIT = 14
        const val RECENT_LIVE_LIMIT = 20
        const val HOME_FILTER_SENTINEL = "__home_filter_none__"
        val pagingConfig = PagingConfig(pageSize = 60, prefetchDistance = 20, enablePlaceholders = false)
    }
}

data class XtreamPlayback(
    val title: String,
    val url: String,
    val containerExtension: String? = null,
    val artworkUrl: String? = null,
    val seriesTitle: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
)

data class EpisodeNeighbors(val previousEpisodeId: Long?, val nextEpisodeId: Long?)
data class XtreamSyncResult(val liveCount: Int, val movieCount: Int, val seriesCount: Int)

sealed interface XtreamSyncStage {
    data object ValidatingAccount : XtreamSyncStage
    data object LoadingCategories : XtreamSyncStage
    data class LoadingLive(val count: Int) : XtreamSyncStage
    data class LoadingMovies(val count: Int) : XtreamSyncStage
    data class LoadingSeries(val count: Int) : XtreamSyncStage
    data object UpdatingLibrary : XtreamSyncStage
    data object Completed : XtreamSyncStage
    data class Failed(val failure: XtreamFailure) : XtreamSyncStage
}

class XtreamSyncException(val failure: XtreamFailure, cause: Throwable? = null) : Exception(failure.name, cause)
