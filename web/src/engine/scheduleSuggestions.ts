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
/**
 * Gaps longer than this many times the typical (median) gap — a night, a trip — aren't
 * evidence for an interval. Measured against what you actually do, not the setting, so a
 * badly set interval can still be corrected.
 */
const MAX_GAP_TYPICAL = 2.5;
/** Recent weeks count most: a sample's weight halves every this many days. */
export const RECENCY_HALF_LIFE_DAYS = 21;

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

/** Why one candidate (one time, the interval, the start, the delay) gave no suggestion. */
/** What a candidate's samples are: logs (At Set Times), gaps between logs, days with a first log, or logs after the prerequisite. */
export type SampleUnit = 'logs' | 'gaps' | 'days' | 'chains';

type Outcome = { reason: 'few'; matched: number; spanDays: number; unit: SampleUnit } | { reason: 'spread' } | { reason: 'matches' };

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
 * Percentile of weighted values. Generalises the linear (type 7) percentile used elsewhere:
 * with equal weights it gives exactly the same answer. Keep in step with the Kotlin/Swift ports.
 */
export function weightedPercentile(items: { value: number; weight: number }[], p: number): number {
  if (items.length === 0) return 0;
  if (items.length === 1) return items[0].value;
  const sorted = [...items].sort((a, b) => a.value - b.value);
  const total = sorted.reduce((sum, x) => sum + x.weight, 0);
  const span = total - sorted[sorted.length - 1].weight;
  if (span <= 0) return sorted[sorted.length - 1].value;
  // Position of each value on 0..1: the weight below it, over the weight below the last.
  let below = 0;
  const pos = sorted.map((x) => {
    const at = below / span;
    below += x.weight;
    return at;
  });
  for (let i = 1; i < sorted.length; i++) {
    if (p <= pos[i]) {
      const f = pos[i] === pos[i - 1] ? 0 : (p - pos[i - 1]) / (pos[i] - pos[i - 1]);
      return sorted[i - 1].value + (sorted[i].value - sorted[i - 1].value) * f;
    }
  }
  return sorted[sorted.length - 1].value;
}

const recencyWeight = (at: number, now: number) => 0.5 ** (Math.max(0, now - at) / DAY / RECENCY_HALF_LIFE_DAYS);

/**
 * The common test: enough samples over enough days, consistent, and far enough from the
 * current value. Returns the suggested value and its evidence, or null.
 */
function shift(
  samples: Sample[],
  current: number,
  now: number,
  opts: { step: number; minShift: number; unit: SampleUnit; relativeSpread?: boolean; aroundTolerance?: (to: number) => number },
  trace: Outcome[],
): { to: number; matched: number; around: number; spanDays: number } | null {
  const ats = samples.map((s) => s.at);
  const spanDays = samples.length ? Math.floor((Math.max(...ats) - Math.min(...ats)) / DAY) : 0;
  if (samples.length < MIN_MATCHED_LOGS || spanDays < MIN_SPAN_DAYS) {
    trace.push({ reason: 'few', matched: samples.length, spanDays, unit: opts.unit });
    return null;
  }
  // Median and spread lean towards recent weeks, so a routine that's changing is followed
  // sooner; the counts (gates and "around N of M") stay plain.
  const sorted = samples.map((s) => s.value).sort((a, b) => a - b);
  const weighted = samples.map((s) => ({ value: s.value, weight: recencyWeight(s.at, now) }));
  const median = weightedPercentile(weighted, 0.5);
  const spreadLimit = opts.relativeSpread ? Math.max(MAX_SPREAD_MINUTES, median / 2) : MAX_SPREAD_MINUTES;
  if (weightedPercentile(weighted, 0.75) - weightedPercentile(weighted, 0.25) > spreadLimit) {
    trace.push({ reason: 'spread' });
    return null;
  }
  const to = roundTo(median, opts.step);
  if (Math.abs(to - current) < opts.minShift) {
    trace.push({ reason: 'matches' });
    return null;
  }
  const tolerance = opts.aroundTolerance?.(to) ?? AROUND_MINUTES;
  return { to, matched: sorted.length, around: sorted.filter((v) => Math.abs(v - to) <= tolerance).length, spanDays };
}

function setTimeSuggestions(input: SuggestionInput, schedule: SetTimesConfig, from: number, trace: Outcome[]): TimeSuggestion[] {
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
    const s = shift(byTime.get(t) ?? [], 0, nowMillis, { step: 5, minShift: MIN_SHIFT_MINUTES, unit: 'logs' }, trace);
    if (!s) continue;
    const to = wrap(t + s.to);
    // Don't land on or cross another of the routine's times.
    if (times.some((o) => o !== t && (o === to || (t < o) !== (to < o)))) {
      trace.push({ reason: 'matches' });
      continue;
    }
    // Keys for this kind stay `uuid:minute`, as when only At Set Times had suggestions.
    out.push({ key: `${routine.syncUuid}:${t}`, kind: 'SET_TIME', fromMinutes: t, toMinutes: to, matched: s.matched, around: s.around, spanDays: s.spanDays });
  }
  return out;
}

