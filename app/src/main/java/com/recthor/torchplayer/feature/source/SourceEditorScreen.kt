package com.recthor.torchplayer.feature.source

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.FilterChip
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.recthor.torchplayer.R
import com.recthor.torchplayer.data.repository.PlaylistSyncFailure
import com.recthor.torchplayer.data.repository.PlaylistSyncState
import com.recthor.torchplayer.data.repository.XtreamSyncStage
import com.recthor.torchplayer.data.local.SourceType
import com.recthor.torchplayer.data.xtream.XtreamFailure
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import android.widget.Toast
import com.recthor.torchplayer.ui.platform.tvFocusVisual

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SourceEditorScreen(
    viewModel: SourceEditorViewModel,
    isEditing: Boolean,
    onBack: () -> Unit,
    onCompleted: (Long) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val completionMessage = stringResource(if (isEditing) R.string.source_saved else R.string.source_added)
    val passwordDraft = remember(isEditing) { PasswordDraft(state.password) }
    var passwordRelocationLocked by remember { mutableStateOf(false) }
    val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
    val passwordBringIntoViewSpec = remember(defaultBringIntoViewSpec) {
        PasswordBringIntoViewSpec(
            delegate = defaultBringIntoViewSpec,
            isRelocationLocked = { passwordRelocationLocked },
        )
    }
    LaunchedEffect(state.completedProfileId) {
        state.completedProfileId?.let {
            viewModel.consumeCompletion()
            Toast.makeText(
                context,
                completionMessage,
                Toast.LENGTH_SHORT,
            ).show()
            onCompleted(it)
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides passwordBringIntoViewSpec) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(if (isEditing) R.string.edit_source else R.string.add_source)) },
                    navigationIcon = {
                        if (isEditing) {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back))
                            }
                        }
                    },
                )
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
            Text(
                text = stringResource(
                    if (state.sourceType == SourceType.XTREAM) R.string.xtream_source_explanation
                    else R.string.source_explanation,
                ),
                style = MaterialTheme.typography.bodyLarge,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.sourceType == SourceType.M3U,
                    onClick = { viewModel.selectSourceType(SourceType.M3U) },
                    enabled = !isEditing && !state.isSaving,
                    label = { Text(stringResource(R.string.source_type_m3u)) },
                    modifier = Modifier.tvFocusVisual(),
                )
                FilterChip(
                    selected = state.sourceType == SourceType.XTREAM,
                    onClick = { viewModel.selectSourceType(SourceType.XTREAM) },
                    enabled = !isEditing && !state.isSaving,
                    label = { Text(stringResource(R.string.source_type_xtream)) },
                    modifier = Modifier.tvFocusVisual(),
                )
            }
            OutlinedTextField(
                value = state.name,
                onValueChange = viewModel::updateName,
                label = { Text(stringResource(R.string.source_name)) },
                singleLine = true,
                enabled = !state.isSaving,
                modifier = Modifier.tvFocusVisual().fillMaxWidth(),
            )
            if (state.sourceType == SourceType.M3U) {
                OutlinedTextField(
                    value = state.sourceUrl,
                    onValueChange = viewModel::updateSourceUrl,
                    label = { Text(stringResource(R.string.m3u_url)) },
                    placeholder = { Text(stringResource(R.string.m3u_url_example)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    enabled = !state.isSaving,
                    modifier = Modifier.tvFocusVisual().fillMaxWidth(),
                    minLines = 2,
                )
            } else {
                OutlinedTextField(
                    value = state.serverUrl,
                    onValueChange = viewModel::updateServerUrl,
                    label = { Text(stringResource(R.string.server_address)) },
                    placeholder = { Text(stringResource(R.string.server_address_example)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    enabled = !state.isSaving,
                    modifier = Modifier.tvFocusVisual().fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = state.username,
                    onValueChange = viewModel::updateUsername,
                    label = { Text(stringResource(R.string.username)) },
                    enabled = !state.isSaving,
                    modifier = Modifier.tvFocusVisual().fillMaxWidth(),
                    singleLine = true,
                )
                XtreamPasswordField(
                    draft = passwordDraft,
                    enabled = !state.isSaving,
                    onRelocationLockChanged = { passwordRelocationLocked = it },
                )
            }
            if (state.isSaving) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (!isEditing) {
                            stringResource(R.string.source_adding)
                        } else if (state.sourceType == SourceType.XTREAM) {
                            xtreamStageText(state.xtreamSyncStage)
                        } else {
                            syncStageText(state.syncState)
                        },
                    )
                }
            }
            state.error?.let { Text(sourceErrorText(it, state.httpStatus), color = MaterialTheme.colorScheme.error) }
            state.xtreamFailure?.let { Text(xtreamErrorText(it), color = MaterialTheme.colorScheme.error) }
            state.xtreamFormError?.let { Text(xtreamFormErrorText(it), color = MaterialTheme.colorScheme.error) }
            Button(
                onClick = { viewModel.saveAndRefresh(passwordDraft.value) },
                enabled = !state.isSaving && !state.isLoading,
                modifier = Modifier.tvFocusVisual().fillMaxWidth(),
            ) {
                Text(
                    stringResource(
                        when {
                            isEditing -> R.string.save_and_refresh
                            state.sourceType == SourceType.XTREAM -> R.string.add_and_sync
                            else -> R.string.add_and_load
                        },
                    ),
                )
            }
        }
    }
}
}

