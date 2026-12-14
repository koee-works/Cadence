process.env.TZ = 'America/New_York';

import assert from 'node:assert/strict';
import test from 'node:test';
import { computeRoutineStats, computeStreak, percentile, StatsRoutine } from '../src/engine/routineStats';
import { defaultSetTimesSchedule } from '../src/engine/setTimesSchedule';

// Mirrored by RoutineStatsTest.kt. Keep the cases in step.

const at = (y: number, mo: number, d: number, h = 0, mi = 0) => new Date(y, mo - 1, d, h, mi).getTime();
const NOW = at(2026, 12, 14, 18);
const base: StatsRoutine = {
  ruleType: 'AFTER_COMPLETION',
  intervalMinutes: 180,
  loopWindowStartMinutes: 7 * 60,
  loopWindowEndMinutes: 21 * 60,
  dependencyDelayMinutes: 0,
  createdAtMillis: at(2026, 1, 1),
};
const logs = (...t: number[]) => t.map((loggedAtMillis) => ({ loggedAtMillis }));

test('percentile interpolates', () => {
  assert.equal(percentile([1, 2, 3, 4], 0.5), 2.5);
  assert.equal(percentile([10], 0.25), 10);
  assert.equal(percentile([0, 10, 20, 30, 40], 0.75), 30);
});

test('streaks count days with a log, current through yesterday', () => {
  assert.deepEqual(computeStreak([], NOW), { current: 0, best: 0 });
  // Dec 10–11, then Dec 12–14 (several logs a day count once)
  const t = [at(2026, 12, 10, 9), at(2026, 12, 11, 9), at(2026, 12, 12, 9), at(2026, 12, 13, 9), at(2026, 12, 13, 20), at(2026, 12, 14, 8)];
  assert.deepEqual(computeStreak(t, NOW), { current: 5, best: 5 });
  // No log today yet: yesterday's run is still current
  assert.deepEqual(computeStreak(t.slice(0, 5), NOW), { current: 4, best: 4 });
  // Gap of a day breaks it
  assert.deepEqual(computeStreak([at(2026, 12, 1, 9), at(2026, 12, 2, 9), at(2026, 12, 3, 9), at(2026, 12, 12, 9)], NOW), { current: 0, best: 3 });
  // Across the November daylight-saving change
  assert.deepEqual(computeStreak([at(2026, 10, 31, 23), at(2026, 11, 1, 1), at(2026, 11, 2, 0, 30)], at(2026, 11, 2, 12)), { current: 3, best: 3 });
});

test('counts per day, trend vs previous period', () => {
  const t = [
    at(2026, 11, 30, 9), // before the previous period
    at(2026, 12, 2, 9), at(2026, 12, 6, 9), // previous 7 days (Dec 1–7): 2 logs
    at(2026, 12, 8, 9), at(2026, 12, 8, 13), at(2026, 12, 10, 9), at(2026, 12, 14, 9), at(2026, 12, 14, 18),
  ];
  const s = computeRoutineStats({ routine: base, logs: logs(...t), range: 7, nowMillis: NOW });
  assert.equal(s.buckets.length, 7);
  assert.equal(s.bucketDays, 1);
  assert.deepEqual(s.buckets.map((b) => b.count), [2, 0, 1, 0, 0, 0, 2]);
  assert.equal(s.totalLogs, 5);
  assert.equal(s.trendPercent, 150);
  assert.equal(s.rangeStartMillis, at(2026, 12, 8));
  // No earlier logs: no trend
  assert.equal(computeRoutineStats({ routine: base, logs: logs(at(2026, 12, 14, 9)), range: 7, nowMillis: NOW }).trendPercent, null);
});

test('"All" buckets by week past 90 days', () => {
  const s = computeRoutineStats({ routine: base, logs: logs(at(2026, 6, 1, 9), at(2026, 12, 14, 9)), range: 'ALL', nowMillis: NOW });
  assert.equal(s.bucketDays, 7);
  assert.equal(s.buckets[0].startMillis, at(2026, 6, 1));
  assert.equal(s.buckets.reduce((n, b) => n + b.count, 0), 2);
  assert.equal(s.trendPercent, null);
});

test('gaps: median, middle half, histogram', () => {
  const h = 3_600_000;
  const t = [at(2026, 12, 14, 0), at(2026, 12, 14, 2), at(2026, 12, 14, 5), at(2026, 12, 14, 8), at(2026, 12, 14, 12), at(2026, 12, 14, 17)];
  const s = computeRoutineStats({ routine: base, logs: logs(...t), range: 7, nowMillis: NOW });
  const g = s.gaps!;
  assert.equal(g.count, 5);
  assert.equal(g.medianMillis, 3 * h);
  assert.equal(g.p25Millis, 3 * h);
  assert.equal(g.p75Millis, 4 * h);
  assert.equal(g.minMillis, 2 * h);
  assert.equal(g.maxMillis, 5 * h);
  assert.equal(g.histogram.reduce((n, b) => n + b.count, 0), 5);
  assert.equal(computeRoutineStats({ routine: base, logs: logs(t[0]), range: 7, nowMillis: NOW }).gaps, null);
});

