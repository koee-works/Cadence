package com.example.ui.components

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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.entity.EventLogEntity
import com.example.data.local.entity.TagEntity
import com.example.ui.theme.LocalCadenceMotion
import com.example.ui.theme.LocalCadenceColors
import com.example.ui.theme.MonoFontFamily
import com.example.ui.util.RoutineIcons
import com.example.ui.util.TimeFormatters

@Composable
fun DayRibbonPill(
    dayOffset: Int,
    eventCount: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (topLabel, dayNumber) = TimeFormatters.formatDayRibbonParts(dayOffset)
    val extended = LocalCadenceColors.current
    val containerColor = when {
        selected -> MaterialTheme.colorScheme.primary
        eventCount > 0 -> extended.cardSurface
        else -> extended.sectionSurface
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val subColor = if (selected) {
        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        contentColor = contentColor,
        border = if (!selected) BorderStroke(1.dp, extended.cardBorder) else null,
        modifier = modifier
            .width(56.dp)
            .heightIn(min = 66.dp)
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick)
            .testTag("day_pill_$dayOffset"),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = topLabel,
                style = MaterialTheme.typography.labelSmall,
                color = subColor,
                maxLines = 1,
            )
            Text(
                text = dayNumber,
                style = MaterialTheme.typography.titleMedium,
                fontFamily = MonoFontFamily,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.SemiBold,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.height(6.dp),
            ) {
                val dotCount = eventCount.coerceAtMost(3)
                val dotColor = if (selected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.primary
                }
                repeat(dotCount) {
                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                }
            }
        }
    }
}

