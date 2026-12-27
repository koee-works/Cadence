package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.rounded.AutoAwesome
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.TextUnit
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.NotificationsPaused
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.engine.SetTimesEngine
import com.example.domain.engine.setTimesSchedule
import com.example.data.local.entity.AlertQuality
import com.example.data.local.entity.EventLogEntity
import com.example.data.local.entity.ScheduleRuleType
import com.example.data.local.entity.TagEntity
import com.example.domain.engine.RoutineScheduleEngine
import com.example.domain.engine.RoutineUrgency
import com.example.ui.theme.LocalCadenceMotion
import com.example.ui.theme.LocalCadenceColors
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.TagPalette
import com.example.ui.util.IconCategory
import com.example.ui.util.RoutineIcons
import com.example.ui.util.TimeFormatters
import com.example.ui.viewmodel.RoutineItemUi
import java.util.Calendar

@Composable
fun CadenceArcProgressRing(
    progress: Float,
    accentColor: Color,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    size: Dp = 64.dp,
    strokeWidth: Dp = 6.dp,
    content: @Composable () -> Unit,
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = LocalCadenceMotion.current.medium(),
        label = "arc_progress",
    )

    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val strokePx = strokeWidth.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
            if (animatedProgress > 0f) {
                drawArc(
                    color = accentColor,
                    startAngle = -90f,
                    sweepAngle = 360f * animatedProgress,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }
        }
        content()
    }
}