/** Interval step: 5 min under 2 hours, 15 min from there. */
const intervalStep = (minutes: number) => (minutes < 120 ? 5 : 15);
const intervalTolerance = (to: number) => Math.max(AROUND_MINUTES, Math.round(to * 0.1));
const intervalMinShift = (current: number) => Math.max(MIN_SHIFT_MINUTES, Math.round(current * 0.1));

function intervalSuggestion(
  input: SuggestionInput,
  logs: number[],
  sameDayOnly: boolean,
  minimum: number,
  trace: Outcome[],
): TimeSuggestion | null {
  const { routine } = input;
  const current = Math.max(1, routine.intervalMinutes);
  const gaps: Sample[] = [];
  for (let i = 1; i < logs.length; i++) {
    if (sameDayOnly && localDayKey(logs[i]) !== localDayKey(logs[i - 1])) continue;
    gaps.push({ value: (logs[i] - logs[i - 1]) / MINUTE, at: logs[i] });
  }
  const typical = percentile(gaps.map((g) => g.value).sort((a, b) => a - b), 0.5);
  const samples = gaps.filter((g) => g.value <= typical * MAX_GAP_TYPICAL);
  const median = samples.length ? percentile(samples.map((s) => s.value).sort((a, b) => a - b), 0.5) : current;
  const s = shift(samples, current, input.nowMillis, {
    step: intervalStep(median),
    minShift: intervalMinShift(current),
    unit: 'gaps',
    relativeSpread: true,
    aroundTolerance: intervalTolerance,
  }, trace);
  if (!s) return null;
  if (s.to < minimum) {
    trace.push({ reason: 'matches' });
    return null;
  }
  return { key: `${routine.syncUuid}:INTERVAL`, kind: 'INTERVAL', fromMinutes: current, toMinutes: s.to, matched: s.matched, around: s.around, spanDays: s.spanDays };
}

function loopStartSuggestion(input: SuggestionInput, logs: number[], trace: Outcome[]): TimeSuggestion | null {
  const { routine } = input;
  const firstByDay = new Map<string, number>();
  for (const t of logs) if (!firstByDay.has(localDayKey(t))) firstByDay.set(localDayKey(t), t);
  const samples = [...firstByDay.values()].map((t) => ({ value: localMinuteOfDay(t), at: t }));
  const s = shift(samples, routine.loopWindowStartMinutes, input.nowMillis, { step: 5, minShift: MIN_SHIFT_MINUTES, unit: 'days' }, trace);
  if (!s) return null;
  // Keep at least one interval inside the window.
  if (s.to + Math.max(15, routine.intervalMinutes) > routine.loopWindowEndMinutes) {
    trace.push({ reason: 'matches' });
    return null;
  }
  return { key: `${routine.syncUuid}:LOOP_START`, kind: 'LOOP_START', fromMinutes: routine.loopWindowStartMinutes, toMinutes: s.to, matched: s.matched, around: s.around, spanDays: s.spanDays };
}

function delaySuggestion(input: SuggestionInput, logs: number[], from: number, trace: Outcome[]): TimeSuggestion | null {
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
  const s = shift(samples, current, input.nowMillis, { step: 5, minShift: MIN_SHIFT_MINUTES, unit: 'chains' }, trace);
  if (!s) return null;
  return { key: `${routine.syncUuid}:DELAY`, kind: 'DELAY', fromMinutes: current, toMinutes: Math.max(0, s.to), matched: s.matched, around: s.around, spanDays: s.spanDays };
}

interface Evaluation {
  /** Qualifying suggestions, before "Hide for 30 Days" is applied. */
  all: TimeSuggestion[];
  trace: Outcome[];
  /** Set when a recent schedule edit holds suggestions back. */
  cooldownUntilMillis: number | null;
}

