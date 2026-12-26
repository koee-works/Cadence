import { RoutineUrgency, ScheduleRuleType } from '../models/types';
import { computeNextDailyLoopOccurrence } from './scheduleEngine';
import { SetTimesConfig, nextSlotAfter } from './setTimesSchedule';

/**
 * The Summary page's Upcoming timeline: every occurrence expected in the next 24 hours,
 * assuming each one is logged on time (an overdue one is assumed logged now).
 * Keep in step with Upcoming.kt.
 */

export const UPCOMING_HORIZON_MS = 24 * 3_600_000;
/** A 1-minute interval would otherwise fill the day; nobody needs more than this per routine. */
export const MAX_PER_ROUTINE = 48;
const MINUTE = 60_000;

export type OccurrenceStatus =
  /** Its current due time has passed. */
  | 'OVERDUE'
  /** Its current due time: what the dashboard shows now. */
  | 'NEXT'
  /** Expected later, if the ones before it are logged on time. */
  | 'PROJECTED';

export interface UpcomingRoutine {
  id: number;
  ruleType: ScheduleRuleType;
  isActive: boolean;
  urgency: RoutineUrgency;
  /** The current due time, as the dashboard has it. */
  dueMillis: number | null;
  intervalMinutes: number;
  loopWindowStartMinutes: number;
  loopWindowEndMinutes: number;
  setTimes: SetTimesConfig | null;
  dependsOnId: number | null;
  dependencyDelayMinutes: number;
}

export interface Occurrence {
  routineId: number;
  atMillis: number;
  status: OccurrenceStatus;
}

function eligible(r: UpcomingRoutine): boolean {
  return r.isActive && r.ruleType !== 'MANUAL_ONLY' && r.urgency !== 'ON_DEMAND' && r.urgency !== 'PAUSED';
}

/** The occurrence after one logged at `at`, by the routine's own rule. */
function step(r: UpcomingRoutine, at: number): number | null {
  switch (r.ruleType) {
    case 'AFTER_COMPLETION':
      return at + Math.max(1, r.intervalMinutes) * MINUTE;
    case 'DAILY_LOOP':
      return computeNextDailyLoopOccurrence(at, r.intervalMinutes, r.loopWindowStartMinutes, r.loopWindowEndMinutes);
    case 'SET_TIMES':
      return r.setTimes ? nextSlotAfter(r.setTimes, at) : null;
    default:
      return null;
  }
}

export function projectUpcoming(routines: UpcomingRoutine[], nowMillis: number): Occurrence[] {
  const horizon = nowMillis + UPCOMING_HORIZON_MS;
  const byRoutine = new Map<number, Occurrence[]>();
  const push = (id: number, o: Occurrence) => {
    const list = byRoutine.get(id) ?? [];
    if (list.length < MAX_PER_ROUTINE) list.push(o);
    byRoutine.set(id, list);
  };

  // The routine's current due time, then its own repeats.
  const current = (r: UpcomingRoutine): number | null => {
    if (r.dueMillis == null) return null;
    const overdue = r.dueMillis < nowMillis;
    if (r.dueMillis > horizon) return null;
    push(r.id, { routineId: r.id, atMillis: r.dueMillis, status: overdue ? 'OVERDUE' : 'NEXT' });
    // At Set Times keeps its calendar: repeats are the slots after now. Others count from
    // when the current one is logged: on time, or now if it's already overdue.
    if (r.ruleType === 'SET_TIMES') return Math.max(r.dueMillis, nowMillis);
    return overdue ? nowMillis : r.dueMillis;
  };

  const eligibleRoutines = routines.filter(eligible);
  for (const r of eligibleRoutines) {
    if (r.ruleType === 'AFTER_DEPENDENCY') continue;
    let cursor = current(r);
    while (cursor != null) {
      const next = step(r, cursor);
      if (next == null || next > horizon || (byRoutine.get(r.id)?.length ?? 0) >= MAX_PER_ROUTINE) break;
      push(r.id, { routineId: r.id, atMillis: next, status: 'PROJECTED' });
      cursor = next;
    }
  }

  // After Another Routine: a delay after each of the prerequisite's occurrences. Resolved in
  // passes so a chain (A → B → C) fills in; five passes covers any sensible chain.
  const dependents = eligibleRoutines.filter((r) => r.ruleType === 'AFTER_DEPENDENCY');
  const done = new Set<number>();
  for (let pass = 0; pass < 5 && done.size < dependents.length; pass++) {
    for (const r of dependents) {
      if (done.has(r.id)) continue;
      const parent = r.dependsOnId != null ? routines.find((p) => p.id === r.dependsOnId) : undefined;
      const parentIsDependent = parent?.ruleType === 'AFTER_DEPENDENCY' && eligible(parent);
      if (parentIsDependent && !done.has(parent!.id)) continue; // wait for the parent's own pass
      current(r);
      const delay = Math.max(0, r.dependencyDelayMinutes) * MINUTE;
      for (const p of byRoutine.get(r.dependsOnId ?? -1) ?? []) {
        const at = (p.status === 'OVERDUE' ? nowMillis : p.atMillis) + delay;
        if (at > horizon) break;
        push(r.id, { routineId: r.id, atMillis: at, status: 'PROJECTED' });
      }
      done.add(r.id);
    }
  }

  return [...byRoutine.values()].flat().sort((a, b) => a.atMillis - b.atMillis || a.routineId - b.routineId);
}

/** One row of the timeline: the overdue row, or a clock hour, in order from now. */
export interface UpcomingHour {
  /** null for the overdue row. */
  hourStartMillis: number | null;
  occurrences: Occurrence[];
  /** True for the first hour of a new day (draws the "Tomorrow" divider). */
  startsNewDay: boolean;
}

function startOfHour(millis: number): number {
  const d = new Date(millis);
  d.setMinutes(0, 0, 0);
  return d.getTime();
}

/** Occurrences laid out by hour: overdue first, then each hour with something in it, plus the current hour. */
export function upcomingHours(occurrences: Occurrence[], nowMillis: number): UpcomingHour[] {
  const rows: UpcomingHour[] = [];
  const overdue = occurrences.filter((o) => o.status === 'OVERDUE');
  if (overdue.length) rows.push({ hourStartMillis: null, occurrences: overdue, startsNewDay: false });
  const nowHour = startOfHour(nowMillis);
  const byHour = new Map<number, Occurrence[]>([[nowHour, []]]);
  for (const o of occurrences) {
    if (o.status === 'OVERDUE') continue;
    const h = startOfHour(o.atMillis);
    byHour.set(h, [...(byHour.get(h) ?? []), o]);
  }
  const today = new Date(nowMillis).getDate();
  let crossed = false;
  for (const h of [...byHour.keys()].sort((a, b) => a - b)) {
    const newDay = !crossed && new Date(h).getDate() !== today;
    if (newDay) crossed = true;
    rows.push({ hourStartMillis: h, occurrences: byHour.get(h)!, startsNewDay: newDay });
  }
  return rows;
}
