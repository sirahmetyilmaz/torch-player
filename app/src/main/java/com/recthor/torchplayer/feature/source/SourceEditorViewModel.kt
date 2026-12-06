package com.recthor.torchplayer.feature.source

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.recthor.torchplayer.data.repository.PlaylistRepository
import com.recthor.torchplayer.data.repository.PlaylistSyncException
import com.recthor.torchplayer.data.repository.PlaylistSyncFailure
import com.recthor.torchplayer.data.repository.PlaylistSyncState
import com.recthor.torchplayer.data.repository.XtreamRepository
import com.recthor.torchplayer.data.repository.XtreamSyncException
import com.recthor.torchplayer.data.repository.XtreamSyncStage
import com.recthor.torchplayer.data.local.SourceType
import com.recthor.torchplayer.data.xtream.XtreamFailure
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SourceEditorState(
    val name: String = "",
    val sourceUrl: String = "",
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val importedChannels: Int = 0,
    val error: PlaylistSyncFailure? = null,
    val httpStatus: Int? = null,
    val completedProfileId: Long? = null,
    val syncState: PlaylistSyncState = PlaylistSyncState.Idle,
    val sourceType: SourceType = SourceType.M3U,
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val passwordVisible: Boolean = false,
    val xtreamFormError: XtreamFormError? = null,
    val xtreamSyncStage: XtreamSyncStage? = null,
    val xtreamFailure: XtreamFailure? = null,
)

