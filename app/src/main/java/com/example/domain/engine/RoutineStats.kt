package com.example.domain.engine

import com.example.data.local.entity.RoutineEntity
import com.example.data.local.entity.ScheduleRuleType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Routine stats for the routine detail Stats section (docs/insights.md). A port of
 * web/src/engine/routineStats.ts; keep them in step (shared cases in RoutineStatsTest.kt and
 * routineStats.test.ts). Medians and percentiles rather than averages, so one forgotten log
 * doesn't skew the numbers.
 */
enum class StatsRange(val days: Int?, val label: String) {
    WEEK(7, "7 days"),
    MONTH(30, "30 days"),
    QUARTER(90, "90 days"),
    ALL(null, "All"),
}

data class StatsLog(val loggedAtMillis: Long, val loggedByName: String? = null)

data class CountBucket(val startMillis: Long, val count: Int)

data class HistogramBucket(val fromMillis: Long, val toMillis: Long, val count: Int)

data class GapStats(
    val count: Int,
    val medianMillis: Long,
    val p25Millis: Long,
    val p75Millis: Long,
    val minMillis: Long,
    val maxMillis: Long,
    val histogram: List<HistogramBucket>,
)

data class OnTimeStats(val eligible: Int, val onTime: Int, val percent: Int, val medianLateMinutes: Int?)

data class MissedSlotGroup(val minuteOfDay: Int, val weekend: Boolean, val missed: Int)

data class MissedStats(val slots: Int, val missed: Int, val percent: Int, val worst: List<MissedSlotGroup>)

data class Streak(val current: Int, val best: Int)

data class MemberCount(val name: String, val count: Int)

data class RoutineStats(
    val rangeStartMillis: Long,
    val rangeEndMillis: Long,
    val totalLogs: Int,
    /** Logs per day (per week when the range is longer than 90 days). */
    val buckets: List<CountBucket>,
    val bucketDays: Int,
    /** % change vs the previous period of the same length; null when it can't be compared. */
    val trendPercent: Int?,
    val gaps: GapStats?,
    /** [weekday Mon=0..Sun=6][hour 0..23] log counts. */
    val heatmap: List<List<Int>>,
    val onTime: OnTimeStats?,
    val missed: MissedStats?,
    val streak: Streak,
    val byMember: List<MemberCount>?,
)

object RoutineStatsEngine {
    /** A log this close after its due time still counts as on time. */
    const val ON_TIME_TOLERANCE_MINUTES = 5
    private const val MINUTE = 60_000L

    /** Linear-interpolated percentile of sorted values (p in 0..1). */
    fun percentile(sorted: List<Long>, p: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val idx = (sorted.size - 1) * p
        val lo = floor(idx).toInt()
        val hi = ceil(idx).toInt()
        return sorted[lo] + (sorted[hi] - sorted[lo]) * (idx - lo)
    }

