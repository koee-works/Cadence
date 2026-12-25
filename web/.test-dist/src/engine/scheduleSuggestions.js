"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.DISMISS_DAYS = exports.EDIT_COOLDOWN_DAYS = exports.MAX_SPREAD_MINUTES = exports.MIN_SHIFT_MINUTES = exports.MIN_SPAN_DAYS = exports.MIN_MATCHED_LOGS = exports.SUGGESTION_LOOKBACK_DAYS = void 0;
exports.suggestForRoutine = suggestForRoutine;
exports.timingStatus = timingStatus;
exports.suggestSetTimes = suggestSetTimes;
exports.applyTimeSuggestion = applyTimeSuggestion;
exports.suggestionChanges = suggestionChanges;
const routineStats_1 = require("./routineStats");
const setTimesSchedule_1 = require("./setTimesSchedule");
const MINUTE = 60_000;
const DAY = 86_400_000;
/** How far back suggestions look. */
exports.SUGGESTION_LOOKBACK_DAYS = 60;
/** At least this many samples… */
exports.MIN_MATCHED_LOGS = 10;
/** …spread over at least this many days. */
exports.MIN_SPAN_DAYS = 14;
/** The typical value must be at least this far from the current one. */
exports.MIN_SHIFT_MINUTES = 15;
/** The middle half of samples must fall within this many minutes (or half the typical value, if more). */
exports.MAX_SPREAD_MINUTES = 45;
/** No suggestions this soon after the schedule was changed. */
exports.EDIT_COOLDOWN_DAYS = 14;
/** "Not now" hides a suggestion for this long. */
exports.DISMISS_DAYS = 30;
/** A sample this close to the suggested value counts as "around" it in the explanation. */
const AROUND_MINUTES = 15;
/** Gaps longer than this many intervals (a night, a trip) aren't evidence for an interval. */
const MAX_GAP_INTERVALS = 2.5;
const roundTo = (m, step) => Math.round(m / step) * step;
const wrap = (m) => ((m % 1440) + 1440) % 1440;
function localMinuteOfDay(millis) {
    const d = new Date(millis);
    return d.getHours() * 60 + d.getMinutes();
}
function localDayKey(millis) {
    const d = new Date(millis);
    return `${d.getFullYear()}-${d.getMonth()}-${d.getDate()}`;
}
/**
 * The common test: enough samples over enough days, consistent, and far enough from the
 * current value. Returns the suggested value and its evidence, or null.
 */
