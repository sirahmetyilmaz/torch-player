package com.recthor.torchplayer.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Keeps one viewer's personal rows (favorites, "Listem", watch progress, recent channels) in
 * the live tables and parks everybody else's in side tables. Switching viewer swaps the rows in
 * one transaction, so every existing query keeps working untouched.
 *
 * The side tables are created on demand and copy whatever columns the live tables have, so
 * they follow future schema changes without a Room migration.
 */
class UserStateSwapper(private val database: IptvDatabase) {

    /** Viewer whose rows are currently in the live tables. */
    suspend fun checkedOutUser(): Long = withContext(Dispatchers.IO) {
        val db = database.openHelper.writableDatabase
        ensureMeta(db)
        db.query("SELECT user_id FROM $META LIMIT 1").use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else MAIN_USER }
    }

    suspend fun switchTo(userId: Long) = withContext(Dispatchers.IO) {
        database.runInTransaction {
            val db = database.openHelper.writableDatabase
            ensureMeta(db)
            val current = db.query("SELECT user_id FROM $META LIMIT 1").use { if (it.moveToFirst()) it.getLong(0) else MAIN_USER }
            if (current == userId) return@runInTransaction
            TABLES.forEach { table -> swap(db, table, current, userId) }
            db.execSQL("DELETE FROM $META")
            db.execSQL("INSERT INTO $META(user_id) VALUES (?)", arrayOf<Any>(userId))
        }
    }

    /** Drops a viewer's parked rows (the viewer must not be the checked-out one). */
    suspend fun forget(userId: Long) = withContext(Dispatchers.IO) {
        database.runInTransaction {
            val db = database.openHelper.writableDatabase
            TABLES.forEach { table ->
                if (tableExists(db, stash(table))) db.execSQL("DELETE FROM ${stash(table)} WHERE user_id = ?", arrayOf<Any>(userId))
            }
        }
    }

    private fun swap(db: SupportSQLiteDatabase, table: String, from: Long, to: Long) {
        val stash = stash(table)
        val columns = columns(db, table)
        if (columns.isEmpty()) return
        if (!tableExists(db, stash)) {
            db.execSQL("CREATE TABLE $stash AS SELECT 0 AS user_id, * FROM $table WHERE 0")
        }
        val parked = columns(db, stash)
        (columns - parked.toSet()).forEach { db.execSQL("ALTER TABLE $stash ADD COLUMN \"$it\"") }
        val list = columns.joinToString(",") { "\"$it\"" }
        db.execSQL("DELETE FROM $stash WHERE user_id = ?", arrayOf<Any>(from))
        db.execSQL("INSERT INTO $stash(user_id,$list) SELECT ?, $list FROM $table", arrayOf<Any>(from))
        db.execSQL("DELETE FROM $table")
        // Rows of sources deleted meanwhile are dropped instead of breaking the foreign key.
        val profileFilter = if ("profile_id" in columns) " AND profile_id IN (SELECT id FROM playlist_profiles)" else ""
        db.execSQL("INSERT OR IGNORE INTO $table($list) SELECT $list FROM $stash WHERE user_id = ?$profileFilter", arrayOf<Any>(to))
        db.execSQL("DELETE FROM $stash WHERE user_id = ?", arrayOf<Any>(to))
    }

    private fun ensureMeta(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS $META (user_id INTEGER NOT NULL)")
    }

    private fun columns(db: SupportSQLiteDatabase, table: String): List<String> =
        db.query("PRAGMA table_info(\"$table\")").use { cursor ->
            val nameIndex = cursor.getColumnIndexOrThrow("name")
            buildList { while (cursor.moveToNext()) add(cursor.getString(nameIndex)) }
        }.filterNot { it == "user_id" }

    private fun tableExists(db: SupportSQLiteDatabase, table: String): Boolean =
        db.query("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf<Any>(table)).use { it.moveToFirst() }

    private fun stash(table: String) = "user_stash_$table"

    private companion object {
        const val MAIN_USER = 0L
        const val META = "user_stash_meta"
        val TABLES = listOf("channel_user_states", "content_user_states", "recent_live_channels")
    }
}
