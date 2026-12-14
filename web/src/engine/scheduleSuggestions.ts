/**
 * Smart schedule suggestions (docs/insights.md, step 2), for every rule with a schedule:
 *
 * - At Set Times: move a time to when it's actually done.
 * - From Logged Event: change the interval to the typical time between logs.
 * - Loop in Day: change the interval to the typical gap within a day, and the start time to
 *   when the first log of the day usually happens.
 * - Dependent Chain: change the delay to the typical time after the prerequisite.
 *
 * On-Demand has no schedule, so nothing to suggest. Plain statistics over recent logs, so
 * every suggestion can show its evidence; never applied silently. Keep in step with
 * ScheduleSuggestions.kt and ScheduleSuggestions.swift (shared cases in
 * tests/scheduleSuggestions.test.ts).
 */
import type { ScheduleRuleType } from '../models/types';
import { percentile } from './routineStats';
import { SetTimesConfig, evaluateSetTimes } from './setTimesSchedule';

const MINUTE = 60_000;
const DAY = 86_400_000;

/** How far back suggestions look. */
export const SUGGESTION_LOOKBACK_DAYS = 60;
/** At least this many samples… */
export const MIN_MATCHED_LOGS = 10;
/** …spread over at least this many days. */
export const MIN_SPAN_DAYS = 14;
/** The typical value must be at least this far from the current one. */
export const MIN_SHIFT_MINUTES = 15;
/** The middle half of samples must fall within this many minutes (or half the typical value, if more). */
export const MAX_SPREAD_MINUTES = 45;
/** No suggestions this soon after the schedule was changed. */
export const EDIT_COOLDOWN_DAYS = 14;
/** "Not now" hides a suggestion for this long. */
export const DISMISS_DAYS = 30;
/** A sample this close to the suggested value counts as "around" it in the explanation. */
const AROUND_MINUTES = 15;
/** Gaps longer than this many intervals (a night, a trip) aren't evidence for an interval. */
const MAX_GAP_INTERVALS = 2.5;

export type SuggestionKind = 'SET_TIME' | 'INTERVAL' | 'LOOP_START' | 'DELAY';

export interface TimeSuggestion {
  /** Stable key for "Not now": routine + what it would change. */
  key: string;
  kind: SuggestionKind;
  /** Current value: minute of day (SET_TIME, LOOP_START) or minutes (INTERVAL, DELAY). */
  fromMinutes: number;
  toMinutes: number;
  /** Samples behind it: logs, gaps, days or chains. */
  matched: number;
  /** Of those, within the "around" tolerance of the suggested value. */
  around: number;
  /** Days between the first and last sample. */
  spanDays: number;
}

export interface SuggestionRoutine {
  syncUuid: string;
  ruleType: ScheduleRuleType;
  intervalMinutes: number;
  loopWindowStartMinutes: number;
  loopWindowEndMinutes: number;
  dependencyDelayMinutes: number;
  createdAtMillis: number;
  setTimes?: SetTimesConfig | null;
}

export interface SuggestionInput {
  routine: SuggestionRoutine;
  logMillis: number[];
  /** Dependent Chain: the prerequisite's log times. */
  parentLogMillis?: number[];
  nowMillis: number;
  /** Suggestion key → when its "Not now" ends. */
  dismissed?: Record<string, number>;
  /** When this device last changed the routine's schedule (rules other than At Set Times). */
  scheduleEditedAtMillis?: number | null;
}

interface Sample {
  /** Minutes: an offset, a gap, a minute of day or a delay. */
  value: number;
  at: number;
}

const roundTo = (m: number, step: number) => Math.round(m / step) * step;
const wrap = (m: number) => ((m % 1440) + 1440) % 1440;

function localMinuteOfDay(millis: number): number {
  const d = new Date(millis);
  return d.getHours() * 60 + d.getMinutes();
}

function localDayKey(millis: number): string {
  const d = new Date(millis);
  return `${d.getFullYear()}-${d.getMonth()}-${d.getDate()}`;
}

/**
 * The common test: enough samples over enough days, consistent, and far enough from the
 * current value. Returns the suggested value and its evidence, or null.
 */