@Composable
fun UrgencyPill(
    urgency: RoutineUrgency,
    ruleType: ScheduleRuleType? = null,
    modifier: Modifier = Modifier,
) {
    val extended = LocalCadenceColors.current
    val (bg, fg, label) = when (urgency) {
        RoutineUrgency.OVERDUE -> Triple(extended.overdueContainer, extended.overdueContent, "Overdue")
        RoutineUrgency.DUE_SOON -> Triple(extended.dueSoonContainer, extended.dueSoonContent, "Due Soon")
        RoutineUrgency.ON_TRACK -> Triple(extended.onTrackContainer, extended.onTrackContent, "On Track")
        RoutineUrgency.WAITING_DEPENDENCY -> Triple(extended.waitingContainer, extended.waitingContent, "Waiting Chain")
        RoutineUrgency.ON_DEMAND -> Triple(
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant,
            if (ruleType != null && ruleType != ScheduleRuleType.MANUAL_ONLY) "Ready" else "On-Demand",
        )
        RoutineUrgency.PAUSED -> Triple(
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.outline,
            "Paused",
        )
    }

    Surface(
        modifier = modifier,
        color = bg,
        contentColor = fg,
        shape = CircleShape,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun TagChipPill(
    tag: TagEntity,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val tagColor = Color(tag.colorArgb.toULong())
    val extended = LocalCadenceColors.current
    val containerColor = if (selected) {
        tagColor
    } else {
        tagColor.copy(alpha = 0.14f)
    }
    val contentColor = if (selected) {
        extended.heroContent
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Surface(
        modifier = modifier
            .clip(CircleShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        color = containerColor,
        contentColor = contentColor,
        shape = CircleShape,
    ) {
        PillContent(height = PillHeight.Filter) {
            val style = MaterialTheme.typography.labelMedium
            Box(
                modifier = capHeightCenter(style.fontSize)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (selected) extended.heroContent else tagColor),
            )
            Text(
                text = tag.name,
                style = style,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alignByBaseline(),
            )
        }
    }
}

/** Pill heights, so every pill in a row is the same height whatever it holds. */
object PillHeight {
    /** Tag and filter pills. */
    val Filter = 32.dp
    /** Profile chips (40dp, inside a 48dp touch target). */
    val Chip = 40.dp
}

/**
 * A pill's inside: a fixed height with its content centred vertically, and items aligned
 * to the text's baseline so dots and icons can sit on the cap height (see [capHeightCenter]).
 */
@Composable
fun PillContent(
    height: Dp,
    horizontalPadding: Dp = 12.dp,
    spacing: Dp = 8.dp,
    content: @Composable RowScope.() -> Unit,
) {
    Box(
        modifier = Modifier.height(height).padding(horizontal = horizontalPadding),
        contentAlignment = Alignment.Center,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing), content = content)
    }
}

/**
 * Centres a dot, icon or small badge on the cap height of the text beside it, instead of on
 * the text's whole line box (which sits it visibly high or low). Use in a Row whose text is
 * aligned with Modifier.alignByBaseline(). Cap height ≈ 0.72 em for the app's fonts
 * (spacing skill, optical-offsets.md).
 */
@Composable
fun RowScope.capHeightCenter(fontSize: TextUnit): Modifier {
    val capHalf = with(LocalDensity.current) { (fontSize.toPx() * 0.36f).roundToInt() }
    return Modifier.alignBy { it.measuredHeight / 2 + capHalf }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoutineTimerCard(
    item: RoutineItemUi,
    nowMillis: Long,
    use24Hour: Boolean,
    showSeconds: Boolean,
    defaultSnoozeMinutes: Int,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onOpenDetails: () -> Unit,
    onLogNow: () -> Unit,
    onLogWithNote: () -> Unit,
    onSnooze: () -> Unit,
    onTagClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    /** A Suggested Timing suggestion is ready in this routine's details. */
    suggestionReady: Boolean = false,
) {
    val routine = item.routine
    val accent = Color(routine.colorArgb.toULong())
    val extended = LocalCadenceColors.current

    val cardContainerColor = when (item.urgency) {
        RoutineUrgency.OVERDUE -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.28f)
        RoutineUrgency.DUE_SOON -> extended.dueSoonContainer.copy(alpha = 0.30f)
        else -> extended.cardSurface
    }
    val cardBorderColor = when (item.urgency) {
        RoutineUrgency.OVERDUE -> extended.overdueContent.copy(alpha = 0.35f)
        RoutineUrgency.DUE_SOON -> extended.dueSoonContent.copy(alpha = 0.35f)
        else -> extended.cardBorder
    }

    val ringColor = when (item.urgency) {
        RoutineUrgency.OVERDUE -> extended.overdueContent
        RoutineUrgency.DUE_SOON -> extended.dueSoonContent
        else -> accent
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = LocalCadenceMotion.current.medium())
            .clip(MaterialTheme.shapes.large)
            .clickable(
                onClickLabel = if (expanded) "Collapse ${routine.name}" else "Expand ${routine.name}",
                onClick = onToggleExpand,
            )
            .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
            .testTag("routine_card_${routine.id}"),
        color = cardContainerColor,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, cardBorderColor),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (expanded) 12.dp else 8.dp),
            ) {
                CadenceArcProgressRing(
                    progress = if (item.effectiveDueMillis != null) item.progressFraction else 0f,
                    accentColor = ringColor,
                    // Collapsed cards give the ring's width back to the name and countdown.
                    size = if (expanded) 56.dp else 48.dp,
                    strokeWidth = if (expanded) 5.dp else 4.dp,
                ) {
                    Surface(
                        modifier = Modifier.size(if (expanded) 40.dp else 32.dp),
                        shape = CircleShape,
                        color = accent.copy(alpha = 0.16f),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = RoutineIcons.resolve(routine.iconKey),
                                contentDescription = routine.name,
                                tint = accent,
                                modifier = Modifier.size(if (expanded) 20.dp else 18.dp),
                            )
                        }
                    }
                }

                val missed = item.setTimesStatus?.missedCount ?: 0

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (!expanded) {
                        // Collapsed: the name gets the whole line, and everything else sits
                        // on one line of whole pieces that wrap as units, never mid-word.
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = routine.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (suggestionReady) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = "Suggested timing ready",
                                    tint = accent,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (item.effectiveDueMillis != null) {
                                val overdue = item.effectiveDueMillis < nowMillis
                                val span = TimeFormatters.formatCountdown(
                                    dueAtMillis = item.effectiveDueMillis,
                                    nowMillis = nowMillis,
                                    showSeconds = showSeconds,
                                ).removePrefix("Overdue ")
                                val countdownColor = if (item.urgency == RoutineUrgency.OVERDUE) {
                                    extended.overdueContent
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                                // One Text with two styles, so the mono countdown and "Due" share a
                                // baseline. Non-breaking spaces keep each piece whole; a narrow card
                                // wraps only between pieces.
                                val nb = '\u00A0'
                                val due = TimeFormatters.formatClockTime(item.effectiveDueMillis, use24Hour)
                                Text(
                                    text = buildAnnotatedString {
                                        withStyle(
                                            SpanStyle(
                                                fontFamily = MonoFontFamily,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 14.sp,
                                                color = countdownColor,
                                            ),
                                        ) {
                                            append(if (overdue) "Overdue " else "In$nb")
                                            append(span.replace(' ', nb))
                                        }
                                        append("  ")
                                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                                            append("Due$nb${due.replace(' ', nb)}")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            } else {
                                UrgencyPill(urgency = item.urgency, ruleType = routine.ruleType)
                                if (routine.ruleType == ScheduleRuleType.AFTER_COMPLETION ||
                                    routine.ruleType == ScheduleRuleType.DAILY_LOOP
                                ) {
                                    CardMetaText(TimeFormatters.formatDurationMinutes(routine.intervalMinutes))
                                }
                            }
                            if (item.todayCount > 0) CardCountPill("${item.todayCount}× today")
                            if (missed > 0) {
                                CardCountPill(
                                    text = "$missed missed",
                                    container = extended.overdueContainer,
                                    content = extended.overdueContent,
                                )
                            }
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = routine.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (item.todayCount > 0) CardCountPill("${item.todayCount}× today")
                            if (missed > 0) {
                                CardCountPill(
                                    text = "$missed missed",
                                    container = extended.overdueContainer,
                                    content = extended.overdueContent,
                                )
                            }
                        }
                        Text(
                            text = describeRuleSummary(item, use24Hour),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            UrgencyPill(urgency = item.urgency, ruleType = routine.ruleType)
                            val (alertIcon, alertLabel, alertTint) = when {
                                !routine.reminderEnabled -> Triple(
                                    Icons.Rounded.NotificationsOff,
                                    "Muted",
                                    MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                routine.alertQuality == AlertQuality.SILENT_NOTIFICATION -> Triple(
                                    Icons.Rounded.NotificationsPaused,
                                    "Silent",
                                    MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                routine.alertQuality == AlertQuality.ALARM -> Triple(
                                    Icons.Rounded.Alarm,
                                    "Alarm",
                                    MaterialTheme.colorScheme.secondary,
                                )
                                else -> Triple(
                                    Icons.Rounded.NotificationsActive,
                                    "Standard",
                                    MaterialTheme.colorScheme.primary,
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = alertIcon,
                                    contentDescription = alertLabel,
                                    tint = alertTint,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = alertLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = alertTint,
                                )
                            }
                        }
                    }
                }

                if (!expanded) {
                    FilledTonalIconButton(
                        onClick = onLogNow,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = accent.copy(alpha = 0.18f),
                            contentColor = accent,
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("compact_log_btn_${routine.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Log ${routine.name}",
                        )
                    }
                }

                if (expanded) {
                    IconButton(
                        onClick = onToggleExpand,
                        modifier = Modifier.testTag("expand_card_btn_${routine.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ExpandLess,
                            contentDescription = "Collapse card",
                        )
                    }
                } else {
                    // The whole card is the expand target, so this is a hint, not a second button.
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(20.dp)
                            .testTag("expand_card_btn_${routine.id}"),
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = LocalCadenceMotion.current.expandIn(),
                exit = LocalCadenceMotion.current.collapseOut(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (item.effectiveDueMillis != null) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column {
                                    Text(
                                        text = if (item.urgency == RoutineUrgency.OVERDUE) "Overdue by" else "Next due in",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = TimeFormatters.formatCountdown(
                                            dueAtMillis = item.effectiveDueMillis,
                                            nowMillis = nowMillis,
                                            showSeconds = showSeconds,
                                        ),
                                        fontFamily = MonoFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 20.sp,
                                        color = if (item.urgency == RoutineUrgency.OVERDUE) {
                                            extended.overdueContent
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = if (routine.snoozedUntilMillis != null) "Snoozed to" else "Target",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = TimeFormatters.formatClockTime(item.effectiveDueMillis, use24Hour),
                                        fontFamily = MonoFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    } else if (routine.ruleType == ScheduleRuleType.AFTER_DEPENDENCY && item.dependsOnRoutine != null) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = extended.waitingContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AccountTree,
                                    contentDescription = "Dependency chain",
                                    tint = extended.waitingContent,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Starts automatically when ${item.dependsOnRoutine.name} is logged",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extended.waitingContent,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }

                    if (item.downstreamRoutines.isNotEmpty() || item.tags.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            item.tags.forEach { tag ->
                                TagChipPill(
                                    tag = tag,
                                    onClick = { onTagClick(tag.id) },
                                )
                            }
                            if (item.downstreamRoutines.isNotEmpty()) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                            contentDescription = "Triggers next",
                                            modifier = Modifier.size(13.dp),
                                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                        )
                                        Text(
                                            text = "Starts ${item.downstreamRoutines.joinToString(", ") { it.name }}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Expanded Action row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = onLogNow,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = accent,
                                contentColor = extended.heroContent,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("log_now_btn_${routine.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (routine.ruleType == ScheduleRuleType.AFTER_COMPLETION) {
                                    "Log & Restart ${TimeFormatters.formatDurationMinutes(routine.intervalMinutes)}"
                                } else {
                                    "Log Now"
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        FilledTonalIconButton(
                            onClick = onLogWithNote,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("log_note_btn_${routine.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.EditNote,
                                contentDescription = "Log with note or custom time",
                            )
                        }

                        if (item.effectiveDueMillis != null &&
                            (item.urgency == RoutineUrgency.OVERDUE || item.urgency == RoutineUrgency.DUE_SOON)
                        ) {
                            FilledTonalButton(
                                onClick = onSnooze,
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("snooze_btn_${routine.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Snooze,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("${defaultSnoozeMinutes}m")
                            }
                        }

                        FilledTonalIconButton(
                            onClick = onOpenDetails,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("open_details_btn_${routine.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.OpenInNew,
                                contentDescription = "Open details for ${routine.name}",
                            )
                        }
                    }
                }
            }
        }
    }
}

fun describeRuleSummary(item: RoutineItemUi, use24Hour: Boolean): String {
    val r = item.routine
    return when (r.ruleType) {
        ScheduleRuleType.AFTER_COMPLETION ->
            "${TimeFormatters.formatDurationMinutes(r.intervalMinutes)} timer from logged event"
        ScheduleRuleType.DAILY_LOOP -> {
            val start = TimeFormatters.formatMinuteOfDay(r.loopWindowStartMinutes, use24Hour)
            val end = TimeFormatters.formatMinuteOfDay(r.loopWindowEndMinutes, use24Hour)
            "Loops every ${TimeFormatters.formatDurationMinutes(r.intervalMinutes)} ($start – $end)"
        }
        ScheduleRuleType.AFTER_DEPENDENCY -> {
            val parent = item.dependsOnRoutine?.name ?: "prerequisite"
            if (r.dependencyDelayMinutes == 0) {
                "Starts immediately after $parent"
            } else {
                "Due ${TimeFormatters.formatDurationMinutes(r.dependencyDelayMinutes)} after $parent"
            }
        }
        ScheduleRuleType.MANUAL_ONLY -> "On-demand tracking"
        ScheduleRuleType.SET_TIMES -> r.setTimesSchedule()?.let { SetTimesEngine.describe(it, use24Hour) } ?: "At set times"
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun QuickLogWithNoteDialog(
    routineName: String,
    use24Hour: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (note: String, loggedAtMillis: Long) -> Unit,
) {
    val dialogOpenedAt = remember { System.currentTimeMillis() }
    var note by remember { mutableStateOf("") }
    var selectedPresetMinutes by remember { mutableStateOf<Int?>(0) }
    var selectedTimestampMillis by remember { mutableLongStateOf(dialogOpenedAt) }
    var showClockPicker by remember { mutableStateOf(false) }

    val presets = listOf(
        0 to "Just now",
        10 to "10m ago",
        30 to "30m ago",
        45 to "45m ago",
        60 to "1h ago",
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log $routineName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Set when it happened and add an optional note. Timers recalculate from this logged time.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    presets.forEach { (mins, label) ->
                        val selected = selectedPresetMinutes == mins
                        FilterChip(
                            selected = selected,
                            onClick = {
                                selectedPresetMinutes = mins
                                selectedTimestampMillis = System.currentTimeMillis() - mins * 60_000L
                            },
                            label = { Text(label) },
                            modifier = Modifier.testTag("quick_log_preset_$mins"),
                        )
                    }
                    FilterChip(
                        selected = selectedPresetMinutes == null,
                        onClick = { showClockPicker = true },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = { Text("Pick time") },
                        modifier = Modifier.testTag("quick_log_custom_time"),
                    )
                }

                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showClockPicker = true }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Completed at",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = TimeFormatters.formatClockTime(selectedTimestampMillis, use24Hour),
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Optional note (e.g., 4 oz, wet diaper)") },
                    singleLine = false,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalMillis = selectedPresetMinutes?.let { mins ->
                        System.currentTimeMillis() - mins * 60_000L
                    } ?: selectedTimestampMillis.coerceAtMost(System.currentTimeMillis())
                    onConfirm(note, finalMillis)
                },
                modifier = Modifier.testTag("confirm_quick_log_button"),
            ) {
                Text("Save Log")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )

    if (showClockPicker) {
        CompletionClockPickerDialog(
            initialMillis = selectedTimestampMillis,
            use24Hour = use24Hour,
            onDismiss = { showClockPicker = false },
            onConfirm = { pickedMillis ->
                selectedPresetMinutes = null
                selectedTimestampMillis = pickedMillis
                showClockPicker = false
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun EditCompletedLogDialog(
    log: EventLogEntity,
    routineItem: RoutineItemUi?,
    allRoutineLogs: List<EventLogEntity>,
    use24Hour: Boolean,
    onDismiss: () -> Unit,
    onSave: (newLoggedAtMillis: Long, newNote: String) -> Unit,
) {
    val nowSnapshot = System.currentTimeMillis()
    var editedMillis by remember(log.id) { mutableLongStateOf(log.loggedAtMillis) }
    var noteDraft by remember(log.id) { mutableStateOf(log.note) }
    var showClockPicker by remember { mutableStateOf(false) }

    val extended = LocalCadenceColors.current
    val accent = Color(log.routineColorArgb.toULong())
    val latestOtherMillis = remember(allRoutineLogs, log.id) {
        allRoutineLogs
            .filter { it.id != log.id }
            .maxOfOrNull { it.loggedAtMillis }
    }
    val becomesLatest = latestOtherMillis == null || editedMillis >= latestOtherMillis
    val isFutureTime = editedMillis > nowSnapshot + 30_000L

    val previewAdjustedTimers = remember(editedMillis, routineItem, becomesLatest) {
        if (routineItem == null || !routineItem.routine.isActive || !becomesLatest) {
            emptyList()
        } else {
            val r = routineItem.routine
            val messages = mutableListOf<String>()
            if (r.nextDueAtMillis != null &&
                (r.ruleType == ScheduleRuleType.AFTER_COMPLETION || r.ruleType == ScheduleRuleType.DAILY_LOOP)
            ) {
                RoutineScheduleEngine.computeNextDueAfterLog(r, editedMillis)?.let { nextDue ->
                    val clock = TimeFormatters.formatClockTime(nextDue, use24Hour)
                    val countdown = TimeFormatters.formatCountdown(nextDue, nowSnapshot, showSeconds = false)
                    messages.add("${r.name} due $clock ($countdown)")
                }
            }
            routineItem.downstreamRoutines.forEach { child ->
                if (child.isActive && child.ruleType == ScheduleRuleType.AFTER_DEPENDENCY && child.nextDueAtMillis != null) {
                    RoutineScheduleEngine.computeDependencyTriggeredDue(child, editedMillis)?.let { childDue ->
                        val clock = TimeFormatters.formatClockTime(childDue, use24Hour)
                        messages.add("${child.name} due $clock")
                    }
                }
            }
            messages
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = accent.copy(alpha = 0.16f),
                    modifier = Modifier.size(32.dp),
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
                Column {
                    Text("Edit Completed Entry", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = log.routineNameSnapshot,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = extended.sectionSurface,
                    border = BorderStroke(1.dp, extended.cardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.large)
                        .clickable { showClockPicker = true }
                        .testTag("edit_log_pick_time_card"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Completed time",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = TimeFormatters.formatClockTime(editedMillis, use24Hour),
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isFutureTime) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = TimeFormatters.formatRelativeAgo(editedMillis, nowSnapshot),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        OutlinedButton(
                            onClick = { showClockPicker = true },
                            shape = CircleShape,
                            modifier = Modifier.testTag("edit_log_change_clock_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Set time")
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(-30, -15, -5, 5, 15).forEach { deltaMinutes ->
                        val target = (editedMillis + deltaMinutes * 60_000L)
                        val enabled = deltaMinutes < 0 || editedMillis < nowSnapshot
                        FilterChip(
                            selected = false,
                            enabled = enabled,
                            onClick = {
                                editedMillis = if (deltaMinutes > 0) {
                                    target.coerceAtMost(System.currentTimeMillis())
                                } else {
                                    target
                                }
                            },
                            label = {
                                Text(if (deltaMinutes > 0) "+${deltaMinutes}m" else "${deltaMinutes}m")
                            },
                            modifier = Modifier.testTag("edit_log_nudge_${deltaMinutes}"),
                        )
                    }
                }

                if (isFutureTime) {
                    Text(
                        text = "Completion time cannot be in the future.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else if (previewAdjustedTimers.isNotEmpty()) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "Adjusts active timer",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            previewAdjustedTimers.forEach { line ->
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = noteDraft,
                    onValueChange = { noteDraft = it },
                    label = { Text("Note for ${log.routineNameSnapshot}") },
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_log_note_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val safeMillis = editedMillis.coerceAtMost(System.currentTimeMillis())
                    onSave(safeMillis, noteDraft)
                },
                enabled = !isFutureTime,
                modifier = Modifier.testTag("save_edit_log_button"),
            ) {
                Text("Save Changes")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )

    if (showClockPicker) {
        CompletionClockPickerDialog(
            initialMillis = editedMillis,
            use24Hour = use24Hour,
            onDismiss = { showClockPicker = false },
            onConfirm = { pickedMillis ->
                editedMillis = pickedMillis
                showClockPicker = false
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompletionClockPickerDialog(
    initialMillis: Long,
    use24Hour: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit,
) {
    val cal = remember(initialMillis) {
        Calendar.getInstance().apply { timeInMillis = initialMillis }
    }
    val timePickerState = rememberTimePickerState(
        initialHour = cal.get(Calendar.HOUR_OF_DAY),
        initialMinute = cal.get(Calendar.MINUTE),
        is24Hour = use24Hour,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select completion time") },
        text = {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                TimePicker(state = timePickerState)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val now = System.currentTimeMillis()
                    val updated = Calendar.getInstance().apply {
                        timeInMillis = initialMillis
                        set(Calendar.HOUR_OF_DAY, timePickerState.hour)
                        set(Calendar.MINUTE, timePickerState.minute)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }.timeInMillis
                    // If the picked time falls slightly in the future on Today, clamp or shift back cleanly
                    val finalMillis = if (updated > now) {
                        val calPrev = Calendar.getInstance().apply {
                            timeInMillis = updated
                            add(Calendar.DAY_OF_YEAR, -1)
                        }.timeInMillis
                        val nowCal = Calendar.getInstance().apply { timeInMillis = now }
                        val sameDay = cal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR) &&
                            cal.get(Calendar.DAY_OF_YEAR) == nowCal.get(Calendar.DAY_OF_YEAR)
                        if (sameDay && updated - now > 12 * 3_600_000L) calPrev else now
                    } else {
                        updated
                    }
                    onConfirm(finalMillis)
                },
                modifier = Modifier.testTag("confirm_clock_picker_button"),
            ) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagEditorDialog(
    initialTag: TagEntity? = null,
    onDismiss: () -> Unit,
    onSave: (name: String, colorArgb: Long, iconKey: String) -> Unit,
) {
    var name by remember { mutableStateOf(initialTag?.name ?: "") }
    var colorArgb by remember {
        mutableLongStateOf(initialTag?.colorArgb ?: TagPalette.first().value.toLong())
    }
    var iconKey by remember { mutableStateOf(initialTag?.iconKey ?: "label") }
    val extended = LocalCadenceColors.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialTag == null) "Create Tag" else "Edit Tag") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tag name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tag_name_input"),
                )
                Text("Color", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TagPalette.forEach { swatch ->
                        val swatchArgb = swatch.value.toLong()
                        val selected = swatchArgb == colorArgb
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(swatch)
                                .then(
                                    if (selected) {
                                        Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    } else {
                                        Modifier
                                    },
                                )
                                .clickable { colorArgb = swatchArgb },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected color",
                                    tint = extended.heroContent,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                CategorizedIconPicker(
                    selectedIconKey = iconKey,
                    accentColor = Color(colorArgb.toULong()),
                    onSelectIcon = { iconKey = it },
                    compactDialog = true,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim(), colorArgb, iconKey) },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("save_tag_button"),
            ) {
                Text("Save Tag")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategorizedIconPicker(
    selectedIconKey: String,
    accentColor: Color,
    onSelectIcon: (String) -> Unit,
    modifier: Modifier = Modifier,
    compactDialog: Boolean = false,
) {
    var selectedCategory by remember { mutableStateOf<IconCategory?>(null) }
    val extended = LocalCadenceColors.current
    val filteredChoices = remember(selectedCategory) {
        if (selectedCategory == null) {
            RoutineIcons.allChoices
        } else {
            RoutineIcons.allChoices.filter { it.category == selectedCategory }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Icon", style = MaterialTheme.typography.labelMedium)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = RoutineIcons.resolve(selectedIconKey),
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = RoutineIcons.labelFor(selectedIconKey),
                    style = MaterialTheme.typography.labelMedium,
                    color = accentColor,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { selectedCategory = null },
                    label = { Text("All (${RoutineIcons.allChoices.size})") },
                    modifier = Modifier.testTag("icon_category_all"),
                )
            }
            items(IconCategory.entries) { category ->
                FilterChip(
                    selected = selectedCategory == category,
                    onClick = { selectedCategory = category },
                    label = { Text(category.label) },
                    modifier = Modifier.testTag("icon_category_${category.name.lowercase()}"),
                )
            }
        }

        val gridModifier = if (compactDialog) {
            Modifier
                .fillMaxWidth()
                .heightIn(max = 180.dp)
                .verticalScroll(rememberScrollState())
        } else {
            Modifier.fillMaxWidth()
        }

        Box(modifier = gridModifier) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                filteredChoices.forEach { choice ->
                    val selected = choice.key == selectedIconKey
                    Surface(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(MaterialTheme.shapes.small)
                            .clickable { onSelectIcon(choice.key) }
                            .testTag("icon_choice_${choice.key}"),
                        color = if (selected) {
                            accentColor.copy(alpha = 0.22f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        border = BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) accentColor else extended.cardBorder,
                        ),
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = choice.icon,
                                contentDescription = choice.label,
                                tint = if (selected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}


/** One unbreakable piece of secondary text on a collapsed card. */
@Composable
private fun CardMetaText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        softWrap = false,
    )
}

/** Small tonal pill for "2× today" and "3 missed". */
@Composable
private fun CardCountPill(
    text: String,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    content: Color = MaterialTheme.colorScheme.onSurface,
) {
    Surface(shape = CircleShape, color = container, contentColor = content) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
