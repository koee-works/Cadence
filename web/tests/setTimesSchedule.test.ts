// Times are local; run these in a zone with daylight saving so the DST cases mean something.
process.env.TZ = 'America/New_York';

import assert from 'node:assert/strict';
import test from 'node:test';
import {
  SetTimesSchedule,
  defaultSetTimesSchedule,
  describeSetTimes,
  evaluateSetTimes,
  isScheduledDay,
  nextSlotAfter,
  evaluateRoutineSetTimes,
  parseIsoDate,
  sanitizeSetTimes,
  slotDeadline,
  slotsBetween,
} from '../src/engine/setTimesSchedule';
import {
  applyLogRoutine,
  applyResetSetTimesTally,
  applySaveRoutine,
  createInitialDatabaseState,
  refreshSetTimesDue,
} from '../src/storage/localDb';
import { decodeBackupJson, encodeBackupJson } from '../src/sync/backupJsonCodec';
import { exportSnapshot } from '../src/sync/syncSnapshotStore';
import { encodeVTodo, parseVTodos } from '../src/sync/calDavSyncAdapter';
import { TAG_PALETTE } from '../src/utils/colorCodec';

// Mirrored by SetTimesScheduleTest.kt. Keep the cases in step.

const at = (y: number, mo: number, d: number, h = 0, mi = 0) => new Date(y, mo - 1, d, h, mi).getTime();
const hm = (millis: number) => {
  const d = new Date(millis);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')} ${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
};
const schedule = (over: Partial<SetTimesSchedule>): SetTimesSchedule => ({ ...defaultSetTimesSchedule(), ...over });
const date = (iso: string) => parseIsoDate(iso)!;

test('daily times make one slot per time per day', () => {
  const s = schedule({ timesMinutes: [20 * 60, 8 * 60] });
  assert.deepEqual(slotsBetween(s, at(2026, 12, 14), at(2026, 12, 15, 23, 59)).map(hm), [
    '2026-12-14 08:00', '2026-12-14 20:00', '2026-12-15 08:00', '2026-12-15 20:00',
  ]);
});

test('days of the week', () => {
  const weekdays = schedule({ pattern: 'DAYS_OF_WEEK', daysOfWeek: 0b0011111 });
  assert.equal(isScheduledDay(weekdays, date('2026-12-18')), true); // Friday
  assert.equal(isScheduledDay(weekdays, date('2026-12-19')), false); // Saturday
  assert.equal(isScheduledDay(weekdays, date('2026-12-21')), true); // Monday
});

test('days of the month, including missing days and the last day', () => {
  const the31st = schedule({ pattern: 'DAYS_OF_MONTH', daysOfMonth: [31] });
  assert.equal(isScheduledDay(the31st, date('2026-04-30')), true); // April has no 31st
  assert.equal(isScheduledDay(the31st, date('2026-05-30')), false);
  assert.equal(isScheduledDay(the31st, date('2026-05-31')), true);

  const lastAnd31st = schedule({ pattern: 'DAYS_OF_MONTH', daysOfMonth: [31, 0] });
  assert.equal(slotsBetween({ ...lastAnd31st, timesMinutes: [600] }, at(2026, 4, 1), at(2026, 4, 30, 23)).length, 1);

  const leap = schedule({ pattern: 'DAYS_OF_MONTH', daysOfMonth: [0], timesMinutes: [600] });
  assert.equal(hm(nextSlotAfter(leap, at(2028, 2, 1))!), '2028-02-29 10:00');
});

test('every N days counts calendar days across daylight saving', () => {
  const s = schedule({ pattern: 'EVERY_N_DAYS', everyNDays: 3, startDate: '2026-03-07', timesMinutes: [9 * 60] });
  assert.deepEqual(slotsBetween(s, at(2026, 3, 1), at(2026, 3, 16, 23, 59)).map(hm), [
    '2026-03-07 09:00', '2026-03-10 09:00', '2026-03-13 09:00', '2026-03-16 09:00',
  ]);
});

test('times stay on the wall clock through daylight saving changes', () => {
  const s = schedule({ timesMinutes: [8 * 60] });
  assert.equal(hm(nextSlotAfter(s, at(2026, 3, 7, 12))!), '2026-03-08 08:00');
  assert.equal(hm(nextSlotAfter(s, at(2026, 10, 31, 12))!), '2026-11-01 08:00');
});

