package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.local.entity.EventLogEntity
import com.example.data.local.entity.RoutineEntity
import com.example.domain.engine.RoutineStats
import com.example.domain.engine.RoutineStatsEngine
import com.example.domain.engine.StatsLog
import com.example.domain.engine.StatsRange
import com.example.ui.theme.LocalCadenceColors
import com.example.ui.util.TimeFormatters
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private val WEEKDAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

private fun shortDate(millis: Long) = SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(millis))

private fun elapsed(millis: Long) = TimeFormatters.formatElapsedMillis(millis)

/** The Stats section of routine detail (docs/insights.md). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoutineStatsCard(
    routine: RoutineEntity,
    logs: List<EventLogEntity>,
    parentLogs: List<EventLogEntity>,
    shared: Boolean,
    nowMillis: Long,
    use24Hour: Boolean,
) {
    val extended = LocalCadenceColors.current
    var range by rememberSaveable { mutableStateOf(StatsRange.MONTH) }
    // Recompute when logs or settings change, or once a minute, not on every clock tick.
    val minute = nowMillis / 60_000L
    val stats = remember(routine, logs, parentLogs, shared, range, minute) {
        RoutineStatsEngine.compute(
            routine = routine,
            logs = logs.map { StatsLog(it.loggedAtMillis, it.loggedByName) },
            range = range,
            nowMillis = minute * 60_000L,
            parentLogMillis = parentLogs.map { it.loggedAtMillis },
            shared = shared,
        )
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = extended.cardSurface,
        border = BorderStroke(1.dp, extended.cardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Stats", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatsRange.entries.forEach { r ->
                    FilterChip(selected = range == r, onClick = { range = r }, label = { Text(r.label) })
                }
            }

            StatRow("Logs") {
                Text(stats.totalLogs.toString(), fontWeight = FontWeight.SemiBold)
                stats.trendPercent?.let {
                    Text(
                        "${if (it >= 0) "↑" else "↓"} ${abs(it)}% vs previous",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            CountChart(stats)

            StatRow("Streak") {
                Text("${stats.streak.current} ${if (stats.streak.current == 1) "day" else "days"}", fontWeight = FontWeight.SemiBold)
                Text("best ${stats.streak.best}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            stats.gaps?.let { g ->
                StatRow("Time between logs") {
                    Text("Typically ${elapsed(g.medianMillis)}", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Middle half ${elapsed(g.p25Millis)}–${elapsed(g.p75Millis)} · range ${elapsed(g.minMillis)}–${elapsed(g.maxMillis)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                    )
                }
            }

            stats.onTime?.let { o ->
                StatRow("On time") {
                    Text("${o.percent}%", fontWeight = FontWeight.SemiBold)
                    Text(
                        "${o.onTime} of ${o.eligible} within ${RoutineStatsEngine.ON_TIME_TOLERANCE_MINUTES}m of due" +
                            (o.medianLateMinutes?.let { " · typically ${it}m late otherwise" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                    )
                }
            }

            stats.missed?.let { m ->
                StatRow("Missed slots") {
                    Text("${m.missed} of ${m.slots} (${m.percent}%)", fontWeight = FontWeight.SemiBold)
                    if (m.worst.isNotEmpty()) {
                        Text(
                            "Most missed: " + m.worst.joinToString(", ") {
                                "${TimeFormatters.formatMinuteOfDay(it.minuteOfDay, use24Hour)} ${if (it.weekend) "weekends" else "weekdays"}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.End,
                        )
                    }
                }
            }

            stats.byMember?.takeIf { it.isNotEmpty() }?.let { members ->
                StatRow("Who logged") {
                    Text(members.joinToString(" · ") { "${it.name} ${it.count}" }, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
                }
            }

            Text("Time of day", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HeatMap(stats.heatmap, use24Hour)
        }
    }
}

@Composable
private fun StatRow(label: String, value: @Composable () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) { value() }
    }
}

/** Logs per day (or week) as bars; tap a bar for its count. */
@Composable
private fun CountChart(stats: RoutineStats) {
    val buckets = stats.buckets
    val max = maxOf(1, buckets.maxOfOrNull { it.count } ?: 0)
    val primary = MaterialTheme.colorScheme.primary
    val axis = MaterialTheme.colorScheme.outlineVariant
    var selected by remember(stats) { mutableStateOf<Int?>(null) }
    val unit = if (stats.bucketDays == 1) "day" else "week"

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(72.dp)
            .semantics { contentDescription = "Logs per $unit: " + buckets.joinToString(", ") { "${shortDate(it.startMillis)} ${it.count}" } }
            .pointerInput(buckets) {
                detectTapGestures { offset ->
                    val i = (offset.x / size.width * buckets.size).toInt().coerceIn(0, buckets.size - 1)
                    selected = if (selected == i) null else i
                }
            },
    ) {
        val gap = 2.dp.toPx()
        val barW = maxOf(1f, (size.width - gap * (buckets.size - 1)) / buckets.size)
        drawLine(axis, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), strokeWidth = 1f)
        buckets.forEachIndexed { i, b ->
            if (b.count == 0) return@forEachIndexed
            val h = maxOf(3.dp.toPx(), b.count.toFloat() / max * (size.height - 4.dp.toPx()))
            val x = i * (barW + gap)
            val r = minOf(4.dp.toPx(), barW / 2, h)
            // Rounded top, square base on the axis.
            val path = Path().apply {
                moveTo(x, size.height)
                lineTo(x, size.height - h + r)
                quadraticTo(x, size.height - h, x + r, size.height - h)
                lineTo(x + barW - r, size.height - h)
                quadraticTo(x + barW, size.height - h, x + barW, size.height - h + r)
                lineTo(x + barW, size.height)
                close()
            }
            drawPath(path, primary, alpha = if (selected == null || selected == i) 1f else 0.55f)
        }
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        val shown = selected?.let { buckets.getOrNull(it) }
        Text(
            shown?.let {
                (if (stats.bucketDays == 1) shortDate(it.startMillis) else "Week of ${shortDate(it.startMillis)}") +
                    ": ${it.count} ${if (it.count == 1) "log" else "logs"}"
            } ?: shortDate(stats.rangeStartMillis),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (shown == null) {
            Text("Today", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Weekday × hour counts, one hue light→dark; tap a cell for its count. */
@Composable
private fun HeatMap(heatmap: List<List<Int>>, use24Hour: Boolean) {
    val max = maxOf(1, heatmap.maxOf { it.maxOrNull() ?: 0 })
    val primary = MaterialTheme.colorScheme.primary
    val empty = LocalCadenceColors.current.sectionSurface
    val outline = MaterialTheme.colorScheme.onSurface
    var selected by remember(heatmap) { mutableStateOf<Pair<Int, Int>?>(null) }
    val busiest = heatmap.flatMapIndexed { d, row -> row.mapIndexed { h, n -> Triple(d, h, n) } }.maxByOrNull { it.third }

    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.Top) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(end = 4.dp)) {
            WEEKDAYS.forEach {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.height(12.dp))
            }
        }
        Column {
            Canvas(
                modifier = Modifier
                    .width((24 * 14 - 2).dp)
                    .height((7 * 14 - 2).dp)
                    .semantics {
                        contentDescription = busiest?.takeIf { it.third > 0 }
                            ?.let { "Busiest: ${WEEKDAYS[it.first]} around ${TimeFormatters.formatMinuteOfDay(it.second * 60, use24Hour)}" }
                            ?: "No logs in this period"
                    }
                    .pointerInput(heatmap) {
                        detectTapGestures { o ->
                            val step = 14.dp.toPx()
                            val cell = (o.y / step).toInt().coerceIn(0, 6) to (o.x / step).toInt().coerceIn(0, 23)
                            selected = if (selected == cell) null else cell
                        }
                    },
            ) {
                val cell = 12.dp.toPx()
                val step = 14.dp.toPx()
                heatmap.forEachIndexed { d, row ->
                    row.forEachIndexed { h, n ->
                        val topLeft = Offset(h * step, d * step)
                        if (n == 0) {
                            drawRoundRect(empty, topLeft, Size(cell, cell), CornerRadius(2.dp.toPx()))
                        } else {
                            drawRoundRect(primary, topLeft, Size(cell, cell), CornerRadius(2.dp.toPx()), alpha = 0.25f + 0.75f * n / max)
                        }
                        if (selected == d to h) {
                            drawRoundRect(outline, topLeft, Size(cell, cell), CornerRadius(2.dp.toPx()), style = Stroke(1.dp.toPx()))
                        }
                    }
                }
            }
            Row {
                listOf(0, 6, 12, 18).forEach { h ->
                    Text(
                        TimeFormatters.formatMinuteOfDay(h * 60, use24Hour),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width((6 * 14).dp),
                    )
                }
            }
        }
    }
    Text(
        selected?.let { (d, h) ->
            val n = heatmap[d][h]
            "${WEEKDAYS[d]}, ${TimeFormatters.formatMinuteOfDay(h * 60, use24Hour)}: $n ${if (n == 1) "log" else "logs"}"
        } ?: busiest?.takeIf { it.third > 0 }?.let { "Busiest: ${WEEKDAYS[it.first]} around ${TimeFormatters.formatMinuteOfDay(it.second * 60, use24Hour)}" }
            ?: "No logs in this period",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
