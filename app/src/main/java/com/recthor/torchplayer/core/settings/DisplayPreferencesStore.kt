package com.recthor.torchplayer.core.settings

import android.content.Context
import com.recthor.torchplayer.data.repository.ChannelSortOrder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** App-wide list display preferences, shared by phone and Android TV. */
class DisplayPreferencesStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("display_preferences", Context.MODE_PRIVATE)
    private val mutableChannelSort = MutableStateFlow(
        runCatching { ChannelSortOrder.valueOf(preferences.getString(KEY_CHANNEL_SORT, null).orEmpty()) }
            .getOrDefault(ChannelSortOrder.PROVIDER),
    )

    val channelSort: StateFlow<ChannelSortOrder> = mutableChannelSort.asStateFlow()

    fun setChannelSort(order: ChannelSortOrder) {
        preferences.edit().putString(KEY_CHANNEL_SORT, order.name).apply()
        mutableChannelSort.value = order
    }

    private companion object {
        const val KEY_CHANNEL_SORT = "channel_sort"
    }
}
