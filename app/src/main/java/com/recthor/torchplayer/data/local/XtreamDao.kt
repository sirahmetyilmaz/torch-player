package com.recthor.torchplayer.data.local

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Placeholder for "exclude nothing" in `NOT IN (:list)` filters (an empty list is not portable SQL). */
val NO_CATEGORY_EXCLUSIONS: List<String> = listOf("__no_category_exclusion__")

@Dao
interface XtreamDao {
    @Upsert suspend fun upsertAccount(account: XtreamAccountEntity)
    @Upsert suspend fun upsertCategories(categories: List<ContentCategoryEntity>)
    @Upsert suspend fun upsertLive(streams: List<XtreamLiveEntity>)
    @Upsert suspend fun upsertMovies(movies: List<MovieEntity>)
    @Upsert suspend fun upsertSeries(series: List<SeriesEntity>)
    @Upsert suspend fun upsertMovieDetail(detail: MovieDetailEntity)
    @Upsert suspend fun upsertSeriesDetailCache(cache: SeriesDetailCacheEntity)
    @Upsert suspend fun upsertSeasons(seasons: List<SeasonEntity>)
    @Upsert suspend fun upsertEpisodes(episodes: List<EpisodeEntity>)
    @Query(
        """
        INSERT INTO content_user_states(
            profile_id, content_type, provider_content_id, is_favorite, updated_at,
            position_ms, duration_ms, last_watched_at, is_completed, is_dismissed
        ) VALUES (:profileId, :contentType, :contentId, :favorite, :updatedAt, 0, NULL, NULL, 0, 0)
        ON CONFLICT(profile_id, content_type, provider_content_id) DO UPDATE SET
            is_favorite = excluded.is_favorite,
            updated_at = excluded.updated_at
        """,
    )
    suspend fun setFavoritePreservingProgress(
        profileId: Long,
        contentType: String,
        contentId: Long,
        favorite: Boolean,
        updatedAt: Long,
    )

    @Query(
        """
        INSERT INTO content_user_states(
            profile_id, content_type, provider_content_id, is_favorite, updated_at,
            position_ms, duration_ms, last_watched_at, is_completed, is_dismissed
        ) VALUES (:profileId, :contentType, :contentId, 0, :updatedAt, :positionMs, :durationMs, :lastWatchedAt, :completed, 0)
        ON CONFLICT(profile_id, content_type, provider_content_id) DO UPDATE SET
            updated_at = excluded.updated_at,
            position_ms = excluded.position_ms,
            duration_ms = excluded.duration_ms,
            last_watched_at = excluded.last_watched_at,
            is_completed = excluded.is_completed,
            is_dismissed = 0
        """,
    )
    suspend fun saveWatchProgress(
        profileId: Long,
        contentType: String,
        contentId: Long,
        positionMs: Long,
        durationMs: Long?,
        lastWatchedAt: Long,
        completed: Boolean,
        updatedAt: Long,
    )

    @Query(
        """
        UPDATE content_user_states
        SET is_dismissed = 1, updated_at = :updatedAt
        WHERE profile_id = :profileId AND content_type = :contentType AND provider_content_id = :contentId
        """,
    )
    suspend fun dismissWatchProgress(profileId: Long, contentType: String, contentId: Long, updatedAt: Long)

    @Query(
        """
        UPDATE content_user_states
        SET position_ms = 0, duration_ms = NULL, last_watched_at = NULL, is_completed = 0, is_dismissed = 0,
            updated_at = :updatedAt
        WHERE profile_id = :profileId AND content_type = :contentType AND provider_content_id = :contentId
        """,
    )
    suspend fun resetWatchProgress(profileId: Long, contentType: String, contentId: Long, updatedAt: Long)

    @Query("DELETE FROM content_categories WHERE profile_id = :profileId AND sync_generation != :generation")
    suspend fun deleteStaleCategories(profileId: Long, generation: String)

    @Query("DELETE FROM xtream_live WHERE profile_id = :profileId AND sync_generation != :generation")
    suspend fun deleteStaleLive(profileId: Long, generation: String)

    @Query("DELETE FROM movies WHERE profile_id = :profileId AND sync_generation != :generation")
    suspend fun deleteStaleMovies(profileId: Long, generation: String)

    @Query("DELETE FROM series WHERE profile_id = :profileId AND sync_generation != :generation")
    suspend fun deleteStaleSeries(profileId: Long, generation: String)

