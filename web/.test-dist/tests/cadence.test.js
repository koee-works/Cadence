"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
const strict_1 = __importDefault(require("node:assert/strict"));
const node_test_1 = __importDefault(require("node:test"));
const scheduleEngine_1 = require("../src/engine/scheduleEngine");
const focusPacks_1 = require("../src/models/focusPacks");
const localDb_1 = require("../src/storage/localDb");
const backupJsonCodec_1 = require("../src/sync/backupJsonCodec");
const calDavSyncAdapter_1 = require("../src/sync/calDavSyncAdapter");
const syncSnapshotStore_1 = require("../src/sync/syncSnapshotStore");
const colorCodec_1 = require("../src/utils/colorCodec");
(0, node_test_1.default)('colorCodec round-trips Compose 64-bit ARGB color longs and CSS hex swatches', () => {
    for (const swatch of colorCodec_1.TAG_PALETTE) {
        const encoded = (0, colorCodec_1.cssHexToComposeColorLong)(swatch.hex);
        strict_1.default.equal(encoded, swatch.colorArgb);
        strict_1.default.equal((0, colorCodec_1.argbToCssHex)(encoded), swatch.hex);
        strict_1.default.equal(((0, colorCodec_1.argbLongTo32Bit)(encoded) >>> 24) & 0xff, 0xff);
    }
    strict_1.default.equal((0, colorCodec_1.argbWithAlpha)(colorCodec_1.TAG_PALETTE[0].colorArgb, 0.5), 'rgba(43, 91, 78, 0.5)');
});
(0, node_test_1.default)('scheduleEngine handles AFTER_COMPLETION, DAILY_LOOP, AFTER_DEPENDENCY, urgency & quiet hours', () => {
    const base = new Date(2026, 4, 10, 10, 0, 0, 0).getTime();
    const nextAfter = (0, scheduleEngine_1.computeNextDueAfterLog)({
        isActive: true,
        ruleType: 'AFTER_COMPLETION',
        intervalMinutes: 180,
        loopWindowStartMinutes: 420,
        loopWindowEndMinutes: 1260,
    }, base);
    strict_1.default.equal(nextAfter, base + 180 * 60_000);
    const nextDaily = (0, scheduleEngine_1.computeNextDueAfterLog)({
        isActive: true,
        ruleType: 'DAILY_LOOP',
        intervalMinutes: 120,
        loopWindowStartMinutes: 8 * 60,
        loopWindowEndMinutes: 20 * 60,
    }, base);
    const expectedNoon = new Date(2026, 4, 10, 12, 0, 0, 0).getTime();
    strict_1.default.equal(nextDaily, expectedNoon);
    const depDue = (0, scheduleEngine_1.computeDependencyTriggeredDue)({
        isActive: true,
        ruleType: 'AFTER_DEPENDENCY',
        dependencyDelayMinutes: 15,
    }, base);
    strict_1.default.equal(depDue, base + 15 * 60_000);
    strict_1.default.equal((0, scheduleEngine_1.evaluateUrgency)({
        isActive: true,
        ruleType: 'AFTER_COMPLETION',
        nextDueAtMillis: base + 10 * 60_000,
        snoozedUntilMillis: null,
    }, base), 'DUE_SOON');
    strict_1.default.equal((0, scheduleEngine_1.evaluateUrgency)({
        isActive: true,
        ruleType: 'AFTER_COMPLETION',
        nextDueAtMillis: base - 60_000,
        snoozedUntilMillis: null,
    }, base), 'OVERDUE');
    // Overnight quiet window 22:00 -> 07:00
    const lateNight = new Date(2026, 4, 10, 23, 30, 0, 0).getTime();
    const deferred = (0, scheduleEngine_1.deferOutOfQuietHours)(lateNight, 22 * 60, 7 * 60);
    const expectedMorning = new Date(2026, 4, 11, 7, 0, 0, 0).getTime();
    strict_1.default.equal(deferred, expectedMorning);
});
(0, node_test_1.default)('localDb chains dependent routines, cascades log edits, and records tombstones on delete', () => {
    const t0 = new Date(2026, 4, 10, 9, 0, 0, 0).getTime();
    let db = (0, localDb_1.createInitialDatabaseState)();
    const personal = (0, focusPacks_1.makeDefaultPersonalProfile)(1, t0);
    db = {
        ...db,
        nextId: 2,
        profiles: [personal],
        settings: { ...db.settings, activeProfileId: personal.id, hasCompletedOnboarding: true },
    };
    const parentSave = (0, localDb_1.applySaveRoutine)(db, {
        existingId: null,
        name: 'Diaper Change',
        notes: '',
        iconKey: 'child_care',
        colorArgb: colorCodec_1.TAG_PALETTE[0].colorArgb,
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
    }, t0);
    db = parentSave.state;
    const childSave = (0, localDb_1.applySaveRoutine)(db, {
        existingId: null,
        name: 'Gentle Wipe',
        notes: '',
        iconKey: 'water_drop',
        colorArgb: colorCodec_1.TAG_PALETTE[4].colorArgb,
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
    }, t0);
    db = childSave.state;
    const loggedAt = t0 + 5 * 60_000;
    const logged = (0, localDb_1.applyLogRoutine)(db, parentSave.savedId, 'Wet', loggedAt, { uid: 'u1', displayName: 'Alex' }, loggedAt);
    db = logged.state;
    strict_1.default.deepEqual(logged.triggeredNames, ['Gentle Wipe']);
    const childRoutine = db.routines.find((r) => r.id === childSave.savedId);
    strict_1.default.equal(childRoutine.nextDueAtMillis, loggedAt + 10 * 60_000);
    strict_1.default.equal(db.eventLogs[0].loggedByName, 'Alex');
    const editedLoggedAt = loggedAt + 20 * 60_000;
    const updated = (0, localDb_1.applyUpdateLogEntry)(db, db.eventLogs[0].id, editedLoggedAt, 'Updated note', editedLoggedAt);
    db = updated.state;
    strict_1.default.equal(db.routines.find((r) => r.id === parentSave.savedId)?.nextDueAtMillis, editedLoggedAt + 150 * 60_000);
    strict_1.default.equal(db.routines.find((r) => r.id === childSave.savedId)?.nextDueAtMillis, editedLoggedAt + 10 * 60_000);
    const deleted = (0, localDb_1.applyDeleteRoutine)(db, parentSave.savedId, editedLoggedAt + 1000);
    strict_1.default.equal(deleted.routines.some((r) => r.id === parentSave.savedId), false);
    strict_1.default.equal(deleted.tombstones.some((t) => t.entityType === 'ROUTINE'), true);
});
(0, node_test_1.default)('backupJsonCodec & syncSnapshotStore maintain Android v1 parity, Latest-Edit-Wins merge, and replace', () => {
    const t0 = 1_700_000_000_000;
    let dbA = (0, localDb_1.createInitialDatabaseState)();
    const profile = (0, focusPacks_1.makeDefaultPersonalProfile)(1, t0);
    dbA = {
        ...dbA,
        nextId: 2,
        profiles: [profile],
        settings: { ...dbA.settings, activeProfileId: profile.id, hasCompletedOnboarding: true },
    };
    const saved = (0, localDb_1.applySaveRoutine)(dbA, {
        existingId: null,
        name: 'Feeding',
        notes: 'Warm bottle, 4 oz',
        iconKey: 'restaurant',
        colorArgb: colorCodec_1.TAG_PALETTE[1].colorArgb,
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
    }, t0);
    dbA = saved.state;
    const snapshotA = (0, syncSnapshotStore_1.exportSnapshot)(dbA, true, t0 + 1000);
    const rawJson = (0, backupJsonCodec_1.encodeBackupJson)(snapshotA, true);
    const decoded = (0, backupJsonCodec_1.decodeBackupJson)(rawJson);
    strict_1.default.equal(decoded.schemaVersion, 1);
    strict_1.default.equal(decoded.routines.length, 1);
    strict_1.default.equal(decoded.routines[0].colorArgb, colorCodec_1.TAG_PALETTE[1].colorArgb);
    // Simulate newer remote edit + tombstone
    const dbRemote = (0, localDb_1.createInitialDatabaseState)();
    const replaced = (0, syncSnapshotStore_1.replaceWithSnapshot)(dbRemote, {
        ...decoded,
        routines: decoded.routines.map((r) => ({
            ...r,
            name: 'Feeding (Edited Remotely)',
            updatedAtMillis: t0 + 50_000,
        })),
    }, t0 + 50_000);
    const mergedIntoA = (0, syncSnapshotStore_1.mergeSnapshot)(dbA, (0, syncSnapshotStore_1.exportSnapshot)(replaced.state, false, t0 + 50_000), false);
    strict_1.default.equal(mergedIntoA.stats.updatedCount, 1);
    strict_1.default.equal(mergedIntoA.state.routines[0].name, 'Feeding (Edited Remotely)');
});
(0, node_test_1.default)('calDavSyncAdapter VTODO encode & parse round-trips escaped text and Cadence headers', () => {
    const t0 = 1_700_000_000_000;
    const routine = {
        id: 1,
        profileId: 1,
        name: 'Feed, Burp; Nap',
        notes: 'Line 1\nLine 2',
        iconKey: 'restaurant',
        colorArgb: colorCodec_1.TAG_PALETTE[1].colorArgb,
        ruleType: 'AFTER_COMPLETION',
        intervalMinutes: 180,
        loopWindowStartMinutes: 420,
        loopWindowEndMinutes: 1260,
        dependsOnRoutineId: null,
        dependencyDelayMinutes: 0,
        reminderEnabled: true,
        alertQuality: 'ALARM',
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
        colorArgb: colorCodec_1.TAG_PALETTE[0].colorArgb,
        iconKey: 'child_care',
        syncUuid: 'tag-uuid-1',
        updatedAtMillis: t0,
    };
    const ics = (0, calDavSyncAdapter_1.encodeVTodo)(routine, [tag], 'Baby Leo', t0);
    const parsed = (0, calDavSyncAdapter_1.parseVTodos)(ics, '/calendars/user/tasks/routine-uuid-123.ics');
    strict_1.default.equal(parsed.length, 1);
    strict_1.default.equal(parsed[0].syncUuid, 'routine-uuid-123');
    strict_1.default.equal(parsed[0].summary, 'Feed, Burp; Nap');
    strict_1.default.equal(parsed[0].description, 'Line 1\nLine 2');
    strict_1.default.equal(parsed[0].profileName, 'Baby Leo');
    strict_1.default.equal(parsed[0].ruleType, 'AFTER_COMPLETION');
    strict_1.default.equal(parsed[0].intervalMinutes, 180);
    strict_1.default.equal(parsed[0].colorArgb, colorCodec_1.TAG_PALETTE[1].colorArgb);
    strict_1.default.equal(parsed[0].alertQuality, 'ALARM');
    strict_1.default.deepEqual(parsed[0].categories, ['Baby Care']);
});
