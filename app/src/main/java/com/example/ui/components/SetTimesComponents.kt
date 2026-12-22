package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.engine.SchedulePattern
import com.example.domain.engine.SetTimesEngine
import com.example.domain.engine.SetTimesSchedule
import com.example.domain.engine.SetTimesStatus
import com.example.domain.engine.SlotState
import com.example.ui.theme.LocalCadenceColors
import com.example.ui.theme.MonoFontFamily
import com.example.ui.util.TimeFormatters
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val WEEKDAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

private fun formatTimeOfDay(minutes: Int, use24Hour: Boolean) = TimeFormatters.formatMinuteOfDay(minutes, use24Hour)

/** Editor for an At Set Times schedule (docs/scheduled-times.md). */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SetTimesEditorBlock(
    schedule: SetTimesSchedule,
    onChange: (SetTimesSchedule) -> Unit,
    use24Hour: Boolean,
) {
    val s = schedule
    val times = s.timesMinutes.sorted()
    // Index of the time being edited; -1 adds a new one.
    var editingTime by remember { mutableStateOf<Int?>(null) }
    var pickingDate by remember { mutableStateOf<String?>(null) } // "start" or "add"

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Times", style = MaterialTheme.typography.labelLarge)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            times.forEachIndexed { i, t ->
                InputChip(
                    selected = false,
                    onClick = { editingTime = i },
                    label = { Text(formatTimeOfDay(t, use24Hour), fontFamily = MonoFontFamily) },
                    modifier = Modifier.semantics { contentDescription = "${formatTimeOfDay(t, use24Hour)}, tap to change or remove" },
                )
            }
            if (times.size < SetTimesSchedule.MAX_TIMES_PER_DAY) {
                TextButton(onClick = { editingTime = -1 }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Add Time")
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Repeat", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    if (s.repeats) "Runs on a pattern of days" else "Runs only on the dates you pick",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = s.repeats, onCheckedChange = { onChange(s.copy(repeats = it)) })
        }

        if (s.repeats) {
            Text("Days", style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    SchedulePattern.DAILY to "Every day",
                    SchedulePattern.DAYS_OF_WEEK to "Days of the week",
                    SchedulePattern.DAYS_OF_MONTH to "Days of the month",
                    SchedulePattern.EVERY_N_DAYS to "Every few days",
                ).forEach { (p, label) ->
                    FilterChip(
                        selected = s.pattern == p,
                        onClick = {
                            onChange(
                                s.copy(
                                    pattern = p,
                                    startDate = if (p == SchedulePattern.EVERY_N_DAYS && s.startDate == null) {
                                        LocalDate.now().toString()
                                    } else {
                                        s.startDate
                                    },
                                ),
                            )
                        },
                        label = { Text(label) },
                    )
                }
            }

            when (s.pattern) {
                SchedulePattern.DAILY -> Unit
                SchedulePattern.DAYS_OF_WEEK -> FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    WEEKDAYS.forEachIndexed { i, name ->
                        val bit = 1 shl i
                        FilterChip(
                            selected = s.daysOfWeek and bit != 0,
                            onClick = { onChange(s.copy(daysOfWeek = s.daysOfWeek xor bit)) },
                            label = { Text(name) },
                        )
                    }
                }
                SchedulePattern.DAYS_OF_MONTH -> {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        (1..31).forEach { day ->
                            FilterChip(
                                selected = day in s.daysOfMonth,
                                onClick = {
                                    onChange(
                                        s.copy(
                                            daysOfMonth = if (day in s.daysOfMonth) s.daysOfMonth - day else (s.daysOfMonth + day).sorted(),
                                        ),
                                    )
                                },
                                label = { Text(day.toString()) },
                                modifier = Modifier.widthIn(min = 44.dp),
                            )
                        }
                        FilterChip(
                            selected = 0 in s.daysOfMonth,
                            onClick = {
                                onChange(s.copy(daysOfMonth = if (0 in s.daysOfMonth) s.daysOfMonth - 0 else listOf(0) + s.daysOfMonth))
                            },
                            label = { Text("Last day") },
                        )
                    }
                    if (s.daysOfMonth.any { it > 28 }) {
                        Text(
                            "In shorter months, days that don't exist fall on the last day.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                SchedulePattern.EVERY_N_DAYS -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(
                        onClick = { onChange(s.copy(everyNDays = (s.everyNDays - 1).coerceAtLeast(2))) },
                    ) { Icon(Icons.Rounded.Remove, contentDescription = "Fewer days") }
                    Text("Every ${s.everyNDays} days", fontWeight = FontWeight.SemiBold)
                    IconButton(
                        onClick = { onChange(s.copy(everyNDays = (s.everyNDays + 1).coerceAtMost(365))) },
                    ) { Icon(Icons.Rounded.Add, contentDescription = "More days") }
                    TextButton(onClick = { pickingDate = "start" }) {
                        Text("from ${formatIsoDate(s.startDate ?: LocalDate.now().toString())}")
                    }
                }
            }
        } else {
            Text("Dates", style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                s.dates.sorted().forEach { d ->
                    InputChip(
                        selected = false,
                        onClick = { onChange(s.copy(dates = s.dates - d)) },
                        label = { Text(formatIsoDate(d)) },
                        trailingIcon = {
                            Icon(Icons.Rounded.Close, contentDescription = "Remove ${formatIsoDate(d)}", modifier = Modifier.size(18.dp))
                        },
                    )
                }
                if (s.dates.size < 31) {
                    TextButton(onClick = { pickingDate = "add" }) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("Add Date")
                    }
                }
            }
        }

        Text("Counts as missed", style = MaterialTheme.typography.labelLarge)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SetTimesSchedule.GRACE_OPTIONS_MINUTES.forEach { m ->
                FilterChip(
                    selected = s.graceMinutes == m,
                    onClick = { onChange(s.copy(graceMinutes = m)) },
                    label = { Text(if (m == 0) "At next slot" else "${TimeFormatters.formatDurationMinutes(m)} late") },
                )
            }
        }
        Text(
            "Missed slots go on a tally and the routine moves on. Logging early completes the next slot only.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        val problem = s.problem()
        val next = if (problem == null) SetTimesEngine.nextSlotAfter(s, System.currentTimeMillis()) else null
        Surface(
            shape = MaterialTheme.shapes.small,
            color = LocalCadenceColors.current.sectionSurface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = problem
                    ?: next?.let { "Next: ${TimeFormatters.formatDateTimeShort(it, use24Hour)}" }
                    ?: "No upcoming slots.",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }

    editingTime?.let { index ->
        val initial = times.getOrNull(index) ?: ((times.lastOrNull()?.plus(60))?.rem(1440) ?: (8 * 60))
        val state = rememberTimePickerState(
            initialHour = initial / 60,
            initialMinute = initial % 60,
            is24Hour = use24Hour,
        )
        AlertDialog(
            onDismissRequest = { editingTime = null },
            title = { Text(if (index >= 0) "Change time" else "Add a time") },
            text = { TimePicker(state = state) },
            confirmButton = {
                Button(onClick = {
                    val picked = state.hour * 60 + state.minute
                    val others = times.filterIndexed { i, _ -> i != index }
                    onChange(s.copy(timesMinutes = (others + picked).distinct().sorted()))
                    editingTime = null
                }) { Text("Save") }
            },
            dismissButton = {
                Row {
                    if (index >= 0) {
                        TextButton(onClick = {
                            onChange(s.copy(timesMinutes = times.filterIndexed { i, _ -> i != index }))
                            editingTime = null
                        }) { Text("Remove") }
                    }
                    TextButton(onClick = { editingTime = null }) { Text("Cancel") }
                }
            },
        )
    }

    pickingDate?.let { mode ->
        val initialIso = if (mode == "start") s.startDate else null
        val initialMillis = (initialIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now())
            .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val state = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { pickingDate = null },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { millis ->
                        // The picker works in UTC midnights.
                        val iso = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString()
                        onChange(
                            if (mode == "start") {
                                s.copy(startDate = iso)
                            } else {
                                s.copy(dates = (s.dates + iso).distinct().sorted())
                            },
                        )
                    }
                    pickingDate = null
                }) { Text("Choose") }
            },
            dismissButton = { TextButton(onClick = { pickingDate = null }) { Text("Cancel") } },
        ) {
            DatePicker(state = state)
        }
    }
}

