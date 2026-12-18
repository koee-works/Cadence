package com.example.domain.engine

import com.example.data.local.entity.RoutineEntity
import com.example.data.local.entity.ScheduleRuleType
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class SuggestionKind { SET_TIME, INTERVAL, LOOP_START, DELAY }

/** A suggested change to a routine's schedule, with its evidence. */
data class TimeSuggestion(
    /** Stable key for "Not now": routine + what it would change. */
    val key: String,
    val kind: SuggestionKind,
    /** Current value: minute of day (SET_TIME, LOOP_START) or minutes (INTERVAL, DELAY). */
    val fromMinutes: Int,
    val toMinutes: Int,
    /** Samples behind it: logs, gaps, days or chains. */
    val matched: Int,
    /** Of those, within the "around" tolerance of the suggested value. */
    val around: Int,
    /** Days between the first and last sample. */
    val spanDays: Int,
)

/**
 * What the Suggested Timing row in a routine's details shows: the suggestions, or why there
 * are none right now. Mirrors TimingStatus in scheduleSuggestions.ts.
 */
/** What a candidate's samples are: logs (At Set Times), gaps between logs, days with a first log, or logs after the prerequisite. */
enum class SampleUnit { LOGS, GAPS, DAYS, CHAINS }

sealed interface TimingStatus {
    data class Suggestions(val suggestions: List<TimeSuggestion>) : TimingStatus
    /** On-Demand: no schedule to tune. */
    data object NoSchedule : TimingStatus
    data object Paused : TimingStatus
    /** Shared profile, and this person isn't its owner. */
    data object OwnerOnly : TimingStatus
    /** The schedule was changed recently; suggestions resume at [untilMillis]. */
    data class Cooldown(val untilMillis: Long) : TimingStatus
    /** Every suggestion was hidden with "Hide for 30 Days"; the first comes back at [untilMillis]. */
    data class Hidden(val untilMillis: Long, val keys: List<String>) : TimingStatus
    /** Not enough evidence yet: best progress towards MIN_MATCHED_LOGS over MIN_SPAN_DAYS. */
    data class Collecting(val samples: Int, val spanDays: Int, val unit: SampleUnit) : TimingStatus
    /** Enough logs, but the timing varies too much to pick one value. */
    data object Varies : TimingStatus
    /** Enough logs, and the schedule already fits them. */
    data object Matches : TimingStatus
}

