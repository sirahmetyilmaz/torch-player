package com.iptvplayerrec.feature.source

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import com.iptvplayerrec.ui.platform.tvFocusVisual
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.collect
import com.iptvplayerrec.R
import com.iptvplayerrec.data.local.PlaylistProfileEntity
import com.iptvplayerrec.data.repository.PlaylistSyncState
import com.iptvplayerrec.data.repository.XtreamSyncStage
import com.iptvplayerrec.data.local.SourceType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceManagementScreen(
    viewModel: SourceManagementViewModel,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (Long) -> Unit,
    onOpen: (Long) -> Unit,
) {
    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    val syncStates by viewModel.syncStates.collectAsStateWithLifecycle()
    val xtreamSyncStates by viewModel.xtreamSyncStates.collectAsStateWithLifecycle()
    val refreshingProfileIds by viewModel.refreshingProfileIds.collectAsStateWithLifecycle()
    val deletingProfileIds by viewModel.deletingProfileIds.collectAsStateWithLifecycle()
    val hideAdultContent by viewModel.hideAdultContent.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<PlaylistProfileEntity?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val deleteSuccess = stringResource(R.string.source_deleted)
    val deleteFailure = stringResource(R.string.source_delete_failed)
    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            snackbarHostState.showSnackbar(
                if (event == SourceManagementEvent.DeleteSucceeded) deleteSuccess else deleteFailure,
            )
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.sources)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = onAdd) {
                        Icon(Icons.Outlined.Add, contentDescription = stringResource(R.string.add))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        if (profiles.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    Icons.Outlined.Add,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                Text(stringResource(R.string.no_sources), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.no_sources_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Button(onClick = onAdd, modifier = Modifier.padding(top = 16.dp)) {
                    Text(stringResource(R.string.add_source))
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "adult-content-filter") {
                    val pinGate = com.iptvplayerrec.ui.components.rememberPinGate()
                    AdultContentFilterCard(
                        hideAdultContent = hideAdultContent,
                        onChange = { hide ->
                            // Loosening the filter is what the PIN protects; tightening never asks.
                            if (hide) viewModel.setHideAdultContent(true) else pinGate.run { viewModel.setHideAdultContent(false) }
                        },
                    )
                }
                item(key = "parental-lock") { ParentalLockCard() }
                items(profiles, key = { it.id }) { profile ->
                    SourceCard(
                        profile = profile,
                        syncState = syncStates[profile.id],
                        xtreamSyncStage = xtreamSyncStates[profile.id],
                        isRefreshing = profile.id in refreshingProfileIds,
                        isDeleting = profile.id in deletingProfileIds,
                        onOpen = { onOpen(profile.id) },
                        onRefresh = { viewModel.refresh(profile.id) },
                        onEdit = { onEdit(profile.id) },
                        onDelete = { pendingDelete = profile },
                    )
                }
            }
        }
    }
    pendingDelete?.let { profile ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.delete_source_title)) },
            text = { Text(stringResource(R.string.delete_source_message, profile.name)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.delete(profile.id)
                    pendingDelete = null
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun ParentalLockCard() {
    val store = com.iptvplayerrec.ui.components.LocalParentalLock.current ?: return
    val hasPin by store.hasPin.collectAsStateWithLifecycle()
    val pinGate = com.iptvplayerrec.ui.components.rememberPinGate()
    var firstPin by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.material3.Icon(
                if (hasPin) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                contentDescription = null,
                modifier = Modifier.padding(end = 14.dp),
            )
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(stringResource(R.string.parental_lock), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(if (hasPin) R.string.parental_lock_on else R.string.parental_lock_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            TextButton(
                onClick = { if (hasPin) pinGate.run { store.clearPin() } else creating = true },
                modifier = Modifier.tvFocusVisual(),
            ) {
                Text(stringResource(if (hasPin) R.string.remove_pin else R.string.set_pin))
            }
        }
    }
    if (creating) {
        val pending = firstPin
        key(pending) {
            com.iptvplayerrec.ui.components.PinDialog(
                title = stringResource(if (pending == null) R.string.set_pin else R.string.confirm_pin),
                message = if (pending == null) stringResource(R.string.set_pin_message) else null,
                onDismiss = {
                    creating = false
                    firstPin = null
                },
                onSubmit = { pin ->
                    when {
                        pending == null -> {
                            firstPin = pin
                            true
                        }
                        pending == pin -> {
                            store.setPin(pin)
                            creating = false
                            firstPin = null
                            true
                        }
                        else -> false
                    }
                },
            )
        }
    }
}

@Composable
private fun AdultContentFilterCard(
    hideAdultContent: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .tvFocusVisual()
                .toggleable(
                    value = hideAdultContent,
                    role = Role.Switch,
                    onValueChange = onChange,
                )
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(stringResource(R.string.hide_adult_content), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.hide_adult_content_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            // The whole row is the toggle target (D-pad friendly); the switch only mirrors state.
            Switch(checked = hideAdultContent, onCheckedChange = null)
        }
    }
}

@Composable
private fun SourceCard(
    profile: PlaylistProfileEntity,
    syncState: PlaylistSyncState?,
    xtreamSyncStage: XtreamSyncStage?,
    isRefreshing: Boolean,
    isDeleting: Boolean,
    onOpen: () -> Unit,
    onRefresh: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val syncing = if (profile.sourceType == SourceType.XTREAM.name) {
        xtreamSyncStage != null && xtreamSyncStage !is XtreamSyncStage.Completed &&
            xtreamSyncStage !is XtreamSyncStage.Failed
    } else {
        syncState is PlaylistSyncState.Connecting ||
            syncState is PlaylistSyncState.Reading ||
            syncState is PlaylistSyncState.UpdatingLibrary
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(profile.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        stringResource(
                            if (profile.sourceType == SourceType.XTREAM.name) {
                                R.string.source_type_xtream
                            } else {
                                R.string.source_type_m3u_short
                            },
                        ),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            Text(
                pluralStringResource(
                    if (profile.sourceType == SourceType.XTREAM.name) R.plurals.content_count else R.plurals.channel_count,
                    profile.channelCount,
                    profile.channelCount,
                ),
            )
            Text(
                profile.lastUpdatedAt?.let {
                    stringResource(R.string.last_updated, formatTurkishDate(it))
                } ?: stringResource(R.string.never_updated),
                style = MaterialTheme.typography.bodySmall,
            )
    if (syncing || isRefreshing || isDeleting) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.padding(end = 8.dp), strokeWidth = 2.dp)
                    Text(
                        if (isDeleting) {
                            stringResource(R.string.source_deleting)
                        } else if (profile.sourceType == SourceType.XTREAM.name) {
                            when (xtreamSyncStage) {
                                XtreamSyncStage.ValidatingAccount -> stringResource(R.string.authenticating_account)
                                XtreamSyncStage.LoadingCategories -> stringResource(R.string.loading_categories)
                                is XtreamSyncStage.LoadingLive -> stringResource(R.string.loading_live_tv)
                                is XtreamSyncStage.LoadingMovies -> stringResource(R.string.loading_movies)
                                is XtreamSyncStage.LoadingSeries -> stringResource(R.string.loading_series)
                                XtreamSyncStage.UpdatingLibrary -> stringResource(R.string.library_updating)
                                else -> stringResource(R.string.connecting_to_server)
                            }
                        } else {
                            syncStageText(syncState ?: PlaylistSyncState.Connecting)
                        },
                    )
                }
            }
            (syncState as? PlaylistSyncState.Failed)?.let { failed ->
                Text(
                    sourceErrorText(failed.failure, failed.httpStatus),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            (xtreamSyncStage as? XtreamSyncStage.Failed)?.let { failed ->
                Text(
                    xtreamErrorText(failed.failure),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IconButton(onClick = onOpen, enabled = !isRefreshing && !isDeleting) {
                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = stringResource(R.string.open))
                }
                IconButton(onClick = onRefresh, enabled = !syncing && !isRefreshing && !isDeleting) {
                    Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.refresh))
                }
                IconButton(onClick = onEdit, enabled = !syncing && !isRefreshing && !isDeleting) {
                    Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.edit))
                }
                IconButton(onClick = onDelete, enabled = !syncing && !isRefreshing && !isDeleting) {
                    Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.delete))
                }
            }
        }
    }
}

private fun formatTurkishDate(timestamp: Long): String =
    SimpleDateFormat("d MMM yyyy HH:mm", Locale.forLanguageTag("tr-TR")).format(Date(timestamp))