    @Query("SELECT * FROM xtream_accounts WHERE profile_id = :profileId")
    suspend fun getAccount(profileId: Long): XtreamAccountEntity?

    @Query(
        """
        SELECT * FROM content_user_states
        WHERE profile_id = :profileId AND content_type = :contentType
          AND provider_content_id = :contentId
        """,
    )
    fun observeContentUserState(
        profileId: Long,
        contentType: String,
        contentId: Long,
    ): Flow<ContentUserStateEntity?>

    @Query("SELECT * FROM xtream_accounts WHERE profile_id = :profileId")
    fun observeAccount(profileId: Long): Flow<XtreamAccountEntity?>

    @Query(
        """
        SELECT l.provider_stream_id, l.name, l.stream_icon,
               COALESCE(u.is_favorite, 0) AS is_favorite,
               cur.title AS current_program_title,
               cur.start_time AS current_program_start,
               cur.end_time AS current_program_end,
               nxt.title AS next_program_title,
               nxt.start_time AS next_program_start
        FROM xtream_live l
        LEFT JOIN content_user_states u
          ON u.profile_id = l.profile_id AND u.content_type = 'LIVE'
         AND u.provider_content_id = l.provider_stream_id
        LEFT JOIN epg_programs cur
          ON cur.profile_id = l.profile_id AND cur.channel_id = l.epg_channel_id
         AND cur.start_time = (
             SELECT MAX(cp.start_time) FROM epg_programs cp
             WHERE cp.profile_id = l.profile_id AND cp.channel_id = l.epg_channel_id
               AND cp.start_time <= :nowMs AND cp.end_time > :nowMs
         )
        LEFT JOIN epg_programs nxt
          ON nxt.profile_id = l.profile_id AND nxt.channel_id = l.epg_channel_id
         AND nxt.start_time = (
             SELECT MIN(np.start_time) FROM epg_programs np
             WHERE np.profile_id = l.profile_id AND np.channel_id = l.epg_channel_id
               AND np.start_time >= COALESCE(cur.end_time, :nowMs)
         )
        WHERE l.profile_id = :profileId
          AND (:categoryId IS NULL OR l.provider_category_id = :categoryId)
          AND (:favoriteOnly = 0 OR COALESCE(u.is_favorite, 0) = 1)
          AND (:searchLike = '' OR l.normalized_name LIKE :searchLike ESCAPE '\')
          AND (l.provider_category_id IS NULL OR l.provider_category_id NOT IN (:excludedCategoryIds))
        ORDER BY CASE WHEN :alphabetical = 1 THEN 0 ELSE COALESCE(l.channel_number, 2147483647) END,
                 l.normalized_name, l.provider_stream_id
        """,
    )
    fun pagingLive(
        profileId: Long,
        categoryId: String?,
        searchLike: String,
        favoriteOnly: Boolean,
        nowMs: Long = System.currentTimeMillis(),
        excludedCategoryIds: List<String> = NO_CATEGORY_EXCLUSIONS,
        alphabetical: Boolean = true,
    ): PagingSource<Int, XtreamLiveListItem>

    @Query(
        """
        SELECT m.provider_stream_id, m.name, m.stream_icon, m.rating,
               COALESCE(u.is_favorite, 0) AS is_favorite,
               COALESCE(u.position_ms, 0) AS watch_position_ms,
               u.duration_ms AS watch_duration_ms,
               COALESCE(u.is_completed, 0) AS watch_completed
        FROM movies m
        LEFT JOIN content_user_states u
          ON u.profile_id = m.profile_id AND u.content_type = 'MOVIE'
         AND u.provider_content_id = m.provider_stream_id
        WHERE m.profile_id = :profileId
          AND (:categoryId IS NULL OR m.provider_category_id = :categoryId)
          AND (:favoriteOnly = 0 OR COALESCE(u.is_favorite, 0) = 1)
          AND (:recentlyAddedOnly = 0 OR m.added_at IS NOT NULL)
          AND (:searchLike = '' OR m.normalized_name LIKE :searchLike ESCAPE '\')
          AND (m.provider_category_id IS NULL OR m.provider_category_id NOT IN (:excludedCategoryIds))
        ORDER BY CASE WHEN :recentlyAddedOnly = 1 THEN m.added_at END DESC,
                 CASE WHEN :recentlyAddedOnly = 1 THEN m.provider_stream_id END DESC,
                 CASE WHEN :recentlyAddedOnly = 0 THEN m.normalized_name END,
                 m.provider_stream_id
        """,
    )
    fun pagingMovies(
        profileId: Long,
        categoryId: String?,
        searchLike: String,
        favoriteOnly: Boolean,
        recentlyAddedOnly: Boolean,
        excludedCategoryIds: List<String> = NO_CATEGORY_EXCLUSIONS,
    ): PagingSource<Int, MovieListItem>

