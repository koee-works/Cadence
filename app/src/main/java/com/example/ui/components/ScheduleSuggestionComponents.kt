package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.example.domain.engine.SampleUnit
import com.example.domain.engine.ScheduleSuggestions
import com.example.domain.engine.SuggestionKind
import com.example.domain.engine.TimeSuggestion
import com.example.domain.engine.TimingStatus
import com.example.ui.theme.LocalCadenceColors
import com.example.ui.util.TimeFormatters
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The new value, formatted: a time of day or a duration. */
fun suggestionTarget(s: TimeSuggestion, use24Hour: Boolean): String =
    if (s.kind == SuggestionKind.SET_TIME || s.kind == SuggestionKind.LOOP_START) {
        TimeFormatters.formatMinuteOfDay(s.toMinutes, use24Hour)
    } else {
        TimeFormatters.formatDurationMinutes(s.toMinutes)
    }

private data class SuggestionText(val lead: String, val value: String, val rest: String, val button: String, val note: String)

private fun suggestionText(s: TimeSuggestion, use24Hour: Boolean, parentName: String?): SuggestionText {
    val to = suggestionTarget(s, use24Hour)
    fun time(m: Int) = TimeFormatters.formatMinuteOfDay(m, use24Hour)
    fun dur(m: Int) = if (m == 0) "no delay" else TimeFormatters.formatDurationMinutes(m)
    val samples = when (s.kind) {
        SuggestionKind.LOOP_START -> "days"
        SuggestionKind.INTERVAL -> "gaps between logs"
        else -> "logs"
    }
    val base = "Based on ${s.matched} $samples over ${s.spanDays} days."
    return when (s.kind) {
        SuggestionKind.SET_TIME -> SuggestionText(
            "You've logged this around ", to,
            " on ${s.around} of the last ${s.matched} times. Move the ${time(s.fromMinutes)} time to $to?",
            "Move to $to", "$base The missed tally starts again from the change.",
        )
        SuggestionKind.INTERVAL -> SuggestionText(
            "Your logs are typically ", "$to apart",
            " (${s.around} of the last ${s.matched}). Change the interval from ${dur(s.fromMinutes)} to $to?",
            "Set to $to", base,
        )
        SuggestionKind.LOOP_START -> SuggestionText(
            "Your first log of the day is usually around ", to,
            " (${s.around} of the last ${s.matched} days). Start the loop at $to instead of ${time(s.fromMinutes)}?",
            "Start at $to", base,
        )
        SuggestionKind.DELAY -> SuggestionText(
            "You've usually logged this ", "$to after ${parentName ?: "its prerequisite"}",
            " (${s.around} of the last ${s.matched}). Change the delay from ${dur(s.fromMinutes)} to $to?",
            "Set to $to", base,
        )
    }
}

