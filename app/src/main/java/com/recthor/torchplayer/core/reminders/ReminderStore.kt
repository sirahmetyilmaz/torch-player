package com.recthor.torchplayer.core.reminders

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** "Remind me" for an upcoming program. [channelId] is the M3U row id or the Xtream stream id. */
data class ProgramReminder(
    val profileId: Long,
    val sourceType: String,
    val channelId: Long,
    val channelName: String,
    val title: String,
    val startMs: Long,
    val endMs: Long,
) {
    val key: String get() = "$profileId:$sourceType:$channelId:$startMs"
    /** Stable id for the alarm and the notification. */
    val requestCode: Int get() = key.hashCode()
}

class ReminderStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("program_reminders", Context.MODE_PRIVATE)
    private val mutableReminders = MutableStateFlow(load())
    val reminders: StateFlow<List<ProgramReminder>> = mutableReminders.asStateFlow()

    fun isSet(key: String) = mutableReminders.value.any { it.key == key }

    fun add(reminder: ProgramReminder) {
        save((mutableReminders.value.filterNot { it.key == reminder.key } + reminder).sortedBy { it.startMs })
    }

    fun remove(key: String) = save(mutableReminders.value.filterNot { it.key == key })

    fun find(key: String): ProgramReminder? = mutableReminders.value.firstOrNull { it.key == key }

    /** Forgets programs that have already ended. */
    fun prune(nowMs: Long) {
        val kept = mutableReminders.value.filter { it.endMs > nowMs }
        if (kept.size != mutableReminders.value.size) save(kept)
    }

    private fun load(): List<ProgramReminder> = runCatching {
        val array = JSONArray(preferences.getString(KEY, "[]"))
        (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.let {
                ProgramReminder(
                    it.getLong("profile"), it.getString("source"), it.getLong("channel"),
                    it.optString("channelName"), it.getString("title"), it.getLong("start"), it.getLong("end"),
                )
            }
        }
    }.getOrDefault(emptyList())

    private fun save(list: List<ProgramReminder>) {
        val array = JSONArray()
        list.forEach {
            array.put(
                JSONObject().put("profile", it.profileId).put("source", it.sourceType).put("channel", it.channelId)
                    .put("channelName", it.channelName).put("title", it.title).put("start", it.startMs).put("end", it.endMs),
            )
        }
        preferences.edit().putString(KEY, array.toString()).apply()
        mutableReminders.value = list
    }

    private companion object { const val KEY = "reminders" }
}
