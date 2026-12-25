"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.computeNextDailyLoopOccurrence = computeNextDailyLoopOccurrence;
exports.computeNextDueAfterLog = computeNextDueAfterLog;
exports.computeInitialNextDue = computeInitialNextDue;
exports.computeDependencyTriggeredDue = computeDependencyTriggeredDue;
exports.evaluateUrgency = evaluateUrgency;
exports.computeProgressFraction = computeProgressFraction;
exports.deferOutOfQuietHours = deferOutOfQuietHours;
exports.computeReminderTriggerMillis = computeReminderTriggerMillis;
exports.urgencyRank = urgencyRank;
const MILLIS_PER_MINUTE = 60_000;
function clamp(value, min, max) {
    return Math.max(min, Math.min(max, value));
}
function minuteOfDayOnSameOrNextDay(baseMillis, minuteOfDay, addDays) {
    const d = new Date(baseMillis);
    d.setDate(d.getDate() + addDays);
    d.setHours(Math.floor(minuteOfDay / 60), minuteOfDay % 60, 0, 0);
    return d.getTime();
}
function computeNextDailyLoopOccurrence(referenceMillis, intervalMinutes, windowStartMinutes, windowEndMinutes) {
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
function computeNextDueAfterLog(routine, loggedAtMillis) {
    if (!routine.isActive)
        return null;
    switch (routine.ruleType) {
        case 'AFTER_COMPLETION': {
            const interval = Math.max(1, routine.intervalMinutes);
            return loggedAtMillis + interval * MILLIS_PER_MINUTE;
        }
        case 'DAILY_LOOP':
            return computeNextDailyLoopOccurrence(loggedAtMillis, routine.intervalMinutes, routine.loopWindowStartMinutes, routine.loopWindowEndMinutes);
        case 'AFTER_DEPENDENCY':
        case 'MANUAL_ONLY':
        // SET_TIMES needs the routine's logs: see refreshSetTimesDue in storage/localDb.ts.
        case 'SET_TIMES':
            return null;
    }
}
function computeInitialNextDue(routine, nowMillis) {
    if (!routine.isActive)
        return null;
    switch (routine.ruleType) {
        case 'AFTER_COMPLETION':
            return nowMillis + Math.max(1, routine.intervalMinutes) * MILLIS_PER_MINUTE;
        case 'DAILY_LOOP':
            return computeNextDailyLoopOccurrence(nowMillis, routine.intervalMinutes, routine.loopWindowStartMinutes, routine.loopWindowEndMinutes);
        case 'AFTER_DEPENDENCY':
        case 'MANUAL_ONLY':
        // SET_TIMES needs the routine's logs: see refreshSetTimesDue in storage/localDb.ts.
        case 'SET_TIMES':
            return null;
    }
}
function computeDependencyTriggeredDue(dependentRoutine, parentLoggedAtMillis) {
    if (!dependentRoutine.isActive || dependentRoutine.ruleType !== 'AFTER_DEPENDENCY') {
        return null;
    }
    const delay = Math.max(0, dependentRoutine.dependencyDelayMinutes);
    return parentLoggedAtMillis + delay * MILLIS_PER_MINUTE;
}
function evaluateUrgency(routine, nowMillis) {
    if (!routine.isActive)
        return 'PAUSED';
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
function computeProgressFraction(routine, nowMillis) {
    const effectiveDue = routine.snoozedUntilMillis ?? routine.nextDueAtMillis;
    if (effectiveDue == null)
        return 0;
    const start = routine.lastLoggedAtMillis ?? routine.createdAtMillis;
    const total = Math.max(1, effectiveDue - start);
    const elapsed = clamp(nowMillis - start, 0, total);
    return clamp(elapsed / total, 0, 1);
}
function deferOutOfQuietHours(triggerMillis, quietStartMinutes, quietEndMinutes) {
    const d = new Date(triggerMillis);
    const minuteOfDay = d.getHours() * 60 + d.getMinutes();
    let inQuiet = false;
    if (quietStartMinutes > quietEndMinutes) {
        inQuiet = minuteOfDay >= quietStartMinutes || minuteOfDay < quietEndMinutes;
    }
    else if (quietStartMinutes < quietEndMinutes) {
        inQuiet = minuteOfDay >= quietStartMinutes && minuteOfDay < quietEndMinutes;
    }
    if (!inQuiet)
        return triggerMillis;
    const addDays = quietStartMinutes > quietEndMinutes && minuteOfDay >= quietStartMinutes ? 1 : 0;
    return minuteOfDayOnSameOrNextDay(triggerMillis, quietEndMinutes, addDays);
}
function computeReminderTriggerMillis(dueAtMillis, routineOffsetMinutes, globalDefaultLeadMinutes, quietHoursEnabled, quietStartMinutes, quietEndMinutes) {
    const lead = routineOffsetMinutes > 0 ? routineOffsetMinutes : globalDefaultLeadMinutes;
    let trigger = dueAtMillis - lead * MILLIS_PER_MINUTE;
    if (quietHoursEnabled) {
        trigger = deferOutOfQuietHours(trigger, quietStartMinutes, quietEndMinutes);
    }
    return trigger;
}
function urgencyRank(urgency) {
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
