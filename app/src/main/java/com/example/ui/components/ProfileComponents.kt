package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.entity.ProfileEntity
import com.example.domain.model.FocusPack
import com.example.ui.theme.LocalCadenceColors
import com.example.ui.theme.TagPalette
import com.example.ui.util.RoutineIcons
import com.example.ui.viewmodel.ProfileSummaryUi

@Composable
fun ActiveProfileChip(
    activeProfile: ProfileEntity?,
    otherProfilesDueCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val profileName = activeProfile?.name ?: "Personal"
    val accent = activeProfile?.let { Color(it.colorArgb.toULong()) } ?: MaterialTheme.colorScheme.primary
    val iconKey = activeProfile?.iconKey ?: "schedule"
    val extended = LocalCadenceColors.current

    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = extended.cardSurface,
        border = BorderStroke(1.dp, extended.cardBorder),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .testTag("active_profile_chip"),
    ) {
        Row(
            modifier = Modifier.padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                modifier = Modifier.size(28.dp),
                shape = CircleShape,
                color = accent,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = RoutineIcons.resolve(iconKey),
                        contentDescription = null,
                        tint = extended.heroContent,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Text(
                text = profileName,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (activeProfile?.isShared == true) {
                Icon(
                    imageVector = Icons.Rounded.Group,
                    contentDescription = "Shared profile",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp),
                )
            }
            if (otherProfilesDueCount > 0) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondary),
                )
            }
            Icon(
                imageVector = Icons.Rounded.UnfoldMore,
                contentDescription = "Switch profile",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
fun ProfileQuickSwitcherStrip(
    profiles: List<ProfileSummaryUi>,
    activeProfileId: Long?,
    onSelectProfile: (Long) -> Unit,
    onOpenManager: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCadenceColors.current
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        contentPadding = PaddingValues(vertical = 4.dp),
    ) {
        items(profiles, key = { it.profile.id }) { summary ->
            val profile = summary.profile
            val selected = profile.id == activeProfileId
            val accent = Color(profile.colorArgb.toULong())
            val containerColor = if (selected) accent else extended.cardSurface
            val contentColor = if (selected) extended.heroContent else MaterialTheme.colorScheme.onSurface

            Surface(
                onClick = { onSelectProfile(profile.id) },
                shape = CircleShape,
                color = containerColor,
                contentColor = contentColor,
                border = if (!selected) BorderStroke(1.dp, extended.cardBorder) else null,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("profile_pill_${profile.id}"),
            ) {
                // Same height whether or not it carries a "2 due" badge; icons and the
                // badge sit on the name's cap height.
                PillContent(height = PillHeight.Chip) {
                    val style = MaterialTheme.typography.labelLarge
                    Icon(
                        imageVector = RoutineIcons.resolve(profile.iconKey),
                        contentDescription = null,
                        tint = if (selected) extended.heroContent else accent,
                        modifier = capHeightCenter(style.fontSize).size(16.dp),
                    )
                    Text(
                        text = profile.name,
                        style = style,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.alignByBaseline(),
                    )
                    if (profile.isShared) {
                        Icon(
                            imageVector = Icons.Rounded.Group,
                            contentDescription = "Shared",
                            tint = if (selected) extended.heroContent else accent,
                            modifier = capHeightCenter(style.fontSize).size(16.dp),
                        )
                    }
                    if (summary.dueCount > 0) {
                        Surface(
                            shape = CircleShape,
                            color = if (selected) {
                                extended.heroContent.copy(alpha = 0.22f)
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                            modifier = capHeightCenter(style.fontSize),
                        ) {
                            Text(
                                text = "${summary.dueCount} due",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) {
                                    extended.heroContent
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    } else if (summary.activeTimerCount > 0) {
                        Text(
                            text = "• ${summary.activeTimerCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) {
                                extended.heroContent.copy(alpha = 0.85f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.alignByBaseline(),
                        )
                    }
                }
            }
        }

        item(key = "add_manage_profile") {
            Surface(
                onClick = onOpenManager,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("manage_profiles_pill"),
            ) {
                PillContent(height = PillHeight.Chip, spacing = 4.dp) {
                    val style = MaterialTheme.typography.labelLarge
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = capHeightCenter(style.fontSize).size(16.dp),
                    )
                    Text(
                        text = "Profiles",
                        style = style,
                        modifier = Modifier.alignByBaseline(),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProfileManagerBottomSheet(
    profiles: List<ProfileSummaryUi>,
    activeProfileId: Long?,
    isGoogleSignedIn: Boolean = false,
    currentUserUid: String? = null,
    onDismiss: () -> Unit,
    onSelectProfile: (Long) -> Unit,
    onCreateProfile: (name: String, iconKey: String, colorArgb: Long, starterPack: FocusPack?) -> Unit,
    onUpdateProfile: (ProfileEntity) -> Unit,
    onDeleteProfile: (Long) -> Unit,
    onEnableProfileSharing: (profileId: Long, regenerateCode: Boolean) -> Unit = { _, _ -> },
    onJoinSharedProfile: (inviteCode: String) -> Unit = {},
    onLeaveSharedProfile: (profileId: Long) -> Unit = {},
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showCreateDialog by remember { mutableStateOf(false) }
    var showJoinCard by remember { mutableStateOf(false) }
    var inviteCodeInput by remember { mutableStateOf("") }
    var editingProfile by remember { mutableStateOf<ProfileEntity?>(null) }
    var sharingProfileId by remember { mutableStateOf<Long?>(null) }
    var pendingDelete by remember { mutableStateOf<ProfileEntity?>(null) }
    var pendingLeave by remember { mutableStateOf<ProfileEntity?>(null) }
    val extended = LocalCadenceColors.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Profiles",
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text(
                        text = "Keep workspaces separated or share one for parenting & home",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = { showJoinCard = !showJoinCard },
                    modifier = Modifier.testTag("toggle_join_shared_button"),
                ) {
                    Icon(Icons.Rounded.GroupAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Join")
                }
            }

            if (showJoinCard) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = extended.sectionSurface,
                    border = BorderStroke(1.dp, extended.cardBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Join Shared Profile",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        if (!isGoogleSignedIn) {
                            Text(
                                text = "Sign in with Google in Settings first to collaborate on shared profiles.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = inviteCodeInput,
                                    onValueChange = { inviteCodeInput = it.uppercase() },
                                    label = { Text("Invite code (e.g., H7K9-M2PU)") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("join_shared_profile_input"),
                                )
                                Button(
                                    onClick = {
                                        onJoinSharedProfile(inviteCodeInput)
                                        inviteCodeInput = ""
                                        showJoinCard = false
                                        onDismiss()
                                    },
                                    enabled = inviteCodeInput.trim().length >= 8,
                                    shape = CircleShape,
                                    modifier = Modifier.testTag("join_shared_profile_button"),
                                ) {
                                    Text("Join")
                                }
                            }
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(profiles, key = { it.profile.id }) { summary ->
                    val profile = summary.profile
                    val selected = profile.id == activeProfileId
                    val accent = Color(profile.colorArgb.toULong())
                    val isOwnerOrLocal = !profile.isShared || profile.ownerUid == null || profile.ownerUid == currentUserUid
                    val memberCount = profile.memberUidsList().size

                    Surface(
                        onClick = {
                            onSelectProfile(profile.id)
                            onDismiss()
                        },
                        shape = MaterialTheme.shapes.large,
                        color = if (selected) {
                            accent.copy(alpha = 0.14f)
                        } else {
                            extended.cardSurface
                        },
                        border = if (selected) {
                            BorderStroke(2.dp, accent)
                        } else {
                            BorderStroke(1.dp, extended.cardBorder)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sheet_profile_${profile.id}"),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Surface(
                                modifier = Modifier.size(42.dp),
                                shape = CircleShape,
                                color = if (selected) accent else accent.copy(alpha = 0.16f),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = RoutineIcons.resolve(profile.iconKey),
                                        contentDescription = null,
                                        tint = if (selected) extended.heroContent else accent,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = profile.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (profile.isShared) {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Group,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.size(12.dp),
                                                )
                                                Text(
                                                    text = "${memberCount.coerceAtLeast(1)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                )
                                            }
                                        }
                                    }
                                }
                                // Status and counts wrap as whole pieces under the name, so the
                                // Active pill never gets squeezed beside it.
                                FlowRow(
                                    modifier = Modifier.padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (selected) {
                                        Surface(shape = CircleShape, color = accent) {
                                            Text(
                                                text = "Active",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = extended.heroContent,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            )
                                        }
                                    }
                                    val meta = buildList {
                                        add("${summary.routineCount} routine${if (summary.routineCount == 1) "" else "s"}")
                                        add("${summary.activeTimerCount} running")
                                        if (profile.isShared) add("Shared")
                                    }
                                    meta.forEach { piece ->
                                        Text(
                                            text = piece,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }

                            IconButton(
                                onClick = { sharingProfileId = profile.id },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("share_profile_${profile.id}"),
                            ) {
                                Icon(
                                    imageVector = if (profile.isShared) Icons.Rounded.Group else Icons.Rounded.Share,
                                    contentDescription = "Share ${profile.name}",
                                    tint = if (profile.isShared) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            IconButton(
                                onClick = { editingProfile = profile },
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Edit ${profile.name}")
                            }

                            if (!isOwnerOrLocal) {
                                IconButton(
                                    onClick = { pendingLeave = profile },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("leave_profile_${profile.id}"),
                                ) {
                                    Icon(
                                        Icons.Rounded.Logout,
                                        contentDescription = "Leave ${profile.name}",
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            } else if (profiles.size > 1) {
                                IconButton(
                                    onClick = { pendingDelete = profile },
                                    modifier = Modifier.minimumInteractiveComponentSize(),
                                ) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete ${profile.name}",
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Button(
                onClick = { showCreateDialog = true },
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
                    .testTag("create_profile_button"),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("New Profile")
            }
        }
    }

    if (showCreateDialog) {
        ProfileEditorDialog(
            initialProfile = null,
            onDismiss = { showCreateDialog = false },
            onSave = { name, iconKey, colorArgb, pack ->
                onCreateProfile(name, iconKey, colorArgb, pack)
                showCreateDialog = false
                onDismiss()
            },
        )
    }

    editingProfile?.let { profile ->
        ProfileEditorDialog(
            initialProfile = profile,
            onDismiss = { editingProfile = null },
            onSave = { name, iconKey, colorArgb, _ ->
                onUpdateProfile(
                    profile.copy(
                        name = name,
                        iconKey = iconKey,
                        colorArgb = colorArgb,
                    ),
                )
                editingProfile = null
            },
        )
    }

    sharingProfileId?.let { pid ->
        val liveProfile = profiles.firstOrNull { it.profile.id == pid }?.profile
        if (liveProfile != null) {
            ShareProfileDialog(
                profile = liveProfile,
                isGoogleSignedIn = isGoogleSignedIn,
                currentUserUid = currentUserUid,
                onDismiss = { sharingProfileId = null },
                onEnableOrRegenerate = { regen -> onEnableProfileSharing(liveProfile.id, regen) },
                onLeave = {
                    sharingProfileId = null
                    pendingLeave = liveProfile
                },
            )
        } else {
            sharingProfileId = null
        }
    }

    pendingDelete?.let { profile ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete \"${profile.name}\"?") },
            text = { Text("This removes all routines, tags, and logged history inside this profile.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteProfile(profile.id)
                        pendingDelete = null
                    },
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    pendingLeave?.let { profile ->
        AlertDialog(
            onDismissRequest = { pendingLeave = null },
            title = { Text("Leave \"${profile.name}\"?") },
            text = { Text("Removes this shared profile from your device. Other members keep all shared routines and history.") },
            confirmButton = {
                Button(
                    onClick = {
                        onLeaveSharedProfile(profile.id)
                        pendingLeave = null
                    },
                ) {
                    Text("Leave")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingLeave = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
fun ShareProfileDialog(
    profile: ProfileEntity,
    isGoogleSignedIn: Boolean,
    currentUserUid: String?,
    onDismiss: () -> Unit,
    onEnableOrRegenerate: (regenerateCode: Boolean) -> Unit,
    onLeave: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var copiedFeedback by remember { mutableStateOf(false) }
    val memberNames = profile.memberNamesMap()
    val memberUids = profile.memberUidsList()
    val isOwner = !profile.isShared || profile.ownerUid == null || profile.ownerUid == currentUserUid
    val extended = LocalCadenceColors.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.Group, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Share \"${profile.name}\"")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!isGoogleSignedIn) {
                    Text(
                        text = "Sign in with Google in Settings to share profiles via invite codes and sync live updates.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (!profile.isShared) {
                    Text(
                        text = "Turn \"${profile.name}\" into a collaborative profile so partners or family members can view timers, log routines, and see who completed each entry.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    // A code is shown only while it can still be used; the rules enforce the same limits.
                    val activeCode = profile.inviteCode?.takeIf {
                        (profile.inviteExpiresAtMillis ?: 0L) > System.currentTimeMillis()
                    }
                    if (!isOwner) {
                        Text(
                            text = "Only the owner can invite people. Ask them for a code.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (activeCode == null) {
                        Text(
                            text = "No active code. Create one to invite someone: it works once and expires after 24 hours.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = { onEnableOrRegenerate(true) },
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("create_invite_code_button"),
                        ) {
                            Text("Create Invite Code")
                        }
                    } else activeCode.let { code ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = extended.sectionSurface,
                            border = BorderStroke(1.dp, extended.cardBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column {
                                    Text(
                                        text = "Invite Code",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = code,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.testTag("shared_invite_code_text"),
                                    )
                                }
                                Row {
                                    IconButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(code))
                                            copiedFeedback = true
                                        },
                                        modifier = Modifier.testTag("copy_invite_code_button"),
                                    ) {
                                        Icon(
                                            imageVector = if (copiedFeedback) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                            contentDescription = "Copy invite code",
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            copiedFeedback = false
                                            onEnableOrRegenerate(true)
                                        },
                                        modifier = Modifier.testTag("regenerate_invite_code_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = "Replace with a new invite code",
                                        )
                                    }
                                }
                            }
                        }
                        Text(
                            text = "Works once · expires ${formatInviteExpiry(profile.inviteExpiresAtMillis ?: 0L)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Text("Collaborators (${memberUids.size.coerceAtLeast(1)})", style = MaterialTheme.typography.labelMedium)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        memberUids.forEach { uid ->
                            val displayName = memberNames[uid] ?: if (uid == currentUserUid) "You" else "Member"
                            val roleLabel = if (uid == profile.ownerUid) "Owner" else "Member"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (uid == currentUserUid) "$displayName (You)" else displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = roleLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (isGoogleSignedIn && !profile.isShared) {
                Button(
                    onClick = { onEnableOrRegenerate(false) },
                    modifier = Modifier.testTag("enable_profile_sharing_button"),
                ) {
                    Text("Create Invite Code")
                }
            } else if (!isOwner && profile.isShared) {
                Button(onClick = onLeave) {
                    Text("Leave Profile")
                }
            } else {
                Button(onClick = onDismiss) {
                    Text("Done")
                }
            }
        },
        dismissButton = {
            if (!isOwner || (isGoogleSignedIn && !profile.isShared)) {
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileEditorDialog(
    initialProfile: ProfileEntity? = null,
    onDismiss: () -> Unit,
    onSave: (name: String, iconKey: String, colorArgb: Long, starterPack: FocusPack?) -> Unit,
) {
    var name by remember(initialProfile) { mutableStateOf(initialProfile?.name ?: "") }
    var selectedColor by remember(initialProfile) {
        mutableLongStateOf(initialProfile?.colorArgb ?: TagPalette[0].value.toLong())
    }
    var selectedIcon by remember(initialProfile) {
        mutableStateOf(initialProfile?.iconKey ?: "schedule")
    }
    var selectedPack by remember(initialProfile) { mutableStateOf<FocusPack?>(null) }
    val extended = LocalCadenceColors.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialProfile == null) "New Profile" else "Edit Profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Profile name (e.g., Baby Leo, Work)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_name_input"),
                )

                if (initialProfile == null) {
                    Text("Starter Template (Optional)", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = selectedPack == null,
                            onClick = { selectedPack = null },
                            label = { Text("Blank") },
                        )
                        FocusPack.entries.forEach { pack ->
                            FilterChip(
                                selected = selectedPack == pack,
                                onClick = {
                                    selectedPack = pack
                                    if (name.isBlank()) name = pack.title
                                    selectedIcon = pack.iconKey
                                    selectedColor = TagPalette[pack.paletteIndex % TagPalette.size].value.toLong()
                                },
                                label = { Text(pack.title) },
                            )
                        }
                    }
                }

                Text("Color", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TagPalette.forEach { swatch ->
                        val swatchArgb = swatch.value.toLong()
                        val isSelected = swatchArgb == selectedColor
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(swatch)
                                .then(
                                    if (isSelected) {
                                        Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    } else {
                                        Modifier
                                    },
                                )
                                .clickable { selectedColor = swatchArgb },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    tint = extended.heroContent,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                CategorizedIconPicker(
                    selectedIconKey = selectedIcon,
                    accentColor = Color(selectedColor.toULong()),
                    onSelectIcon = { selectedIcon = it },
                    compactDialog = true,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalName = name.trim().ifBlank { selectedPack?.title ?: "New Profile" }
                    onSave(finalName, selectedIcon, selectedColor, selectedPack)
                },
                enabled = name.isNotBlank() || selectedPack != null,
                modifier = Modifier.testTag("save_profile_dialog_button"),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

/** "in 23 hours", "in 45 minutes", or "soon". */
internal fun formatInviteExpiry(expiresAtMillis: Long): String {
    val minutes = Math.round((expiresAtMillis - System.currentTimeMillis()) / 60_000.0)
    return when {
        minutes >= 90 -> "in ${Math.round(minutes / 60.0)} hours"
        minutes >= 2 -> "in $minutes minutes"
        else -> "soon"
    }
}
