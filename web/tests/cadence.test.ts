import assert from 'node:assert/strict';
import test from 'node:test';
import {
  computeDependencyTriggeredDue,
  computeNextDueAfterLog,
  computeReminderTriggerMillis,
  deferOutOfQuietHours,
  evaluateUrgency,
} from '../src/engine/scheduleEngine';
import { makeDefaultPersonalProfile } from '../src/models/focusPacks';
import { defaultSetTimesSchedule } from '../src/engine/setTimesSchedule';
import {
  applyDeleteRoutine,
  applyLogRoutine,
  applySaveRoutine,
  applySuggestion,
  applyUpdateLogEntry,
  createInitialDatabaseState,
} from '../src/storage/localDb';
import { decodeBackupJson, encodeBackupJson } from '../src/sync/backupJsonCodec';
import { encodeVTodo, parseVTodos } from '../src/sync/calDavSyncAdapter';
import {
  exportSnapshot,
  mergeSnapshot,
  replaceWithSnapshot,
} from '../src/sync/syncSnapshotStore';
import {
  TAG_PALETTE,
  argbLongTo32Bit,
  argbToCssHex,
  argbWithAlpha,
  cssHexToComposeColorLong,
} from '../src/utils/colorCodec';

test('colorCodec round-trips Compose 64-bit ARGB color longs and CSS hex swatches', () => {
  for (const swatch of TAG_PALETTE) {
    const encoded = cssHexToComposeColorLong(swatch.hex);
    assert.equal(encoded, swatch.colorArgb);
    assert.equal(argbToCssHex(encoded), swatch.hex);
    assert.equal((argbLongTo32Bit(encoded) >>> 24) & 0xff, 0xff);
  }
  assert.equal(argbWithAlpha(TAG_PALETTE[0].colorArgb, 0.5), 'rgba(43, 91, 78, 0.5)');
});

test('scheduleEngine handles AFTER_COMPLETION, DAILY_LOOP, AFTER_DEPENDENCY, urgency & quiet hours', () => {
  const base = new Date(2026, 4, 10, 10, 0, 0, 0).getTime();

  const nextAfter = computeNextDueAfterLog(
    {
      isActive: true,
      ruleType: 'AFTER_COMPLETION',
      intervalMinutes: 180,
      loopWindowStartMinutes: 420,
      loopWindowEndMinutes: 1260,
    },
    base,
  );
  assert.equal(nextAfter, base + 180 * 60_000);

  const nextDaily = computeNextDueAfterLog(
    {
      isActive: true,
      ruleType: 'DAILY_LOOP',
      intervalMinutes: 120,
      loopWindowStartMinutes: 8 * 60,
      loopWindowEndMinutes: 20 * 60,
    },
    base,
  );
  const expectedNoon = new Date(2026, 4, 10, 12, 0, 0, 0).getTime();
  assert.equal(nextDaily, expectedNoon);

  const depDue = computeDependencyTriggeredDue(
    {
      isActive: true,
      ruleType: 'AFTER_DEPENDENCY',
      dependencyDelayMinutes: 15,
    },
    base,
  );
  assert.equal(depDue, base + 15 * 60_000);

  assert.equal(
    evaluateUrgency(
      {
        isActive: true,
        ruleType: 'AFTER_COMPLETION',
        nextDueAtMillis: base + 10 * 60_000,
        snoozedUntilMillis: null,
      },
      base,
    ),
    'DUE_SOON',
  );
  assert.equal(
    evaluateUrgency(
      {
        isActive: true,
        ruleType: 'AFTER_COMPLETION',
        nextDueAtMillis: base - 60_000,
        snoozedUntilMillis: null,
      },
      base,
    ),
    'OVERDUE',
  );

  // Overnight quiet window 22:00 -> 07:00
  const lateNight = new Date(2026, 4, 10, 23, 30, 0, 0).getTime();
  const deferred = deferOutOfQuietHours(lateNight, 22 * 60, 7 * 60);
  const expectedMorning = new Date(2026, 4, 11, 7, 0, 0, 0).getTime();
  assert.equal(deferred, expectedMorning);
});

