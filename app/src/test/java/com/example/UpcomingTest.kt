package com.example

import com.example.data.local.entity.ScheduleRuleType
import com.example.domain.engine.RoutineUrgency
import com.example.domain.engine.Upcoming
import com.example.domain.engine.UpcomingFields
import com.example.domain.engine.UpcomingGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** Same cases as web/tests/upcoming.test.ts. Local time: 2026-12-14 21:30. */
class UpcomingTest {
    private val zone = ZoneId.of("America/New_York")
    private fun at(d: Int, h: Int, m: Int = 0) =
        LocalDateTime.of(2026, 12, d, h, m).atZone(zone).toInstant().toEpochMilli()
    private val now = at(14, 21, 30)

    private fun f(
        due: Long? = null,
        urgency: RoutineUrgency = RoutineUrgency.ON_TRACK,
        active: Boolean = true,
        rule: ScheduleRuleType = ScheduleRuleType.AFTER_COMPLETION,
        name: String = "x",
    ) = UpcomingFields(due, urgency, active, rule, name)

    private fun g(x: UpcomingFields) = Upcoming.groupOf(x, now, zone)

    @Test fun oneGroupPerTimingExcludedRulesGetNone() {
        assertEquals(UpcomingGroup.OVERDUE, g(f(at(14, 21, 0), RoutineUrgency.OVERDUE)))
        assertEquals(UpcomingGroup.NEXT_HOUR, g(f(at(14, 22, 29))))
        assertEquals(UpcomingGroup.LATER_TODAY, g(f(at(14, 22, 30))))
        assertEquals(UpcomingGroup.LATER_TODAY, g(f(at(14, 23, 59))))
        assertEquals(UpcomingGroup.TOMORROW, g(f(at(15, 0, 0))))
        assertEquals(UpcomingGroup.LATER, g(f(at(16, 0, 0))))
        assertEquals(UpcomingGroup.WAITING, g(f(urgency = RoutineUrgency.WAITING_DEPENDENCY)))
        assertNull(g(f(at(15, 9), active = false)))
        assertNull(g(f(rule = ScheduleRuleType.MANUAL_ONLY, urgency = RoutineUrgency.ON_DEMAND)))
        assertNull(g(f(urgency = RoutineUrgency.PAUSED)))
    }

    @Test fun groupsInOrderSortedByDueWaitingByName() {
        val items = listOf(
            f(at(15, 9), name = "c"),
            f(at(14, 21, 50), name = "a"),
            f(urgency = RoutineUrgency.WAITING_DEPENDENCY, name = "zz"),
            f(at(14, 21, 40), name = "b"),
            f(urgency = RoutineUrgency.WAITING_DEPENDENCY, name = "aa"),
            f(at(14, 20), RoutineUrgency.OVERDUE, name = "old"),
        )
        val groups = Upcoming.group(items, now, zone) { it }
        assertEquals(
            listOf(
                UpcomingGroup.OVERDUE to listOf("old"),
                UpcomingGroup.NEXT_HOUR to listOf("b", "a"),
                UpcomingGroup.TOMORROW to listOf("c"),
                UpcomingGroup.WAITING to listOf("aa", "zz"),
            ),
            groups.map { (k, v) -> k to v.map { it.name } },
        )
    }
}
