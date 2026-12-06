package com.recthor.torchplayer.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Embedded
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "xtream_accounts",
    primaryKeys = ["profile_id"],
    foreignKeys = [ForeignKey(entity = PlaylistProfileEntity::class, parentColumns = ["id"], childColumns = ["profile_id"], onDelete = ForeignKey.CASCADE)],
)
data class XtreamAccountEntity(
    @ColumnInfo(name = "profile_id") val profileId: Long,
    val status: String?,
    @ColumnInfo(name = "expires_at") val expiresAt: Long?,
    @ColumnInfo(name = "created_at") val createdAt: Long?,
    @ColumnInfo(name = "active_connections") val activeConnections: Int?,
    @ColumnInfo(name = "max_connections") val maxConnections: Int?,
    @ColumnInfo(name = "server_timezone") val serverTimezone: String?,
    @ColumnInfo(name = "allowed_output_formats") val allowedOutputFormats: String?,
)

@Entity(
    tableName = "content_categories",
    primaryKeys = ["profile_id", "content_type", "provider_category_id"],
    foreignKeys = [ForeignKey(entity = PlaylistProfileEntity::class, parentColumns = ["id"], childColumns = ["profile_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["profile_id", "content_type", "sort_order"])],
)
data class ContentCategoryEntity(
    @ColumnInfo(name = "profile_id") val profileId: Long,
    @ColumnInfo(name = "content_type") val contentType: String,
    @ColumnInfo(name = "provider_category_id") val providerCategoryId: String,
    val name: String,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(name = "sync_generation") val syncGeneration: String,
)

@Entity(
    tableName = "xtream_live",
    primaryKeys = ["profile_id", "provider_stream_id"],
    foreignKeys = [ForeignKey(entity = PlaylistProfileEntity::class, parentColumns = ["id"], childColumns = ["profile_id"], onDelete = ForeignKey.CASCADE)],
    indices = [
        Index(value = ["profile_id", "provider_category_id", "normalized_name"]),
        Index(value = ["profile_id", "sync_generation"]),
    ],
)
data class XtreamLiveEntity(
    @ColumnInfo(name = "profile_id") val profileId: Long,
    @ColumnInfo(name = "provider_stream_id") val providerStreamId: Long,
    val name: String,
    @ColumnInfo(name = "normalized_name") val normalizedName: String,
    @ColumnInfo(name = "provider_category_id") val providerCategoryId: String?,
    @ColumnInfo(name = "stream_icon") val streamIcon: String?,
    @ColumnInfo(name = "epg_channel_id") val epgChannelId: String?,
    @ColumnInfo(name = "channel_number") val channelNumber: Int?,
    @ColumnInfo(name = "added_at") val addedAt: Long?,
    @ColumnInfo(name = "tv_archive") val tvArchive: Boolean,
    @ColumnInfo(name = "tv_archive_duration") val tvArchiveDuration: Int?,
    @ColumnInfo(name = "custom_sid") val customSid: String?,
    @ColumnInfo(name = "direct_source") val directSource: String?,
    @ColumnInfo(name = "container_extension") val containerExtension: String?,
    @ColumnInfo(name = "sync_generation") val syncGeneration: String,
)

@Entity(
    tableName = "movies",
    primaryKeys = ["profile_id", "provider_stream_id"],
    foreignKeys = [ForeignKey(entity = PlaylistProfileEntity::class, parentColumns = ["id"], childColumns = ["profile_id"], onDelete = ForeignKey.CASCADE)],
    indices = [
        Index(value = ["profile_id", "provider_category_id", "normalized_name"]),
        Index(value = ["profile_id", "sync_generation"]),
    ],
)
data class MovieEntity(
    @ColumnInfo(name = "profile_id") val profileId: Long,
    @ColumnInfo(name = "provider_stream_id") val providerStreamId: Long,
    val name: String,
    @ColumnInfo(name = "normalized_name") val normalizedName: String,
    @ColumnInfo(name = "provider_category_id") val providerCategoryId: String?,
    @ColumnInfo(name = "stream_icon") val streamIcon: String?,
    @ColumnInfo(name = "container_extension") val containerExtension: String?,
    @ColumnInfo(name = "added_at") val addedAt: Long?,
    val rating: Double?,
    @ColumnInfo(name = "rating_5_based") val rating5Based: Double?,
    @ColumnInfo(name = "direct_source") val directSource: String?,
    @ColumnInfo(name = "sync_generation") val syncGeneration: String,
)

@Entity(
    tableName = "movie_details",
    primaryKeys = ["profile_id", "provider_stream_id"],
    foreignKeys = [
        ForeignKey(
            entity = MovieEntity::class,
            parentColumns = ["profile_id", "provider_stream_id"],
            childColumns = ["profile_id", "provider_stream_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class MovieDetailEntity(
    @ColumnInfo(name = "profile_id") val profileId: Long,
    @ColumnInfo(name = "provider_stream_id") val providerStreamId: Long,
    val plot: String?,
    val cast: String?,
    val director: String?,
    val genre: String?,
    @ColumnInfo(name = "release_date") val releaseDate: String?,
    val duration: String?,
    @ColumnInfo(name = "duration_seconds") val durationSeconds: Long?,
    @ColumnInfo(name = "youtube_trailer") val youtubeTrailer: String?,
    val backdrop: String?,
    @ColumnInfo(name = "tmdb_id") val tmdbId: String?,
    @ColumnInfo(name = "fetched_at") val fetchedAt: Long,
)

@Entity(
    tableName = "series",
    primaryKeys = ["profile_id", "provider_series_id"],
    foreignKeys = [ForeignKey(entity = PlaylistProfileEntity::class, parentColumns = ["id"], childColumns = ["profile_id"], onDelete = ForeignKey.CASCADE)],
    indices = [
        Index(value = ["profile_id", "provider_category_id", "normalized_name"]),
        Index(value = ["profile_id", "sync_generation"]),
    ],
)
data class SeriesEntity(
    @ColumnInfo(name = "profile_id") val profileId: Long,
    @ColumnInfo(name = "provider_series_id") val providerSeriesId: Long,
    val name: String,
    @ColumnInfo(name = "normalized_name") val normalizedName: String,
    @ColumnInfo(name = "provider_category_id") val providerCategoryId: String?,
    val cover: String?,
    val plot: String?,
    val cast: String?,
    val director: String?,
    val genre: String?,
    @ColumnInfo(name = "release_date") val releaseDate: String?,
    val rating: Double?,
    val backdrop: String?,
    @ColumnInfo(name = "last_modified") val lastModified: Long?,
    @ColumnInfo(name = "tmdb_id") val tmdbId: String?,
    @ColumnInfo(name = "youtube_trailer") val youtubeTrailer: String?,
    @ColumnInfo(name = "sync_generation") val syncGeneration: String,
)

@Entity(
    tableName = "series_detail_cache",
    primaryKeys = ["profile_id", "provider_series_id"],
    foreignKeys = [
        ForeignKey(
            entity = SeriesEntity::class,
            parentColumns = ["profile_id", "provider_series_id"],
            childColumns = ["profile_id", "provider_series_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class SeriesDetailCacheEntity(
    @ColumnInfo(name = "profile_id") val profileId: Long,
    @ColumnInfo(name = "provider_series_id") val providerSeriesId: Long,
    @ColumnInfo(name = "fetched_at") val fetchedAt: Long,
)

@Entity(
    tableName = "seasons",
    primaryKeys = ["profile_id", "provider_series_id", "season_number"],
    foreignKeys = [
        ForeignKey(
            entity = SeriesEntity::class,
            parentColumns = ["profile_id", "provider_series_id"],
            childColumns = ["profile_id", "provider_series_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["profile_id", "provider_series_id", "sort_order"])],
)
data class SeasonEntity(
    @ColumnInfo(name = "profile_id") val profileId: Long,
    @ColumnInfo(name = "provider_series_id") val providerSeriesId: Long,
    @ColumnInfo(name = "season_number") val seasonNumber: Int,
    val name: String?,
    @ColumnInfo(name = "episode_count") val episodeCount: Int,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
)

@Entity(
    tableName = "episodes",
    primaryKeys = ["profile_id", "provider_episode_id"],
    foreignKeys = [
        ForeignKey(
            entity = SeriesEntity::class,
            parentColumns = ["profile_id", "provider_series_id"],
            childColumns = ["profile_id", "provider_series_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["profile_id", "provider_series_id", "season_number", "sort_order"])],
)
data class EpisodeEntity(
    @ColumnInfo(name = "profile_id") val profileId: Long,
    @ColumnInfo(name = "provider_episode_id") val providerEpisodeId: Long,
    @ColumnInfo(name = "provider_series_id") val providerSeriesId: Long,
    @ColumnInfo(name = "season_number") val seasonNumber: Int,
    @ColumnInfo(name = "episode_number") val episodeNumber: Int?,
    val title: String,
    @ColumnInfo(name = "container_extension") val containerExtension: String?,
    val duration: String?,
    @ColumnInfo(name = "duration_seconds") val durationSeconds: Long?,
    @ColumnInfo(name = "direct_source") val directSource: String?,
    val image: String?,
    val rating: Double?,
    @ColumnInfo(name = "release_date") val releaseDate: String?,
    val plot: String?,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
)

@Entity(
    tableName = "content_user_states",
    primaryKeys = ["profile_id", "content_type", "provider_content_id"],
    foreignKeys = [ForeignKey(entity = PlaylistProfileEntity::class, parentColumns = ["id"], childColumns = ["profile_id"], onDelete = ForeignKey.CASCADE)],
    indices = [
        Index("profile_id"),
        Index(value = ["profile_id", "content_type", "last_watched_at"]),
    ],
)
data class ContentUserStateEntity(
    @ColumnInfo(name = "profile_id") val profileId: Long,
    @ColumnInfo(name = "content_type") val contentType: String,
    @ColumnInfo(name = "provider_content_id") val providerContentId: Long,
    @ColumnInfo(name = "is_favorite") val isFavorite: Boolean,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "position_ms") val positionMs: Long = 0L,
    @ColumnInfo(name = "duration_ms") val durationMs: Long? = null,
    @ColumnInfo(name = "last_watched_at") val lastWatchedAt: Long? = null,
    @ColumnInfo(name = "is_completed") val isCompleted: Boolean = false,
    @ColumnInfo(name = "is_dismissed") val isDismissed: Boolean = false,
)

data class XtreamCategoryItem(
    @ColumnInfo(name = "provider_category_id") val providerCategoryId: String,
    val name: String,
    @ColumnInfo(name = "content_count") val contentCount: Int,
)

data class XtreamLiveListItem(
    @ColumnInfo(name = "provider_stream_id") val providerStreamId: Long,
    val name: String,
    @ColumnInfo(name = "stream_icon") val imageUrl: String?,
    @ColumnInfo(name = "is_favorite") val isFavorite: Boolean,
    @ColumnInfo(name = "current_program_title") val currentProgramTitle: String? = null,
    @ColumnInfo(name = "current_program_start") val currentProgramStart: Long? = null,
    @ColumnInfo(name = "current_program_end") val currentProgramEnd: Long? = null,
    @ColumnInfo(name = "next_program_title") val nextProgramTitle: String? = null,
    @ColumnInfo(name = "next_program_start") val nextProgramStart: Long? = null,
)

data class MovieListItem(
    @ColumnInfo(name = "provider_stream_id") val providerStreamId: Long,
    val name: String,
    @ColumnInfo(name = "stream_icon") val imageUrl: String?,
    val rating: Double?,
    @ColumnInfo(name = "is_favorite") val isFavorite: Boolean,
    @ColumnInfo(name = "watch_position_ms") val watchPositionMs: Long = 0L,
    @ColumnInfo(name = "watch_duration_ms") val watchDurationMs: Long? = null,
    @ColumnInfo(name = "watch_completed") val watchCompleted: Boolean = false,
)

data class SeriesListItem(
    @ColumnInfo(name = "provider_series_id") val providerSeriesId: Long,
    val name: String,
    @ColumnInfo(name = "cover") val imageUrl: String?,
    val rating: Double?,
    @ColumnInfo(name = "is_favorite") val isFavorite: Boolean,
)

data class EpisodeListItem(
    @Embedded val episode: EpisodeEntity,
    @ColumnInfo(name = "watch_position_ms") val watchPositionMs: Long = 0L,
    @ColumnInfo(name = "watch_duration_ms") val watchDurationMs: Long? = null,
    @ColumnInfo(name = "watch_completed") val watchCompleted: Boolean = false,
)

data class ContinueWatchingItem(
    @ColumnInfo(name = "content_type") val contentType: String,
    @ColumnInfo(name = "content_id") val contentId: Long,
    val title: String,
    @ColumnInfo(name = "secondary_title") val secondaryTitle: String?,
    @ColumnInfo(name = "image_url") val imageUrl: String?,
    @ColumnInfo(name = "season_number") val seasonNumber: Int?,
    @ColumnInfo(name = "episode_number") val episodeNumber: Int?,
    @ColumnInfo(name = "position_ms") val positionMs: Long,
    @ColumnInfo(name = "duration_ms") val durationMs: Long?,
    @ColumnInfo(name = "last_watched_at") val lastWatchedAt: Long,
)
