/**
 * "At Set Times" schedules (docs/scheduled-times.md).
 *
 * A schedule turns into **slots**: each chosen time on each scheduled day, in local
 * wall-clock time. Logs are matched to slots in time order:
 *   - a log completes the current slot, late (after its time, before its deadline) or early
 *     (before its time), but early only reaches one slot ahead: the log must come after the
 *     previous slot's time;
 *   - a slot still not done when its deadline passes is **missed**;
 *   - logs that complete no slot are extras (still counted in stats).
 *
 * The missed tally is worked out from logs rather than stored, so every device agrees and
 * editing a log corrects it. Pure functions; keep in step with SetTimesSchedule.kt and
 * SetTimesSchedule.swift (shared cases in tests/setTimesSchedule.test.ts).
 */

export type SchedulePattern = 'DAILY' | 'DAYS_OF_WEEK' | 'DAYS_OF_MONTH' | 'EVERY_N_DAYS';

export interface SetTimesSchedule {
  /** Minutes after midnight, 0–1439. */
  timesMinutes: number[];
  /** Off: runs only on `dates`. */
  repeats: boolean;
  pattern: SchedulePattern;
  /** Bitmask: Monday = 1, Tuesday = 2, … Sunday = 64. */
  daysOfWeek: number;
  /** 1–31; 0 means the last day of the month. */
  daysOfMonth: number[];
  /** 2–365, counted from `startDate`. */
  everyNDays: number;
  /** yyyy-MM-dd, local. Anchor for EVERY_N_DAYS. */
  startDate: string | null;
  /** yyyy-MM-dd, local. Used when `repeats` is off. */
  dates: string[];
  /** Minutes after a slot's time it can still be logged; 0 = until the next slot. */
  graceMinutes: number;
}

/** A routine's stored schedule: the schedule plus where its tally starts counting. */
export interface SetTimesConfig extends SetTimesSchedule {
  /** When the schedule was last changed; slots before this aren't evaluated. */
  editedAtMillis: number;
  /** "Reset tally": missed slots before this aren't counted. */
  tallyResetAtMillis: number | null;
}

export const GRACE_OPTIONS_MINUTES = [0, 15, 30, 60, 120, 240];
export const MAX_TIMES_PER_DAY = 12;
const MINUTE = 60_000;
/** How far ahead to look for the next slot (covers every-365-days and monthly patterns). */
const LOOKAHEAD_DAYS = 800;

export function defaultSetTimesSchedule(): SetTimesSchedule {
  return {
    timesMinutes: [8 * 60, 20 * 60],
    repeats: true,
    pattern: 'DAILY',
    daysOfWeek: 0b1111111,
    daysOfMonth: [1],
    everyNDays: 2,
    startDate: null,
    dates: [],
    graceMinutes: 0,
  };
}

// ---------------------------------------------------------------------------------------
// Calendar helpers (local time). Day arithmetic uses calendar dates, not 24-hour steps, so
// daylight-saving changes don't shift days.

interface LocalDate {
  y: number;
  m: number; // 0-11
  d: number;
}

function toLocalDate(millis: number): LocalDate {
  const dt = new Date(millis);
  return { y: dt.getFullYear(), m: dt.getMonth(), d: dt.getDate() };
}

function addDays(date: LocalDate, days: number): LocalDate {
  const dt = new Date(date.y, date.m, date.d + days, 12);
  return { y: dt.getFullYear(), m: dt.getMonth(), d: dt.getDate() };
}

/** Days since 1970-01-01 for a calendar date, independent of time zone. */
function dayNumber(date: LocalDate): number {
  return Math.round(Date.UTC(date.y, date.m, date.d) / 86_400_000);
}

export function parseIsoDate(value: string): LocalDate | null {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  if (!m) return null;
  return { y: Number(m[1]), m: Number(m[2]) - 1, d: Number(m[3]) };
}