function shift(samples, current, opts, trace) {
    const ats = samples.map((s) => s.at);
    const spanDays = samples.length ? Math.floor((Math.max(...ats) - Math.min(...ats)) / DAY) : 0;
    if (samples.length < exports.MIN_MATCHED_LOGS || spanDays < exports.MIN_SPAN_DAYS) {
        trace.push({ reason: 'few', matched: samples.length, spanDays, unit: opts.unit });
        return null;
    }
    const sorted = samples.map((s) => s.value).sort((a, b) => a - b);
    const median = (0, routineStats_1.percentile)(sorted, 0.5);
    const spreadLimit = opts.relativeSpread ? Math.max(exports.MAX_SPREAD_MINUTES, median / 2) : exports.MAX_SPREAD_MINUTES;
    if ((0, routineStats_1.percentile)(sorted, 0.75) - (0, routineStats_1.percentile)(sorted, 0.25) > spreadLimit) {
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
function setTimeSuggestions(input, schedule, from, trace) {
    const { routine, nowMillis } = input;
    const status = (0, setTimesSchedule_1.evaluateSetTimes)(schedule, input.logMillis, from, nowMillis);
    // Each completed slot: how far its log was from the slot's time, by the slot's time of day.
    const byTime = new Map();
    for (const slot of status.slots) {
        if (slot.state !== 'done' || slot.loggedAtMillis == null)
            continue;
        const t = localMinuteOfDay(slot.atMillis);
        const list = byTime.get(t) ?? [];
        list.push({ value: Math.round((slot.loggedAtMillis - slot.atMillis) / MINUTE), at: slot.loggedAtMillis });
        byTime.set(t, list);
    }
    const times = [...new Set(schedule.timesMinutes)].sort((a, b) => a - b);
    const out = [];
    for (const t of times) {
        const s = shift(byTime.get(t) ?? [], 0, { step: 5, minShift: exports.MIN_SHIFT_MINUTES, unit: 'logs' }, trace);
        if (!s)
            continue;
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
const intervalStep = (minutes) => (minutes < 120 ? 5 : 15);
const intervalTolerance = (to) => Math.max(AROUND_MINUTES, Math.round(to * 0.1));
const intervalMinShift = (current) => Math.max(exports.MIN_SHIFT_MINUTES, Math.round(current * 0.1));
function intervalSuggestion(input, logs, sameDayOnly, minimum, trace) {
    const { routine } = input;
    const current = Math.max(1, routine.intervalMinutes);
    const samples = [];
    for (let i = 1; i < logs.length; i++) {
        if (sameDayOnly && localDayKey(logs[i]) !== localDayKey(logs[i - 1]))
            continue;
        const gap = (logs[i] - logs[i - 1]) / MINUTE;
        if (gap > current * MAX_GAP_INTERVALS)
            continue;
        samples.push({ value: gap, at: logs[i] });
    }
    const median = samples.length ? (0, routineStats_1.percentile)(samples.map((s) => s.value).sort((a, b) => a - b), 0.5) : current;
    const s = shift(samples, current, {
        step: intervalStep(median),
        minShift: intervalMinShift(current),
        unit: 'gaps',
        relativeSpread: true,
        aroundTolerance: intervalTolerance,
    }, trace);
    if (!s)
        return null;
    if (s.to < minimum) {
        trace.push({ reason: 'matches' });
        return null;
    }
    return { key: `${routine.syncUuid}:INTERVAL`, kind: 'INTERVAL', fromMinutes: current, toMinutes: s.to, matched: s.matched, around: s.around, spanDays: s.spanDays };
}
function loopStartSuggestion(input, logs, trace) {
    const { routine } = input;
    const firstByDay = new Map();
    for (const t of logs)
        if (!firstByDay.has(localDayKey(t)))
            firstByDay.set(localDayKey(t), t);
    const samples = [...firstByDay.values()].map((t) => ({ value: localMinuteOfDay(t), at: t }));
    const s = shift(samples, routine.loopWindowStartMinutes, { step: 5, minShift: exports.MIN_SHIFT_MINUTES, unit: 'days' }, trace);
    if (!s)
        return null;
    // Keep at least one interval inside the window.
    if (s.to + Math.max(15, routine.intervalMinutes) > routine.loopWindowEndMinutes) {
        trace.push({ reason: 'matches' });
        return null;
    }
    return { key: `${routine.syncUuid}:LOOP_START`, kind: 'LOOP_START', fromMinutes: routine.loopWindowStartMinutes, toMinutes: s.to, matched: s.matched, around: s.around, spanDays: s.spanDays };
}
function delaySuggestion(input, logs, from, trace) {
    const { routine } = input;
    const parents = (input.parentLogMillis ?? []).filter((t) => t >= from).sort((a, b) => a - b);
    // Each prerequisite log and the first log after it, before the next prerequisite log.
    const samples = [];
    let li = 0;
    for (let p = 0; p < parents.length; p++) {
        while (li < logs.length && logs[li] < parents[p])
            li++;
        if (li >= logs.length)
            break;
        const next = parents[p + 1] ?? Infinity;
        if (logs[li] < next)
            samples.push({ value: (logs[li] - parents[p]) / MINUTE, at: logs[li] });
    }
    const current = Math.max(0, routine.dependencyDelayMinutes);
    const s = shift(samples, current, { step: 5, minShift: exports.MIN_SHIFT_MINUTES, unit: 'chains' }, trace);
    if (!s)
        return null;
    return { key: `${routine.syncUuid}:DELAY`, kind: 'DELAY', fromMinutes: current, toMinutes: Math.max(0, s.to), matched: s.matched, around: s.around, spanDays: s.spanDays };
}
function evaluate(input) {
    const { routine, nowMillis } = input;
    const edited = Math.max(routine.ruleType === 'SET_TIMES' ? (routine.setTimes?.editedAtMillis ?? 0) : 0, input.scheduleEditedAtMillis ?? 0);
    if (nowMillis - edited < exports.EDIT_COOLDOWN_DAYS * DAY) {
        return { all: [], trace: [], cooldownUntilMillis: edited + exports.EDIT_COOLDOWN_DAYS * DAY };
    }
    const from = Math.max(routine.createdAtMillis, edited, nowMillis - exports.SUGGESTION_LOOKBACK_DAYS * DAY);
    const logs = input.logMillis.filter((t) => t >= from && t <= nowMillis).sort((a, b) => a - b);
    const trace = [];
    let all = [];
    switch (routine.ruleType) {
        case 'SET_TIMES':
            if (routine.setTimes)
                all = setTimeSuggestions({ ...input, logMillis: logs }, routine.setTimes, from, trace);
            break;
        case 'AFTER_COMPLETION': {
            const s = intervalSuggestion(input, logs, false, 5, trace);
            if (s)
                all = [s];
            break;
        }
        case 'DAILY_LOOP':
            all = [loopStartSuggestion(input, logs, trace), intervalSuggestion(input, logs, true, 15, trace)].filter((s) => s != null);
            break;
        case 'AFTER_DEPENDENCY': {
            const s = delaySuggestion(input, logs, from, trace);
            if (s)
                all = [s];
            break;
        }
        case 'MANUAL_ONLY':
            break;
    }
    return { all, trace, cooldownUntilMillis: null };
}
const visible = (all, input) => all.filter((s) => (input.dismissed?.[s.key] ?? 0) <= input.nowMillis);
/** Suggestions for a routine. Empty when none qualify. */
function suggestForRoutine(input) {
    return visible(evaluate(input).all, input);
}
const defaultUnit = (rule) => rule === 'AFTER_COMPLETION' || rule === 'DAILY_LOOP' ? 'gaps' : rule === 'AFTER_DEPENDENCY' ? 'chains' : 'logs';
function timingStatus(input, who) {
    if (input.routine.ruleType === 'MANUAL_ONLY')
        return { kind: 'noSchedule' };
    if (!who.isActive)
        return { kind: 'paused' };
    if (!who.isOwner)
        return { kind: 'ownerOnly' };
    const e = evaluate(input);
    if (e.cooldownUntilMillis != null)
        return { kind: 'cooldown', untilMillis: e.cooldownUntilMillis };
    const shown = visible(e.all, input);
    if (shown.length)
        return { kind: 'suggestions', suggestions: shown };
    if (e.all.length) {
        const ends = e.all.map((s) => input.dismissed?.[s.key] ?? 0);
        return { kind: 'hidden', untilMillis: Math.min(...ends), keys: e.all.map((s) => s.key) };
    }
    const few = e.trace.filter((o) => o.reason === 'few');
    if (few.length === e.trace.length) {
        // Nothing traced (e.g. no times set yet) counts as no evidence.
        const best = few.reduce((b, o) => (!b || o.matched > b.matched ? o : b), null);
        return { kind: 'collecting', samples: best?.matched ?? 0, spanDays: best?.spanDays ?? 0, unit: best?.unit ?? defaultUnit(input.routine.ruleType) };
    }
    if (e.trace.some((o) => o.reason === 'spread'))
        return { kind: 'varies' };
    return { kind: 'matches' };
}
/**
 * At Set Times only, kept for callers that have just the schedule.
 * @deprecated Use suggestForRoutine.
 */
function suggestSetTimes(routineKey, schedule, createdAtMillis, logMillis, nowMillis, dismissed = {}) {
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
function applyTimeSuggestion(schedule, s) {
    return {
        ...schedule,
        timesMinutes: [...new Set(schedule.timesMinutes.map((t) => (t === s.fromMinutes ? s.toMinutes : t)))].sort((a, b) => a - b),
    };
}
/** The routine fields a suggestion changes. */
function suggestionChanges(s) {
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
