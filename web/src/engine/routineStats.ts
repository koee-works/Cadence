/**
 * Routine stats for the routine detail Stats section (docs/insights.md).
 *
 * Pure functions over a routine's logs and settings, computed on the device. Medians and
 * percentiles rather than averages, so one forgotten log doesn't skew the numbers.
 * Keep in step with RoutineStats.kt and RoutineStats.swift (shared cases in
 * tests/routineStats.test.ts).
 */
import type { ScheduleRuleType } from '../models/types';
import { computeNextDailyLoopOccurrence } from './scheduleEngine';
import { SetTimesSchedule, evaluateSetTimes } from './setTimesSchedule';

const MINUTE = 60_000;
const DAY = 86_400_000;
/** A log this close after its due time still counts as on time. */
export const ON_TIME_TOLERANCE_MINUTES = 5;

export type StatsRange = 7 | 30 | 90 | 'ALL';
export const STATS_RANGES: Array<[StatsRange, string]> = [
  [7, '7 days'],
  [30, '30 days'],
  [90, '90 days'],
  ['ALL', 'All'],
];

export interface StatsLog {
  loggedAtMillis: number;
  loggedByName?: string | null;
}

export interface StatsRoutine {
  ruleType: ScheduleRuleType;
  intervalMinutes: number;
  loopWindowStartMinutes: number;
  loopWindowEndMinutes: number;
  dependencyDelayMinutes: number;
  createdAtMillis: number;
  setTimes?: (SetTimesSchedule & { editedAtMillis?: number }) | null;
}

export interface StatsInput {
  routine: StatsRoutine;
  logs: StatsLog[];
  /** For Dependent Chain: the prerequisite's log times. */
  parentLogMillis?: number[];
  /** Show "Who logged" (shared profiles). */
  shared?: boolean;
  range: StatsRange;
  nowMillis: number;
}

export interface CountBucket {
  startMillis: number;
  count: number;
}

export interface GapStats {
  count: number;
  medianMillis: number;
  p25Millis: number;
  p75Millis: number;
  minMillis: number;
  maxMillis: number;
  /** Equal-width buckets from min to max. */
  histogram: Array<{ fromMillis: number; toMillis: number; count: number }>;
}

export interface OnTimeStats {
  /** Logs (or slots) that had a due time. */
  eligible: number;
  onTime: number;
  percent: number;
  /** Median lateness of the late ones. */
  medianLateMinutes: number | null;
}

export interface MissedStats {
  slots: number;
  missed: number;
  percent: number;
  /** Most-missed slot times, e.g. "8:00 PM · weekends", most first (2+ misses only). */
  worst: Array<{ minuteOfDay: number; weekend: boolean; missed: number }>;
}

export interface RoutineStats {
  rangeStartMillis: number;
  rangeEndMillis: number;
  totalLogs: number;
  /** Logs per day (per week when the range is longer than 90 days). */
  buckets: CountBucket[];
  bucketDays: 1 | 7;
  /** % change vs the previous period of the same length; null when it can't be compared. */
  trendPercent: number | null;
  gaps: GapStats | null;
  /** [weekday Mon=0..Sun=6][hour 0..23] log counts. */
  heatmap: number[][];
  onTime: OnTimeStats | null;
  missed: MissedStats | null;
  streak: { current: number; best: number };
  byMember: Array<{ name: string; count: number }> | null;
}

// ---------------------------------------------------------------------------------------

/** Linear-interpolated percentile of sorted values (p in 0..1). */
export function percentile(sorted: number[], p: number): number {
  if (sorted.length === 0) return 0;
  const idx = (sorted.length - 1) * p;
  const lo = Math.floor(idx);
  const hi = Math.ceil(idx);
  return sorted[lo] + (sorted[hi] - sorted[lo]) * (idx - lo);
}

function startOfLocalDay(millis: number): number {
  const d = new Date(millis);
  return new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
}

function addLocalDays(dayStart: number, days: number): number {
  const d = new Date(dayStart);
  return new Date(d.getFullYear(), d.getMonth(), d.getDate() + days).getTime();
}