    @Query(
        """
        SELECT s.provider_series_id, s.name, s.cover, s.rating,
               COALESCE(u.is_favorite, 0) AS is_favorite
        FROM series s
        LEFT JOIN content_user_states u
          ON u.profile_id = s.profile_id AND u.content_type = 'SERIES'
         AND u.provider_content_id = s.provider_series_id
        WHERE s.profile_id = :profileId
          AND (:categoryId IS NULL OR s.provider_category_id = :categoryId)
          AND (:favoriteOnly = 0 OR COALESCE(u.is_favorite, 0) = 1)
          AND (:recentlyAddedOnly = 0 OR s.last_modified IS NOT NULL)
          AND (:searchLike = '' OR s.normalized_name LIKE :searchLike ESCAPE '\')
          AND (s.provider_category_id IS NULL OR s.provider_category_id NOT IN (:excludedCategoryIds))
        ORDER BY CASE WHEN :recentlyAddedOnly = 1 THEN s.last_modified END DESC,
                 CASE WHEN :recentlyAddedOnly = 1 THEN s.provider_series_id END DESC,
                 CASE WHEN :recentlyAddedOnly = 0 THEN s.normalized_name END,
                 s.provider_series_id
        """,
    )
    fun pagingSeries(
        profileId: Long,
        categoryId: String?,
        searchLike: String,
        favoriteOnly: Boolean,
        recentlyAddedOnly: Boolean,
        excludedCategoryIds: List<String> = NO_CATEGORY_EXCLUSIONS,
    ): PagingSource<Int, SeriesListItem>

    /** "My list": favorited movies, unfinished ones first. */
    @Query(
        """
        SELECT m.provider_stream_id, m.name, m.stream_icon, m.rating,
               1 AS is_favorite,
               COALESCE(u.position_ms, 0) AS watch_position_ms,
               u.duration_ms AS watch_duration_ms,
               COALESCE(u.is_completed, 0) AS watch_completed
        FROM movies m
        JOIN content_user_states u
          ON u.profile_id = m.profile_id AND u.content_type = 'MOVIE'
         AND u.provider_content_id = m.provider_stream_id
        WHERE m.profile_id = :profileId AND u.is_favorite = 1
          AND (m.provider_category_id IS NULL OR m.provider_category_id NOT IN (:excludedCategoryIds))
        ORDER BY COALESCE(u.is_completed, 0), m.normalized_name, m.provider_stream_id
        LIMIT :limit
        """,
    )
    fun observeFavoriteMovies(
        profileId: Long,
        excludedCategoryIds: List<String>,
        limit: Int,
    ): Flow<List<MovieListItem>>

    @Query(
        """
        SELECT s.provider_series_id, s.name, s.cover, s.rating, 1 AS is_favorite
        FROM series s
        JOIN content_user_states u
          ON u.profile_id = s.profile_id AND u.content_type = 'SERIES'
         AND u.provider_content_id = s.provider_series_id
        WHERE s.profile_id = :profileId AND u.is_favorite = 1
          AND (s.provider_category_id IS NULL OR s.provider_category_id NOT IN (:excludedCategoryIds))
        ORDER BY s.normalized_name, s.provider_series_id
        LIMIT :limit
        """,
    )
    fun observeFavoriteSeries(
        profileId: Long,
        excludedCategoryIds: List<String>,
        limit: Int,
    ): Flow<List<SeriesListItem>>

