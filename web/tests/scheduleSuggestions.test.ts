process.env.TZ = 'America/New_York';

import assert from 'node:assert/strict';
import test from 'node:test';
import { SuggestionRoutine, applyTimeSuggestion, suggestForRoutine, suggestSetTimes, timingStatus, weightedPercentile } from '../src/engine/scheduleSuggestions';
import { SetTimesConfig, defaultSetTimesSchedule } from '../src/engine/setTimesSchedule';

// Mirrored by ScheduleSuggestionsTest.kt. Keep the cases in step.

const at = (y: number, mo: number, d: number, h = 0, mi = 0) => new Date(y, mo - 1, d, h, mi).getTime();
const NOW = at(2026, 12, 14, 23);
const CREATED = at(2026, 11, 1);

const schedule = (over: Partial<SetTimesConfig> = {}): SetTimesConfig => ({
  ...defaultSetTimesSchedule(),
  timesMinutes: [8 * 60, 20 * 60],
  graceMinutes: 0,
  editedAtMillis: CREATED,
  tallyResetAtMillis: null,
  ...over,
});

/** One log a day for `days` days ending Dec 14, at hh:mm plus a small daily wobble. */
function daily(days: number, h: number, mi: number, wobble: number[] = [0, 5, -5, 10, -10, 0, 5]): number[] {
  return Array.from({ length: days }, (_, i) => at(2026, 12, 14 - i, h, mi + wobble[i % wobble.length]));
}

test('suggests moving a time to when it is actually done', () => {
  const logs = [...daily(21, 7, 40), ...daily(21, 20, 0)];
  const s = suggestSetTimes('r1', schedule(), CREATED, logs, NOW);
  assert.equal(s.length, 1);
  // The first morning log completes the evening slot before it (still open until 8:00), so 20 match.
  assert.deepEqual({ ...s[0] }, { key: 'r1:480', kind: 'SET_TIME', fromMinutes: 480, toMinutes: 460, matched: 20, around: 20, spanDays: 19 });
  assert.deepEqual(applyTimeSuggestion(schedule(), s[0]).timesMinutes, [460, 1200]);
});

test('late logs move a time later', () => {
  const logs = [...daily(21, 8, 0), ...daily(21, 20, 50)];
  const s = suggestSetTimes('r1', schedule(), CREATED, logs, NOW);
  assert.deepEqual(s.map((x) => [x.fromMinutes, x.toMinutes]), [[1200, 1250]]);
});

test('no suggestion for small shifts', () => {
  assert.deepEqual(suggestSetTimes('r1', schedule(), CREATED, [...daily(21, 7, 50), ...daily(21, 20, 0)], NOW), []);
});

const morning = () => schedule({ timesMinutes: [8 * 60] });

test('needs 10 logs over 14 days', () => {
  assert.deepEqual(suggestSetTimes('r1', morning(), CREATED, daily(9, 7, 30), NOW), []);
  // 12 logs, but all within 11 days
  assert.deepEqual(suggestSetTimes('r1', morning(), CREATED, daily(12, 7, 30), NOW), []);
  assert.equal(suggestSetTimes('r1', morning(), CREATED, daily(15, 7, 30), NOW).length, 1);
});

test('scattered logs suggest nothing', () => {
  const logs = daily(21, 7, 30, [0, -60, 50, -40, 30, -70, 60]);
  assert.deepEqual(suggestSetTimes('r1', morning(), CREATED, logs, NOW), []);
});

test('waits 14 days after a schedule change', () => {
  const logs = daily(21, 7, 30);
  assert.deepEqual(suggestSetTimes('r1', schedule({ timesMinutes: [8 * 60], editedAtMillis: at(2026, 12, 5) }), CREATED, logs, NOW), []);
  assert.equal(suggestSetTimes('r1', morning(), CREATED, logs, NOW).length, 1);
});

test('"Not now" hides it until it ends', () => {
  const logs = daily(21, 7, 30);
  assert.deepEqual(suggestSetTimes('r1', morning(), CREATED, logs, NOW, { 'r1:480': NOW + 1 }), []);
  assert.equal(suggestSetTimes('r1', morning(), CREATED, logs, NOW, { 'r1:480': NOW - 1 }).length, 1);
});

test("won't move a time past another of the routine's times", () => {
  // 8:00 is done around 9:10, past the 9:00 time
  const s = schedule({ timesMinutes: [8 * 60, 9 * 60], graceMinutes: 120 });
  assert.deepEqual(suggestSetTimes('r1', s, CREATED, daily(21, 9, 10), NOW).filter((x) => x.fromMinutes === 480), []);
});