/** Days with at least one log: the run ending today (or yesterday) and the best run. */
export function computeStreak(logMillis: number[], nowMillis: number): { current: number; best: number } {
  const days = [...new Set(logMillis.filter((t) => t <= nowMillis).map(startOfLocalDay))].sort((a, b) => a - b);
  if (days.length === 0) return { current: 0, best: 0 };
  let best = 1;
  let run = 1;
  for (let i = 1; i < days.length; i++) {
    run = addLocalDays(days[i - 1], 1) === days[i] ? run + 1 : 1;
    best = Math.max(best, run);
  }
  // `run` is now the run ending on the last logged day; it's current if that's today or yesterday.
  const today = startOfLocalDay(nowMillis);
  const last = days[days.length - 1];
  const current = last === today || last === addLocalDays(today, -1) ? run : 0;
  return { current, best };
}

function gapStats(sortedLogs: number[]): GapStats | null {
  const gaps: number[] = [];
  for (let i = 1; i < sortedLogs.length; i++) gaps.push(sortedLogs[i] - sortedLogs[i - 1]);
  if (gaps.length === 0) return null;
  const sorted = [...gaps].sort((a, b) => a - b);
  const min = sorted[0];
  const max = sorted[sorted.length - 1];
  const bucketCount = Math.min(8, Math.max(1, sorted.length));
  const width = Math.max(1, (max - min) / bucketCount);
  const histogram = Array.from({ length: bucketCount }, (_, i) => ({
    fromMillis: min + i * width,
    toMillis: i === bucketCount - 1 ? max : min + (i + 1) * width,
    count: 0,
  }));
  for (const g of sorted) histogram[Math.min(bucketCount - 1, Math.floor((g - min) / width))].count++;
  return {
    count: gaps.length,
    medianMillis: percentile(sorted, 0.5),
    p25Millis: percentile(sorted, 0.25),
    p75Millis: percentile(sorted, 0.75),
    minMillis: min,
    maxMillis: max,
    histogram,
  };
}

function onTimeFromLateness(latenessMillis: number[]): OnTimeStats | null {
  if (latenessMillis.length === 0) return null;
  const tolerance = ON_TIME_TOLERANCE_MINUTES * MINUTE;
  const late = latenessMillis.filter((l) => l > tolerance).sort((a, b) => a - b);
  const onTime = latenessMillis.length - late.length;
  return {
    eligible: latenessMillis.length,
    onTime,
    percent: Math.round((onTime / latenessMillis.length) * 100),
    medianLateMinutes: late.length ? Math.round(percentile(late, 0.5) / MINUTE) : null,
  };
}

/**
 * Lateness of each log in range against the due time it had, for rules with a due time.
 * Uses the routine's current settings, so a changed interval counts from the new one.
 */
function lateness(input: StatsInput, allSorted: number[], from: number, to: number): number[] | null {
  const r = input.routine;
  const out: number[] = [];
  switch (r.ruleType) {
    case 'AFTER_COMPLETION':
      for (let i = 1; i < allSorted.length; i++) {
        if (allSorted[i] < from || allSorted[i] > to) continue;
        out.push(allSorted[i] - (allSorted[i - 1] + Math.max(1, r.intervalMinutes) * MINUTE));
      }
      return out;
    case 'DAILY_LOOP':
      for (let i = 1; i < allSorted.length; i++) {
        if (allSorted[i] < from || allSorted[i] > to) continue;
        const due = computeNextDailyLoopOccurrence(
          allSorted[i - 1],
          r.intervalMinutes,
          r.loopWindowStartMinutes,
          r.loopWindowEndMinutes,
        );
        out.push(allSorted[i] - due);
      }
      return out;
    case 'AFTER_DEPENDENCY': {
      const parents = [...(input.parentLogMillis ?? [])].sort((a, b) => a - b);
      let p = -1;
      let lastUsedParent = -1;
      for (const t of allSorted) {
        while (p + 1 < parents.length && parents[p + 1] <= t) p++;
        // Each prerequisite log starts one due time; later logs before the next one have none.
        if (p < 0 || p === lastUsedParent) continue;
        lastUsedParent = p;
        if (t < from || t > to) continue;
        out.push(t - (parents[p] + Math.max(0, r.dependencyDelayMinutes) * MINUTE));
      }
      return out;
    }
    default:
      return null;
  }
}

