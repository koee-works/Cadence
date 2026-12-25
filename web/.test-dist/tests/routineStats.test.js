"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
process.env.TZ = 'America/New_York';
const strict_1 = __importDefault(require("node:assert/strict"));
const node_test_1 = __importDefault(require("node:test"));
const routineStats_1 = require("../src/engine/routineStats");
const setTimesSchedule_1 = require("../src/engine/setTimesSchedule");
// Mirrored by RoutineStatsTest.kt. Keep the cases in step.
const at = (y, mo, d, h = 0, mi = 0) => new Date(y, mo - 1, d, h, mi).getTime();
const NOW = at(2026, 12, 14, 18);
const base = {
    ruleType: 'AFTER_COMPLETION',
    intervalMinutes: 180,
    loopWindowStartMinutes: 7 * 60,
    loopWindowEndMinutes: 21 * 60,
    dependencyDelayMinutes: 0,
    createdAtMillis: at(2026, 1, 1),
};
const logs = (...t) => t.map((loggedAtMillis) => ({ loggedAtMillis }));
(0, node_test_1.default)('percentile interpolates', () => {
    strict_1.default.equal((0, routineStats_1.percentile)([1, 2, 3, 4], 0.5), 2.5);
    strict_1.default.equal((0, routineStats_1.percentile)([10], 0.25), 10);
    strict_1.default.equal((0, routineStats_1.percentile)([0, 10, 20, 30, 40], 0.75), 30);
});
(0, node_test_1.default)('streaks count days with a log, current through yesterday', () => {
    strict_1.default.deepEqual((0, routineStats_1.computeStreak)([], NOW), { current: 0, best: 0 });
    // Dec 10–11, then Dec 12–14 (several logs a day count once)
    const t = [at(2026, 12, 10, 9), at(2026, 12, 11, 9), at(2026, 12, 12, 9), at(2026, 12, 13, 9), at(2026, 12, 13, 20), at(2026, 12, 14, 8)];
    strict_1.default.deepEqual((0, routineStats_1.computeStreak)(t, NOW), { current: 5, best: 5 });
    // No log today yet: yesterday's run is still current
    strict_1.default.deepEqual((0, routineStats_1.computeStreak)(t.slice(0, 5), NOW), { current: 4, best: 4 });
    // Gap of a day breaks it
    strict_1.default.deepEqual((0, routineStats_1.computeStreak)([at(2026, 12, 1, 9), at(2026, 12, 2, 9), at(2026, 12, 3, 9), at(2026, 12, 12, 9)], NOW), { current: 0, best: 3 });
    // Across the November daylight-saving change
    strict_1.default.deepEqual((0, routineStats_1.computeStreak)([at(2026, 10, 31, 23), at(2026, 11, 1, 1), at(2026, 11, 2, 0, 30)], at(2026, 11, 2, 12)), { current: 3, best: 3 });
});
(0, node_test_1.default)('counts per day, trend vs previous period', () => {
    const t = [
        at(2026, 11, 30, 9), // before the previous period
        at(2026, 12, 2, 9), at(2026, 12, 6, 9), // previous 7 days (Dec 1–7): 2 logs
        at(2026, 12, 8, 9), at(2026, 12, 8, 13), at(2026, 12, 10, 9), at(2026, 12, 14, 9), at(2026, 12, 14, 18),
    ];
    const s = (0, routineStats_1.computeRoutineStats)({ routine: base, logs: logs(...t), range: 7, nowMillis: NOW });
    strict_1.default.equal(s.buckets.length, 7);
    strict_1.default.equal(s.bucketDays, 1);
    strict_1.default.deepEqual(s.buckets.map((b) => b.count), [2, 0, 1, 0, 0, 0, 2]);
    strict_1.default.equal(s.totalLogs, 5);
    strict_1.default.equal(s.trendPercent, 150);
    strict_1.default.equal(s.rangeStartMillis, at(2026, 12, 8));
    // No earlier logs: no trend
    strict_1.default.equal((0, routineStats_1.computeRoutineStats)({ routine: base, logs: logs(at(2026, 12, 14, 9)), range: 7, nowMillis: NOW }).trendPercent, null);
});
(0, node_test_1.default)('"All" buckets by week past 90 days', () => {
    const s = (0, routineStats_1.computeRoutineStats)({ routine: base, logs: logs(at(2026, 6, 1, 9), at(2026, 12, 14, 9)), range: 'ALL', nowMillis: NOW });
    strict_1.default.equal(s.bucketDays, 7);
    strict_1.default.equal(s.buckets[0].startMillis, at(2026, 6, 1));
    strict_1.default.equal(s.buckets.reduce((n, b) => n + b.count, 0), 2);
    strict_1.default.equal(s.trendPercent, null);
});
(0, node_test_1.default)('gaps: median, middle half, histogram', () => {
    const h = 3_600_000;
    const t = [at(2026, 12, 14, 0), at(2026, 12, 14, 2), at(2026, 12, 14, 5), at(2026, 12, 14, 8), at(2026, 12, 14, 12), at(2026, 12, 14, 17)];
    const s = (0, routineStats_1.computeRoutineStats)({ routine: base, logs: logs(...t), range: 7, nowMillis: NOW });
    const g = s.gaps;
    strict_1.default.equal(g.count, 5);
    strict_1.default.equal(g.medianMillis, 3 * h);
    strict_1.default.equal(g.p25Millis, 3 * h);
    strict_1.default.equal(g.p75Millis, 4 * h);
    strict_1.default.equal(g.minMillis, 2 * h);
    strict_1.default.equal(g.maxMillis, 5 * h);
    strict_1.default.equal(g.histogram.reduce((n, b) => n + b.count, 0), 5);
    strict_1.default.equal((0, routineStats_1.computeRoutineStats)({ routine: base, logs: logs(t[0]), range: 7, nowMillis: NOW }).gaps, null);
});
(0, node_test_1.default)('heat map by weekday and hour', () => {
    // Dec 14, 2026 is a Monday
    const s = (0, routineStats_1.computeRoutineStats)({ routine: base, logs: logs(at(2026, 12, 14, 9, 30), at(2026, 12, 13, 21)), range: 7, nowMillis: NOW });
    strict_1.default.equal(s.heatmap[0][9], 1);
    strict_1.default.equal(s.heatmap[6][21], 1);
    strict_1.default.equal(s.heatmap.flat().reduce((a, b) => a + b, 0), 2);
});
(0, node_test_1.default)('on time: From Logged Event against interval, with 5 min tolerance', () => {
    // Due +3h each time: on time, 4 min late (still on time), 30 min late, 10 min early
    const t = [at(2026, 12, 14, 0), at(2026, 12, 14, 3), at(2026, 12, 14, 6, 4), at(2026, 12, 14, 9, 34), at(2026, 12, 14, 12, 24)];
    const s = (0, routineStats_1.computeRoutineStats)({ routine: base, logs: logs(...t), range: 7, nowMillis: NOW });
    strict_1.default.deepEqual(s.onTime, { eligible: 4, onTime: 3, percent: 75, medianLateMinutes: 30 });
});
(0, node_test_1.default)('on time: Dependent Chain uses the prerequisite log', () => {
    const routine = { ...base, ruleType: 'AFTER_DEPENDENCY', dependencyDelayMinutes: 15 };
    const parents = [at(2026, 12, 14, 8), at(2026, 12, 14, 12)];
    // 8:10 (on time), 8:50 (same prerequisite: not counted), 13:00 (45 min late)
    const s = (0, routineStats_1.computeRoutineStats)({
        routine,
        logs: logs(at(2026, 12, 14, 8, 10), at(2026, 12, 14, 8, 50), at(2026, 12, 14, 13)),
        parentLogMillis: parents,
        range: 7,
        nowMillis: NOW,
    });
    strict_1.default.deepEqual(s.onTime, { eligible: 2, onTime: 1, percent: 50, medianLateMinutes: 45 });
});
(0, node_test_1.default)('On-Demand has no on-time stat', () => {
    const s = (0, routineStats_1.computeRoutineStats)({ routine: { ...base, ruleType: 'MANUAL_ONLY' }, logs: logs(at(2026, 12, 14, 9), at(2026, 12, 14, 12)), range: 7, nowMillis: NOW });
    strict_1.default.equal(s.onTime, null);
    strict_1.default.equal(s.missed, null);
});
(0, node_test_1.default)('At Set Times: missed share and most-missed slots, ignoring tally resets', () => {
    const routine = {
        ...base,
        ruleType: 'SET_TIMES',
        createdAtMillis: at(2026, 12, 7),
        setTimes: { ...(0, setTimesSchedule_1.defaultSetTimesSchedule)(), timesMinutes: [8 * 60, 20 * 60], graceMinutes: 60, editedAtMillis: at(2026, 12, 7) },
    };
    // Mornings done (Dec 8–14, one 20 min late), evenings done only on weekdays Dec 8–11
    const t = [];
    for (let d = 8; d <= 14; d++)
        t.push(at(2026, 12, d, 8, d === 9 ? 20 : 0));
    for (let d = 8; d <= 11; d++)
        t.push(at(2026, 12, d, 20, 0));
    const s = (0, routineStats_1.computeRoutineStats)({ routine, logs: logs(...t), range: 7, nowMillis: NOW });
    // Past slots: 7 mornings + 6 evenings (Dec 8–13); Dec 14 20:00 hasn't come yet
    strict_1.default.equal(s.missed.slots, 13);
    strict_1.default.equal(s.missed.missed, 2); // Sat Dec 12 and Sun Dec 13 evenings
    strict_1.default.deepEqual(s.missed.worst, [{ minuteOfDay: 20 * 60, weekend: true, missed: 2 }]);
    strict_1.default.deepEqual(s.onTime, { eligible: 11, onTime: 10, percent: 91, medianLateMinutes: 20 });
});
(0, node_test_1.default)('who logged, for shared profiles only', () => {
    const l = [
        { loggedAtMillis: at(2026, 12, 14, 8), loggedByName: 'Sam' },
        { loggedAtMillis: at(2026, 12, 14, 9), loggedByName: 'Alex' },
        { loggedAtMillis: at(2026, 12, 14, 10), loggedByName: 'Sam' },
        { loggedAtMillis: at(2026, 12, 14, 11), loggedByName: null },
    ];
    strict_1.default.deepEqual((0, routineStats_1.computeRoutineStats)({ routine: base, logs: l, range: 7, nowMillis: NOW, shared: true }).byMember, [
        { name: 'Sam', count: 2 },
        { name: 'Alex', count: 1 },
        { name: 'Unknown', count: 1 },
    ]);
    strict_1.default.equal((0, routineStats_1.computeRoutineStats)({ routine: base, logs: l, range: 7, nowMillis: NOW }).byMember, null);
});
(0, node_test_1.default)('no trend when logging began partway through the previous period', () => {
    const s = (0, routineStats_1.computeRoutineStats)({ routine: base, logs: logs(at(2026, 12, 5, 9), at(2026, 12, 6, 9), at(2026, 12, 12, 9)), range: 7, nowMillis: NOW });
    strict_1.default.equal(s.trendPercent, null);
});