function shift(
  samples: Sample[],
  current: number,
  opts: { step: number; minShift: number; relativeSpread?: boolean; aroundTolerance?: (to: number) => number },
): { to: number; matched: number; around: number; spanDays: number } | null {
  if (samples.length < MIN_MATCHED_LOGS) return null;
  const ats = samples.map((s) => s.at);
  const spanDays = Math.floor((Math.max(...ats) - Math.min(...ats)) / DAY);
  if (spanDays < MIN_SPAN_DAYS) return null;
  const sorted = samples.map((s) => s.value).sort((a, b) => a - b);
  const median = percentile(sorted, 0.5);
  const spreadLimit = opts.relativeSpread ? Math.max(MAX_SPREAD_MINUTES, median / 2) : MAX_SPREAD_MINUTES;
  if (percentile(sorted, 0.75) - percentile(sorted, 0.25) > spreadLimit) return null;
  const to = roundTo(median, opts.step);
  if (Math.abs(to - current) < opts.minShift) return null;
  const tolerance = opts.aroundTolerance?.(to) ?? AROUND_MINUTES;
  return { to, matched: sorted.length, around: sorted.filter((v) => Math.abs(v - to) <= tolerance).length, spanDays };
}

function setTimeSuggestions(input: SuggestionInput, schedule: SetTimesConfig, from: number): TimeSuggestion[] {
  const { routine, nowMillis } = input;
  const status = evaluateSetTimes(schedule, input.logMillis, from, nowMillis);
  // Each completed slot: how far its log was from the slot's time, by the slot's time of day.
  const byTime = new Map<number, Sample[]>();
  for (const slot of status.slots) {
    if (slot.state !== 'done' || slot.loggedAtMillis == null) continue;
    const t = localMinuteOfDay(slot.atMillis);
    const list = byTime.get(t) ?? [];
    list.push({ value: Math.round((slot.loggedAtMillis - slot.atMillis) / MINUTE), at: slot.loggedAtMillis });
    byTime.set(t, list);
  }
  const times = [...new Set(schedule.timesMinutes)].sort((a, b) => a - b);
  const out: TimeSuggestion[] = [];
  for (const t of times) {
    const s = shift(byTime.get(t) ?? [], 0, { step: 5, minShift: MIN_SHIFT_MINUTES });
    if (!s) continue;
    const to = wrap(t + s.to);
    // Don't land on or cross another of the routine's times.
    if (times.some((o) => o !== t && (o === to || (t < o) !== (to < o)))) continue;
    // Keys for this kind stay `uuid:minute`, as when only At Set Times had suggestions.
    out.push({ key: `${routine.syncUuid}:${t}`, kind: 'SET_TIME', fromMinutes: t, toMinutes: to, matched: s.matched, around: s.around, spanDays: s.spanDays });
  }
  return out;
}

/** Interval step: 5 min under 2 hours, 15 min from there. */
const intervalStep = (minutes: number) => (minutes < 120 ? 5 : 15);
const intervalTolerance = (to: number) => Math.max(AROUND_MINUTES, Math.round(to * 0.1));
const intervalMinShift = (current: number) => Math.max(MIN_SHIFT_MINUTES, Math.round(current * 0.1));

function intervalSuggestion(input: SuggestionInput, logs: number[], sameDayOnly: boolean, minimum: number): TimeSuggestion | null {
  const { routine } = input;
  const current = Math.max(1, routine.intervalMinutes);
  const samples: Sample[] = [];
  for (let i = 1; i < logs.length; i++) {
    if (sameDayOnly && localDayKey(logs[i]) !== localDayKey(logs[i - 1])) continue;
    const gap = (logs[i] - logs[i - 1]) / MINUTE;
    if (gap > current * MAX_GAP_INTERVALS) continue;
    samples.push({ value: gap, at: logs[i] });
  }
  const median = samples.length ? percentile(samples.map((s) => s.value).sort((a, b) => a - b), 0.5) : current;
  const s = shift(samples, current, {
    step: intervalStep(median),
    minShift: intervalMinShift(current),
    relativeSpread: true,
    aroundTolerance: intervalTolerance,
  });
  if (!s || s.to < minimum) return null;
  return { key: `${routine.syncUuid}:INTERVAL`, kind: 'INTERVAL', fromMinutes: current, toMinutes: s.to, matched: s.matched, around: s.around, spanDays: s.spanDays };
}

function loopStartSuggestion(input: SuggestionInput, logs: number[]): TimeSuggestion | null {
  const { routine } = input;
  const firstByDay = new Map<string, number>();
  for (const t of logs) if (!firstByDay.has(localDayKey(t))) firstByDay.set(localDayKey(t), t);
  const samples = [...firstByDay.values()].map((t) => ({ value: localMinuteOfDay(t), at: t }));
  const s = shift(samples, routine.loopWindowStartMinutes, { step: 5, minShift: MIN_SHIFT_MINUTES });
  // Keep at least one interval inside the window.
  if (!s || s.to + Math.max(15, routine.intervalMinutes) > routine.loopWindowEndMinutes) return null;
  return { key: `${routine.syncUuid}:LOOP_START`, kind: 'LOOP_START', fromMinutes: routine.loopWindowStartMinutes, toMinutes: s.to, matched: s.matched, around: s.around, spanDays: s.spanDays };
}

