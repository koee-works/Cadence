package com.example

import com.example.data.local.entity.ScheduleRuleType
import com.example.domain.engine.OccurrenceStatus
import com.example.domain.engine.RoutineUrgency
import com.example.domain.engine.SetTimesSchedule
import com.example.domain.engine.Upcoming
import com.example.domain.engine.UpcomingRoutine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Same cases as web/tests/upcoming.test.ts. Local time: 2026-12-14 21:30. */
class UpcomingTest {
    // The daily-loop engine reads the device zone, so these tests do too.
    private val zone = ZoneId.systemDefault()
    private fun at(d: Int, h: Int, m: Int = 0) =
        LocalDateTime.of(2026, 12, d, h, m).atZone(zone).toInstant().toEpochMilli()
    private val now = at(14, 21, 30)

    private fun r(
        id: Long = 1,
        rule: ScheduleRuleType = ScheduleRuleType.AFTER_COMPLETION,
        active: Boolean = true,
        urgency: RoutineUrgency = RoutineUrgency.ON_TRACK,
        due: Long? = null,
        interval: Int = 180,
        start: Int = 0,
        end: Int = 1439,
        setTimes: SetTimesSchedule? = null,
        parent: Long? = null,
        delay: Int = 0,
    ) = UpcomingRoutine(id, rule, active, urgency, due, interval, start, end, setTimes, parent, delay)

    private fun times(o: List<com.example.domain.engine.Occurrence>) = o.map {
        val t = Instant.ofEpochMilli(it.atMillis).atZone(zone)
        "${t.dayOfMonth} ${t.hour}:${"%02d".format(t.minute)}"
    }

    @Test fun intervalRepeatsEvery3hForADayFirstIsNext() {
        val o = Upcoming.project(listOf(r(due = at(14, 22))), now, zone)
        assertEquals(listOf("14 22:00", "15 1:00", "15 4:00", "15 7:00", "15 10:00", "15 13:00", "15 16:00", "15 19:00"), times(o))
        assertEquals(listOf(OccurrenceStatus.NEXT) + List(7) { OccurrenceStatus.PROJECTED }, o.map { it.status })
    }

    @Test fun overdueCountsTheNextOneFromNow() {
        val o = Upcoming.project(listOf(r(due = at(14, 20), urgency = RoutineUrgency.OVERDUE, interval = 600)), now, zone)
        assertEquals(listOf("14 20:00", "15 7:30", "15 17:30"), times(o))
        assertEquals(OccurrenceStatus.OVERDUE, o[0].status)
    }

    @Test fun dailyLoopStaysInsideItsWindow() {
        val o = Upcoming.project(listOf(r(rule = ScheduleRuleType.DAILY_LOOP, due = at(15, 8), interval = 240, start = 8 * 60, end = 20 * 60)), now, zone)
        assertEquals(listOf("15 8:00", "15 12:00", "15 16:00", "15 20:00"), times(o))
    }

    @Test fun atSetTimesFollowsItsSlots() {
        val o = Upcoming.project(listOf(r(rule = ScheduleRuleType.SET_TIMES, due = at(15, 8), setTimes = SetTimesSchedule(timesMinutes = listOf(8 * 60, 20 * 60)))), now, zone)
        assertEquals(listOf("15 8:00", "15 20:00"), times(o))
    }

    @Test fun afterAnotherRoutineFollowsEachPrerequisiteTime() {
        val o = Upcoming.project(
            listOf(
                r(id = 1, due = at(14, 22), interval = 480),
                r(id = 2, rule = ScheduleRuleType.AFTER_DEPENDENCY, urgency = RoutineUrgency.WAITING_DEPENDENCY, parent = 1, delay = 15),
                r(id = 3, rule = ScheduleRuleType.AFTER_DEPENDENCY, urgency = RoutineUrgency.WAITING_DEPENDENCY, parent = 2, delay = 5),
            ),
            now, zone,
        )
        assertEquals(listOf("14 22:15", "15 6:15", "15 14:15"), times(o.filter { it.routineId == 2L }))
        assertEquals(listOf("14 22:20", "15 6:20", "15 14:20"), times(o.filter { it.routineId == 3L }))
    }

    @Test fun excludedRulesTheCapAndTheHourLayout() {
        assertTrue(Upcoming.project(listOf(r(due = at(15, 9), active = false)), now, zone).isEmpty())
        assertTrue(Upcoming.project(listOf(r(rule = ScheduleRuleType.MANUAL_ONLY, urgency = RoutineUrgency.ON_DEMAND)), now, zone).isEmpty())
        assertEquals(48, Upcoming.project(listOf(r(due = at(14, 21, 31), interval = 1)), now, zone).size)

        val o = Upcoming.project(listOf(r(due = at(14, 21), urgency = RoutineUrgency.OVERDUE, interval = 120)), now, zone)
        val hours = Upcoming.hours(o, now, zone)
        assertNull(hours[0].hourStartMillis)
        assertEquals(at(14, 21), hours[1].hourStartMillis)
        assertTrue(hours[1].occurrences.isEmpty())
        assertEquals(at(14, 23), hours[2].hourStartMillis)
        assertEquals(at(15, 1), hours.first { it.startsNewDay }.hourStartMillis)
    }
}
