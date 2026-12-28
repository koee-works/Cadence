package com.example.widget

import com.example.data.local.entity.EventLogEntity
import com.example.data.local.entity.RoutineEntity
import com.example.data.local.entity.ScheduleRuleType
import com.example.domain.engine.RoutineScheduleEngine
import com.example.domain.engine.RoutineUrgency
import com.example.ui.util.TimeFormatters
import java.time.Instant
import java.time.ZoneId

/** One routine as a widget shows it. Status comes from the same engine as the Today screen. */
data class WidgetRoutine(
    val id: Long,
    val name: String,
    val iconKey: String,
    val colorArgb: Long,
    val urgency: RoutineUrgency,
    /** Snooze end, else next due; null when nothing is due (On-Demand, waiting, paused). */
    val dueMillis: Long?,
    val todayCount: Int,
    val waitingOn: String?,
)

/** One logged event on the 24h Summary widget. */
data class WidgetLog(val atMillis: Long, val name: String, val colorArgb: Long)

/** Everything the widgets draw, loaded once per update. */
data class WidgetSnapshot(
    val nowMillis: Long,
    val use24Hour: Boolean,
    val profileName: String,
    /** The active profile's routines, in Today order. */
    val routines: List<WidgetRoutine>,
    /** Every routine by id (any profile), for the one-routine widget. */
    val routinesById: Map<Long, WidgetRoutine>,
    /** The active profile's logs today, newest first. */
    val todayLogs: List<WidgetLog>,
)

object WidgetData {
    private fun urgencyRank(u: RoutineUrgency) = when (u) {
        RoutineUrgency.OVERDUE -> 0
        RoutineUrgency.DUE_SOON -> 1
        RoutineUrgency.ON_TRACK -> 2
        RoutineUrgency.WAITING_DEPENDENCY -> 3
        RoutineUrgency.ON_DEMAND -> 4
        RoutineUrgency.PAUSED -> 5
    }

    fun toWidgetRoutine(r: RoutineEntity, byId: Map<Long, RoutineEntity>, todayCount: Int, now: Long) = WidgetRoutine(
        id = r.id,
        name = r.name,
        iconKey = r.iconKey,
        colorArgb = r.colorArgb,
        urgency = RoutineScheduleEngine.evaluateUrgency(r, now),
        dueMillis = if (r.isActive) r.snoozedUntilMillis ?: r.nextDueAtMillis else null,
        todayCount = todayCount,
        waitingOn = if (r.ruleType == ScheduleRuleType.AFTER_DEPENDENCY) r.dependsOnRoutineId?.let { byId[it]?.name } else null,
    )

    /** Same order as the Today screen: active timers first, then urgency, due time, name. */
    fun todayOrder(list: List<WidgetRoutine>): List<WidgetRoutine> = list.sortedWith(
        compareBy<WidgetRoutine>(
            { if (it.dueMillis != null) 0 else 1 },
            { urgencyRank(it.urgency) },
            { it.dueMillis ?: Long.MAX_VALUE },
            { it.name.lowercase() },
        ),
    )

    fun build(
        routines: List<RoutineEntity>,
        logs: List<EventLogEntity>,
        activeProfileId: Long,
        profileName: String,
        use24Hour: Boolean,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): WidgetSnapshot {
        val dayStart = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        val today = logs.filter { it.loggedAtMillis in dayStart..now }
        val countById = today.groupingBy { it.routineId }.eachCount()
        val byId = routines.associateBy { it.id }
        val all = routines.map { toWidgetRoutine(it, byId, countById[it.id] ?: 0, now) }
        return WidgetSnapshot(
            nowMillis = now,
            use24Hour = use24Hour,
            profileName = profileName,
            routines = todayOrder(all.filter { w -> byId[w.id]?.profileId == activeProfileId }),
            routinesById = all.associateBy { it.id },
            todayLogs = today.filter { it.profileId == activeProfileId }
                .sortedByDescending { it.loggedAtMillis }
                .map { WidgetLog(it.loggedAtMillis, it.routineNameSnapshot, it.routineColorArgb) },
        )
    }

    /**
     * A status line that stays true between widget refreshes: absolute times, not "in 5m".
     * (The one-routine widget adds a live countdown next to it.)
     */
    fun statusLine(r: WidgetRoutine, use24Hour: Boolean): String {
        val clock = r.dueMillis?.let { TimeFormatters.formatClockTime(it, use24Hour) }
        return when (r.urgency) {
            RoutineUrgency.OVERDUE -> "Overdue · was due $clock"
            RoutineUrgency.DUE_SOON -> "Due soon · $clock"
            RoutineUrgency.ON_TRACK -> if (clock != null) "Next · $clock" else "On track"
            RoutineUrgency.WAITING_DEPENDENCY -> r.waitingOn?.let { "After $it" } ?: "Waiting"
            RoutineUrgency.ON_DEMAND -> if (r.todayCount > 0) "On-Demand · ${r.todayCount}× today" else "On-Demand"
            RoutineUrgency.PAUSED -> "Paused"
        }
    }

    /** For the 24h strip: for each hour 0–23, the colour of its latest log, or null. */
    fun hourColors(logs: List<WidgetLog>, zone: ZoneId = ZoneId.systemDefault()): List<Long?> {
        val byHour = arrayOfNulls<Long>(24)
        // Logs are newest first, so the first one seen in each hour is its latest.
        for (l in logs) {
            val h = Instant.ofEpochMilli(l.atMillis).atZone(zone).hour
            if (byHour[h] == null) byHour[h] = l.colorArgb
        }
        return byHour.toList()
    }

    /** The next moment a widget's text would change on its own: a due time or midnight. */
    fun nextRefreshMillis(s: WidgetSnapshot, zone: ZoneId = ZoneId.systemDefault()): Long {
        val midnight = Instant.ofEpochMilli(s.nowMillis).atZone(zone).toLocalDate().plusDays(1)
            .atStartOfDay(zone).toInstant().toEpochMilli()
        val nextDue = s.routinesById.values.mapNotNull { it.dueMillis }.filter { it > s.nowMillis }.minOrNull()
        // "Due soon" starts 20 minutes ahead (RoutineScheduleEngine.evaluateUrgency), so refresh then too.
        val nextSoon = nextDue?.let { it - 20 * 60_000L }?.takeIf { it > s.nowMillis }
        return listOfNotNull(midnight, nextDue, nextSoon, s.nowMillis + 30 * 60_000L).min()
    }
}
