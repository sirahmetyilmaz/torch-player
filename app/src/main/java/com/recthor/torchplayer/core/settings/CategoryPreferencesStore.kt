package com.recthor.torchplayer.core.settings

import android.content.Context
import com.recthor.torchplayer.data.m3u.ContentType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine

/**
 * Per source and per section category choices: hidden categories, pinned categories (in pin
 * order) and the last opened category. Ids are Xtream provider category ids or M3U group names.
 */
class CategoryPreferencesStore(
    context: Context,
    /** Viewer whose choices are read and written; the main viewer (0) keeps the original keys. */
    private val activeUser: StateFlow<Long> = MutableStateFlow(0L),
) {
    private val preferences = context.applicationContext.getSharedPreferences("category_preferences", Context.MODE_PRIVATE)

    /** Bumped on every write so observers re-read. */
    private val version = MutableStateFlow(0)

    fun hiddenCategories(profileId: Long, type: ContentType): Flow<Set<String>> =
        combine(version, activeUser) { _, _ -> hiddenNow(profileId, type) }.distinctUntilChanged()

    fun pinnedCategories(profileId: Long, type: ContentType): Flow<List<String>> =
        combine(version, activeUser) { _, _ -> pinnedNow(profileId, type) }.distinctUntilChanged()

    fun hiddenNow(profileId: Long, type: ContentType): Set<String> =
        decode(preferences.getString(key(KIND_HIDDEN, profileId, type), null)).toSet()

    fun pinnedNow(profileId: Long, type: ContentType): List<String> =
        decode(preferences.getString(key(KIND_PINNED, profileId, type), null))

    fun lastCategory(profileId: Long, type: ContentType): String? =
        preferences.getString(key(KIND_LAST, profileId, type), null)

    fun setHidden(profileId: Long, type: ContentType, categoryId: String, hidden: Boolean) {
        val current = decode(preferences.getString(key(KIND_HIDDEN, profileId, type), null))
        val updated = if (hidden) (current + categoryId).distinct() else current - categoryId
        val edit = preferences.edit().putString(key(KIND_HIDDEN, profileId, type), encode(updated))
        if (hidden) {
            // A hidden category can neither stay pinned nor be reopened automatically.
            edit.putString(key(KIND_PINNED, profileId, type), encode(pinnedNow(profileId, type) - categoryId))
            if (lastCategory(profileId, type) == categoryId) edit.remove(key(KIND_LAST, profileId, type))
        }
        edit.apply()
        version.value++
    }

    fun setPinned(profileId: Long, type: ContentType, categoryId: String, pinned: Boolean) {
        val current = pinnedNow(profileId, type)
        val updated = if (pinned) (current - categoryId) + categoryId else current - categoryId
        preferences.edit().putString(key(KIND_PINNED, profileId, type), encode(updated)).apply()
        version.value++
    }

    fun setLastCategory(profileId: Long, type: ContentType, categoryId: String?) {
        val edit = preferences.edit()
        if (categoryId == null) edit.remove(key(KIND_LAST, profileId, type)) else edit.putString(key(KIND_LAST, profileId, type), categoryId)
        edit.apply()
    }

    private fun key(kind: String, profileId: Long, type: ContentType): String {
        val user = activeUser.value
        return if (user == 0L) "$kind:$profileId:${type.name}" else "u$user:$kind:$profileId:${type.name}"
    }

    private companion object {
        const val KIND_HIDDEN = "hidden"
        const val KIND_PINNED = "pinned"
        const val KIND_LAST = "last"
        /** Unit separator: never part of a provider category id or group name. */
        const val SEPARATOR = "\u001F"

        fun encode(values: List<String>) = values.joinToString(SEPARATOR)
        fun decode(raw: String?): List<String> =
            if (raw.isNullOrEmpty()) emptyList() else raw.split(SEPARATOR).filter { it.isNotEmpty() }
    }
}
