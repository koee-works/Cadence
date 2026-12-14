package com.example

import com.example.data.local.entity.ScheduleRuleType
import com.example.data.sync.BackupJsonCodec
import com.example.data.sync.CadenceSyncSnapshot
import com.example.data.sync.SyncConflictResolver
import com.example.data.sync.SyncRoutineRecord
import com.example.domain.engine.SchedulePattern
import com.example.domain.engine.SetTimesEngine
import com.example.domain.engine.SetTimesSchedule
import com.example.domain.engine.SlotState
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Mirrors web/tests/setTimesSchedule.test.ts. Keep the cases in step. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SetTimesScheduleTest {
    private val zone = ZoneId.of("America/New_York")
    private val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    private fun at(y: Int, mo: Int, d: Int, h: Int = 0, mi: Int = 0): Long =
        LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

    private fun hm(millis: Long?): String = Instant.ofEpochMilli(millis!!).atZone(zone).format(fmt)
    private fun date(iso: String) = LocalDate.parse(iso)

    private fun slots(s: SetTimesSchedule, from: Long, to: Long) = SetTimesEngine.slotsBetween(s, from, to, zone).map(::hm)
    private fun next(s: SetTimesSchedule, after: Long) = SetTimesEngine.nextSlotAfter(s, after, zone)
    private fun deadline(s: SetTimesSchedule, slot: Long) = hm(SetTimesEngine.slotDeadline(s, slot, zone))
    private fun eval(s: SetTimesSchedule, logs: List<Long>, anchor: Long, now: Long) = SetTimesEngine.evaluate(s, logs, anchor, now, zone)

    @Test
    fun dailyTimesMakeOneSlotPerTimePerDay() {
        val s = SetTimesSchedule(timesMinutes = listOf(20 * 60, 8 * 60))
        assertEquals(
            listOf("2026-12-14 08:00", "2026-12-14 20:00", "2026-12-15 08:00", "2026-12-15 20:00"),
            slots(s, at(2026, 12, 14), at(2026, 12, 15, 23, 59)),
        )
    }

    @Test
    fun daysOfTheWeek() {
        val weekdays = SetTimesSchedule(pattern = SchedulePattern.DAYS_OF_WEEK, daysOfWeek = 0b0011111)
        assertTrue(SetTimesEngine.isScheduledDay(weekdays, date("2026-12-18")))
        assertFalse(SetTimesEngine.isScheduledDay(weekdays, date("2026-12-19")))
        assertTrue(SetTimesEngine.isScheduledDay(weekdays, date("2026-12-21")))
    }

    @Test
    fun daysOfTheMonthIncludingMissingDaysAndTheLastDay() {
        val the31st = SetTimesSchedule(pattern = SchedulePattern.DAYS_OF_MONTH, daysOfMonth = listOf(31))
        assertTrue(SetTimesEngine.isScheduledDay(the31st, date("2026-04-30")))
        assertFalse(SetTimesEngine.isScheduledDay(the31st, date("2026-05-30")))
        assertTrue(SetTimesEngine.isScheduledDay(the31st, date("2026-05-31")))

        val lastAnd31st = SetTimesSchedule(pattern = SchedulePattern.DAYS_OF_MONTH, daysOfMonth = listOf(31, 0), timesMinutes = listOf(600))
        assertEquals(1, SetTimesEngine.slotsBetween(lastAnd31st, at(2026, 4, 1), at(2026, 4, 30, 23), zone).size)

        val leap = SetTimesSchedule(pattern = SchedulePattern.DAYS_OF_MONTH, daysOfMonth = listOf(0), timesMinutes = listOf(600))
        assertEquals("2028-02-29 10:00", hm(next(leap, at(2028, 2, 1))))
    }

    @Test
    fun everyNDaysCountsCalendarDaysAcrossDaylightSaving() {
        val s = SetTimesSchedule(pattern = SchedulePattern.EVERY_N_DAYS, everyNDays = 3, startDate = "2026-03-07", timesMinutes = listOf(9 * 60))
        assertEquals(
            listOf("2026-03-07 09:00", "2026-03-10 09:00", "2026-03-13 09:00", "2026-03-16 09:00"),
            slots(s, at(2026, 3, 1), at(2026, 3, 16, 23, 59)),
        )
    }

    @Test
    fun timesStayOnTheWallClockThroughDaylightSaving() {
        val s = SetTimesSchedule(timesMinutes = listOf(8 * 60))
        assertEquals("2026-03-08 08:00", hm(next(s, at(2026, 3, 7, 12))))
        assertEquals("2026-11-01 08:00", hm(next(s, at(2026, 10, 31, 12))))
    }

    @Test
    fun oneOffDatesEndTheSchedule() {
        val s = SetTimesSchedule(repeats = false, dates = listOf("2026-12-20", "2026-12-22"), timesMinutes = listOf(15 * 60))
        assertEquals("2026-12-20 15:00", hm(next(s, at(2026, 12, 14))))
        assertEquals("2026-12-22 15:00", hm(next(s, at(2026, 12, 20, 16))))
        assertNull(next(s, at(2026, 12, 22, 16)))
        val done = eval(s, listOf(at(2026, 12, 20, 15, 5), at(2026, 12, 22, 14)), at(2026, 12, 14), at(2026, 12, 23))
        assertNull(done.current)
        assertEquals(2, done.doneCount)
    }

    @Test
    fun gracePeriodUntilTheNextSlotOrASetTime() {
        val s = SetTimesSchedule(timesMinutes = listOf(8 * 60, 20 * 60))
        assertEquals("2026-12-14 20:00", deadline(s, at(2026, 12, 14, 8)))
        assertEquals("2026-12-14 08:30", deadline(s.copy(graceMinutes = 30), at(2026, 12, 14, 8)))
        assertEquals("2026-12-14 09:00", deadline(s.copy(graceMinutes = 240, timesMinutes = listOf(8 * 60, 9 * 60)), at(2026, 12, 14, 8)))
        val once = SetTimesSchedule(repeats = false, dates = listOf("2026-12-20"), timesMinutes = listOf(15 * 60))
        assertEquals("2026-12-21 00:00", deadline(once, at(2026, 12, 20, 15)))
    }

    @Test
    fun lateAndEarlyLogsCompleteTheCurrentSlotEarlyOnlyOneAhead() {
        val s = SetTimesSchedule(timesMinutes = listOf(8 * 60, 20 * 60))
        val anchor = at(2026, 12, 14)

        val late = eval(s, listOf(at(2026, 12, 14, 9, 15)), anchor, at(2026, 12, 14, 10))
        assertEquals(1, late.doneCount)
        assertEquals("2026-12-14 20:00", hm(late.current!!.atMillis))
        assertEquals(SlotState.UPCOMING, late.current!!.state)

        val early = eval(s, listOf(at(2026, 12, 14, 6)), anchor, at(2026, 12, 14, 6, 1))
        assertEquals(1, early.doneCount)
        assertEquals("2026-12-14 20:00", hm(early.current!!.atMillis))

        val twice = eval(s, listOf(at(2026, 12, 14, 6), at(2026, 12, 14, 7)), anchor, at(2026, 12, 14, 7, 1))
        assertEquals(1, twice.doneCount)
        assertEquals(1, twice.extraLogCount)
        assertEquals("2026-12-14 20:00", hm(twice.current!!.atMillis))

        val next = eval(s, listOf(at(2026, 12, 14, 6), at(2026, 12, 14, 9)), anchor, at(2026, 12, 14, 9, 1))
        assertEquals(2, next.doneCount)
        assertEquals("2026-12-15 08:00", hm(next.current!!.atMillis))
    }

    @Test
    fun missedSlotsAreTalliedAndTheRoutineMovesOn() {
        val s = SetTimesSchedule(timesMinutes = listOf(8 * 60, 20 * 60), graceMinutes = 60)
        val anchor = at(2026, 12, 14)

        val due = eval(s, emptyList(), anchor, at(2026, 12, 14, 8, 30))
        assertEquals(SlotState.DUE, due.current!!.state)
        assertEquals(0, due.missedCount)

        val missed = eval(s, emptyList(), anchor, at(2026, 12, 14, 9, 30))
        assertEquals(1, missed.missedCount)
        assertEquals("2026-12-14 20:00", hm(missed.current!!.atMillis))

        val recovered = eval(s, listOf(at(2026, 12, 14, 10)), anchor, at(2026, 12, 14, 10, 1))
        assertEquals(1, recovered.missedCount)
        assertEquals(1, recovered.doneCount)
        assertEquals("2026-12-15 08:00", hm(recovered.current!!.atMillis))

        val away = eval(s, emptyList(), anchor, at(2026, 12, 16, 7))
        assertEquals(4, away.missedCount)
        assertEquals("2026-12-16 08:00", hm(away.current!!.atMillis))
    }

    @Test
    fun resettingTheTallyStartsCountingFromTheReset() {
        val s = SetTimesSchedule(timesMinutes = listOf(8 * 60, 20 * 60), graceMinutes = 60)
        assertEquals(1, eval(s, emptyList(), at(2026, 12, 15, 12), at(2026, 12, 16, 7)).missedCount)
        val reset = s.copy(editedAtMillis = at(2026, 12, 14), tallyResetAtMillis = at(2026, 12, 15, 12))
        assertEquals(at(2026, 12, 15, 12), SetTimesEngine.anchor(reset, at(2026, 12, 1)))
    }

    @Test
    fun describesSchedulesInPlainLanguage() {
        assertEquals("8:00 AM, 8:00 PM · Weekdays", SetTimesEngine.describe(SetTimesSchedule(pattern = SchedulePattern.DAYS_OF_WEEK, daysOfWeek = 0b0011111), false))
        assertEquals(
            "12:00 · Monthly on 1st, 15th, last day",
            SetTimesEngine.describe(SetTimesSchedule(pattern = SchedulePattern.DAYS_OF_MONTH, daysOfMonth = listOf(0, 15, 1), timesMinutes = listOf(720)), true),
        )
        assertEquals("8:00 AM, 8:00 PM · Every 3 days", SetTimesEngine.describe(SetTimesSchedule(pattern = SchedulePattern.EVERY_N_DAYS, everyNDays = 3), false))
    }

    @Test
    fun sanitizeDropsValuesOutOfRange() {
        val s = SetTimesSchedule.sanitize(
            JSONObject(
                """{"timesMinutes":[600,600,-5,1440,480,1.5],"pattern":"HOURLY","daysOfWeek":999,"daysOfMonth":[31,32,0],
                "everyNDays":1,"startDate":"14/12/2026","dates":["2026-12-20","soon","2026-12-20"],"graceMinutes":45}""",
            ),
        )!!
        assertEquals(listOf(480, 600), s.timesMinutes)
        assertEquals(SchedulePattern.DAILY, s.pattern)
        assertEquals(127, s.daysOfWeek)
        assertEquals(listOf(0, 31), s.daysOfMonth)
        assertEquals(2, s.everyNDays)
        assertNull(s.startDate)
        assertEquals(listOf("2026-12-20"), s.dates)
        assertEquals(0, s.graceMinutes)
        assertNull(SetTimesSchedule.sanitize(JSONObject("""{"timesMinutes":[]}""")))
        assertNull(SetTimesSchedule.sanitize("daily"))
    }

    @Test
    fun jsonAndFirestoreMapsRoundTrip() {
        val s = SetTimesSchedule(
            timesMinutes = listOf(540, 480), pattern = SchedulePattern.DAYS_OF_MONTH, daysOfMonth = listOf(15, 0),
            graceMinutes = 30, editedAtMillis = 1_700_000_000_000, tallyResetAtMillis = 1_700_000_100_000,
        )
        val expected = s.copy(timesMinutes = listOf(480, 540), daysOfMonth = listOf(0, 15))
        assertEquals(expected, SetTimesSchedule.sanitize(s.toJson().toString()))
        assertEquals(expected, SetTimesSchedule.sanitize(s.toMap()))
        assertFalse(s.scheduleDiffers(expected.copy(tallyResetAtMillis = null)))
        assertTrue(s.scheduleDiffers(expected.copy(graceMinutes = 60)))
        assertNotNull(s.problem() ?: "ok")
        assertEquals("Pick at least one day.", s.copy(daysOfMonth = emptyList()).problem())
    }

    @Test
    fun schedulesSurviveBackupsAndSchemaTwoOnlyWhenNeeded() {
        val schedule = SetTimesSchedule(timesMinutes = listOf(480), pattern = SchedulePattern.DAYS_OF_MONTH, daysOfMonth = listOf(0, 15), editedAtMillis = 5L)
        val record = SyncRoutineRecord(
            syncUuid = "r1", profileSyncUuid = "p1", name = "Medicine", notes = "", iconKey = "medication",
            colorArgb = -11042731L, ruleType = ScheduleRuleType.SET_TIMES, intervalMinutes = 180,
            loopWindowStartMinutes = 420, loopWindowEndMinutes = 1260, createdAtMillis = 1L, updatedAtMillis = 2L,
            setTimes = schedule,
        )
        assertEquals(2, CadenceSyncSnapshot.schemaFor(listOf(record)))
        assertEquals(1, CadenceSyncSnapshot.schemaFor(listOf(record.copy(ruleType = ScheduleRuleType.MANUAL_ONLY))))

        val snapshot = CadenceSyncSnapshot(schemaVersion = 2, exportedAtMillis = 0, deviceId = "d", routines = listOf(record))
        val decoded = BackupJsonCodec.decode(BackupJsonCodec.encode(snapshot))
        assertEquals(ScheduleRuleType.SET_TIMES, decoded.routines[0].ruleType)
        assertEquals(schedule, decoded.routines[0].setTimes)

        // A routine whose schedule is missing comes back as On-Demand instead of failing
        val broken = BackupJsonCodec.decode(BackupJsonCodec.encode(snapshot.copy(routines = listOf(record.copy(setTimes = null)))))
        assertEquals(ScheduleRuleType.MANUAL_ONLY, broken.routines[0].ruleType)

        // Merging keeps schema 2 only while a routine needs it
        val merged = SyncConflictResolver.mergeSnapshots(listOf(snapshot), "d")
        assertEquals(2, merged.schemaVersion)
    }
}
