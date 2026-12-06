package com.recthor.torchplayer.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        PlaylistProfileEntity::class,
        ChannelEntity::class,
        ChannelUserStateEntity::class,
        ChannelStagingEntity::class,
        XtreamAccountEntity::class,
        ContentCategoryEntity::class,
        XtreamLiveEntity::class,
        MovieEntity::class,
        MovieDetailEntity::class,
        SeriesEntity::class,
        SeriesDetailCacheEntity::class,
        SeasonEntity::class,
        EpisodeEntity::class,
        ContentUserStateEntity::class,
        RecentLiveChannelEntity::class,
        EpgProgramEntity::class,
        EpgProgramStagingEntity::class,
    ],
    version = 11,
    exportSchema = true,
)
abstract class IptvDatabase : RoomDatabase() {
    abstract fun iptvDao(): IptvDao
    abstract fun xtreamDao(): XtreamDao
    abstract fun epgDao(): EpgDao

    companion object {
        fun create(context: Context): IptvDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                IptvDatabase::class.java,
                "iptv-library.db",
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11).build()

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE channels ADD COLUMN group_order INTEGER NOT NULL DEFAULT 2147483647")
                db.execSQL("ALTER TABLE channels ADD COLUMN content_type TEXT NOT NULL DEFAULT 'UNKNOWN'")
                db.execSQL("ALTER TABLE channel_staging ADD COLUMN group_order INTEGER NOT NULL DEFAULT 2147483647")
                db.execSQL("ALTER TABLE channel_staging ADD COLUMN content_type TEXT NOT NULL DEFAULT 'UNKNOWN'")
                db.execSQL("DROP INDEX IF EXISTS index_channels_profile_id_group_name_normalized_name")
                db.execSQL("DROP INDEX IF EXISTS index_channel_staging_profile_id_sync_generation")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_channels_profile_id_content_type_group_name_normalized_name " +
                        "ON channels(profile_id, content_type, group_name, normalized_name)",
                )
            }
        }

        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playlist_profiles ADD COLUMN source_type TEXT NOT NULL DEFAULT 'M3U'")
                db.execSQL("ALTER TABLE playlist_profiles ADD COLUMN server_url TEXT")
                db.execSQL("ALTER TABLE playlist_profiles ADD COLUMN username_secret TEXT")
                db.execSQL("ALTER TABLE playlist_profiles ADD COLUMN password_secret TEXT")
                db.execSQL("""CREATE TABLE IF NOT EXISTS xtream_accounts (profile_id INTEGER NOT NULL PRIMARY KEY, status TEXT, expires_at INTEGER, created_at INTEGER, active_connections INTEGER, max_connections INTEGER, server_timezone TEXT, allowed_output_formats TEXT, FOREIGN KEY(profile_id) REFERENCES playlist_profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE)""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS content_categories (profile_id INTEGER NOT NULL, content_type TEXT NOT NULL, provider_category_id TEXT NOT NULL, name TEXT NOT NULL, sort_order INTEGER NOT NULL, sync_generation TEXT NOT NULL, PRIMARY KEY(profile_id, content_type, provider_category_id), FOREIGN KEY(profile_id) REFERENCES playlist_profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE)""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_content_categories_profile_id_content_type_sort_order ON content_categories(profile_id, content_type, sort_order)")
                db.execSQL("""CREATE TABLE IF NOT EXISTS xtream_live (profile_id INTEGER NOT NULL, provider_stream_id INTEGER NOT NULL, name TEXT NOT NULL, normalized_name TEXT NOT NULL, provider_category_id TEXT, stream_icon TEXT, epg_channel_id TEXT, channel_number INTEGER, added_at INTEGER, tv_archive INTEGER NOT NULL, tv_archive_duration INTEGER, custom_sid TEXT, direct_source TEXT, container_extension TEXT, sync_generation TEXT NOT NULL, PRIMARY KEY(profile_id, provider_stream_id), FOREIGN KEY(profile_id) REFERENCES playlist_profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE)""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_xtream_live_profile_id_provider_category_id_normalized_name ON xtream_live(profile_id, provider_category_id, normalized_name)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_xtream_live_profile_id_sync_generation ON xtream_live(profile_id, sync_generation)")
                db.execSQL("""CREATE TABLE IF NOT EXISTS movies (profile_id INTEGER NOT NULL, provider_stream_id INTEGER NOT NULL, name TEXT NOT NULL, normalized_name TEXT NOT NULL, provider_category_id TEXT, stream_icon TEXT, container_extension TEXT, added_at INTEGER, rating REAL, rating_5_based REAL, direct_source TEXT, sync_generation TEXT NOT NULL, PRIMARY KEY(profile_id, provider_stream_id), FOREIGN KEY(profile_id) REFERENCES playlist_profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE)""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_movies_profile_id_provider_category_id_normalized_name ON movies(profile_id, provider_category_id, normalized_name)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_movies_profile_id_sync_generation ON movies(profile_id, sync_generation)")
                db.execSQL("""CREATE TABLE IF NOT EXISTS movie_details (profile_id INTEGER NOT NULL, provider_stream_id INTEGER NOT NULL, plot TEXT, cast TEXT, director TEXT, genre TEXT, release_date TEXT, duration TEXT, duration_seconds INTEGER, youtube_trailer TEXT, backdrop TEXT, tmdb_id TEXT, fetched_at INTEGER NOT NULL, PRIMARY KEY(profile_id, provider_stream_id), FOREIGN KEY(profile_id, provider_stream_id) REFERENCES movies(profile_id, provider_stream_id) ON UPDATE NO ACTION ON DELETE CASCADE)""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS series (profile_id INTEGER NOT NULL, provider_series_id INTEGER NOT NULL, name TEXT NOT NULL, normalized_name TEXT NOT NULL, provider_category_id TEXT, cover TEXT, plot TEXT, cast TEXT, director TEXT, genre TEXT, release_date TEXT, rating REAL, backdrop TEXT, last_modified INTEGER, tmdb_id TEXT, youtube_trailer TEXT, sync_generation TEXT NOT NULL, PRIMARY KEY(profile_id, provider_series_id), FOREIGN KEY(profile_id) REFERENCES playlist_profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE)""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_series_profile_id_provider_category_id_normalized_name ON series(profile_id, provider_category_id, normalized_name)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_series_profile_id_sync_generation ON series(profile_id, sync_generation)")
                db.execSQL("""CREATE TABLE IF NOT EXISTS series_detail_cache (profile_id INTEGER NOT NULL, provider_series_id INTEGER NOT NULL, fetched_at INTEGER NOT NULL, PRIMARY KEY(profile_id, provider_series_id), FOREIGN KEY(profile_id, provider_series_id) REFERENCES series(profile_id, provider_series_id) ON UPDATE NO ACTION ON DELETE CASCADE)""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS seasons (profile_id INTEGER NOT NULL, provider_series_id INTEGER NOT NULL, season_number INTEGER NOT NULL, name TEXT, episode_count INTEGER NOT NULL, sort_order INTEGER NOT NULL, PRIMARY KEY(profile_id, provider_series_id, season_number), FOREIGN KEY(profile_id, provider_series_id) REFERENCES series(profile_id, provider_series_id) ON UPDATE NO ACTION ON DELETE CASCADE)""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_seasons_profile_id_provider_series_id_sort_order ON seasons(profile_id, provider_series_id, sort_order)")
                db.execSQL("""CREATE TABLE IF NOT EXISTS episodes (profile_id INTEGER NOT NULL, provider_episode_id INTEGER NOT NULL, provider_series_id INTEGER NOT NULL, season_number INTEGER NOT NULL, episode_number INTEGER, title TEXT NOT NULL, container_extension TEXT, duration TEXT, duration_seconds INTEGER, direct_source TEXT, image TEXT, rating REAL, release_date TEXT, plot TEXT, sort_order INTEGER NOT NULL, PRIMARY KEY(profile_id, provider_episode_id), FOREIGN KEY(profile_id, provider_series_id) REFERENCES series(profile_id, provider_series_id) ON UPDATE NO ACTION ON DELETE CASCADE)""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_episodes_profile_id_provider_series_id_season_number_sort_order ON episodes(profile_id, provider_series_id, season_number, sort_order)")
                db.execSQL("""CREATE TABLE IF NOT EXISTS content_user_states (profile_id INTEGER NOT NULL, content_type TEXT NOT NULL, provider_content_id INTEGER NOT NULL, is_favorite INTEGER NOT NULL, updated_at INTEGER NOT NULL, PRIMARY KEY(profile_id, content_type, provider_content_id), FOREIGN KEY(profile_id) REFERENCES playlist_profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE)""")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_content_user_states_profile_id ON content_user_states(profile_id)")
            }
        }

        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val replacements = listOf(
                    "Ç" to "c",
                    "ç" to "c",
                    "Ğ" to "g",
                    "ğ" to "g",
                    "İ" to "i",
                    "ı" to "i",
                    "I" to "i",
                    "Ö" to "o",
                    "ö" to "o",
                    "Ş" to "s",
                    "ş" to "s",
                    "Ü" to "u",
                    "ü" to "u",
                )
                listOf("channels", "channel_staging", "xtream_live", "movies", "series").forEach { table ->
                    replacements.forEach { (source, replacement) ->
                        db.execSQL(
                            "UPDATE $table SET normalized_name = REPLACE(normalized_name, ?, ?)",
                            arrayOf(source, replacement),
                        )
                    }
                    db.execSQL("UPDATE $table SET normalized_name = LOWER(normalized_name)")
                }
            }
        }

        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE content_user_states ADD COLUMN position_ms INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE content_user_states ADD COLUMN duration_ms INTEGER")
                db.execSQL("ALTER TABLE content_user_states ADD COLUMN last_watched_at INTEGER")
                db.execSQL("ALTER TABLE content_user_states ADD COLUMN is_completed INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_content_user_states_profile_id_content_type_last_watched_at " +
                        "ON content_user_states(profile_id, content_type, last_watched_at)",
                )
            }
        }
        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS epg_programs (profile_id INTEGER NOT NULL, channel_id TEXT NOT NULL, start_time INTEGER NOT NULL, end_time INTEGER NOT NULL, title TEXT NOT NULL, subtitle TEXT, description TEXT, category TEXT, episode_num TEXT, PRIMARY KEY(profile_id, channel_id, start_time))")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_epg_programs_profile_id_channel_id_start_time_end_time ON epg_programs(profile_id, channel_id, start_time, end_time)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_epg_programs_profile_id_end_time ON epg_programs(profile_id, end_time)")
            }
        }
        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playlist_profiles ADD COLUMN xmltv_url TEXT")
            }
        }
        internal val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS epg_program_staging (profile_id INTEGER NOT NULL, generation TEXT NOT NULL, channel_id TEXT NOT NULL, start_time INTEGER NOT NULL, end_time INTEGER NOT NULL, title TEXT NOT NULL, subtitle TEXT, description TEXT, category TEXT, episode_num TEXT, PRIMARY KEY(profile_id,generation,channel_id,start_time))")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_epg_program_staging_profile_id_generation ON epg_program_staging(profile_id,generation)")
            }
        }
        internal val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playlist_profiles ADD COLUMN epg_updated_at INTEGER")
            }
        }
        internal val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE content_user_states ADD COLUMN is_dismissed INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS recent_live_channels (" +
                        "profile_id INTEGER NOT NULL, channel_key TEXT NOT NULL, last_watched_at INTEGER NOT NULL, " +
                        "PRIMARY KEY(profile_id, channel_key), " +
                        "FOREIGN KEY(profile_id) REFERENCES playlist_profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_recent_live_channels_profile_id_last_watched_at " +
                        "ON recent_live_channels(profile_id, last_watched_at)",
                )
            }
        }
        internal val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE channels ADD COLUMN playlist_position INTEGER NOT NULL DEFAULT 2147483647")
                db.execSQL("ALTER TABLE channel_staging ADD COLUMN playlist_position INTEGER NOT NULL DEFAULT 2147483647")
                // Row ids follow first-import order, the best approximation of playlist order until the
                // next refresh writes exact positions.
                db.execSQL("UPDATE channels SET playlist_position = id")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_channels_profile_id_content_type_playlist_position " +
                        "ON channels(profile_id, content_type, playlist_position)",
                )
            }
        }
    }
}