    private fun day(millis: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    private fun startOf(date: LocalDate, zone: ZoneId): Long = date.atStartOfDay(zone).toInstant().toEpochMilli()

    /** Days with at least one log: the run ending today (or yesterday) and the best run. */
    fun computeStreak(logMillis: List<Long>, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Streak {
        val days = logMillis.filter { it <= nowMillis }.map { day(it, zone) }.distinct().sorted()
        if (days.isEmpty()) return Streak(0, 0)
        var best = 1
        var run = 1
        for (i in 1 until days.size) {
            run = if (days[i - 1].plusDays(1) == days[i]) run + 1 else 1
            best = maxOf(best, run)
        }
        val today = day(nowMillis, zone)
        val last = days.last()
        val current = if (last == today || last == today.minusDays(1)) run else 0
        return Streak(current, best)
    }

    private fun gapStats(sortedLogs: List<Long>): GapStats? {
        val gaps = (1 until sortedLogs.size).map { sortedLogs[it] - sortedLogs[it - 1] }
        if (gaps.isEmpty()) return null
        val sorted = gaps.sorted()
        val min = sorted.first()
        val max = sorted.last()
        val bucketCount = minOf(8, maxOf(1, sorted.size))
        val width = maxOf(1.0, (max - min).toDouble() / bucketCount)
        val counts = IntArray(bucketCount)
        for (g in sorted) counts[minOf(bucketCount - 1, floor((g - min) / width).toInt())]++
        val histogram = (0 until bucketCount).map { i ->
            HistogramBucket(
                fromMillis = (min + i * width).roundToLong(),
                toMillis = if (i == bucketCount - 1) max else (min + (i + 1) * width).roundToLong(),
                count = counts[i],
            )
        }
        return GapStats(
            count = gaps.size,
            medianMillis = percentile(sorted, 0.5).roundToLong(),
            p25Millis = percentile(sorted, 0.25).roundToLong(),
            p75Millis = percentile(sorted, 0.75).roundToLong(),
            minMillis = min,
            maxMillis = max,
            histogram = histogram,
        )
    }

    private fun onTimeFromLateness(lateness: List<Long>): OnTimeStats? {
        if (lateness.isEmpty()) return null
        val tolerance = ON_TIME_TOLERANCE_MINUTES * MINUTE
        val late = lateness.filter { it > tolerance }.sorted()
        val onTime = lateness.size - late.size
        return OnTimeStats(
            eligible = lateness.size,
            onTime = onTime,
            percent = (onTime * 100.0 / lateness.size).roundToInt(),
            medianLateMinutes = if (late.isEmpty()) null else (percentile(late, 0.5) / MINUTE).roundToInt(),
        )
    }

    /** Lateness of each log in range against the due time it had, using current settings. */
    private fun lateness(
        routine: RoutineEntity,
        allSorted: List<Long>,
        parentLogMillis: List<Long>,
        from: Long,
        to: Long,
    ): List<Long>? {
        val out = mutableListOf<Long>()
        when (routine.ruleType) {
            ScheduleRuleType.AFTER_COMPLETION -> for (i in 1 until allSorted.size) {
                if (allSorted[i] !in from..to) continue
                out += allSorted[i] - (allSorted[i - 1] + routine.intervalMinutes.coerceAtLeast(1) * MINUTE)
            }
            ScheduleRuleType.DAILY_LOOP -> for (i in 1 until allSorted.size) {
                if (allSorted[i] !in from..to) continue
                val due = RoutineScheduleEngine.computeNextDailyLoopOccurrence(
                    referenceMillis = allSorted[i - 1],
                    intervalMinutes = routine.intervalMinutes,
                    windowStartMinutes = routine.loopWindowStartMinutes,
                    windowEndMinutes = routine.loopWindowEndMinutes,
                )
                out += allSorted[i] - due
            }
            ScheduleRuleType.AFTER_DEPENDENCY -> {
                val parents = parentLogMillis.sorted()
                var p = -1
                var lastUsedParent = -1
                for (t in allSorted) {
                    while (p + 1 < parents.size && parents[p + 1] <= t) p++
                    // Each prerequisite log starts one due time; later logs before the next one have none.
                    if (p < 0 || p == lastUsedParent) continue
                    lastUsedParent = p
                    if (t !in from..to) continue
                    out += t - (parents[p] + routine.dependencyDelayMinutes.coerceAtLeast(0) * MINUTE)
                }
            }
            else -> return null
        }
        return out
    }

    fun compute(
        routine: RoutineEntity,
        logs: List<StatsLog>,
        range: StatsRange,
        nowMillis: Long,
        parentLogMillis: List<Long> = emptyList(),
        shared: Boolean = false,
        zone: ZoneId = ZoneId.systemDefault(),
    ): RoutineStats {
        val allSorted = logs.map { it.loggedAtMillis }.filter { it <= nowMillis }.sorted()
        val today = day(nowMillis, zone)
        val rangeEndDay = today.plusDays(1)
        val rangeStartDay = range.days?.let { today.minusDays((it - 1).toLong()) }
            ?: day(minOf(allSorted.firstOrNull() ?: nowMillis, nowMillis), zone)
        val rangeStart = startOf(rangeStartDay, zone)
        val rangeEnd = startOf(rangeEndDay, zone)
        val inRange = allSorted.filter { it >= rangeStart && it < rangeEnd }
        val inRangeLogs = logs.filter { it.loggedAtMillis >= rangeStart && it.loggedAtMillis < rangeEnd }

        val spanDays = ChronoUnit.DAYS.between(rangeStartDay, rangeEndDay)
        val bucketDays = if (spanDays > 90) 7 else 1
        val bucketStarts = generateSequence(rangeStartDay) { it.plusDays(bucketDays.toLong()) }
            .takeWhile { it.isBefore(rangeEndDay) }
            .map { startOf(it, zone) }
            .toList()
        val counts = IntArray(bucketStarts.size)
        var bi = 0
        for (t in inRange) {
            while (bi + 1 < bucketStarts.size && bucketStarts[bi + 1] <= t) bi++
            counts[bi]++
        }
        val buckets = bucketStarts.mapIndexed { i, s -> CountBucket(s, counts[i]) }

        var trendPercent: Int? = null
        if (range.days != null) {
            val prevStartDay = rangeStartDay.minusDays(range.days.toLong())
            val prevStart = startOf(prevStartDay, zone)
            val previous = allSorted.count { it >= prevStart && it < rangeStart }
            val firstLog = allSorted.firstOrNull()
            // Only compare when logging started by the previous period's first day.
            if (previous > 0 && firstLog != null && firstLog < startOf(prevStartDay.plusDays(1), zone)) {
                trendPercent = ((inRange.size - previous) * 100.0 / previous).roundToInt()
            }
        }

        val heatmap = List(7) { IntArray(24) }
        for (t in inRange) {
            val z = Instant.ofEpochMilli(t).atZone(zone)
            heatmap[z.dayOfWeek.value - 1][z.hour]++
        }

        var onTime: OnTimeStats? = null
        var missed: MissedStats? = null
        val schedule = if (routine.ruleType == ScheduleRuleType.SET_TIMES) routine.setTimesSchedule() else null
        if (schedule != null) {
            // History, not the tally: count from the schedule's last change, not from a tally reset.
            val anchor = maxOf(rangeStart, routine.createdAtMillis, schedule.editedAtMillis)
            val status = SetTimesEngine.evaluate(schedule, allSorted, anchor, nowMillis, zone)
            val past = status.slots.filter { it.state == SlotState.DONE || it.state == SlotState.MISSED }
            val done = past.filter { it.state == SlotState.DONE }
            onTime = onTimeFromLateness(done.map { (it.loggedAtMillis ?: it.atMillis) - it.atMillis })
            val missedSlots = past.filter { it.state == SlotState.MISSED }
            val groups = missedSlots
                .map {
                    val z = Instant.ofEpochMilli(it.atMillis).atZone(zone)
                    z.hour * 60 + z.minute to (z.dayOfWeek.value >= 6)
                }
                .groupingBy { it }
                .eachCount()
            missed = if (past.isEmpty()) {
                null
            } else {
                MissedStats(
                    slots = past.size,
                    missed = missedSlots.size,
                    percent = (missedSlots.size * 100.0 / past.size).roundToInt(),
                    worst = groups.entries
                        .filter { it.value >= 2 }
                        .map { MissedSlotGroup(it.key.first, it.key.second, it.value) }
                        .sortedWith(compareBy({ -it.missed }, { it.minuteOfDay }))
                        .take(3),
                )
            }
        } else {
            onTime = lateness(routine, allSorted, parentLogMillis, rangeStart, rangeEnd - 1)?.let(::onTimeFromLateness)
        }

        val byMember = if (shared && inRangeLogs.isNotEmpty()) {
            inRangeLogs.groupingBy { it.loggedByName?.trim()?.ifEmpty { null } ?: "Unknown" }
                .eachCount()
                .map { MemberCount(it.key, it.value) }
                .sortedWith(compareBy({ -it.count }, { it.name }))
        } else {
            null
        }

        return RoutineStats(
            rangeStartMillis = rangeStart,
            rangeEndMillis = rangeEnd,
            totalLogs = inRange.size,
            buckets = buckets,
            bucketDays = bucketDays,
            trendPercent = trendPercent,
            gaps = gapStats(inRange),
            heatmap = heatmap.map { it.toList() },
            onTime = onTime,
            missed = missed,
            streak = computeStreak(allSorted, nowMillis, zone),
            byMember = byMember,
        )
    }
}
