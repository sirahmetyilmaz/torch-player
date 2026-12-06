package com.iptvplayerrec.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface EpgDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPrograms(items: List<EpgProgramEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertStaging(items: List<EpgProgramStagingEntity>)
    @Query("DELETE FROM epg_program_staging WHERE profile_id = :profileId") suspend fun clearStaging(profileId: Long)
    @Query("DELETE FROM epg_programs WHERE profile_id = :profileId") suspend fun clearPrograms(profileId: Long)
    @Query("INSERT OR REPLACE INTO epg_programs(profile_id,channel_id,start_time,end_time,title,subtitle,description,category,episode_num) SELECT profile_id,channel_id,start_time,end_time,title,subtitle,description,category,episode_num FROM epg_program_staging WHERE profile_id=:profileId AND generation=:generation") suspend fun activateStaging(profileId: Long, generation: String)

    @Query("DELETE FROM epg_programs WHERE profile_id = :profileId AND end_time < :before")
    suspend fun cleanup(profileId: Long, before: Long)

    @Query("SELECT COUNT(*) FROM epg_programs WHERE profile_id = :profileId")
    suspend fun countPrograms(profileId: Long): Int

    @Query("SELECT * FROM epg_programs WHERE profile_id = :profileId AND channel_id = :channelId AND start_time <= :now AND end_time > :now ORDER BY start_time DESC LIMIT 1")
    fun observeCurrent(profileId: Long, channelId: String, now: Long): Flow<EpgProgramEntity?>

    @Query("SELECT * FROM epg_programs WHERE profile_id = :profileId AND channel_id = :channelId AND start_time >= :now ORDER BY start_time LIMIT 1")
    fun observeNext(profileId: Long, channelId: String, now: Long): Flow<EpgProgramEntity?>

    @Query(
        """
        SELECT cur.title AS current_program_title,
               cur.start_time AS current_program_start,
               cur.end_time AS current_program_end,
               cur.description AS current_program_description,
               cur.category AS current_program_category,
               nxt.title AS next_program_title,
               nxt.start_time AS next_program_start
        FROM epg_programs cur
        LEFT JOIN epg_programs nxt
          ON nxt.profile_id = cur.profile_id
         AND nxt.channel_id = cur.channel_id
         AND nxt.start_time >= cur.end_time
        WHERE cur.profile_id = :profileId
          AND cur.channel_id = :channelId
          AND cur.start_time <= :now
          AND cur.end_time > :now
        ORDER BY cur.start_time DESC, nxt.start_time
        LIMIT 1
        """,
    )
    fun observeNowNext(profileId: Long, channelId: String, now: Long): Flow<EpgNowNext?>

    /** Guide row for an Xtream live stream: its programs overlapping [from, to). */
    @Query(
        """
        SELECT p.* FROM epg_programs p
        JOIN xtream_live l ON l.profile_id = p.profile_id AND l.epg_channel_id = p.channel_id
        WHERE l.profile_id = :profileId AND l.provider_stream_id = :streamId
          AND p.end_time > :from AND p.start_time < :to
        ORDER BY p.start_time
        """,
    )
    fun observeXtreamGuide(profileId: Long, streamId: Long, from: Long, to: Long): Flow<List<EpgProgramEntity>>

    /** Guide row for an M3U channel (matched through its tvg-id). */
    @Query(
        """
        SELECT p.* FROM epg_programs p
        JOIN channels c ON c.profile_id = p.profile_id AND c.tvg_id = p.channel_id
        WHERE c.id = :channelId
          AND p.end_time > :from AND p.start_time < :to
        ORDER BY p.start_time
        """,
    )
    fun observeM3uGuide(channelId: Long, from: Long, to: Long): Flow<List<EpgProgramEntity>>
}
