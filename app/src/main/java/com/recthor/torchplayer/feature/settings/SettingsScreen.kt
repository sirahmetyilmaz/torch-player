package com.recthor.torchplayer.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.ChildCare
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.recthor.torchplayer.R
import com.recthor.torchplayer.core.di.AppContainer
import com.recthor.torchplayer.core.reminders.ProgramReminder
import com.recthor.torchplayer.core.settings.AppLanguage
import com.recthor.torchplayer.core.settings.AppSettingsStore
import com.recthor.torchplayer.core.settings.UserProfile
import com.recthor.torchplayer.data.repository.ChannelSortOrder
import com.recthor.torchplayer.feature.source.AdultContentFilterCard
import com.recthor.torchplayer.feature.source.ParentalLockCard
import com.recthor.torchplayer.playback.formatMediaTime
import com.recthor.torchplayer.ui.components.rememberPinGate
import com.recthor.torchplayer.ui.platform.tvFocusVisual
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/** Avatar colors for viewer profiles, indexed by [UserProfile.colorIndex]. */
internal val UserColors = listOf(
    Color(0xFF6C5CE7), Color(0xFFFF4D5E), Color(0xFF00B894), Color(0xFFFFC857), Color(0xFF0984E3), Color(0xFFE17055),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onManageSources: () -> Unit,
    onSwitchUser: (Long) -> Unit,
) {
    val settings = container.appSettingsStore
    val users by container.userProfileStore.profiles.collectAsStateWithLifecycle()
    val activeUserId by container.userProfileStore.activeId.collectAsStateWithLifecycle()
    val activeIsKid by container.userProfileStore.activeIsKid.collectAsStateWithLifecycle()
    val hideAdult by container.contentFilterStore.hideAdultContent.collectAsStateWithLifecycle()
    val autoRefresh by settings.autoRefresh.collectAsStateWithLifecycle()
    val autoRefreshHours by settings.autoRefreshHours.collectAsStateWithLifecycle()
    val lastAutoRefresh by settings.lastAutoRefreshAt.collectAsStateWithLifecycle()
    val reminderLead by settings.reminderLeadMinutes.collectAsStateWithLifecycle()
    val reminders by container.reminderStore.reminders.collectAsStateWithLifecycle()
    val sort by container.displayPreferencesStore.channelSort.collectAsStateWithLifecycle()
    val sleepLeft by container.sleepTimer.remainingMs.collectAsStateWithLifecycle()
    val pinGate = rememberPinGate()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<UserProfile?>(null) }
    var creating by remember { mutableStateOf(false) }
    var refreshingNow by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var language by remember { mutableStateOf(AppLanguage.current(context)) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.tvFocusVisual()) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { SectionTitle(stringResource(R.string.users)) }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(users, key = { it.id }) { user ->
                        UserAvatarTile(
                            user = user,
                            selected = user.id == activeUserId,
                            onClick = {
                                if (user.id != activeUserId) {
                                    // Leaving a kids profile is what the PIN protects.
                                    if (activeIsKid) pinGate.run { onSwitchUser(user.id) } else onSwitchUser(user.id)
                                }
                            },
                            onEdit = { pinGate.run { editing = user } },
                        )
                    }
                    item {
                        AddUserTile(onClick = { pinGate.run { creating = true } })
                    }
                }
            }

            item { SectionTitle(stringResource(R.string.content_and_safety)) }
            item {
                if (activeIsKid) {
                    InfoCard(Icons.Outlined.ChildCare, stringResource(R.string.kids_profile_active), stringResource(R.string.kids_profile_active_hint))
                } else {
                    AdultContentFilterCard(
                        hideAdultContent = hideAdult,
                        onChange = { hide ->
                            if (hide) container.contentFilterStore.setHideAdultContent(true)
                            else pinGate.run { container.contentFilterStore.setHideAdultContent(false) }
                        },
                    )
                }
            }
            item { ParentalLockCard() }

            item { SectionTitle(stringResource(R.string.auto_refresh)) }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(vertical = 4.dp)) {
                        ToggleRow(
                            icon = Icons.Outlined.Sync,
                            title = stringResource(R.string.auto_refresh),
                            subtitle = stringResource(R.string.auto_refresh_hint),
                            checked = autoRefresh,
                            onChange = settings::setAutoRefresh,
                        )
                        if (autoRefresh) {
                            ChipRow(
                                options = AppSettingsStore.REFRESH_HOUR_OPTIONS,
                                selected = autoRefreshHours,
                                label = { stringResource(R.string.every_hours, it) },
                                onSelect = settings::setAutoRefreshHours,
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (lastAutoRefresh > 0) stringResource(R.string.last_checked, formatDateTime(lastAutoRefresh))
                                else stringResource(R.string.not_checked_yet),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(
                                enabled = !refreshingNow,
                                onClick = {
                                    refreshingNow = true
                                    scope.launch {
                                        runCatching { container.autoRefresher.runOnce(force = true) }
                                        refreshingNow = false
                                    }
                                },
                                modifier = Modifier.tvFocusVisual(),
                            ) { Text(stringResource(if (refreshingNow) R.string.refreshing else R.string.check_now)) }
                        }
                    }
                }
            }

            item { SectionTitle(stringResource(R.string.reminders)) }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(vertical = 8.dp)) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.NotificationsActive, contentDescription = null)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.reminder_lead), style = MaterialTheme.typography.titleMedium)
                                Text(
                                    stringResource(R.string.reminder_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        ChipRow(
                            options = AppSettingsStore.REMINDER_LEAD_OPTIONS,
                            selected = reminderLead,
                            label = { if (it == 0) stringResource(R.string.on_time) else stringResource(R.string.minutes_before, it) },
                            onSelect = { minutes ->
                                settings.setReminderLeadMinutes(minutes)
                                container.reminderScheduler.rescheduleAll(minutes)
                            },
                        )
                        if (reminders.isEmpty()) {
                            Text(
                                stringResource(R.string.no_reminders),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        reminders.forEach { reminder ->
                            ReminderRow(reminder) {
                                container.reminderScheduler.cancel(reminder)
                                container.reminderStore.remove(reminder.key)
                            }
                        }
                    }
                }
            }

            item { SectionTitle(stringResource(R.string.playback_and_lists)) }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(vertical = 8.dp)) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Sort, contentDescription = null)
                            Spacer(Modifier.width(14.dp))
                            Text(stringResource(R.string.channel_order), style = MaterialTheme.typography.titleMedium)
                        }
                        ChipRow(
                            options = listOf(ChannelSortOrder.PROVIDER, ChannelSortOrder.ALPHABETICAL),
                            selected = sort,
                            label = { stringResource(if (it == ChannelSortOrder.PROVIDER) R.string.sort_provider else R.string.sort_alphabetical) },
                            onSelect = container.displayPreferencesStore::setChannelSort,
                        )
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Bedtime, contentDescription = null)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.sleep_timer), style = MaterialTheme.typography.titleMedium)
                                Text(
                                    sleepLeft?.let { stringResource(R.string.sleep_timer_left, formatMediaTime(it)) }
                                        ?: stringResource(R.string.sleep_timer_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (sleepLeft != null) {
                                TextButton(onClick = container.sleepTimer::cancel, modifier = Modifier.tvFocusVisual()) {
                                    Text(stringResource(R.string.cancel))
                                }
                            }
                        }
                    }
                }
            }

            item { SectionTitle(stringResource(R.string.language)) }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(vertical = 8.dp)) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Language, contentDescription = null)
                            Spacer(Modifier.width(14.dp))
                            Text(stringResource(R.string.app_language), style = MaterialTheme.typography.titleMedium)
                        }
                        ChipRow(
                            options = AppLanguage.entries,
                            selected = language,
                            label = {
                                when (it) {
                                    AppLanguage.SYSTEM -> stringResource(R.string.language_system)
                                    AppLanguage.ENGLISH -> "English"
                                    AppLanguage.TURKISH -> "Türkçe"
                                }
                            },
                            onSelect = { choice ->
                                if (choice != language) {
                                    AppLanguage.save(context, choice)
                                    language = choice
                                    context.findActivity()?.recreate()
                                }
                            },
                        )
                    }
                }
            }

            item {
                NavRow(Icons.Outlined.ManageAccounts, stringResource(R.string.sources), stringResource(R.string.sources_hint)) {
                    pinGate.run(onManageSources)
                }
            }
            item {
                Text(
                    stringResource(R.string.app_version, appVersion()),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (creating || editing != null) {
        UserEditorDialog(
            initial = editing,
            onDismiss = { creating = false; editing = null },
            onSave = { name, color, kid ->
                val current = editing
                if (current == null) container.userProfileStore.add(name, color, kid)
                else container.userProfileStore.update(current.copy(name = name, colorIndex = color, isKid = kid))
                creating = false
                editing = null
            },
            onDelete = editing?.takeIf { it.id != com.recthor.torchplayer.core.settings.UserProfileStore.MAIN_USER_ID }?.let { user ->
                {
                    scope.launch {
                        if (user.id == activeUserId) onSwitchUser(com.recthor.torchplayer.core.settings.UserProfileStore.MAIN_USER_ID)
                        runCatching { container.userStateSwapper.forget(user.id) }
                        container.userProfileStore.remove(user.id)
                    }
                    editing = null
                }
            },
        )
    }
}

private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        modifier = Modifier.padding(top = 12.dp, start = 4.dp),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
internal fun UserAvatar(user: UserProfile, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(CircleShape).background(UserColors[user.colorIndex.mod(UserColors.size)]),
        contentAlignment = Alignment.Center,
    ) {
        if (user.isKid) {
            Icon(Icons.Outlined.ChildCare, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.5f))
        } else {
            Text(
                user.name.take(1).uppercase(),
                color = Color.White,
                style = if (size >= 64.dp) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun UserAvatarTile(user: UserProfile, selected: Boolean, onClick: () -> Unit, onEdit: () -> Unit) {
    Column(
        Modifier
            .widthIn(min = 88.dp)
            .tvFocusVisual()
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        UserAvatar(user, 56.dp)
        Text(user.name, modifier = Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selected) {
                Text(
                    stringResource(R.string.active),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            IconButton(onClick = onEdit, modifier = Modifier.size(28.dp).tvFocusVisual()) {
                Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.edit), modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun AddUserTile(onClick: () -> Unit) {
    Column(
        Modifier
            .widthIn(min = 88.dp)
            .tvFocusVisual()
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.Add, contentDescription = null) }
        Text(stringResource(R.string.add_user), modifier = Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun InfoCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .tvFocusVisual()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun <T> ChipRow(options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    // Scrolls sideways instead of squeezing labels onto several lines on narrow phones.
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(label(option), maxLines = 1, softWrap = false) },
                modifier = Modifier.tvFocusVisual(),
            )
        }
    }
}

@Composable
private fun ReminderRow(reminder: ProgramReminder, onRemove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(reminder.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            Text(
                "${reminder.channelName} · ${formatDateTime(reminder.startMs)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        IconButton(onClick = onRemove, modifier = Modifier.tvFocusVisual()) {
            Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.reminder_removed))
        }
    }
}

@Composable
private fun NavRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().tvFocusVisual().clickable(onClick = onClick).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@Composable
private fun UserEditorDialog(
    initial: UserProfile?,
    onDismiss: () -> Unit,
    onSave: (String, Int, Boolean) -> Unit,
    onDelete: (() -> Unit)?,
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var color by remember { mutableStateOf(initial?.colorIndex ?: 1) }
    var kid by remember { mutableStateOf(initial?.isKid ?: false) }
    val isMain = initial?.id == com.recthor.torchplayer.core.settings.UserProfileStore.MAIN_USER_ID
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.add_user else R.string.edit_user)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(24) },
                    label = { Text(stringResource(R.string.user_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    UserColors.forEachIndexed { index, swatch ->
                        Box(
                            Modifier
                                .size(if (index == color) 34.dp else 28.dp)
                                .tvFocusVisual()
                                .clip(CircleShape)
                                .background(swatch)
                                .clickable { color = index },
                        )
                    }
                }
                if (!isMain) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .tvFocusVisual()
                            .toggleable(value = kid, role = Role.Switch, onValueChange = { kid = it }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.kids_profile), style = MaterialTheme.typography.titleSmall)
                            Text(
                                stringResource(R.string.kids_profile_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = kid, onCheckedChange = null)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, color, kid) }, modifier = Modifier.tvFocusVisual()) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete, modifier = Modifier.tvFocusVisual()) {
                        Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.tvFocusVisual()) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

private fun formatDateTime(epochMs: Long): String =
    SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(Date(epochMs))

@Composable
private fun appVersion(): String {
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }
}
