package com.example

import com.example.data.local.entity.AlertQuality
import com.example.data.local.entity.RoutineEntity
import com.example.data.local.entity.ScheduleRuleType
import com.example.domain.engine.RoutineScheduleEngine
import com.example.notifications.ReminderReceiver
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** Mirrors the "reminders" test in web/tests/cadence.test.ts. */
class ReminderTimingTest {
    // The quiet-hours rule reads the device zone, so these tests do too.
    private val zone = ZoneId.systemDefault()
    private fun at(d: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, d, h, m).atZone(zone).toInstant().toEpochMilli()

    private fun trigger(
        due: Long,
        offset: Int = 0,
        snoozed: Boolean = false,
        quality: AlertQuality = AlertQuality.STANDARD_NOTIFICATION,
        quiet: Boolean = false,
    ) = RoutineScheduleEngine.computeReminderTriggerMillis(due, offset, snoozed, quality, quiet, 22 * 60, 7 * 60)

    @Test fun ownLeadAsIsSnoozeAtItsEndQuietHoursSpareAlarmsAndSnoozes() {
        // "At due" really is at due, whatever the Settings default.
        assertEquals(at(14, 14), trigger(at(14, 14)))
        assertEquals(at(14, 13, 50), trigger(at(14, 14), offset = 10))
        // A snooze rings when it ends, not lead minutes before.
        assertEquals(at(14, 14), trigger(at(14, 14), offset = 10, snoozed = true))
        // Quiet hours 22:00–07:00: Standard and Silent at 23:30 wait until 07:00 …
        assertEquals(at(15, 7), trigger(at(14, 23, 30), quiet = true))
        assertEquals(at(15, 7), trigger(at(14, 23, 30), quality = AlertQuality.SILENT_NOTIFICATION, quiet = true))
        // … an alarm, or a snooze, rings on time.
        assertEquals(at(14, 23, 30), trigger(at(14, 23, 30), quality = AlertQuality.ALARM, quiet = true))
        assertEquals(at(14, 23, 30), trigger(at(14, 23, 30), snoozed = true, quiet = true))
    }

    private fun routine(custom: String = "", notes: String = "", offset: Int = 0, snoozed: Long? = null) = RoutineEntity(
        name = "Feeding",
        colorArgb = 0L,
        ruleType = ScheduleRuleType.AFTER_COMPLETION,
        intervalMinutes = 180,
        notes = notes,
        customReminderText = custom,
        reminderOffsetMinutes = offset,
        snoozedUntilMillis = snoozed,
    )

    @Test fun reminderBodyPrefersCustomThenNotesThenTiming() {
        assertEquals("Warm the bottle", ReminderReceiver.reminderBody(routine(custom = "Warm the bottle", notes = "x")))
        assertEquals("Left side first", ReminderReceiver.reminderBody(routine(notes = "Left side first")))
        assertEquals("Time for Feeding", ReminderReceiver.reminderBody(routine()))
        assertEquals("Feeding is due in 10 min", ReminderReceiver.reminderBody(routine(offset = 10)))
        assertEquals("Time for Feeding", ReminderReceiver.reminderBody(routine(offset = 10, snoozed = 1L)))
    }
}