export function computeRoutineStats(input: StatsInput): RoutineStats {
  const { routine, nowMillis } = input;
  const allSorted = input.logs.map((l) => l.loggedAtMillis).filter((t) => t <= nowMillis).sort((a, b) => a - b);
  const todayStart = startOfLocalDay(nowMillis);
  const rangeEnd = addLocalDays(todayStart, 1);
  const rangeStart =
    input.range === 'ALL'
      ? startOfLocalDay(Math.min(allSorted[0] ?? nowMillis, nowMillis))
      : addLocalDays(todayStart, -(input.range - 1));
  const inRange = allSorted.filter((t) => t >= rangeStart && t < rangeEnd);
  const inRangeLogs = input.logs.filter((l) => l.loggedAtMillis >= rangeStart && l.loggedAtMillis < rangeEnd);

  // Counts per day, or per week past 90 days.
  const spanDays = Math.round((rangeEnd - rangeStart) / DAY);
  const bucketDays: 1 | 7 = spanDays > 90 ? 7 : 1;
  const buckets: CountBucket[] = [];
  for (let start = rangeStart; start < rangeEnd; start = addLocalDays(start, bucketDays)) {
    buckets.push({ startMillis: start, count: 0 });
  }
  let bi = 0;
  for (const t of inRange) {
    while (bi + 1 < buckets.length && buckets[bi + 1].startMillis <= t) bi++;
    buckets[bi].count++;
  }

  let trendPercent: number | null = null;
  if (input.range !== 'ALL') {
    const prevStart = addLocalDays(rangeStart, -input.range);
    const previous = allSorted.filter((t) => t >= prevStart && t < rangeStart).length;
    const firstLog = allSorted[0];
    // Only compare when logging started by the previous period's first day, so a partial
    // period doesn't look like a jump.
    if (previous > 0 && firstLog !== undefined && firstLog < addLocalDays(prevStart, 1)) {
      trendPercent = Math.round(((inRange.length - previous) / previous) * 100);
    }
  }

  const heatmap = Array.from({ length: 7 }, () => new Array(24).fill(0));
  for (const t of inRange) {
    const d = new Date(t);
    heatmap[(d.getDay() + 6) % 7][d.getHours()]++;
  }

  let onTime: OnTimeStats | null = null;
  let missed: MissedStats | null = null;
  if (routine.ruleType === 'SET_TIMES' && routine.setTimes) {
    // History, not the tally: count from the schedule's last change, not from a tally reset.
    const anchor = Math.max(rangeStart, routine.createdAtMillis, routine.setTimes.editedAtMillis ?? 0);
    const status = evaluateSetTimes(routine.setTimes, allSorted, anchor, nowMillis);
    const past = status.slots.filter((s) => s.state === 'done' || s.state === 'missed');
    const done = past.filter((s) => s.state === 'done');
    onTime = onTimeFromLateness(done.map((s) => (s.loggedAtMillis ?? s.atMillis) - s.atMillis));
    const missedSlots = past.filter((s) => s.state === 'missed');
    const groups = new Map<string, { minuteOfDay: number; weekend: boolean; missed: number }>();
    for (const s of missedSlots) {
      const d = new Date(s.atMillis);
      const minuteOfDay = d.getHours() * 60 + d.getMinutes();
      const weekend = d.getDay() === 0 || d.getDay() === 6;
      const key = `${minuteOfDay}:${weekend}`;
      const g = groups.get(key) ?? { minuteOfDay, weekend, missed: 0 };
      g.missed++;
      groups.set(key, g);
    }
    missed = past.length
      ? {
          slots: past.length,
          missed: missedSlots.length,
          percent: Math.round((missedSlots.length / past.length) * 100),
          worst: [...groups.values()]
            .filter((g) => g.missed >= 2)
            .sort((a, b) => b.missed - a.missed || a.minuteOfDay - b.minuteOfDay)
            .slice(0, 3),
        }
      : null;
  } else {
    const l = lateness(input, allSorted, rangeStart, rangeEnd - 1);
    onTime = l ? onTimeFromLateness(l) : null;
  }

  let byMember: RoutineStats['byMember'] = null;
  if (input.shared && inRangeLogs.length) {
    const counts = new Map<string, number>();
    for (const l of inRangeLogs) {
      const name = l.loggedByName?.trim() || 'Unknown';
      counts.set(name, (counts.get(name) ?? 0) + 1);
    }
    byMember = [...counts.entries()]
      .map(([name, count]) => ({ name, count }))
      .sort((a, b) => b.count - a.count || a.name.localeCompare(b.name));
  }

  return {
    rangeStartMillis: rangeStart,
    rangeEndMillis: rangeEnd,
    totalLogs: inRange.length,
    buckets,
    bucketDays,
    trendPercent,
    gaps: gapStats(inRange),
    heatmap,
    onTime,
    missed,
    streak: computeStreak(allSorted, nowMillis),
    byMember,
  };
}