private fun shortDate(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
        .format(DateTimeFormatter.ofPattern("MMM d"))

/** What the Suggested Timing row says when there's no suggestion to show. Mirrors the web copy. */
fun timingStatusText(status: TimingStatus): String? = when (status) {
    is TimingStatus.Suggestions, TimingStatus.NoSchedule -> null
    TimingStatus.Paused -> "Resume this routine to get suggested timing."
    TimingStatus.OwnerOnly -> "On a shared profile, suggested timing shows to the profile's owner only."
    is TimingStatus.Cooldown -> "You changed the schedule recently. Cadence will look at your logs again from ${shortDate(status.untilMillis)}."
    is TimingStatus.Hidden -> "You hid the suggestion until ${shortDate(status.untilMillis)}."
    is TimingStatus.Collecting -> {
        val what = when (status.unit) {
            SampleUnit.LOGS -> "logs"
            SampleUnit.GAPS -> "gaps between logs"
            SampleUnit.DAYS -> "days logged"
            SampleUnit.CHAINS -> "logs after its prerequisite"
        }
        val days = if (status.spanDays == 1) "day" else "days"
        val gapNote = if (status.unit == SampleUnit.GAPS) " Gaps much longer than usual, like overnight, don’t count." else ""
        "Cadence needs ${ScheduleSuggestions.MIN_MATCHED_LOGS} $what over ${ScheduleSuggestions.MIN_SPAN_DAYS} days to suggest " +
            "a better time. So far: ${status.samples}, over ${status.spanDays} $days.$gapNote"
    }
    TimingStatus.Varies -> "Your timing varies too much to suggest one time yet. Cadence keeps checking as you log."
    TimingStatus.Matches -> "Your schedule already matches when you log this. Nothing to change."
}

/** What a suggestion changes, as a short label: "Interval", "8:00 AM time", … Mirrors the web. */
fun suggestionSubject(s: TimeSuggestion, use24Hour: Boolean, parentName: String?): String = when (s.kind) {
    SuggestionKind.SET_TIME -> "${TimeFormatters.formatMinuteOfDay(s.fromMinutes, use24Hour)} time"
    SuggestionKind.INTERVAL -> "Interval"
    SuggestionKind.LOOP_START -> "Loop start"
    SuggestionKind.DELAY -> "Delay after ${parentName ?: "its prerequisite"}"
}

private fun suggestionCurrent(s: TimeSuggestion, use24Hour: Boolean): String = when {
    s.kind == SuggestionKind.SET_TIME || s.kind == SuggestionKind.LOOP_START -> TimeFormatters.formatMinuteOfDay(s.fromMinutes, use24Hour)
    s.kind == SuggestionKind.DELAY && s.fromMinutes == 0 -> "No delay"
    else -> TimeFormatters.formatDurationMinutes(s.fromMinutes)
}

/** The same change, reversed: what Undo applies. */
fun TimeSuggestion.reversed(): TimeSuggestion = copy(fromMinutes = toMinutes, toMinutes = fromMinutes)

/** Black or white, whichever reads better on [c]. */
private fun readableOn(c: Color): Color {
    val l = c.luminance()
    return if (1.05f / (l + 0.05f) >= (l + 0.05f) / 0.05f) Color.White else Color.Black
}

/**
 * Suggested Timing in a routine's details: one section, tinted with the routine's colour.
 * Shows each suggestion (before → after, evidence, Apply / Hide), or why there's none, and
 * an Undo line for anything applied while you're here. On-Demand routines show nothing.
 * Mirrors SuggestedTimingSection on the web.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SuggestedTimingSection(
    status: TimingStatus,
    accent: Color,
    parentName: String?,
    use24Hour: Boolean,
    onApply: (TimeSuggestion) -> Unit,
    onDismiss: (TimeSuggestion) -> Unit,
    onShowAgain: (List<String>) -> Unit,
) {
    if (status == TimingStatus.NoSchedule) return
    // Changes applied on this visit, newest first, so each can be undone.
    var applied by remember { mutableStateOf(listOf<TimeSuggestion>()) }
    val extended = LocalCadenceColors.current
    Surface(
        shape = MaterialTheme.shapes.large,
        color = accent.copy(alpha = 0.14f).compositeOver(extended.cardSurface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth().testTag("suggested_timing"),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                Text(
                    "Suggested Timing",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { heading() },
                )
            }

            applied.forEach { s ->
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            buildAnnotatedString {
                                append("${suggestionSubject(s, use24Hour, parentName)} changed to ")
                                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(suggestionTarget(s, use24Hour)) }
                                append(".")
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        TextButton(
                            onClick = {
                                onApply(s.reversed())
                                applied = applied - s
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                        ) { Text("Undo") }
                    }
                }
            }

            when (status) {
                is TimingStatus.Suggestions -> status.suggestions.forEachIndexed { i, s ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val t = suggestionText(s, use24Hour, parentName)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            suggestionSubject(s, use24Hour, parentName),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.semantics(mergeDescendants = true) {
                                contentDescription = "From ${suggestionCurrent(s, use24Hour)} to ${suggestionTarget(s, use24Hour)}"
                            },
                        ) {
                            Text(
                                suggestionCurrent(s, use24Hour),
                                style = MaterialTheme.typography.bodyLarge.copy(textDecoration = TextDecoration.LineThrough),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.alignByBaseline(),
                            )
                            Text(
                                "→",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.alignByBaseline(),
                            )
                            Text(
                                suggestionTarget(s, use24Hour),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.alignByBaseline(),
                            )
                        }
                        Text(
                            buildAnnotatedString {
                                append(t.lead)
                                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(t.value) }
                                append(t.rest)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 4.dp),
                        ) {
                            Button(
                                onClick = {
                                    onApply(s)
                                    applied = listOf(s) + applied
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = readableOn(accent)),
                            ) { Text(t.button) }
                            TextButton(
                                onClick = { onDismiss(s) },
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                            ) { Text("Hide for 30 Days") }
                        }
                    }
                }
                else -> timingStatusText(status)?.let { text ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(text, style = MaterialTheme.typography.bodyMedium)
                        if (status is TimingStatus.Hidden) {
                            FilledTonalButton(onClick = { onShowAgain(status.keys) }) { Text("Show Again") }
                        }
                    }
                }
            }

            Text(
                "Based on your logs from the last ${ScheduleSuggestions.LOOKBACK_DAYS} days. Recent weeks count most.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
