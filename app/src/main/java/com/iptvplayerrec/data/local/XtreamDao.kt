package com.iptvplayerrec.data.local

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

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
    @Upsert suspend fun upsertContentUserState(state: ContentUserStateEntity)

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
               COALESCE(u.is_favorite, 0) AS is_favorite
        FROM xtream_live l
        LEFT JOIN content_user_states u
          ON u.profile_id = l.profile_id AND u.content_type = 'LIVE'
         AND u.provider_content_id = l.provider_stream_id
        WHERE l.profile_id = :profileId
          AND (:categoryId IS NULL OR l.provider_category_id = :categoryId)
          AND (:favoriteOnly = 0 OR COALESCE(u.is_favorite, 0) = 1)
          AND (:searchLike = '' OR l.normalized_name LIKE :searchLike ESCAPE '\')
        ORDER BY l.normalized_name, l.provider_stream_id
        """,
    )
    fun pagingLive(
        profileId: Long,
        categoryId: String?,
        searchLike: String,
        favoriteOnly: Boolean,
    ): PagingSource<Int, XtreamLiveListItem>

    @Query(
        """
        SELECT m.provider_stream_id, m.name, m.stream_icon, m.rating,
               COALESCE(u.is_favorite, 0) AS is_favorite
        FROM movies m
        LEFT JOIN content_user_states u
          ON u.profile_id = m.profile_id AND u.content_type = 'MOVIE'
         AND u.provider_content_id = m.provider_stream_id
        WHERE m.profile_id = :profileId
          AND (:categoryId IS NULL OR m.provider_category_id = :categoryId)
          AND (:favoriteOnly = 0 OR COALESCE(u.is_favorite, 0) = 1)
          AND (:recentlyAddedOnly = 0 OR m.added_at IS NOT NULL)
          AND (:searchLike = '' OR m.normalized_name LIKE :searchLike ESCAPE '\')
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
    ): PagingSource<Int, SeriesListItem>

    @Query(
        """
        SELECT l.provider_stream_id, l.name, l.stream_icon,
               COALESCE(u.is_favorite, 0) AS is_favorite
        FROM xtream_live l
        LEFT JOIN content_user_states u
          ON u.profile_id = l.profile_id AND u.content_type = 'LIVE'
         AND u.provider_content_id = l.provider_stream_id
        WHERE l.profile_id = :profileId
          AND (:favoriteOnly = 0 OR COALESCE(u.is_favorite, 0) = 1)
        ORDER BY CASE WHEN COALESCE(u.is_favorite, 0) = 1 THEN 0 ELSE 1 END,
                 CASE WHEN l.channel_number IS NULL THEN 1 ELSE 0 END,
                 l.channel_number, l.normalized_name
        LIMIT :limit
        """,
    )
    fun observeLivePreview(profileId: Long, favoriteOnly: Boolean, limit: Int): Flow<List<XtreamLiveListItem>>

    @Query(
        """
        SELECT m.provider_stream_id, m.name, m.stream_icon, m.rating,
               COALESCE(u.is_favorite, 0) AS is_favorite
        FROM movies m
        LEFT JOIN content_user_states u
          ON u.profile_id = m.profile_id AND u.content_type = 'MOVIE'
         AND u.provider_content_id = m.provider_stream_id
        WHERE m.profile_id = :profileId AND m.added_at IS NOT NULL
        ORDER BY m.added_at DESC, m.provider_stream_id DESC
        LIMIT :limit
        """,
    )
    fun observeMoviePreview(profileId: Long, limit: Int): Flow<List<MovieListItem>>

    @Query(
        """
        SELECT s.provider_series_id, s.name, s.cover, s.rating,
               COALESCE(u.is_favorite, 0) AS is_favorite
        FROM series s
        LEFT JOIN content_user_states u
          ON u.profile_id = s.profile_id AND u.content_type = 'SERIES'
         AND u.provider_content_id = s.provider_series_id
        WHERE s.profile_id = :profileId AND s.last_modified IS NOT NULL
        ORDER BY s.last_modified DESC, s.provider_series_id DESC
        LIMIT :limit
        """,
    )
    fun observeSeriesPreview(profileId: Long, limit: Int): Flow<List<SeriesListItem>>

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
        """,
    )
    fun observeLiveCount(profileId: Long, categoryId: String?, favoriteOnly: Boolean): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM movies m
        LEFT JOIN content_user_states u ON u.profile_id = m.profile_id AND u.content_type = 'MOVIE'
          AND u.provider_content_id = m.provider_stream_id
        WHERE m.profile_id = :profileId AND (:categoryId IS NULL OR m.provider_category_id = :categoryId)
          AND (:favoriteOnly = 0 OR COALESCE(u.is_favorite, 0) = 1)
          AND (:recentlyAddedOnly = 0 OR m.added_at IS NOT NULL)
        """,
    )
    fun observeMovieCount(
        profileId: Long,
        categoryId: String?,
        favoriteOnly: Boolean,
        recentlyAddedOnly: Boolean,
    ): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM series s
        LEFT JOIN content_user_states u ON u.profile_id = s.profile_id AND u.content_type = 'SERIES'
          AND u.provider_content_id = s.provider_series_id
        WHERE s.profile_id = :profileId AND (:categoryId IS NULL OR s.provider_category_id = :categoryId)
          AND (:favoriteOnly = 0 OR COALESCE(u.is_favorite, 0) = 1)
          AND (:recentlyAddedOnly = 0 OR s.last_modified IS NOT NULL)
        """,
    )
    fun observeSeriesCount(
        profileId: Long,
        categoryId: String?,
        favoriteOnly: Boolean,
        recentlyAddedOnly: Boolean,
    ): Flow<Int>

    @Query("SELECT * FROM xtream_live WHERE profile_id = :profileId AND provider_stream_id = :streamId")
    suspend fun getLive(profileId: Long, streamId: Long): XtreamLiveEntity?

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

    @Query("DELETE FROM seasons WHERE profile_id = :profileId AND provider_series_id = :seriesId")
    suspend fun deleteSeasons(profileId: Long, seriesId: Long)

    @Query("DELETE FROM episodes WHERE profile_id = :profileId AND provider_series_id = :seriesId")
    suspend fun deleteEpisodes(profileId: Long, seriesId: Long)
}