test('localDb chains dependent routines, cascades log edits, and records tombstones on delete', () => {
  const t0 = new Date(2026, 4, 10, 9, 0, 0, 0).getTime();
  let db = createInitialDatabaseState();
  const personal = makeDefaultPersonalProfile(1, t0);
  db = {
    ...db,
    nextId: 2,
    profiles: [personal],
    settings: { ...db.settings, activeProfileId: personal.id, hasCompletedOnboarding: true },
  };

  const parentSave = applySaveRoutine(
    db,
    {
      existingId: null,
      name: 'Diaper Change',
      notes: '',
      iconKey: 'child_care',
      colorArgb: TAG_PALETTE[0].colorArgb,
      ruleType: 'AFTER_COMPLETION',
      intervalMinutes: 150,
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
    },
    t0,
  );
  db = parentSave.state;

  const childSave = applySaveRoutine(
    db,
    {
      existingId: null,
      name: 'Gentle Wipe',
      notes: '',
      iconKey: 'water_drop',
      colorArgb: TAG_PALETTE[4].colorArgb,
      ruleType: 'AFTER_DEPENDENCY',
      intervalMinutes: 30,
      loopWindowStartMinutes: 420,
      loopWindowEndMinutes: 1260,
      dependsOnRoutineId: parentSave.savedId,
      dependencyDelayMinutes: 10,
      reminderEnabled: true,
      alertQuality: 'STANDARD_NOTIFICATION',
      reminderOffsetMinutes: 0,
      customReminderText: '',
      tagIds: [],
      startTimerImmediately: false,
    },
    t0,
  );
  db = childSave.state;

  const loggedAt = t0 + 5 * 60_000;
  const logged = applyLogRoutine(
    db,
    parentSave.savedId,
    'Wet',
    loggedAt,
    { uid: 'u1', displayName: 'Alex' },
    loggedAt,
  );
  db = logged.state;
  assert.deepEqual(logged.triggeredNames, ['Gentle Wipe']);

  const childRoutine = db.routines.find((r) => r.id === childSave.savedId)!;
  assert.equal(childRoutine.nextDueAtMillis, loggedAt + 10 * 60_000);
  assert.equal(db.eventLogs[0].loggedByName, 'Alex');

  const editedLoggedAt = loggedAt + 20 * 60_000;
  const updated = applyUpdateLogEntry(db, db.eventLogs[0].id, editedLoggedAt, 'Updated note', editedLoggedAt);
  db = updated.state;
  assert.equal(
    db.routines.find((r) => r.id === parentSave.savedId)?.nextDueAtMillis,
    editedLoggedAt + 150 * 60_000,
  );
  assert.equal(
    db.routines.find((r) => r.id === childSave.savedId)?.nextDueAtMillis,
    editedLoggedAt + 10 * 60_000,
  );

  const deleted = applyDeleteRoutine(db, parentSave.savedId, editedLoggedAt + 1000);
  assert.equal(deleted.routines.some((r) => r.id === parentSave.savedId), false);
  assert.equal(deleted.tombstones.some((t) => t.entityType === 'ROUTINE'), true);
});

test('backupJsonCodec & syncSnapshotStore maintain Android v1 parity, Latest-Edit-Wins merge, and replace', () => {
  const t0 = 1_700_000_000_000;
  let dbA = createInitialDatabaseState();
  const profile = makeDefaultPersonalProfile(1, t0);
  dbA = {
    ...dbA,
    nextId: 2,
    profiles: [profile],
    settings: { ...dbA.settings, activeProfileId: profile.id, hasCompletedOnboarding: true },
  };
  const saved = applySaveRoutine(
    dbA,
    {
      existingId: null,
      name: 'Feeding',
      notes: 'Warm bottle, 4 oz',
      iconKey: 'restaurant',
      colorArgb: TAG_PALETTE[1].colorArgb,
      ruleType: 'AFTER_COMPLETION',
      intervalMinutes: 180,
      loopWindowStartMinutes: 420,
      loopWindowEndMinutes: 1260,
      dependsOnRoutineId: null,
      dependencyDelayMinutes: 0,
      reminderEnabled: true,
      alertQuality: 'ALARM',
      reminderOffsetMinutes: 10,
      customReminderText: 'Time to feed',
      tagIds: [],
      startTimerImmediately: true,
    },
    t0,
  );
  dbA = saved.state;

  const snapshotA = exportSnapshot(dbA, true, t0 + 1000);
  const rawJson = encodeBackupJson(snapshotA, true);
  const decoded = decodeBackupJson(rawJson);

  assert.equal(decoded.schemaVersion, 1);
  assert.equal(decoded.routines.length, 1);
  assert.equal(decoded.routines[0].colorArgb, TAG_PALETTE[1].colorArgb);

  // Simulate newer remote edit + tombstone
  const dbRemote = createInitialDatabaseState();
  const replaced = replaceWithSnapshot(dbRemote, {
    ...decoded,
    routines: decoded.routines.map((r) => ({
      ...r,
      name: 'Feeding (Edited Remotely)',
      updatedAtMillis: t0 + 50_000,
    })),
  }, t0 + 50_000);

  const mergedIntoA = mergeSnapshot(
    dbA,
    exportSnapshot(replaced.state, false, t0 + 50_000),
    false,
  );
  assert.equal(mergedIntoA.stats.updatedCount, 1);
  assert.equal(mergedIntoA.state.routines[0].name, 'Feeding (Edited Remotely)');
});