test('one-off dates end the schedule', () => {
  const s = schedule({ repeats: false, dates: ['2026-12-20', '2026-12-22'], timesMinutes: [15 * 60] });
  assert.equal(hm(nextSlotAfter(s, at(2026, 12, 14))!), '2026-12-20 15:00');
  assert.equal(hm(nextSlotAfter(s, at(2026, 12, 20, 16))!), '2026-12-22 15:00');
  assert.equal(nextSlotAfter(s, at(2026, 12, 22, 16)), null);
  const done = evaluateSetTimes(s, [at(2026, 12, 20, 15, 5), at(2026, 12, 22, 14)], at(2026, 12, 14), at(2026, 12, 23));
  assert.equal(done.current, null);
  assert.equal(done.doneCount, 2);
});

test('grace period: until the next slot, or a set time', () => {
  const s = schedule({ timesMinutes: [8 * 60, 20 * 60] });
  assert.equal(hm(slotDeadline(s, at(2026, 12, 14, 8))), '2026-12-14 20:00');
  assert.equal(hm(slotDeadline({ ...s, graceMinutes: 30 }, at(2026, 12, 14, 8))), '2026-12-14 08:30');
  // A grace period never reaches past the next slot
  assert.equal(hm(slotDeadline({ ...s, graceMinutes: 240, timesMinutes: [8 * 60, 9 * 60] }, at(2026, 12, 14, 8))), '2026-12-14 09:00');
  // The last slot of a one-off schedule ends with its day
  const once = schedule({ repeats: false, dates: ['2026-12-20'], timesMinutes: [15 * 60] });
  assert.equal(hm(slotDeadline(once, at(2026, 12, 20, 15))), '2026-12-21 00:00');
});

test('late and early logs complete the current slot; early reaches only one slot ahead', () => {
  const s = schedule({ timesMinutes: [8 * 60, 20 * 60] });
  const anchor = at(2026, 12, 14);

  const late = evaluateSetTimes(s, [at(2026, 12, 14, 9, 15)], anchor, at(2026, 12, 14, 10));
  assert.equal(late.doneCount, 1);
  assert.equal(hm(late.current!.atMillis), '2026-12-14 20:00');
  assert.equal(late.current!.state, 'upcoming');

  // Logged hours early: completes 8:00, and the next slot is shown
  const early = evaluateSetTimes(s, [at(2026, 12, 14, 6)], anchor, at(2026, 12, 14, 6, 1));
  assert.equal(early.doneCount, 1);
  assert.equal(hm(early.current!.atMillis), '2026-12-14 20:00');

  // A second early log before 8:00 can't also complete 20:00
  const twice = evaluateSetTimes(s, [at(2026, 12, 14, 6), at(2026, 12, 14, 7)], anchor, at(2026, 12, 14, 7, 1));
  assert.equal(twice.doneCount, 1);
  assert.equal(twice.extraLogCount, 1);
  assert.equal(hm(twice.current!.atMillis), '2026-12-14 20:00');

  // After 8:00 has passed, an early log does complete 20:00
  const next = evaluateSetTimes(s, [at(2026, 12, 14, 6), at(2026, 12, 14, 9)], anchor, at(2026, 12, 14, 9, 1));
  assert.equal(next.doneCount, 2);
  assert.equal(hm(next.current!.atMillis), '2026-12-15 08:00');
});

test('missed slots are tallied and the routine moves on', () => {
  const s = schedule({ timesMinutes: [8 * 60, 20 * 60], graceMinutes: 60 });
  const anchor = at(2026, 12, 14);

  // 8:00 still due inside its grace period
  const due = evaluateSetTimes(s, [], anchor, at(2026, 12, 14, 8, 30));
  assert.equal(due.current!.state, 'due');
  assert.equal(due.missedCount, 0);

  // After the grace period: missed, and the current slot is 20:00
  const missed = evaluateSetTimes(s, [], anchor, at(2026, 12, 14, 9, 30));
  assert.equal(missed.missedCount, 1);
  assert.equal(hm(missed.current!.atMillis), '2026-12-14 20:00');

  // A log after 8:00 was missed completes 20:00 early
  const recovered = evaluateSetTimes(s, [at(2026, 12, 14, 10)], anchor, at(2026, 12, 14, 10, 1));
  assert.equal(recovered.missedCount, 1);
  assert.equal(recovered.doneCount, 1);
  assert.equal(hm(recovered.current!.atMillis), '2026-12-15 08:00');

  // Two days with nothing logged: four missed
  const away = evaluateSetTimes(s, [], anchor, at(2026, 12, 16, 7));
  assert.equal(away.missedCount, 4);
  assert.equal(hm(away.current!.atMillis), '2026-12-16 08:00');
});