export function formatIsoDate(date: LocalDate): string {
  return `${date.y}-${String(date.m + 1).padStart(2, '0')}-${String(date.d).padStart(2, '0')}`;
}

function daysInMonth(y: number, m: number): number {
  return new Date(y, m + 1, 0).getDate();
}

/** Monday = 1 … Sunday = 64, for the bitmask. */
function weekdayBit(date: LocalDate): number {
  const js = new Date(date.y, date.m, date.d, 12).getDay(); // 0 = Sunday
  return 1 << ((js + 6) % 7);
}

function localMillis(date: LocalDate, minuteOfDay: number): number {
  return new Date(date.y, date.m, date.d, Math.floor(minuteOfDay / 60), minuteOfDay % 60).getTime();
}

function startOfDayMillis(date: LocalDate): number {
  return new Date(date.y, date.m, date.d).getTime();
}

export function isScheduledDay(s: SetTimesSchedule, date: LocalDate): boolean {
  if (!s.repeats) {
    const iso = formatIsoDate(date);
    return s.dates.includes(iso);
  }
  switch (s.pattern) {
    case 'DAILY':
      return true;
    case 'DAYS_OF_WEEK':
      return (s.daysOfWeek & weekdayBit(date)) !== 0;
    case 'DAYS_OF_MONTH': {
      const last = daysInMonth(date.y, date.m);
      const wantsLast = s.daysOfMonth.includes(0);
      if (date.d === last && wantsLast) return true;
      if (s.daysOfMonth.includes(date.d)) return true;
      // Days that don't exist this month (31st in April) fall on the last day,
      // unless "last day" is already chosen.
      return date.d === last && !wantsLast && s.daysOfMonth.some((day) => day > last);
    }
    case 'EVERY_N_DAYS': {
      const start = s.startDate ? parseIsoDate(s.startDate) : null;
      if (!start) return false;
      const diff = dayNumber(date) - dayNumber(start);
      return diff >= 0 && diff % Math.max(1, s.everyNDays) === 0;
    }
  }
}

function sortedTimes(s: SetTimesSchedule): number[] {
  return [...new Set(s.timesMinutes.filter((t) => t >= 0 && t <= 1439))].sort((a, b) => a - b);
}

/** Slot times (epoch ms) from the day containing `fromMillis` up to `toMillis`, in order. */
export function slotsBetween(s: SetTimesSchedule, fromMillis: number, toMillis: number): number[] {
  const times = sortedTimes(s);
  if (times.length === 0 || toMillis < fromMillis) return [];
  const out: number[] = [];
  let day = toLocalDate(fromMillis);
  const lastDay = dayNumber(toLocalDate(toMillis));
  while (dayNumber(day) <= lastDay) {
    if (isScheduledDay(s, day)) {
      for (const t of times) {
        const at = localMillis(day, t);
        if (at >= fromMillis && at <= toMillis) out.push(at);
      }
    }
    day = addDays(day, 1);
  }
  return out;
}

/** The first slot strictly after `afterMillis`, or null if the schedule has no more. */
export function nextSlotAfter(s: SetTimesSchedule, afterMillis: number): number | null {
  const times = sortedTimes(s);
  if (times.length === 0) return null;
  let day = toLocalDate(afterMillis);
  for (let i = 0; i <= LOOKAHEAD_DAYS; i++) {
    if (isScheduledDay(s, day)) {
      for (const t of times) {
        const at = localMillis(day, t);
        if (at > afterMillis) return at;
      }
    }
    day = addDays(day, 1);
  }
  return null;
}

/** When a slot stops accepting logs and, if not done, counts as missed. */
export function slotDeadline(s: SetTimesSchedule, slotMillis: number): number {
  const next = nextSlotAfter(s, slotMillis);
  const untilNext = next ?? startOfDayMillis(addDays(toLocalDate(slotMillis), 1));
  if (s.graceMinutes <= 0) return untilNext;
  return Math.min(slotMillis + s.graceMinutes * MINUTE, untilNext);
}

