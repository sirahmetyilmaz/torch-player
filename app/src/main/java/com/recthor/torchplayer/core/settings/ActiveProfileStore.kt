package com.recthor.torchplayer.core.settings

import android.content.Context

class ActiveProfileStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("app_selection", Context.MODE_PRIVATE)

    fun activeProfileId(): Long? = preferences.getLong("active_profile_id", -1L).takeIf { it != -1L }

    fun setActiveProfileId(profileId: Long) {
        preferences.edit().putLong("active_profile_id", profileId).apply()
    }
}
