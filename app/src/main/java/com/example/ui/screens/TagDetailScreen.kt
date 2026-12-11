package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.entity.EventLogEntity
import com.example.ui.components.EditCompletedLogDialog
import com.example.ui.components.QuickLogWithNoteDialog
import com.example.ui.components.RoutineTimerCard
import com.example.ui.theme.LocalCadenceColors
import com.example.ui.theme.MonoFontFamily
import com.example.ui.util.RoutineIcons
import com.example.ui.util.TimeFormatters
import com.example.ui.viewmodel.CadenceUiState
import com.example.ui.viewmodel.RoutineItemUi

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagDetailScreen(
    tagId: Long,
    uiState: CadenceUiState,
    onBack: () -> Unit,
    onOpenRoutineDetail: (Long) -> Unit,
    onLogRoutine: (Long, String, Long) -> Unit,
    onUpdateLogEntry: (Long, Long, String) -> Unit,
    onSnoozeRoutine: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tag = uiState.tags.firstOrNull { it.id == tagId }
    val tagStats = uiState.tagsWithStats.firstOrNull { it.tag.id == tagId }
    val taggedRoutines = remember(uiState.routines, tagId) {
        uiState.routines.filter { item -> item.tags.any { it.id == tagId } }
    }
    val taggedLogs = remember(uiState.allLogs, tagId) {
        val target = tagId.toString()
        uiState.allLogs.filter { log ->
            log.tagIdsCsv.split(",").any { it.trim() == target }
        }
    }

    var logDialogRoutine by remember { mutableStateOf<RoutineItemUi?>(null) }
    var editingLog by remember { mutableStateOf<EventLogEntity?>(null) }
    var expandedRoutineIds by remember(tagId) { mutableStateOf<Set<Long>>(emptySet()) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(tag?.name ?: "Tag Details") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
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
            if (tag == null) {
                Text("Tag not found", modifier = Modifier.padding(24.dp))
            } else {
                val tagColor = Color(tag.colorArgb.toULong())
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    item {
                        val extended = LocalCadenceColors.current
                        Surface(
                            shape = MaterialTheme.shapes.extraLarge,
                            color = extended.cardSurface,
                            border = BorderStroke(1.dp, tagColor.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                Surface(
                                    modifier = Modifier.size(56.dp),
                                    shape = CircleShape,
                                    color = tagColor,
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = RoutineIcons.resolve(tag.iconKey),
                                            contentDescription = tag.name,
                                            tint = LocalCadenceColors.current.heroContent,
                                            modifier = Modifier.size(28.dp),
                                        )
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(tag.name, style = MaterialTheme.typography.headlineSmall)
                                    Text(
                                        text = "${taggedRoutines.size} routines • ${tagStats?.todayLogCount ?: 0} logged today • ${tagStats?.totalLogCount ?: 0} all-time",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Text("Routines in #${tag.name}", style = MaterialTheme.typography.titleMedium)
                    }

                    if (taggedRoutines.isEmpty()) {
                        item {
                            Text(
                                text = "No routines are currently linked to this tag.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        items(taggedRoutines, key = { it.routine.id }) { item ->
                            val isExpanded = item.routine.id in expandedRoutineIds
                            RoutineTimerCard(
                                item = item,
                                nowMillis = uiState.nowMillis,
                                use24Hour = uiState.settings.use24HourFormat,
                                showSeconds = uiState.settings.showSecondsInTimers,
                                defaultSnoozeMinutes = uiState.settings.defaultSnoozeMinutes,
                                expanded = isExpanded,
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
                                onTagClick = {},
                            )
                        }
                    }

                    item {
                        Text("Recent Tagged Logs", style = MaterialTheme.typography.titleMedium)
                    }

                    if (taggedLogs.isEmpty()) {
                        item {
                            Text(
                                text = "No logged events with this tag yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        items(taggedLogs.take(30), key = { it.id }) { log ->
                            val extended = LocalCadenceColors.current
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = extended.cardSurface,
                                border = BorderStroke(1.dp, extended.cardBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(
                                            imageVector = RoutineIcons.resolve(log.routineIconSnapshot),
                                            contentDescription = null,
                                            tint = Color(log.routineColorArgb.toULong()),
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Column {
                                            Text(log.routineNameSnapshot, style = MaterialTheme.typography.titleSmall)
                                            if (log.note.isNotBlank()) {
                                                Text(
                                                    log.note,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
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
                                        modifier = Modifier.testTag("edit_tagged_log_${log.id}"),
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
