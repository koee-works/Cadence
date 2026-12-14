process.env.TZ = 'America/New_York';

import assert from 'node:assert/strict';
import test from 'node:test';
import { applyTimeSuggestion, suggestSetTimes } from '../src/engine/scheduleSuggestions';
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
  assert.deepEqual({ ...s[0] }, { key: 'r1:480', fromMinutes: 480, toMinutes: 460, matched: 20, around: 20, spanDays: 19 });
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