test('resetting the tally starts counting from the reset', () => {
  const s = schedule({ timesMinutes: [8 * 60, 20 * 60], graceMinutes: 60 });
  const afterReset = evaluateSetTimes(s, [], at(2026, 12, 15, 12), at(2026, 12, 16, 7));
  assert.equal(afterReset.missedCount, 1); // only Dec 15 20:00
});

test('describes schedules in plain language', () => {
  assert.equal(
    describeSetTimes(schedule({ pattern: 'DAYS_OF_WEEK', daysOfWeek: 0b0011111 }), false),
    '8:00 AM, 8:00 PM · Weekdays',
  );
  assert.equal(
    describeSetTimes(schedule({ pattern: 'DAYS_OF_MONTH', daysOfMonth: [0, 15, 1], timesMinutes: [720] }), true),
    '12:00 · Monthly on 1st, 15th, last day',
  );
  assert.equal(describeSetTimes(schedule({ pattern: 'EVERY_N_DAYS', everyNDays: 3 }), false), '8:00 AM, 8:00 PM · Every 3 days');
});

// ---------------------------------------------------------------------------------------
// Routines: saving, logging, the tally reset, and backups

function setTimesRoutine(schedule: Partial<SetTimesSchedule>, nowMillis: number) {
  const db = { ...createInitialDatabaseState() };
  db.settings = { ...db.settings, hasCompletedOnboarding: true };
  return applySaveRoutine(
    db,
    {
      existingId: null,
      name: 'Medicine',
      notes: '',
      iconKey: 'medication',
      colorArgb: TAG_PALETTE[0].colorArgb,
      ruleType: 'SET_TIMES',
      intervalMinutes: 180,
      loopWindowStartMinutes: 420,
      loopWindowEndMinutes: 1260,
      dependsOnRoutineId: null,
      dependencyDelayMinutes: 0,
      reminderEnabled: true,
      alertQuality: 'STANDARD_NOTIFICATION',
      reminderOffsetMinutes: 0,
      customReminderText: '',
      tagIds: [],
      startTimerImmediately: false,
      setTimes: schedule.timesMinutes ? { ...defaultSetTimesSchedule(), ...schedule } : defaultSetTimesSchedule(),
    },
    nowMillis,
  );
}

test('a saved routine is due at its next slot, and logging moves it on', () => {
  const created = at(2026, 12, 14, 7);
  const saved = setTimesRoutine({ timesMinutes: [8 * 60, 20 * 60], graceMinutes: 60 }, created);
  let db = refreshSetTimesDue(saved.state, created);
  assert.equal(hm(db.routines[0].nextDueAtMillis!), '2026-12-14 08:00');

  db = refreshSetTimesDue(applyLogRoutine(db, saved.savedId, '', at(2026, 12, 14, 8, 5), null, at(2026, 12, 14, 8, 5)).state, at(2026, 12, 14, 8, 5));
  assert.equal(hm(db.routines[0].nextDueAtMillis!), '2026-12-14 20:00');

  // Missing 20:00 moves it on to tomorrow without any change
  db = refreshSetTimesDue(db, at(2026, 12, 14, 21, 30));
  assert.equal(hm(db.routines[0].nextDueAtMillis!), '2026-12-15 08:00');
  assert.equal(refreshSetTimesDue(db, at(2026, 12, 14, 21, 31)), db); // nothing changed: same state
});

