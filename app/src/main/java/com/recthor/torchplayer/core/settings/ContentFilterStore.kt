package com.recthor.torchplayer.core.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** App-wide content filter preferences, shared by phone and Android TV. */
class ContentFilterStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("content_filter", Context.MODE_PRIVATE)
    private val mutableHideAdultContent = MutableStateFlow(preferences.getBoolean(KEY_HIDE_ADULT, false))

    val hideAdultContent: StateFlow<Boolean> = mutableHideAdultContent.asStateFlow()

    fun setHideAdultContent(hide: Boolean) {
        preferences.edit().putBoolean(KEY_HIDE_ADULT, hide).apply()
        mutableHideAdultContent.value = hide
    }

    private companion object {
        const val KEY_HIDE_ADULT = "hide_adult_content"
    }
}
