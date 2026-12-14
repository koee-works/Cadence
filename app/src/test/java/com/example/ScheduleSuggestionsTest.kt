package com.example

import com.example.domain.engine.ScheduleSuggestions
import com.example.domain.engine.SetTimesSchedule
import com.example.domain.engine.TimeSuggestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

/** Mirrors web/tests/scheduleSuggestions.test.ts. Keep the cases in step. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScheduleSuggestionsTest {
    private val zone = ZoneId.of("America/New_York")
    private fun at(y: Int, mo: Int, d: Int, h: Int = 0, mi: Int = 0): Long =
        LocalDateTime.of(y, mo, d, h, 0).plusMinutes(mi.toLong()).atZone(zone).toInstant().toEpochMilli()

    private val now get() = at(2026, 12, 14, 23)
    private val created get() = at(2026, 11, 1)
    private fun schedule(times: List<Int> = listOf(480, 1200), grace: Int = 0, edited: Long = created) =
        SetTimesSchedule(timesMinutes = times, graceMinutes = grace, editedAtMillis = edited)
    private val morning get() = schedule(listOf(480))

    /** One log a day for [days] days ending Dec 14, at h:mi plus a small daily wobble. */
    private fun daily(days: Int, h: Int, mi: Int, wobble: List<Int> = listOf(0, 5, -5, 10, -10, 0, 5)) =
        (0 until days).map { i ->
            LocalDateTime.of(2026, 12, 14, h, 0).minusDays(i.toLong())
                .plusMinutes((mi + wobble[i % wobble.size]).toLong())
                .atZone(zone).toInstant().toEpochMilli()
        }

    private fun suggest(s: SetTimesSchedule, logs: List<Long>, dismissed: Map<String, Long> = emptyMap()) =
        ScheduleSuggestions.suggestSetTimes("r1", s, created, logs, now, dismissed, zone)

    @Test fun suggestsMovingATimeToWhenItIsDone() {
        val s = suggest(schedule(), daily(21, 7, 40) + daily(21, 20, 0))
        // The first morning log completes the evening slot before it (still open until 8:00), so 20 match.
        assertEquals(listOf(TimeSuggestion("r1:480", 480, 460, 20, 20, 19)), s)
        assertEquals(listOf(460, 1200), ScheduleSuggestions.apply(schedule(), s[0]).timesMinutes)
    }

    @Test fun lateLogsMoveATimeLater() {
        val s = suggest(schedule(), daily(21, 8, 0) + daily(21, 20, 50))
        assertEquals(listOf(1200 to 1250), s.map { it.fromMinutes to it.toMinutes })
    }

    @Test fun noSuggestionForSmallShifts() {
        assertTrue(suggest(schedule(), daily(21, 7, 50) + daily(21, 20, 0)).isEmpty())
    }

    @Test fun needsTenLogsOverFourteenDays() {
        assertTrue(suggest(morning, daily(9, 7, 30)).isEmpty())
        assertTrue(suggest(morning, daily(12, 7, 30)).isEmpty())
        assertEquals(1, suggest(morning, daily(15, 7, 30)).size)
    }

    @Test fun scatteredLogsSuggestNothing() {
        assertTrue(suggest(morning, daily(21, 7, 30, listOf(0, -60, 50, -40, 30, -70, 60))).isEmpty())
    }

    @Test fun waitsFourteenDaysAfterAScheduleChange() {
        assertTrue(suggest(schedule(listOf(480), edited = at(2026, 12, 5)), daily(21, 7, 30)).isEmpty())
        assertEquals(1, suggest(morning, daily(21, 7, 30)).size)
    }

    @Test fun notNowHidesItUntilItEnds() {
        assertTrue(suggest(morning, daily(21, 7, 30), mapOf("r1:480" to now + 1)).isEmpty())
        assertEquals(1, suggest(morning, daily(21, 7, 30), mapOf("r1:480" to now - 1)).size)
    }

    @Test fun wontMoveATimePastAnotherOne() {
        val s = suggest(schedule(listOf(480, 540), grace = 120), daily(21, 9, 10))
        assertTrue(s.none { it.fromMinutes == 480 })
    }
}