// ---------------------------------------------------------------------------------------
// Matching logs to slots

export type SlotState = 'done' | 'missed' | 'due' | 'upcoming';

export interface SlotResult {
  atMillis: number;
  deadlineMillis: number;
  state: SlotState;
  /** The log that completed it, if done. */
  loggedAtMillis: number | null;
}

export interface SetTimesStatus {
  /** The slot to do next (due or upcoming), or null if the schedule has ended. */
  current: SlotResult | null;
  missedCount: number;
  doneCount: number;
  /** Logs that completed no slot. */
  extraLogCount: number;
  /** Every slot from the anchor through the current one, oldest first. */
  slots: SlotResult[];
}

/**
 * Works out every slot's state from `anchorMillis` (schedule start, last edit, or tally reset)
 * to `nowMillis`, given the routine's log times.
 */
export function evaluateSetTimes(
  s: SetTimesSchedule,
  logMillis: number[],
  anchorMillis: number,
  nowMillis: number,
): SetTimesStatus {
  const logs = logMillis.filter((t) => t >= anchorMillis).sort((a, b) => a - b);
  const slots: SlotResult[] = [];
  let missed = 0;
  let done = 0;
  let extra = 0;
  let logIndex = 0;
  let previousSlotAt = anchorMillis;
  let cursor = nextSlotAfter(s, anchorMillis - 1);

  // Walk slots until we reach one that's still open at `now` and has no remaining logs to use.
  let guard = 0;
  while (cursor !== null && guard++ < 50_000) {
    const at = cursor;
    const deadline = slotDeadline(s, at);
    // Logs before this slot's window (at or before the previous slot's time) complete nothing.
    while (logIndex < logs.length && logs[logIndex] <= previousSlotAt && slots.length > 0) {
      extra++;
      logIndex++;
    }
    const log = logIndex < logs.length && logs[logIndex] <= deadline ? logs[logIndex] : null;

    if (log !== null) {
      logIndex++;
      done++;
      slots.push({ atMillis: at, deadlineMillis: deadline, state: 'done', loggedAtMillis: log });
    } else if (deadline <= nowMillis) {
      missed++;
      slots.push({ atMillis: at, deadlineMillis: deadline, state: 'missed', loggedAtMillis: null });
    } else {
      const current: SlotResult = {
        atMillis: at,
        deadlineMillis: deadline,
        state: at <= nowMillis ? 'due' : 'upcoming',
        loggedAtMillis: null,
      };
      slots.push(current);
      extra += logs.length - logIndex;
      return { current, missedCount: missed, doneCount: done, extraLogCount: extra, slots };
    }
    previousSlotAt = at;
    cursor = nextSlotAfter(s, at);
  }
  extra += logs.length - logIndex;
  return { current: null, missedCount: missed, doneCount: done, extraLogCount: extra, slots };
}

/** Plain-language summary of a schedule, e.g. "8:00 AM, 8:00 PM · Weekdays". */
export function describeSetTimes(s: SetTimesSchedule, use24Hour: boolean): string {
  const fmt = (m: number) => {
    const h = Math.floor(m / 60);
    const mm = String(m % 60).padStart(2, '0');
    if (use24Hour) return `${String(h).padStart(2, '0')}:${mm}`;
    return `${((h + 11) % 12) + 1}:${mm} ${h < 12 ? 'AM' : 'PM'}`;
  };
  const times = sortedTimes(s).map(fmt).join(', ') || 'No times';
  let days: string;
  if (!s.repeats) {
    days = s.dates.length === 1 ? s.dates[0] : `${s.dates.length} dates`;
  } else if (s.pattern === 'DAILY') {
    days = 'Every day';
  } else if (s.pattern === 'DAYS_OF_WEEK') {
    const names = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'];
    if (s.daysOfWeek === 0b0011111) days = 'Weekdays';
    else if (s.daysOfWeek === 0b1100000) days = 'Weekends';
    else if (s.daysOfWeek === 0b1111111) days = 'Every day';
    else days = names.filter((_, i) => s.daysOfWeek & (1 << i)).join(', ');
  } else if (s.pattern === 'DAYS_OF_MONTH') {
    const sorted = [...s.daysOfMonth].sort((a, b) => (a || 32) - (b || 32));
    days = `Monthly on ${sorted.map((d) => (d === 0 ? 'last day' : ordinal(d))).join(', ')}`;
  } else {
    days = `Every ${s.everyNDays} days`;
  }
  return `${times} · ${days}`;
}