/**
 * Smart schedule suggestions (docs/insights.md, step 2) for every rule with a schedule. A port
 * of web/src/engine/scheduleSuggestions.ts; keep them in step (shared cases in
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
    private const val MAX_GAP_INTERVALS = 2.5
    private const val MINUTE = 60_000L
    private const val DAY = 86_400_000L

    private data class Sample(val value: Double, val at: Long)
    private data class Shift(val to: Int, val matched: Int, val around: Int, val spanDays: Int)

    /** Why one candidate (one time, the interval, the start, the delay) gave no suggestion. */
    private sealed interface Outcome {
        data class Few(val matched: Int, val spanDays: Int, val unit: SampleUnit) : Outcome
        data object Spread : Outcome
        data object Fits : Outcome
    }

    private fun roundTo(m: Double, step: Int) = (m / step).roundToInt() * step
    private fun wrap(m: Int) = ((m % 1440) + 1440) % 1440

    /** The common test: enough samples over enough days, consistent, far enough from [current]. */
    private fun shift(
        samples: List<Sample>,
        current: Int,
        step: Int,
        minShift: Int,
        relativeSpread: Boolean = false,
        aroundTolerance: (Int) -> Int = { AROUND_MINUTES },
        unit: SampleUnit,
        trace: MutableList<Outcome>,
    ): Shift? {
        val ats = samples.map { it.at }
        val spanDays = if (ats.isEmpty()) 0 else ((ats.max() - ats.min()) / DAY).toInt()
        if (samples.size < MIN_MATCHED_LOGS || spanDays < MIN_SPAN_DAYS) {
            trace += Outcome.Few(samples.size, spanDays, unit)
            return null
        }
        val sorted = samples.map { it.value }.sorted()
        val median = percentile(sorted, 0.5)
        val spreadLimit = if (relativeSpread) maxOf(MAX_SPREAD_MINUTES.toDouble(), median / 2) else MAX_SPREAD_MINUTES.toDouble()
        if (percentile(sorted, 0.75) - percentile(sorted, 0.25) > spreadLimit) {
            trace += Outcome.Spread
            return null
        }
        val to = roundTo(median, step)
        if (abs(to - current) < minShift) {
            trace += Outcome.Fits
            return null
        }
        val tolerance = aroundTolerance(to)
        return Shift(to, sorted.size, sorted.count { abs(it - to) <= tolerance }, spanDays)
    }

    private fun percentile(sorted: List<Double>, p: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val idx = (sorted.size - 1) * p
        val lo = kotlin.math.floor(idx).toInt()
        val hi = kotlin.math.ceil(idx).toInt()
        return sorted[lo] + (sorted[hi] - sorted[lo]) * (idx - lo)
    }

    private fun minuteOfDay(millis: Long, zone: ZoneId) =
        Instant.ofEpochMilli(millis).atZone(zone).let { it.hour * 60 + it.minute }

    private fun dayOf(millis: Long, zone: ZoneId) = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    private fun setTimeSuggestions(routine: RoutineEntity, schedule: SetTimesSchedule, logs: List<Long>, from: Long, now: Long, zone: ZoneId, trace: MutableList<Outcome>): List<TimeSuggestion> {
        val status = SetTimesEngine.evaluate(schedule, logs, from, now, zone)
        // Each completed slot: how far its log was from the slot's time, by the slot's time of day.
        val byTime = mutableMapOf<Int, MutableList<Sample>>()
        for (slot in status.slots) {
            val logged = slot.loggedAtMillis ?: continue
            if (slot.state != SlotState.DONE) continue
            val offset = ((logged - slot.atMillis).toDouble() / MINUTE).roundToLong().toDouble()
            byTime.getOrPut(minuteOfDay(slot.atMillis, zone)) { mutableListOf() } += Sample(offset, logged)
        }
        val times = schedule.timesMinutes.distinct().sorted()
        return times.mapNotNull { t ->
            val s = shift(byTime[t].orEmpty(), 0, 5, MIN_SHIFT_MINUTES, unit = SampleUnit.LOGS, trace = trace) ?: return@mapNotNull null
            val to = wrap(t + s.to)
            // Don't land on or cross another of the routine's times.
            if (times.any { it != t && (it == to || (t < it) != (to < it)) }) {
                trace += Outcome.Fits
                return@mapNotNull null
            }
            // Keys for this kind stay `uuid:minute`, as when only At Set Times had suggestions.
            TimeSuggestion("${routine.syncUuid}:$t", SuggestionKind.SET_TIME, t, to, s.matched, s.around, s.spanDays)
        }
    }

    private fun intervalSuggestion(routine: RoutineEntity, logs: List<Long>, sameDayOnly: Boolean, minimum: Int, zone: ZoneId, trace: MutableList<Outcome>): TimeSuggestion? {
        val current = routine.intervalMinutes.coerceAtLeast(1)
        val samples = mutableListOf<Sample>()
        for (i in 1 until logs.size) {
            if (sameDayOnly && dayOf(logs[i], zone) != dayOf(logs[i - 1], zone)) continue
            val gap = (logs[i] - logs[i - 1]).toDouble() / MINUTE
            if (gap > current * MAX_GAP_INTERVALS) continue
            samples += Sample(gap, logs[i])
        }
        val median = if (samples.isEmpty()) current.toDouble() else percentile(samples.map { it.value }.sorted(), 0.5)
        val s = shift(
            samples,
            current,
            step = if (median < 120) 5 else 15,
            minShift = maxOf(MIN_SHIFT_MINUTES, (current * 0.1).roundToInt()),
            relativeSpread = true,
            aroundTolerance = { maxOf(AROUND_MINUTES, (it * 0.1).roundToInt()) },
            unit = SampleUnit.GAPS,
            trace = trace,
        ) ?: return null
        if (s.to < minimum) {
            trace += Outcome.Fits
            return null
        }
        return TimeSuggestion("${routine.syncUuid}:INTERVAL", SuggestionKind.INTERVAL, current, s.to, s.matched, s.around, s.spanDays)
    }

    private fun loopStartSuggestion(routine: RoutineEntity, logs: List<Long>, zone: ZoneId, trace: MutableList<Outcome>): TimeSuggestion? {
        val firstByDay = linkedMapOf<java.time.LocalDate, Long>()
        for (t in logs) firstByDay.putIfAbsent(dayOf(t, zone), t)
        val samples = firstByDay.values.map { Sample(minuteOfDay(it, zone).toDouble(), it) }
        val s = shift(samples, routine.loopWindowStartMinutes, 5, MIN_SHIFT_MINUTES, unit = SampleUnit.DAYS, trace = trace) ?: return null
        // Keep at least one interval inside the window.
        if (s.to + maxOf(15, routine.intervalMinutes) > routine.loopWindowEndMinutes) {
            trace += Outcome.Fits
            return null
        }
        return TimeSuggestion("${routine.syncUuid}:LOOP_START", SuggestionKind.LOOP_START, routine.loopWindowStartMinutes, s.to, s.matched, s.around, s.spanDays)
    }

    private fun delaySuggestion(routine: RoutineEntity, logs: List<Long>, parentLogMillis: List<Long>, from: Long, trace: MutableList<Outcome>): TimeSuggestion? {
        val parents = parentLogMillis.filter { it >= from }.sorted()
        // Each prerequisite log and the first log after it, before the next prerequisite log.
        val samples = mutableListOf<Sample>()
        var li = 0
        for (p in parents.indices) {
            while (li < logs.size && logs[li] < parents[p]) li++
            if (li >= logs.size) break
            val next = parents.getOrNull(p + 1) ?: Long.MAX_VALUE
            if (logs[li] < next) samples += Sample((logs[li] - parents[p]).toDouble() / MINUTE, logs[li])
        }
        val current = routine.dependencyDelayMinutes.coerceAtLeast(0)
        val s = shift(samples, current, 5, MIN_SHIFT_MINUTES, unit = SampleUnit.CHAINS, trace = trace) ?: return null
        return TimeSuggestion("${routine.syncUuid}:DELAY", SuggestionKind.DELAY, current, s.to.coerceAtLeast(0), s.matched, s.around, s.spanDays)
    }

    private class Evaluation(
        /** Qualifying suggestions, before "Hide for 30 Days" is applied. */
        val all: List<TimeSuggestion>,
        val trace: List<Outcome>,
        /** Set when a recent schedule edit holds suggestions back. */
        val cooldownUntilMillis: Long?,
    )

    private fun evaluate(
        routine: RoutineEntity,
        logMillis: List<Long>,
        nowMillis: Long,
        parentLogMillis: List<Long>,
        scheduleEditedAtMillis: Long?,
        zone: ZoneId,
    ): Evaluation {
        val schedule = if (routine.ruleType == ScheduleRuleType.SET_TIMES) routine.setTimesSchedule() else null
        val edited = maxOf(schedule?.editedAtMillis ?: 0L, scheduleEditedAtMillis ?: 0L)
        if (nowMillis - edited < EDIT_COOLDOWN_DAYS * DAY) {
            return Evaluation(emptyList(), emptyList(), edited + EDIT_COOLDOWN_DAYS * DAY)
        }
        val from = maxOf(routine.createdAtMillis, edited, nowMillis - LOOKBACK_DAYS * DAY)
        val logs = logMillis.filter { it in from..nowMillis }.sorted()
        val trace = mutableListOf<Outcome>()
        val all = when (routine.ruleType) {
            ScheduleRuleType.SET_TIMES -> schedule?.let { setTimeSuggestions(routine, it, logs, from, nowMillis, zone, trace) }.orEmpty()
            ScheduleRuleType.AFTER_COMPLETION -> listOfNotNull(intervalSuggestion(routine, logs, false, 5, zone, trace))
            ScheduleRuleType.DAILY_LOOP -> listOfNotNull(
                loopStartSuggestion(routine, logs, zone, trace),
                intervalSuggestion(routine, logs, true, 15, zone, trace),
            )
            ScheduleRuleType.AFTER_DEPENDENCY -> listOfNotNull(delaySuggestion(routine, logs, parentLogMillis, from, trace))
            ScheduleRuleType.MANUAL_ONLY -> emptyList()
        }
        return Evaluation(all, trace, null)
    }

    /** Suggestions for a routine. Empty when none qualify. */
    fun suggestForRoutine(
        routine: RoutineEntity,
        logMillis: List<Long>,
        nowMillis: Long,
        parentLogMillis: List<Long> = emptyList(),
        dismissed: Map<String, Long> = emptyMap(),
        /** When this device last changed the routine's schedule (rules other than At Set Times). */
        scheduleEditedAtMillis: Long? = null,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<TimeSuggestion> =
        evaluate(routine, logMillis, nowMillis, parentLogMillis, scheduleEditedAtMillis, zone)
            .all.filter { (dismissed[it.key] ?: 0L) <= nowMillis }

    /** The Suggested Timing row's content: suggestions, or why there are none right now. */
    fun timingStatus(
        routine: RoutineEntity,
        logMillis: List<Long>,
        nowMillis: Long,
        isOwner: Boolean,
        parentLogMillis: List<Long> = emptyList(),
        dismissed: Map<String, Long> = emptyMap(),
        scheduleEditedAtMillis: Long? = null,
        zone: ZoneId = ZoneId.systemDefault(),
    ): TimingStatus {
        if (routine.ruleType == ScheduleRuleType.MANUAL_ONLY) return TimingStatus.NoSchedule
        if (!routine.isActive) return TimingStatus.Paused
        if (!isOwner) return TimingStatus.OwnerOnly
        val e = evaluate(routine, logMillis, nowMillis, parentLogMillis, scheduleEditedAtMillis, zone)
        e.cooldownUntilMillis?.let { return TimingStatus.Cooldown(it) }
        val shown = e.all.filter { (dismissed[it.key] ?: 0L) <= nowMillis }
        if (shown.isNotEmpty()) return TimingStatus.Suggestions(shown)
        if (e.all.isNotEmpty()) {
            return TimingStatus.Hidden(e.all.minOf { dismissed[it.key] ?: 0L }, e.all.map { it.key })
        }
        val few = e.trace.filterIsInstance<Outcome.Few>()
        if (few.size == e.trace.size) {
            // Nothing traced (e.g. no times set yet) counts as no evidence.
            val best = few.maxByOrNull { it.matched }
            val fallback = when (routine.ruleType) {
                ScheduleRuleType.AFTER_COMPLETION, ScheduleRuleType.DAILY_LOOP -> SampleUnit.GAPS
                ScheduleRuleType.AFTER_DEPENDENCY -> SampleUnit.CHAINS
                else -> SampleUnit.LOGS
            }
            return TimingStatus.Collecting(best?.matched ?: 0, best?.spanDays ?: 0, best?.unit ?: fallback)
        }
        if (e.trace.any { it is Outcome.Spread }) return TimingStatus.Varies
        return TimingStatus.Matches
    }

    /** The At Set Times schedule with a SET_TIME suggestion applied. */
    fun apply(schedule: SetTimesSchedule, s: TimeSuggestion): SetTimesSchedule =
        schedule.copy(timesMinutes = schedule.timesMinutes.map { if (it == s.fromMinutes) s.toMinutes else it }.distinct().sorted())

    /** The routine with an INTERVAL, LOOP_START or DELAY suggestion applied (fields only). */
    fun apply(routine: RoutineEntity, s: TimeSuggestion): RoutineEntity = when (s.kind) {
        SuggestionKind.INTERVAL -> routine.copy(intervalMinutes = s.toMinutes)
        SuggestionKind.LOOP_START -> routine.copy(loopWindowStartMinutes = s.toMinutes)
        SuggestionKind.DELAY -> routine.copy(dependencyDelayMinutes = s.toMinutes)
        SuggestionKind.SET_TIME -> routine
    }
}
