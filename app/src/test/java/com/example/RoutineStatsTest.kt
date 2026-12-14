package com.example

import com.example.data.local.entity.RoutineEntity
import com.example.data.local.entity.ScheduleRuleType
import com.example.domain.engine.MemberCount
import com.example.domain.engine.MissedSlotGroup
import com.example.domain.engine.OnTimeStats
import com.example.domain.engine.RoutineStatsEngine
import com.example.domain.engine.SetTimesSchedule
import com.example.domain.engine.StatsLog
import com.example.domain.engine.StatsRange
import com.example.domain.engine.Streak
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

/** Mirrors web/tests/routineStats.test.ts. Keep the cases in step. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoutineStatsTest {
    private val zone = ZoneId.of("America/New_York")
    private var savedZone: TimeZone? = null

    @Before fun setZone() {
        // Loop in Day uses the default zone.
        savedZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
    }

    @After fun restoreZone() {
        TimeZone.setDefault(savedZone)
    }

    private fun at(y: Int, mo: Int, d: Int, h: Int = 0, mi: Int = 0): Long =
        LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

    private val now get() = at(2026, 12, 14, 18)
    private val base get() = RoutineEntity(
        name = "Test",
        colorArgb = 0L,
        ruleType = ScheduleRuleType.AFTER_COMPLETION,
        intervalMinutes = 180,
        createdAtMillis = at(2026, 1, 1),
    )

    private fun logs(vararg t: Long) = t.map { StatsLog(it) }
    private fun stats(routine: RoutineEntity, logs: List<StatsLog>, range: StatsRange = StatsRange.WEEK, parents: List<Long> = emptyList(), shared: Boolean = false) =
        RoutineStatsEngine.compute(routine, logs, range, now, parents, shared, zone)

    @Test fun percentileInterpolates() {
        assertEquals(2.5, RoutineStatsEngine.percentile(listOf(1L, 2L, 3L, 4L), 0.5), 0.0)
        assertEquals(10.0, RoutineStatsEngine.percentile(listOf(10L), 0.25), 0.0)
        assertEquals(30.0, RoutineStatsEngine.percentile(listOf(0L, 10L, 20L, 30L, 40L), 0.75), 0.0)
    }

    @Test fun streaksCountDaysWithALogCurrentThroughYesterday() {
        assertEquals(Streak(0, 0), RoutineStatsEngine.computeStreak(emptyList(), now, zone))
        val t = listOf(at(2026, 12, 10, 9), at(2026, 12, 11, 9), at(2026, 12, 12, 9), at(2026, 12, 13, 9), at(2026, 12, 13, 20), at(2026, 12, 14, 8))
        assertEquals(Streak(5, 5), RoutineStatsEngine.computeStreak(t, now, zone))
        assertEquals(Streak(4, 4), RoutineStatsEngine.computeStreak(t.take(5), now, zone))
        assertEquals(Streak(0, 3), RoutineStatsEngine.computeStreak(listOf(at(2026, 12, 1, 9), at(2026, 12, 2, 9), at(2026, 12, 3, 9), at(2026, 12, 12, 9)), now, zone))
        assertEquals(Streak(3, 3), RoutineStatsEngine.computeStreak(listOf(at(2026, 10, 31, 23), at(2026, 11, 1, 1), at(2026, 11, 2, 0, 30)), at(2026, 11, 2, 12), zone))
    }

    @Test fun countsPerDayAndTrend() {
        val s = stats(
            base,
            logs(
                at(2026, 11, 30, 9),
                at(2026, 12, 2, 9), at(2026, 12, 6, 9),
                at(2026, 12, 8, 9), at(2026, 12, 8, 13), at(2026, 12, 10, 9), at(2026, 12, 14, 9), at(2026, 12, 14, 18),
            ),
        )
        assertEquals(7, s.buckets.size)
        assertEquals(1, s.bucketDays)
        assertEquals(listOf(2, 0, 1, 0, 0, 0, 2), s.buckets.map { it.count })
        assertEquals(5, s.totalLogs)
        assertEquals(150, s.trendPercent)
        assertEquals(at(2026, 12, 8), s.rangeStartMillis)
        assertNull(stats(base, logs(at(2026, 12, 14, 9))).trendPercent)
        assertNull(stats(base, logs(at(2026, 12, 5, 9), at(2026, 12, 6, 9), at(2026, 12, 12, 9))).trendPercent)
    }

    @Test fun allBucketsByWeekPast90Days() {
        val s = stats(base, logs(at(2026, 6, 1, 9), at(2026, 12, 14, 9)), StatsRange.ALL)
        assertEquals(7, s.bucketDays)
        assertEquals(at(2026, 6, 1), s.buckets.first().startMillis)
        assertEquals(2, s.buckets.sumOf { it.count })
        assertNull(s.trendPercent)
    }

    @Test fun gaps() {
        val h = 3_600_000L
        val t = longArrayOf(at(2026, 12, 14, 0), at(2026, 12, 14, 2), at(2026, 12, 14, 5), at(2026, 12, 14, 8), at(2026, 12, 14, 12), at(2026, 12, 14, 17))
        val g = stats(base, logs(*t)).gaps!!
        assertEquals(5, g.count)
        assertEquals(3 * h, g.medianMillis)
        assertEquals(3 * h, g.p25Millis)
        assertEquals(4 * h, g.p75Millis)
        assertEquals(2 * h, g.minMillis)
        assertEquals(5 * h, g.maxMillis)
        assertEquals(5, g.histogram.sumOf { it.count })
        assertNull(stats(base, logs(t[0])).gaps)
    }

    @Test fun heatMapByWeekdayAndHour() {
        val s = stats(base, logs(at(2026, 12, 14, 9, 30), at(2026, 12, 13, 21)))
        assertEquals(1, s.heatmap[0][9])
        assertEquals(1, s.heatmap[6][21])
        assertEquals(2, s.heatmap.sumOf { it.sum() })
    }

    @Test fun onTimeFromLoggedEvent() {
        val s = stats(base, logs(at(2026, 12, 14, 0), at(2026, 12, 14, 3), at(2026, 12, 14, 6, 4), at(2026, 12, 14, 9, 34), at(2026, 12, 14, 12, 24)))
        assertEquals(OnTimeStats(4, 3, 75, 30), s.onTime)
    }

    @Test fun onTimeDependentChain() {
        val routine = base.copy(ruleType = ScheduleRuleType.AFTER_DEPENDENCY, dependencyDelayMinutes = 15)
        val s = stats(
            routine,
            logs(at(2026, 12, 14, 8, 10), at(2026, 12, 14, 8, 50), at(2026, 12, 14, 13)),
            parents = listOf(at(2026, 12, 14, 8), at(2026, 12, 14, 12)),
        )
        assertEquals(OnTimeStats(2, 1, 50, 45), s.onTime)
    }

    @Test fun onDemandHasNoOnTime() {
        val s = stats(base.copy(ruleType = ScheduleRuleType.MANUAL_ONLY), logs(at(2026, 12, 14, 9), at(2026, 12, 14, 12)))
        assertNull(s.onTime)
        assertNull(s.missed)
    }

    @Test fun setTimesMissedAndMostMissedSlots() {
        val schedule = SetTimesSchedule(timesMinutes = listOf(8 * 60, 20 * 60), graceMinutes = 60, editedAtMillis = at(2026, 12, 7))
        val routine = base.copy(
            ruleType = ScheduleRuleType.SET_TIMES,
            createdAtMillis = at(2026, 12, 7),
            setTimesJson = schedule.toJson().toString(),
        )
        val t = (8..14).map { at(2026, 12, it, 8, if (it == 9) 20 else 0) } + (8..11).map { at(2026, 12, it, 20) }
        val s = stats(routine, logs(*t.toLongArray()))
        assertEquals(13, s.missed!!.slots)
        assertEquals(2, s.missed!!.missed)
        assertEquals(listOf(MissedSlotGroup(20 * 60, true, 2)), s.missed!!.worst)
        assertEquals(OnTimeStats(11, 10, 91, 20), s.onTime)
    }

    @Test fun whoLoggedForSharedProfilesOnly() {
        val l = listOf(
            StatsLog(at(2026, 12, 14, 8), "Sam"),
            StatsLog(at(2026, 12, 14, 9), "Alex"),
            StatsLog(at(2026, 12, 14, 10), "Sam"),
            StatsLog(at(2026, 12, 14, 11), null),
        )
        assertEquals(listOf(MemberCount("Sam", 2), MemberCount("Alex", 1), MemberCount("Unknown", 1)), stats(base, l, shared = true).byMember)
        assertNull(stats(base, l).byMember)
    }
}
