package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.NotificationsPaused
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.engine.setTimesSchedule
import com.example.domain.engine.ScheduleSuggestions
import com.example.domain.engine.TimingStatus
import com.example.domain.engine.TimeSuggestion
import com.example.ui.components.RoutineStatsCard
import com.example.ui.components.ScheduleSuggestionCard
import com.example.ui.components.SuggestedTimingStatusCard
import com.example.ui.components.SetTimesPanel
import com.example.R
import com.example.data.local.entity.AlertQuality
import com.example.data.local.entity.EventLogEntity
import com.example.ui.components.CadenceArcProgressRing
import com.example.ui.components.EditCompletedLogDialog
import com.example.ui.components.QuickLogWithNoteDialog
import com.example.ui.components.TagChipPill
import com.example.ui.components.UrgencyPill
import com.example.ui.components.describeRuleSummary
import com.example.ui.theme.LocalCadenceColors
import com.example.ui.theme.MonoFontFamily
import com.example.ui.util.RoutineIcons
import com.example.ui.util.TimeFormatters
import com.example.ui.viewmodel.CadenceUiState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RoutineDetailScreen(
    routineId: Long,
    uiState: CadenceUiState,
    onBack: () -> Unit,
    onEditRoutine: (Long) -> Unit,
    onOpenRoutineDetail: (Long) -> Unit,
    onOpenTagDetail: (Long) -> Unit,
    onLogRoutine: (Long, String, Long) -> Unit,
    onUpdateLogEntry: (Long, Long, String) -> Unit,
    onSnoozeRoutine: (Long) -> Unit,
    onToggleActive: (Long, Boolean) -> Unit,
    onDeleteRoutine: (Long) -> Unit,
    onResetSetTimesTally: (Long) -> Unit = {},
    onApplySuggestion: (Long, TimeSuggestion) -> Unit = { _, _ -> },
    onDismissSuggestion: (String) -> Unit = {},
    onShowSuggestionsAgain: (List<String>) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val item = uiState.routines.firstOrNull { it.routine.id == routineId }
    val routineLogs = remember(uiState.allLogs, routineId) {
        uiState.allLogs.filter { it.routineId == routineId }
    }
    val parentId = item?.routine?.dependsOnRoutineId
    val parentLogs = remember(uiState.allLogs, parentId) {
        if (parentId == null) emptyList() else uiState.allLogs.filter { it.routineId == parentId }
    }
    val parentName = uiState.routines.firstOrNull { it.routine.id == parentId }?.routine?.name

    // Suggestions show to the profile's owner only (docs/insights.md). Worked out once a minute.
    val minute = uiState.nowMillis / 60_000L
    val profile = uiState.activeProfile
    val isShared = (profile?.memberUidsList()?.size ?: 0) > 1
    val isOwner = !isShared || (profile?.ownerUid != null && profile.ownerUid == uiState.currentUserUid)
    val suggestionRoutine = item?.routine
    val timing = remember(suggestionRoutine, routineLogs, parentLogs, uiState.settings.dismissedSuggestions, uiState.settings.scheduleEditedAt, isOwner, minute) {
        suggestionRoutine?.let { r ->
            ScheduleSuggestions.timingStatus(
                routine = r,
                logMillis = routineLogs.map { it.loggedAtMillis },
                nowMillis = minute * 60_000L,
                isOwner = isOwner,
                parentLogMillis = parentLogs.map { it.loggedAtMillis },
                dismissed = uiState.settings.dismissedSuggestions,
                scheduleEditedAtMillis = uiState.settings.scheduleEditedAt[r.syncUuid],
            )
        }
    }
    val suggestions = (timing as? TimingStatus.Suggestions)?.suggestions.orEmpty()
    var showNoteDialog by remember { mutableStateOf(false) }
    var editingLog by remember { mutableStateOf<EventLogEntity?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(item?.routine?.name ?: "Routine Details") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                actions = {
                    if (item != null) {
                        IconButton(
                            onClick = { onEditRoutine(routineId) },
                            modifier = Modifier.testTag("detail_edit_routine"),
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Edit routine")
                        }
                        IconButton(
                            onClick = { showDeleteConfirm = true },
                            modifier = Modifier.testTag("detail_delete_routine"),
                        ) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete routine",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (item == null) {
                Text("Routine not found", modifier = Modifier.padding(24.dp))
            } else {
                val routine = item.routine
                val accent = Color(routine.colorArgb.toULong())
                val intervals = routineLogs.mapNotNull { it.elapsedSincePreviousMillis }
                val avgGapMins = if (intervals.isNotEmpty()) (intervals.average() / 60_000.0).toInt() else null
                val minGapMins = intervals.minOrNull()?.let { (it / 60_000L).toInt() }
                val maxGapMins = intervals.maxOrNull()?.let { (it / 60_000L).toInt() }

                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // Hero Timer Arc & Quick Actions
                    item {
                        val extended = LocalCadenceColors.current
                        Surface(
                            shape = MaterialTheme.shapes.extraLarge,
                            color = extended.cardSurface,
                            border = BorderStroke(1.dp, extended.cardBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    UrgencyPill(urgency = item.urgency, ruleType = routine.ruleType)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = if (routine.isActive) "Active" else "Paused",
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                        Switch(
                                            checked = routine.isActive,
                                            onCheckedChange = { onToggleActive(routine.id, it) },
                                        )
                                    }
                                }

                                CadenceArcProgressRing(
                                    progress = if (item.effectiveDueMillis != null) item.progressFraction else 0f,
                                    accentColor = accent,
                                    size = 148.dp,
                                    strokeWidth = 10.dp,
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            imageVector = RoutineIcons.resolve(routine.iconKey),
                                            contentDescription = null,
                                            tint = accent,
                                            modifier = Modifier.size(30.dp),
                                        )
                                        if (item.effectiveDueMillis != null) {
                                            Text(
                                                text = TimeFormatters.formatCompactMonoTimer(
                                                    item.effectiveDueMillis,
                                                    uiState.nowMillis,
                                                    uiState.settings.showSecondsInTimers,
                                                ),
                                                fontFamily = MonoFontFamily,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 18.sp,
                                            )
                                        }
                                    }
                                }

                                Text(
                                    text = describeRuleSummary(item, uiState.settings.use24HourFormat),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )

                                if (routine.lastLoggedAtMillis != null) {
                                    Text(
                                        text = "Last logged ${TimeFormatters.formatRelativeAgo(routine.lastLoggedAtMillis, uiState.nowMillis)} (${TimeFormatters.formatClockTime(routine.lastLoggedAtMillis, uiState.settings.use24HourFormat)})",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(
                                        onClick = { onLogRoutine(routine.id, "", System.currentTimeMillis()) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = accent,
                                            contentColor = LocalCadenceColors.current.heroContent,
                                        ),
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("detail_log_now"),
                                    ) {
                                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Log Now")
                                    }
                                    FilledTonalButton(
                                        onClick = { showNoteDialog = true },
                                        shape = CircleShape,
                                    ) {
                                        Icon(Icons.Rounded.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Note/Time")
                                    }
                                    if (item.effectiveDueMillis != null) {
                                        FilledTonalButton(
                                            onClick = { onSnoozeRoutine(routine.id) },
                                            shape = CircleShape,
                                        ) {
                                            Icon(Icons.Rounded.Snooze, contentDescription = null, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (timing != null && timing !is TimingStatus.Suggestions && timing != TimingStatus.NoSchedule) {
                        item(key = "suggested_timing") {
                            SuggestedTimingStatusCard(status = timing, onShowAgain = onShowSuggestionsAgain)
                        }
                    }

                    items(suggestions, key = { it.key }) { suggestion ->
                        ScheduleSuggestionCard(
                            suggestion = suggestion,
                            parentName = parentName,
                            use24Hour = uiState.settings.use24HourFormat,
                            onApply = { onApplySuggestion(routine.id, suggestion) },
                            onDismiss = { onDismissSuggestion(suggestion.key) },
                        )
                    }

                    item {
                        RoutineStatsCard(
                            routine = routine,
                            logs = routineLogs,
                            parentLogs = parentLogs,
                            shared = (uiState.activeProfile?.memberUidsList()?.size ?: 0) > 1,
                            nowMillis = uiState.nowMillis,
                            use24Hour = uiState.settings.use24HourFormat,
                        )
                    }

                    // At Set Times: today's slots and the missed tally
                    val setTimesSchedule = routine.setTimesSchedule()
                    val setTimesStatus = item.setTimesStatus
                    if (setTimesSchedule != null && setTimesStatus != null) {
                        item {
                            val extended = LocalCadenceColors.current
                            Surface(
                                shape = MaterialTheme.shapes.large,
                                color = extended.cardSurface,
                                border = BorderStroke(1.dp, extended.cardBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    SetTimesPanel(
                                        schedule = setTimesSchedule,
                                        status = setTimesStatus,
                                        nowMillis = uiState.nowMillis,
                                        use24Hour = uiState.settings.use24HourFormat,
                                        onResetTally = { onResetSetTimesTally(routine.id) },
                                    )
                                }
                            }
                        }
                    }

                    // Tags & Notes
                    if (item.tags.isNotEmpty() || routine.notes.isNotBlank()) {
                        item {
                            val extended = LocalCadenceColors.current
                            Surface(
                                shape = MaterialTheme.shapes.large,
                                color = extended.cardSurface,
                                border = BorderStroke(1.dp, extended.cardBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    if (routine.notes.isNotBlank()) {
                                        Text("Care Notes", style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = routine.notes,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (item.tags.isNotEmpty()) {
                                        Text("Tags", style = MaterialTheme.typography.titleSmall)
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            item.tags.forEach { tag ->
                                                TagChipPill(tag = tag, onClick = { onOpenTagDetail(tag.id) })
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Dependencies & Reminder Config
                    item {
                        val extended = LocalCadenceColors.current
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = extended.cardSurface,
                            border = BorderStroke(1.dp, extended.cardBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text("Rules & Dependencies", style = MaterialTheme.typography.titleSmall)
                                item.dependsOnRoutine?.let { parent ->
                                    Surface(
                                        shape = MaterialTheme.shapes.medium,
                                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(MaterialTheme.shapes.medium)
                                            .clickable { onOpenRoutineDetail(parent.id) },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Icon(Icons.Rounded.AccountTree, contentDescription = null)
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("Prerequisite Activity", style = MaterialTheme.typography.labelSmall)
                                                Text(parent.name, style = MaterialTheme.typography.titleSmall)
                                            }
                                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null)
                                        }
                                    }
                                }
                                item.downstreamRoutines.forEach { child ->
                                    Surface(
                                        shape = MaterialTheme.shapes.medium,
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(MaterialTheme.shapes.medium)
                                            .clickable { onOpenRoutineDetail(child.id) },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null)
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text("Starts when this is logged", style = MaterialTheme.typography.labelSmall)
                                                Text(child.name, style = MaterialTheme.typography.titleSmall)
                                            }
                                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null)
                                        }
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    val alertIcon = when {
                                        !routine.reminderEnabled -> Icons.Rounded.NotificationsOff
                                        routine.alertQuality == AlertQuality.SILENT_NOTIFICATION -> Icons.Rounded.NotificationsPaused
                                        routine.alertQuality == AlertQuality.ALARM -> Icons.Rounded.Alarm
                                        else -> Icons.Rounded.NotificationsActive
                                    }
                                    val alertQualityName = when (routine.alertQuality) {
                                        AlertQuality.SILENT_NOTIFICATION -> "Silent"
                                        AlertQuality.STANDARD_NOTIFICATION -> "Standard"
                                        AlertQuality.ALARM -> "Alarm"
                                    }
                                    Icon(
                                        imageVector = alertIcon,
                                        contentDescription = null,
                                        tint = if (routine.alertQuality == AlertQuality.ALARM && routine.reminderEnabled) {
                                            MaterialTheme.colorScheme.secondary
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        },
                                    )
                                    Column {
                                        Text(
                                            text = if (routine.reminderEnabled) {
                                                val timing = if (routine.reminderOffsetMinutes > 0) {
                                                    "${routine.reminderOffsetMinutes}m before due"
                                                } else {
                                                    "at due time"
                                                }
                                                "$alertQualityName • $timing"
                                            } else {
                                                "Alerts muted for this routine"
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                        if (routine.customReminderText.isNotBlank()) {
                                            Text(
                                                text = "\"${routine.customReminderText}\"",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Interval Analytics
                    item {
                        val extended = LocalCadenceColors.current
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = extended.cardSurface,
                            border = BorderStroke(1.dp, extended.cardBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                StatMiniColumn("Today", "${item.todayCount}x")
                                StatMiniColumn("Total", "${routineLogs.size}x")
                                StatMiniColumn(
                                    "Avg Gap",
                                    avgGapMins?.let { TimeFormatters.formatDurationMinutes(it) } ?: "—",
                                )
                                StatMiniColumn(
                                    "Min / Max",
                                    if (minGapMins != null && maxGapMins != null) {
                                        "${TimeFormatters.formatDurationMinutes(minGapMins)} / ${TimeFormatters.formatDurationMinutes(maxGapMins)}"
                                    } else "—",
                                )
                            }
                        }
                    }

                    item {
                        Text("History (${routineLogs.size})", style = MaterialTheme.typography.titleMedium)
                    }

                    if (routineLogs.isEmpty()) {
                        item {
                            Text(
                                text = "No events logged for this routine yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        items(routineLogs, key = { it.id }) { log ->
                            val extended = LocalCadenceColors.current
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = extended.cardSurface,
                                border = BorderStroke(1.dp, extended.cardBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MaterialTheme.shapes.medium)
                                    .clickable { editingLog = log }
                                    .testTag("history_log_${log.id}"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = TimeFormatters.formatClockTime(
                                                log.loggedAtMillis,
                                                uiState.settings.use24HourFormat,
                                            ),
                                            fontFamily = MonoFontFamily,
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                        val detailSub = buildString {
                                            log.loggedByName?.takeIf { it.isNotBlank() }?.let { author ->
                                                append("by $author")
                                            }
                                            if (log.note.isNotBlank()) {
                                                if (isNotEmpty()) append(" • ")
                                                append(log.note)
                                            }
                                        }
                                        if (detailSub.isNotBlank()) {
                                            Text(
                                                text = detailSub,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        log.elapsedSincePreviousMillis?.let { gap ->
                                            Text(
                                                text = "+${TimeFormatters.formatElapsedMillis(gap)}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                        IconButton(
                                            onClick = { editingLog = log },
                                            modifier = Modifier.testTag("edit_history_log_${log.id}"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Edit,
                                                contentDescription = "Edit completed time",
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

    if (showNoteDialog && item != null) {
        QuickLogWithNoteDialog(
            routineName = item.routine.name,
            use24Hour = uiState.settings.use24HourFormat,
            onDismiss = { showNoteDialog = false },
            onConfirm = { note, loggedAtMillis ->
                onLogRoutine(item.routine.id, note, loggedAtMillis)
                showNoteDialog = false
            },
        )
    }

    editingLog?.let { log ->
        EditCompletedLogDialog(
            log = log,
            routineItem = item,
            allRoutineLogs = routineLogs,
            use24Hour = uiState.settings.use24HourFormat,
            onDismiss = { editingLog = null },
            onSave = { newMillis, newNote ->
                onUpdateLogEntry(log.id, newMillis, newNote)
                editingLog = null
            },
        )
    }

    if (showDeleteConfirm && item != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete \"${item.routine.name}\"?") },
            text = { Text("Past daily summary logs will remain intact, but timers and reminders for this routine will stop.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteRoutine(item.routine.id)
                        onBack()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun StatMiniColumn(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
