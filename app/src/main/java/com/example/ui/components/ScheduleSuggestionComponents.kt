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
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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

/** A smart schedule suggestion with its evidence, Apply and Not now. */
@Composable
fun ScheduleSuggestionCard(
    suggestion: TimeSuggestion,
    parentName: String?,
    use24Hour: Boolean,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
) {
    val t = suggestionText(suggestion, use24Hour, parentName)
    Surface(
        shape = MaterialTheme.shapes.large,
        color = LocalCadenceColors.current.cardSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    // Optical: +2dp drops the 18dp icon onto the first line's cap-height centre (spacing skill, optical-offsets.md).
                    modifier = Modifier.size(18.dp).padding(top = 2.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        buildAnnotatedString {
                            append(t.lead)
                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(t.value) }
                            append(t.rest)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(t.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) { Text("Hide for 30 Days") }
                Button(onClick = onApply) { Text(t.button) }
            }
        }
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
        val gapNote = if (status.unit == SampleUnit.GAPS) " Gaps longer than 2.5× the interval, like overnight, don’t count." else ""
        "Cadence needs ${ScheduleSuggestions.MIN_MATCHED_LOGS} $what over ${ScheduleSuggestions.MIN_SPAN_DAYS} days to suggest " +
            "a better time. So far: ${status.samples}, over ${status.spanDays} $days.$gapNote"
    }
    TimingStatus.Varies -> "Your timing varies too much to suggest one time yet. Cadence keeps checking as you log."
    TimingStatus.Matches -> "Your schedule already matches when you log this. Nothing to change."
}

/** The Suggested Timing row when there's nothing to apply: why, and Show Again for hidden ones. */
@Composable
fun SuggestedTimingStatusCard(status: TimingStatus, onShowAgain: (List<String>) -> Unit) {
    val text = timingStatusText(status) ?: return
    Surface(
        shape = MaterialTheme.shapes.large,
        color = LocalCadenceColors.current.cardSurface,
        border = BorderStroke(1.dp, LocalCadenceColors.current.cardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Text("Suggested Timing", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            Text(text, style = MaterialTheme.typography.bodyMedium)
            Text(
                "Looks at your logs from the last ${ScheduleSuggestions.LOOKBACK_DAYS} days.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (status is TimingStatus.Hidden) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    FilledTonalButton(onClick = { onShowAgain(status.keys) }) { Text("Show Again") }
                }
            }
        }
    }
}
