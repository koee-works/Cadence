package com.example

import com.example.data.local.entity.RoutineEntity
import com.example.data.local.entity.ScheduleRuleType
import com.example.domain.engine.RoutineScheduleEngine
import com.example.domain.engine.RoutineUrgency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class RoutineScheduleEngineTest {

    @Test
    fun afterCompletion_startsExactIntervalFromLoggedTime() {
        val routine = RoutineEntity(
            id = 1L,
            name = "Feeding",
            colorArgb = 0xFF2B5B4E,
            ruleType = ScheduleRuleType.AFTER_COMPLETION,
            intervalMinutes = 180,
        )
        val loggedAt = 1_700_000_000_000L
        val nextDue = RoutineScheduleEngine.computeNextDueAfterLog(routine, loggedAt)
        assertEquals(loggedAt + 180 * 60_000L, nextDue)
    }

    @Test
    fun afterDependency_clearsOwnTimerAfterLog_andParentCompletionTriggersChild() {
        val child = RoutineEntity(
            id = 2L,
            name = "Gentle Wipe",
            colorArgb = 0xFF357A8C,
            ruleType = ScheduleRuleType.AFTER_DEPENDENCY,
            dependsOnRoutineId = 1L,
            dependencyDelayMinutes = 10,
        )
        val loggedAt = 1_700_000_000_000L

        // Once child B itself is completed, it waits for prerequisite A again
        assertNull(RoutineScheduleEngine.computeNextDueAfterLog(child, loggedAt))
        assertEquals(RoutineUrgency.WAITING_DEPENDENCY, RoutineScheduleEngine.evaluateUrgency(child, loggedAt))

        // When prerequisite A completes, child B starts its 10m timer
        val triggeredDue = RoutineScheduleEngine.computeDependencyTriggeredDue(child, loggedAt)
        assertEquals(loggedAt + 10 * 60_000L, triggeredDue)
    }

    @Test
    fun dailyLoop_picksNextWindowSlotOrWrapsToTomorrow() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 8, 10, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val nextSlot = RoutineScheduleEngine.computeNextDailyLoopOccurrence(
            referenceMillis = cal.timeInMillis,
            intervalMinutes = 240, // 8:00, 12:00, 16:00, 20:00
            windowStartMinutes = 8 * 60,
            windowEndMinutes = 20 * 60,
        )
        val nextCal = Calendar.getInstance().apply { timeInMillis = nextSlot }
        assertEquals(12, nextCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, nextCal.get(Calendar.MINUTE))

        // Past end window wraps to next day's 8:00 AM
        cal.set(Calendar.HOUR_OF_DAY, 21)
        val wrapped = RoutineScheduleEngine.computeNextDailyLoopOccurrence(
            referenceMillis = cal.timeInMillis,
            intervalMinutes = 240,
            windowStartMinutes = 8 * 60,
            windowEndMinutes = 20 * 60,
        )
        val wrappedCal = Calendar.getInstance().apply { timeInMillis = wrapped }
        assertEquals(9, wrappedCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(8, wrappedCal.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun quietHours_defersLateNightTriggerToMorningEnd() {
        val lateNight = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 8, 23, 15, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val deferred = RoutineScheduleEngine.deferOutOfQuietHours(
            triggerMillis = lateNight.timeInMillis,
            quietStartMinutes = 22 * 60,
            quietEndMinutes = 7 * 60,
        )
        val deferredCal = Calendar.getInstance().apply { timeInMillis = deferred }
        assertTrue(deferred > lateNight.timeInMillis)
        assertNotNull(deferred)
        assertEquals(7, deferredCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, deferredCal.get(Calendar.MINUTE))
    }
}