function ordinal(n: number): string {
  const v = n % 100;
  if (v >= 11 && v <= 13) return `${n}th`;
  return `${n}${['th', 'st', 'nd', 'rd'][n % 10] ?? 'th'}`;
}

// ---------------------------------------------------------------------------------------
// Stored schedules

const PATTERNS: SchedulePattern[] = ['DAILY', 'DAYS_OF_WEEK', 'DAYS_OF_MONTH', 'EVERY_N_DAYS'];
const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;

const intList = (v: unknown, min: number, max: number, limit: number): number[] =>
  Array.isArray(v)
    ? [...new Set(v.filter((x): x is number => Number.isInteger(x) && x >= min && x <= max))]
        .sort((a, b) => a - b)
        .slice(0, limit)
    : [];

/** Reads a stored or synced schedule, dropping anything invalid. Null if unusable. */
export function sanitizeSetTimes(raw: unknown): SetTimesConfig | null {
  if (!raw || typeof raw !== 'object') return null;
  const o = raw as Record<string, unknown>;
  const timesMinutes = intList(o.timesMinutes, 0, 1439, MAX_TIMES_PER_DAY);
  if (timesMinutes.length === 0) return null;
  const pattern = PATTERNS.includes(o.pattern as SchedulePattern) ? (o.pattern as SchedulePattern) : 'DAILY';
  const num = (v: unknown, fallback: number) => (typeof v === 'number' && Number.isFinite(v) ? v : fallback);
  return {
    timesMinutes,
    repeats: o.repeats !== false,
    pattern,
    daysOfWeek: Math.min(127, Math.max(0, Math.trunc(num(o.daysOfWeek, 127)))),
    daysOfMonth: intList(o.daysOfMonth, 0, 31, 32),
    everyNDays: Math.min(365, Math.max(2, Math.trunc(num(o.everyNDays, 2)))),
    startDate: typeof o.startDate === 'string' && ISO_DATE.test(o.startDate) ? o.startDate : null,
    dates: Array.isArray(o.dates)
      ? [...new Set(o.dates.filter((d): d is string => typeof d === 'string' && ISO_DATE.test(d)))].sort().slice(0, 31)
      : [],
    graceMinutes: GRACE_OPTIONS_MINUTES.includes(num(o.graceMinutes, 0)) ? num(o.graceMinutes, 0) : 0,
    editedAtMillis: Math.max(0, Math.trunc(num(o.editedAtMillis, 0))),
    tallyResetAtMillis: typeof o.tallyResetAtMillis === 'number' ? Math.trunc(o.tallyResetAtMillis) : null,
  };
}

/** Where a routine's slots start counting: creation, last schedule change, or tally reset. */
export function setTimesAnchor(config: SetTimesConfig, createdAtMillis: number): number {
  return Math.max(createdAtMillis, config.editedAtMillis, config.tallyResetAtMillis ?? 0);
}

/** Evaluates a SET_TIMES routine from its logs. */
export function evaluateRoutineSetTimes(
  routine: { setTimes?: SetTimesConfig | null; createdAtMillis: number },
  logMillis: number[],
  nowMillis: number,
): SetTimesStatus | null {
  if (!routine.setTimes) return null;
  return evaluateSetTimes(routine.setTimes, logMillis, setTimesAnchor(routine.setTimes, routine.createdAtMillis), nowMillis);
}
