package com.example.ui.screens

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.entity.EventLogEntity
import com.example.ui.components.ActiveProfileChip
import com.example.ui.components.CollapsibleTimelineEventCard
import com.example.ui.components.DayHourRow
import com.example.ui.components.DayRibbonPill
import com.example.ui.components.EditCompletedLogDialog
import com.example.ui.components.TagChipPill
import com.example.ui.theme.LocalCadenceMotion
import com.example.ui.theme.LocalCadenceColors
import com.example.ui.util.RoutineIcons
import com.example.ui.util.TimeFormatters
import com.example.ui.viewmodel.CadenceUiState
import kotlinx.coroutines.launch
import kotlin.math.min

private enum class DailyViewMode {
    DAY_TIMELINE,
    CHRONO_FEED,
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DailySummaryScreen(
    uiState: CadenceUiState,
    onOpenProfileManager: () -> Unit,
    onChangeDayOffset: (Int) -> Unit,
    onOpenRoutineDetail: (Long) -> Unit,
    onOpenTagDetail: (Long) -> Unit,
    onUpdateLogEntry: (Long, Long, String) -> Unit,
    onDeleteLog: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tagsById = remember(uiState.tags) { uiState.tags.associateBy { it.id } }
    val dayLabel = TimeFormatters.formatDayLabel(uiState.selectedDayOffset)

    var viewMode by remember { mutableStateOf(DailyViewMode.DAY_TIMELINE) }
    var insightsExpanded by remember { mutableStateOf(false) }
    var showAllHours by remember { mutableStateOf(true) }
    var expandedLogIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var editingLog by remember { mutableStateOf<EventLogEntity?>(null) }

    val (currentHour, _) = remember(uiState.nowMillis) {
        TimeFormatters.hourAndMinute(uiState.nowMillis)
    }

    // Count events per local calendar day for the scrollable day ribbon
    val eventCountsByDateKey = remember(uiState.allLogs) {
        uiState.allLogs.groupingBy { TimeFormatters.localDateKey(it.loggedAtMillis) }.eachCount()
    }
    val ribbonMinOffset = min(-13, uiState.selectedDayOffset - 3)
    val ribbonOffsets = remember(ribbonMinOffset) { (ribbonMinOffset..0).toList() }
    val dayRibbonState = rememberLazyListState(initialFirstVisibleItemIndex = (ribbonOffsets.size - 1).coerceAtLeast(0))
    val timelineListState = rememberLazyListState()

    LaunchedEffect(uiState.selectedDayOffset, ribbonOffsets) {
        val idx = ribbonOffsets.indexOf(uiState.selectedDayOffset)
        if (idx >= 0) {
            dayRibbonState.animateScrollToItem(idx)
        }
    }

    val logsByHour = remember(uiState.dayLogs) {
        uiState.dayLogs
            .sortedBy { it.loggedAtMillis }
            .groupBy { TimeFormatters.hourAndMinute(it.loggedAtMillis).first }
    }

    val isToday = uiState.selectedDayOffset == 0
    val displayedHours = remember(logsByHour, showAllHours, isToday, currentHour) {
        if (showAllHours) {
            (0..23).toList()
        } else {
            (0..23).filter { hour ->
                logsByHour[hour].orEmpty().isNotEmpty() || (isToday && hour == currentHour)
            }
        }
    }

    fun jumpToHour(targetHour: Int) {
        viewMode = DailyViewMode.DAY_TIMELINE
        showAllHours = true
        scope.launch {
            val targetItemIndex = 2 + targetHour.coerceIn(0, 23)
            timelineListState.animateScrollToItem(targetItemIndex)
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize(),
        ) {
            // Pinned Header + Scrollable Day Strip
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val otherDue = uiState.profiles
                    .filter { it.profile.id != uiState.activeProfile?.id }
                    .sumOf { it.dueCount }
                // Title row: the date gets the full width (minus Share), so it never wraps
                // letter by letter beside the profile and Today controls.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Daily View",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = dayLabel,
                            style = MaterialTheme.typography.headlineLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FilledTonalIconButton(
                        onClick = {
                            val summaryText = TimeFormatters.buildShareSummaryText(
                                dayLabel = dayLabel,
                                logs = uiState.dayLogs,
                                tagsById = tagsById,
                                use24Hour = uiState.settings.use24HourFormat,
                            )
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "Cadence Summary — $dayLabel")
                                putExtra(Intent.EXTRA_TEXT, summaryText)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "Share Daily Summary"))
                        },
                        modifier = Modifier.testTag("share_summary_button"),
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = "Share daily summary")
                    }
                }

                // Controls row: profile switcher, plus Today when viewing another day.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ActiveProfileChip(
                        activeProfile = uiState.activeProfile,
                        otherProfilesDueCount = otherDue,
                        onClick = onOpenProfileManager,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (!isToday) {
                        AssistChip(
                            onClick = { onChangeDayOffset(0) },
                            label = { Text("Today", maxLines = 1, softWrap = false) },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.Today,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            modifier = Modifier.testTag("jump_today_chip"),
                        )
                    }
                }
            }

            // Scrollable Multi-Day Ribbon inside a light card
            Surface(
                shape = MaterialTheme.shapes.large,
                color = LocalCadenceColors.current.sectionSurface,
                border = BorderStroke(1.dp, LocalCadenceColors.current.cardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(
                        onClick = { onChangeDayOffset(uiState.selectedDayOffset - 1) },
                        modifier = Modifier.testTag("prev_day_button"),
                    ) {
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous day")
                    }

                    LazyRow(
                        state = dayRibbonState,
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(ribbonOffsets, key = { it }) { offset ->
                            val (dayStart, _) = remember(offset) { TimeFormatters.dayRangeMillis(offset) }
                            val dateKey = remember(dayStart) { TimeFormatters.localDateKey(dayStart) }
                            val count = eventCountsByDateKey[dateKey] ?: 0
                            DayRibbonPill(
                                dayOffset = offset,
                                eventCount = count,
                                selected = offset == uiState.selectedDayOffset,
                                onClick = { onChangeDayOffset(offset) },
                            )
                        }
                    }

                    IconButton(
                        onClick = { onChangeDayOffset(uiState.selectedDayOffset + 1) },
                        enabled = uiState.selectedDayOffset < 0,
                        modifier = Modifier.testTag("next_day_button"),
                    ) {
                        Icon(Icons.Rounded.ChevronRight, contentDescription = "Next day")
                    }
                }
            }

            // Main Scrollable Day Canvas
            LazyColumn(
                state = timelineListState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Item 0: Collapsible Day Insights & Routine Averages Card
                item(key = "day_insights_card") {
                    CollapsibleDayInsightsCard(
                        uiState = uiState,
                        expanded = insightsExpanded,
                        onToggleExpand = { insightsExpanded = !insightsExpanded },
                        onOpenRoutineDetail = onOpenRoutineDetail,
                        onOpenTagDetail = onOpenTagDetail,
                    )
                }

                // Item 1: View Mode & Daypart Scroller Controls inside a light card
                item(key = "view_mode_and_jumps") {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = LocalCadenceColors.current.sectionSurface,
                        border = BorderStroke(1.dp, LocalCadenceColors.current.cardBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                        SingleChoiceSegmentedButtonRow(
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            SegmentedButton(
                                selected = viewMode == DailyViewMode.DAY_TIMELINE,
                                onClick = { viewMode = DailyViewMode.DAY_TIMELINE },
                                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                                icon = {
                                    SegmentedButtonDefaults.Icon(active = viewMode == DailyViewMode.DAY_TIMELINE) {
                                        Icon(
                                            Icons.Rounded.Schedule,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                },
                                modifier = Modifier.testTag("mode_day_timeline"),
                            ) {
                                Text("24h Day")
                            }
                            SegmentedButton(
                                selected = viewMode == DailyViewMode.CHRONO_FEED,
                                onClick = { viewMode = DailyViewMode.CHRONO_FEED },
                                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                                icon = {
                                    SegmentedButtonDefaults.Icon(active = viewMode == DailyViewMode.CHRONO_FEED) {
                                        Icon(
                                            Icons.Rounded.ViewAgenda,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                },
                                modifier = Modifier.testTag("mode_event_feed"),
                            ) {
                                Text("Event Feed")
                            }
                        }

                        if (viewMode == DailyViewMode.DAY_TIMELINE) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (isToday) {
                                    item {
                                        FilterChip(
                                            selected = true,
                                            onClick = { jumpToHour((currentHour - 1).coerceAtLeast(0)) },
                                            label = { Text("Now") },
                                            modifier = Modifier.testTag("jump_now_chip"),
                                        )
                                    }
                                }
                                item {
                                    AssistChip(
                                        onClick = { jumpToHour(6) },
                                        label = { Text("Morning") },
                                        modifier = Modifier.testTag("jump_morning_chip"),
                                    )
                                }
                                item {
                                    AssistChip(
                                        onClick = { jumpToHour(12) },
                                        label = { Text("Midday") },
                                        modifier = Modifier.testTag("jump_midday_chip"),
                                    )
                                }
                                item {
                                    AssistChip(
                                        onClick = { jumpToHour(18) },
                                        label = { Text("Evening") },
                                        modifier = Modifier.testTag("jump_evening_chip"),
                                    )
                                }
                                item {
                                    AssistChip(
                                        onClick = { jumpToHour(21) },
                                        label = { Text("Night") },
                                        modifier = Modifier.testTag("jump_night_chip"),
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = !showAllHours,
                                        onClick = { showAllHours = !showAllHours },
                                        label = {
                                            Text(if (showAllHours) "Hide quiet hours" else "Show all 24h")
                                        },
                                        modifier = Modifier.testTag("toggle_quiet_hours_chip"),
                                    )
                                }
                            }
                        }
                        }
                    }
                }

                if (viewMode == DailyViewMode.DAY_TIMELINE) {
                    if (displayedHours.isEmpty()) {
                        item(key = "empty_active_hours") {
                            EmptyDayCard(dayLabel = dayLabel)
                        }
                    } else {
                        items(displayedHours, key = { hour -> "hour_$hour" }) { hour ->
                            DayHourRow(
                                hourOfDay = hour,
                                logsInHour = logsByHour[hour].orEmpty(),
                                tagsById = tagsById,
                                isToday = isToday,
                                currentHour = currentHour,
                                nowMillis = uiState.nowMillis,
                                use24Hour = uiState.settings.use24HourFormat,
                                expandedLogIds = expandedLogIds,
                                onToggleLogExpand = { logId ->
                                    expandedLogIds = if (logId in expandedLogIds) {
                                        expandedLogIds - logId
                                    } else {
                                        expandedLogIds + logId
                                    }
                                },
                                onOpenRoutineDetail = onOpenRoutineDetail,
                                onOpenTagDetail = onOpenTagDetail,
                                onEditNote = { log -> editingLog = log },
                                onDeleteLog = onDeleteLog,
                            )
                        }
                    }
                } else {
                    if (uiState.dayLogs.isEmpty()) {
                        item(key = "empty_feed") {
                            EmptyDayCard(dayLabel = dayLabel)
                        }
                    } else {
                        items(uiState.dayLogs, key = { "feed_${it.id}" }) { log ->
                            val isExpanded = log.id in expandedLogIds
                            CollapsibleTimelineEventCard(
                                log = log,
                                tagsById = tagsById,
                                use24Hour = uiState.settings.use24HourFormat,
                                expanded = isExpanded,
                                onToggleExpand = {
                                    expandedLogIds = if (isExpanded) {
                                        expandedLogIds - log.id
                                    } else {
                                        expandedLogIds + log.id
                                    }
                                },
                                onOpenRoutineDetail = onOpenRoutineDetail,
                                onOpenTagDetail = onOpenTagDetail,
                                onEditNote = { editingLog = log },
                                onDeleteLog = { onDeleteLog(log.id) },
                            )
                        }
                    }
                }
            }
        }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CollapsibleDayInsightsCard(
    uiState: CadenceUiState,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onOpenRoutineDetail: (Long) -> Unit,
    onOpenTagDetail: (Long) -> Unit,
) {
    val extended = LocalCadenceColors.current
    Surface(
        shape = MaterialTheme.shapes.large,
        color = extended.cardSurface,
        border = BorderStroke(1.dp, extended.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .animateContentSize(
                animationSpec = LocalCadenceMotion.current.medium(),
            )
            .clickable(onClick = onToggleExpand)
            .testTag("toggle_day_insights"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "${uiState.dayLogs.size} events • ${uiState.dayRoutineSummary.size} routines",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (expanded) {
                            "Routine averages & tag breakdown"
                        } else {
                            "Tap for breakdown, routine averages & tags"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onToggleExpand) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse summary" else "Expand summary",
                    )
                }
            }

            if (uiState.dayRoutineSummary.isNotEmpty()) {
                val total = uiState.dayRoutineSummary.sumOf { it.count }.coerceAtLeast(1)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(CircleShape),
                ) {
                    var xOffset = 0f
                    uiState.dayRoutineSummary.forEach { row ->
                        val sliceWidth = (row.count.toFloat() / total.toFloat()) * size.width
                        drawRoundRect(
                            color = Color(row.colorArgb.toULong()),
                            topLeft = Offset(xOffset, 0f),
                            size = Size(sliceWidth.coerceAtLeast(4f), size.height),
                            cornerRadius = CornerRadius(4f, 4f),
                        )
                        xOffset += sliceWidth
                    }
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = LocalCadenceMotion.current.expandIn(),
                exit = LocalCadenceMotion.current.collapseOut(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (uiState.dayTagSummary.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            uiState.dayTagSummary.forEach { row ->
                                TagChipPill(
                                    tag = row.tag.copy(name = "${row.tag.name} (${row.count})"),
                                    onClick = { onOpenTagDetail(row.tag.id) },
                                )
                            }
                        }
                    }

                    if (uiState.dayRoutineSummary.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(uiState.dayRoutineSummary, key = { it.name }) { summary ->
                                val accent = Color(summary.colorArgb.toULong())
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = extended.sectionSurface,
                                    border = BorderStroke(1.dp, extended.cardBorder),
                                    modifier = Modifier
                                        .clip(MaterialTheme.shapes.medium)
                                        .clickable {
                                            summary.routineId?.let { onOpenRoutineDetail(it) }
                                        },
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(
                                                imageVector = RoutineIcons.resolve(summary.iconKey),
                                                contentDescription = null,
                                                tint = accent,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Text(
                                                text = summary.name,
                                                style = MaterialTheme.typography.titleSmall,
                                            )
                                        }
                                        Text(
                                            text = "${summary.count}x logged",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = summary.avgIntervalMinutes?.let {
                                                "Avg gap ${TimeFormatters.formatDurationMinutes(it)}"
                                            } ?: "First / single log",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Text(
                            text = "No events logged for this day yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyDayCard(dayLabel: String) {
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
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("No events logged for $dayLabel", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Tap Log Now on any routine to record your day, or switch to Show all 24h to browse the full day schedule.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
