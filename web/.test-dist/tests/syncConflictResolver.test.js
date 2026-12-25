"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
const strict_1 = __importDefault(require("node:assert/strict"));
const node_test_1 = __importDefault(require("node:test"));
const backupJsonCodec_1 = require("../src/sync/backupJsonCodec");
const syncConflictResolver_1 = require("../src/sync/syncConflictResolver");
// These cases are mirrored in SyncConflictResolverTest.kt (Android). Keep them in step.
const CANONICAL = 'cadence-sync.json';
const isCanonical = (n) => n === CANONICAL;
function routine(syncUuid, name, updatedAtMillis) {
    return {
        syncUuid,
        profileSyncUuid: 'profile-1',
        name,
        notes: '',
        iconKey: 'schedule',
        colorArgb: -11042731,
        ruleType: 'AFTER_COMPLETION',
        intervalMinutes: 180,
        loopWindowStartMinutes: 420,
        loopWindowEndMinutes: 1260,
        dependsOnSyncUuid: null,
        dependencyDelayMinutes: 0,
        reminderEnabled: true,
        alertQuality: 'STANDARD_NOTIFICATION',
        reminderOffsetMinutes: 0,
        customReminderText: '',
        isActive: true,
        nextDueAtMillis: null,
        lastLoggedAtMillis: null,
        snoozedUntilMillis: null,
        tagSyncUuids: [],
        createdAtMillis: 1000,
        updatedAtMillis,
    };
}
function tombstone(syncUuid, deletedAtMillis) {
    return { syncUuid, entityType: 'ROUTINE', deletedAtMillis };
}
function settings(defaultSnoozeMinutes) {
    return {
        themePreference: 'SYSTEM',
        useDynamicColor: true,
        notificationsEnabled: true,
        defaultLeadMinutes: 0,
        defaultSnoozeMinutes,
        quietHoursEnabled: false,
        quietStartMinutes: 1320,
        quietEndMinutes: 420,
        use24HourFormat: false,
        showSecondsInTimers: false,
        activeProfileSyncUuid: null,
    };
}
function snapshot(deviceId, exportedAtMillis, parts = {}) {
    return {
        schemaVersion: 1,
        exportedAtMillis,
        deviceId,
        settings: null,
        profiles: [],
        tags: [],
        routines: [],
        eventLogs: [],
        tombstones: [],
        ...parts,
    };
}
const file = (name, s) => ({ name, content: (0, backupJsonCodec_1.encodeBackupJson)(s, false) });
const names = (s) => s.routines.map((r) => `${r.syncUuid}:${r.name}`);
(0, node_test_1.default)('recognises conflicted copies from common sync clients', () => {
    const copies = [
        'cadence-sync (conflicted copy).json', // Dropbox
        "cadence-sync (Alex's conflicted copy 2026-12-13).json", // Dropbox
        "cadence-sync (Alex's conflicted copy 2026-12-13 (1)).json", // Dropbox, repeated
        'cadence-sync (conflicted copy 2026-12-13 090512).json', // Nextcloud
        'cadence-sync (SFConflict alex@example.com 2026-12-13-09-05-12).json', // Seafile
        'cadence-sync.sync-conflict-20261213-090512-ABCDEF7.json', // Syncthing
        'cadence-sync (1).json', // Google Drive
        'cadence-sync 2.json', // iCloud Drive
        'cadence-sync-DESKTOP-AB12CD.json', // OneDrive
        'cadence-sync (conflicted copy) (1).json', // nested
    ];
    for (const name of copies) {
        strict_1.default.equal((0, syncConflictResolver_1.conflictBaseName)(name, isCanonical), CANONICAL, name);
    }
});
(0, node_test_1.default)('does not treat other files as conflicted copies', () => {
    const others = [
        CANONICAL,
        'other.json',
        'cadence-sync.json.tmp',
        'cadence-syncx.json',
        'cadence-sync (1).txt',
        'notes (conflicted copy).json',
    ];
    for (const name of others) {
        strict_1.default.equal((0, syncConflictResolver_1.conflictBaseName)(name, isCanonical), null, name);
    }
});
(0, node_test_1.default)('groups per-device files with their copies', () => {
    const a = 'device-3f2a1b4c-0000-4000-8000-000000000001.json';
    const b = 'device-3f2a1b4c-0000-4000-8000-000000000002.json';
    const isDeviceFile = (n) => /^device-[0-9a-f-]{36}\.json$/.test(n);
    const groups = (0, syncConflictResolver_1.groupSyncFiles)([
        a,
        'device-3f2a1b4c-0000-4000-8000-000000000001 (conflicted copy).json',
        b,
        'device-3f2a1b4c-0000-4000-8000-000000000003 2.json', // original renamed away
        'README.md',
    ], isDeviceFile);
    strict_1.default.deepEqual(groups, [
        {
            canonicalName: a,
            canonicalPresent: true,
            conflicts: ['device-3f2a1b4c-0000-4000-8000-000000000001 (conflicted copy).json'],
        },
        { canonicalName: b, canonicalPresent: true, conflicts: [] },
        {
            canonicalName: 'device-3f2a1b4c-0000-4000-8000-000000000003.json',
            canonicalPresent: false,
            conflicts: ['device-3f2a1b4c-0000-4000-8000-000000000003 2.json'],
        },
    ]);
});
(0, node_test_1.default)('newest edit wins and the result does not depend on input order', () => {
    const s1 = snapshot('phone', 100, { routines: [routine('r1', 'Old', 10), routine('r2', 'Only on phone', 10)] });
    const s2 = snapshot('laptop', 200, { routines: [routine('r1', 'New', 20)] });
    const s3 = snapshot('tablet', 150, { routines: [routine('r3', 'Only on tablet', 5)] });
    const expected = ['r1:New', 'r2:Only on phone', 'r3:Only on tablet'];
    for (const order of [[s1, s2, s3], [s3, s2, s1], [s2, s1, s3]]) {
        const merged = (0, syncConflictResolver_1.mergeSnapshots)(order, 'resolver');
        strict_1.default.deepEqual(names(merged), expected);
        strict_1.default.equal(merged.deviceId, 'resolver');
        strict_1.default.equal(merged.exportedAtMillis, 200);
    }
});
(0, node_test_1.default)('tombstones delete older edits but not newer ones', () => {
    const merged = (0, syncConflictResolver_1.mergeSnapshots)([
        snapshot('a', 100, { routines: [routine('gone', 'Deleted', 10), routine('kept', 'Edited after delete', 30)] }),
        snapshot('b', 100, { tombstones: [tombstone('gone', 10), tombstone('kept', 20)] }),
    ], 'resolver');
    strict_1.default.deepEqual(names(merged), ['kept:Edited after delete']);
    strict_1.default.deepEqual(merged.tombstones.map((t) => t.syncUuid), ['gone', 'kept']);
});
(0, node_test_1.default)('ties go to the later export, then the larger device id', () => {
    const laterExport = (0, syncConflictResolver_1.mergeSnapshots)([
        snapshot('zzz', 100, { routines: [routine('r1', 'Earlier export', 50)] }),
        snapshot('aaa', 200, { routines: [routine('r1', 'Later export', 50)] }),
    ], 'x');
    strict_1.default.deepEqual(names(laterExport), ['r1:Later export']);
    const largerDevice = (0, syncConflictResolver_1.mergeSnapshots)([
        snapshot('bbb', 100, { routines: [routine('r1', 'From bbb', 50)] }),
        snapshot('aaa', 100, { routines: [routine('r1', 'From aaa', 50)] }),
    ], 'x');
    strict_1.default.deepEqual(names(largerDevice), ['r1:From bbb']);
});
(0, node_test_1.default)('settings come from the latest snapshot that has them', () => {
    const merged = (0, syncConflictResolver_1.mergeSnapshots)([
        snapshot('a', 100, { settings: settings(5) }),
        snapshot('b', 300, { settings: null }),
        snapshot('c', 200, { settings: settings(15) }),
    ], 'x');
    strict_1.default.equal(merged.settings?.defaultSnoozeMinutes, 15);
});
(0, node_test_1.default)('resolves a file and its copies, skipping ones that are still syncing', () => {
    const resolution = (0, syncConflictResolver_1.resolveSyncConflicts)([
        file(CANONICAL, snapshot('phone', 100, { routines: [routine('r1', 'Phone', 10)] })),
        file('cadence-sync (conflicted copy).json', snapshot('laptop', 200, { routines: [routine('r2', 'Laptop', 20)] })),
        { name: 'cadence-sync 2.json', content: '' },
        { name: 'cadence-sync (1).json', content: '{"schemaVersion": 1, "profiles": [' },
        file('unrelated.json', snapshot('other', 300, { routines: [routine('r9', 'Ignored', 99)] })),
    ], CANONICAL, 'resolver');
    strict_1.default.equal(resolution.hadConflicts, true);
    strict_1.default.deepEqual(names(resolution.merged), ['r1:Phone', 'r2:Laptop']);
    strict_1.default.deepEqual(resolution.absorbed, ['cadence-sync (conflicted copy).json']);
    strict_1.default.deepEqual(resolution.skipped.map((s) => s.name), ['cadence-sync (1).json', 'cadence-sync 2.json']);
});
(0, node_test_1.default)('leaves everything alone when the canonical file cannot be read', () => {
    const resolution = (0, syncConflictResolver_1.resolveSyncConflicts)([
        { name: CANONICAL, content: '{"truncated' },
        file('cadence-sync (1).json', snapshot('laptop', 200, { routines: [routine('r2', 'Laptop', 20)] })),
    ], CANONICAL, 'resolver');
    strict_1.default.equal(resolution.merged, null);
    strict_1.default.deepEqual(resolution.absorbed, []);
    strict_1.default.deepEqual(resolution.skipped.map((s) => s.name), [CANONICAL]);
});
(0, node_test_1.default)('skips copies written by a newer schema', () => {
    const resolution = (0, syncConflictResolver_1.resolveSyncConflicts)([
        file(CANONICAL, snapshot('phone', 100, { routines: [routine('r1', 'Phone', 10)] })),
        file('cadence-sync (1).json', snapshot('future', 200, { schemaVersion: 3, routines: [routine('r2', 'Future', 20)] })),
    ], CANONICAL, 'resolver');
    strict_1.default.deepEqual(names(resolution.merged), ['r1:Phone']);
    strict_1.default.deepEqual(resolution.absorbed, []);
    strict_1.default.match(resolution.skipped[0].reason, /newer version/);
});
(0, node_test_1.default)('reports no conflicts for a lone file, and merges copies when the original is missing', () => {
    const lone = (0, syncConflictResolver_1.resolveSyncConflicts)([file(CANONICAL, snapshot('phone', 100, { routines: [routine('r1', 'Phone', 10)] }))], CANONICAL, 'resolver');
    strict_1.default.equal(lone.hadConflicts, false);
    strict_1.default.deepEqual(lone.absorbed, []);
    const orphaned = (0, syncConflictResolver_1.resolveSyncConflicts)([
        file('cadence-sync 2.json', snapshot('a', 100, { routines: [routine('r1', 'A', 10)] })),
        file('cadence-sync 3.json', snapshot('b', 200, { routines: [routine('r1', 'B', 20)] })),
    ], CANONICAL, 'resolver');
    strict_1.default.deepEqual(names(orphaned.merged), ['r1:B']);
    strict_1.default.deepEqual(orphaned.absorbed, ['cadence-sync 2.json', 'cadence-sync 3.json']);
});