test('heat map by weekday and hour', () => {
  // Dec 14, 2026 is a Monday
  const s = computeRoutineStats({ routine: base, logs: logs(at(2026, 12, 14, 9, 30), at(2026, 12, 13, 21)), range: 7, nowMillis: NOW });
  assert.equal(s.heatmap[0][9], 1);
  assert.equal(s.heatmap[6][21], 1);
  assert.equal(s.heatmap.flat().reduce((a, b) => a + b, 0), 2);
});

test('on time: From Logged Event against interval, with 5 min tolerance', () => {
  // Due +3h each time: on time, 4 min late (still on time), 30 min late, 10 min early
  const t = [at(2026, 12, 14, 0), at(2026, 12, 14, 3), at(2026, 12, 14, 6, 4), at(2026, 12, 14, 9, 34), at(2026, 12, 14, 12, 24)];
  const s = computeRoutineStats({ routine: base, logs: logs(...t), range: 7, nowMillis: NOW });
  assert.deepEqual(s.onTime, { eligible: 4, onTime: 3, percent: 75, medianLateMinutes: 30 });
});

test('on time: Dependent Chain uses the prerequisite log', () => {
  const routine = { ...base, ruleType: 'AFTER_DEPENDENCY' as const, dependencyDelayMinutes: 15 };
  const parents = [at(2026, 12, 14, 8), at(2026, 12, 14, 12)];
  // 8:10 (on time), 8:50 (same prerequisite: not counted), 13:00 (45 min late)
  const s = computeRoutineStats({
    routine,
    logs: logs(at(2026, 12, 14, 8, 10), at(2026, 12, 14, 8, 50), at(2026, 12, 14, 13)),
    parentLogMillis: parents,
    range: 7,
    nowMillis: NOW,
  });
  assert.deepEqual(s.onTime, { eligible: 2, onTime: 1, percent: 50, medianLateMinutes: 45 });
});

test('On-Demand has no on-time stat', () => {
  const s = computeRoutineStats({ routine: { ...base, ruleType: 'MANUAL_ONLY' }, logs: logs(at(2026, 12, 14, 9), at(2026, 12, 14, 12)), range: 7, nowMillis: NOW });
  assert.equal(s.onTime, null);
  assert.equal(s.missed, null);
});

test('At Set Times: missed share and most-missed slots, ignoring tally resets', () => {
  const routine: StatsRoutine = {
    ...base,
    ruleType: 'SET_TIMES',
    createdAtMillis: at(2026, 12, 7),
    setTimes: { ...defaultSetTimesSchedule(), timesMinutes: [8 * 60, 20 * 60], graceMinutes: 60, editedAtMillis: at(2026, 12, 7) },
  };
  // Mornings done (Dec 8–14, one 20 min late), evenings done only on weekdays Dec 8–11
  const t: number[] = [];
  for (let d = 8; d <= 14; d++) t.push(at(2026, 12, d, 8, d === 9 ? 20 : 0));
  for (let d = 8; d <= 11; d++) t.push(at(2026, 12, d, 20, 0));
  const s = computeRoutineStats({ routine, logs: logs(...t), range: 7, nowMillis: NOW });
  // Past slots: 7 mornings + 6 evenings (Dec 8–13); Dec 14 20:00 hasn't come yet
  assert.equal(s.missed!.slots, 13);
  assert.equal(s.missed!.missed, 2); // Sat Dec 12 and Sun Dec 13 evenings
  assert.deepEqual(s.missed!.worst, [{ minuteOfDay: 20 * 60, weekend: true, missed: 2 }]);
  assert.deepEqual(s.onTime, { eligible: 11, onTime: 10, percent: 91, medianLateMinutes: 20 });
});

test('who logged, for shared profiles only', () => {
  const l = [
    { loggedAtMillis: at(2026, 12, 14, 8), loggedByName: 'Sam' },
    { loggedAtMillis: at(2026, 12, 14, 9), loggedByName: 'Alex' },
    { loggedAtMillis: at(2026, 12, 14, 10), loggedByName: 'Sam' },
    { loggedAtMillis: at(2026, 12, 14, 11), loggedByName: null },
  ];
  assert.deepEqual(computeRoutineStats({ routine: base, logs: l, range: 7, nowMillis: NOW, shared: true }).byMember, [
    { name: 'Sam', count: 2 },
    { name: 'Alex', count: 1 },
    { name: 'Unknown', count: 1 },
  ]);
  assert.equal(computeRoutineStats({ routine: base, logs: l, range: 7, nowMillis: NOW }).byMember, null);
});

test('no trend when logging began partway through the previous period', () => {
  const s = computeRoutineStats({ routine: base, logs: logs(at(2026, 12, 5, 9), at(2026, 12, 6, 9), at(2026, 12, 12, 9)), range: 7, nowMillis: NOW });
  assert.equal(s.trendPercent, null);
});