    @Query(
        """
        SELECT l.provider_stream_id, l.name, l.stream_icon,
               COALESCE(u.is_favorite, 0) AS is_favorite,
               NULL AS current_program_title, NULL AS current_program_start,
               NULL AS current_program_end, NULL AS next_program_title,
               NULL AS next_program_start
        FROM xtream_live l
        LEFT JOIN content_user_states u
          ON u.profile_id = l.profile_id AND u.content_type = 'LIVE'
         AND u.provider_content_id = l.provider_stream_id
        WHERE l.profile_id = :profileId
          AND (:favoriteOnly = 0 OR COALESCE(u.is_favorite, 0) = 1)
          AND (l.provider_category_id IS NULL OR l.provider_category_id NOT IN (:excludedCategoryIds))
          AND (:excludeGermanTitlePrefixes = 0 OR NOT (
              l.normalized_name LIKE 'de |%' OR l.normalized_name LIKE 'de:%'
              OR l.normalized_name LIKE 'de -%' OR l.normalized_name LIKE '[de]%'
              OR l.normalized_name LIKE '(de)%' OR l.normalized_name LIKE 'ger |%'
              OR l.normalized_name LIKE 'ger:%' OR l.normalized_name LIKE 'ger -%'
              OR l.normalized_name LIKE '[ger]%' OR l.normalized_name LIKE '(ger)%'
          ))
        ORDER BY CASE WHEN COALESCE(u.is_favorite, 0) = 1 THEN 0 ELSE 1 END,
                 CASE WHEN l.channel_number IS NULL THEN 1 ELSE 0 END,
                 l.channel_number, l.normalized_name
        LIMIT :limit
        """,
    )
    fun observeLivePreview(
        profileId: Long,
        favoriteOnly: Boolean,
        excludedCategoryIds: List<String>,
        excludeGermanTitlePrefixes: Boolean,
        limit: Int,
    ): Flow<List<XtreamLiveListItem>>

    @Query(
        """
        SELECT l.provider_stream_id AS content_id, r.channel_key, l.name, l.stream_icon AS image_url
        FROM recent_live_channels r
        INNER JOIN xtream_live l
          ON l.profile_id = r.profile_id AND CAST(l.provider_stream_id AS TEXT) = r.channel_key
        WHERE r.profile_id = :profileId
          AND (l.provider_category_id IS NULL OR l.provider_category_id NOT IN (:excludedCategoryIds))
        ORDER BY r.last_watched_at DESC, r.channel_key DESC
        LIMIT :limit
        """,
    )
    fun observeRecentXtreamLiveChannels(
        profileId: Long,
        limit: Int,
        excludedCategoryIds: List<String> = NO_CATEGORY_EXCLUSIONS,
    ): Flow<List<RecentLiveChannelItem>>

    @Query(
        """
        SELECT m.provider_stream_id, m.name, m.stream_icon, m.rating,
               COALESCE(u.is_favorite, 0) AS is_favorite,
               COALESCE(u.position_ms, 0) AS watch_position_ms,
               u.duration_ms AS watch_duration_ms,
               COALESCE(u.is_completed, 0) AS watch_completed
        FROM movies m
        LEFT JOIN content_user_states u
          ON u.profile_id = m.profile_id AND u.content_type = 'MOVIE'
         AND u.provider_content_id = m.provider_stream_id
        WHERE m.profile_id = :profileId AND m.added_at IS NOT NULL
          AND (m.provider_category_id IS NULL OR m.provider_category_id NOT IN (:excludedCategoryIds))
          AND (:excludeGermanTitlePrefixes = 0 OR NOT (
              m.normalized_name LIKE 'de |%' OR m.normalized_name LIKE 'de:%'
              OR m.normalized_name LIKE 'de -%' OR m.normalized_name LIKE '[de]%'
              OR m.normalized_name LIKE '(de)%' OR m.normalized_name LIKE 'ger |%'
              OR m.normalized_name LIKE 'ger:%' OR m.normalized_name LIKE 'ger -%'
              OR m.normalized_name LIKE '[ger]%' OR m.normalized_name LIKE '(ger)%'
          ))
        ORDER BY m.added_at DESC, m.provider_stream_id DESC
        LIMIT :limit
        """,
    )
    fun observeMoviePreview(
        profileId: Long,
        excludedCategoryIds: List<String>,
        excludeGermanTitlePrefixes: Boolean,
        limit: Int,
    ): Flow<List<MovieListItem>>

