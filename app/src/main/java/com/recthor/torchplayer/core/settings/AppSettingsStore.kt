package com.recthor.torchplayer.core.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** General app preferences shown on the settings screen. */
class AppSettingsStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    private val mutableAutoRefresh = MutableStateFlow(preferences.getBoolean(KEY_AUTO_REFRESH, true))
    /** Refresh channel lists and the TV guide by themselves when they get old. */
    val autoRefresh: StateFlow<Boolean> = mutableAutoRefresh.asStateFlow()

    private val mutableAutoRefreshHours = MutableStateFlow(
        preferences.getInt(KEY_AUTO_REFRESH_HOURS, DEFAULT_REFRESH_HOURS).takeIf { it in REFRESH_HOUR_OPTIONS } ?: DEFAULT_REFRESH_HOURS,
    )
    val autoRefreshHours: StateFlow<Int> = mutableAutoRefreshHours.asStateFlow()

    private val mutableReminderLead = MutableStateFlow(
        preferences.getInt(KEY_REMINDER_LEAD, DEFAULT_REMINDER_LEAD).takeIf { it in REMINDER_LEAD_OPTIONS } ?: DEFAULT_REMINDER_LEAD,
    )
    /** Minutes before a program starts that its reminder fires. */
    val reminderLeadMinutes: StateFlow<Int> = mutableReminderLead.asStateFlow()

    private val mutableLastAutoRefresh = MutableStateFlow(preferences.getLong(KEY_LAST_AUTO_REFRESH, 0L))
    val lastAutoRefreshAt: StateFlow<Long> = mutableLastAutoRefresh.asStateFlow()

    fun setAutoRefresh(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_AUTO_REFRESH, enabled).apply()
        mutableAutoRefresh.value = enabled
    }

    fun setAutoRefreshHours(hours: Int) {
        require(hours in REFRESH_HOUR_OPTIONS)
        preferences.edit().putInt(KEY_AUTO_REFRESH_HOURS, hours).apply()
        mutableAutoRefreshHours.value = hours
    }

    fun setReminderLeadMinutes(minutes: Int) {
        require(minutes in REMINDER_LEAD_OPTIONS)
        preferences.edit().putInt(KEY_REMINDER_LEAD, minutes).apply()
        mutableReminderLead.value = minutes
    }

    fun markAutoRefreshed(atMs: Long) {
        preferences.edit().putLong(KEY_LAST_AUTO_REFRESH, atMs).apply()
        mutableLastAutoRefresh.value = atMs
    }

    companion object {
        val REFRESH_HOUR_OPTIONS = listOf(6, 12, 24)
        val REMINDER_LEAD_OPTIONS = listOf(0, 5, 10, 15)
        const val DEFAULT_REFRESH_HOURS = 12
        const val DEFAULT_REMINDER_LEAD = 5
        private const val KEY_AUTO_REFRESH = "auto_refresh"
        private const val KEY_AUTO_REFRESH_HOURS = "auto_refresh_hours"
        private const val KEY_REMINDER_LEAD = "reminder_lead_minutes"
        private const val KEY_LAST_AUTO_REFRESH = "last_auto_refresh"
    }
}