function delaySuggestion(input: SuggestionInput, logs: number[], from: number): TimeSuggestion | null {
  const { routine } = input;
  const parents = (input.parentLogMillis ?? []).filter((t) => t >= from).sort((a, b) => a - b);
  // Each prerequisite log and the first log after it, before the next prerequisite log.
  const samples: Sample[] = [];
  let li = 0;
  for (let p = 0; p < parents.length; p++) {
    while (li < logs.length && logs[li] < parents[p]) li++;
    if (li >= logs.length) break;
    const next = parents[p + 1] ?? Infinity;
    if (logs[li] < next) samples.push({ value: (logs[li] - parents[p]) / MINUTE, at: logs[li] });
  }
  const current = Math.max(0, routine.dependencyDelayMinutes);
  const s = shift(samples, current, { step: 5, minShift: MIN_SHIFT_MINUTES });
  if (!s) return null;
  return { key: `${routine.syncUuid}:DELAY`, kind: 'DELAY', fromMinutes: current, toMinutes: Math.max(0, s.to), matched: s.matched, around: s.around, spanDays: s.spanDays };
}

/** Suggestions for a routine. Empty when none qualify. */
export function suggestForRoutine(input: SuggestionInput): TimeSuggestion[] {
  const { routine, nowMillis } = input;
  const edited = Math.max(
    routine.ruleType === 'SET_TIMES' ? (routine.setTimes?.editedAtMillis ?? 0) : 0,
    input.scheduleEditedAtMillis ?? 0,
  );
  if (nowMillis - edited < EDIT_COOLDOWN_DAYS * DAY) return [];
  const from = Math.max(routine.createdAtMillis, edited, nowMillis - SUGGESTION_LOOKBACK_DAYS * DAY);
  const logs = input.logMillis.filter((t) => t >= from && t <= nowMillis).sort((a, b) => a - b);

  let out: TimeSuggestion[] = [];
  switch (routine.ruleType) {
    case 'SET_TIMES':
      if (routine.setTimes) out = setTimeSuggestions({ ...input, logMillis: logs }, routine.setTimes, from);
      break;
    case 'AFTER_COMPLETION': {
      const s = intervalSuggestion(input, logs, false, 5);
      if (s) out = [s];
      break;
    }
    case 'DAILY_LOOP':
      out = [loopStartSuggestion(input, logs), intervalSuggestion(input, logs, true, 15)].filter(
        (s): s is TimeSuggestion => s != null,
      );
      break;
    case 'AFTER_DEPENDENCY': {
      const s = delaySuggestion(input, logs, from);
      if (s) out = [s];
      break;
    }
    case 'MANUAL_ONLY':
      break;
  }
  const dismissed = input.dismissed ?? {};
  return out.filter((s) => (dismissed[s.key] ?? 0) <= nowMillis);
}

/**
 * At Set Times only, kept for callers that have just the schedule.
 * @deprecated Use suggestForRoutine.
 */
export function suggestSetTimes(
  routineKey: string,
  schedule: SetTimesConfig,
  createdAtMillis: number,
  logMillis: number[],
  nowMillis: number,
  dismissed: Record<string, number> = {},
): TimeSuggestion[] {
  return suggestForRoutine({
    routine: {
      syncUuid: routineKey,
      ruleType: 'SET_TIMES',
      intervalMinutes: 0,
      loopWindowStartMinutes: 0,
      loopWindowEndMinutes: 0,
      dependencyDelayMinutes: 0,
      createdAtMillis,
      setTimes: schedule,
    },
    logMillis,
    nowMillis,
    dismissed,
  });
}

/** The At Set Times schedule with a SET_TIME suggestion applied. */
export function applyTimeSuggestion<T extends { timesMinutes: number[] }>(schedule: T, s: TimeSuggestion): T {
  return {
    ...schedule,
    timesMinutes: [...new Set(schedule.timesMinutes.map((t) => (t === s.fromMinutes ? s.toMinutes : t)))].sort((a, b) => a - b),
  };
}

/** The routine fields a suggestion changes. */
export function suggestionChanges(s: TimeSuggestion): {
  intervalMinutes?: number;
  loopWindowStartMinutes?: number;
  dependencyDelayMinutes?: number;
} {
  switch (s.kind) {
    case 'INTERVAL':
      return { intervalMinutes: s.toMinutes };
    case 'LOOP_START':
      return { loopWindowStartMinutes: s.toMinutes };
    case 'DELAY':
      return { dependencyDelayMinutes: s.toMinutes };
    case 'SET_TIME':
      return {};
  }
}
