"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
const strict_1 = __importDefault(require("node:assert/strict"));
const node_test_1 = __importDefault(require("node:test"));
const backupJsonCodec_1 = require("../src/sync/backupJsonCodec");
const folderSyncEngine_1 = require("../src/sync/folderSyncEngine");
const syncConflictResolver_1 = require("../src/sync/syncConflictResolver");
const memorySyncFolder_1 = require("./memorySyncFolder");
// Mirrored by the Android engine tests. Keep the cases in step.
const DAY = 24 * 60 * 60 * 1000;
const ID_A = 'aaaaaaaa-0000-4000-8000-000000000001';
const ID_B = 'bbbbbbbb-0000-4000-8000-000000000002';
const ID_NEW = 'cccccccc-0000-4000-8000-000000000003';
const T0 = Date.UTC(2026, 11, 13);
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
        createdAtMillis: 1,
        updatedAtMillis,
    };
}
function emptySnapshot(deviceId) {
    return {
        schemaVersion: 1,
        exportedAtMillis: 0,
        deviceId,
        settings: null,
        profiles: [],
        tags: [],
        routines: [],
        eventLogs: [],
        tombstones: [],
    };
}
/** A device with a local database (kept as a snapshot) and its own engine state. */
class Device {
    folder;
    nextId;
    db;
    state;
    now = T0;
    constructor(folder, deviceId, nextId = ID_NEW) {
        this.folder = folder;
        this.nextId = nextId;
        this.db = emptySnapshot(deviceId);
        this.state = (0, folderSyncEngine_1.initialFolderSyncState)(deviceId);
    }
    add(r) {
        this.db = { ...this.db, routines: [...this.db.routines.filter((x) => x.syncUuid !== r.syncUuid), r] };
    }
    delete(syncUuid, at) {
        this.db = {
            ...this.db,
            routines: this.db.routines.filter((r) => r.syncUuid !== syncUuid),
            tombstones: [...this.db.tombstones, { syncUuid, entityType: 'ROUTINE', deletedAtMillis: at }],
        };
    }
    names() {
        return this.db.routines.map((r) => r.name).sort();
    }
    async sync() {
        const result = await (0, folderSyncEngine_1.runFolderSync)(this.folder, this.state, {
            exportLocal: () => this.db,
            applyRemote: (remote) => {
                const before = this.db.routines.length;
                this.db = (0, syncConflictResolver_1.mergeSnapshots)([this.db, remote], this.db.deviceId);
                return { insertedCount: Math.max(0, this.db.routines.length - before), updatedCount: 0, deletedCount: 0 };
            },
            newDeviceId: () => this.nextId,
            nowMillis: () => this.now,
        });
        this.state = result.state;
        this.db = { ...this.db, deviceId: result.state.deviceId };
        return result;
    }
}
(0, node_test_1.default)('first sync sets up the folder; an unchanged second sync writes nothing', async () => {
    const folder = new memorySyncFolder_1.MemorySyncFolder();
    const a = new Device(folder, ID_A);
    a.add(routine('r1', 'Feed', 10));
    const first = await a.sync();
    strict_1.default.equal(first.wroteOwnFile, true);
    strict_1.default.ok(folder.files.has(folderSyncEngine_1.MANIFEST_NAME));
    strict_1.default.deepEqual(folder.names(folderSyncEngine_1.DEVICES_DIR), [(0, folderSyncEngine_1.deviceFileName)(ID_A)]);
    folder.writes = [];
    a.now += 60_000;
    const second = await a.sync();
    strict_1.default.equal(second.wroteOwnFile, false);
    strict_1.default.deepEqual(folder.writes, []);
});
(0, node_test_1.default)('two devices exchange their data through the folder', async () => {
    const folder = new memorySyncFolder_1.MemorySyncFolder();
    const a = new Device(folder, ID_A);
    const b = new Device(folder, ID_B);
    a.add(routine('r1', 'Feed', 10));
    b.add(routine('r2', 'Nap', 10));
    await a.sync();
    const bResult = await b.sync();
    strict_1.default.deepEqual(b.names(), ['Feed', 'Nap']);
    strict_1.default.equal(bResult.otherDeviceCount, 1);
    await a.sync();
    strict_1.default.deepEqual(a.names(), ['Feed', 'Nap']);
});
(0, node_test_1.default)('deletions spread to other devices', async () => {
    const folder = new memorySyncFolder_1.MemorySyncFolder();
    const a = new Device(folder, ID_A);
    const b = new Device(folder, ID_B);
    a.add(routine('r1', 'Feed', 10));
    await a.sync();
    await b.sync();
    strict_1.default.deepEqual(b.names(), ['Feed']);
    a.delete('r1', 20);
    await a.sync();
    await b.sync();
    strict_1.default.deepEqual(b.names(), []);
});
(0, node_test_1.default)("another device's unchanged file is not read again", async () => {
    const folder = new memorySyncFolder_1.MemorySyncFolder();
    const a = new Device(folder, ID_A);
    const b = new Device(folder, ID_B);
    a.add(routine('r1', 'Feed', 10));
    await a.sync();
    await b.sync();
    folder.reads = [];
    await b.sync();
    strict_1.default.ok(!folder.reads.includes(`${folderSyncEngine_1.DEVICES_DIR}/${(0, folderSyncEngine_1.deviceFileName)(ID_A)}`));
});
(0, node_test_1.default)('merges and archives conflicted copies of our own file', async () => {
    const folder = new memorySyncFolder_1.MemorySyncFolder();
    const a = new Device(folder, ID_A);
    a.add(routine('r1', 'Feed', 10));
    await a.sync();
    // A write of ours lost the race and was kept as a conflicted copy.
    const copyName = `${ID_A} (conflicted copy).json`;
    const lost = { ...a.db, exportedAtMillis: T0 - 1, routines: [routine('r1', 'Feed', 10), routine('r2', 'Lost edit', 11)] };
    folder.put(`${folderSyncEngine_1.DEVICES_DIR}/${copyName}`, (0, backupJsonCodec_1.encodeBackupJson)(lost, false));
    a.now += DAY;
    const result = await a.sync();
    strict_1.default.deepEqual(a.names(), ['Feed', 'Lost edit']);
    strict_1.default.deepEqual(result.archived, [copyName]);
    strict_1.default.equal(result.wroteOwnFile, true);
    strict_1.default.deepEqual(folder.names(folderSyncEngine_1.DEVICES_DIR), [(0, folderSyncEngine_1.deviceFileName)(ID_A)]);
    strict_1.default.ok(folder.files.has(`${folderSyncEngine_1.ARCHIVE_DIR}/2026-12-14/${copyName}`));
});
(0, node_test_1.default)('a file that is still syncing is skipped, then merged once complete', async () => {
    const folder = new memorySyncFolder_1.MemorySyncFolder();
    const a = new Device(folder, ID_A);
    const b = new Device(folder, ID_B);
    b.add(routine('r2', 'Nap', 10));
    await b.sync();
    const bPath = `${folderSyncEngine_1.DEVICES_DIR}/${(0, folderSyncEngine_1.deviceFileName)(ID_B)}`;
    const full = folder.files.get(bPath).content;
    folder.put(bPath, full.slice(0, 20));
    const partial = await a.sync();
    strict_1.default.deepEqual(partial.skipped.map((s) => s.name), [(0, folderSyncEngine_1.deviceFileName)(ID_B)]);
    strict_1.default.deepEqual(a.names(), []);
    folder.put(bPath, full);
    await a.sync();
    strict_1.default.deepEqual(a.names(), ['Nap']);
});
(0, node_test_1.default)('an install that shares our device ID moves to a new one and keeps both files', async () => {
    const folder = new memorySyncFolder_1.MemorySyncFolder();
    const a = new Device(folder, ID_A);
    a.add(routine('r1', 'Feed', 10));
    await a.sync();
    // A phone restored from A's backup starts with A's device ID but no engine state.
    const restored = new Device(folder, ID_A, ID_NEW);
    restored.add(routine('r3', 'Bath', 12));
    const result = await restored.sync();
    strict_1.default.equal(result.deviceIdChanged, true);
    strict_1.default.equal(result.state.deviceId, ID_NEW);
    strict_1.default.deepEqual(restored.names(), ['Bath', 'Feed']);
    strict_1.default.deepEqual(folder.names(folderSyncEngine_1.DEVICES_DIR), [(0, folderSyncEngine_1.deviceFileName)(ID_A), (0, folderSyncEngine_1.deviceFileName)(ID_NEW)].sort());
    // The original device keeps its ID and gets the restored phone's data.
    const again = await a.sync();
    strict_1.default.equal(again.deviceIdChanged, false);
    strict_1.default.deepEqual(a.names(), ['Bath', 'Feed']);
});
(0, node_test_1.default)('does not overwrite our own file while it cannot be read', async () => {
    const folder = new memorySyncFolder_1.MemorySyncFolder();
    const a = new Device(folder, ID_A);
    a.add(routine('r1', 'Feed', 10));
    await a.sync();
    const ownPath = `${folderSyncEngine_1.DEVICES_DIR}/${(0, folderSyncEngine_1.deviceFileName)(ID_A)}`;
    folder.put(ownPath, '');
    a.add(routine('r2', 'Nap', 20));
    folder.writes = [];
    const result = await a.sync();
    strict_1.default.equal(result.wroteOwnFile, false);
    strict_1.default.deepEqual(folder.writes, []);
});
(0, node_test_1.default)('refuses folders from a newer Cadence and folders with other files', async () => {
    const newer = new memorySyncFolder_1.MemorySyncFolder();
    newer.put(folderSyncEngine_1.MANIFEST_NAME, JSON.stringify({ format: 'cadence-folder', formatVersion: 2 }));
    await strict_1.default.rejects(new Device(newer, ID_A).sync(), (e) => e instanceof folderSyncEngine_1.FolderSyncError && e.kind === 'unsupported-folder');
    strict_1.default.deepEqual(newer.names(folderSyncEngine_1.DEVICES_DIR), []);
    const foreign = new memorySyncFolder_1.MemorySyncFolder();
    foreign.put('Taxes 2026.pdf', '%PDF');
    await strict_1.default.rejects(new Device(foreign, ID_A).sync(), (e) => e instanceof folderSyncEngine_1.FolderSyncError && e.kind === 'not-a-cadence-folder');
    strict_1.default.ok(!foreign.files.has(folderSyncEngine_1.MANIFEST_NAME));
});
(0, node_test_1.default)('prunes archived copies after 30 days', async () => {
    const folder = new memorySyncFolder_1.MemorySyncFolder();
    folder.put(`${folderSyncEngine_1.ARCHIVE_DIR}/2026-10-01/old.json`, '{}');
    folder.put(`${folderSyncEngine_1.ARCHIVE_DIR}/2026-12-01/recent.json`, '{}');
    const a = new Device(folder, ID_A);
    await a.sync();
    strict_1.default.ok(!folder.files.has(`${folderSyncEngine_1.ARCHIVE_DIR}/2026-10-01/old.json`));
    strict_1.default.ok(folder.files.has(`${folderSyncEngine_1.ARCHIVE_DIR}/2026-12-01/recent.json`));
});
(0, node_test_1.default)('reports devices that have not synced in 90 days', async () => {
    const folder = new memorySyncFolder_1.MemorySyncFolder();
    const old = new Device(folder, ID_B);
    old.now = T0 - (folderSyncEngine_1.STALE_DEVICE_DAYS + 1) * DAY;
    old.add(routine('r2', 'Nap', 10));
    await old.sync();
    const a = new Device(folder, ID_A);
    const first = await a.sync();
    strict_1.default.deepEqual(first.staleDevices.map((d) => d.deviceId), [ID_B]);
    // Still reported when the file is skipped as unchanged.
    const second = await a.sync();
    strict_1.default.deepEqual(second.staleDevices.map((d) => d.deviceId), [ID_B]);
});
