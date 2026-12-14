package com.example.ui.util

import com.example.data.local.entity.EventLogEntity
import com.example.data.local.entity.TagEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object TimeFormatters {

    fun formatCountdown(
        dueAtMillis: Long,
        nowMillis: Long,
        showSeconds: Boolean,
    ): String {
        val diff = dueAtMillis - nowMillis
        val absSeconds = abs(diff) / 1000L
        val hours = absSeconds / 3600L
        val minutes = (absSeconds % 3600L) / 60L
        val seconds = absSeconds % 60L

        val span = when {
            hours > 0 && showSeconds -> String.format(Locale.US, "%dh %02dm %02ds", hours, minutes, seconds)
            hours > 0 -> String.format(Locale.US, "%dh %02dm", hours, minutes)
            minutes > 0 && showSeconds -> String.format(Locale.US, "%dm %02ds", minutes, seconds)
            minutes > 0 -> "${minutes}m"
            showSeconds -> "${seconds}s"
            else -> "<1m"
        }

        return if (diff < 0) "Overdue $span" else span
    }

    fun formatCompactMonoTimer(
        dueAtMillis: Long,
        nowMillis: Long,
        showSeconds: Boolean,
    ): String {
        val diff = dueAtMillis - nowMillis
        val absSeconds = abs(diff) / 1000L
        val hours = absSeconds / 3600L
        val minutes = (absSeconds % 3600L) / 60L
        val seconds = absSeconds % 60L
        val prefix = if (diff < 0) "+" else ""
        return if (showSeconds) {
            String.format(Locale.US, "%s%02d:%02d:%02d", prefix, hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%s%02d:%02d", prefix, hours, minutes)
        }
    }

    fun formatDurationMinutes(totalMinutes: Int): String {
        val safe = totalMinutes.coerceAtLeast(0)
        val h = safe / 60
        val m = safe % 60
        return when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }

    fun formatElapsedMillis(elapsedMillis: Long): String {
        val mins = (elapsedMillis / 60_000L).toInt().coerceAtLeast(0)
        return formatDurationMinutes(mins)
    }

    fun formatRelativeAgo(pastMillis: Long, nowMillis: Long): String {
        val diffMins = ((nowMillis - pastMillis) / 60_000L).toInt()
        return when {
            diffMins < 1 -> "Just now"
            diffMins < 60 -> "${diffMins}m ago"
            else -> "${formatDurationMinutes(diffMins)} ago"
        }
    }

    fun formatClockTime(millis: Long, use24Hour: Boolean): String {
        val pattern = if (use24Hour) "HH:mm" else "h:mm a"
        return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(millis))
    }

    /** "Dec 14, 11:00 AM". */
    fun formatDateTimeShort(millis: Long, use24Hour: Boolean): String =
        "${SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(millis))}, ${formatClockTime(millis, use24Hour)}"

    fun formatMinuteOfDay(minuteOfDay: Int, use24Hour: Boolean): String {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, (minuteOfDay / 60).coerceIn(0, 23))
            set(Calendar.MINUTE, (minuteOfDay % 60).coerceIn(0, 59))
        }
        return formatClockTime(cal.timeInMillis, use24Hour)
    }

    fun dayRangeMillis(dayOffset: Int): Pair<Long, Long> {
        val cal = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, dayOffset)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis
        cal.add(Calendar.DAY_OF_YEAR, 1)
        val end = cal.timeInMillis
        return start to end
    }

    fun formatDayLabel(dayOffset: Int): String {
        return when (dayOffset) {
            0 -> "Today"
            -1 -> "Yesterday"
            else -> {
                val (start, _) = dayRangeMillis(dayOffset)
                SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(start))
            }
        }
    }

    fun formatDayRibbonParts(dayOffset: Int): Pair<String, String> {
        val (start, _) = dayRangeMillis(dayOffset)
        val date = Date(start)
        val top = when (dayOffset) {
            0 -> "Today"
            -1 -> "Yest"
            else -> SimpleDateFormat("EEE", Locale.getDefault()).format(date)
        }
        val bottom = SimpleDateFormat("d", Locale.getDefault()).format(date)
        return top to bottom
    }

    fun formatHourLabel(hourOfDay: Int, use24Hour: Boolean): String {
        val safeHour = hourOfDay.coerceIn(0, 23)
        return if (use24Hour) {
            String.format(Locale.US, "%02d:00", safeHour)
        } else {
            when {
                safeHour == 0 -> "12 AM"
                safeHour < 12 -> "$safeHour AM"
                safeHour == 12 -> "12 PM"
                else -> "${safeHour - 12} PM"
            }
        }
    }

    fun hourAndMinute(millis: Long): Pair<Int, Int> {
        val cal = Calendar.getInstance().apply { timeInMillis = millis }
        return cal.get(Calendar.HOUR_OF_DAY) to cal.get(Calendar.MINUTE)
    }

    fun localDateKey(millis: Long): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = millis }
        return cal.get(Calendar.YEAR) * 1000L + cal.get(Calendar.DAY_OF_YEAR)
    }

    fun buildShareSummaryText(
        dayLabel: String,
        logs: List<EventLogEntity>,
        tagsById: Map<Long, TagEntity>,
        use24Hour: Boolean,
    ): String {
        if (logs.isEmpty()) return "Cadence Daily Summary ($dayLabel): No events logged."
        val sb = StringBuilder()
        sb.appendLine("Cadence Daily Summary — $dayLabel")
        sb.appendLine("Total events logged: ${logs.size}")
        sb.appendLine()

        val byRoutine = logs.groupBy { it.routineNameSnapshot }
        sb.appendLine("By Routine:")
        byRoutine.forEach { (name, items) ->
            sb.appendLine("• $name: ${items.size}x")
        }

        val tagCounts = mutableMapOf<String, Int>()
        logs.forEach { log ->
            log.tagIdsCsv.split(",")
                .mapNotNull { it.trim().toLongOrNull() }
                .forEach { tid ->
                    val tName = tagsById[tid]?.name ?: return@forEach
                    tagCounts[tName] = (tagCounts[tName] ?: 0) + 1
                }
        }
        if (tagCounts.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("By Tag:")
            tagCounts.forEach { (tagName, count) ->
                sb.appendLine("• #$tagName: $count")
            }
        }

        sb.appendLine()
        sb.appendLine("Timeline:")
        logs.sortedBy { it.loggedAtMillis }.forEach { log ->
            val time = formatClockTime(log.loggedAtMillis, use24Hour)
            val gap = log.elapsedSincePreviousMillis?.let { " (+${formatElapsedMillis(it)})" } ?: ""
            val notePart = if (log.note.isNotBlank()) " — ${log.note}" else ""
            sb.appendLine("[$time] ${log.routineNameSnapshot}$gap$notePart")
        }
        return sb.toString().trim()
    }
}
