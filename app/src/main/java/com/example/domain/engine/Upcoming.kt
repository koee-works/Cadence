package com.example.domain.engine

import com.example.data.local.entity.ScheduleRuleType
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * The Summary page's Upcoming timeline: every occurrence expected in the next 24 hours,
 * assuming each one is logged on time (an overdue one is assumed logged now).
 * Mirrors web/src/engine/upcoming.ts.
 */
enum class OccurrenceStatus(val label: String) {
    /** Its current due time has passed. */
    OVERDUE("Overdue"),
    /** Its current due time: what the dashboard shows now. */
    NEXT("Next"),
    /** Expected later, if the ones before it are logged on time. */
    PROJECTED("Projected"),
}

data class UpcomingRoutine(
    val id: Long,
    val ruleType: ScheduleRuleType,
    val isActive: Boolean,
    val urgency: RoutineUrgency,
    /** The current due time, as the dashboard has it. */
    val dueMillis: Long?,
    val intervalMinutes: Int,
    val loopWindowStartMinutes: Int,
    val loopWindowEndMinutes: Int,
    val setTimes: SetTimesSchedule?,
    val dependsOnId: Long?,
    val dependencyDelayMinutes: Int,
)

data class Occurrence(val routineId: Long, val atMillis: Long, val status: OccurrenceStatus)

/** One row of the timeline: the overdue row (hourStartMillis null) or a clock hour. */
data class UpcomingHour(val hourStartMillis: Long?, val occurrences: List<Occurrence>, val startsNewDay: Boolean)

object Upcoming {
    const val HORIZON_MS = 24 * 3_600_000L
    /** A 1-minute interval would otherwise fill the day; nobody needs more than this per routine. */
    const val MAX_PER_ROUTINE = 48
    private const val MINUTE = 60_000L

    private fun eligible(r: UpcomingRoutine) =
        r.isActive && r.ruleType != ScheduleRuleType.MANUAL_ONLY &&
            r.urgency != RoutineUrgency.ON_DEMAND && r.urgency != RoutineUrgency.PAUSED

    /** The occurrence after one logged at [at], by the routine's own rule. */
    private fun step(r: UpcomingRoutine, at: Long, zone: ZoneId): Long? = when (r.ruleType) {
        ScheduleRuleType.AFTER_COMPLETION -> at + r.intervalMinutes.coerceAtLeast(1) * MINUTE
        ScheduleRuleType.DAILY_LOOP -> RoutineScheduleEngine.computeNextDailyLoopOccurrence(
            at, r.intervalMinutes.coerceAtLeast(15), r.loopWindowStartMinutes, r.loopWindowEndMinutes,
        )
        ScheduleRuleType.SET_TIMES -> r.setTimes?.let { SetTimesEngine.nextSlotAfter(it, at, zone) }
        else -> null
    }

    fun project(routines: List<UpcomingRoutine>, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): List<Occurrence> {
        val horizon = nowMillis + HORIZON_MS
        val byRoutine = linkedMapOf<Long, MutableList<Occurrence>>()
        fun push(o: Occurrence) {
            val list = byRoutine.getOrPut(o.routineId) { mutableListOf() }
            if (list.size < MAX_PER_ROUTINE) list += o
        }

        // The routine's current due time; returns where its own repeats count from.
        fun current(r: UpcomingRoutine): Long? {
            val due = r.dueMillis ?: return null
            if (due > horizon) return null
            val overdue = due < nowMillis
            push(Occurrence(r.id, due, if (overdue) OccurrenceStatus.OVERDUE else OccurrenceStatus.NEXT))
            // At Set Times keeps its calendar: repeats are the slots after now. Others count
            // from when the current one is logged: on time, or now if it's already overdue.
            if (r.ruleType == ScheduleRuleType.SET_TIMES) return maxOf(due, nowMillis)
            return if (overdue) nowMillis else due
        }

        val eligibleRoutines = routines.filter(::eligible)
        for (r in eligibleRoutines) {
            if (r.ruleType == ScheduleRuleType.AFTER_DEPENDENCY) continue
            var cursor = current(r)
            while (cursor != null) {
                val next = step(r, cursor, zone) ?: break
                if (next > horizon || (byRoutine[r.id]?.size ?: 0) >= MAX_PER_ROUTINE) break
                push(Occurrence(r.id, next, OccurrenceStatus.PROJECTED))
                cursor = next
            }
        }

        // After Another Routine: a delay after each of the prerequisite's occurrences. Resolved
        // in passes so a chain (A → B → C) fills in; five passes covers any sensible chain.
        val dependents = eligibleRoutines.filter { it.ruleType == ScheduleRuleType.AFTER_DEPENDENCY }
        val done = mutableSetOf<Long>()
        repeat(5) {
            for (r in dependents) {
                if (r.id in done) continue
                val parent = routines.firstOrNull { it.id == r.dependsOnId }
                if (parent != null && parent.ruleType == ScheduleRuleType.AFTER_DEPENDENCY && eligible(parent) &&
                    parent.id !in done
                ) continue
                current(r)
                val delay = r.dependencyDelayMinutes.coerceAtLeast(0) * MINUTE
                for (p in byRoutine[r.dependsOnId].orEmpty().toList()) {
                    val at = (if (p.status == OccurrenceStatus.OVERDUE) nowMillis else p.atMillis) + delay
                    if (at > horizon) break
                    push(Occurrence(r.id, at, OccurrenceStatus.PROJECTED))
                }
                done += r.id
            }
        }

        return byRoutine.values.flatten().sortedWith(compareBy({ it.atMillis }, { it.routineId }))
    }

    /** Overdue first, then each hour with something in it, plus the current hour. */
    fun hours(occurrences: List<Occurrence>, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): List<UpcomingHour> {
        fun startOfHour(m: Long) = Instant.ofEpochMilli(m).atZone(zone).truncatedTo(ChronoUnit.HOURS).toInstant().toEpochMilli()
        val rows = mutableListOf<UpcomingHour>()
        val overdue = occurrences.filter { it.status == OccurrenceStatus.OVERDUE }
        if (overdue.isNotEmpty()) rows += UpcomingHour(null, overdue, false)
        val byHour = sortedMapOf(startOfHour(nowMillis) to mutableListOf<Occurrence>())
        occurrences.filter { it.status != OccurrenceStatus.OVERDUE }
            .forEach { byHour.getOrPut(startOfHour(it.atMillis)) { mutableListOf() } += it }
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        var crossed = false
        for ((h, list) in byHour) {
            val newDay = !crossed && Instant.ofEpochMilli(h).atZone(zone).toLocalDate() != today
            if (newDay) crossed = true
            rows += UpcomingHour(h, list, newDay)
        }
        return rows
    }
}