test('calDavSyncAdapter VTODO encode & parse round-trips escaped text and Cadence headers', () => {
  const t0 = 1_700_000_000_000;
  const routine = {
    id: 1,
    profileId: 1,
    name: 'Feed, Burp; Nap',
    notes: 'Line 1\nLine 2',
    iconKey: 'restaurant',
    colorArgb: TAG_PALETTE[1].colorArgb,
    ruleType: 'AFTER_COMPLETION' as const,
    intervalMinutes: 180,
    loopWindowStartMinutes: 420,
    loopWindowEndMinutes: 1260,
    dependsOnRoutineId: null,
    dependencyDelayMinutes: 0,
    reminderEnabled: true,
    alertQuality: 'ALARM' as const,
    reminderOffsetMinutes: 10,
    customReminderText: '',
    isActive: true,
    nextDueAtMillis: t0 + 180 * 60_000,
    lastLoggedAtMillis: t0,
    snoozedUntilMillis: null,
    createdAtMillis: t0,
    syncUuid: 'routine-uuid-123',
    updatedAtMillis: t0,
  };
  const tag = {
    id: 2,
    profileId: 1,
    name: 'Baby Care',
    colorArgb: TAG_PALETTE[0].colorArgb,
    iconKey: 'child_care',
    syncUuid: 'tag-uuid-1',
    updatedAtMillis: t0,
  };

  const ics = encodeVTodo(routine, [tag], 'Baby Leo', t0);
  const parsed = parseVTodos(ics, '/calendars/user/tasks/routine-uuid-123.ics');
  assert.equal(parsed.length, 1);
  assert.equal(parsed[0].syncUuid, 'routine-uuid-123');
  assert.equal(parsed[0].summary, 'Feed, Burp; Nap');
  assert.equal(parsed[0].description, 'Line 1\nLine 2');
  assert.equal(parsed[0].profileName, 'Baby Leo');
  assert.equal(parsed[0].ruleType, 'AFTER_COMPLETION');
  assert.equal(parsed[0].intervalMinutes, 180);
  assert.equal(parsed[0].colorArgb, TAG_PALETTE[1].colorArgb);
  assert.equal(parsed[0].alertQuality, 'ALARM');
  assert.deepEqual(parsed[0].categories, ['Baby Care']);
});

test('applying an At Set Times suggestion restarts the tally but not the suggestion wait', () => {
  let db = createInitialDatabaseState();
  const t0 = Date.UTC(2026, 11, 1, 12);
  db = applySaveRoutine(
    db,
    {
      existingId: null,
      name: 'Meds',
      notes: '',
      iconKey: 'medication',
      colorArgb: TAG_PALETTE[0].colorArgb,
      ruleType: 'SET_TIMES',
      intervalMinutes: 60,
      loopWindowStartMinutes: 0,
      loopWindowEndMinutes: 1439,
      dependsOnRoutineId: null,
      dependencyDelayMinutes: 0,
      reminderEnabled: true,
      alertQuality: 'STANDARD_NOTIFICATION',
      reminderOffsetMinutes: 0,
      customReminderText: '',
      tagIds: [],
      startTimerImmediately: false,
      setTimes: { ...defaultSetTimesSchedule(), timesMinutes: [8 * 60, 20 * 60] },
    },
    t0,
  ).state;
  const before = db.routines[db.routines.length - 1];
  const now = t0 + 20 * 86_400_000;
  const after = applySuggestion(
    db,
    before.id,
    { key: `${before.syncUuid}:480`, kind: 'SET_TIME', fromMinutes: 480, toMinutes: 460, matched: 12, around: 10, spanDays: 15 },
    now,
  ).routines.find((r) => r.id === before.id)!;
  assert.deepEqual(after.setTimes!.timesMinutes, [460, 1200]);
  assert.equal(after.setTimes!.tallyResetAtMillis, now);
  assert.equal(after.setTimes!.editedAtMillis, before.setTimes!.editedAtMillis);
});

// ---------------------------------------------------------------------------------------
// Reminder timing (mirrors ReminderTimingTest.kt)

test('reminders: own lead as-is, snooze at its end, quiet hours spare alarms and snoozes', () => {
  const at = (h: number, m = 0) => new Date(2026, 11, 14, h, m).getTime();
  const base = {
    dueAtMillis: at(14, 0),
    offsetMinutes: 0,
    snoozed: false,
    alertQuality: 'STANDARD_NOTIFICATION' as const,
    quietHoursEnabled: false,
    quietStartMinutes: 22 * 60,
    quietEndMinutes: 7 * 60,
  };
  // "At due" really is at due, whatever the Settings default.
  assert.equal(computeReminderTriggerMillis(base), at(14, 0));
  assert.equal(computeReminderTriggerMillis({ ...base, offsetMinutes: 10 }), at(13, 50));
  // A snooze rings when it ends, not lead minutes before.
  assert.equal(computeReminderTriggerMillis({ ...base, offsetMinutes: 10, snoozed: true }), at(14, 0));
  // Quiet hours 22:00–07:00: a standard reminder at 23:30 waits until 07:00 …
  const night = { ...base, dueAtMillis: at(23, 30), quietHoursEnabled: true };
  assert.equal(computeReminderTriggerMillis(night), new Date(2026, 11, 15, 7, 0).getTime());
  assert.equal(computeReminderTriggerMillis({ ...night, alertQuality: 'SILENT_NOTIFICATION' }), new Date(2026, 11, 15, 7, 0).getTime());
  // … an alarm, or a snooze, rings on time.
  assert.equal(computeReminderTriggerMillis({ ...night, alertQuality: 'ALARM' }), at(23, 30));
  assert.equal(computeReminderTriggerMillis({ ...night, snoozed: true }), at(23, 30));
});
