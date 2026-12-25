package com.example.domain.engine

import com.example.data.local.entity.ScheduleRuleType
import java.time.Instant
import java.time.ZoneId

/**
 * The Summary page's Upcoming view: active routines grouped by when they're next due,
 * always counted from now. Mirrors web/src/engine/upcoming.ts.
 */
enum class UpcomingGroup(val label: String) {
    OVERDUE("Overdue"),
    NEXT_HOUR("Next Hour"),
    LATER_TODAY("Later Today"),
    TOMORROW("Tomorrow"),
    LATER("Later"),
    WAITING("Waiting"),
}

data class UpcomingFields(
    val dueMillis: Long?,
    val urgency: RoutineUrgency,
    val isActive: Boolean,
    val ruleType: ScheduleRuleType,
    val name: String,
)

object Upcoming {
    private const val HOUR = 3_600_000L

    private fun startOfLocalDay(millis: Long, plusDays: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().plusDays(plusDays)
            .atStartOfDay(zone).toInstant().toEpochMilli()

    /** Which group one routine falls in, or null when it doesn't belong in Upcoming at all. */
    fun groupOf(f: UpcomingFields, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): UpcomingGroup? {
        if (!f.isActive || f.ruleType == ScheduleRuleType.MANUAL_ONLY ||
            f.urgency == RoutineUrgency.ON_DEMAND || f.urgency == RoutineUrgency.PAUSED
        ) return null
        val due = f.dueMillis
        if (due == null || f.urgency == RoutineUrgency.WAITING_DEPENDENCY) return UpcomingGroup.WAITING
        return when {
            due < nowMillis -> UpcomingGroup.OVERDUE
            due < nowMillis + HOUR -> UpcomingGroup.NEXT_HOUR
            due < startOfLocalDay(nowMillis, 1, zone) -> UpcomingGroup.LATER_TODAY
            due < startOfLocalDay(nowMillis, 2, zone) -> UpcomingGroup.TOMORROW
            else -> UpcomingGroup.LATER
        }
    }

    /** Non-empty groups in display order; each sorted by due time (Waiting by name). */
    fun <T> group(
        items: List<T>,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        fields: (T) -> UpcomingFields,
    ): List<Pair<UpcomingGroup, List<T>>> {
        val withFields = items.map { it to fields(it) }
        return withFields
            .mapNotNull { (item, f) -> groupOf(f, nowMillis, zone)?.let { Triple(it, item, f) } }
            .groupBy { it.first }
            .toSortedMap(compareBy { it.ordinal })
            .map { (g, entries) ->
                val sorted = if (g == UpcomingGroup.WAITING) {
                    entries.sortedBy { it.third.name.lowercase() }
                } else {
                    entries.sortedBy { it.third.dueMillis ?: 0L }
                }
                g to sorted.map { it.second }
            }
    }
}