@Composable
fun DayHourRow(
    hourOfDay: Int,
    logsInHour: List<EventLogEntity>,
    tagsById: Map<Long, TagEntity>,
    isToday: Boolean,
    currentHour: Int,
    nowMillis: Long,
    use24Hour: Boolean,
    expandedLogIds: Set<Long>,
    onToggleLogExpand: (Long) -> Unit,
    onOpenRoutineDetail: (Long) -> Unit,
    onOpenTagDetail: (Long) -> Unit,
    onEditNote: (EventLogEntity) -> Unit,
    onDeleteLog: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isCurrentHour = isToday && hourOfDay == currentHour
    val hasEvents = logsInHour.isNotEmpty()
    val spineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val primaryColor = MaterialTheme.colorScheme.primary
    val nodeColor = when {
        isCurrentHour -> primaryColor
        hasEvents -> Color(logsInHour.first().routineColorArgb.toULong())
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .testTag("hour_slot_$hourOfDay"),
        verticalAlignment = Alignment.Top,
    ) {
        // Hour label gutter
        Box(
            modifier = Modifier
                .width(56.dp)
                .padding(top = 6.dp, end = 6.dp),
            contentAlignment = Alignment.TopEnd,
        ) {
            Text(
                text = TimeFormatters.formatHourLabel(hourOfDay, use24Hour),
                fontFamily = MonoFontFamily,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = when {
                    isCurrentHour || hasEvents -> FontWeight.SemiBold
                    else -> FontWeight.Normal
                },
                color = when {
                    isCurrentHour -> primaryColor
                    hasEvents -> MaterialTheme.colorScheme.onSurface
                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                },
            )
        }

        // Continuous vertical timeline spine + node
        Box(
            modifier = Modifier
                .width(20.dp)
                .fillMaxHeight()
                .drawBehind {
                    val centerX = size.width / 2f
                    drawLine(
                        color = spineColor,
                        start = Offset(centerX, 0f),
                        end = Offset(centerX, size.height),
                        strokeWidth = 2.dp.toPx(),
                    )
                    val nodeY = 14.dp.toPx()
                    if (isCurrentHour) {
                        drawCircle(
                            color = primaryColor.copy(alpha = 0.22f),
                            radius = 8.dp.toPx(),
                            center = Offset(centerX, nodeY),
                        )
                        drawCircle(
                            color = primaryColor,
                            radius = 4.5.dp.toPx(),
                            center = Offset(centerX, nodeY),
                        )
                    } else if (hasEvents) {
                        drawCircle(
                            color = nodeColor,
                            radius = 4.5.dp.toPx(),
                            center = Offset(centerX, nodeY),
                        )
                    } else {
                        drawCircle(
                            color = nodeColor.copy(alpha = 0.55f),
                            radius = 2.5.dp.toPx(),
                            center = Offset(centerX, nodeY),
                        )
                    }
                },
        )

        // Hour content column
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (hasEvents || isCurrentHour) 10.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!hasEvents && !isCurrentHour) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp),
                    contentAlignment = Alignment.TopStart,
                ) {
                    HorizontalDivider(
                        modifier = Modifier.padding(top = 13.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    )
                }
            } else {
                val beforeNow = if (isCurrentHour) {
                    logsInHour.filter { it.loggedAtMillis <= nowMillis }
                } else {
                    logsInHour
                }
                val afterNow = if (isCurrentHour) {
                    logsInHour.filter { it.loggedAtMillis > nowMillis }
                } else {
                    emptyList()
                }

                beforeNow.forEach { log ->
                    CollapsibleTimelineEventCard(
                        log = log,
                        tagsById = tagsById,
                        use24Hour = use24Hour,
                        expanded = log.id in expandedLogIds,
                        onToggleExpand = { onToggleLogExpand(log.id) },
                        onOpenRoutineDetail = onOpenRoutineDetail,
                        onOpenTagDetail = onOpenTagDetail,
                        onEditNote = { onEditNote(log) },
                        onDeleteLog = { onDeleteLog(log.id) },
                    )
                }

                if (isCurrentHour) {
                    NowTimeIndicatorRow(
                        nowMillis = nowMillis,
                        use24Hour = use24Hour,
                    )
                }

                afterNow.forEach { log ->
                    CollapsibleTimelineEventCard(
                        log = log,
                        tagsById = tagsById,
                        use24Hour = use24Hour,
                        expanded = log.id in expandedLogIds,
                        onToggleExpand = { onToggleLogExpand(log.id) },
                        onOpenRoutineDetail = onOpenRoutineDetail,
                        onOpenTagDetail = onOpenTagDetail,
                        onEditNote = { onEditNote(log) },
                        onDeleteLog = { onDeleteLog(log.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun NowTimeIndicatorRow(
    nowMillis: Long,
    use24Hour: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .testTag("now_time_indicator"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Text(
                text = "Now • ${TimeFormatters.formatClockTime(nowMillis, use24Hour)}",
                fontFamily = MonoFontFamily,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            )
        }
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            thickness = 1.5.dp,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CollapsibleTimelineEventCard(
    log: EventLogEntity,
    tagsById: Map<Long, TagEntity>,
    use24Hour: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onOpenRoutineDetail: (Long) -> Unit,
    onOpenTagDetail: (Long) -> Unit,
    onEditNote: () -> Unit,
    onDeleteLog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = Color(log.routineColorArgb.toULong())
    val extended = LocalCadenceColors.current
    val logTags = log.tagIdsCsv.split(",")
        .mapNotNull { it.trim().toLongOrNull() }
        .mapNotNull { tagsById[it] }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = extended.cardSurface,
        border = BorderStroke(1.dp, extended.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .animateContentSize(
                animationSpec = LocalCadenceMotion.current.medium(),
            )
            .clickable(onClick = onToggleExpand)
            .testTag("log_entry_${log.id}"),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = RoutineIcons.resolve(log.routineIconSnapshot),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp),
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = log.routineNameSnapshot,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(
                            text = TimeFormatters.formatClockTime(log.loggedAtMillis, use24Hour),
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (!expanded) {
                        val compactLine = buildString {
                            log.loggedByName?.takeIf { it.isNotBlank() }?.let { author ->
                                append("by $author")
                            }
                            log.elapsedSincePreviousMillis?.let { gap ->
                                if (isNotEmpty()) append(" • ")
                                append("+${TimeFormatters.formatElapsedMillis(gap)} gap")
                            }
                            if (log.note.isNotBlank()) {
                                if (isNotEmpty()) append(" • ")
                                append(log.note)
                            } else if (log.triggeredDownstreamNames.isNotBlank()) {
                                if (isNotEmpty()) append(" • ")
                                append("Started ${log.triggeredDownstreamNames}")
                            }
                        }
                        if (compactLine.isNotBlank()) {
                            Text(
                                text = compactLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onToggleExpand,
                    modifier = Modifier.testTag("expand_log_${log.id}"),
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse event" else "Expand event",
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = LocalCadenceMotion.current.expandIn(),
                exit = LocalCadenceMotion.current.collapseOut(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        log.loggedByName?.takeIf { it.isNotBlank() }?.let { author ->
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    text = "Logged by $author",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                        log.elapsedSincePreviousMillis?.let { gap ->
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Text(
                                    text = "+${TimeFormatters.formatElapsedMillis(gap)} gap",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }

                    if (log.triggeredByRoutineName != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccountTree,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.tertiary,
                            )
                            Text(
                                text = "Follows ${log.triggeredByRoutineName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                        }
                    }

                    if (log.triggeredDownstreamNames.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Started ${log.triggeredDownstreamNames}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }

                    if (log.note.isNotBlank()) {
                        Text(
                            text = log.note,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (logTags.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            logTags.forEach { tag ->
                                TagChipPill(tag = tag, onClick = { onOpenTagDetail(tag.id) })
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        log.routineId?.let { rid ->
                            TextButton(
                                onClick = { onOpenRoutineDetail(rid) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Routine")
                            }
                        }
                        TextButton(
                            onClick = onEditNote,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.testTag("edit_timeline_log_${log.id}"),
                        ) {
                            Icon(
                                Icons.Rounded.Schedule,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Edit Time")
                        }
                        TextButton(
                            onClick = onDeleteLog,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.error,
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Remove", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}