    @Query(
        """
        SELECT s.provider_series_id, s.name, s.cover, s.rating,
               COALESCE(u.is_favorite, 0) AS is_favorite
        FROM series s
        LEFT JOIN content_user_states u
          ON u.profile_id = s.profile_id AND u.content_type = 'SERIES'
         AND u.provider_content_id = s.provider_series_id
        WHERE s.profile_id = :profileId AND s.last_modified IS NOT NULL
          AND (s.provider_category_id IS NULL OR s.provider_category_id NOT IN (:excludedCategoryIds))
          AND (:excludeGermanTitlePrefixes = 0 OR NOT (
              s.normalized_name LIKE 'de |%' OR s.normalized_name LIKE 'de:%'
              OR s.normalized_name LIKE 'de -%' OR s.normalized_name LIKE '[de]%'
              OR s.normalized_name LIKE '(de)%' OR s.normalized_name LIKE 'ger |%'
              OR s.normalized_name LIKE 'ger:%' OR s.normalized_name LIKE 'ger -%'
              OR s.normalized_name LIKE '[ger]%' OR s.normalized_name LIKE '(ger)%'
          ))
        ORDER BY s.last_modified DESC, s.provider_series_id DESC
        LIMIT :limit
        """,
    )
    fun observeSeriesPreview(
        profileId: Long,
        excludedCategoryIds: List<String>,
        excludeGermanTitlePrefixes: Boolean,
        limit: Int,
    ): Flow<List<SeriesListItem>>

    @Query(
        """
        SELECT e.*, COALESCE(u.position_ms, 0) AS watch_position_ms,
               u.duration_ms AS watch_duration_ms,
               COALESCE(u.is_completed, 0) AS watch_completed
        FROM episodes e
        LEFT JOIN content_user_states u
          ON u.profile_id = e.profile_id AND u.content_type = 'EPISODE'
         AND u.provider_content_id = e.provider_episode_id
        WHERE e.profile_id = :profileId AND e.provider_series_id = :seriesId
          AND (:seasonNumber IS NULL OR e.season_number = :seasonNumber)
        ORDER BY e.season_number, e.sort_order
        """,
    )
    fun observeEpisodesWithProgress(
        profileId: Long,
        seriesId: Long,
        seasonNumber: Int?,
    ): Flow<List<EpisodeListItem>>

    @Query("SELECT * FROM content_user_states WHERE profile_id = :profileId AND content_type = :contentType AND provider_content_id = :contentId")
    fun observeWatchProgress(profileId: Long, contentType: String, contentId: Long): Flow<ContentUserStateEntity?>

    @Query(
        """
        SELECT 'MOVIE' AS content_type, m.provider_stream_id AS content_id, m.name AS title,
               NULL AS secondary_title, m.stream_icon AS image_url, NULL AS season_number,
               NULL AS episode_number, u.position_ms, u.duration_ms, u.last_watched_at
        FROM content_user_states u
        INNER JOIN movies m ON m.profile_id = u.profile_id AND m.provider_stream_id = u.provider_content_id
        WHERE u.profile_id = :profileId AND u.content_type = 'MOVIE'
          AND u.is_completed = 0 AND u.is_dismissed = 0 AND u.position_ms >= :minimumPosition
          AND (m.provider_category_id IS NULL OR m.provider_category_id NOT IN (:excludedMovieCategoryIds))
        UNION ALL
        SELECT 'EPISODE' AS content_type, e.provider_episode_id AS content_id, s.name AS title,
               e.title AS secondary_title, COALESCE(e.image, s.cover) AS image_url, e.season_number,
               e.episode_number, u.position_ms, u.duration_ms, u.last_watched_at
        FROM content_user_states u
        INNER JOIN episodes e ON e.profile_id = u.profile_id AND e.provider_episode_id = u.provider_content_id
        INNER JOIN series s ON s.profile_id = e.profile_id AND s.provider_series_id = e.provider_series_id
        WHERE u.profile_id = :profileId AND u.content_type = 'EPISODE'
          AND u.is_completed = 0 AND u.is_dismissed = 0 AND u.position_ms >= :minimumPosition
          AND (s.provider_category_id IS NULL OR s.provider_category_id NOT IN (:excludedSeriesCategoryIds))
          AND e.provider_episode_id = (
              SELECT e2.provider_episode_id
              FROM content_user_states u2
              INNER JOIN episodes e2
                ON e2.profile_id = u2.profile_id AND e2.provider_episode_id = u2.provider_content_id
              WHERE u2.profile_id = u.profile_id AND u2.content_type = 'EPISODE'
                AND u2.is_completed = 0 AND u2.position_ms >= :minimumPosition
                AND e2.provider_series_id = e.provider_series_id
              ORDER BY u2.last_watched_at DESC, e2.season_number DESC, e2.sort_order DESC
              LIMIT 1
          )
        ORDER BY last_watched_at DESC
        LIMIT :limit
        """,
    )
    fun observeContinueWatching(
        profileId: Long,
        minimumPosition: Long,
        limit: Int,
        excludedMovieCategoryIds: List<String> = NO_CATEGORY_EXCLUSIONS,
        excludedSeriesCategoryIds: List<String> = NO_CATEGORY_EXCLUSIONS,
    ): Flow<List<ContinueWatchingItem>>

