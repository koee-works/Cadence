package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.local.entity.AlertQuality
import com.example.data.local.entity.EventLogEntity
import com.example.domain.engine.RoutineUrgency
import com.example.notifications.NotificationHelper
import com.example.ui.components.ActiveProfileChip
import com.example.ui.components.CadenceArcProgressRing
import com.example.ui.components.EditCompletedLogDialog
import com.example.ui.components.ProfileQuickSwitcherStrip
import com.example.ui.components.QuickLogWithNoteDialog
import com.example.ui.components.RoutineTimerCard
import com.example.ui.components.TagChipPill
import com.example.ui.util.suggestedTimingFor
import com.example.domain.engine.TimingStatus
import com.example.ui.components.PillHeight
import com.example.ui.components.PillContent
import com.example.ui.theme.LocalCadenceColors
import com.example.ui.theme.MonoFontFamily
import com.example.ui.util.RoutineIcons
import com.example.ui.util.TimeFormatters
import com.example.ui.viewmodel.CadenceUiState
import com.example.ui.viewmodel.RoutineItemUi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    uiState: CadenceUiState,
    onSelectProfile: (Long) -> Unit,
    onOpenProfileManager: () -> Unit,
    onSelectTagFilter: (Long?) -> Unit,
    onOpenRoutineDetail: (Long) -> Unit,
    onOpenTagDetail: (Long) -> Unit,
    onOpenRoutineEditor: () -> Unit,
    onOpenSummaryTab: () -> Unit,
    onOpenSettingsTab: () -> Unit,
    onLogRoutine: (routineId: Long, note: String, loggedAtMillis: Long) -> Unit,
    onUpdateLogEntry: (logId: Long, newLoggedAtMillis: Long, newNote: String) -> Unit,
    onSnoozeRoutine: (Long) -> Unit,
    onNotificationPermissionGranted: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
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
                hasNotifPermission = NotificationHelper.hasNotificationPermission(context)
                val nextExact = NotificationHelper.canScheduleExactAlarms(context)
                canExactAlarms = nextExact
                canFullScreenIntent = NotificationHelper.canUseFullScreenIntent(context)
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
        if (granted) onNotificationPermissionGranted()
    }

    var logDialogRoutine by remember { mutableStateOf<RoutineItemUi?>(null) }
    var editingLog by remember { mutableStateOf<EventLogEntity?>(null) }
    var expandedRoutineIds by remember(uiState.activeProfile?.id) { mutableStateOf<Set<Long>>(emptySet()) }
    var initializedDefaults by remember(uiState.activeProfile?.id) { mutableStateOf(false) }

    // Routines with a Suggested Timing suggestion ready, for the sparkle on their card.
    val suggestionMinute = uiState.nowMillis / 60_000L
    val suggestionReady = remember(
        uiState.routines, uiState.allLogs, uiState.settings, uiState.activeProfile, uiState.currentUserUid, suggestionMinute,
    ) {
        uiState.routines
            .filter { suggestedTimingFor(uiState, it.routine, suggestionMinute * 60_000L) is TimingStatus.Suggestions }
            .map { it.routine.id }
            .toSet()
    }
    val filteredRoutines = remember(uiState.routines, uiState.selectedDashboardTagId) {
        val activeOnly = uiState.routines.filter { it.routine.isActive }
        val tagId = uiState.selectedDashboardTagId
        if (tagId == null) activeOnly
        else activeOnly.filter { item -> item.tags.any { it.id == tagId } }
    }

    // Float active timers to the top, ordered by urgency and due time
    val activeTimers = remember(filteredRoutines) {
        filteredRoutines.filter { it.isActiveTimer }
    }
    val chainedOrManualRoutines = remember(filteredRoutines) {
        filteredRoutines.filter { !it.isActiveTimer }
    }

    if (!initializedDefaults && activeTimers.isNotEmpty()) {
        val urgentIds = activeTimers
            .filter { it.urgency == RoutineUrgency.OVERDUE || it.urgency == RoutineUrgency.DUE_SOON }
            .map { it.routine.id }
            .toSet()
        expandedRoutineIds = urgentIds.ifEmpty { setOf(activeTimers.first().routine.id) }
        initializedDefaults = true
    }

    val (todayStart, todayEnd) = remember(uiState.nowMillis / 60_000L) {
        TimeFormatters.dayRangeMillis(0)
    }
    val todayLogs = remember(uiState.allLogs, todayStart, todayEnd) {
        uiState.allLogs.filter { it.loggedAtMillis in todayStart until todayEnd }
    }

    val dueNowCount = uiState.routines.count {
        it.routine.isActive && (it.urgency == RoutineUrgency.OVERDUE || it.urgency == RoutineUrgency.DUE_SOON)
    }
    val activeTimersCount = uiState.routines.count {
        it.routine.isActive && it.effectiveDueMillis != null
    }

    val extended = LocalCadenceColors.current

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
            // Expressive Top Header Row
            item {
                val otherDue = uiState.profiles
                    .filter { it.profile.id != uiState.activeProfile?.id }
                    .sumOf { it.dueCount }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = SimpleDateFormat("EEEE, MMM d", Locale.getDefault())
                                .format(Date(uiState.nowMillis)),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Cadence",
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ActiveProfileChip(
                            activeProfile = uiState.activeProfile,
                            otherProfilesDueCount = otherDue,
                            onClick = onOpenProfileManager,
                        )
                        IconButton(
                            onClick = onOpenSettingsTab,
                            modifier = Modifier.testTag("dashboard_settings_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Open Settings",
                            )
                        }
                    }
                }
            }

            // Quick Multi-Profile Switcher Strip
            if (uiState.profiles.size > 1) {
                item {
                    ProfileQuickSwitcherStrip(
                        profiles = uiState.profiles,
                        activeProfileId = uiState.activeProfile?.id,
                        onSelectProfile = onSelectProfile,
                        onOpenManager = onOpenProfileManager,
                    )
                }
            }

            // Expressive Gradient Rhythm Hero Card
            item {
                val extended = LocalCadenceColors.current
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = Color.Transparent,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(extended.heroCardStart, extended.heroCardEnd),
                                ),
                            )
                            .padding(20.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = when {
                                        dueNowCount > 0 -> "$dueNowCount routine${if (dueNowCount > 1) "s" else ""} ready for care"
                                        activeTimersCount == 0 && todayLogs.isEmpty() && uiState.routines.isNotEmpty() -> "Ready to begin"
                                        else -> "Rhythm is on track"
                                    },
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = extended.heroContent,
                                )
                                Text(
                                    text = if (activeTimersCount == 0 && todayLogs.isEmpty() && uiState.routines.isNotEmpty()) {
                                        "${uiState.routines.size} routine${if (uiState.routines.size == 1) "" else "s"} ready • Tap Log Now to start"
                                    } else {
                                        "${todayLogs.size} logged today • $activeTimersCount active timer${if (activeTimersCount == 1) "" else "s"}"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = extended.heroContent.copy(alpha = 0.85f),
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Surface(
                                        shape = CircleShape,
                                        color = extended.heroContent.copy(alpha = 0.18f),
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable(onClick = onOpenSummaryTab),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(
                                                text = "Daily Log",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = extended.heroContent,
                                            )
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                                contentDescription = null,
                                                tint = extended.heroContent,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            val totalActive = uiState.routines.count { it.routine.isActive }.coerceAtLeast(1)
                            val loggedDistinctCount = todayLogs.mapNotNull { it.routineId }.distinct().size
                            val ratio = if (loggedDistinctCount == 0) {
                                0f
                            } else {
                                (loggedDistinctCount.toFloat() / totalActive.toFloat()).coerceIn(0.08f, 1f)
                            }
                            CadenceArcProgressRing(
                                progress = ratio,
                                accentColor = extended.heroRingAccent,
                                trackColor = extended.heroContent.copy(alpha = 0.18f),
                                size = 76.dp,
                                strokeWidth = 7.dp,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "${todayLogs.size}",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = extended.heroContent,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = "today",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extended.heroContent.copy(alpha = 0.8f),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Notification Permission Prompt (API 33+ when needed)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                uiState.settings.notificationsEnabled &&
                !hasNotifPermission
            ) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Enable care reminders",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Text(
                                    text = "Allow notifications so interval & chain timers alert you.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                                )
                            }
                            Button(
                                onClick = {
                                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                ),
                                shape = CircleShape,
                            ) {
                                Text("Allow")
                            }
                        }
                    }
                }
            }

            // Alarm Special Permissions Prompt when active routines use Alarm alert quality
            val hasActiveAlarmRoutines = uiState.routines.any {
                it.routine.isActive && it.routine.reminderEnabled && it.routine.alertQuality == AlertQuality.ALARM
            }
            if (uiState.settings.notificationsEnabled &&
                hasNotifPermission &&
                hasActiveAlarmRoutines &&
                (!canExactAlarms || !canFullScreenIntent)
            ) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Alarm,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Grant alarm permissions",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                    Text(
                                        text = "You have Alarm-level routines. Enable exact timing and full-screen alerts so they ring on time.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                                    )
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (!canExactAlarms) {
                                    OutlinedButton(
                                        onClick = { NotificationHelper.openExactAlarmSettings(context) },
                                        shape = CircleShape,
                                    ) {
                                        Text("Exact Alarms")
                                    }
                                }
                                if (!canFullScreenIntent) {
                                    OutlinedButton(
                                        onClick = { NotificationHelper.openFullScreenIntentSettings(context) },
                                        shape = CircleShape,
                                    ) {
                                        Text("Full-Screen Alarms")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Quick Tag Filter Strip inside a light card
            if (uiState.tags.isNotEmpty()) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = extended.sectionSurface,
                        border = BorderStroke(1.dp, extended.cardBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        ) {
                            item {
                                Surface(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { onSelectTagFilter(null) }
                                        .testTag("filter_tag_all"),
                                    shape = CircleShape,
                                    color = if (uiState.selectedDashboardTagId == null) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        extended.cardSurface
                                    },
                                    contentColor = if (uiState.selectedDashboardTagId == null) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    border = if (uiState.selectedDashboardTagId != null) {
                                        BorderStroke(1.dp, extended.cardBorder)
                                    } else null,
                                ) {
                                    PillContent(height = PillHeight.Filter, horizontalPadding = 16.dp) {
                                        Text(
                                            text = "All (${uiState.routines.count { it.routine.isActive }})",
                                            style = MaterialTheme.typography.labelMedium,
                                            modifier = Modifier.alignByBaseline(),
                                        )
                                    }
                                }
                            }
                            items(uiState.tags, key = { it.id }) { tag ->
                                TagChipPill(
                                    tag = tag,
                                    selected = uiState.selectedDashboardTagId == tag.id,
                                    onClick = { onSelectTagFilter(tag.id) },
                                    modifier = Modifier.testTag("filter_tag_${tag.id}"),
                                )
                            }
                        }
                    }
                }
            }

            if (filteredRoutines.isEmpty() && !uiState.isLoading) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = extended.cardSurface,
                        border = BorderStroke(1.dp, extended.cardBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_calm_routine_art_1796783993347),
                                contentDescription = "Calm routine illustration",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(160.dp)
                                    .clip(MaterialTheme.shapes.large),
                            )
                            Text(
                                text = if (uiState.selectedDashboardTagId != null) {
                                    "No active routines in this tag"
                                } else {
                                    "Create your first routine"
                                },
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Text(
                                text = "Set flexible timers from logged events, daily loops, or dependent step chains.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(
                                onClick = onOpenRoutineEditor,
                                shape = CircleShape,
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add Routine")
                            }
                        }
                    }
                }
            }

            // Active Timers (Floated to Top inside a light section card)
            if (activeTimers.isNotEmpty()) {
                item {
                    val allExpanded = activeTimers.all { it.routine.id in expandedRoutineIds }
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = extended.sectionSurface,
                        border = BorderStroke(1.dp, extended.cardBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Active Timers (${activeTimers.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onBackground,
                                )
                                TextButton(
                                    onClick = {
                                        val ids = activeTimers.map { it.routine.id }.toSet()
                                        expandedRoutineIds = if (allExpanded) {
                                            expandedRoutineIds - ids
                                        } else {
                                            expandedRoutineIds + ids
                                        }
                                    },
                                    modifier = Modifier.testTag("toggle_expand_all_timers"),
                                ) {
                                    Text(if (allExpanded) "Collapse all" else "Expand all")
                                }
                            }

                            activeTimers.forEach { item ->
                                val isExpanded = item.routine.id in expandedRoutineIds
                                RoutineTimerCard(
                                    item = item,
                                    nowMillis = uiState.nowMillis,
                                    use24Hour = uiState.settings.use24HourFormat,
                                    showSeconds = uiState.settings.showSecondsInTimers,
                                    defaultSnoozeMinutes = uiState.settings.defaultSnoozeMinutes,
                                    expanded = isExpanded,
                                    suggestionReady = item.routine.id in suggestionReady,
                                    onToggleExpand = {
                                        expandedRoutineIds = if (isExpanded) {
                                            expandedRoutineIds - item.routine.id
                                        } else {
                                            expandedRoutineIds + item.routine.id
                                        }
                                    },
                                    onOpenDetails = { onOpenRoutineDetail(item.routine.id) },
                                    onLogNow = { onLogRoutine(item.routine.id, "", System.currentTimeMillis()) },
                                    onLogWithNote = { logDialogRoutine = item },
                                    onSnooze = { onSnoozeRoutine(item.routine.id) },
                                    onTagClick = onOpenTagDetail,
                                )
                            }
                        }
                    }
                }
            }

            // Dependent Chains & On-Demand inside a light section card
            if (chainedOrManualRoutines.isNotEmpty()) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = extended.sectionSurface,
                        border = BorderStroke(1.dp, extended.cardBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = if (activeTimers.isEmpty()) {
                                    "Routines & Tasks (${chainedOrManualRoutines.size})"
                                } else {
                                    "Dependent Chains & Ready (${chainedOrManualRoutines.size})"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                            )

                            chainedOrManualRoutines.forEach { item ->
                                val isExpanded = item.routine.id in expandedRoutineIds
                                RoutineTimerCard(
                                    item = item,
                                    nowMillis = uiState.nowMillis,
                                    use24Hour = uiState.settings.use24HourFormat,
                                    showSeconds = uiState.settings.showSecondsInTimers,
                                    defaultSnoozeMinutes = uiState.settings.defaultSnoozeMinutes,
                                    expanded = isExpanded,
                                    suggestionReady = item.routine.id in suggestionReady,
                                    onToggleExpand = {
                                        expandedRoutineIds = if (isExpanded) {
                                            expandedRoutineIds - item.routine.id
                                        } else {
                                            expandedRoutineIds + item.routine.id
                                        }
                                    },
                                    onOpenDetails = { onOpenRoutineDetail(item.routine.id) },
                                    onLogNow = { onLogRoutine(item.routine.id, "", System.currentTimeMillis()) },
                                    onLogWithNote = { logDialogRoutine = item },
                                    onSnooze = { onSnoozeRoutine(item.routine.id) },
                                    onTagClick = onOpenTagDetail,
                                )
                            }
                        }
                    }
                }
            }

            // Recent Daily Log Preview inside a light section card
            if (todayLogs.isNotEmpty()) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = extended.sectionSurface,
                        border = BorderStroke(1.dp, extended.cardBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Recent Today",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                TextButton(onClick = onOpenSummaryTab) {
                                    Text("Full Day View")
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }

                            todayLogs.take(3).forEach { log ->
                                val accent = Color(log.routineColorArgb.toULong())
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = extended.cardSurface,
                                    border = BorderStroke(1.dp, extended.cardBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(MaterialTheme.shapes.medium)
                                        .clickable {
                                            log.routineId?.let { onOpenRoutineDetail(it) }
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Surface(
                                            modifier = Modifier.size(36.dp),
                                            shape = CircleShape,
                                            color = accent.copy(alpha = 0.16f),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = RoutineIcons.resolve(log.routineIconSnapshot),
                                                    contentDescription = null,
                                                    tint = accent,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = log.routineNameSnapshot,
                                                style = MaterialTheme.typography.titleSmall,
                                            )
                                            val sub = buildString {
                                                append(TimeFormatters.formatRelativeAgo(log.loggedAtMillis, uiState.nowMillis))
                                                log.loggedByName?.takeIf { it.isNotBlank() }?.let { author ->
                                                    append(" • by $author")
                                                }
                                                if (log.note.isNotBlank()) append(" • ${log.note}")
                                            }
                                            Text(
                                                text = sub,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Text(
                                            text = TimeFormatters.formatClockTime(
                                                log.loggedAtMillis,
                                                uiState.settings.use24HourFormat,
                                            ),
                                            fontFamily = MonoFontFamily,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        IconButton(
                                            onClick = { editingLog = log },
                                            modifier = Modifier.testTag("edit_recent_log_${log.id}"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Edit,
                                                contentDescription = "Edit completed time for ${log.routineNameSnapshot}",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    logDialogRoutine?.let { item ->
        QuickLogWithNoteDialog(
            routineName = item.routine.name,
            use24Hour = uiState.settings.use24HourFormat,
            onDismiss = { logDialogRoutine = null },
            onConfirm = { note, loggedAtMillis ->
                onLogRoutine(item.routine.id, note, loggedAtMillis)
                logDialogRoutine = null
            },
        )
    }

    editingLog?.let { log ->
        val routineItem = uiState.routines.firstOrNull { it.routine.id == log.routineId }
        val routineLogs = uiState.allLogs.filter { it.routineId == log.routineId }
        EditCompletedLogDialog(
            log = log,
            routineItem = routineItem,
            allRoutineLogs = routineLogs,
            use24Hour = uiState.settings.use24HourFormat,
            onDismiss = { editingLog = null },
            onSave = { newMillis, newNote ->
                onUpdateLogEntry(log.id, newMillis, newNote)
                editingLog = null
            },
        )
    }
}
