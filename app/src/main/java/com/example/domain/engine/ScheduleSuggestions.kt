package com.example.domain.engine

import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** A suggestion to move one At Set Times time to when it's actually done. */
data class TimeSuggestion(
    /** Stable key for "Not now": routine + the time it would move. */
    val key: String,
    val fromMinutes: Int,
    val toMinutes: Int,
    /** Logs that completed this time's slots in the lookback. */
    val matched: Int,
    /** Of those, logged within 15 min of the suggested time. */
    val around: Int,
    /** Days between the first and last matched log. */
    val spanDays: Int,
)

/**
 * Smart schedule suggestions (docs/insights.md, step 2). A port of
 * web/src/engine/scheduleSuggestions.ts; keep them in step (shared cases in
 * ScheduleSuggestionsTest.kt and scheduleSuggestions.test.ts).
 */
object ScheduleSuggestions {
    const val LOOKBACK_DAYS = 60
    const val MIN_MATCHED_LOGS = 10
    const val MIN_SPAN_DAYS = 14
    const val MIN_SHIFT_MINUTES = 15
    const val MAX_SPREAD_MINUTES = 45
    const val EDIT_COOLDOWN_DAYS = 14
    const val DISMISS_DAYS = 30
    private const val AROUND_MINUTES = 15
    private const val MINUTE = 60_000L
    private const val DAY = 86_400_000L

    private fun round5(m: Double) = ((m / 5).roundToInt()) * 5
    private fun wrap(m: Int) = ((m % 1440) + 1440) % 1440

    fun suggestSetTimes(
        routineKey: String,
        schedule: SetTimesSchedule,
        createdAtMillis: Long,
        logMillis: List<Long>,
        nowMillis: Long,
        dismissed: Map<String, Long> = emptyMap(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<TimeSuggestion> {
        if (nowMillis - schedule.editedAtMillis < EDIT_COOLDOWN_DAYS * DAY) return emptyList()
        val anchor = maxOf(createdAtMillis, schedule.editedAtMillis, nowMillis - LOOKBACK_DAYS * DAY)
        val status = SetTimesEngine.evaluate(schedule, logMillis, anchor, nowMillis, zone)

        // Each completed slot: how far its log was from the slot's time, by the slot's time of day.
        val byTime = mutableMapOf<Int, MutableList<Pair<Long, Long>>>() // offset minutes, log time
        for (slot in status.slots) {
            val logged = slot.loggedAtMillis ?: continue
            if (slot.state != SlotState.DONE) continue
            val z = Instant.ofEpochMilli(slot.atMillis).atZone(zone)
            val offset = ((logged - slot.atMillis).toDouble() / MINUTE).roundToLong()
            byTime.getOrPut(z.hour * 60 + z.minute) { mutableListOf() } += offset to logged
        }

        val times = schedule.timesMinutes.distinct().sorted()
        val out = mutableListOf<TimeSuggestion>()
        for (from in times) {
            val entries = byTime[from].orEmpty()
            if (entries.size < MIN_MATCHED_LOGS) continue
            val ats = entries.map { it.second }
            val spanDays = ((ats.max() - ats.min()) / DAY).toInt()
            if (spanDays < MIN_SPAN_DAYS) continue
            val sorted = entries.map { it.first }.sorted()
            if (RoutineStatsEngine.percentile(sorted, 0.75) - RoutineStatsEngine.percentile(sorted, 0.25) > MAX_SPREAD_MINUTES) continue
            val shift = round5(RoutineStatsEngine.percentile(sorted, 0.5))
            if (abs(shift) < MIN_SHIFT_MINUTES) continue
            val to = wrap(from + shift)
            // Don't land on or cross another of the routine's times.
            if (times.any { it != from && (it == to || (from < it) != (to < it)) }) continue
            val key = "$routineKey:$from"
            if ((dismissed[key] ?: 0L) > nowMillis) continue
            out += TimeSuggestion(
                key = key,
                fromMinutes = from,
                toMinutes = to,
                matched = entries.size,
                around = sorted.count { abs(it - shift) <= AROUND_MINUTES },
                spanDays = spanDays,
            )
        }
        return out
    }

    /** The schedule with a suggestion applied. */
    fun apply(schedule: SetTimesSchedule, s: TimeSuggestion): SetTimesSchedule =
        schedule.copy(timesMinutes = schedule.timesMinutes.map { if (it == s.fromMinutes) s.toMinutes else it }.distinct().sorted())
}