    @Query(
        """
        SELECT c.provider_category_id, c.name,
               (SELECT COUNT(*) FROM xtream_live l WHERE l.profile_id = c.profile_id
                AND l.provider_category_id = c.provider_category_id) AS content_count
        FROM content_categories c
        WHERE c.profile_id = :profileId AND c.content_type = 'LIVE'
        ORDER BY c.sort_order
        """,
    )
    fun observeLiveCategories(profileId: Long): Flow<List<XtreamCategoryItem>>

    @Query(
        """
        SELECT c.provider_category_id, c.name,
               (SELECT COUNT(*) FROM movies m WHERE m.profile_id = c.profile_id
                AND m.provider_category_id = c.provider_category_id) AS content_count
        FROM content_categories c
        WHERE c.profile_id = :profileId AND c.content_type = 'MOVIE'
        ORDER BY c.sort_order
        """,
    )
    fun observeMovieCategories(profileId: Long): Flow<List<XtreamCategoryItem>>

    @Query(
        """
        SELECT c.provider_category_id, c.name,
               (SELECT COUNT(*) FROM series s WHERE s.profile_id = c.profile_id
                AND s.provider_category_id = c.provider_category_id) AS content_count
        FROM content_categories c
        WHERE c.profile_id = :profileId AND c.content_type = 'SERIES'
        ORDER BY c.sort_order
        """,
    )
    fun observeSeriesCategories(profileId: Long): Flow<List<XtreamCategoryItem>>

