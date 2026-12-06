package com.recthor.torchplayer.data.local

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class IptvDatabaseMigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val databaseName = "migration-2-10.db"

    @After
    fun tearDown() {
        context.deleteDatabase(databaseName)
    }

    @Test
    fun `version 2 migrates to 10 without losing M3U library or favorites`() = runBlocking {
        createVersion2Database()

        val database = Room.databaseBuilder(context, IptvDatabase::class.java, databaseName)
            .addMigrations(
                IptvDatabase.MIGRATION_2_3,
                IptvDatabase.MIGRATION_3_4,
                IptvDatabase.MIGRATION_4_5,
                IptvDatabase.MIGRATION_5_6,
                IptvDatabase.MIGRATION_6_7,
                IptvDatabase.MIGRATION_7_8,
                IptvDatabase.MIGRATION_8_9,
                IptvDatabase.MIGRATION_9_10,
                IptvDatabase.MIGRATION_10_11,
            )
            .allowMainThreadQueries()
            .build()

        val sqlite = database.openHelper.writableDatabase
        assertEquals(11, sqlite.version)
        sqlite.query("SELECT profile_id FROM xtream_accounts LIMIT 1").close()

        val profile = requireNotNull(database.iptvDao().getProfile(1))
        assertEquals(SourceType.M3U.name, profile.sourceType)
        assertEquals(1, profile.channelCount)

        sqlite.query("SELECT COUNT(*) FROM channels WHERE profile_id = 1").use { cursor ->
            cursor.moveToFirst()
            assertEquals(1, cursor.getInt(0))
        }
        sqlite.query("SELECT is_favorite FROM channel_user_states WHERE profile_id = 1").use { cursor ->
            cursor.moveToFirst()
            assertEquals(1, cursor.getInt(0))
        }
        sqlite.query("SELECT COUNT(*) FROM content_user_states WHERE is_dismissed = 0").use { cursor ->
            cursor.moveToFirst()
            assertEquals(0, cursor.getInt(0))
        }
        sqlite.query("SELECT COUNT(*) FROM recent_live_channels").use { cursor ->
            cursor.moveToFirst()
            assertEquals(0, cursor.getInt(0))
        }
        sqlite.query("SELECT normalized_name FROM channels WHERE id = 1").use { cursor ->
            cursor.moveToFirst()
            assertEquals("sampiyon", cursor.getString(0))
        }
        database.close()
    }

    @Test
    fun `version 3 backfills M3U and Xtream search names without losing favorites`() = runBlocking {
        createVersion3Database()

        val database = Room.databaseBuilder(context, IptvDatabase::class.java, databaseName)
            .addMigrations(
                IptvDatabase.MIGRATION_3_4,
                IptvDatabase.MIGRATION_4_5,
                IptvDatabase.MIGRATION_5_6,
                IptvDatabase.MIGRATION_6_7,
                IptvDatabase.MIGRATION_7_8,
                IptvDatabase.MIGRATION_8_9,
                IptvDatabase.MIGRATION_9_10,
                IptvDatabase.MIGRATION_10_11,
            )
            .allowMainThreadQueries()
            .build()
        val sqlite = database.openHelper.writableDatabase

        assertEquals(11, sqlite.version)
        listOf(
            "channels" to "sampiyon",
            "channel_staging" to "istanbul",
            "xtream_live" to "gonul",
            "movies" to "cukur",
            "series" to "uc kiz kardes",
        ).forEach { (table, expected) ->
            sqlite.query("SELECT normalized_name FROM $table LIMIT 1").use { cursor ->
                cursor.moveToFirst()
                assertEquals(expected, cursor.getString(0))
            }
        }
        sqlite.query("SELECT is_favorite FROM content_user_states WHERE profile_id = 2").use { cursor ->
            cursor.moveToFirst()
            assertEquals(1, cursor.getInt(0))
        }
        database.close()
    }

    @Test
    fun `version 4 adds watch progress without losing favorite state`() = runBlocking {
        createVersion4Database()

        val database = Room.databaseBuilder(context, IptvDatabase::class.java, databaseName)
            .addMigrations(
                IptvDatabase.MIGRATION_4_5,
                IptvDatabase.MIGRATION_5_6,
                IptvDatabase.MIGRATION_6_7,
                IptvDatabase.MIGRATION_7_8,
                IptvDatabase.MIGRATION_8_9,
                IptvDatabase.MIGRATION_9_10,
                IptvDatabase.MIGRATION_10_11,
            )
            .allowMainThreadQueries()
            .build()
        val sqlite = database.openHelper.writableDatabase

        assertEquals(11, sqlite.version)
        sqlite.query(
            """SELECT is_favorite, position_ms, duration_ms, last_watched_at, is_completed
                FROM content_user_states WHERE profile_id = 2 AND content_type = 'MOVIE'""",
        ).use { cursor ->
            cursor.moveToFirst()
            assertEquals(1, cursor.getInt(0))
            assertEquals(0L, cursor.getLong(1))
            assertEquals(true, cursor.isNull(2))
            assertEquals(true, cursor.isNull(3))
            assertEquals(0, cursor.getInt(4))
        }
        sqlite.query("SELECT xmltv_url, epg_updated_at FROM playlist_profiles WHERE id = 2").use { cursor ->
            cursor.moveToFirst()
            assertEquals(true, cursor.isNull(0))
            assertEquals(true, cursor.isNull(1))
        }
        sqlite.query("SELECT COUNT(*) FROM epg_programs").use { cursor ->
            cursor.moveToFirst()
            assertEquals(0, cursor.getInt(0))
        }
        database.close()
    }

    private fun createVersion4Database() {
        createVersion3Database()
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(databaseName)
            .callback(
                object : SupportSQLiteOpenHelper.Callback(4) {
                    override fun onConfigure(db: SupportSQLiteDatabase) {
                        db.setForeignKeyConstraintsEnabled(true)
                    }

                    override fun onCreate(db: SupportSQLiteDatabase) = Unit

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        IptvDatabase.MIGRATION_3_4.migrate(db)
                    }
                },
            )
            .build()

        FrameworkSQLiteOpenHelperFactory().create(configuration).use { helper ->
            helper.writableDatabase
        }
    }

    private fun createVersion3Database() {
        createVersion2Database()
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(databaseName)
            .callback(
                object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onConfigure(db: SupportSQLiteDatabase) {
                        db.setForeignKeyConstraintsEnabled(true)
                    }

                    override fun onCreate(db: SupportSQLiteDatabase) = Unit

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        IptvDatabase.MIGRATION_2_3.migrate(db)
                    }
                },
            )
            .build()

        FrameworkSQLiteOpenHelperFactory().create(configuration).use { helper ->
            val db = helper.writableDatabase
            db.execSQL("""INSERT INTO channel_staging (profile_id, sync_generation, provider_key, name, normalized_name, stream_url, group_order, content_type) VALUES (1, 'next', 'staged', 'İstanbul', 'istanbul', 'https://example.test/staged.ts', 0, 'LIVE')""")
            db.execSQL("""INSERT INTO playlist_profiles (id, name, source_url, enabled, created_at, channel_count, source_type, server_url, username_secret, password_secret) VALUES (2, 'Xtream', '', 1, 1, 3, 'XTREAM', 'https://example.test', 'user', 'pass')""")
            db.execSQL("""INSERT INTO xtream_live (profile_id, provider_stream_id, name, normalized_name, tv_archive, sync_generation) VALUES (2, 10, 'Gönül', 'gönül', 0, 'g')""")
            db.execSQL("""INSERT INTO movies (profile_id, provider_stream_id, name, normalized_name, sync_generation) VALUES (2, 20, 'Çukur', 'çukur', 'g')""")
            db.execSQL("""INSERT INTO series (profile_id, provider_series_id, name, normalized_name, sync_generation) VALUES (2, 30, 'Üç Kız Kardeş', 'üç kız kardeş', 'g')""")
            db.execSQL("""INSERT INTO content_user_states (profile_id, content_type, provider_content_id, is_favorite, updated_at) VALUES (2, 'MOVIE', 20, 1, 3)""")
        }
    }

    private fun createVersion2Database() {
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(databaseName)
            .callback(
                object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onConfigure(db: SupportSQLiteDatabase) {
                        db.setForeignKeyConstraintsEnabled(true)
                    }

                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("""CREATE TABLE IF NOT EXISTS playlist_profiles (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, source_url TEXT NOT NULL, enabled INTEGER NOT NULL, created_at INTEGER NOT NULL, last_updated_at INTEGER, channel_count INTEGER NOT NULL, active_generation TEXT)""")
                        db.execSQL("""CREATE TABLE IF NOT EXISTS channels (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, profile_id INTEGER NOT NULL, provider_key TEXT NOT NULL, name TEXT NOT NULL, normalized_name TEXT NOT NULL, stream_url TEXT NOT NULL, group_name TEXT, group_order INTEGER NOT NULL, content_type TEXT NOT NULL, logo_url TEXT, tvg_id TEXT, tvg_name TEXT, channel_number TEXT, catchup_type TEXT, catchup_source TEXT, catchup_days INTEGER, sync_generation TEXT NOT NULL, FOREIGN KEY(profile_id) REFERENCES playlist_profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE)""")
                        db.execSQL("""CREATE TABLE IF NOT EXISTS channel_user_states (profile_id INTEGER NOT NULL, provider_key TEXT NOT NULL, is_favorite INTEGER NOT NULL, updated_at INTEGER NOT NULL, PRIMARY KEY(profile_id, provider_key), FOREIGN KEY(profile_id) REFERENCES playlist_profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE)""")
                        db.execSQL("""CREATE TABLE IF NOT EXISTS channel_staging (profile_id INTEGER NOT NULL, sync_generation TEXT NOT NULL, provider_key TEXT NOT NULL, name TEXT NOT NULL, normalized_name TEXT NOT NULL, stream_url TEXT NOT NULL, group_name TEXT, group_order INTEGER NOT NULL, content_type TEXT NOT NULL, logo_url TEXT, tvg_id TEXT, tvg_name TEXT, channel_number TEXT, catchup_type TEXT, catchup_source TEXT, catchup_days INTEGER, PRIMARY KEY(profile_id, sync_generation, provider_key), FOREIGN KEY(profile_id) REFERENCES playlist_profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE)""")
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_channels_profile_id_provider_key ON channels(profile_id, provider_key)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS index_channels_profile_id_content_type_group_name_normalized_name ON channels(profile_id, content_type, group_name, normalized_name)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS index_channels_profile_id_sync_generation ON channels(profile_id, sync_generation)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS index_channel_user_states_profile_id ON channel_user_states(profile_id)")

                        db.execSQL("""INSERT INTO playlist_profiles (id, name, source_url, enabled, created_at, last_updated_at, channel_count, active_generation) VALUES (1, 'M3U Kaynağı', 'https://example.test/list.m3u', 1, 1, 2, 1, 'generation-1')""")
                        db.execSQL("""INSERT INTO channels (id, profile_id, provider_key, name, normalized_name, stream_url, group_name, group_order, content_type, sync_generation) VALUES (1, 1, 'provider-key', 'Şampiyon', 'şampiyon', 'https://example.test/live.ts', 'Ulusal', 0, 'LIVE', 'generation-1')""")
                        db.execSQL("""INSERT INTO channel_user_states (profile_id, provider_key, is_favorite, updated_at) VALUES (1, 'provider-key', 1, 3)""")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                },
            )
            .build()

        FrameworkSQLiteOpenHelperFactory().create(configuration).use { helper ->
            helper.writableDatabase
        }
    }
}