test('reset tally and schedule edits restart counting; other edits keep it', () => {
  const created = at(2026, 12, 14, 7);
  const saved = setTimesRoutine({ timesMinutes: [8 * 60, 20 * 60], graceMinutes: 60 }, created);
  const id = saved.savedId;
  const later = at(2026, 12, 16, 7);
  const status = (db: typeof saved.state) =>
    evaluateRoutineSetTimes(db.routines[0], [], later)!;
  assert.equal(status(saved.state).missedCount, 4);

  const reset = applyResetSetTimesTally(saved.state, id, at(2026, 12, 15, 12));
  assert.equal(status(reset).missedCount, 1);

  // Renaming doesn't touch the tally
  const input = {
    existingId: id, name: 'Medicine (AM/PM)', notes: '', iconKey: 'medication', colorArgb: TAG_PALETTE[0].colorArgb,
    ruleType: 'SET_TIMES' as const, intervalMinutes: 180, loopWindowStartMinutes: 420, loopWindowEndMinutes: 1260,
    dependsOnRoutineId: null, dependencyDelayMinutes: 0, reminderEnabled: true,
    alertQuality: 'STANDARD_NOTIFICATION' as const, reminderOffsetMinutes: 0, customReminderText: '', tagIds: [],
    startTimerImmediately: false,
    setTimes: { ...defaultSetTimesSchedule(), timesMinutes: [20 * 60, 8 * 60], graceMinutes: 60 },
  };
  const renamed = applySaveRoutine(reset, input, at(2026, 12, 15, 13)).state;
  assert.equal(status(renamed).missedCount, 1);

  // Changing the times starts again from the edit
  const retimed = applySaveRoutine(reset, { ...input, setTimes: { ...input.setTimes, timesMinutes: [9 * 60] } }, at(2026, 12, 15, 13)).state;
  assert.equal(status(retimed).missedCount, 0);
});

test('schedules survive backups; schema 2 only when needed', () => {
  const saved = setTimesRoutine({ timesMinutes: [8 * 60], pattern: 'DAYS_OF_MONTH', daysOfMonth: [0, 15] }, at(2026, 12, 14));
  const snapshot = exportSnapshot(saved.state, true, at(2026, 12, 14, 1));
  assert.equal(snapshot.schemaVersion, 2);
  const decoded = decodeBackupJson(encodeBackupJson(snapshot, true));
  assert.equal(decoded.routines[0].ruleType, 'SET_TIMES');
  assert.deepEqual(decoded.routines[0].setTimes?.daysOfMonth, [0, 15]);

  // A routine with a broken schedule comes back as On-Demand instead of failing
  const broken = JSON.parse(encodeBackupJson(snapshot, true));
  broken.routines[0].setTimes = { timesMinutes: [] };
  const fallback = decodeBackupJson(JSON.stringify(broken));
  assert.equal(fallback.routines[0].ruleType, 'MANUAL_ONLY');
  assert.equal(fallback.routines[0].setTimes, null);

  const empty = exportSnapshot(createInitialDatabaseState(), true, 0);
  assert.equal(empty.schemaVersion, 1);
});

test('sanitizeSetTimes drops values out of range', () => {
  const s = sanitizeSetTimes({
    timesMinutes: [600, 600, -5, 1440, 480, 1.5],
    pattern: 'HOURLY',
    daysOfWeek: 999,
    daysOfMonth: [31, 32, 0],
    everyNDays: 1,
    startDate: '14/12/2026',
    dates: ['2026-12-20', 'soon', '2026-12-20'],
    graceMinutes: 45,
  })!;
  assert.deepEqual(s.timesMinutes, [480, 600]);
  assert.equal(s.pattern, 'DAILY');
  assert.equal(s.daysOfWeek, 127);
  assert.deepEqual(s.daysOfMonth, [0, 31]);
  assert.equal(s.everyNDays, 2);
  assert.equal(s.startDate, null);
  assert.deepEqual(s.dates, ['2026-12-20']);
  assert.equal(s.graceMinutes, 0);
  assert.equal(sanitizeSetTimes({ timesMinutes: [] }), null);
  assert.equal(sanitizeSetTimes('daily'), null);
});

test('schedules survive CalDAV', () => {
  const saved = setTimesRoutine({ timesMinutes: [8 * 60, 13 * 60], pattern: 'DAYS_OF_WEEK', daysOfWeek: 0b0010101 }, at(2026, 12, 14));
  const [todo] = parseVTodos(encodeVTodo(saved.state.routines[0], [], 'Personal', at(2026, 12, 14)));
  assert.equal(todo.ruleType, 'SET_TIMES');
  assert.deepEqual(todo.setTimes?.timesMinutes, [480, 780]);
  assert.equal(todo.setTimes?.daysOfWeek, 0b0010101);
});
