package com.recthor.torchplayer.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "playlist_profiles")
data class PlaylistProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "source_url") val sourceUrl: String,
    val enabled: Boolean = true,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "last_updated_at") val lastUpdatedAt: Long? = null,
    @ColumnInfo(name = "channel_count") val channelCount: Int = 0,
    @ColumnInfo(name = "active_generation") val activeGeneration: String? = null,
    @ColumnInfo(name = "source_type") val sourceType: String = SourceType.M3U.name,
    @ColumnInfo(name = "server_url") val serverUrl: String? = null,
    @ColumnInfo(name = "username_secret") val usernameSecret: String? = null,
    @ColumnInfo(name = "password_secret") val passwordSecret: String? = null,
    @ColumnInfo(name = "xmltv_url") val xmltvUrl: String? = null,
    @ColumnInfo(name = "epg_updated_at") val epgUpdatedAt: Long? = null,
)

enum class SourceType {
    M3U,
    XTREAM,
}

@Entity(
    tableName = "channels",
    foreignKeys = [
        ForeignKey(
            entity = PlaylistProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["profile_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["profile_id", "provider_key"], unique = true),
        Index(value = ["profile_id", "content_type", "group_name", "normalized_name"]),
        Index(value = ["profile_id", "sync_generation"]),
        Index(value = ["profile_id", "content_type", "playlist_position"]),
    ],
)
data class ChannelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "profile_id") val profileId: Long,
    @ColumnInfo(name = "provider_key") val providerKey: String,
    val name: String,
    @ColumnInfo(name = "normalized_name") val normalizedName: String,
    @ColumnInfo(name = "stream_url") val streamUrl: String,
    @ColumnInfo(name = "group_name") val groupName: String?,
    @ColumnInfo(name = "group_order") val groupOrder: Int,
    @ColumnInfo(name = "content_type") val contentType: String,
    @ColumnInfo(name = "logo_url") val logoUrl: String?,
    @ColumnInfo(name = "tvg_id") val tvgId: String?,
    @ColumnInfo(name = "tvg_name") val tvgName: String?,
    @ColumnInfo(name = "channel_number") val channelNumber: String?,
    @ColumnInfo(name = "catchup_type") val catchupType: String?,
    @ColumnInfo(name = "catchup_source") val catchupSource: String?,
    @ColumnInfo(name = "catchup_days") val catchupDays: Int?,
    @ColumnInfo(name = "sync_generation") val syncGeneration: String,
    /** Zero-based position in the source playlist; drives the default "provider order" sort. */
    @ColumnInfo(name = "playlist_position", defaultValue = "2147483647") val playlistPosition: Int = Int.MAX_VALUE,
)

@Entity(
    tableName = "channel_user_states",
    primaryKeys = ["profile_id", "provider_key"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["profile_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("profile_id")],
)
data class ChannelUserStateEntity(
    @ColumnInfo(name = "profile_id") val profileId: Long,
    @ColumnInfo(name = "provider_key") val providerKey: String,
    @ColumnInfo(name = "is_favorite") val isFavorite: Boolean,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(
    tableName = "recent_live_channels",
    primaryKeys = ["profile_id", "channel_key"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["profile_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["profile_id", "last_watched_at"])],
)
data class RecentLiveChannelEntity(
    @ColumnInfo(name = "profile_id") val profileId: Long,
    @ColumnInfo(name = "channel_key") val channelKey: String,
    @ColumnInfo(name = "last_watched_at") val lastWatchedAt: Long,
)

data class RecentLiveChannelItem(
    @ColumnInfo(name = "content_id") val contentId: Long,
    @ColumnInfo(name = "channel_key") val channelKey: String,
    val name: String,
    @ColumnInfo(name = "image_url") val imageUrl: String?,
)

@Entity(
    tableName = "channel_staging",
    primaryKeys = ["profile_id", "sync_generation", "provider_key"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["profile_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ChannelStagingEntity(
    @ColumnInfo(name = "profile_id") val profileId: Long,
    @ColumnInfo(name = "sync_generation") val syncGeneration: String,
    @ColumnInfo(name = "provider_key") val providerKey: String,
    val name: String,
    @ColumnInfo(name = "normalized_name") val normalizedName: String,
    @ColumnInfo(name = "stream_url") val streamUrl: String,
    @ColumnInfo(name = "group_name") val groupName: String?,
    @ColumnInfo(name = "group_order") val groupOrder: Int,
    @ColumnInfo(name = "content_type") val contentType: String,
    @ColumnInfo(name = "logo_url") val logoUrl: String?,
    @ColumnInfo(name = "tvg_id") val tvgId: String?,
    @ColumnInfo(name = "tvg_name") val tvgName: String?,
    @ColumnInfo(name = "channel_number") val channelNumber: String?,
    @ColumnInfo(name = "catchup_type") val catchupType: String?,
    @ColumnInfo(name = "catchup_source") val catchupSource: String?,
    @ColumnInfo(name = "catchup_days") val catchupDays: Int?,
    @ColumnInfo(name = "playlist_position", defaultValue = "2147483647") val playlistPosition: Int = Int.MAX_VALUE,
)

data class ChannelListItem(
    val id: Long,
    @ColumnInfo(name = "provider_key") val providerKey: String,
    val name: String,
    @ColumnInfo(name = "group_name") val groupName: String?,
    @ColumnInfo(name = "logo_url") val logoUrl: String?,
    @ColumnInfo(name = "is_favorite") val isFavorite: Boolean,
    @ColumnInfo(name = "current_program_title") val currentProgramTitle: String? = null,
    @ColumnInfo(name = "current_program_start") val currentProgramStart: Long? = null,
    @ColumnInfo(name = "current_program_end") val currentProgramEnd: Long? = null,
    @ColumnInfo(name = "next_program_title") val nextProgramTitle: String? = null,
    @ColumnInfo(name = "next_program_start") val nextProgramStart: Long? = null,
)

data class ChannelCategory(
    @ColumnInfo(name = "group_name") val name: String,
    @ColumnInfo(name = "channel_count") val channelCount: Int,
)