private class PasswordDraft(var value: String)

internal class PasswordBringIntoViewSpec(
    private val delegate: BringIntoViewSpec,
    private val isRelocationLocked: () -> Boolean,
) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        if (isRelocationLocked()) {
            0f
        } else {
            delegate.calculateScrollDistance(offset, size, containerSize)
        }
}

@Composable
private fun XtreamPasswordField(
    draft: PasswordDraft,
    enabled: Boolean,
    onRelocationLockChanged: (Boolean) -> Unit,
) {
    var value by rememberSaveable { mutableStateOf(draft.value) }
    var visible by rememberSaveable { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val hiddenTransformation = remember { PasswordVisualTransformation() }
    LaunchedEffect(focused) {
        if (focused) {
            onRelocationLockChanged(false)
            bringIntoViewRequester.bringIntoView()
            onRelocationLockChanged(true)
        } else {
            onRelocationLockChanged(false)
        }
    }
    OutlinedTextField(
        value = value,
        onValueChange = {
            value = it
            draft.value = it
        },
        label = { Text(stringResource(R.string.password)) },
        visualTransformation = if (visible) VisualTransformation.None else hiddenTransformation,
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    imageVector = if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = stringResource(if (visible) R.string.hide_password else R.string.show_password),
                )
            }
        },
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(bringIntoViewRequester)
            .onFocusChanged { focused = it.isFocused },
        singleLine = true,
    )
}

@Composable
internal fun syncStageText(state: PlaylistSyncState): String = when (state) {
    PlaylistSyncState.Idle -> stringResource(R.string.connecting_source)
    PlaylistSyncState.Connecting -> stringResource(R.string.connecting_source)
    is PlaylistSyncState.Reading -> if (state.processedChannels > 0) {
        pluralStringResource(
            R.plurals.processed_channels_count,
            state.processedChannels,
            state.processedChannels,
        )
    } else {
        stringResource(R.string.reading_playlist)
    }
    is PlaylistSyncState.UpdatingLibrary -> stringResource(R.string.updating_library)
    is PlaylistSyncState.Completed -> stringResource(R.string.refresh_completed)
    is PlaylistSyncState.Failed -> stringResource(R.string.refresh_failed)
}

@Composable
internal fun sourceErrorText(failure: PlaylistSyncFailure, httpStatus: Int?): String = when (failure) {
    PlaylistSyncFailure.INVALID_NAME -> stringResource(R.string.error_source_name_required)
    PlaylistSyncFailure.INVALID_URL -> stringResource(R.string.error_m3u_url_invalid)
    PlaylistSyncFailure.SOURCE_NOT_FOUND -> stringResource(R.string.error_source_not_found)
    PlaylistSyncFailure.HTTP_STATUS -> stringResource(R.string.error_playlist_http, httpStatus ?: 0)
    PlaylistSyncFailure.NETWORK -> stringResource(R.string.error_playlist_network)
    PlaylistSyncFailure.EMPTY_PLAYLIST -> stringResource(R.string.error_playlist_empty)
    PlaylistSyncFailure.IMPORT -> stringResource(R.string.error_playlist_import)
}

@Composable
private fun xtreamStageText(stage: XtreamSyncStage?): String = when (stage) {
    XtreamSyncStage.ValidatingAccount -> stringResource(R.string.authenticating_account)
    XtreamSyncStage.LoadingCategories -> stringResource(R.string.loading_categories)
    is XtreamSyncStage.LoadingLive -> stringResource(R.string.loading_live_tv)
    is XtreamSyncStage.LoadingMovies -> stringResource(R.string.loading_movies)
    is XtreamSyncStage.LoadingSeries -> stringResource(R.string.loading_series)
    XtreamSyncStage.UpdatingLibrary -> stringResource(R.string.library_updating)
    XtreamSyncStage.Completed -> stringResource(R.string.refresh_completed)
    is XtreamSyncStage.Failed -> stringResource(R.string.xtream_invalid_response)
    null -> stringResource(R.string.connecting_to_server)
}

@Composable
internal fun xtreamErrorText(failure: XtreamFailure): String = when (failure) {
    XtreamFailure.INVALID_SERVER -> stringResource(R.string.error_xtream_server_invalid)
    XtreamFailure.AUTH_REJECTED -> stringResource(R.string.xtream_auth_rejected)
    XtreamFailure.UNREACHABLE -> stringResource(R.string.xtream_unreachable)
    XtreamFailure.INVALID_RESPONSE -> stringResource(R.string.xtream_invalid_response)
    XtreamFailure.TIMEOUT -> stringResource(R.string.xtream_timeout)
}

@Composable
private fun xtreamFormErrorText(error: XtreamFormError): String = when (error) {
    XtreamFormError.NAME_REQUIRED -> stringResource(R.string.error_source_name_required)
    XtreamFormError.SERVER_REQUIRED -> stringResource(R.string.error_server_required)
    XtreamFormError.USERNAME_REQUIRED -> stringResource(R.string.error_username_required)
    XtreamFormError.PASSWORD_REQUIRED -> stringResource(R.string.error_password_required)
}
