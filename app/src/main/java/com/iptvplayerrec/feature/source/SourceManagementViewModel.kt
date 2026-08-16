package com.iptvplayerrec.feature.source

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.iptvplayerrec.data.local.PlaylistProfileEntity
import com.iptvplayerrec.data.repository.PlaylistRepository
import com.iptvplayerrec.data.repository.PlaylistSyncState
import com.iptvplayerrec.data.repository.XtreamRepository
import com.iptvplayerrec.data.repository.XtreamSyncStage
import com.iptvplayerrec.data.local.SourceType
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SourceManagementViewModel(
    private val repository: PlaylistRepository,
    private val xtreamRepository: XtreamRepository,
) : ViewModel() {
    val profiles: StateFlow<List<PlaylistProfileEntity>> = repository.observeProfiles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val syncStates: StateFlow<Map<Long, PlaylistSyncState>> = repository.syncStates
    val xtreamSyncStates: StateFlow<Map<Long, XtreamSyncStage>> = xtreamRepository.syncStates

    fun refresh(profileId: Long) {
        viewModelScope.launch {
            val profile = repository.getProfile(profileId) ?: return@launch
            if (profile.sourceType == SourceType.XTREAM.name) {
                runCatching { xtreamRepository.refresh(profileId) {} }
            } else {
                runCatching { repository.refresh(profileId) }
            }
        }
    }

    fun delete(profileId: Long) {
        viewModelScope.launch { repository.deleteSource(profileId) }
    }

    class Factory(
        private val repository: PlaylistRepository,
        private val xtreamRepository: XtreamRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            SourceManagementViewModel(repository, xtreamRepository) as T
    }
}