private fun formatIsoDate(iso: String): String =
    runCatching {
        LocalDate.parse(iso).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    }.getOrDefault(iso)

/** Today's slots, the next slot, and the missed tally, for routine detail. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SetTimesPanel(
    schedule: SetTimesSchedule,
    status: SetTimesStatus,
    nowMillis: Long,
    use24Hour: Boolean,
    onResetTally: () -> Unit,
) {
    val extended = LocalCadenceColors.current
    var confirmReset by remember { mutableStateOf(false) }

    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    val dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
    val dayEnd = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val evaluated = status.slots.filter { it.atMillis in dayStart until dayEnd }
    val lastEvaluated = status.slots.lastOrNull()?.atMillis ?: Long.MIN_VALUE
    val laterToday = SetTimesEngine.slotsBetween(schedule, nowMillis, dayEnd - 1).filter { it > lastEvaluated }
    val todaySlots: List<Pair<Long, SlotState>> =
        evaluated.map { it.atMillis to it.state } + laterToday.map { it to SlotState.UPCOMING }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Today", style = MaterialTheme.typography.titleSmall)
        if (todaySlots.isEmpty()) {
            Text("No slots today.", style = MaterialTheme.typography.bodyMedium)
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                todaySlots.forEach { (at, state) ->
                    val (bg, fg, label) = when (state) {
                        SlotState.DONE -> Triple(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer, "Done")
                        SlotState.MISSED -> Triple(extended.overdueContainer, extended.overdueContent, "Missed")
                        SlotState.DUE -> Triple(extended.dueSoonContainer, extended.dueSoonContent, "Due")
                        SlotState.UPCOMING -> Triple(extended.sectionSurface, MaterialTheme.colorScheme.onSurfaceVariant, "Upcoming")
                    }
                    SlotPill(TimeFormatters.formatClockTime(at, use24Hour), label, state == SlotState.DONE, bg, fg)
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Next slot", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                status.current?.let { TimeFormatters.formatDateTimeShort(it.atMillis, use24Hour) } ?: "None. All dates are past",
                fontWeight = FontWeight.SemiBold,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Missed", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    schedule.tallyResetAtMillis?.let { "Since reset ${TimeFormatters.formatDateTimeShort(it, use24Hour)}" }
                        ?: "Since the schedule was set",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                status.missedCount.toString(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (status.missedCount > 0) extended.overdueContent else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(end = 8.dp),
            )
            if (status.missedCount > 0) {
                OutlinedButton(onClick = { confirmReset = true }) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("Reset Tally", modifier = Modifier.padding(start = 4.dp))
                }
            }
        }
        Text(
            buildString {
                append("${status.doneCount} ${if (status.doneCount == 1) "slot" else "slots"} done in the same period")
                if (status.extraLogCount > 0) {
                    append(", plus ${status.extraLogCount} extra ${if (status.extraLogCount == 1) "log" else "logs"}")
                }
                append(".")
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset missed tally?") },
            text = { Text("The count goes back to 0. Slots missed from now on are counted again.") },
            confirmButton = {
                FilledTonalButton(onClick = {
                    onResetTally()
                    confirmReset = false
                }) { Text("Reset to 0") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SlotPill(time: String, label: String, done: Boolean, bg: Color, fg: Color) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = bg,
        contentColor = fg,
        border = if (bg == LocalCadenceColors.current.sectionSurface) BorderStroke(1.dp, LocalCadenceColors.current.cardBorder) else null,
        modifier = Modifier.semantics { contentDescription = "$time, $label" },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (done) Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(14.dp))
            Text(time, fontFamily = MonoFontFamily, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}
