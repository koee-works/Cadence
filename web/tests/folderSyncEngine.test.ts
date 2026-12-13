import assert from 'node:assert/strict';
import test from 'node:test';
import { encodeBackupJson } from '../src/sync/backupJsonCodec';
import {
  ARCHIVE_DIR,
  DEVICES_DIR,
  FolderSyncError,
  FolderSyncResult,
  FolderSyncState,
  MANIFEST_NAME,
  STALE_DEVICE_DAYS,
  deviceFileName,
  initialFolderSyncState,
  runFolderSync,
} from '../src/sync/folderSyncEngine';
import { mergeSnapshots } from '../src/sync/syncConflictResolver';
import type { CadenceSyncSnapshot, SyncRoutineRecord } from '../src/sync/syncTypes';
import { MemorySyncFolder } from './memorySyncFolder';

// Mirrored by the Android engine tests. Keep the cases in step.

const DAY = 24 * 60 * 60 * 1000;
const ID_A = 'aaaaaaaa-0000-4000-8000-000000000001';
const ID_B = 'bbbbbbbb-0000-4000-8000-000000000002';
const ID_NEW = 'cccccccc-0000-4000-8000-000000000003';
const T0 = Date.UTC(2026, 11, 13);

function routine(syncUuid: string, name: string, updatedAtMillis: number): SyncRoutineRecord {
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

function emptySnapshot(deviceId: string): CadenceSyncSnapshot {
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
  db: CadenceSyncSnapshot;
  state: FolderSyncState;
  now = T0;
  constructor(
    readonly folder: MemorySyncFolder,
    deviceId: string,
    private readonly nextId = ID_NEW,
  ) {
    this.db = emptySnapshot(deviceId);
    this.state = initialFolderSyncState(deviceId);
  }
  add(r: SyncRoutineRecord) {
    this.db = { ...this.db, routines: [...this.db.routines.filter((x) => x.syncUuid !== r.syncUuid), r] };
  }
  delete(syncUuid: string, at: number) {
    this.db = {
      ...this.db,
      routines: this.db.routines.filter((r) => r.syncUuid !== syncUuid),
      tombstones: [...this.db.tombstones, { syncUuid, entityType: 'ROUTINE', deletedAtMillis: at }],
    };
  }
  names() {
    return this.db.routines.map((r) => r.name).sort();
  }
  async sync(): Promise<FolderSyncResult> {
    const result = await runFolderSync(this.folder, this.state, {
      exportLocal: () => this.db,
      applyRemote: (remote) => {
        const before = this.db.routines.length;
        this.db = mergeSnapshots([this.db, remote], this.db.deviceId);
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

test('first sync sets up the folder; an unchanged second sync writes nothing', async () => {
  const folder = new MemorySyncFolder();
  const a = new Device(folder, ID_A);
  a.add(routine('r1', 'Feed', 10));

  const first = await a.sync();
  assert.equal(first.wroteOwnFile, true);
  assert.ok(folder.files.has(MANIFEST_NAME));
  assert.deepEqual(folder.names(DEVICES_DIR), [deviceFileName(ID_A)]);

  folder.writes = [];
  a.now += 60_000;
  const second = await a.sync();
  assert.equal(second.wroteOwnFile, false);
  assert.deepEqual(folder.writes, []);
});

test('two devices exchange their data through the folder', async () => {
  const folder = new MemorySyncFolder();
  const a = new Device(folder, ID_A);
  const b = new Device(folder, ID_B);
  a.add(routine('r1', 'Feed', 10));
  b.add(routine('r2', 'Nap', 10));

  await a.sync();
  const bResult = await b.sync();
  assert.deepEqual(b.names(), ['Feed', 'Nap']);
  assert.equal(bResult.otherDeviceCount, 1);

  await a.sync();
  assert.deepEqual(a.names(), ['Feed', 'Nap']);
});

test('deletions spread to other devices', async () => {
  const folder = new MemorySyncFolder();
  const a = new Device(folder, ID_A);
  const b = new Device(folder, ID_B);
  a.add(routine('r1', 'Feed', 10));
  await a.sync();
  await b.sync();
  assert.deepEqual(b.names(), ['Feed']);

  a.delete('r1', 20);
  await a.sync();
  await b.sync();
  assert.deepEqual(b.names(), []);
});

test("another device's unchanged file is not read again", async () => {
  const folder = new MemorySyncFolder();
  const a = new Device(folder, ID_A);
  const b = new Device(folder, ID_B);
  a.add(routine('r1', 'Feed', 10));
  await a.sync();
  await b.sync();

  folder.reads = [];
  await b.sync();
  assert.ok(!folder.reads.includes(`${DEVICES_DIR}/${deviceFileName(ID_A)}`));
});

test('merges and archives conflicted copies of our own file', async () => {
  const folder = new MemorySyncFolder();
  const a = new Device(folder, ID_A);
  a.add(routine('r1', 'Feed', 10));
  await a.sync();

  // A write of ours lost the race and was kept as a conflicted copy.
  const copyName = `${ID_A} (conflicted copy).json`;
  const lost = { ...a.db, exportedAtMillis: T0 - 1, routines: [routine('r1', 'Feed', 10), routine('r2', 'Lost edit', 11)] };
  folder.put(`${DEVICES_DIR}/${copyName}`, encodeBackupJson(lost, false));

  a.now += DAY;
  const result = await a.sync();
  assert.deepEqual(a.names(), ['Feed', 'Lost edit']);
  assert.deepEqual(result.archived, [copyName]);
  assert.equal(result.wroteOwnFile, true);
  assert.deepEqual(folder.names(DEVICES_DIR), [deviceFileName(ID_A)]);
  assert.ok(folder.files.has(`${ARCHIVE_DIR}/2026-12-14/${copyName}`));
});

test('a file that is still syncing is skipped, then merged once complete', async () => {
  const folder = new MemorySyncFolder();
  const a = new Device(folder, ID_A);
  const b = new Device(folder, ID_B);
  b.add(routine('r2', 'Nap', 10));
  await b.sync();

  const bPath = `${DEVICES_DIR}/${deviceFileName(ID_B)}`;
  const full = folder.files.get(bPath)!.content;
  folder.put(bPath, full.slice(0, 20));
  const partial = await a.sync();
  assert.deepEqual(partial.skipped.map((s) => s.name), [deviceFileName(ID_B)]);
  assert.deepEqual(a.names(), []);

  folder.put(bPath, full);
  await a.sync();
  assert.deepEqual(a.names(), ['Nap']);
});

test('an install that shares our device ID moves to a new one and keeps both files', async () => {
  const folder = new MemorySyncFolder();
  const a = new Device(folder, ID_A);
  a.add(routine('r1', 'Feed', 10));
  await a.sync();

  // A phone restored from A's backup starts with A's device ID but no engine state.
  const restored = new Device(folder, ID_A, ID_NEW);
  restored.add(routine('r3', 'Bath', 12));
  const result = await restored.sync();

  assert.equal(result.deviceIdChanged, true);
  assert.equal(result.state.deviceId, ID_NEW);
  assert.deepEqual(restored.names(), ['Bath', 'Feed']);
  assert.deepEqual(folder.names(DEVICES_DIR), [deviceFileName(ID_A), deviceFileName(ID_NEW)].sort());

  // The original device keeps its ID and gets the restored phone's data.
  const again = await a.sync();
  assert.equal(again.deviceIdChanged, false);
  assert.deepEqual(a.names(), ['Bath', 'Feed']);
});

test('does not overwrite our own file while it cannot be read', async () => {
  const folder = new MemorySyncFolder();
  const a = new Device(folder, ID_A);
  a.add(routine('r1', 'Feed', 10));
  await a.sync();

  const ownPath = `${DEVICES_DIR}/${deviceFileName(ID_A)}`;
  folder.put(ownPath, '');
  a.add(routine('r2', 'Nap', 20));
  folder.writes = [];
  const result = await a.sync();
  assert.equal(result.wroteOwnFile, false);
  assert.deepEqual(folder.writes, []);
});

test('refuses folders from a newer Cadence and folders with other files', async () => {
  const newer = new MemorySyncFolder();
  newer.put(MANIFEST_NAME, JSON.stringify({ format: 'cadence-folder', formatVersion: 2 }));
  await assert.rejects(new Device(newer, ID_A).sync(), (e: unknown) => e instanceof FolderSyncError && e.kind === 'unsupported-folder');
  assert.deepEqual(newer.names(DEVICES_DIR), []);

  const foreign = new MemorySyncFolder();
  foreign.put('Taxes 2026.pdf', '%PDF');
  await assert.rejects(new Device(foreign, ID_A).sync(), (e: unknown) => e instanceof FolderSyncError && e.kind === 'not-a-cadence-folder');
  assert.ok(!foreign.files.has(MANIFEST_NAME));
});

test('prunes archived copies after 30 days', async () => {
  const folder = new MemorySyncFolder();
  folder.put(`${ARCHIVE_DIR}/2026-10-01/old.json`, '{}');
  folder.put(`${ARCHIVE_DIR}/2026-12-01/recent.json`, '{}');
  const a = new Device(folder, ID_A);
  await a.sync();
  assert.ok(!folder.files.has(`${ARCHIVE_DIR}/2026-10-01/old.json`));
  assert.ok(folder.files.has(`${ARCHIVE_DIR}/2026-12-01/recent.json`));
});

test('reports devices that have not synced in 90 days', async () => {
  const folder = new MemorySyncFolder();
  const old = new Device(folder, ID_B);
  old.now = T0 - (STALE_DEVICE_DAYS + 1) * DAY;
  old.add(routine('r2', 'Nap', 10));
  await old.sync();

  const a = new Device(folder, ID_A);
  const first = await a.sync();
  assert.deepEqual(first.staleDevices.map((d) => d.deviceId), [ID_B]);
  // Still reported when the file is skipped as unchanged.
  const second = await a.sync();
  assert.deepEqual(second.staleDevices.map((d) => d.deviceId), [ID_B]);
});