    @Query(
        """
        SELECT COUNT(*) FROM xtream_live l
        LEFT JOIN content_user_states u ON u.profile_id = l.profile_id AND u.content_type = 'LIVE'
          AND u.provider_content_id = l.provider_stream_id
        WHERE l.profile_id = :profileId AND (:categoryId IS NULL OR l.provider_category_id = :categoryId)
          AND (:favoriteOnly = 0 OR COALESCE(u.is_favorite, 0) = 1)
          AND (l.provider_category_id IS NULL OR l.provider_category_id NOT IN (:excludedCategoryIds))
        """,
    )
    fun observeLiveCount(
        profileId: Long,
        categoryId: String?,
        favoriteOnly: Boolean,
        excludedCategoryIds: List<String> = NO_CATEGORY_EXCLUSIONS,
    ): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM movies m
        LEFT JOIN content_user_states u ON u.profile_id = m.profile_id AND u.content_type = 'MOVIE'
          AND u.provider_content_id = m.provider_stream_id
        WHERE m.profile_id = :profileId AND (:categoryId IS NULL OR m.provider_category_id = :categoryId)
          AND (:favoriteOnly = 0 OR COALESCE(u.is_favorite, 0) = 1)
          AND (:recentlyAddedOnly = 0 OR m.added_at IS NOT NULL)
          AND (m.provider_category_id IS NULL OR m.provider_category_id NOT IN (:excludedCategoryIds))
        """,
    )
    fun observeMovieCount(
        profileId: Long,
        categoryId: String?,
        favoriteOnly: Boolean,
        recentlyAddedOnly: Boolean,
        excludedCategoryIds: List<String> = NO_CATEGORY_EXCLUSIONS,
    ): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM series s
        LEFT JOIN content_user_states u ON u.profile_id = s.profile_id AND u.content_type = 'SERIES'
          AND u.provider_content_id = s.provider_series_id
        WHERE s.profile_id = :profileId AND (:categoryId IS NULL OR s.provider_category_id = :categoryId)
          AND (:favoriteOnly = 0 OR COALESCE(u.is_favorite, 0) = 1)
          AND (:recentlyAddedOnly = 0 OR s.last_modified IS NOT NULL)
          AND (s.provider_category_id IS NULL OR s.provider_category_id NOT IN (:excludedCategoryIds))
        """,
    )
    fun observeSeriesCount(
        profileId: Long,
        categoryId: String?,
        favoriteOnly: Boolean,
        recentlyAddedOnly: Boolean,
        excludedCategoryIds: List<String> = NO_CATEGORY_EXCLUSIONS,
    ): Flow<Int>

    @Query("SELECT * FROM xtream_live WHERE profile_id = :profileId AND provider_stream_id = :streamId")
    suspend fun getLive(profileId: Long, streamId: Long): XtreamLiveEntity?

    @Query(
        """
        SELECT l.* FROM xtream_live l
        LEFT JOIN content_user_states u
          ON u.profile_id = l.profile_id AND u.content_type = 'LIVE'
         AND u.provider_content_id = l.provider_stream_id
        WHERE l.profile_id = :profileId
          AND (:categoryId IS NULL OR l.provider_category_id = :categoryId)
          AND (:favoriteOnly = 0 OR COALESCE(u.is_favorite, 0) = 1)
          AND (l.provider_category_id IS NULL OR l.provider_category_id NOT IN (:excludedCategoryIds))
          AND ((CASE WHEN :alphabetical = 1 THEN 0 ELSE COALESCE(l.channel_number, 2147483647) END) < :currentKey
               OR ((CASE WHEN :alphabetical = 1 THEN 0 ELSE COALESCE(l.channel_number, 2147483647) END) = :currentKey
                   AND (l.normalized_name < :currentName
                        OR (l.normalized_name = :currentName AND l.provider_stream_id < :currentId))))
        ORDER BY CASE WHEN :alphabetical = 1 THEN 0 ELSE COALESCE(l.channel_number, 2147483647) END DESC,
                 l.normalized_name DESC, l.provider_stream_id DESC
        LIMIT 1
        """,
    )
    suspend fun previousLive(
        profileId: Long,
        currentId: Long,
        currentName: String,
        categoryId: String?,
        favoriteOnly: Boolean,
        excludedCategoryIds: List<String> = NO_CATEGORY_EXCLUSIONS,
        alphabetical: Boolean = true,
        currentKey: Long = 0,
    ): XtreamLiveEntity?

    @Query(
        """
        SELECT l.* FROM xtream_live l
        LEFT JOIN content_user_states u
          ON u.profile_id = l.profile_id AND u.content_type = 'LIVE'
         AND u.provider_content_id = l.provider_stream_id
        WHERE l.profile_id = :profileId
          AND (:categoryId IS NULL OR l.provider_category_id = :categoryId)
          AND (:favoriteOnly = 0 OR COALESCE(u.is_favorite, 0) = 1)
          AND (l.provider_category_id IS NULL OR l.provider_category_id NOT IN (:excludedCategoryIds))
          AND ((CASE WHEN :alphabetical = 1 THEN 0 ELSE COALESCE(l.channel_number, 2147483647) END) > :currentKey
               OR ((CASE WHEN :alphabetical = 1 THEN 0 ELSE COALESCE(l.channel_number, 2147483647) END) = :currentKey
                   AND (l.normalized_name > :currentName
                        OR (l.normalized_name = :currentName AND l.provider_stream_id > :currentId))))
        ORDER BY CASE WHEN :alphabetical = 1 THEN 0 ELSE COALESCE(l.channel_number, 2147483647) END,
                 l.normalized_name, l.provider_stream_id
        LIMIT 1
        """,
    )
    suspend fun nextLive(
        profileId: Long,
        currentId: Long,
        currentName: String,
        categoryId: String?,
        favoriteOnly: Boolean,
        excludedCategoryIds: List<String> = NO_CATEGORY_EXCLUSIONS,
        alphabetical: Boolean = true,
        currentKey: Long = 0,
    ): XtreamLiveEntity?

    /** Remote number entry: the channel carrying the provider's number, if any. */
    @Query(
        """
        SELECT * FROM xtream_live
        WHERE profile_id = :profileId AND channel_number = :number
          AND (provider_category_id IS NULL OR provider_category_id NOT IN (:excludedCategoryIds))
        ORDER BY provider_stream_id
        LIMIT 1
        """,
    )
    suspend fun liveByNumber(
        profileId: Long,
        number: Int,
        excludedCategoryIds: List<String> = NO_CATEGORY_EXCLUSIONS,
    ): XtreamLiveEntity?

    /** Fallback for providers without numbers: the n-th channel (0-based) in provider order. */
    @Query(
        """
        SELECT * FROM xtream_live
        WHERE profile_id = :profileId
          AND (provider_category_id IS NULL OR provider_category_id NOT IN (:excludedCategoryIds))
        ORDER BY COALESCE(channel_number, 2147483647), normalized_name, provider_stream_id
        LIMIT 1 OFFSET :index
        """,
    )
    suspend fun liveAtIndex(
        profileId: Long,
        index: Int,
        excludedCategoryIds: List<String> = NO_CATEGORY_EXCLUSIONS,
    ): XtreamLiveEntity?

    @Query("SELECT * FROM movies WHERE profile_id = :profileId AND provider_stream_id = :streamId")
    fun observeMovie(profileId: Long, streamId: Long): Flow<MovieEntity?>

    @Query("SELECT * FROM movies WHERE profile_id = :profileId AND provider_stream_id = :streamId")
    suspend fun getMovie(profileId: Long, streamId: Long): MovieEntity?

    @Query("SELECT * FROM movie_details WHERE profile_id = :profileId AND provider_stream_id = :streamId")
    fun observeMovieDetail(profileId: Long, streamId: Long): Flow<MovieDetailEntity?>

    @Query("SELECT * FROM movie_details WHERE profile_id = :profileId AND provider_stream_id = :streamId")
    suspend fun getMovieDetail(profileId: Long, streamId: Long): MovieDetailEntity?

    @Query("SELECT * FROM series WHERE profile_id = :profileId AND provider_series_id = :seriesId")
    fun observeSeries(profileId: Long, seriesId: Long): Flow<SeriesEntity?>

    @Query("SELECT * FROM series WHERE profile_id = :profileId AND provider_series_id = :seriesId")
    suspend fun getSeries(profileId: Long, seriesId: Long): SeriesEntity?

    @Query("SELECT * FROM series_detail_cache WHERE profile_id = :profileId AND provider_series_id = :seriesId")
    suspend fun getSeriesDetailCache(profileId: Long, seriesId: Long): SeriesDetailCacheEntity?

    @Query("SELECT * FROM seasons WHERE profile_id = :profileId AND provider_series_id = :seriesId ORDER BY sort_order")
    fun observeSeasons(profileId: Long, seriesId: Long): Flow<List<SeasonEntity>>

    @Query(
        """
        SELECT * FROM episodes
        WHERE profile_id = :profileId AND provider_series_id = :seriesId
          AND (:seasonNumber IS NULL OR season_number = :seasonNumber)
        ORDER BY season_number, sort_order
        """,
    )
    fun observeEpisodes(profileId: Long, seriesId: Long, seasonNumber: Int?): Flow<List<EpisodeEntity>>

    @Query("SELECT * FROM episodes WHERE profile_id = :profileId AND provider_episode_id = :episodeId")
    suspend fun getEpisode(profileId: Long, episodeId: Long): EpisodeEntity?

    @Query(
        """
        SELECT provider_episode_id FROM episodes
        WHERE profile_id = :profileId AND provider_series_id = :seriesId
          AND (season_number < :seasonNumber OR (season_number = :seasonNumber AND sort_order < :sortOrder))
        ORDER BY season_number DESC, sort_order DESC
        LIMIT 1
        """,
    )
    suspend fun getPreviousEpisodeId(
        profileId: Long,
        seriesId: Long,
        seasonNumber: Int,
        sortOrder: Int,
    ): Long?

    @Query(
        """
        SELECT provider_episode_id FROM episodes
        WHERE profile_id = :profileId AND provider_series_id = :seriesId
          AND (season_number > :seasonNumber OR (season_number = :seasonNumber AND sort_order > :sortOrder))
        ORDER BY season_number, sort_order
        LIMIT 1
        """,
    )
    suspend fun getNextEpisodeId(
        profileId: Long,
        seriesId: Long,
        seasonNumber: Int,
        sortOrder: Int,
    ): Long?

    @Query("DELETE FROM seasons WHERE profile_id = :profileId AND provider_series_id = :seriesId")
    suspend fun deleteSeasons(profileId: Long, seriesId: Long)

    @Query("DELETE FROM episodes WHERE profile_id = :profileId AND provider_series_id = :seriesId")
    suspend fun deleteEpisodes(profileId: Long, seriesId: Long)
}
