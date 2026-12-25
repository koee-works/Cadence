"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
const strict_1 = __importDefault(require("node:assert/strict"));
const node_test_1 = __importDefault(require("node:test"));
const fileSystemSyncFolder_1 = require("../src/sync/fileSystemSyncFolder");
const folderSyncEngine_1 = require("../src/sync/folderSyncEngine");
const syncConflictResolver_1 = require("../src/sync/syncConflictResolver");
const fakeDirectoryHandle_1 = require("./fakeDirectoryHandle");
const asHandle = (fake) => fake;
(0, node_test_1.default)('reads, writes, lists, moves and removes through directory handles', async () => {
    const root = new fakeDirectoryHandle_1.FakeDirectoryHandle('Cadence');
    const folder = new fileSystemSyncFolder_1.FileSystemSyncFolder(asHandle(root));
    strict_1.default.equal(await folder.read('devices/missing.json'), null);
    strict_1.default.deepEqual(await folder.list('devices'), []);
    await folder.writeAtomic('devices/a.json', '{"a":1}');
    strict_1.default.equal(await folder.read('devices/a.json'), '{"a":1}');
    const listed = await folder.list('devices');
    strict_1.default.equal(listed.length, 1);
    strict_1.default.equal(listed[0].name, 'a.json');
    strict_1.default.equal(listed[0].isDirectory, false);
    strict_1.default.equal(listed[0].size, 7);
    strict_1.default.deepEqual((await folder.list('')).map((e) => [e.name, e.isDirectory]), [['devices', true]]);
    await folder.move('devices/a.json', 'archive/conflicts/2026-12-13/a.json');
    strict_1.default.equal(await folder.read('devices/a.json'), null);
    strict_1.default.equal(await folder.read('archive/conflicts/2026-12-13/a.json'), '{"a":1}');
    await folder.remove('archive/conflicts/2026-12-13');
    strict_1.default.deepEqual(await folder.list('archive/conflicts'), []);
    await folder.remove('archive/conflicts/nothing-here'); // missing paths are fine
    await folder.ensureDir('x/y');
    strict_1.default.deepEqual((await folder.list('x')).map((e) => e.name), ['y']);
});
(0, node_test_1.default)('treats a file where a folder is expected as missing when reading', async () => {
    const root = new fakeDirectoryHandle_1.FakeDirectoryHandle('Cadence');
    const folder = new fileSystemSyncFolder_1.FileSystemSyncFolder(asHandle(root));
    await folder.writeAtomic('devices', 'not a folder');
    strict_1.default.deepEqual(await folder.list('devices'), []);
    strict_1.default.equal(await folder.read('devices/a.json'), null);
});
(0, node_test_1.default)('two browsers sync through the same picked folder', async () => {
    const root = new fakeDirectoryHandle_1.FakeDirectoryHandle('Cadence');
    const empty = (deviceId) => ({
        schemaVersion: 1, exportedAtMillis: 0, deviceId, settings: null,
        profiles: [], tags: [], routines: [], eventLogs: [], tombstones: [],
    });
    const routine = (syncUuid, name) => ({
        syncUuid, profileSyncUuid: 'p', name, notes: '', iconKey: 'schedule', colorArgb: 0,
        ruleType: 'MANUAL_ONLY', intervalMinutes: 0, loopWindowStartMinutes: 0,
        loopWindowEndMinutes: 0, dependsOnSyncUuid: null, dependencyDelayMinutes: 0,
        reminderEnabled: false, alertQuality: 'SILENT_NOTIFICATION', reminderOffsetMinutes: 0,
        customReminderText: '', isActive: true, nextDueAtMillis: null, lastLoggedAtMillis: null,
        snoozedUntilMillis: null, tagSyncUuids: [], createdAtMillis: 1, updatedAtMillis: 10,
    });
    const browsers = [
        'aaaaaaaa-0000-4000-8000-000000000001',
        'bbbbbbbb-0000-4000-8000-000000000002',
    ].map((id, i) => ({
        id,
        state: (0, folderSyncEngine_1.initialFolderSyncState)(id),
        db: { ...empty(id), routines: [routine(`r${i}`, `Routine ${i}`)] },
    }));
    for (let round = 0; round < 2; round++) {
        for (const b of browsers) {
            const result = await (0, folderSyncEngine_1.runFolderSync)(new fileSystemSyncFolder_1.FileSystemSyncFolder(asHandle(root)), b.state, {
                exportLocal: () => b.db,
                applyRemote: (remote) => {
                    b.db = (0, syncConflictResolver_1.mergeSnapshots)([b.db, remote], b.id);
                    return { insertedCount: 0, updatedCount: 0, deletedCount: 0 };
                },
                newDeviceId: () => 'cccccccc-0000-4000-8000-000000000003',
                nowMillis: () => Date.UTC(2026, 11, 13),
            });
            b.state = result.state;
        }
    }
    for (const b of browsers) {
        strict_1.default.deepEqual(b.db.routines.map((r) => r.name).sort(), ['Routine 0', 'Routine 1']);
        strict_1.default.ok(root.file(`${folderSyncEngine_1.DEVICES_DIR}/${(0, folderSyncEngine_1.deviceFileName)(b.id)}`));
    }
    strict_1.default.ok(root.file('cadence-folder.json'));
});
