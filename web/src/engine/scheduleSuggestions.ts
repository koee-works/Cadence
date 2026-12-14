/**
 * Smart schedule suggestions (docs/insights.md, step 2), starting with At Set Times.
 *
 * Plain statistics over recent logs, so every suggestion can show its evidence. Never
 * applied silently: the routine detail shows it with Apply and Not now. Keep in step with
 * ScheduleSuggestions.kt and ScheduleSuggestions.swift (shared cases in
 * tests/scheduleSuggestions.test.ts).
 */
import { percentile } from './routineStats';
import { SetTimesConfig, evaluateSetTimes } from './setTimesSchedule';

const MINUTE = 60_000;
const DAY = 86_400_000;

/** How far back suggestions look. */
export const SUGGESTION_LOOKBACK_DAYS = 60;
/** At least this many matched logs… */
export const MIN_MATCHED_LOGS = 10;
/** …spread over at least this many days. */
export const MIN_SPAN_DAYS = 14;
/** The typical time must be at least this far from the current one. */
export const MIN_SHIFT_MINUTES = 15;
/** The middle half of logs must fall within this many minutes. */
export const MAX_SPREAD_MINUTES = 45;
/** No suggestions this soon after the schedule was changed. */
export const EDIT_COOLDOWN_DAYS = 14;
/** "Not now" hides a suggestion for this long. */
export const DISMISS_DAYS = 30;
/** A log this close to the suggested time counts as "around" it in the explanation. */
const AROUND_MINUTES = 15;

export interface TimeSuggestion {
  /** Stable key for "Not now": routine + the time it would move. */
  key: string;
  fromMinutes: number;
  toMinutes: number;
  /** Logs that completed this time's slots in the lookback. */
  matched: number;
  /** Of those, logged within 15 min of the suggested time. */
  around: number;
  /** Days between the first and last matched log. */
  spanDays: number;
}

const round5 = (m: number) => Math.round(m / 5) * 5;
const wrap = (m: number) => ((m % 1440) + 1440) % 1440;

function localMinuteOfDay(millis: number): number {
  const d = new Date(millis);
  return d.getHours() * 60 + d.getMinutes();
}

/**
 * Suggestions to move an At Set Times routine's times to when they're actually done.
 * `dismissed` maps suggestion keys to when their "Not now" ends.
 */
export function suggestSetTimes(
  routineKey: string,
  schedule: SetTimesConfig,
  createdAtMillis: number,
  logMillis: number[],
  nowMillis: number,
  dismissed: Record<string, number> = {},
): TimeSuggestion[] {
  if (nowMillis - schedule.editedAtMillis < EDIT_COOLDOWN_DAYS * DAY) return [];
  const anchor = Math.max(createdAtMillis, schedule.editedAtMillis, nowMillis - SUGGESTION_LOOKBACK_DAYS * DAY);
  const status = evaluateSetTimes(schedule, logMillis, anchor, nowMillis);

  // Each completed slot: how far its log was from the slot's time, by the slot's time of day.
  const offsetsByTime = new Map<number, Array<{ offset: number; at: number }>>();
  for (const slot of status.slots) {
    if (slot.state !== 'done' || slot.loggedAtMillis == null) continue;
    const t = localMinuteOfDay(slot.atMillis);
    const list = offsetsByTime.get(t) ?? [];
    list.push({ offset: Math.round((slot.loggedAtMillis - slot.atMillis) / MINUTE), at: slot.loggedAtMillis });
    offsetsByTime.set(t, list);
  }

  const times = [...new Set(schedule.timesMinutes)].sort((a, b) => a - b);
  const out: TimeSuggestion[] = [];
  for (const from of times) {
    const entries = offsetsByTime.get(from) ?? [];
    if (entries.length < MIN_MATCHED_LOGS) continue;
    const ats = entries.map((e) => e.at);
    const spanDays = Math.floor((Math.max(...ats) - Math.min(...ats)) / DAY);
    if (spanDays < MIN_SPAN_DAYS) continue;
    const sorted = entries.map((e) => e.offset).sort((a, b) => a - b);
    if (percentile(sorted, 0.75) - percentile(sorted, 0.25) > MAX_SPREAD_MINUTES) continue;
    const shift = round5(percentile(sorted, 0.5));
    if (Math.abs(shift) < MIN_SHIFT_MINUTES) continue;
    const to = wrap(from + shift);
    // Don't land on or cross another of the routine's times.
    if (times.some((t) => t !== from && (t === to || (from < t) !== (to < t)))) continue;
    const key = `${routineKey}:${from}`;
    if ((dismissed[key] ?? 0) > nowMillis) continue;
    out.push({
      key,
      fromMinutes: from,
      toMinutes: to,
      matched: entries.length,
      around: sorted.filter((o) => Math.abs(o - shift) <= AROUND_MINUTES).length,
      spanDays,
    });
  }
  return out;
}

/** The schedule with a suggestion applied. */
export function applyTimeSuggestion<T extends { timesMinutes: number[] }>(schedule: T, s: TimeSuggestion): T {
  return {
    ...schedule,
    timesMinutes: [...new Set(schedule.timesMinutes.map((t) => (t === s.fromMinutes ? s.toMinutes : t)))].sort((a, b) => a - b),
  };
}
