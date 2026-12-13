package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.preferences.UserSettings
import com.example.data.sync.BackupPreview
import com.example.data.sync.DavConnectionConfig
import com.example.data.sync.DavTestState
import com.example.data.sync.RestoreMode
import com.example.data.sync.SyncOperationState
import com.example.data.sync.GoogleAuthHelper
import com.example.data.sync.SyncProvider
import com.example.ui.theme.LocalCadenceColors
import com.example.ui.util.TimeFormatters
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SyncAndBackupCard(
    settings: UserSettings,
    syncOperationState: SyncOperationState,
    isGoogleSignedIn: Boolean,
    googleAccountEmail: String?,
    onSelectSyncProvider: (SyncProvider) -> Unit,
    /** False when this build has no Google configuration; sign-in is then shown as unavailable. */
    isGoogleSignInAvailable: Boolean = true,
    onSetAutoSyncEnabled: (Boolean) -> Unit,
    onGoogleSignIn: () -> Unit,
    onGoogleSignOut: () -> Unit,
    onOpenDavConfig: (SyncProvider) -> Unit,
    onChooseSyncFolder: () -> Unit = {},
    onSyncNow: () -> Unit,
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCadenceColors.current
    val isSyncing = syncOperationState is SyncOperationState.Syncing

    Surface(
        shape = MaterialTheme.shapes.large,
        color = extended.cardSurface,
        border = BorderStroke(1.dp, extended.cardBorder),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloudSync,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text("Sync & Backup", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Latest edit wins automatically across devices",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SyncProvider.entries.forEach { provider ->
                    val selected = settings.syncProvider == provider
                    val icon = providerIcon(provider, isGoogleSignedIn)
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        } else {
                            extended.sectionSurface
                        },
                        border = BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                extended.cardBorder
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("sync_provider_${provider.name}")
                            .clickable {
                                if ((provider == SyncProvider.WEBDAV || provider == SyncProvider.CALDAV) &&
                                    settings.davServerUrl.isBlank() &&
                                    settings.calDavCollectionUrl.isBlank()
                                ) {
                                    onOpenDavConfig(provider)
                                } else if (provider == SyncProvider.FOLDER && settings.syncFolderUri.isBlank()) {
                                    onChooseSyncFolder()
                                } else {
                                    onSelectSyncProvider(provider)
                                }
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(22.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = provider.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = if (provider == SyncProvider.GOOGLE_CLOUD && !isGoogleSignInAvailable) {
                                        "Not available in this version"
                                    } else {
                                        provider.subtitle
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                imageVector = if (selected) {
                                    Icons.Rounded.CheckCircle
                                } else {
                                    Icons.Rounded.RadioButtonUnchecked
                                },
                                contentDescription = if (selected) "${provider.label} selected" else "Select ${provider.label}",
                                tint = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outline
                                },
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            if (settings.syncProvider == SyncProvider.GOOGLE_CLOUD) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = extended.sectionSurface,
                    border = BorderStroke(1.dp, extended.cardBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (!isGoogleSignedIn) {
                            Text(
                                text = if (isGoogleSignInAvailable) {
                                    "Sign in with Google to sync profiles, routines, tags, and history across your devices."
                                } else {
                                    GoogleAuthHelper.NOT_CONFIGURED_MESSAGE
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(
                                onClick = onGoogleSignIn,
                                enabled = isGoogleSignInAvailable,
                                shape = CircleShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("google_cloud_sign_in_button"),
                            ) {
                                Icon(Icons.Rounded.Cloud, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Sign in with Google")
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Connected Google Account", style = MaterialTheme.typography.labelMedium)
                                    Text(
                                        text = googleAccountEmail ?: "Signed in",
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                OutlinedButton(
                                    onClick = onGoogleSignOut,
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("google_cloud_sign_out_button"),
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.Logout,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Sign Out")
                                }
                            }
                        }
                    }
                }
            }

            if (settings.syncProvider == SyncProvider.WEBDAV || settings.syncProvider == SyncProvider.CALDAV) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = extended.sectionSurface,
                    border = BorderStroke(1.dp, extended.cardBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val endpoint = if (settings.syncProvider == SyncProvider.CALDAV &&
                            settings.calDavCollectionUrl.isNotBlank()
                        ) {
                            settings.calDavCollectionUrl
                        } else {
                            settings.davServerUrl
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (settings.syncProvider == SyncProvider.WEBDAV) {
                                        "WebDAV / Nextcloud Endpoint"
                                    } else {
                                        "CalDAV Collection Endpoint"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                Text(
                                    text = endpoint.ifBlank { "Server not configured yet" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (settings.syncProvider == SyncProvider.WEBDAV && endpoint.isNotBlank()) {
                                    Text(
                                        text = "Snapshot: ${settings.davRemotePath}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            FilledTonalButton(
                                onClick = { onOpenDavConfig(settings.syncProvider) },
                                shape = CircleShape,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("dav_configure_button"),
                            ) {
                                Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (endpoint.isBlank()) "Set Up" else "Edit")
                            }
                        }
                    }
                }
            }

            if (settings.syncProvider == SyncProvider.FOLDER) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = extended.sectionSurface,
                    border = BorderStroke(1.dp, extended.cardBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Sync Folder", style = MaterialTheme.typography.labelMedium)
                                Text(
                                    text = settings.syncFolderName.ifBlank {
                                        if (settings.syncFolderUri.isBlank()) "No folder chosen yet" else "Chosen folder"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            FilledTonalButton(
                                onClick = onChooseSyncFolder,
                                shape = CircleShape,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("sync_folder_choose_button"),
                            ) {
                                Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (settings.syncFolderUri.isBlank()) "Choose Folder" else "Change Folder")
                            }
                        }
                        Text(
                            text = "Pick an empty folder that another app keeps in sync, such as Syncthing, " +
                                "Nextcloud, or FolderSync. Choose the same folder on each device. " +
                                "Each device writes its own file, and Cadence merges them.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (settings.syncProvider != SyncProvider.LOCAL) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Sync Changes", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = "Syncs shortly after you log, edit, or delete routines",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.autoSyncEnabled,
                        onCheckedChange = onSetAutoSyncEnabled,
                        modifier = Modifier.testTag("auto_sync_switch"),
                    )
                }

                val canManualSync = when (settings.syncProvider) {
                    SyncProvider.LOCAL -> false
                    SyncProvider.GOOGLE_CLOUD -> isGoogleSignedIn
                    SyncProvider.WEBDAV, SyncProvider.CALDAV ->
                        settings.davServerUrl.isNotBlank() || settings.calDavCollectionUrl.isNotBlank()
                    SyncProvider.FOLDER -> settings.syncFolderUri.isNotBlank()
                }

                FilledTonalButton(
                    onClick = onSyncNow,
                    enabled = !isSyncing && canManualSync,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("sync_now_button"),
                ) {
                    if (isSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Syncing...")
                    } else {
                        Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Sync Now")
                    }
                }

                SyncStatusStrip(
                    syncOperationState = syncOperationState,
                    lastSyncAtMillis = settings.lastSyncAtMillis,
                    lastSyncStatus = settings.lastSyncStatus,
                    lastSyncError = settings.lastSyncError,
                    use24Hour = settings.use24HourFormat,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.UploadFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text("JSON File Backup", style = MaterialTheme.typography.titleSmall)
                }
                val lastBackupLabel = settings.lastBackupAtMillis?.let { ts ->
                    "Last exported ${formatDateTime(ts, settings.use24HourFormat)}"
                } ?: "Export all profiles, routines, tags, and history to a portable .json file"
                Text(
                    text = lastBackupLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Stacked so the full labels fit on narrow phones.
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onExportBackup,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("export_backup_button"),
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Export JSON Backup", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onRestoreBackup,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("restore_backup_button"),
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Restore from JSON File", maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncStatusStrip(
    syncOperationState: SyncOperationState,
    lastSyncAtMillis: Long?,
    lastSyncStatus: String,
    lastSyncError: String?,
    use24Hour: Boolean,
) {
    val extended = LocalCadenceColors.current
    val errorText = when (syncOperationState) {
        is SyncOperationState.Error -> syncOperationState.message
        else -> lastSyncError
    }
    if (!errorText.isNullOrBlank()) {
        Surface(
            shape = MaterialTheme.shapes.small,
            color = extended.overdueContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = extended.overdueContent,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = errorText,
                    style = MaterialTheme.typography.bodySmall,
                    color = extended.overdueContent,
                )
            }
        }
    } else if (lastSyncAtMillis != null) {
        Text(
            text = "${lastSyncStatus.ifBlank { "Synced" }} • ${formatDateTime(lastSyncAtMillis, use24Hour)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DavConfigBottomSheet(
    provider: SyncProvider,
    settings: UserSettings,
    davTestState: DavTestState,
    onDismiss: () -> Unit,
    onTestConnection: (SyncProvider, DavConnectionConfig) -> Unit,
    onSaveAndEnable: (SyncProvider, DavConnectionConfig) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val extended = LocalCadenceColors.current

    var serverUrl by remember(provider, settings.davServerUrl) { mutableStateOf(settings.davServerUrl) }
    var remotePath by remember(provider, settings.davRemotePath) { mutableStateOf(settings.davRemotePath) }
    var calDavCollectionUrl by remember(provider, settings.calDavCollectionUrl) {
        mutableStateOf(settings.calDavCollectionUrl)
    }
    var username by remember(provider, settings.davUsername) { mutableStateOf(settings.davUsername) }
    var password by remember(provider) { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var allowInsecureHttp by remember(provider, settings.davAllowInsecureHttp) {
        mutableStateOf(settings.davAllowInsecureHttp)
    }

    val currentConfig = DavConnectionConfig(
        serverUrl = serverUrl,
        username = username,
        password = password,
        webDavRemotePath = remotePath,
        calDavCollectionUrl = calDavCollectionUrl,
        allowInsecureHttp = allowInsecureHttp,
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (provider == SyncProvider.WEBDAV) {
                    "WebDAV / Nextcloud Setup"
                } else {
                    "CalDAV Server Setup"
                },
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = if (provider == SyncProvider.WEBDAV) {
                    "Connect to Nextcloud, ownCloud, or any standard WebDAV server over HTTPS."
                } else {
                    "Sync your routines as standard VTODO tasks with Nextcloud Tasks, Radicale, Baïkal, or Fastmail."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = serverUrl,
                onValueChange = { serverUrl = it },
                label = {
                    Text(if (provider == SyncProvider.WEBDAV) "WebDAV Server URL" else "CalDAV Server or Calendar URL")
                },
                placeholder = {
                    Text(
                        if (provider == SyncProvider.WEBDAV) {
                            "https://cloud.example.com/remote.php/dav/files/alex"
                        } else {
                            "https://cal.example.com/dav.php/calendars/alex/cadence"
                        },
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dav_server_url_input"),
            )

            if (provider == SyncProvider.WEBDAV) {
                OutlinedTextField(
                    value = remotePath,
                    onValueChange = { remotePath = it },
                    label = { Text("Remote Snapshot Path") },
                    placeholder = { Text("/cadence/cadence-sync.json") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dav_remote_path_input"),
                )
            } else {
                OutlinedTextField(
                    value = calDavCollectionUrl,
                    onValueChange = { calDavCollectionUrl = it },
                    label = { Text("Task Collection URL (optional)") },
                    placeholder = { Text("Leave blank if Server URL is already the calendar collection") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("caldav_collection_url_input"),
                )
            }

            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text("Username") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dav_username_input"),
            )

            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = {
                    Text(
                        if (settings.davHasPassword) {
                            "Password / App Password (saved — blank keeps current)"
                        } else {
                            "Password / App Password"
                        },
                    )
                },
                singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (showPassword) "Hide password" else "Show password",
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dav_password_input"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Allow local HTTP (LAN)", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "Keep off unless connecting to a trusted home-network IP",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = allowInsecureHttp,
                    onCheckedChange = { allowInsecureHttp = it },
                    modifier = Modifier.testTag("dav_allow_http_switch"),
                )
            }

            when (davTestState) {
                DavTestState.Idle -> Unit
                DavTestState.Testing -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text("Testing DAV connection...", style = MaterialTheme.typography.bodySmall)
                    }
                }
                is DavTestState.Success -> {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = extended.onTrackContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = davTestState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = extended.onTrackContent,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
                is DavTestState.Failure -> {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = extended.overdueContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = davTestState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = extended.overdueContent,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { onTestConnection(provider, currentConfig) },
                    enabled = davTestState !is DavTestState.Testing &&
                        (serverUrl.isNotBlank() || calDavCollectionUrl.isNotBlank()),
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("dav_test_button"),
                ) {
                    Text("Test Connection")
                }
                Button(
                    onClick = { onSaveAndEnable(provider, currentConfig) },
                    enabled = serverUrl.isNotBlank() || calDavCollectionUrl.isNotBlank(),
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("dav_save_button"),
                ) {
                    Text("Save & Sync")
                }
            }
        }
    }
}

@Composable
fun BackupRestorePreviewDialog(
    preview: BackupPreview,
    use24Hour: Boolean,
    onDismiss: () -> Unit,
    onConfirmRestore: (RestoreMode) -> Unit,
) {
    val extended = LocalCadenceColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Restore Backup") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${preview.displayName} • Exported ${formatDateTime(preview.exportedAtMillis, use24Hour)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = extended.sectionSurface,
                    border = BorderStroke(1.dp, extended.cardBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        BackupStatCell("Profiles", preview.profileCount)
                        BackupStatCell("Routines", preview.routineCount)
                        BackupStatCell("Tags", preview.tagCount)
                        BackupStatCell("Logs", preview.logCount)
                    }
                }
                Text(
                    text = "• Merge keeps your current items and applies newer edits.\n• Replace wipes local data and restores this backup verbatim.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onConfirmRestore(RestoreMode.MERGE_LATEST_WINS) },
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("backup_merge_button"),
                    ) {
                        Text("Merge (Latest Edit Wins)")
                    }
                    FilledTonalButton(
                        onClick = { onConfirmRestore(RestoreMode.REPLACE_ALL) },
                        shape = CircleShape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("backup_replace_button"),
                    ) {
                        Text("Replace All Local Data")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("backup_cancel_button"),
            ) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun BackupStatCell(label: String, value: Int) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value.toString(), style = MaterialTheme.typography.titleMedium)
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun providerIcon(provider: SyncProvider, isGoogleSignedIn: Boolean): ImageVector = when (provider) {
    SyncProvider.LOCAL -> Icons.Rounded.PhoneAndroid
    SyncProvider.GOOGLE_CLOUD -> if (isGoogleSignedIn) Icons.Rounded.CloudDone else Icons.Rounded.Cloud
    SyncProvider.WEBDAV -> Icons.Rounded.Storage
    SyncProvider.CALDAV -> Icons.Rounded.EventRepeat
    SyncProvider.FOLDER -> Icons.Rounded.Folder
}

private fun formatDateTime(millis: Long, use24Hour: Boolean): String {
    val datePart = SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(millis))
    val timePart = TimeFormatters.formatClockTime(millis, use24Hour)
    return "$datePart, $timePart"
}