class SourceEditorViewModel(
    private val repository: PlaylistRepository,
    private val xtreamRepository: XtreamRepository,
    private val editingProfileId: Long?,
) : ViewModel() {
    private val mutableState = MutableStateFlow(SourceEditorState(isLoading = editingProfileId != null))
    val state: StateFlow<SourceEditorState> = mutableState.asStateFlow()
    private var persistedProfileId: Long? = editingProfileId

    init {
        if (editingProfileId != null) {
            viewModelScope.launch {
                val profile = repository.getProfile(editingProfileId)
                mutableState.update {
                    it.copy(
                        name = profile?.name.orEmpty(),
                        sourceUrl = profile?.sourceUrl.orEmpty(),
                        sourceType = profile?.sourceType?.let { value ->
                            runCatching { SourceType.valueOf(value) }.getOrDefault(SourceType.M3U)
                        } ?: SourceType.M3U,
                        serverUrl = profile?.serverUrl.orEmpty(),
                        isLoading = false,
                        error = if (profile == null) PlaylistSyncFailure.SOURCE_NOT_FOUND else null,
                    )
                }
            }
        }
        viewModelScope.launch {
            repository.syncStates.collectLatest { states ->
                persistedProfileId?.let(states::get)?.let { sync ->
                    mutableState.update { current ->
                        current.copy(
                            syncState = sync,
                            importedChannels = (sync as? PlaylistSyncState.Reading)
                                ?.processedChannels ?: current.importedChannels,
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            xtreamRepository.syncStates.collectLatest { states ->
                persistedProfileId?.let(states::get)?.let { stage ->
                    mutableState.update { it.copy(xtreamSyncStage = stage) }
                }
            }
        }
    }

    fun updateName(value: String) = mutableState.update {
        it.copy(name = value, error = null, xtreamFormError = it.xtreamFormError.clearIf(XtreamFormError.NAME_REQUIRED))
    }

    fun updateSourceUrl(value: String) = mutableState.update { it.copy(sourceUrl = value, error = null) }
    fun updateServerUrl(value: String) = mutableState.update {
        it.copy(
            serverUrl = value,
            xtreamFailure = null,
            xtreamFormError = it.xtreamFormError.clearIf(XtreamFormError.SERVER_REQUIRED),
        )
    }
    fun updateUsername(value: String) = mutableState.update {
        it.copy(
            username = value,
            xtreamFailure = null,
            xtreamFormError = it.xtreamFormError.clearIf(XtreamFormError.USERNAME_REQUIRED),
        )
    }
    fun updatePassword(value: String) = mutableState.update {
        it.copy(
            password = value,
            xtreamFailure = null,
            xtreamFormError = it.xtreamFormError.clearIf(XtreamFormError.PASSWORD_REQUIRED),
        )
    }
    fun togglePasswordVisibility() = mutableState.update {
        it.copy(passwordVisible = toggledPasswordVisibility(it.passwordVisible))
    }
    fun selectSourceType(value: SourceType) = mutableState.update {
        if (persistedProfileId == null) it.copy(sourceType = value, error = null, xtreamFailure = null) else it
    }

    fun saveAndRefresh(passwordOverride: String? = null) {
        if (mutableState.value.isSaving) return
        val initial = prepareSourceSubmit(mutableState.value, passwordOverride)
        if (initial.sourceType == SourceType.XTREAM) {
            val validation = validateXtreamForm(initial, editingProfileId != null)
            if (validation != null) {
                mutableState.update { it.copy(xtreamFormError = validation, xtreamFailure = null) }
                return
            }
        }
        viewModelScope.launch {
            mutableState.update {
                it.copy(
                    password = initial.password,
                    isSaving = true,
                    importedChannels = 0,
                    error = null,
                    httpStatus = null,
                    syncState = PlaylistSyncState.Connecting,
                    xtreamFormError = null,
                )
            }
            try {
                val current = mutableState.value
                val profileId = if (current.sourceType == SourceType.M3U) {
                    val id = persistedProfileId ?: repository
                        .addSource(current.name, current.sourceUrl)
                        .also { persistedProfileId = it }
                    repository.updateSource(id, current.name, current.sourceUrl)
                    repository.refresh(id)
                    id
                } else {
                    val existing = persistedProfileId
                    val id = if (existing == null) {
                        xtreamRepository.addAndSyncSource(
                            current.name,
                            current.serverUrl,
                            current.username,
                            current.password,
                        ) { stage -> mutableState.update { it.copy(xtreamSyncStage = stage) } }
                            .also { persistedProfileId = it }
                    } else {
                        xtreamRepository.updateAndSyncSource(
                            existing,
                            current.name,
                            current.serverUrl,
                            current.username.takeIf(String::isNotBlank),
                            current.password.takeIf(String::isNotEmpty),
                        ) { stage -> mutableState.update { it.copy(xtreamSyncStage = stage) } }
                        existing
                    }
                    id
                }
                mutableState.update {
                    it.copy(
                        isSaving = false,
                        completedProfileId = profileId,
                        username = "",
                        password = "",
                        passwordVisible = false,
                    )
                }
            } catch (error: PlaylistSyncException) {
                mutableState.update {
                    it.copy(
                        isSaving = false,
                        error = error.failure,
                        httpStatus = error.httpStatus,
                    )
                }
            } catch (error: XtreamSyncException) {
                mutableState.update {
                    it.copy(isSaving = false, xtreamFailure = error.failure)
                }
            }
        }
    }

    fun consumeCompletion() = mutableState.update { it.copy(completedProfileId = null) }

    class Factory(
        private val repository: PlaylistRepository,
        private val xtreamRepository: XtreamRepository,
        private val profileId: Long?,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            SourceEditorViewModel(repository, xtreamRepository, profileId) as T
    }
}

enum class XtreamFormError {
    NAME_REQUIRED,
    SERVER_REQUIRED,
    USERNAME_REQUIRED,
    PASSWORD_REQUIRED,
}

internal fun validateXtreamForm(state: SourceEditorState, isEditing: Boolean): XtreamFormError? = when {
    state.name.isBlank() -> XtreamFormError.NAME_REQUIRED
    state.serverUrl.isBlank() -> XtreamFormError.SERVER_REQUIRED
    !isEditing && state.username.isBlank() -> XtreamFormError.USERNAME_REQUIRED
    !isEditing && state.password.isBlank() -> XtreamFormError.PASSWORD_REQUIRED
    else -> null
}

internal fun toggledPasswordVisibility(current: Boolean): Boolean = !current

internal fun prepareSourceSubmit(state: SourceEditorState, passwordOverride: String?): SourceEditorState =
    if (state.sourceType == SourceType.XTREAM && passwordOverride != null) {
        state.copy(password = passwordOverride)
    } else {
        state
    }

private fun XtreamFormError?.clearIf(value: XtreamFormError): XtreamFormError? =
    takeUnless { it == value }
