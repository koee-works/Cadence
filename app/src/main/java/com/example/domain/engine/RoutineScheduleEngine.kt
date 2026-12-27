package com.example.domain.engine

import com.example.data.local.entity.AlertQuality

import com.example.data.local.entity.RoutineEntity
import com.example.data.local.entity.ScheduleRuleType
import java.util.Calendar

enum class RoutineUrgency {
    OVERDUE,
    DUE_SOON,
    ON_TRACK,
    WAITING_DEPENDENCY,
    ON_DEMAND,
    PAUSED,
}

object RoutineScheduleEngine {

    private const val MILLIS_PER_MINUTE = 60_000L

    fun computeNextDueAfterLog(
        routine: RoutineEntity,
        loggedAtMillis: Long,
    ): Long? {
        if (!routine.isActive) return null
        return when (routine.ruleType) {
            ScheduleRuleType.AFTER_COMPLETION -> {
                val interval = routine.intervalMinutes.coerceAtLeast(1)
                loggedAtMillis + interval * MILLIS_PER_MINUTE
            }
            ScheduleRuleType.DAILY_LOOP -> {
                computeNextDailyLoopOccurrence(
                    referenceMillis = loggedAtMillis,
                    intervalMinutes = routine.intervalMinutes.coerceAtLeast(15),
                    windowStartMinutes = routine.loopWindowStartMinutes.coerceIn(0, 1439),
                    windowEndMinutes = routine.loopWindowEndMinutes.coerceIn(0, 1439),
                )
            }
            ScheduleRuleType.AFTER_DEPENDENCY -> {
                // Once completed, it awaits the next completion of its prerequisite routine.
                null
            }
            ScheduleRuleType.MANUAL_ONLY -> null
            // Needs the routine's logs: CadenceRepository.refreshSetTimesDue works it out.
            ScheduleRuleType.SET_TIMES -> null
        }
    }

    fun computeInitialNextDue(
        routine: RoutineEntity,
        nowMillis: Long,
    ): Long? {
        if (!routine.isActive) return null
        return when (routine.ruleType) {
            ScheduleRuleType.AFTER_COMPLETION -> {
                nowMillis + routine.intervalMinutes.coerceAtLeast(1) * MILLIS_PER_MINUTE
            }
            ScheduleRuleType.DAILY_LOOP -> {
                computeNextDailyLoopOccurrence(
                    referenceMillis = nowMillis,
                    intervalMinutes = routine.intervalMinutes.coerceAtLeast(15),
                    windowStartMinutes = routine.loopWindowStartMinutes.coerceIn(0, 1439),
                    windowEndMinutes = routine.loopWindowEndMinutes.coerceIn(0, 1439),
                )
            }
            ScheduleRuleType.AFTER_DEPENDENCY -> null
            ScheduleRuleType.MANUAL_ONLY -> null
            ScheduleRuleType.SET_TIMES -> routine.setTimesSchedule()?.let { SetTimesEngine.nextSlotAfter(it, nowMillis) }
        }
    }

    fun computeDependencyTriggeredDue(
        dependentRoutine: RoutineEntity,
        parentLoggedAtMillis: Long,
    ): Long? {
        if (!dependentRoutine.isActive || dependentRoutine.ruleType != ScheduleRuleType.AFTER_DEPENDENCY) {
            return null
        }
        val delay = dependentRoutine.dependencyDelayMinutes.coerceAtLeast(0)
        return parentLoggedAtMillis + delay * MILLIS_PER_MINUTE
    }

