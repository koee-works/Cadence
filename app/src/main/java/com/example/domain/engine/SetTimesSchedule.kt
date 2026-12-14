package com.example.domain.engine

import com.example.data.local.entity.RoutineEntity
import com.example.data.local.entity.ScheduleRuleType
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * "At Set Times" schedules (docs/scheduled-times.md). A port of web/src/engine/setTimesSchedule.ts;
 * keep the two in step (shared cases in SetTimesScheduleTest.kt and setTimesSchedule.test.ts).
 *
 * A schedule turns into **slots**: each chosen time on each scheduled day, in local wall-clock
 * time. Logs complete slots in time order: late (before the slot's deadline) or early, but early
 * only reaches one slot ahead. A slot not done by its deadline is **missed**. The missed tally is
 * worked out from logs, not stored, so every device agrees.
 */
enum class SchedulePattern { DAILY, DAYS_OF_WEEK, DAYS_OF_MONTH, EVERY_N_DAYS }

data class SetTimesSchedule(
    /** Minutes after midnight, 0–1439. */
    val timesMinutes: List<Int> = listOf(8 * 60, 20 * 60),
    /** Off: runs only on [dates]. */
    val repeats: Boolean = true,
    val pattern: SchedulePattern = SchedulePattern.DAILY,
    /** Bitmask: Monday = 1, Tuesday = 2, … Sunday = 64. */
    val daysOfWeek: Int = 0b1111111,
    /** 1–31; 0 means the last day of the month. */
    val daysOfMonth: List<Int> = listOf(1),
    /** 2–365, counted from [startDate]. */
    val everyNDays: Int = 2,
    /** yyyy-MM-dd. Anchor for EVERY_N_DAYS. */
    val startDate: String? = null,
    /** yyyy-MM-dd. Used when [repeats] is off. */
    val dates: List<String> = emptyList(),
    /** Minutes after a slot's time it can still be logged; 0 = until the next slot. */
    val graceMinutes: Int = 0,
    /** When the schedule was last changed; slots before this aren't evaluated. */
    val editedAtMillis: Long = 0L,
    /** "Reset tally": missed slots before this aren't counted. */
    val tallyResetAtMillis: Long? = null,
) {
    /** True if [other] would produce different slots (ignores the tally fields). */
    fun scheduleDiffers(other: SetTimesSchedule?): Boolean =
        other == null ||
            copy(editedAtMillis = 0, tallyResetAtMillis = null, timesMinutes = timesMinutes.sorted(), daysOfMonth = daysOfMonth.sorted(), dates = dates.sorted()) !=
            other.copy(editedAtMillis = 0, tallyResetAtMillis = null, timesMinutes = other.timesMinutes.sorted(), daysOfMonth = other.daysOfMonth.sorted(), dates = other.dates.sorted())

    /** What's still missing before the schedule can be saved, or null when it's complete. */
    fun problem(): String? = when {
        timesMinutes.isEmpty() -> "Add at least one time."
        !repeats -> if (dates.isEmpty()) "Add at least one date." else null
        pattern == SchedulePattern.DAYS_OF_WEEK && daysOfWeek == 0 -> "Pick at least one day."
        pattern == SchedulePattern.DAYS_OF_MONTH && daysOfMonth.isEmpty() -> "Pick at least one day."
        else -> null
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("timesMinutes", JSONArray(timesMinutes.sorted()))
        put("repeats", repeats)
        put("pattern", pattern.name)
        put("daysOfWeek", daysOfWeek)
        put("daysOfMonth", JSONArray(daysOfMonth.sorted()))
        put("everyNDays", everyNDays)
        put("startDate", startDate ?: JSONObject.NULL)
        put("dates", JSONArray(dates.sorted()))
        put("graceMinutes", graceMinutes)
        put("editedAtMillis", editedAtMillis)
        put("tallyResetAtMillis", tallyResetAtMillis ?: JSONObject.NULL)
    }

    /** For Firestore: plain maps and lists, no nulls inside lists. */
    fun toMap(): Map<String, Any?> = mapOf(
        "timesMinutes" to timesMinutes.sorted().map { it.toLong() },
        "repeats" to repeats,
        "pattern" to pattern.name,
        "daysOfWeek" to daysOfWeek.toLong(),
        "daysOfMonth" to daysOfMonth.sorted().map { it.toLong() },
        "everyNDays" to everyNDays.toLong(),
        "startDate" to startDate,
        "dates" to dates.sorted(),
        "graceMinutes" to graceMinutes.toLong(),
        "editedAtMillis" to editedAtMillis,
        "tallyResetAtMillis" to tallyResetAtMillis,
    )

    companion object {
        val GRACE_OPTIONS_MINUTES = listOf(0, 15, 30, 60, 120, 240)
        const val MAX_TIMES_PER_DAY = 12
        private val ISO_DATE = Regex("^\\d{4}-\\d{2}-\\d{2}$")

        /** Reads a stored or synced schedule, dropping anything invalid. Null if unusable. */
        fun sanitize(raw: Any?): SetTimesSchedule? {
            val map: Map<String, Any?> = when (raw) {
                is JSONObject -> raw.keys().asSequence().associateWith { k -> raw.opt(k).takeUnless { it == JSONObject.NULL } }
                is String -> runCatching { JSONObject(raw) }.getOrNull()?.let { return sanitize(it) } ?: return null
                is Map<*, *> -> raw.entries.associate { (k, v) -> k.toString() to v }
                else -> return null
            }
            fun ints(key: String, min: Int, max: Int, limit: Int): List<Int> {
                val values: List<Any?> = when (val v = map[key]) {
                    is JSONArray -> (0 until v.length()).map { v.opt(it) }
                    is List<*> -> v
                    else -> emptyList()
                }
                return values.mapNotNull { x ->
                    when (x) {
                        is Int -> x
                        is Long -> x.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
                        is Double -> x.takeIf { it == Math.floor(it) && !it.isInfinite() }?.toInt()
                        else -> null
                    }
                }.filter { it in min..max }.distinct().sorted().take(limit)
            }
            fun num(key: String): Double? = (map[key] as? Number)?.toDouble()
            val times = ints("timesMinutes", 0, 1439, MAX_TIMES_PER_DAY)
            if (times.isEmpty()) return null
            val datesRaw: List<Any?> = when (val v = map["dates"]) {
                is JSONArray -> (0 until v.length()).map { v.opt(it) }
                is List<*> -> v
                else -> emptyList()
            }
            val grace = num("graceMinutes")?.toInt() ?: 0
            return SetTimesSchedule(
                timesMinutes = times,
                repeats = map["repeats"] != false,
                pattern = SchedulePattern.entries.firstOrNull { it.name == map["pattern"] } ?: SchedulePattern.DAILY,
                daysOfWeek = (num("daysOfWeek")?.toInt() ?: 127).coerceIn(0, 127),
                daysOfMonth = ints("daysOfMonth", 0, 31, 32),
                everyNDays = (num("everyNDays")?.toInt() ?: 2).coerceIn(2, 365),
                startDate = (map["startDate"] as? String)?.takeIf { ISO_DATE.matches(it) },
                dates = datesRaw.filterIsInstance<String>().filter { ISO_DATE.matches(it) }.distinct().sorted().take(31),
                graceMinutes = if (grace in GRACE_OPTIONS_MINUTES) grace else 0,
                editedAtMillis = (num("editedAtMillis")?.toLong() ?: 0L).coerceAtLeast(0L),
                tallyResetAtMillis = num("tallyResetAtMillis")?.toLong(),
            )
        }
    }
}

enum class SlotState { DONE, MISSED, DUE, UPCOMING }

data class SlotResult(
    val atMillis: Long,
    val deadlineMillis: Long,
    val state: SlotState,
    /** The log that completed it, if done. */
    val loggedAtMillis: Long?,
)

data class SetTimesStatus(
    /** The slot to do next (due or upcoming), or null if the schedule has ended. */
    val current: SlotResult?,
    val missedCount: Int,
    val doneCount: Int,
    /** Logs that completed no slot. */
    val extraLogCount: Int,
    /** Every slot from the anchor through the current one, oldest first. */
    val slots: List<SlotResult>,
)

object SetTimesEngine {
    private const val MINUTE = 60_000L
    /** How far ahead to look for the next slot (covers every-365-days and monthly patterns). */
    private const val LOOKAHEAD_DAYS = 800

    private fun parseDate(value: String?): LocalDate? =
        value?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    fun isScheduledDay(s: SetTimesSchedule, date: LocalDate): Boolean {
        if (!s.repeats) return s.dates.contains(date.toString())
        return when (s.pattern) {
            SchedulePattern.DAILY -> true
            SchedulePattern.DAYS_OF_WEEK -> (s.daysOfWeek and (1 shl (date.dayOfWeek.value - 1))) != 0
            SchedulePattern.DAYS_OF_MONTH -> {
                val last = date.lengthOfMonth()
                val wantsLast = s.daysOfMonth.contains(0)
                when {
                    date.dayOfMonth == last && wantsLast -> true
                    s.daysOfMonth.contains(date.dayOfMonth) -> true
                    // Days that don't exist this month (31st in April) fall on the last day,
                    // unless "last day" is already chosen.
                    else -> date.dayOfMonth == last && !wantsLast && s.daysOfMonth.any { it > last }
                }
            }
            SchedulePattern.EVERY_N_DAYS -> {
                val start = parseDate(s.startDate) ?: return false
                val diff = ChronoUnit.DAYS.between(start, date)
                diff >= 0 && diff % s.everyNDays.coerceAtLeast(1) == 0L
            }
        }
    }

    private fun sortedTimes(s: SetTimesSchedule) = s.timesMinutes.filter { it in 0..1439 }.distinct().sorted()

    private fun localMillis(date: LocalDate, minuteOfDay: Int, zone: ZoneId): Long =
        ZonedDateTime.of(date, LocalTime.of(minuteOfDay / 60, minuteOfDay % 60), zone).toInstant().toEpochMilli()

    private fun toDate(millis: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    /** Slot times from the day containing [fromMillis] up to [toMillis], in order. */
    fun slotsBetween(s: SetTimesSchedule, fromMillis: Long, toMillis: Long, zone: ZoneId = ZoneId.systemDefault()): List<Long> {
        val times = sortedTimes(s)
        if (times.isEmpty() || toMillis < fromMillis) return emptyList()
        val out = mutableListOf<Long>()
        var day = toDate(fromMillis, zone)
        val lastDay = toDate(toMillis, zone)
        while (!day.isAfter(lastDay)) {
            if (isScheduledDay(s, day)) {
                for (t in times) {
                    val at = localMillis(day, t, zone)
                    if (at in fromMillis..toMillis) out += at
                }
            }
            day = day.plusDays(1)
        }
        return out
    }

    /** The first slot strictly after [afterMillis], or null if the schedule has no more. */
    fun nextSlotAfter(s: SetTimesSchedule, afterMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val times = sortedTimes(s)
        if (times.isEmpty()) return null
        var day = toDate(afterMillis, zone)
        repeat(LOOKAHEAD_DAYS + 1) {
            if (isScheduledDay(s, day)) {
                for (t in times) {
                    val at = localMillis(day, t, zone)
                    if (at > afterMillis) return at
                }
            }
            day = day.plusDays(1)
        }
        return null
    }

    /** When a slot stops accepting logs and, if not done, counts as missed. */
    fun slotDeadline(s: SetTimesSchedule, slotMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        val untilNext = nextSlotAfter(s, slotMillis, zone)
            ?: toDate(slotMillis, zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        if (s.graceMinutes <= 0) return untilNext
        return minOf(slotMillis + s.graceMinutes * MINUTE, untilNext)
    }

    /** Works out every slot's state from [anchorMillis] to [nowMillis], given the log times. */
    fun evaluate(
        s: SetTimesSchedule,
        logMillis: List<Long>,
        anchorMillis: Long,
        nowMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): SetTimesStatus {
        val logs = logMillis.filter { it >= anchorMillis }.sorted()
        val slots = mutableListOf<SlotResult>()
        var missed = 0
        var done = 0
        var extra = 0
        var logIndex = 0
        var previousSlotAt = anchorMillis
        var cursor = nextSlotAfter(s, anchorMillis - 1, zone)
        var guard = 0
        while (cursor != null && guard++ < 50_000) {
            val at: Long = cursor
            val deadline = slotDeadline(s, at, zone)
            // Logs at or before the previous slot's time complete nothing.
            while (logIndex < logs.size && logs[logIndex] <= previousSlotAt && slots.isNotEmpty()) {
                extra++
                logIndex++
            }
            val log = logs.getOrNull(logIndex)?.takeIf { it <= deadline }
            if (log != null) {
                logIndex++
                done++
                slots += SlotResult(at, deadline, SlotState.DONE, log)
            } else if (deadline <= nowMillis) {
                missed++
                slots += SlotResult(at, deadline, SlotState.MISSED, null)
            } else {
                val current = SlotResult(at, deadline, if (at <= nowMillis) SlotState.DUE else SlotState.UPCOMING, null)
                slots += current
                extra += logs.size - logIndex
                return SetTimesStatus(current, missed, done, extra, slots)
            }
            previousSlotAt = at
            cursor = nextSlotAfter(s, at, zone)
        }
        extra += logs.size - logIndex
        return SetTimesStatus(null, missed, done, extra, slots)
    }

    /** Where a routine's slots start counting: creation, last schedule change, or tally reset. */
    fun anchor(s: SetTimesSchedule, createdAtMillis: Long): Long =
        maxOf(createdAtMillis, s.editedAtMillis, s.tallyResetAtMillis ?: 0L)

    /** Plain-language summary, e.g. "8:00 AM, 8:00 PM · Weekdays". */
    fun describe(s: SetTimesSchedule, use24Hour: Boolean): String {
        fun fmt(m: Int): String {
            val h = m / 60
            val mm = (m % 60).toString().padStart(2, '0')
            return if (use24Hour) "${h.toString().padStart(2, '0')}:$mm" else "${(h + 11) % 12 + 1}:$mm ${if (h < 12) "AM" else "PM"}"
        }
        val times = sortedTimes(s).joinToString(", ") { fmt(it) }.ifEmpty { "No times" }
        val days = when {
            !s.repeats -> if (s.dates.size == 1) s.dates[0] else "${s.dates.size} dates"
            s.pattern == SchedulePattern.DAILY -> "Every day"
            s.pattern == SchedulePattern.DAYS_OF_WEEK -> when (s.daysOfWeek) {
                0b0011111 -> "Weekdays"
                0b1100000 -> "Weekends"
                0b1111111 -> "Every day"
                else -> listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
                    .filterIndexed { i, _ -> s.daysOfWeek and (1 shl i) != 0 }.joinToString(", ")
            }
            s.pattern == SchedulePattern.DAYS_OF_MONTH ->
                "Monthly on " + s.daysOfMonth.sortedBy { if (it == 0) 32 else it }
                    .joinToString(", ") { if (it == 0) "last day" else ordinal(it) }
            else -> "Every ${s.everyNDays} days"
        }
        return "$times · $days"
    }

    private fun ordinal(n: Int): String {
        val v = n % 100
        if (v in 11..13) return "${n}th"
        return n.toString() + when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
    }
}

/** The routine's At Set Times schedule, or null if it has none or it's unreadable. */
fun RoutineEntity.setTimesSchedule(): SetTimesSchedule? = SetTimesSchedule.sanitize(setTimesJson)

/** Evaluates an At Set Times routine against its log times; null for other rules. */
fun RoutineEntity.evaluateSetTimes(logMillis: List<Long>, nowMillis: Long): SetTimesStatus? {
    if (ruleType != ScheduleRuleType.SET_TIMES) return null
    val schedule = setTimesSchedule() ?: return null
    return SetTimesEngine.evaluate(schedule, logMillis, SetTimesEngine.anchor(schedule, createdAtMillis), nowMillis)
}
