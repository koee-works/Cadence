import { AlertQuality, Routine, RoutineUrgency } from '../models/types';

const MILLIS_PER_MINUTE = 60_000;

function clamp(value: number, min: number, max: number): number {
  return Math.max(min, Math.min(max, value));
}

function minuteOfDayOnSameOrNextDay(
  baseMillis: number,
  minuteOfDay: number,
  addDays: number,
): number {
  const d = new Date(baseMillis);
  d.setDate(d.getDate() + addDays);
  d.setHours(Math.floor(minuteOfDay / 60), minuteOfDay % 60, 0, 0);
  return d.getTime();
}

export function computeNextDailyLoopOccurrence(
  referenceMillis: number,
  intervalMinutes: number,
  windowStartMinutes: number,
  windowEndMinutes: number,
): number {
  const safeInterval = Math.max(15, intervalMinutes);
  const safeStart = clamp(windowStartMinutes, 0, 1439);
  const safeEnd = clamp(windowEndMinutes, 0, 1439);
  const d = new Date(referenceMillis);
  const currentMinuteOfDay = d.getHours() * 60 + d.getMinutes();
  const effectiveEnd = safeEnd > safeStart ? safeEnd : 23 * 60 + 59;

  let candidateMinute = safeStart;
  while (candidateMinute <= effectiveEnd) {
    if (candidateMinute > currentMinuteOfDay) {
      return minuteOfDayOnSameOrNextDay(referenceMillis, candidateMinute, 0);
    }
    candidateMinute += safeInterval;
  }
  return minuteOfDayOnSameOrNextDay(referenceMillis, safeStart, 1);
}

export function computeNextDueAfterLog(
  routine: Pick<
    Routine,
    'isActive' | 'ruleType' | 'intervalMinutes' | 'loopWindowStartMinutes' | 'loopWindowEndMinutes'
  >,
  loggedAtMillis: number,
): number | null {
  if (!routine.isActive) return null;
  switch (routine.ruleType) {
    case 'AFTER_COMPLETION': {
      const interval = Math.max(1, routine.intervalMinutes);
      return loggedAtMillis + interval * MILLIS_PER_MINUTE;
    }
    case 'DAILY_LOOP':
      return computeNextDailyLoopOccurrence(
        loggedAtMillis,
        routine.intervalMinutes,
        routine.loopWindowStartMinutes,
        routine.loopWindowEndMinutes,
      );
    case 'AFTER_DEPENDENCY':
    case 'MANUAL_ONLY':
    // SET_TIMES needs the routine's logs: see refreshSetTimesDue in storage/localDb.ts.
    case 'SET_TIMES':
      return null;
  }
}

export function computeInitialNextDue(
  routine: Pick<
    Routine,
    'isActive' | 'ruleType' | 'intervalMinutes' | 'loopWindowStartMinutes' | 'loopWindowEndMinutes'
  >,
  nowMillis: number,
): number | null {
  if (!routine.isActive) return null;
  switch (routine.ruleType) {
    case 'AFTER_COMPLETION':
      return nowMillis + Math.max(1, routine.intervalMinutes) * MILLIS_PER_MINUTE;
    case 'DAILY_LOOP':
      return computeNextDailyLoopOccurrence(
        nowMillis,
        routine.intervalMinutes,
        routine.loopWindowStartMinutes,
        routine.loopWindowEndMinutes,
      );
    case 'AFTER_DEPENDENCY':
    case 'MANUAL_ONLY':
    // SET_TIMES needs the routine's logs: see refreshSetTimesDue in storage/localDb.ts.
    case 'SET_TIMES':
      return null;
  }
}

export function computeDependencyTriggeredDue(
  dependentRoutine: Pick<Routine, 'isActive' | 'ruleType' | 'dependencyDelayMinutes'>,
  parentLoggedAtMillis: number,
): number | null {
  if (!dependentRoutine.isActive || dependentRoutine.ruleType !== 'AFTER_DEPENDENCY') {
    return null;
  }
  const delay = Math.max(0, dependentRoutine.dependencyDelayMinutes);
  return parentLoggedAtMillis + delay * MILLIS_PER_MINUTE;
}

