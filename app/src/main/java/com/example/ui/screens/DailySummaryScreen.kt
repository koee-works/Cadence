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
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Today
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.entity.EventLogEntity
import com.example.domain.engine.Upcoming
import com.example.domain.engine.UpcomingFields
import com.example.domain.engine.UpcomingGroup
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
import com.example.ui.viewmodel.RoutineItemUi
import kotlinx.coroutines.launch
import kotlin.math.min

private enum class DailyViewMode {
    DAY_TIMELINE,
    CHRONO_FEED,
    UPCOMING,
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
    val upcomingMinute = uiState.nowMillis / 60_000L
    val upcomingGroups = remember(uiState.routines, upcomingMinute) {
        Upcoming.group(uiState.routines, upcomingMinute * 60_000L) { r ->
            UpcomingFields(r.effectiveDueMillis, r.urgency, r.routine.isActive, r.routine.ruleType, r.routine.name)
        }
    }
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
                        // Text-only segments: three labels with icons don't fit a 360dp phone.
                        // The selected segment is shown by its fill (and to TalkBack by its state).
                        val modes = listOf(
                            Triple(DailyViewMode.DAY_TIMELINE, "24h Day", "mode_day_timeline"),
                            Triple(DailyViewMode.CHRONO_FEED, "Event Feed", "mode_event_feed"),
                            Triple(DailyViewMode.UPCOMING, "Upcoming", "mode_upcoming"),
                        )
                        SingleChoiceSegmentedButtonRow(
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            modes.forEachIndexed { index, (mode, label, tag) ->
                                SegmentedButton(
                                    selected = viewMode == mode,
                                    onClick = { viewMode = mode },
                                    shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                                    icon = {},
                                    modifier = Modifier.testTag(tag),
                                ) {
                                    Text(
                                        label,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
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

                if (viewMode == DailyViewMode.UPCOMING) {
                    if (!isToday) {
                        item(key = "upcoming_note") {
                            Text(
                                "Upcoming always counts from now, whichever day is selected.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (upcomingGroups.isEmpty()) {
                        item(key = "upcoming_empty") { UpcomingEmptyCard() }
                    }
                    upcomingGroups.forEach { (group, rows) ->
                        item(key = "upcoming_head_${group.name}") {
                            Text(
                                "${group.label} · ${rows.size}",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (group == UpcomingGroup.OVERDUE) {
                                    LocalCadenceColors.current.overdueContent
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier
                                    .padding(top = 8.dp)
                                    .semantics { heading() },
                            )
                        }
                        items(rows, key = { "upcoming_${it.routine.id}" }) { item ->
                            UpcomingRoutineRow(
                                item = item,
                                group = group,
                                nowMillis = uiState.nowMillis,
                                use24Hour = uiState.settings.use24HourFormat,
                                onClick = { onOpenRoutineDetail(item.routine.id) },
                            )
                        }
                    }
                } else if (viewMode == DailyViewMode.DAY_TIMELINE) {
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


/** When the routine is next due, in words that fit its group. Mirrors the web copy. */
private fun upcomingWhenText(item: RoutineItemUi, group: UpcomingGroup, nowMillis: Long, use24Hour: Boolean): String {
    val due = item.effectiveDueMillis
    if (group == UpcomingGroup.WAITING || due == null) {
        return item.dependsOnRoutine?.let { "After ${it.name}" } ?: "Starts after its next log"
    }
    val clock = TimeFormatters.formatClockTime(due, use24Hour)
    val span = TimeFormatters.formatCountdown(dueAtMillis = due, nowMillis = nowMillis, showSeconds = false)
        .removePrefix("Overdue ")
    return when (group) {
        UpcomingGroup.OVERDUE -> "Due $clock · $span overdue"
        UpcomingGroup.NEXT_HOUR, UpcomingGroup.LATER_TODAY -> "Due $clock · in $span"
        UpcomingGroup.TOMORROW -> "Tomorrow · $clock"
        else -> {
            val date = java.time.Instant.ofEpochMilli(due).atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("EEE, MMM d"))
            "$date · $clock"
        }
    }
}

/** One Upcoming row; the whole row opens the routine. */
@Composable
private fun UpcomingRoutineRow(
    item: RoutineItemUi,
    group: UpcomingGroup,
    nowMillis: Long,
    use24Hour: Boolean,
    onClick: () -> Unit,
) {
    val extended = LocalCadenceColors.current
    val accent = Color(item.routine.colorArgb)
    val whenText = upcomingWhenText(item, group, nowMillis, use24Hour)
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = extended.cardSurface,
        border = BorderStroke(1.dp, extended.cardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { onClick(label = "Open ${item.routine.name}", action = null) }
            .testTag("upcoming_row_${item.routine.id}"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(shape = CircleShape, color = accent.copy(alpha = 0.16f), modifier = Modifier.size(32.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = RoutineIcons.resolve(item.routine.iconKey),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    item.routine.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    whenText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (group == UpcomingGroup.OVERDUE) extended.overdueContent else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun UpcomingEmptyCard() {
    val extended = LocalCadenceColors.current
    Surface(
        shape = MaterialTheme.shapes.large,
        color = extended.cardSurface,
        border = BorderStroke(1.dp, extended.cardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Nothing coming up", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Routines with a schedule show here with their next due time. On-Demand and paused routines aren’t listed.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
