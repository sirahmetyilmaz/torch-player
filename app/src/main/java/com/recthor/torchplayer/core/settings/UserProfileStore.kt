package com.recthor.torchplayer.core.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** A person watching on this device. The main profile (id 0) always exists. */
data class UserProfile(val id: Long, val name: String, val colorIndex: Int, val isKid: Boolean)

/**
 * The list of viewers and which one is active. Each viewer keeps their own favorites,
 * "Listem", recently watched channels and category choices; a kids profile always hides +18
 * content and needs the parental PIN to leave.
 */
class UserProfileStore(context: Context, defaultName: String = "Ben") {
    private val preferences = context.applicationContext.getSharedPreferences("user_profiles", Context.MODE_PRIVATE)
    private val mainProfile = UserProfile(MAIN_USER_ID, defaultName, 0, isKid = false)

    private val mutableProfiles = MutableStateFlow(load())
    val profiles: StateFlow<List<UserProfile>> = mutableProfiles.asStateFlow()

    private val mutableActiveId = MutableStateFlow(
        preferences.getLong(KEY_ACTIVE, MAIN_USER_ID).takeIf { id -> mutableProfiles.value.any { it.id == id } } ?: MAIN_USER_ID,
    )
    val activeId: StateFlow<Long> = mutableActiveId.asStateFlow()

    private val mutableActiveIsKid = MutableStateFlow(active().isKid)
    val activeIsKid: StateFlow<Boolean> = mutableActiveIsKid.asStateFlow()

    fun active(): UserProfile = mutableProfiles.value.firstOrNull { it.id == mutableActiveId.value } ?: mainProfile

    fun add(name: String, colorIndex: Int, isKid: Boolean): UserProfile {
        val id = preferences.getLong(KEY_NEXT_ID, 1L)
        val profile = UserProfile(id, name.trim().ifEmpty { "Profile $id" }, colorIndex.mod(COLOR_COUNT), isKid)
        preferences.edit().putLong(KEY_NEXT_ID, id + 1).apply()
        save(mutableProfiles.value + profile)
        return profile
    }

    fun update(profile: UserProfile) {
        val cleaned = profile.copy(name = profile.name.trim().ifEmpty { active().name }, colorIndex = profile.colorIndex.mod(COLOR_COUNT))
        // The main profile is never a kids profile: it is the way back out.
        val safe = if (cleaned.id == MAIN_USER_ID) cleaned.copy(isKid = false) else cleaned
        save(mutableProfiles.value.map { if (it.id == safe.id) safe else it })
    }

    /** Removes a viewer; the caller switches away first when it is the active one. */
    fun remove(id: Long) {
        if (id == MAIN_USER_ID) return
        save(mutableProfiles.value.filterNot { it.id == id })
        if (mutableActiveId.value == id) setActive(MAIN_USER_ID)
    }

    /** Records the active viewer; the stored per-viewer data is swapped by [UserStateSwapper]. */
    fun setActive(id: Long) {
        val target = mutableProfiles.value.firstOrNull { it.id == id }?.id ?: MAIN_USER_ID
        preferences.edit().putLong(KEY_ACTIVE, target).apply()
        mutableActiveId.value = target
        refreshDerived()
    }

    private fun load(): List<UserProfile> {
        val stored = runCatching {
            val array = JSONArray(preferences.getString(KEY_PROFILES, "[]"))
            (0 until array.length()).mapNotNull { index ->
                array.optJSONObject(index)?.let {
                    UserProfile(it.getLong("id"), it.getString("name"), it.optInt("color"), it.optBoolean("kid"))
                }
            }
        }.getOrDefault(emptyList())
        val main = stored.firstOrNull { it.id == MAIN_USER_ID }?.copy(isKid = false) ?: mainProfile
        return listOf(main) + stored.filterNot { it.id == MAIN_USER_ID }
    }

    private fun save(profiles: List<UserProfile>) {
        val array = JSONArray()
        profiles.forEach {
            array.put(JSONObject().put("id", it.id).put("name", it.name).put("color", it.colorIndex).put("kid", it.isKid))
        }
        preferences.edit().putString(KEY_PROFILES, array.toString()).apply()
        mutableProfiles.value = profiles
        refreshDerived()
    }

    private fun refreshDerived() {
        mutableActiveIsKid.value = active().isKid
    }

    companion object {
        const val MAIN_USER_ID = 0L
        const val COLOR_COUNT = 6
        private const val KEY_PROFILES = "profiles"
        private const val KEY_ACTIVE = "active"
        private const val KEY_NEXT_ID = "next_id"
    }
}
