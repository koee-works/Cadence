import assert from 'node:assert/strict';
import test from 'node:test';
import { FileSystemSyncFolder } from '../src/sync/fileSystemSyncFolder';
import {
  DEVICES_DIR,
  deviceFileName,
  initialFolderSyncState,
  runFolderSync,
} from '../src/sync/folderSyncEngine';
import { mergeSnapshots } from '../src/sync/syncConflictResolver';
import type { CadenceSyncSnapshot } from '../src/sync/syncTypes';
import { FakeDirectoryHandle } from './fakeDirectoryHandle';

const asHandle = (fake: FakeDirectoryHandle) => fake as unknown as FileSystemDirectoryHandle;

test('reads, writes, lists, moves and removes through directory handles', async () => {
  const root = new FakeDirectoryHandle('Cadence');
  const folder = new FileSystemSyncFolder(asHandle(root));

  assert.equal(await folder.read('devices/missing.json'), null);
  assert.deepEqual(await folder.list('devices'), []);

  await folder.writeAtomic('devices/a.json', '{"a":1}');
  assert.equal(await folder.read('devices/a.json'), '{"a":1}');
  const listed = await folder.list('devices');
  assert.equal(listed.length, 1);
  assert.equal(listed[0].name, 'a.json');
  assert.equal(listed[0].isDirectory, false);
  assert.equal(listed[0].size, 7);
  assert.deepEqual((await folder.list('')).map((e) => [e.name, e.isDirectory]), [['devices', true]]);

  await folder.move('devices/a.json', 'archive/conflicts/2026-12-13/a.json');
  assert.equal(await folder.read('devices/a.json'), null);
  assert.equal(await folder.read('archive/conflicts/2026-12-13/a.json'), '{"a":1}');

  await folder.remove('archive/conflicts/2026-12-13');
  assert.deepEqual(await folder.list('archive/conflicts'), []);
  await folder.remove('archive/conflicts/nothing-here'); // missing paths are fine

  await folder.ensureDir('x/y');
  assert.deepEqual((await folder.list('x')).map((e) => e.name), ['y']);
});

test('treats a file where a folder is expected as missing when reading', async () => {
  const root = new FakeDirectoryHandle('Cadence');
  const folder = new FileSystemSyncFolder(asHandle(root));
  await folder.writeAtomic('devices', 'not a folder');
  assert.deepEqual(await folder.list('devices'), []);
  assert.equal(await folder.read('devices/a.json'), null);
});

test('two browsers sync through the same picked folder', async () => {
  const root = new FakeDirectoryHandle('Cadence');
  const empty = (deviceId: string): CadenceSyncSnapshot => ({
    schemaVersion: 1, exportedAtMillis: 0, deviceId, settings: null,
    profiles: [], tags: [], routines: [], eventLogs: [], tombstones: [],
  });
  const routine = (syncUuid: string, name: string) => ({
    syncUuid, profileSyncUuid: 'p', name, notes: '', iconKey: 'schedule', colorArgb: 0,
    ruleType: 'MANUAL_ONLY' as const, intervalMinutes: 0, loopWindowStartMinutes: 0,
    loopWindowEndMinutes: 0, dependsOnSyncUuid: null, dependencyDelayMinutes: 0,
    reminderEnabled: false, alertQuality: 'SILENT_NOTIFICATION' as const, reminderOffsetMinutes: 0,
    customReminderText: '', isActive: true, nextDueAtMillis: null, lastLoggedAtMillis: null,
    snoozedUntilMillis: null, tagSyncUuids: [], createdAtMillis: 1, updatedAtMillis: 10,
  });

  const browsers = [
    'aaaaaaaa-0000-4000-8000-000000000001',
    'bbbbbbbb-0000-4000-8000-000000000002',
  ].map((id, i) => ({
    id,
    state: initialFolderSyncState(id),
    db: { ...empty(id), routines: [routine(`r${i}`, `Routine ${i}`)] } as CadenceSyncSnapshot,
  }));

  for (let round = 0; round < 2; round++) {
    for (const b of browsers) {
      const result = await runFolderSync(new FileSystemSyncFolder(asHandle(root)), b.state, {
        exportLocal: () => b.db,
        applyRemote: (remote) => {
          b.db = mergeSnapshots([b.db, remote], b.id);
          return { insertedCount: 0, updatedCount: 0, deletedCount: 0 };
        },
        newDeviceId: () => 'cccccccc-0000-4000-8000-000000000003',
        nowMillis: () => Date.UTC(2026, 11, 13),
      });
      b.state = result.state;
    }
  }

  for (const b of browsers) {
    assert.deepEqual(b.db.routines.map((r) => r.name).sort(), ['Routine 0', 'Routine 1']);
    assert.ok(root.file(`${DEVICES_DIR}/${deviceFileName(b.id)}`));
  }
  assert.ok(root.file('cadence-folder.json'));
});
