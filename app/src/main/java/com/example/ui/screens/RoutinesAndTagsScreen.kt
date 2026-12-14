package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.example.data.local.entity.TagEntity
import com.example.ui.components.ActiveProfileChip
import com.example.ui.components.TagChipPill
import com.example.ui.components.TagEditorDialog
import com.example.ui.components.UrgencyPill
import com.example.ui.components.describeRuleSummary
import com.example.ui.theme.LocalCadenceMotion
import com.example.ui.theme.LocalCadenceColors
import com.example.ui.util.RoutineIcons
import com.example.ui.util.TimeFormatters
import com.example.ui.viewmodel.CadenceUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoutinesAndTagsScreen(
    uiState: CadenceUiState,
    onOpenProfileManager: () -> Unit,
    onOpenRoutineDetail: (Long) -> Unit,
    onOpenRoutineEditor: (Long?) -> Unit,
    onToggleRoutineActive: (Long, Boolean) -> Unit,
    onOpenTagDetail: (Long) -> Unit,
    onSaveTag: (tagId: Long?, name: String, colorArgb: Long, iconKey: String) -> Unit,
    onDeleteTag: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedSegment by remember { mutableIntStateOf(0) } // 0 = Routines, 1 = Tags
    var searchQuery by remember { mutableStateOf("") }
    var editingTag by remember { mutableStateOf<TagEntity?>(null) }
    var showCreateTagDialog by remember { mutableStateOf(false) }
    var tagPendingDelete by remember { mutableStateOf<TagEntity?>(null) }
    var expandedRoutineIds by remember { mutableStateOf<Set<Long>>(emptySet()) }

    val filteredRoutines = remember(uiState.routines, searchQuery) {
        if (searchQuery.isBlank()) uiState.routines
        else uiState.routines.filter { item ->
            item.routine.name.contains(searchQuery, ignoreCase = true) ||
                item.tags.any { it.name.contains(searchQuery, ignoreCase = true) }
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
                val otherDue = uiState.profiles
                    .filter { it.profile.id != uiState.activeProfile?.id }
                    .sumOf { it.dueCount }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Organize",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = if (selectedSegment == 0) "Routines & Rules" else "Tags & Groups",
                                style = MaterialTheme.typography.headlineLarge,
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                if (selectedSegment == 0) onOpenRoutineEditor(null)
                                else showCreateTagDialog = true
                            },
                            shape = CircleShape,
                            modifier = Modifier.testTag("routines_primary_add_button"),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (selectedSegment == 0) "Routine" else "Tag")
                        }
                    }
                    ActiveProfileChip(
                        activeProfile = uiState.activeProfile,
                        otherProfilesDueCount = otherDue,
                        onClick = onOpenProfileManager,
                    )
                }
            }

            item {
                val extended = LocalCadenceColors.current
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = extended.sectionSurface,
                    border = BorderStroke(1.dp, extended.cardBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            SegmentedButton(
                                selected = selectedSegment == 0,
                                onClick = { selectedSegment = 0 },
                                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                                modifier = Modifier.testTag("segment_routines"),
                            ) {
                                Text("Routines (${uiState.routines.size})")
                            }
                            SegmentedButton(
                                selected = selectedSegment == 1,
                                onClick = { selectedSegment = 1 },
                                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                                modifier = Modifier.testTag("segment_tags"),
                            ) {
                                Text("Tags (${uiState.tags.size})")
                            }
                        }

                        if (selectedSegment == 0) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Search routines or tags") },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                singleLine = true,
                                shape = CircleShape,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            if (selectedSegment == 0) {
                if (filteredRoutines.isEmpty()) {
                    item {
                        val extended = LocalCadenceColors.current
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = extended.cardSurface,
                            border = BorderStroke(1.dp, extended.cardBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "No matching routines",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = "Create a routine with custom intervals, daily loops, or dependency triggers.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    items(filteredRoutines, key = { it.routine.id }) { item ->
                        val routine = item.routine
                        val accent = Color(routine.colorArgb.toULong())
                        val isExpanded = routine.id in expandedRoutineIds
                        val extended = LocalCadenceColors.current
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = extended.cardSurface,
                            border = BorderStroke(1.dp, extended.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateContentSize(animationSpec = LocalCadenceMotion.current.medium())
                                .clip(MaterialTheme.shapes.large)
                                .clickable {
                                    expandedRoutineIds = if (isExpanded) {
                                        expandedRoutineIds - routine.id
                                    } else {
                                        expandedRoutineIds + routine.id
                                    }
                                }
                                .testTag("manage_routine_card_${routine.id}"),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Surface(
                                        modifier = Modifier.size(44.dp),
                                        shape = CircleShape,
                                        color = accent.copy(alpha = 0.16f),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = RoutineIcons.resolve(routine.iconKey),
                                                contentDescription = null,
                                                tint = accent,
                                            )
                                        }
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = routine.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = if (item.isActiveTimer && item.effectiveDueMillis != null) {
                                                "Active timer • ${TimeFormatters.formatCountdown(item.effectiveDueMillis, uiState.nowMillis, uiState.settings.showSecondsInTimers)}"
                                            } else {
                                                describeRuleSummary(item, uiState.settings.use24HourFormat)
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (item.isActiveTimer) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    Switch(
                                        checked = routine.isActive,
                                        onCheckedChange = { onToggleRoutineActive(routine.id, it) },
                                        modifier = Modifier.testTag("toggle_routine_${routine.id}"),
                                    )

                                    IconButton(
                                        onClick = {
                                            expandedRoutineIds = if (isExpanded) {
                                                expandedRoutineIds - routine.id
                                            } else {
                                                expandedRoutineIds + routine.id
                                            }
                                        },
                                    ) {
                                        Icon(
                                            imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = if (isExpanded) "Collapse" else "Expand",
                                        )
                                    }
                                }

                                AnimatedVisibility(
                visible = isExpanded,
                enter = LocalCadenceMotion.current.expandIn(),
                exit = LocalCadenceMotion.current.collapseOut(),
            ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(
                                            text = describeRuleSummary(item, uiState.settings.use24HourFormat),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            UrgencyPill(urgency = item.urgency, ruleType = routine.ruleType)
                                            item.tags.forEach { tag ->
                                                TagChipPill(
                                                    tag = tag,
                                                    onClick = { onOpenTagDetail(tag.id) },
                                                )
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.End,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            TextButton(
                                                onClick = { onOpenRoutineEditor(routine.id) },
                                                modifier = Modifier.testTag("edit_routine_${routine.id}"),
                                            ) {
                                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Edit Rule")
                                            }
                                            Spacer(modifier = Modifier.width(6.dp))
                                            FilledTonalButton(
                                                onClick = { onOpenRoutineDetail(routine.id) },
                                                shape = CircleShape,
                                            ) {
                                                Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Details")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Tags & Groups tab
                if (uiState.tagsWithStats.isEmpty()) {
                    item {
                        val extended = LocalCadenceColors.current
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = extended.cardSurface,
                            border = BorderStroke(1.dp, extended.cardBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text("No tags yet", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "Tags help organize care routines and filter daily summaries.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Button(onClick = { showCreateTagDialog = true }, shape = CircleShape) {
                                    Text("Create Tag")
                                }
                            }
                        }
                    }
                } else {
                    items(uiState.tagsWithStats, key = { it.tag.id }) { tagStats ->
                        val tag = tagStats.tag
                        val tagColor = Color(tag.colorArgb.toULong())
                        val extended = LocalCadenceColors.current
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = extended.cardSurface,
                            border = BorderStroke(1.dp, extended.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.large)
                                .clickable { onOpenTagDetail(tag.id) }
                                .testTag("tag_card_${tag.id}"),
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Surface(
                                    modifier = Modifier.size(48.dp),
                                    shape = CircleShape,
                                    color = tagColor.copy(alpha = 0.18f),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = RoutineIcons.resolve(tag.iconKey),
                                            contentDescription = tag.name,
                                            tint = tagColor,
                                        )
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(tagColor),
                                        )
                                        Text(
                                            text = tag.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    Text(
                                        text = "${tagStats.routineCount} routine${if (tagStats.routineCount == 1) "" else "s"} • ${tagStats.todayLogCount} today • ${tagStats.activeTimerCount} active timer${if (tagStats.activeTimerCount == 1) "" else "s"}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    tagStats.lastLoggedAtMillis?.let { last ->
                                        Text(
                                            text = "Last logged ${TimeFormatters.formatRelativeAgo(last, uiState.nowMillis)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }

                                IconButton(onClick = { editingTag = tag }) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Edit ${tag.name}")
                                }
                                IconButton(onClick = { tagPendingDelete = tag }) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete ${tag.name}",
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateTagDialog) {
        TagEditorDialog(
            onDismiss = { showCreateTagDialog = false },
            onSave = { name, colorArgb, iconKey ->
                onSaveTag(null, name, colorArgb, iconKey)
                showCreateTagDialog = false
            },
        )
    }

    editingTag?.let { tag ->
        TagEditorDialog(
            initialTag = tag,
            onDismiss = { editingTag = null },
            onSave = { name, colorArgb, iconKey ->
                onSaveTag(tag.id, name, colorArgb, iconKey)
                editingTag = null
            },
        )
    }

    tagPendingDelete?.let { tag ->
        AlertDialog(
            onDismissRequest = { tagPendingDelete = null },
            title = { Text("Delete tag \"${tag.name}\"?") },
            text = { Text("Routines using this tag won't be deleted, only unlinked from it.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteTag(tag.id)
                        tagPendingDelete = null
                    },
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { tagPendingDelete = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}
