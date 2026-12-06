package com.recthor.torchplayer.data.local

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface IptvDao {
    @Query("SELECT * FROM playlist_profiles ORDER BY created_at, id")
    fun observeProfiles(): Flow<List<PlaylistProfileEntity>>

    @Query("SELECT * FROM playlist_profiles WHERE id = :profileId")
    suspend fun getProfile(profileId: Long): PlaylistProfileEntity?

    @Query("SELECT * FROM playlist_profiles WHERE enabled = 1 ORDER BY created_at, id LIMIT 1")
    suspend fun getFirstEnabledProfile(): PlaylistProfileEntity?

    @Insert
    suspend fun insertProfile(profile: PlaylistProfileEntity): Long

    @Update
    suspend fun updateProfile(profile: PlaylistProfileEntity)

    @Query("UPDATE playlist_profiles SET xmltv_url = :xmltvUrl WHERE id = :profileId")
    suspend fun updateXmltvUrl(profileId: Long, xmltvUrl: String?)

    @Query("UPDATE playlist_profiles SET epg_updated_at = :updatedAt WHERE id = :profileId")
    suspend fun markEpgUpdated(profileId: Long, updatedAt: Long)

    @Query("DELETE FROM playlist_profiles WHERE id = :profileId")
    suspend fun deleteProfile(profileId: Long)

    @Query(
        """
        UPDATE playlist_profiles
        SET last_updated_at = :updatedAt,
            channel_count = :channelCount,
            active_generation = :generation
        WHERE id = :profileId
        """,
    )
    suspend fun markSyncSuccessful(
        profileId: Long,
        generation: String,
        channelCount: Int,
        updatedAt: Long,
    )

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStaging(channels: List<ChannelStagingEntity>)

    @Query("DELETE FROM channel_staging WHERE profile_id = :profileId")
    suspend fun clearStaging(profileId: Long)

    @Query(
        """
        INSERT OR REPLACE INTO channels (
            id, profile_id, provider_key, name, normalized_name, stream_url,
            group_name, group_order, content_type, logo_url, tvg_id, tvg_name,
            channel_number, catchup_type, catchup_source, catchup_days, sync_generation, playlist_position
        )
        SELECT c.id, s.profile_id, s.provider_key, s.name, s.normalized_name, s.stream_url,
               s.group_name, s.group_order, s.content_type, s.logo_url, s.tvg_id, s.tvg_name,
               s.channel_number, s.catchup_type, s.catchup_source, s.catchup_days, s.sync_generation,
               s.playlist_position
        FROM channel_staging s
        LEFT JOIN channels c
          ON c.profile_id = s.profile_id AND c.provider_key = s.provider_key
        WHERE s.profile_id = :profileId AND s.sync_generation = :generation
        """,
    )
    suspend fun activateStaging(profileId: Long, generation: String)

    @Query("DELETE FROM channels WHERE profile_id = :profileId AND sync_generation != :generation")
    suspend fun deleteInactiveChannels(profileId: Long, generation: String)

    @Query(
        """
        SELECT c.id, c.provider_key, c.name, c.group_name, c.logo_url,
               COALESCE(u.is_favorite, 0) AS is_favorite,
               cur.title AS current_program_title,
               cur.start_time AS current_program_start,
               cur.end_time AS current_program_end,
               nxt.title AS next_program_title,
               nxt.start_time AS next_program_start
        FROM channels c
        LEFT JOIN channel_user_states u
          ON u.profile_id = c.profile_id AND u.provider_key = c.provider_key
        LEFT JOIN epg_programs cur
          ON cur.profile_id = c.profile_id AND cur.channel_id = c.tvg_id
         AND cur.start_time = (
             SELECT MAX(cp.start_time) FROM epg_programs cp
             WHERE cp.profile_id = c.profile_id AND cp.channel_id = c.tvg_id
               AND cp.start_time <= :nowMs AND cp.end_time > :nowMs
         )
        LEFT JOIN epg_programs nxt
          ON nxt.profile_id = c.profile_id AND nxt.channel_id = c.tvg_id
         AND nxt.start_time = (
             SELECT MIN(np.start_time) FROM epg_programs np
             WHERE np.profile_id = c.profile_id AND np.channel_id = c.tvg_id
               AND np.start_time >= COALESCE(cur.end_time, :nowMs)
         )
        WHERE c.profile_id = :profileId
          AND ((:contentType = 'LIVE' AND c.content_type IN ('LIVE', 'UNKNOWN')) OR c.content_type = :contentType)
          AND (:category IS NULL OR c.group_name = :category)
          AND (:favoriteOnly = 0 OR COALESCE(u.is_favorite, 0) = 1)
          AND (:searchLike = '' OR c.normalized_name LIKE :searchLike ESCAPE '\')
          AND (c.group_name IS NULL OR c.group_name NOT IN (:excludedGroups))
        ORDER BY CASE WHEN :alphabetical = 1 THEN 0 ELSE c.playlist_position END, c.normalized_name, c.id
        """,
    )
    fun pagingChannels(
        profileId: Long,
        contentType: String,
        category: String?,
        searchLike: String,
        favoriteOnly: Boolean,
        nowMs: Long = System.currentTimeMillis(),
        excludedGroups: List<String> = NO_CATEGORY_EXCLUSIONS,
        alphabetical: Boolean = true,
    ): PagingSource<Int, ChannelListItem>

    @Query(
        """
        SELECT c.id, c.provider_key, c.name, c.group_name, c.logo_url,
               COALESCE(u.is_favorite, 0) AS is_favorite,
               NULL AS current_program_title, NULL AS current_program_start,
               NULL AS current_program_end, NULL AS next_program_title,
               NULL AS next_program_start
        FROM channels c
        LEFT JOIN channel_user_states u
          ON u.profile_id = c.profile_id AND u.provider_key = c.provider_key
        WHERE c.profile_id = :profileId
          AND ((:contentType = 'LIVE' AND c.content_type IN ('LIVE', 'UNKNOWN')) OR c.content_type = :contentType)
          AND (:favoriteOnly = 0 OR COALESCE(u.is_favorite, 0) = 1)
          AND (c.group_name IS NULL OR c.group_name NOT IN (:excludedGroups))
          AND (:excludeGermanTitlePrefixes = 0 OR NOT (
              c.normalized_name LIKE 'de |%' OR c.normalized_name LIKE 'de:%'
              OR c.normalized_name LIKE 'de -%' OR c.normalized_name LIKE '[de]%'
              OR c.normalized_name LIKE '(de)%' OR c.normalized_name LIKE 'ger |%'
              OR c.normalized_name LIKE 'ger:%' OR c.normalized_name LIKE 'ger -%'
              OR c.normalized_name LIKE '[ger]%' OR c.normalized_name LIKE '(ger)%'
          ))
        ORDER BY CASE WHEN COALESCE(u.is_favorite, 0) = 1 THEN 0 ELSE 1 END,
                 c.playlist_position, c.group_order, c.normalized_name, c.id
        LIMIT :limit
        """,
    )
    fun observeChannelPreview(
        profileId: Long,
        contentType: String,
        favoriteOnly: Boolean,
        excludedGroups: List<String>,
        excludeGermanTitlePrefixes: Boolean,
        limit: Int,
    ): Flow<List<ChannelListItem>>

    @Query(
        """
        SELECT group_name, COUNT(*) AS channel_count
        FROM channels
        WHERE profile_id = :profileId
          AND ((:contentType = 'LIVE' AND content_type IN ('LIVE', 'UNKNOWN')) OR content_type = :contentType)
          AND group_name IS NOT NULL AND group_name != ''
        GROUP BY group_name
        ORDER BY MIN(group_order), MIN(id)
        """,
    )
    fun observeCategories(profileId: Long, contentType: String): Flow<List<ChannelCategory>>

    @Query(
        """
        SELECT COUNT(*) FROM channels c
        LEFT JOIN channel_user_states u
          ON u.profile_id = c.profile_id AND u.provider_key = c.provider_key
        WHERE c.profile_id = :profileId
          AND ((:contentType = 'LIVE' AND c.content_type IN ('LIVE', 'UNKNOWN')) OR c.content_type = :contentType)
          AND (:category IS NULL OR c.group_name = :category)
          AND (:favoriteOnly = 0 OR COALESCE(u.is_favorite, 0) = 1)
          AND (c.group_name IS NULL OR c.group_name NOT IN (:excludedGroups))
        """,
    )
    fun observeChannelCount(
        profileId: Long,
        contentType: String,
        category: String?,
        favoriteOnly: Boolean,
        excludedGroups: List<String> = NO_CATEGORY_EXCLUSIONS,
    ): Flow<Int>

    @Query("SELECT * FROM channels WHERE id = :channelId")
    fun observeChannel(channelId: Long): Flow<ChannelEntity?>

    @Query(
        """
        SELECT COALESCE(u.is_favorite, 0)
        FROM channels c
        LEFT JOIN channel_user_states u
          ON u.profile_id = c.profile_id AND u.provider_key = c.provider_key
        WHERE c.id = :channelId
        """,
    )
    fun observeChannelFavorite(channelId: Long): Flow<Boolean>

    @Query("SELECT * FROM channels WHERE id = :channelId")
    suspend fun getChannel(channelId: Long): ChannelEntity?

    @Query(
        """
        SELECT c.* FROM channels c
        LEFT JOIN channel_user_states u
          ON u.profile_id = c.profile_id AND u.provider_key = c.provider_key
        WHERE c.profile_id = :profileId
          AND c.content_type IN ('LIVE', 'UNKNOWN')
          AND (:category IS NULL OR c.group_name = :category)
          AND (:favoriteOnly = 0 OR COALESCE(u.is_favorite, 0) = 1)
          AND (c.group_name IS NULL OR c.group_name NOT IN (:excludedGroups))
          AND ((CASE WHEN :alphabetical = 1 THEN 0 ELSE c.playlist_position END) < :currentKey
               OR ((CASE WHEN :alphabetical = 1 THEN 0 ELSE c.playlist_position END) = :currentKey
                   AND (c.normalized_name < :currentName
                        OR (c.normalized_name = :currentName AND c.id < :currentId))))
        ORDER BY CASE WHEN :alphabetical = 1 THEN 0 ELSE c.playlist_position END DESC,
                 c.normalized_name DESC, c.id DESC
        LIMIT 1
        """,
    )
    suspend fun previousLiveChannel(
        profileId: Long,
        currentId: Long,
        currentName: String,
        category: String?,
        favoriteOnly: Boolean,
        excludedGroups: List<String> = NO_CATEGORY_EXCLUSIONS,
        alphabetical: Boolean = true,
        currentKey: Long = 0,
    ): ChannelEntity?

    @Query(
        """
        SELECT c.* FROM channels c
        LEFT JOIN channel_user_states u
          ON u.profile_id = c.profile_id AND u.provider_key = c.provider_key
        WHERE c.profile_id = :profileId
          AND c.content_type IN ('LIVE', 'UNKNOWN')
          AND (:category IS NULL OR c.group_name = :category)
          AND (:favoriteOnly = 0 OR COALESCE(u.is_favorite, 0) = 1)
          AND (c.group_name IS NULL OR c.group_name NOT IN (:excludedGroups))
          AND ((CASE WHEN :alphabetical = 1 THEN 0 ELSE c.playlist_position END) > :currentKey
               OR ((CASE WHEN :alphabetical = 1 THEN 0 ELSE c.playlist_position END) = :currentKey
                   AND (c.normalized_name > :currentName
                        OR (c.normalized_name = :currentName AND c.id > :currentId))))
        ORDER BY CASE WHEN :alphabetical = 1 THEN 0 ELSE c.playlist_position END,
                 c.normalized_name, c.id
        LIMIT 1
        """,
    )
    suspend fun nextLiveChannel(
        profileId: Long,
        currentId: Long,
        currentName: String,
        category: String?,
        favoriteOnly: Boolean,
        excludedGroups: List<String> = NO_CATEGORY_EXCLUSIONS,
        alphabetical: Boolean = true,
        currentKey: Long = 0,
    ): ChannelEntity?

    /** Remote number entry: the n-th live channel (0-based) in playlist order. */
    @Query(
        """
        SELECT * FROM channels
        WHERE profile_id = :profileId
          AND content_type IN ('LIVE', 'UNKNOWN')
          AND (group_name IS NULL OR group_name NOT IN (:excludedGroups))
        ORDER BY playlist_position, id
        LIMIT 1 OFFSET :index
        """,
    )
    suspend fun liveChannelAtIndex(
        profileId: Long,
        index: Int,
        excludedGroups: List<String> = NO_CATEGORY_EXCLUSIONS,
    ): ChannelEntity?

    @Query("SELECT * FROM channels WHERE profile_id = :profileId ORDER BY normalized_name")
    suspend fun getChannels(profileId: Long): List<ChannelEntity>

    @Query(
        """
        SELECT * FROM channel_user_states
        WHERE profile_id = :profileId AND provider_key = :providerKey
        """,
    )
    suspend fun getUserState(profileId: Long, providerKey: String): ChannelUserStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUserState(state: ChannelUserStateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecentLiveChannel(item: RecentLiveChannelEntity)

    @Query(
        """
        DELETE FROM recent_live_channels
        WHERE profile_id = :profileId AND channel_key NOT IN (
            SELECT channel_key FROM recent_live_channels
            WHERE profile_id = :profileId
            ORDER BY last_watched_at DESC, channel_key DESC
            LIMIT :limit
        )
        """,
    )
    suspend fun trimRecentLiveChannels(profileId: Long, limit: Int)

    @Query("DELETE FROM recent_live_channels WHERE profile_id = :profileId AND channel_key = :channelKey")
    suspend fun deleteRecentLiveChannel(profileId: Long, channelKey: String)

    @Query(
        """
        SELECT c.id AS content_id, r.channel_key, c.name, c.logo_url AS image_url
        FROM recent_live_channels r
        INNER JOIN channels c ON c.profile_id = r.profile_id AND c.provider_key = r.channel_key
        WHERE r.profile_id = :profileId AND c.content_type IN ('LIVE', 'UNKNOWN')
          AND (c.group_name IS NULL OR c.group_name NOT IN (:excludedGroups))
        ORDER BY r.last_watched_at DESC, r.channel_key DESC
        LIMIT :limit
        """,
    )
    fun observeRecentM3uLiveChannels(
        profileId: Long,
        limit: Int,
        excludedGroups: List<String> = NO_CATEGORY_EXCLUSIONS,
    ): Flow<List<RecentLiveChannelItem>>
}
