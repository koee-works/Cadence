"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
process.env.TZ = 'America/New_York';
const strict_1 = __importDefault(require("node:assert/strict"));
const node_test_1 = __importDefault(require("node:test"));
const scheduleSuggestions_1 = require("../src/engine/scheduleSuggestions");
const setTimesSchedule_1 = require("../src/engine/setTimesSchedule");
// Mirrored by ScheduleSuggestionsTest.kt. Keep the cases in step.
const at = (y, mo, d, h = 0, mi = 0) => new Date(y, mo - 1, d, h, mi).getTime();
const NOW = at(2026, 12, 14, 23);
const CREATED = at(2026, 11, 1);
const schedule = (over = {}) => ({
    ...(0, setTimesSchedule_1.defaultSetTimesSchedule)(),
    timesMinutes: [8 * 60, 20 * 60],
    graceMinutes: 0,
    editedAtMillis: CREATED,
    tallyResetAtMillis: null,
    ...over,
});
/** One log a day for `days` days ending Dec 14, at hh:mm plus a small daily wobble. */
function daily(days, h, mi, wobble = [0, 5, -5, 10, -10, 0, 5]) {
    return Array.from({ length: days }, (_, i) => at(2026, 12, 14 - i, h, mi + wobble[i % wobble.length]));
}
(0, node_test_1.default)('suggests moving a time to when it is actually done', () => {
    const logs = [...daily(21, 7, 40), ...daily(21, 20, 0)];
    const s = (0, scheduleSuggestions_1.suggestSetTimes)('r1', schedule(), CREATED, logs, NOW);
    strict_1.default.equal(s.length, 1);
    // The first morning log completes the evening slot before it (still open until 8:00), so 20 match.
    strict_1.default.deepEqual({ ...s[0] }, { key: 'r1:480', kind: 'SET_TIME', fromMinutes: 480, toMinutes: 460, matched: 20, around: 20, spanDays: 19 });
    strict_1.default.deepEqual((0, scheduleSuggestions_1.applyTimeSuggestion)(schedule(), s[0]).timesMinutes, [460, 1200]);
});
(0, node_test_1.default)('late logs move a time later', () => {
    const logs = [...daily(21, 8, 0), ...daily(21, 20, 50)];
    const s = (0, scheduleSuggestions_1.suggestSetTimes)('r1', schedule(), CREATED, logs, NOW);
    strict_1.default.deepEqual(s.map((x) => [x.fromMinutes, x.toMinutes]), [[1200, 1250]]);
});
(0, node_test_1.default)('no suggestion for small shifts', () => {
    strict_1.default.deepEqual((0, scheduleSuggestions_1.suggestSetTimes)('r1', schedule(), CREATED, [...daily(21, 7, 50), ...daily(21, 20, 0)], NOW), []);
});
const morning = () => schedule({ timesMinutes: [8 * 60] });
(0, node_test_1.default)('needs 10 logs over 14 days', () => {
    strict_1.default.deepEqual((0, scheduleSuggestions_1.suggestSetTimes)('r1', morning(), CREATED, daily(9, 7, 30), NOW), []);
    // 12 logs, but all within 11 days
    strict_1.default.deepEqual((0, scheduleSuggestions_1.suggestSetTimes)('r1', morning(), CREATED, daily(12, 7, 30), NOW), []);
    strict_1.default.equal((0, scheduleSuggestions_1.suggestSetTimes)('r1', morning(), CREATED, daily(15, 7, 30), NOW).length, 1);
});
(0, node_test_1.default)('scattered logs suggest nothing', () => {
    const logs = daily(21, 7, 30, [0, -60, 50, -40, 30, -70, 60]);
    strict_1.default.deepEqual((0, scheduleSuggestions_1.suggestSetTimes)('r1', morning(), CREATED, logs, NOW), []);
});
(0, node_test_1.default)('waits 14 days after a schedule change', () => {
    const logs = daily(21, 7, 30);
    strict_1.default.deepEqual((0, scheduleSuggestions_1.suggestSetTimes)('r1', schedule({ timesMinutes: [8 * 60], editedAtMillis: at(2026, 12, 5) }), CREATED, logs, NOW), []);
    strict_1.default.equal((0, scheduleSuggestions_1.suggestSetTimes)('r1', morning(), CREATED, logs, NOW).length, 1);
});
(0, node_test_1.default)('"Not now" hides it until it ends', () => {
    const logs = daily(21, 7, 30);
    strict_1.default.deepEqual((0, scheduleSuggestions_1.suggestSetTimes)('r1', morning(), CREATED, logs, NOW, { 'r1:480': NOW + 1 }), []);
    strict_1.default.equal((0, scheduleSuggestions_1.suggestSetTimes)('r1', morning(), CREATED, logs, NOW, { 'r1:480': NOW - 1 }).length, 1);
});
(0, node_test_1.default)("won't move a time past another of the routine's times", () => {
    // 8:00 is done around 9:10, past the 9:00 time
    const s = schedule({ timesMinutes: [8 * 60, 9 * 60], graceMinutes: 120 });
    strict_1.default.deepEqual((0, scheduleSuggestions_1.suggestSetTimes)('r1', s, CREATED, daily(21, 9, 10), NOW).filter((x) => x.fromMinutes === 480), []);
});
// ---------------------------------------------------------------------------------------
// Other rules
const routine = (over) => ({
    syncUuid: 'r2',
    ruleType: 'AFTER_COMPLETION',
    intervalMinutes: 180,
    loopWindowStartMinutes: 7 * 60,
    loopWindowEndMinutes: 21 * 60,
    dependencyDelayMinutes: 0,
    createdAtMillis: CREATED,
    ...over,
});
/** Logs every `gapMinutes` (plus wobble) from `startH` until `endH` each day, for `days` days. */
function loop(days, startH, startMi, gapMinutes, endH, wobble = [0, 5, -5, 10, -10]) {
    const out = [];
    let k = 0;
    for (let i = 0; i < days; i++) {
        for (let m = startH * 60 + startMi; m <= endH * 60; m += gapMinutes) {
            out.push(at(2026, 12, 14 - i, 0, m + wobble[k++ % wobble.length]));
        }
    }
    return out;
}
(0, node_test_1.default)('From Logged Event: interval to the typical time between logs', () => {
    // Every ~4h from 7:00 to 23:00; overnight gaps (8h, over 2.5 intervals) don't count
    const s = (0, scheduleSuggestions_1.suggestForRoutine)({ routine: routine({}), logMillis: loop(20, 7, 0, 240, 23), nowMillis: NOW });
    strict_1.default.equal(s.length, 1);
    strict_1.default.equal(s[0].kind, 'INTERVAL');
    strict_1.default.equal(s[0].key, 'r2:INTERVAL');
    strict_1.default.equal(s[0].fromMinutes, 180);
    strict_1.default.equal(s[0].toMinutes, 240);
    // A 3h interval that's kept: nothing
    strict_1.default.deepEqual((0, scheduleSuggestions_1.suggestForRoutine)({ routine: routine({}), logMillis: loop(20, 7, 0, 180, 22), nowMillis: NOW }), []);
    // Close to the interval (10% rule): 3h vs typical 3h 15m is not enough
    strict_1.default.deepEqual((0, scheduleSuggestions_1.suggestForRoutine)({ routine: routine({}), logMillis: loop(20, 7, 0, 195, 22, [0]), nowMillis: NOW }), []);
});
(0, node_test_1.default)('Loop in Day: start time and in-day interval', () => {
    const r = routine({ ruleType: 'DAILY_LOOP', intervalMinutes: 60 });
    // Starts ~8:30 every day, every ~90 min until 20:00
    const s = (0, scheduleSuggestions_1.suggestForRoutine)({ routine: r, logMillis: loop(20, 8, 30, 90, 20, [0]), nowMillis: NOW });
    strict_1.default.deepEqual(s.map((x) => [x.kind, x.fromMinutes, x.toMinutes]), [
        ['LOOP_START', 420, 510],
        ['INTERVAL', 60, 90],
    ]);
});
(0, node_test_1.default)('Dependent Chain: delay to the typical time after the prerequisite', () => {
    const parents = Array.from({ length: 20 }, (_, i) => at(2026, 12, 14 - i, 7, 0));
    const wob = [0, 5, -5, 10, -10];
    const logs = parents.map((p, i) => p + (40 + wob[i % 5]) * 60_000);
    const r = routine({ ruleType: 'AFTER_DEPENDENCY', dependencyDelayMinutes: 0 });
    const s = (0, scheduleSuggestions_1.suggestForRoutine)({ routine: r, logMillis: logs, parentLogMillis: parents, nowMillis: NOW });
    strict_1.default.deepEqual(s.map((x) => [x.kind, x.fromMinutes, x.toMinutes, x.matched]), [['DELAY', 0, 40, 20]]);
    // A second log after the same prerequisite isn't another sample
    const extra = (0, scheduleSuggestions_1.suggestForRoutine)({ routine: r, logMillis: [...logs, ...parents.map((p) => p + 3 * 3_600_000)], parentLogMillis: parents, nowMillis: NOW });
    strict_1.default.equal(extra[0].matched, 20);
});
(0, node_test_1.default)('On-Demand has nothing to suggest', () => {
    strict_1.default.deepEqual((0, scheduleSuggestions_1.suggestForRoutine)({ routine: routine({ ruleType: 'MANUAL_ONLY' }), logMillis: loop(20, 7, 0, 240, 23), nowMillis: NOW }), []);
});
(0, node_test_1.default)("waits 14 days after this device changed the schedule, and honors Not now", () => {
    const logs = loop(20, 7, 0, 240, 23);
    strict_1.default.deepEqual((0, scheduleSuggestions_1.suggestForRoutine)({ routine: routine({}), logMillis: logs, nowMillis: NOW, scheduleEditedAtMillis: at(2026, 12, 5) }), []);
    strict_1.default.deepEqual((0, scheduleSuggestions_1.suggestForRoutine)({ routine: routine({}), logMillis: logs, nowMillis: NOW, dismissed: { 'r2:INTERVAL': NOW + 1 } }), []);
});
// ---------------------------------------------------------------------------------------
// Suggested Timing row: why there's no suggestion
const me = { isOwner: true, isActive: true };
const setTimesRoutine = (s) => routine({ syncUuid: 'r1', ruleType: 'SET_TIMES', setTimes: s });
(0, node_test_1.default)('timing status: suggestions, or who and what holds them back', () => {
    const logs = loop(20, 7, 0, 240, 23);
    const input = { routine: routine({}), logMillis: logs, nowMillis: NOW };
    const ok = (0, scheduleSuggestions_1.timingStatus)(input, me);
    strict_1.default.equal(ok.kind, 'suggestions');
    strict_1.default.deepEqual((0, scheduleSuggestions_1.timingStatus)({ ...input, routine: routine({ ruleType: 'MANUAL_ONLY' }) }, me), { kind: 'noSchedule' });
    strict_1.default.deepEqual((0, scheduleSuggestions_1.timingStatus)(input, { isOwner: true, isActive: false }), { kind: 'paused' });
    strict_1.default.deepEqual((0, scheduleSuggestions_1.timingStatus)(input, { isOwner: false, isActive: true }), { kind: 'ownerOnly' });
    const edited = at(2026, 12, 5);
    strict_1.default.deepEqual((0, scheduleSuggestions_1.timingStatus)({ ...input, scheduleEditedAtMillis: edited }, me), { kind: 'cooldown', untilMillis: edited + 14 * 86_400_000 });
    strict_1.default.deepEqual((0, scheduleSuggestions_1.timingStatus)({ ...input, dismissed: { 'r2:INTERVAL': NOW + 5 } }, me), { kind: 'hidden', untilMillis: NOW + 5, keys: ['r2:INTERVAL'] });
});
(0, node_test_1.default)('timing status: collecting, varies, matches', () => {
    // 9 logs over 7 days (the daily wobble shaves the 8th): still collecting
    strict_1.default.deepEqual((0, scheduleSuggestions_1.timingStatus)({ routine: setTimesRoutine(morning()), logMillis: daily(9, 7, 30), nowMillis: NOW }, me), { kind: 'collecting', samples: 9, spanDays: 7, unit: 'logs' });
    // No logs at all
    strict_1.default.deepEqual((0, scheduleSuggestions_1.timingStatus)({ routine: setTimesRoutine(morning()), logMillis: [], nowMillis: NOW }, me), { kind: 'collecting', samples: 0, spanDays: 0, unit: 'logs' });
    const scattered = daily(21, 7, 30, [0, -60, 50, -40, 30, -70, 60]);
    strict_1.default.deepEqual((0, scheduleSuggestions_1.timingStatus)({ routine: setTimesRoutine(morning()), logMillis: scattered, nowMillis: NOW }, me), { kind: 'varies' });
    strict_1.default.deepEqual((0, scheduleSuggestions_1.timingStatus)({ routine: setTimesRoutine(morning()), logMillis: daily(21, 7, 55), nowMillis: NOW }, me), { kind: 'matches' });
    // A kept 3h interval
    strict_1.default.deepEqual((0, scheduleSuggestions_1.timingStatus)({ routine: routine({}), logMillis: loop(20, 7, 0, 180, 22), nowMillis: NOW }, me), { kind: 'matches' });
    // Once a day against a 2h interval: every gap is too long to count
    const onceADay = Array.from({ length: 7 }, (_, i) => at(2026, 12, 14 - i, 9));
    strict_1.default.deepEqual((0, scheduleSuggestions_1.timingStatus)({ routine: routine({ intervalMinutes: 120 }), logMillis: onceADay, nowMillis: NOW }, me), { kind: 'collecting', samples: 0, spanDays: 0, unit: 'gaps' });
});
