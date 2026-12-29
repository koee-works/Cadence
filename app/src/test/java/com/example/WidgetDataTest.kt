package com.example

import com.example.data.local.entity.EventLogEntity
import com.example.data.local.entity.RoutineEntity
import com.example.data.local.entity.ScheduleRuleType
import com.example.domain.engine.RoutineUrgency
import com.example.ui.util.TimeFormatters
import com.example.widget.WidgetData
import com.example.widget.WidgetLog
import com.example.widget.WidgetRoutine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class WidgetDataTest {
    private val zone = ZoneId.systemDefault()
    private fun at(h: Int, m: Int = 0, d: Int = 14) = LocalDateTime.of(2026, 12, d, h, m).atZone(zone).toInstant().toEpochMilli()
    private val now = at(14, 0)

    private fun w(name: String, u: RoutineUrgency, due: Long? = null, today: Int = 0, waiting: String? = null) =
        WidgetRoutine(name.hashCode().toLong(), name, "schedule", 0L, u, due, today, waiting)

    @Test fun statusLinesUseAbsoluteTimes() {
        // Times through the app's own formatter, so the test doesn't depend on the machine's locale.
        fun clock(m: Long, h24: Boolean) = TimeFormatters.formatClockTime(m, h24)
        assertEquals("Overdue · was due ${clock(at(13, 30), false)}", WidgetData.statusLine(w("a", RoutineUrgency.OVERDUE, at(13, 30)), false))
        assertEquals("Due soon · ${clock(at(14, 10), true)}", WidgetData.statusLine(w("a", RoutineUrgency.DUE_SOON, at(14, 10)), true))
        assertEquals("Next · ${clock(at(17, 0), false)}", WidgetData.statusLine(w("a", RoutineUrgency.ON_TRACK, at(17, 0)), false))
        assertEquals("After Feeding", WidgetData.statusLine(w("a", RoutineUrgency.WAITING_DEPENDENCY, waiting = "Feeding"), false))
        assertEquals("On-Demand · 2× today", WidgetData.statusLine(w("a", RoutineUrgency.ON_DEMAND, today = 2), false))
        assertEquals("Paused", WidgetData.statusLine(w("a", RoutineUrgency.PAUSED), false))
    }

    @Test fun todayOrderMatchesTheTodayScreen() {
        val list = listOf(
            w("paused", RoutineUrgency.PAUSED),
            w("later", RoutineUrgency.ON_TRACK, at(18)),
            w("soon", RoutineUrgency.DUE_SOON, at(14, 10)),
            w("demand", RoutineUrgency.ON_DEMAND),
            w("overdue", RoutineUrgency.OVERDUE, at(13)),
            w("next", RoutineUrgency.ON_TRACK, at(16)),
        )
        assertEquals(listOf("overdue", "soon", "next", "later", "demand", "paused"), WidgetData.todayOrder(list).map { it.name })
    }

    @Test fun hourStripTakesEachHoursLatestLog() {
        // Newest first, as the snapshot keeps them.
        val logs = listOf(WidgetLog(at(9, 40), "b", 2L), WidgetLog(at(9, 10), "a", 1L), WidgetLog(at(7, 5), "c", 3L))
        val hours = WidgetData.hourColors(logs, zone)
        assertEquals(2L, hours[9])
        assertEquals(3L, hours[7])
        assertNull(hours[8])
        assertEquals(24, hours.size)
    }

    private fun routine(id: Long, profile: Long, due: Long?) = RoutineEntity(
        id = id, profileId = profile, name = "R$id", colorArgb = 0L, ruleType = ScheduleRuleType.AFTER_COMPLETION,
        intervalMinutes = 60, nextDueAtMillis = due,
    )

    private fun log(routineId: Long, profile: Long, atMillis: Long) = EventLogEntity(
        profileId = profile, routineId = routineId, routineNameSnapshot = "R$routineId", routineIconSnapshot = "schedule",
        routineColorArgb = 0L, loggedAtMillis = atMillis,
    )

    @Test fun snapshotKeepsTheActiveProfileAndToday() {
        val s = WidgetData.build(
            routines = listOf(routine(1, 1, at(15)), routine(2, 2, at(15)), routine(3, 1, at(13))),
            logs = listOf(log(1, 1, at(9)), log(1, 1, at(23, d = 13)), log(2, 2, at(10))),
            activeProfileId = 1, profileName = "Home", use24Hour = false, now = now, zone = zone,
        )
        assertEquals(listOf(3L, 1L), s.routines.map { it.id }) // overdue first; profile 2 left out
        assertEquals(3, s.routinesById.size) // the one-routine widget can show any profile
        assertEquals(1, s.todayLogs.size) // yesterday's and the other profile's logs left out
        assertEquals(1, s.routinesById[1L]!!.todayCount)
    }

    @Test fun refreshesAtTheNextStatusChange() {
        val s = WidgetData.build(listOf(routine(1, 1, at(14, 50))), emptyList(), 1, "", false, now, zone)
        // Due 14:50 → "due soon" from 14:30, sooner than the 30-minute fallback (14:30 too) or 14:50.
        assertEquals(at(14, 30), WidgetData.nextRefreshMillis(s, zone))
        val far = WidgetData.build(listOf(routine(1, 1, at(20))), emptyList(), 1, "", false, now, zone)
        assertEquals(now + 30 * 60_000L, WidgetData.nextRefreshMillis(far, zone))
    }
}
