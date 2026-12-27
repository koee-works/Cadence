import { test } from 'node:test';
import assert from 'node:assert/strict';
import { UpcomingRoutine, projectUpcoming, upcomingHours } from '../src/engine/upcoming';
import { defaultSetTimesSchedule } from '../src/engine/setTimesSchedule';

// Same cases as UpcomingTest.kt. Local time: 2026-12-14 21:30.
const NOW = new Date(2026, 11, 14, 21, 30).getTime();
const at = (d: number, h: number, m = 0) => new Date(2026, 11, d, h, m).getTime();
const r = (over: Partial<UpcomingRoutine>): UpcomingRoutine => ({
  id: 1,
  ruleType: 'AFTER_COMPLETION',
  isActive: true,
  urgency: 'ON_TRACK',
  dueMillis: null,
  intervalMinutes: 180,
  loopWindowStartMinutes: 0,
  loopWindowEndMinutes: 1439,
  setTimes: null,
  dependsOnId: null,
  dependencyDelayMinutes: 0,
  ...over,
});
const times = (o: { atMillis: number }[]) =>
  o.map((x) => { const d = new Date(x.atMillis); return `${d.getDate()} ${d.getHours()}:${String(d.getMinutes()).padStart(2, '0')}`; });

test('upcoming: interval repeats every 3h for 24h, first one is NEXT', () => {
  const o = projectUpcoming([r({ dueMillis: at(14, 22, 0) })], NOW);
  assert.deepEqual(times(o), ['14 22:00', '15 1:00', '15 4:00', '15 7:00', '15 10:00', '15 13:00', '15 16:00', '15 19:00']);
  assert.deepEqual(o.map((x) => x.status), ['NEXT', ...Array(7).fill('PROJECTED')]);
});

test('upcoming: overdue counts the next one from now', () => {
  const o = projectUpcoming([r({ dueMillis: at(14, 20, 0), urgency: 'OVERDUE', intervalMinutes: 600 })], NOW);
  assert.deepEqual(times(o), ['14 20:00', '15 7:30', '15 17:30']);
  assert.equal(o[0].status, 'OVERDUE');
});

test('upcoming: daily loop stays inside its window', () => {
  const o = projectUpcoming(
    [r({ ruleType: 'DAILY_LOOP', dueMillis: at(15, 8), intervalMinutes: 240, loopWindowStartMinutes: 8 * 60, loopWindowEndMinutes: 20 * 60 })],
    NOW,
  );
  assert.deepEqual(times(o), ['15 8:00', '15 12:00', '15 16:00', '15 20:00']);
});

test('upcoming: at set times follows its slots', () => {
  const setTimes = { ...defaultSetTimesSchedule(), timesMinutes: [8 * 60, 20 * 60], editedAtMillis: 0, tallyResetAtMillis: null };
  const o = projectUpcoming([r({ ruleType: 'SET_TIMES', dueMillis: at(15, 8), setTimes })], NOW);
  assert.deepEqual(times(o), ['15 8:00', '15 20:00']);
});

test('upcoming: after another routine follows each of its prerequisite times', () => {
  const o = projectUpcoming(
    [
      r({ id: 1, dueMillis: at(14, 22, 0), intervalMinutes: 480 }),
      r({ id: 2, ruleType: 'AFTER_DEPENDENCY', urgency: 'WAITING_DEPENDENCY', dependsOnId: 1, dependencyDelayMinutes: 15 }),
      r({ id: 3, ruleType: 'AFTER_DEPENDENCY', urgency: 'WAITING_DEPENDENCY', dependsOnId: 2, dependencyDelayMinutes: 5 }),
    ],
    NOW,
  );
  assert.deepEqual(times(o.filter((x) => x.routineId === 2)), ['14 22:15', '15 6:15', '15 14:15']);
  assert.deepEqual(times(o.filter((x) => x.routineId === 3)), ['14 22:20', '15 6:20', '15 14:20']);
});

test('upcoming: excluded rules, the cap, and the hour layout', () => {
  assert.deepEqual(projectUpcoming([r({ dueMillis: at(15, 9), isActive: false })], NOW), []);
  assert.deepEqual(projectUpcoming([r({ ruleType: 'MANUAL_ONLY', urgency: 'ON_DEMAND' })], NOW), []);
  assert.equal(projectUpcoming([r({ dueMillis: at(14, 21, 31), intervalMinutes: 1 })], NOW).length, 48);

  const o = projectUpcoming([r({ dueMillis: at(14, 21, 0), urgency: 'OVERDUE', intervalMinutes: 120 })], NOW);
  const hours = upcomingHours(o, NOW);
  assert.equal(hours[0].hourStartMillis, null); // overdue row
  assert.equal(hours[1].hourStartMillis, at(14, 21)); // the current hour is always shown
  assert.equal(hours[1].occurrences.length, 0);
  assert.equal(hours[2].hourStartMillis, at(14, 23)); // 21:30 + 2h
  assert.equal(hours.find((h) => h.startsNewDay)?.hourStartMillis, at(15, 1));
});
