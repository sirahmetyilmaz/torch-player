package com.recthor.torchplayer.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index

@Entity(
    tableName = "epg_programs",
    primaryKeys = ["profile_id", "channel_id", "start_time"],
    indices = [Index(value = ["profile_id", "channel_id", "start_time", "end_time"]), Index(value = ["profile_id", "end_time"])],
)
data class EpgProgramEntity(
    @ColumnInfo(name = "profile_id") val profileId: Long,
    @ColumnInfo(name = "channel_id") val channelId: String,
    @ColumnInfo(name = "start_time") val startTime: Long,
    @ColumnInfo(name = "end_time") val endTime: Long,
    val title: String,
    val subtitle: String? = null,
    val description: String? = null,
    val category: String? = null,
    @ColumnInfo(name = "episode_num") val episodeNum: String? = null,
)

@Entity(
    tableName = "epg_program_staging",
    primaryKeys = ["profile_id", "generation", "channel_id", "start_time"],
    indices = [Index(value = ["profile_id", "generation"])],
)
data class EpgProgramStagingEntity(
    @ColumnInfo(name = "profile_id") val profileId: Long,
    val generation: String,
    @ColumnInfo(name = "channel_id") val channelId: String,
    @ColumnInfo(name = "start_time") val startTime: Long,
    @ColumnInfo(name = "end_time") val endTime: Long,
    val title: String,
    val subtitle: String? = null,
    val description: String? = null,
    val category: String? = null,
    @ColumnInfo(name = "episode_num") val episodeNum: String? = null,
)

data class EpgNowNext(
    @ColumnInfo(name = "current_program_title") val currentTitle: String,
    @ColumnInfo(name = "current_program_start") val currentStart: Long,
    @ColumnInfo(name = "current_program_end") val currentEnd: Long,
    @ColumnInfo(name = "current_program_description") val currentDescription: String?,
    @ColumnInfo(name = "current_program_category") val currentCategory: String?,
    @ColumnInfo(name = "next_program_title") val nextTitle: String?,
    @ColumnInfo(name = "next_program_start") val nextStart: Long?,
)