export function evaluateUrgency(
  routine: Pick<Routine, 'isActive' | 'snoozedUntilMillis' | 'nextDueAtMillis' | 'ruleType'>,
  nowMillis: number,
): RoutineUrgency {
  if (!routine.isActive) return 'PAUSED';
  const effectiveDue = routine.snoozedUntilMillis ?? routine.nextDueAtMillis;
  if (effectiveDue == null && routine.ruleType === 'AFTER_DEPENDENCY') {
    return 'WAITING_DEPENDENCY';
  }
  if (effectiveDue == null) {
    return 'ON_DEMAND';
  }
  if (effectiveDue <= nowMillis) {
    return 'OVERDUE';
  }
  if (effectiveDue - nowMillis <= 20 * MILLIS_PER_MINUTE) {
    return 'DUE_SOON';
  }
  return 'ON_TRACK';
}

export function computeProgressFraction(
  routine: Pick<Routine, 'snoozedUntilMillis' | 'nextDueAtMillis' | 'lastLoggedAtMillis' | 'createdAtMillis'>,
  nowMillis: number,
): number {
  const effectiveDue = routine.snoozedUntilMillis ?? routine.nextDueAtMillis;
  if (effectiveDue == null) return 0;
  const start = routine.lastLoggedAtMillis ?? routine.createdAtMillis;
  const total = Math.max(1, effectiveDue - start);
  const elapsed = clamp(nowMillis - start, 0, total);
  return clamp(elapsed / total, 0, 1);
}

export function deferOutOfQuietHours(
  triggerMillis: number,
  quietStartMinutes: number,
  quietEndMinutes: number,
): number {
  const d = new Date(triggerMillis);
  const minuteOfDay = d.getHours() * 60 + d.getMinutes();
  let inQuiet = false;
  if (quietStartMinutes > quietEndMinutes) {
    inQuiet = minuteOfDay >= quietStartMinutes || minuteOfDay < quietEndMinutes;
  } else if (quietStartMinutes < quietEndMinutes) {
    inQuiet = minuteOfDay >= quietStartMinutes && minuteOfDay < quietEndMinutes;
  }
  if (!inQuiet) return triggerMillis;
  const addDays = quietStartMinutes > quietEndMinutes && minuteOfDay >= quietStartMinutes ? 1 : 0;
  return minuteOfDayOnSameOrNextDay(triggerMillis, quietEndMinutes, addDays);
}

/**
 * When a routine's reminder fires. Keep in step with RoutineScheduleEngine.kt / .swift.
 *
 * - The routine's own lead time is used as-is: 0 means at the due time. (The Settings default
 *   only pre-fills new routines; it used to override 0, so "At due" rang early.)
 * - A snooze rings when it ends: no lead.
 * - Quiet hours hold Silent and Standard reminders until they end. Alarms, and snoozes the
 *   person just asked for, ring anyway.
 */
export function computeReminderTriggerMillis(t: {
  dueAtMillis: number;
  offsetMinutes: number;
  snoozed: boolean;
  alertQuality: AlertQuality;
  quietHoursEnabled: boolean;
  quietStartMinutes: number;
  quietEndMinutes: number;
}): number {
  const lead = t.snoozed ? 0 : Math.max(0, t.offsetMinutes);
  const trigger = t.dueAtMillis - lead * MILLIS_PER_MINUTE;
  if (t.quietHoursEnabled && !t.snoozed && t.alertQuality !== 'ALARM') {
    return deferOutOfQuietHours(trigger, t.quietStartMinutes, t.quietEndMinutes);
  }
  return trigger;
}

export function urgencyRank(urgency: RoutineUrgency): number {
  switch (urgency) {
    case 'OVERDUE':
      return 0;
    case 'DUE_SOON':
      return 1;
    case 'ON_TRACK':
      return 2;
    case 'WAITING_DEPENDENCY':
      return 3;
    case 'ON_DEMAND':
      return 4;
    case 'PAUSED':
      return 5;
  }
}
