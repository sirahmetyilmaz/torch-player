package com.recthor.torchplayer.feature.source

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.recthor.torchplayer.core.settings.ContentFilterStore
import com.recthor.torchplayer.data.local.PlaylistProfileEntity
import com.recthor.torchplayer.data.repository.PlaylistRepository
import com.recthor.torchplayer.data.repository.PlaylistSyncState
import com.recthor.torchplayer.data.repository.XtreamRepository
import com.recthor.torchplayer.data.repository.XtreamSyncStage
import com.recthor.torchplayer.data.local.SourceType
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

class SourceManagementViewModel(
    private val repository: PlaylistRepository,
    private val xtreamRepository: XtreamRepository,
    private val contentFilterStore: ContentFilterStore,
) : ViewModel() {
    val hideAdultContent: StateFlow<Boolean> = contentFilterStore.hideAdultContent

    fun setHideAdultContent(hide: Boolean) = contentFilterStore.setHideAdultContent(hide)

    val profiles: StateFlow<List<PlaylistProfileEntity>> = repository.observeProfiles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val syncStates: StateFlow<Map<Long, PlaylistSyncState>> = repository.syncStates
    val xtreamSyncStates: StateFlow<Map<Long, XtreamSyncStage>> = xtreamRepository.syncStates
    private val refreshTracker = SourceOperationTracker()
    private val mutableRefreshingProfileIds = MutableStateFlow<Set<Long>>(emptySet())
    val refreshingProfileIds: StateFlow<Set<Long>> = mutableRefreshingProfileIds.asStateFlow()
    private val deleteTracker = SourceOperationTracker()
    private val mutableDeletingProfileIds = MutableStateFlow<Set<Long>>(emptySet())
    val deletingProfileIds: StateFlow<Set<Long>> = mutableDeletingProfileIds.asStateFlow()
    private val mutableEvents = MutableSharedFlow<SourceManagementEvent>(extraBufferCapacity = 1)
    val events = mutableEvents.asSharedFlow()

    fun refresh(profileId: Long) {
        if (profileId in mutableDeletingProfileIds.value) return
        if (!refreshTracker.start(profileId)) return
        mutableRefreshingProfileIds.value = refreshTracker.snapshot()
        viewModelScope.launch {
            try {
                val profile = repository.getProfile(profileId) ?: return@launch
                if (profile.sourceType == SourceType.XTREAM.name) {
                    runCatching { xtreamRepository.refresh(profileId) {} }
                } else {
                    runCatching { repository.refresh(profileId) }
                }
            } finally {
                mutableRefreshingProfileIds.value = refreshTracker.finish(profileId)
            }
        }
    }

    fun delete(profileId: Long) {
        if (profileId in mutableRefreshingProfileIds.value) return
        if (!deleteTracker.start(profileId)) return
        mutableDeletingProfileIds.value = deleteTracker.snapshot()
        viewModelScope.launch {
            try {
                repository.deleteSource(profileId)
                mutableEvents.tryEmit(SourceManagementEvent.DeleteSucceeded)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                mutableEvents.tryEmit(SourceManagementEvent.DeleteFailed)
            } finally {
                mutableDeletingProfileIds.value = deleteTracker.finish(profileId)
            }
        }
    }

    class Factory(
        private val repository: PlaylistRepository,
        private val xtreamRepository: XtreamRepository,
        private val contentFilterStore: ContentFilterStore,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            SourceManagementViewModel(repository, xtreamRepository, contentFilterStore) as T
    }
}

sealed interface SourceManagementEvent {
    data object DeleteSucceeded : SourceManagementEvent
    data object DeleteFailed : SourceManagementEvent
}