    fun computeNextDailyLoopOccurrence(
        referenceMillis: Long,
        intervalMinutes: Int,
        windowStartMinutes: Int,
        windowEndMinutes: Int,
    ): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = referenceMillis }
        val currentMinuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val effectiveEnd = if (windowEndMinutes > windowStartMinutes) windowEndMinutes else 23 * 60 + 59

        var candidateMinute = windowStartMinutes
        while (candidateMinute <= effectiveEnd) {
            if (candidateMinute > currentMinuteOfDay) {
                return minuteOfDayOnSameOrNextDay(referenceMillis, candidateMinute, addDays = 0)
            }
            candidateMinute += intervalMinutes
        }
        return minuteOfDayOnSameOrNextDay(referenceMillis, windowStartMinutes, addDays = 1)
    }

    private fun minuteOfDayOnSameOrNextDay(
        baseMillis: Long,
        minuteOfDay: Int,
        addDays: Int,
    ): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = baseMillis
            add(Calendar.DAY_OF_YEAR, addDays)
            set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
            set(Calendar.MINUTE, minuteOfDay % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun evaluateUrgency(
        routine: RoutineEntity,
        nowMillis: Long,
    ): RoutineUrgency {
        if (!routine.isActive) return RoutineUrgency.PAUSED
        val effectiveDue = routine.snoozedUntilMillis ?: routine.nextDueAtMillis
        return when {
            effectiveDue == null && routine.ruleType == ScheduleRuleType.AFTER_DEPENDENCY ->
                RoutineUrgency.WAITING_DEPENDENCY
            effectiveDue == null -> RoutineUrgency.ON_DEMAND
            effectiveDue <= nowMillis -> RoutineUrgency.OVERDUE
            effectiveDue - nowMillis <= 20 * MILLIS_PER_MINUTE -> RoutineUrgency.DUE_SOON
            else -> RoutineUrgency.ON_TRACK
        }
    }

    fun computeProgressFraction(
        routine: RoutineEntity,
        nowMillis: Long,
    ): Float {
        val effectiveDue = routine.snoozedUntilMillis ?: routine.nextDueAtMillis ?: return 0f
        val start = routine.lastLoggedAtMillis ?: routine.createdAtMillis
        val total = (effectiveDue - start).coerceAtLeast(1L)
        val elapsed = (nowMillis - start).coerceIn(0L, total)
        return (elapsed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    }

    /**
     * When a routine's reminder fires. Mirrors computeReminderTriggerMillis in the web engine.
     *
     * - The routine's own lead time is used as-is: 0 means at the due time. (The Settings
     *   default only pre-fills new routines; it used to override 0, so "At due" rang early.)
     * - A snooze rings when it ends: no lead.
     * - Quiet hours hold Silent and Standard reminders until they end. Alarms, and snoozes the
     *   person just asked for, ring anyway.
     */
    fun computeReminderTriggerMillis(
        dueAtMillis: Long,
        offsetMinutes: Int,
        snoozed: Boolean,
        alertQuality: AlertQuality,
        quietHoursEnabled: Boolean,
        quietStartMinutes: Int,
        quietEndMinutes: Int,
    ): Long {
        val lead = if (snoozed) 0 else offsetMinutes.coerceAtLeast(0)
        val trigger = dueAtMillis - lead * MILLIS_PER_MINUTE
        return if (quietHoursEnabled && !snoozed && alertQuality != AlertQuality.ALARM) {
            deferOutOfQuietHours(trigger, quietStartMinutes, quietEndMinutes)
        } else {
            trigger
        }
    }

    /** The reminder time for a routine as it stands, or null when it has nothing due. */
    fun reminderTriggerFor(
        routine: RoutineEntity,
        quietHoursEnabled: Boolean,
        quietStartMinutes: Int,
        quietEndMinutes: Int,
    ): Long? {
        val due = routine.snoozedUntilMillis ?: routine.nextDueAtMillis ?: return null
        return computeReminderTriggerMillis(
            dueAtMillis = due,
            offsetMinutes = routine.reminderOffsetMinutes,
            snoozed = routine.snoozedUntilMillis != null,
            alertQuality = routine.alertQuality,
            quietHoursEnabled = quietHoursEnabled,
            quietStartMinutes = quietStartMinutes,
            quietEndMinutes = quietEndMinutes,
        )
    }

    fun deferOutOfQuietHours(
        triggerMillis: Long,
        quietStartMinutes: Int,
        quietEndMinutes: Int,
    ): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = triggerMillis }
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val inQuiet = if (quietStartMinutes > quietEndMinutes) {
            minuteOfDay >= quietStartMinutes || minuteOfDay < quietEndMinutes
        } else if (quietStartMinutes < quietEndMinutes) {
            minuteOfDay in quietStartMinutes until quietEndMinutes
        } else {
            false
        }
        if (!inQuiet) return triggerMillis

        val addDay = if (quietStartMinutes > quietEndMinutes && minuteOfDay >= quietStartMinutes) 1 else 0
        return minuteOfDayOnSameOrNextDay(triggerMillis, quietEndMinutes, addDays = addDay)
    }
}
