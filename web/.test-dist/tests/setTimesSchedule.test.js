"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
// Times are local; run these in a zone with daylight saving so the DST cases mean something.
process.env.TZ = 'America/New_York';
const strict_1 = __importDefault(require("node:assert/strict"));
const node_test_1 = __importDefault(require("node:test"));
const setTimesSchedule_1 = require("../src/engine/setTimesSchedule");
const localDb_1 = require("../src/storage/localDb");
const backupJsonCodec_1 = require("../src/sync/backupJsonCodec");
const syncSnapshotStore_1 = require("../src/sync/syncSnapshotStore");
const calDavSyncAdapter_1 = require("../src/sync/calDavSyncAdapter");
const colorCodec_1 = require("../src/utils/colorCodec");
// Mirrored by SetTimesScheduleTest.kt. Keep the cases in step.
const at = (y, mo, d, h = 0, mi = 0) => new Date(y, mo - 1, d, h, mi).getTime();
const hm = (millis) => {
    const d = new Date(millis);
    return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')} ${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
};
const schedule = (over) => ({ ...(0, setTimesSchedule_1.defaultSetTimesSchedule)(), ...over });
const date = (iso) => (0, setTimesSchedule_1.parseIsoDate)(iso);
(0, node_test_1.default)('daily times make one slot per time per day', () => {
    const s = schedule({ timesMinutes: [20 * 60, 8 * 60] });
    strict_1.default.deepEqual((0, setTimesSchedule_1.slotsBetween)(s, at(2026, 12, 14), at(2026, 12, 15, 23, 59)).map(hm), [
        '2026-12-14 08:00', '2026-12-14 20:00', '2026-12-15 08:00', '2026-12-15 20:00',
    ]);
});
(0, node_test_1.default)('days of the week', () => {
    const weekdays = schedule({ pattern: 'DAYS_OF_WEEK', daysOfWeek: 0b0011111 });
    strict_1.default.equal((0, setTimesSchedule_1.isScheduledDay)(weekdays, date('2026-12-18')), true); // Friday
    strict_1.default.equal((0, setTimesSchedule_1.isScheduledDay)(weekdays, date('2026-12-19')), false); // Saturday
    strict_1.default.equal((0, setTimesSchedule_1.isScheduledDay)(weekdays, date('2026-12-21')), true); // Monday
});
(0, node_test_1.default)('days of the month, including missing days and the last day', () => {
    const the31st = schedule({ pattern: 'DAYS_OF_MONTH', daysOfMonth: [31] });
    strict_1.default.equal((0, setTimesSchedule_1.isScheduledDay)(the31st, date('2026-04-30')), true); // April has no 31st
    strict_1.default.equal((0, setTimesSchedule_1.isScheduledDay)(the31st, date('2026-05-30')), false);
    strict_1.default.equal((0, setTimesSchedule_1.isScheduledDay)(the31st, date('2026-05-31')), true);
    const lastAnd31st = schedule({ pattern: 'DAYS_OF_MONTH', daysOfMonth: [31, 0] });
    strict_1.default.equal((0, setTimesSchedule_1.slotsBetween)({ ...lastAnd31st, timesMinutes: [600] }, at(2026, 4, 1), at(2026, 4, 30, 23)).length, 1);
    const leap = schedule({ pattern: 'DAYS_OF_MONTH', daysOfMonth: [0], timesMinutes: [600] });
    strict_1.default.equal(hm((0, setTimesSchedule_1.nextSlotAfter)(leap, at(2028, 2, 1))), '2028-02-29 10:00');
});
(0, node_test_1.default)('every N days counts calendar days across daylight saving', () => {
    const s = schedule({ pattern: 'EVERY_N_DAYS', everyNDays: 3, startDate: '2026-03-07', timesMinutes: [9 * 60] });
    strict_1.default.deepEqual((0, setTimesSchedule_1.slotsBetween)(s, at(2026, 3, 1), at(2026, 3, 16, 23, 59)).map(hm), [
        '2026-03-07 09:00', '2026-03-10 09:00', '2026-03-13 09:00', '2026-03-16 09:00',
    ]);
});
(0, node_test_1.default)('times stay on the wall clock through daylight saving changes', () => {
    const s = schedule({ timesMinutes: [8 * 60] });
    strict_1.default.equal(hm((0, setTimesSchedule_1.nextSlotAfter)(s, at(2026, 3, 7, 12))), '2026-03-08 08:00');
    strict_1.default.equal(hm((0, setTimesSchedule_1.nextSlotAfter)(s, at(2026, 10, 31, 12))), '2026-11-01 08:00');
});
(0, node_test_1.default)('one-off dates end the schedule', () => {
    const s = schedule({ repeats: false, dates: ['2026-12-20', '2026-12-22'], timesMinutes: [15 * 60] });
    strict_1.default.equal(hm((0, setTimesSchedule_1.nextSlotAfter)(s, at(2026, 12, 14))), '2026-12-20 15:00');
    strict_1.default.equal(hm((0, setTimesSchedule_1.nextSlotAfter)(s, at(2026, 12, 20, 16))), '2026-12-22 15:00');
    strict_1.default.equal((0, setTimesSchedule_1.nextSlotAfter)(s, at(2026, 12, 22, 16)), null);
    const done = (0, setTimesSchedule_1.evaluateSetTimes)(s, [at(2026, 12, 20, 15, 5), at(2026, 12, 22, 14)], at(2026, 12, 14), at(2026, 12, 23));
    strict_1.default.equal(done.current, null);
    strict_1.default.equal(done.doneCount, 2);
});
(0, node_test_1.default)('grace period: until the next slot, or a set time', () => {
    const s = schedule({ timesMinutes: [8 * 60, 20 * 60] });
    strict_1.default.equal(hm((0, setTimesSchedule_1.slotDeadline)(s, at(2026, 12, 14, 8))), '2026-12-14 20:00');
    strict_1.default.equal(hm((0, setTimesSchedule_1.slotDeadline)({ ...s, graceMinutes: 30 }, at(2026, 12, 14, 8))), '2026-12-14 08:30');
    // A grace period never reaches past the next slot
    strict_1.default.equal(hm((0, setTimesSchedule_1.slotDeadline)({ ...s, graceMinutes: 240, timesMinutes: [8 * 60, 9 * 60] }, at(2026, 12, 14, 8))), '2026-12-14 09:00');
    // The last slot of a one-off schedule ends with its day
    const once = schedule({ repeats: false, dates: ['2026-12-20'], timesMinutes: [15 * 60] });
    strict_1.default.equal(hm((0, setTimesSchedule_1.slotDeadline)(once, at(2026, 12, 20, 15))), '2026-12-21 00:00');
});
(0, node_test_1.default)('late and early logs complete the current slot; early reaches only one slot ahead', () => {
    const s = schedule({ timesMinutes: [8 * 60, 20 * 60] });
    const anchor = at(2026, 12, 14);
    const late = (0, setTimesSchedule_1.evaluateSetTimes)(s, [at(2026, 12, 14, 9, 15)], anchor, at(2026, 12, 14, 10));
    strict_1.default.equal(late.doneCount, 1);
    strict_1.default.equal(hm(late.current.atMillis), '2026-12-14 20:00');
    strict_1.default.equal(late.current.state, 'upcoming');
    // Logged hours early: completes 8:00, and the next slot is shown
    const early = (0, setTimesSchedule_1.evaluateSetTimes)(s, [at(2026, 12, 14, 6)], anchor, at(2026, 12, 14, 6, 1));
    strict_1.default.equal(early.doneCount, 1);
    strict_1.default.equal(hm(early.current.atMillis), '2026-12-14 20:00');
    // A second early log before 8:00 can't also complete 20:00
    const twice = (0, setTimesSchedule_1.evaluateSetTimes)(s, [at(2026, 12, 14, 6), at(2026, 12, 14, 7)], anchor, at(2026, 12, 14, 7, 1));
    strict_1.default.equal(twice.doneCount, 1);
    strict_1.default.equal(twice.extraLogCount, 1);
    strict_1.default.equal(hm(twice.current.atMillis), '2026-12-14 20:00');
    // After 8:00 has passed, an early log does complete 20:00
    const next = (0, setTimesSchedule_1.evaluateSetTimes)(s, [at(2026, 12, 14, 6), at(2026, 12, 14, 9)], anchor, at(2026, 12, 14, 9, 1));
    strict_1.default.equal(next.doneCount, 2);
    strict_1.default.equal(hm(next.current.atMillis), '2026-12-15 08:00');
});
(0, node_test_1.default)('missed slots are tallied and the routine moves on', () => {
    const s = schedule({ timesMinutes: [8 * 60, 20 * 60], graceMinutes: 60 });
    const anchor = at(2026, 12, 14);
    // 8:00 still due inside its grace period
    const due = (0, setTimesSchedule_1.evaluateSetTimes)(s, [], anchor, at(2026, 12, 14, 8, 30));
    strict_1.default.equal(due.current.state, 'due');
    strict_1.default.equal(due.missedCount, 0);
    // After the grace period: missed, and the current slot is 20:00
    const missed = (0, setTimesSchedule_1.evaluateSetTimes)(s, [], anchor, at(2026, 12, 14, 9, 30));
    strict_1.default.equal(missed.missedCount, 1);
    strict_1.default.equal(hm(missed.current.atMillis), '2026-12-14 20:00');
    // A log after 8:00 was missed completes 20:00 early
    const recovered = (0, setTimesSchedule_1.evaluateSetTimes)(s, [at(2026, 12, 14, 10)], anchor, at(2026, 12, 14, 10, 1));
    strict_1.default.equal(recovered.missedCount, 1);
    strict_1.default.equal(recovered.doneCount, 1);
    strict_1.default.equal(hm(recovered.current.atMillis), '2026-12-15 08:00');
    // Two days with nothing logged: four missed
    const away = (0, setTimesSchedule_1.evaluateSetTimes)(s, [], anchor, at(2026, 12, 16, 7));
    strict_1.default.equal(away.missedCount, 4);
    strict_1.default.equal(hm(away.current.atMillis), '2026-12-16 08:00');
});
(0, node_test_1.default)('resetting the tally starts counting from the reset', () => {
    const s = schedule({ timesMinutes: [8 * 60, 20 * 60], graceMinutes: 60 });
    const afterReset = (0, setTimesSchedule_1.evaluateSetTimes)(s, [], at(2026, 12, 15, 12), at(2026, 12, 16, 7));
    strict_1.default.equal(afterReset.missedCount, 1); // only Dec 15 20:00
});
(0, node_test_1.default)('describes schedules in plain language', () => {
    strict_1.default.equal((0, setTimesSchedule_1.describeSetTimes)(schedule({ pattern: 'DAYS_OF_WEEK', daysOfWeek: 0b0011111 }), false), '8:00 AM, 8:00 PM · Weekdays');
    strict_1.default.equal((0, setTimesSchedule_1.describeSetTimes)(schedule({ pattern: 'DAYS_OF_MONTH', daysOfMonth: [0, 15, 1], timesMinutes: [720] }), true), '12:00 · Monthly on 1st, 15th, last day');
    strict_1.default.equal((0, setTimesSchedule_1.describeSetTimes)(schedule({ pattern: 'EVERY_N_DAYS', everyNDays: 3 }), false), '8:00 AM, 8:00 PM · Every 3 days');
});
// ---------------------------------------------------------------------------------------
// Routines: saving, logging, the tally reset, and backups
function setTimesRoutine(schedule, nowMillis) {
    const db = { ...(0, localDb_1.createInitialDatabaseState)() };
    db.settings = { ...db.settings, hasCompletedOnboarding: true };
    return (0, localDb_1.applySaveRoutine)(db, {
        existingId: null,
        name: 'Medicine',
        notes: '',
        iconKey: 'medication',
        colorArgb: colorCodec_1.TAG_PALETTE[0].colorArgb,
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
        setTimes: schedule.timesMinutes ? { ...(0, setTimesSchedule_1.defaultSetTimesSchedule)(), ...schedule } : (0, setTimesSchedule_1.defaultSetTimesSchedule)(),
    }, nowMillis);
}
(0, node_test_1.default)('a saved routine is due at its next slot, and logging moves it on', () => {
    const created = at(2026, 12, 14, 7);
    const saved = setTimesRoutine({ timesMinutes: [8 * 60, 20 * 60], graceMinutes: 60 }, created);
    let db = (0, localDb_1.refreshSetTimesDue)(saved.state, created);
    strict_1.default.equal(hm(db.routines[0].nextDueAtMillis), '2026-12-14 08:00');
    db = (0, localDb_1.refreshSetTimesDue)((0, localDb_1.applyLogRoutine)(db, saved.savedId, '', at(2026, 12, 14, 8, 5), null, at(2026, 12, 14, 8, 5)).state, at(2026, 12, 14, 8, 5));
    strict_1.default.equal(hm(db.routines[0].nextDueAtMillis), '2026-12-14 20:00');
    // Missing 20:00 moves it on to tomorrow without any change
    db = (0, localDb_1.refreshSetTimesDue)(db, at(2026, 12, 14, 21, 30));
    strict_1.default.equal(hm(db.routines[0].nextDueAtMillis), '2026-12-15 08:00');
    strict_1.default.equal((0, localDb_1.refreshSetTimesDue)(db, at(2026, 12, 14, 21, 31)), db); // nothing changed: same state
});
(0, node_test_1.default)('reset tally and schedule edits restart counting; other edits keep it', () => {
    const created = at(2026, 12, 14, 7);
    const saved = setTimesRoutine({ timesMinutes: [8 * 60, 20 * 60], graceMinutes: 60 }, created);
    const id = saved.savedId;
    const later = at(2026, 12, 16, 7);
    const status = (db) => (0, setTimesSchedule_1.evaluateRoutineSetTimes)(db.routines[0], [], later);
    strict_1.default.equal(status(saved.state).missedCount, 4);
    const reset = (0, localDb_1.applyResetSetTimesTally)(saved.state, id, at(2026, 12, 15, 12));
    strict_1.default.equal(status(reset).missedCount, 1);
    // Renaming doesn't touch the tally
    const input = {
        existingId: id, name: 'Medicine (AM/PM)', notes: '', iconKey: 'medication', colorArgb: colorCodec_1.TAG_PALETTE[0].colorArgb,
        ruleType: 'SET_TIMES', intervalMinutes: 180, loopWindowStartMinutes: 420, loopWindowEndMinutes: 1260,
        dependsOnRoutineId: null, dependencyDelayMinutes: 0, reminderEnabled: true,
        alertQuality: 'STANDARD_NOTIFICATION', reminderOffsetMinutes: 0, customReminderText: '', tagIds: [],
        startTimerImmediately: false,
        setTimes: { ...(0, setTimesSchedule_1.defaultSetTimesSchedule)(), timesMinutes: [20 * 60, 8 * 60], graceMinutes: 60 },
    };
    const renamed = (0, localDb_1.applySaveRoutine)(reset, input, at(2026, 12, 15, 13)).state;
    strict_1.default.equal(status(renamed).missedCount, 1);
    // Changing the times starts again from the edit
    const retimed = (0, localDb_1.applySaveRoutine)(reset, { ...input, setTimes: { ...input.setTimes, timesMinutes: [9 * 60] } }, at(2026, 12, 15, 13)).state;
    strict_1.default.equal(status(retimed).missedCount, 0);
});
(0, node_test_1.default)('schedules survive backups; schema 2 only when needed', () => {
    const saved = setTimesRoutine({ timesMinutes: [8 * 60], pattern: 'DAYS_OF_MONTH', daysOfMonth: [0, 15] }, at(2026, 12, 14));
    const snapshot = (0, syncSnapshotStore_1.exportSnapshot)(saved.state, true, at(2026, 12, 14, 1));
    strict_1.default.equal(snapshot.schemaVersion, 2);
    const decoded = (0, backupJsonCodec_1.decodeBackupJson)((0, backupJsonCodec_1.encodeBackupJson)(snapshot, true));
    strict_1.default.equal(decoded.routines[0].ruleType, 'SET_TIMES');
    strict_1.default.deepEqual(decoded.routines[0].setTimes?.daysOfMonth, [0, 15]);
    // A routine with a broken schedule comes back as On-Demand instead of failing
    const broken = JSON.parse((0, backupJsonCodec_1.encodeBackupJson)(snapshot, true));
    broken.routines[0].setTimes = { timesMinutes: [] };
    const fallback = (0, backupJsonCodec_1.decodeBackupJson)(JSON.stringify(broken));
    strict_1.default.equal(fallback.routines[0].ruleType, 'MANUAL_ONLY');
    strict_1.default.equal(fallback.routines[0].setTimes, null);
    const empty = (0, syncSnapshotStore_1.exportSnapshot)((0, localDb_1.createInitialDatabaseState)(), true, 0);
    strict_1.default.equal(empty.schemaVersion, 1);
});
(0, node_test_1.default)('sanitizeSetTimes drops values out of range', () => {
    const s = (0, setTimesSchedule_1.sanitizeSetTimes)({
        timesMinutes: [600, 600, -5, 1440, 480, 1.5],
        pattern: 'HOURLY',
        daysOfWeek: 999,
        daysOfMonth: [31, 32, 0],
        everyNDays: 1,
        startDate: '14/12/2026',
        dates: ['2026-12-20', 'soon', '2026-12-20'],
        graceMinutes: 45,
    });
    strict_1.default.deepEqual(s.timesMinutes, [480, 600]);
    strict_1.default.equal(s.pattern, 'DAILY');
    strict_1.default.equal(s.daysOfWeek, 127);
    strict_1.default.deepEqual(s.daysOfMonth, [0, 31]);
    strict_1.default.equal(s.everyNDays, 2);
    strict_1.default.equal(s.startDate, null);
    strict_1.default.deepEqual(s.dates, ['2026-12-20']);
    strict_1.default.equal(s.graceMinutes, 0);
    strict_1.default.equal((0, setTimesSchedule_1.sanitizeSetTimes)({ timesMinutes: [] }), null);
    strict_1.default.equal((0, setTimesSchedule_1.sanitizeSetTimes)('daily'), null);
});
(0, node_test_1.default)('schedules survive CalDAV', () => {
    const saved = setTimesRoutine({ timesMinutes: [8 * 60, 13 * 60], pattern: 'DAYS_OF_WEEK', daysOfWeek: 0b0010101 }, at(2026, 12, 14));
    const [todo] = (0, calDavSyncAdapter_1.parseVTodos)((0, calDavSyncAdapter_1.encodeVTodo)(saved.state.routines[0], [], 'Personal', at(2026, 12, 14)));
    strict_1.default.equal(todo.ruleType, 'SET_TIMES');
    strict_1.default.deepEqual(todo.setTimes?.timesMinutes, [480, 780]);
    strict_1.default.equal(todo.setTimes?.daysOfWeek, 0b0010101);
});
