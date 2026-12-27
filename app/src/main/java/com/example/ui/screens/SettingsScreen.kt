package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsPaused
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.local.entity.AlertQuality
import com.example.data.sync.DavConnectionConfig
import com.example.data.sync.GoogleAuthHelper
import com.example.data.sync.RestoreMode
import com.example.data.sync.SyncProvider
import com.example.domain.model.FocusPack
import com.example.notifications.NotificationHelper
import com.example.ui.components.BackupRestorePreviewDialog
import com.example.ui.components.DavConfigBottomSheet
import com.example.ui.components.SyncAndBackupCard
import com.example.ui.theme.AnimationStyle
import com.example.ui.theme.LocalCadenceColors
import com.example.ui.theme.ThemePreference
import com.example.ui.util.TimeFormatters
import com.example.ui.viewmodel.CadenceUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    uiState: CadenceUiState,
    onSetThemePreference: (ThemePreference) -> Unit,
    onSetUseDynamicColor: (Boolean) -> Unit,
    onSetNotificationsEnabled: (Boolean) -> Unit,
    onSetDefaultLeadMinutes: (Int) -> Unit,
    onSetDefaultSnoozeMinutes: (Int) -> Unit,
    onSetQuietHoursEnabled: (Boolean) -> Unit,
    onSetQuietStartMinutes: (Int) -> Unit,
    onSetQuietEndMinutes: (Int) -> Unit,
    onSetUse24HourFormat: (Boolean) -> Unit,
    onSetShowSecondsInTimers: (Boolean) -> Unit,
    onSetAnimationStyle: (AnimationStyle) -> Unit = {},
    onOpenProfileManager: () -> Unit,
    onOpenOnboarding: () -> Unit,
    onAddFocusPack: (FocusPack) -> Unit,
    onNotificationPermissionGranted: () -> Unit,
    onSelectSyncProvider: (SyncProvider) -> Unit,
    onSetAutoSyncEnabled: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onGoogleSignedIn: () -> Unit,
    onGoogleAuthError: (String) -> Unit,
    onSignOutGoogle: (CredentialManager) -> Unit,
    onTestDavConnection: (SyncProvider, DavConnectionConfig) -> Unit,
    onClearDavTestState: () -> Unit,
    onSaveDavConfigAndEnable: (SyncProvider, DavConnectionConfig) -> Unit,
    onExportBackupToUri: (android.content.ContentResolver, Uri, String) -> Unit,
    onLoadBackupPreviewFromUri: (android.content.ContentResolver, Uri, String) -> Unit,
    onSyncFolderPicked: (android.content.ContentResolver, Uri) -> Unit = { _, _ -> },
    onConfirmRestoreBackup: (RestoreMode) -> Unit,
    onDismissBackupPreview: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val settings = uiState.settings
    var davConfigProvider by remember { mutableStateOf<SyncProvider?>(null) }
    var hasNotifPermission by remember {
        mutableStateOf(NotificationHelper.hasNotificationPermission(context))
    }
    var canExactAlarms by remember {
        mutableStateOf(NotificationHelper.canScheduleExactAlarms(context))
    }
    var canFullScreenIntent by remember {
        mutableStateOf(NotificationHelper.canUseFullScreenIntent(context))
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val prevExact = canExactAlarms
                val nextNotif = NotificationHelper.hasNotificationPermission(context)
                val nextExact = NotificationHelper.canScheduleExactAlarms(context)
                val nextFullScreen = NotificationHelper.canUseFullScreenIntent(context)
                hasNotifPermission = nextNotif
                canExactAlarms = nextExact
                canFullScreenIntent = nextFullScreen
                if (!prevExact && nextExact) {
                    onNotificationPermissionGranted()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotifPermission = granted
        if (granted) {
            onNotificationPermissionGranted()
            NotificationHelper.showTestNotification(context)
        } else {
            NotificationHelper.openNotificationSettings(context)
        }
    }
    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            val fileName = resolveUriDisplayName(context, uri) ?: "cadence-backup.json"
            onExportBackupToUri(context.contentResolver, uri, fileName)
        }
    }
    val syncFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) onSyncFolderPicked(context.contentResolver, uri)
    }
    val restoreBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val fileName = resolveUriDisplayName(context, uri) ?: "cadence-backup.json"
            onLoadBackupPreviewFromUri(context.contentResolver, uri, fileName)
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Column {
                    Text(
                        text = "Preferences",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.headlineLarge,
                    )
                }
            }

            // Appearance & Dark Mode
            item {
                val extended = LocalCadenceColors.current
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = extended.cardSurface,
                    border = BorderStroke(1.dp, extended.cardBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Rounded.DarkMode, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Appearance & Theme", style = MaterialTheme.typography.titleMedium)
                        }

                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            val options = listOf(
                                ThemePreference.SYSTEM to "System",
                                ThemePreference.LIGHT to "Light",
                                ThemePreference.DARK to "Dark",
                            )
                            options.forEachIndexed { idx, (pref, label) ->
                                SegmentedButton(
                                    selected = settings.themePreference == pref,
                                    onClick = { onSetThemePreference(pref) },
                                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = options.size),
                                    modifier = Modifier.testTag("theme_option_${pref.name}"),
                                ) {
                                    Text(label)
                                }
                            }
                        }

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Dynamic Wallpaper Color", style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        "Blend Material 3 colors with your device wallpaper",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = settings.useDynamicColor,
                                    onCheckedChange = onSetUseDynamicColor,
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("24-Hour Clock", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "Display timestamps as 18:30 instead of 6:30 PM",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = settings.use24HourFormat,
                                onCheckedChange = onSetUse24HourFormat,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Show Seconds in Timers", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "Live second-by-second countdown on cards",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = settings.showSecondsInTimers,
                                onCheckedChange = onSetShowSecondsInTimers,
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Animations", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = when (settings.animationStyle) {
                                    AnimationStyle.AUTO -> "Snappy, or none when Android's Remove animations is on"
                                    AnimationStyle.NONE -> "Changes happen instantly"
                                    AnimationStyle.SNAPPY -> "Quick and crisp"
                                    AnimationStyle.GRACEFUL -> "Slower and softer"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                val styles = AnimationStyle.entries
                                styles.forEachIndexed { idx, style ->
                                    SegmentedButton(
                                        selected = settings.animationStyle == style,
                                        onClick = { onSetAnimationStyle(style) },
                                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = styles.size),
                                        modifier = Modifier.testTag("animation_option_${style.name}"),
                                    ) {
                                        Text(style.label, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Notifications & Customizable Reminders
            item {
                val extended = LocalCadenceColors.current
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = extended.cardSurface,
                    border = BorderStroke(1.dp, extended.cardBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Notifications & Reminders", style = MaterialTheme.typography.titleMedium)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Enable Routine Reminders", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    if (hasNotifPermission) "Notifications allowed" else "Allow notifications to receive alerts",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = settings.notificationsEnabled,
                                onCheckedChange = { enabled ->
                                    if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        onSetNotificationsEnabled(enabled)
                                    }
                                },
                                modifier = Modifier.testTag("settings_notifications_switch"),
                            )
                        }

                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = extended.sectionSurface,
                            border = BorderStroke(1.dp, extended.cardBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text("System Alert Permissions", style = MaterialTheme.typography.labelLarge)

                                PermissionStatusRow(
                                    title = "Notifications",
                                    subtitle = if (hasNotifPermission) {
                                        "Granted for silent, standard, and alarm banners"
                                    } else {
                                        "Required to show any routine alerts"
                                    },
                                    granted = hasNotifPermission,
                                    actionLabel = "Allow",
                                    tag = "perm_notifications_btn",
                                    onAction = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            NotificationHelper.openNotificationSettings(context)
                                        }
                                    },
                                )

                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                    PermissionStatusRow(
                                        title = "Exact Alarm Timing",
                                        subtitle = if (canExactAlarms) {
                                            "Granted — alarms fire precisely on time"
                                        } else {
                                            "Needed so Alarm-quality routines aren't delayed by Doze"
                                        },
                                        granted = canExactAlarms,
                                        actionLabel = "Allow",
                                        tag = "perm_exact_alarms_btn",
                                        onAction = { NotificationHelper.openExactAlarmSettings(context) },
                                    )
                                }

                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                    PermissionStatusRow(
                                        title = "Full-Screen Alarms",
                                        subtitle = if (canFullScreenIntent) {
                                            "Granted — alarms wake the lock screen"
                                        } else {
                                            "Needed to open the full-screen alarm screen over lock screen"
                                        },
                                        granted = canFullScreenIntent,
                                        actionLabel = "Allow",
                                        tag = "perm_full_screen_btn",
                                        onAction = { NotificationHelper.openFullScreenIntentSettings(context) },
                                    )
                                }
                            }
                        }

                        Text("Lead Time for New Routines", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0 to "At due time", 5 to "5m before", 10 to "10m before", 15 to "15m before", 30 to "30m before").forEach { (mins, label) ->
                                FilterChip(
                                    selected = settings.defaultLeadMinutes == mins,
                                    onClick = { onSetDefaultLeadMinutes(mins) },
                                    label = { Text(label) },
                                )
                            }
                        }

                        Text("Default Snooze Duration", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(5 to "5m", 10 to "10m", 15 to "15m", 30 to "30m").forEach { (mins, label) ->
                                FilterChip(
                                    selected = settings.defaultSnoozeMinutes == mins,
                                    onClick = { onSetDefaultSnoozeMinutes(mins) },
                                    label = { Text(label) },
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Quiet Hours", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "Holds reminders until the quiet window ends. Alarms still ring.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = settings.quietHoursEnabled,
                                onCheckedChange = onSetQuietHoursEnabled,
                            )
                        }

                        if (settings.quietHoursEnabled) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                QuietTimeAdjuster(
                                    label = "Quiet Start",
                                    minutesOfDay = settings.quietStartMinutes,
                                    use24Hour = settings.use24HourFormat,
                                    onAdjust = onSetQuietStartMinutes,
                                    modifier = Modifier.weight(1f),
                                )
                                QuietTimeAdjuster(
                                    label = "Quiet End",
                                    minutesOfDay = settings.quietEndMinutes,
                                    use24Hour = settings.use24HourFormat,
                                    onAdjust = onSetQuietEndMinutes,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        Text("Test Alert Qualities", style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                Triple(AlertQuality.SILENT_NOTIFICATION, "Silent", Icons.Rounded.NotificationsPaused),
                                Triple(AlertQuality.STANDARD_NOTIFICATION, "Standard", Icons.Rounded.NotificationsActive),
                                Triple(AlertQuality.ALARM, "Alarm", Icons.Rounded.Alarm),
                            ).forEach { (quality, label, icon) ->
                                FilledTonalButton(
                                    onClick = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            NotificationHelper.showTestAlert(context, quality)
                                        }
                                    },
                                    shape = CircleShape,
                                    modifier = Modifier.testTag("test_alert_${quality.name}"),
                                ) {
                                    Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(label)
                                }
                            }
                        }
                    }
                }
            }

            // Profiles, Focus Packs & Onboarding
            item {
                val extended = LocalCadenceColors.current
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = extended.cardSurface,
                    border = BorderStroke(1.dp, extended.cardBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Rounded.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Profiles & Focus Packs", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = "You have ${uiState.profiles.size} profile${if (uiState.profiles.size == 1) "" else "s"} (active: ${uiState.activeProfile?.name ?: "Personal"}). Add a pack below to create a new profile with starter routines.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = onOpenProfileManager,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_manage_profiles_button"),
                        ) {
                            Text("Manage & Switch Profiles (${uiState.profiles.size})")
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FocusPack.entries.forEach { pack ->
                                FilterChip(
                                    selected = false,
                                    onClick = { onAddFocusPack(pack) },
                                    label = { Text("+ ${pack.title}") },
                                )
                            }
                        }
                        FilledTonalButton(
                            onClick = onOpenOnboarding,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reopen_onboarding_button"),
                        ) {
                            Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Open Onboarding Picker")
                        }
                    }
                }
            }

            // Server Sync & JSON File Backup
            item {
                SyncAndBackupCard(
                    settings = settings,
                    syncOperationState = uiState.syncOperationState,
                    isGoogleSignedIn = uiState.isGoogleSignedIn,
                    googleAccountEmail = uiState.googleAccountEmail,
                    onSelectSyncProvider = onSelectSyncProvider,
                    isGoogleSignInAvailable = remember { GoogleAuthHelper.isConfigured(context) },
                    onSetAutoSyncEnabled = onSetAutoSyncEnabled,
                    onGoogleSignIn = {
                        GoogleAuthHelper.onGoogleSignInClicked(
                            context = context,
                            credentialManager = credentialManager,
                            onAuthSuccess = onGoogleSignedIn,
                            onAuthError = onGoogleAuthError,
                            scope = coroutineScope,
                        )
                    },
                    onGoogleSignOut = { onSignOutGoogle(credentialManager) },
                    onOpenDavConfig = { provider ->
                        onClearDavTestState()
                        davConfigProvider = provider
                    },
                    onChooseSyncFolder = { syncFolderLauncher.launch(null) },
                    onSyncNow = onSyncNow,
                    onExportBackup = {
                        val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                        exportBackupLauncher.launch("cadence-backup-$stamp.json")
                    },
                    onRestoreBackup = {
                        restoreBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    },
                )
            }
        }

        davConfigProvider?.let { activeDavProvider ->
            DavConfigBottomSheet(
                provider = activeDavProvider,
                settings = settings,
                davTestState = uiState.davTestState,
                onDismiss = {
                    onClearDavTestState()
                    davConfigProvider = null
                },
                onTestConnection = onTestDavConnection,
                onSaveAndEnable = { provider, config ->
                    onSaveDavConfigAndEnable(provider, config)
                    davConfigProvider = null
                },
            )
        }

        uiState.backupPreview?.let { preview ->
            BackupRestorePreviewDialog(
                preview = preview,
                use24Hour = settings.use24HourFormat,
                onDismiss = onDismissBackupPreview,
                onConfirmRestore = onConfirmRestoreBackup,
            )
        }
    }
}

private fun resolveUriDisplayName(context: Context, uri: Uri): String? {
    return try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
    } catch (_: Exception) {
        null
    }
}

@Composable
private fun QuietTimeAdjuster(
    label: String,
    minutesOfDay: Int,
    use24Hour: Boolean,
    onAdjust: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCadenceColors.current
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = extended.sectionSurface,
        border = BorderStroke(1.dp, extended.cardBorder),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall)
            Text(
                text = TimeFormatters.formatMinuteOfDay(minutesOfDay, use24Hour),
                style = MaterialTheme.typography.titleSmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(
                    onClick = { onAdjust((minutesOfDay - 30 + 1440) % 1440) },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Text("-30m", style = MaterialTheme.typography.labelSmall)
                }
                IconButton(
                    onClick = { onAdjust((minutesOfDay + 30) % 1440) },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add 30 minutes", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun PermissionStatusRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    actionLabel: String,
    tag: String,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (granted) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "$title granted",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Granted",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        } else {
            OutlinedButton(
                onClick = onAction,
                shape = CircleShape,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag(tag),
            ) {
                Text(actionLabel)
            }
        }
    }
}