function evaluate(input: SuggestionInput): Evaluation {
  const { routine, nowMillis } = input;
  const edited = Math.max(
    routine.ruleType === 'SET_TIMES' ? (routine.setTimes?.editedAtMillis ?? 0) : 0,
    input.scheduleEditedAtMillis ?? 0,
  );
  if (nowMillis - edited < EDIT_COOLDOWN_DAYS * DAY) {
    return { all: [], trace: [], cooldownUntilMillis: edited + EDIT_COOLDOWN_DAYS * DAY };
  }
  const from = Math.max(routine.createdAtMillis, edited, nowMillis - SUGGESTION_LOOKBACK_DAYS * DAY);
  const logs = input.logMillis.filter((t) => t >= from && t <= nowMillis).sort((a, b) => a - b);
  const trace: Outcome[] = [];

  let all: TimeSuggestion[] = [];
  switch (routine.ruleType) {
    case 'SET_TIMES':
      if (routine.setTimes) all = setTimeSuggestions({ ...input, logMillis: logs }, routine.setTimes, from, trace);
      break;
    case 'AFTER_COMPLETION': {
      const s = intervalSuggestion(input, logs, false, 5, trace);
      if (s) all = [s];
      break;
    }
    case 'DAILY_LOOP':
      all = [loopStartSuggestion(input, logs, trace), intervalSuggestion(input, logs, true, 15, trace)].filter(
        (s): s is TimeSuggestion => s != null,
      );
      break;
    case 'AFTER_DEPENDENCY': {
      const s = delaySuggestion(input, logs, from, trace);
      if (s) all = [s];
      break;
    }
    case 'MANUAL_ONLY':
      break;
  }
  return { all, trace, cooldownUntilMillis: null };
}

const visible = (all: TimeSuggestion[], input: SuggestionInput) =>
  all.filter((s) => (input.dismissed?.[s.key] ?? 0) <= input.nowMillis);

/** Suggestions for a routine. Empty when none qualify. */
export function suggestForRoutine(input: SuggestionInput): TimeSuggestion[] {
  return visible(evaluate(input).all, input);
}

/**
 * What the Suggested Timing row in a routine's details shows: the suggestions, or why
 * there are none right now. Keep in step with ScheduleSuggestions.kt / .swift.
 */
export type TimingStatus =
  | { kind: 'suggestions'; suggestions: TimeSuggestion[] }
  /** On-Demand: no schedule to tune. */
  | { kind: 'noSchedule' }
  | { kind: 'paused' }
  /** Shared profile, and this person isn't its owner. */
  | { kind: 'ownerOnly' }
  /** The schedule was changed recently; suggestions resume at untilMillis. */
  | { kind: 'cooldown'; untilMillis: number }
  /** Every suggestion was hidden with "Hide for 30 Days"; the first comes back at untilMillis. */
  | { kind: 'hidden'; untilMillis: number; keys: string[] }
  /** Not enough evidence yet: best progress towards MIN_MATCHED_LOGS over MIN_SPAN_DAYS. */
  | { kind: 'collecting'; samples: number; spanDays: number; unit: SampleUnit }
  /** Enough logs, but the timing varies too much to pick one value. */
  | { kind: 'varies' }
  /** Enough logs, and the schedule already fits them. */
  | { kind: 'matches' };

const defaultUnit = (rule: ScheduleRuleType): SampleUnit =>
  rule === 'AFTER_COMPLETION' || rule === 'DAILY_LOOP' ? 'gaps' : rule === 'AFTER_DEPENDENCY' ? 'chains' : 'logs';

export function timingStatus(input: SuggestionInput, who: { isOwner: boolean; isActive: boolean }): TimingStatus {
  if (input.routine.ruleType === 'MANUAL_ONLY') return { kind: 'noSchedule' };
  if (!who.isActive) return { kind: 'paused' };
  if (!who.isOwner) return { kind: 'ownerOnly' };
  const e = evaluate(input);
  if (e.cooldownUntilMillis != null) return { kind: 'cooldown', untilMillis: e.cooldownUntilMillis };
  const shown = visible(e.all, input);
  if (shown.length) return { kind: 'suggestions', suggestions: shown };
  if (e.all.length) {
    const ends = e.all.map((s) => input.dismissed?.[s.key] ?? 0);
    return { kind: 'hidden', untilMillis: Math.min(...ends), keys: e.all.map((s) => s.key) };
  }
  const few = e.trace.filter((o): o is Extract<Outcome, { reason: 'few' }> => o.reason === 'few');
  if (few.length === e.trace.length) {
    // Nothing traced (e.g. no times set yet) counts as no evidence.
    const best = few.reduce<Extract<Outcome, { reason: 'few' }> | null>((b, o) => (!b || o.matched > b.matched ? o : b), null);
    return { kind: 'collecting', samples: best?.matched ?? 0, spanDays: best?.spanDays ?? 0, unit: best?.unit ?? defaultUnit(input.routine.ruleType) };
  }
  if (e.trace.some((o) => o.reason === 'spread')) return { kind: 'varies' };
  return { kind: 'matches' };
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