// ---------------------------------------------------------------------------------------
// Other rules

const routine = (over: Partial<SuggestionRoutine>): SuggestionRoutine => ({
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
function loop(days: number, startH: number, startMi: number, gapMinutes: number, endH: number, wobble = [0, 5, -5, 10, -10]): number[] {
  const out: number[] = [];
  let k = 0;
  for (let i = 0; i < days; i++) {
    for (let m = startH * 60 + startMi; m <= endH * 60; m += gapMinutes) {
      out.push(at(2026, 12, 14 - i, 0, m + wobble[k++ % wobble.length]));
    }
  }
  return out;
}

test('From Logged Event: interval to the typical time between logs', () => {
  // Every ~4h from 7:00 to 23:00; overnight gaps (8h, over 2.5 intervals) don't count
  const s = suggestForRoutine({ routine: routine({}), logMillis: loop(20, 7, 0, 240, 23), nowMillis: NOW });
  assert.equal(s.length, 1);
  assert.equal(s[0].kind, 'INTERVAL');
  assert.equal(s[0].key, 'r2:INTERVAL');
  assert.equal(s[0].fromMinutes, 180);
  assert.equal(s[0].toMinutes, 240);
  // A 3h interval that's kept: nothing
  assert.deepEqual(suggestForRoutine({ routine: routine({}), logMillis: loop(20, 7, 0, 180, 22), nowMillis: NOW }), []);
  // Close to the interval (10% rule): 3h vs typical 3h 15m is not enough
  assert.deepEqual(suggestForRoutine({ routine: routine({}), logMillis: loop(20, 7, 0, 195, 22, [0]), nowMillis: NOW }), []);
});

test('Loop in Day: start time and in-day interval', () => {
  const r = routine({ ruleType: 'DAILY_LOOP', intervalMinutes: 60 });
  // Starts ~8:30 every day, every ~90 min until 20:00
  const s = suggestForRoutine({ routine: r, logMillis: loop(20, 8, 30, 90, 20, [0]), nowMillis: NOW });
  assert.deepEqual(s.map((x) => [x.kind, x.fromMinutes, x.toMinutes]), [
    ['LOOP_START', 420, 510],
    ['INTERVAL', 60, 90],
  ]);
});

test('Dependent Chain: delay to the typical time after the prerequisite', () => {
  const parents = Array.from({ length: 20 }, (_, i) => at(2026, 12, 14 - i, 7, 0));
  const wob = [0, 5, -5, 10, -10];
  const logs = parents.map((p, i) => p + (40 + wob[i % 5]) * 60_000);
  const r = routine({ ruleType: 'AFTER_DEPENDENCY', dependencyDelayMinutes: 0 });
  const s = suggestForRoutine({ routine: r, logMillis: logs, parentLogMillis: parents, nowMillis: NOW });
  assert.deepEqual(s.map((x) => [x.kind, x.fromMinutes, x.toMinutes, x.matched]), [['DELAY', 0, 40, 20]]);
  // A second log after the same prerequisite isn't another sample
  const extra = suggestForRoutine({ routine: r, logMillis: [...logs, ...parents.map((p) => p + 3 * 3_600_000)], parentLogMillis: parents, nowMillis: NOW });
  assert.equal(extra[0].matched, 20);
});

test('On-Demand has nothing to suggest', () => {
  assert.deepEqual(suggestForRoutine({ routine: routine({ ruleType: 'MANUAL_ONLY' }), logMillis: loop(20, 7, 0, 240, 23), nowMillis: NOW }), []);
});

test("waits 14 days after this device changed the schedule, and honors Not now", () => {
  const logs = loop(20, 7, 0, 240, 23);
  assert.deepEqual(suggestForRoutine({ routine: routine({}), logMillis: logs, nowMillis: NOW, scheduleEditedAtMillis: at(2026, 12, 5) }), []);
  assert.deepEqual(suggestForRoutine({ routine: routine({}), logMillis: logs, nowMillis: NOW, dismissed: { 'r2:INTERVAL': NOW + 1 } }), []);
});

// ---------------------------------------------------------------------------------------
// Suggested Timing row: why there's no suggestion

const me = { isOwner: true, isActive: true };
const setTimesRoutine = (s: SetTimesConfig) => routine({ syncUuid: 'r1', ruleType: 'SET_TIMES', setTimes: s });

test('timing status: suggestions, or who and what holds them back', () => {
  const logs = loop(20, 7, 0, 240, 23);
  const input = { routine: routine({}), logMillis: logs, nowMillis: NOW };
  const ok = timingStatus(input, me);
  assert.equal(ok.kind, 'suggestions');
  assert.deepEqual(timingStatus({ ...input, routine: routine({ ruleType: 'MANUAL_ONLY' }) }, me), { kind: 'noSchedule' });
  assert.deepEqual(timingStatus(input, { isOwner: true, isActive: false }), { kind: 'paused' });
  assert.deepEqual(timingStatus(input, { isOwner: false, isActive: true }), { kind: 'ownerOnly' });
  const edited = at(2026, 12, 5);
  assert.deepEqual(timingStatus({ ...input, scheduleEditedAtMillis: edited }, me), { kind: 'cooldown', untilMillis: edited + 14 * 86_400_000 });
  assert.deepEqual(timingStatus({ ...input, dismissed: { 'r2:INTERVAL': NOW + 5 } }, me), { kind: 'hidden', untilMillis: NOW + 5, keys: ['r2:INTERVAL'] });
});

test('timing status: collecting, varies, matches', () => {
  // 9 logs over 7 days (the daily wobble shaves the 8th): still collecting
  assert.deepEqual(timingStatus({ routine: setTimesRoutine(morning()), logMillis: daily(9, 7, 30), nowMillis: NOW }, me), { kind: 'collecting', samples: 9, spanDays: 7, unit: 'logs' });
  // No logs at all
  assert.deepEqual(timingStatus({ routine: setTimesRoutine(morning()), logMillis: [], nowMillis: NOW }, me), { kind: 'collecting', samples: 0, spanDays: 0, unit: 'logs' });
  const scattered = daily(21, 7, 30, [0, -60, 50, -40, 30, -70, 60]);
  assert.deepEqual(timingStatus({ routine: setTimesRoutine(morning()), logMillis: scattered, nowMillis: NOW }, me), { kind: 'varies' });
  assert.deepEqual(timingStatus({ routine: setTimesRoutine(morning()), logMillis: daily(21, 7, 55), nowMillis: NOW }, me), { kind: 'matches' });
  // A kept 3h interval
  assert.deepEqual(timingStatus({ routine: routine({}), logMillis: loop(20, 7, 0, 180, 22), nowMillis: NOW }, me), { kind: 'matches' });
  // Once a day against a 2h interval: the daily gaps count now, because long gaps are
  // measured against the typical gap (a day), not the setting.
  const onceADay = Array.from({ length: 7 }, (_, i) => at(2026, 12, 14 - i, 9));
  assert.deepEqual(timingStatus({ routine: routine({ intervalMinutes: 120 }), logMillis: onceADay, nowMillis: NOW }, me), { kind: 'collecting', samples: 6, spanDays: 5, unit: 'gaps' });
});

// ---------------------------------------------------------------------------------------
// Gap filter and recency

/** Every `every` minutes from 07:00 to 22:00, for `days` days ending `endDaysAgo` days before NOW. */
function spaced(days: number, every: number, endDaysAgo = 0): number[] {
  const out: number[] = [];
  for (let d = days - 1 + endDaysAgo; d >= endDaysAgo; d--) {
    for (let m = 7 * 60; m <= 22 * 60; m += every) out.push(at(2026, 12, 14 - d, 0) + m * 60_000);
  }
  return out;
}

test('a badly set interval still gets a suggestion (set 1h, really 3h)', () => {
  const s = suggestForRoutine({ routine: routine({ intervalMinutes: 60 }), logMillis: spaced(20, 180), nowMillis: NOW });
  assert.equal(s.length, 1);
  assert.equal(s[0].kind, 'INTERVAL');
  assert.equal(s[0].toMinutes, 180);
});

test('recent weeks count most: a routine that stretched from 2.5h to 3.5h follows the change', () => {
  // 30 older days every 150 min, then the last 21 days every 210 min. Plain median: 150.
  const logs = [...spaced(30, 150, 21), ...spaced(21, 210)];
  const s = suggestForRoutine({ routine: routine({ intervalMinutes: 150, createdAtMillis: 0 }), logMillis: logs, nowMillis: NOW });
  assert.equal(s.length, 1);
  assert.equal(s[0].toMinutes, 210);
});

test('weighted percentile matches the plain one with equal weights', () => {
  const w = [10, 20, 35, 40, 90].map((value) => ({ value, weight: 1 }));
  assert.equal(weightedPercentile(w, 0.5), 35);
  assert.equal(weightedPercentile(w, 0.25), 20);
  assert.equal(weightedPercentile(w, 0.75), 40);
});
