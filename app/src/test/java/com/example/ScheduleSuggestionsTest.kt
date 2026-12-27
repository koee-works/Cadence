package com.example

import com.example.data.local.entity.RoutineEntity
import com.example.data.local.entity.ScheduleRuleType
import com.example.domain.engine.SampleUnit
import com.example.domain.engine.ScheduleSuggestions
import com.example.domain.engine.SuggestionKind
import com.example.domain.engine.SetTimesSchedule
import com.example.domain.engine.TimeSuggestion
import com.example.domain.engine.TimingStatus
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
        ScheduleSuggestions.suggestForRoutine(
            routine(ScheduleRuleType.SET_TIMES, uuid = "r1").copy(setTimesJson = s.toJson().toString()),
            logs, now, dismissed = dismissed, zone = zone,
        )

    private fun routine(
        rule: ScheduleRuleType = ScheduleRuleType.AFTER_COMPLETION,
        interval: Int = 180,
        delay: Int = 0,
        uuid: String = "r2",
    ) = RoutineEntity(
        name = "Test",
        colorArgb = 0L,
        ruleType = rule,
        intervalMinutes = interval,
        loopWindowStartMinutes = 7 * 60,
        loopWindowEndMinutes = 21 * 60,
        dependencyDelayMinutes = delay,
        createdAtMillis = created,
        syncUuid = uuid,
    )

    /** Logs every [gap] min (plus wobble) from startH:startMi until endH each day, for [days] days. */
    private fun loop(days: Int, startH: Int, startMi: Int, gap: Int, endH: Int, wobble: List<Int> = listOf(0, 5, -5, 10, -10)): List<Long> {
        val out = mutableListOf<Long>()
        var k = 0
        for (i in 0 until days) {
            var m = startH * 60 + startMi
            while (m <= endH * 60) {
                out += LocalDateTime.of(2026, 12, 14, 0, 0).minusDays(i.toLong())
                    .plusMinutes((m + wobble[k++ % wobble.size]).toLong()).atZone(zone).toInstant().toEpochMilli()
                m += gap
            }
        }
        return out
    }

    @Test fun suggestsMovingATimeToWhenItIsDone() {
        val s = suggest(schedule(), daily(21, 7, 40) + daily(21, 20, 0))
        // The first morning log completes the evening slot before it (still open until 8:00), so 20 match.
        assertEquals(listOf(TimeSuggestion("r1:480", SuggestionKind.SET_TIME, 480, 460, 20, 20, 19)), s)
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

    // Other rules

    @Test fun fromLoggedEventIntervalToTypicalGap() {
        val s = ScheduleSuggestions.suggestForRoutine(routine(), loop(20, 7, 0, 240, 23), now, zone = zone)
        assertEquals(listOf(Triple(SuggestionKind.INTERVAL, 180, 240)), s.map { Triple(it.kind, it.fromMinutes, it.toMinutes) })
        assertEquals("r2:INTERVAL", s[0].key)
        assertTrue(ScheduleSuggestions.suggestForRoutine(routine(), loop(20, 7, 0, 180, 22), now, zone = zone).isEmpty())
        assertTrue(ScheduleSuggestions.suggestForRoutine(routine(), loop(20, 7, 0, 195, 22, listOf(0)), now, zone = zone).isEmpty())
    }

    @Test fun loopInDayStartTimeAndInDayInterval() {
        val s = ScheduleSuggestions.suggestForRoutine(routine(ScheduleRuleType.DAILY_LOOP, interval = 60), loop(20, 8, 30, 90, 20, listOf(0)), now, zone = zone)
        assertEquals(
            listOf(Triple(SuggestionKind.LOOP_START, 420, 510), Triple(SuggestionKind.INTERVAL, 60, 90)),
            s.map { Triple(it.kind, it.fromMinutes, it.toMinutes) },
        )
    }

    @Test fun dependentChainDelayToTypicalTimeAfterPrerequisite() {
        val parents = (0 until 20).map { at(2026, 12, 14, 7, 0) - it * 86_400_000L }
        val wob = listOf(0, 5, -5, 10, -10)
        val logs = parents.mapIndexed { i, p -> p + (40 + wob[i % 5]) * 60_000L }
        val r = routine(ScheduleRuleType.AFTER_DEPENDENCY)
        val s = ScheduleSuggestions.suggestForRoutine(r, logs, now, parentLogMillis = parents, zone = zone)
        assertEquals(listOf(listOf(0, 40, 20)), s.map { listOf(it.fromMinutes, it.toMinutes, it.matched) })
        assertEquals(SuggestionKind.DELAY, s[0].kind)
        val extra = ScheduleSuggestions.suggestForRoutine(r, logs + parents.map { it + 3 * 3_600_000L }, now, parentLogMillis = parents, zone = zone)
        assertEquals(20, extra[0].matched)
    }

    @Test fun onDemandHasNothingToSuggest() {
        assertTrue(ScheduleSuggestions.suggestForRoutine(routine(ScheduleRuleType.MANUAL_ONLY), loop(20, 7, 0, 240, 23), now, zone = zone).isEmpty())
    }

    @Test fun waitsAfterThisDeviceChangedTheScheduleAndHonorsNotNow() {
        val logs = loop(20, 7, 0, 240, 23)
        assertTrue(ScheduleSuggestions.suggestForRoutine(routine(), logs, now, scheduleEditedAtMillis = at(2026, 12, 5), zone = zone).isEmpty())
        assertTrue(ScheduleSuggestions.suggestForRoutine(routine(), logs, now, dismissed = mapOf("r2:INTERVAL" to now + 1), zone = zone).isEmpty())
    }

    // Suggested Timing row: why there's no suggestion (mirrors scheduleSuggestions.test.ts)

    private fun status(
        r: RoutineEntity,
        logs: List<Long>,
        isOwner: Boolean = true,
        dismissed: Map<String, Long> = emptyMap(),
        edited: Long? = null,
    ) = ScheduleSuggestions.timingStatus(r, logs, now, isOwner, dismissed = dismissed, scheduleEditedAtMillis = edited, zone = zone)

    private fun setTimesRoutine(s: SetTimesSchedule) =
        routine(ScheduleRuleType.SET_TIMES, uuid = "r1").copy(setTimesJson = s.toJson().toString())

    @Test fun timingStatusSuggestionsOrWhatHoldsThemBack() {
        val logs = loop(20, 7, 0, 240, 23)
        assertTrue(status(routine(), logs) is TimingStatus.Suggestions)
        assertEquals(TimingStatus.NoSchedule, status(routine(ScheduleRuleType.MANUAL_ONLY), logs))
        assertEquals(TimingStatus.Paused, status(routine().copy(isActive = false), logs))
        assertEquals(TimingStatus.OwnerOnly, status(routine(), logs, isOwner = false))
        val edited = at(2026, 12, 5)
        assertEquals(TimingStatus.Cooldown(edited + 14 * 86_400_000L), status(routine(), logs, edited = edited))
        assertEquals(
            TimingStatus.Hidden(now + 5, listOf("r2:INTERVAL")),
            status(routine(), logs, dismissed = mapOf("r2:INTERVAL" to now + 5)),
        )
    }

    @Test fun timingStatusCollectingVariesMatches() {
        // 9 logs over 7 days (the daily wobble shaves the 8th): still collecting
        assertEquals(TimingStatus.Collecting(9, 7, SampleUnit.LOGS), status(setTimesRoutine(morning), daily(9, 7, 30)))
        assertEquals(TimingStatus.Collecting(0, 0, SampleUnit.LOGS), status(setTimesRoutine(morning), emptyList()))
        val scattered = daily(21, 7, 30, listOf(0, -60, 50, -40, 30, -70, 60))
        assertEquals(TimingStatus.Varies, status(setTimesRoutine(morning), scattered))
        assertEquals(TimingStatus.Matches, status(setTimesRoutine(morning), daily(21, 7, 55)))
        assertEquals(TimingStatus.Matches, status(routine(), loop(20, 7, 0, 180, 22)))
        // Once a day against a 2h interval: the daily gaps count now, because long gaps are
        // measured against the typical gap (a day), not the setting.
        val onceADay = (0 until 7).map { at(2026, 12, 14 - it, 9) }
        assertEquals(TimingStatus.Collecting(6, 5, SampleUnit.GAPS), status(routine(interval = 120), onceADay))
    }

    // Gap filter and recency (mirrors scheduleSuggestions.test.ts)

    /** Every [every] minutes from 07:00 to 22:00, for [days] days ending [endDaysAgo] days before now. */
    private fun spaced(days: Int, every: Int, endDaysAgo: Int = 0): List<Long> {
        val out = mutableListOf<Long>()
        for (d in (days - 1 + endDaysAgo) downTo endDaysAgo) {
            var m = 7 * 60
            while (m <= 22 * 60) {
                out += at(2026, 12, 14, 0) - d * 86_400_000L + m * 60_000L
                m += every
            }
        }
        return out
    }

    @Test fun badlySetIntervalStillGetsASuggestion() {
        val s = ScheduleSuggestions.suggestForRoutine(routine(interval = 60), spaced(20, 180), now, zone = zone)
        assertEquals(1, s.size)
        assertEquals(SuggestionKind.INTERVAL, s[0].kind)
        assertEquals(180, s[0].toMinutes)
    }

    @Test fun recentWeeksCountMost() {
        // 30 older days every 150 min, then the last 21 days every 210 min. Plain median: 150.
        val logs = spaced(30, 150, 21) + spaced(21, 210)
        val s = ScheduleSuggestions.suggestForRoutine(routine(interval = 150).copy(createdAtMillis = 0), logs, now, zone = zone)
        assertEquals(1, s.size)
        assertEquals(210, s[0].toMinutes)
    }

    @Test fun weightedPercentileMatchesPlainWithEqualWeights() {
        val v = listOf(10.0, 20.0, 35.0, 40.0, 90.0)
        val w = v.map { it to 1.0 }
        assertEquals(35.0, ScheduleSuggestions.weightedPercentile(w, 0.5), 1e-9)
        assertEquals(20.0, ScheduleSuggestions.weightedPercentile(w, 0.25), 1e-9)
        assertEquals(40.0, ScheduleSuggestions.weightedPercentile(w, 0.75), 1e-9)
    }
}
