/**
 * Folder sync engine: syncs Cadence through a folder that another app keeps in sync
 * (iCloud Drive, Dropbox, OneDrive, Google Drive, Nextcloud, Syncthing, ...).
 *
 * Layout (see docs/folder-sync.md):
 *
 *   cadence-folder.json         manifest
 *   devices/<deviceId>.json     one snapshot per device; only that device writes it
 *   archive/conflicts/<date>/   conflicted copies of our own file after merging
 *
 * The engine only talks to storage through `SyncFolder`, so each platform supplies a small
 * adapter and the engine's behaviour is tested against an in-memory folder.
 *
 * Keep in step with the Kotlin and Swift ports.
 */
import { encodeBackupJson } from './backupJsonCodec';
import {
  groupSyncFiles,
  mergeSnapshots,
  resolveSyncConflicts,
  SkippedSyncFile,
  SyncFolderFile,
} from './syncConflictResolver';
import type { CadenceSyncSnapshot, MergeStats } from './syncTypes';

export const FOLDER_FORMAT = 'cadence-folder';
export const FOLDER_FORMAT_VERSION = 1;
export const MANIFEST_NAME = 'cadence-folder.json';
export const DEVICES_DIR = 'devices';
export const ARCHIVE_DIR = 'archive/conflicts';
export const ARCHIVE_RETENTION_DAYS = 30;
export const STALE_DEVICE_DAYS = 90;
/** How many of our recent writes we remember, to tell our own file from another install's. */
const RECENT_WRITE_HASHES = 8;

const DAY_MILLIS = 24 * 60 * 60 * 1000;
const DEVICE_FILE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.json$/;

export const isDeviceFileName = (name: string) => DEVICE_FILE.test(name);
export const deviceFileName = (deviceId: string) => `${deviceId.toLowerCase()}.json`;

export interface FolderEntry {
  name: string;
  isDirectory: boolean;
  modifiedMillis: number;
  size: number;
}

/** Storage for one picked folder. Paths are relative to it and use "/". */
export interface SyncFolder {
  /** Entries directly inside `dir`; an empty list if `dir` doesn't exist. */
  list(dir: string): Promise<FolderEntry[]>;
  /** File contents, or null if the file doesn't exist. */
  read(path: string): Promise<string | null>;
  /** Replaces the file so readers never see a partial write. */
  writeAtomic(path: string, content: string): Promise<void>;
  /** Moves a file; creates the destination's parent folders. */
  move(from: string, to: string): Promise<void>;
  /** Removes a file or folder (recursively). Missing paths are not an error. */
  remove(path: string): Promise<void>;
  ensureDir(path: string): Promise<void>;
}

/** What the engine remembers between cycles for one device and folder. */
export interface FolderSyncState {
  deviceId: string;
  /** Hashes of the exact content of our recent writes, newest last. */
  recentWriteHashes: string[];
  /** Hash of our last write with exportedAtMillis removed, to skip unchanged writes. */
  lastContentFingerprint: string | null;
  /** Per other device file we merged: "modifiedMillis:size", to skip it while unchanged. */
  mergedFiles: Record<string, { stamp: string; exportedAtMillis: number }>;
}

export function initialFolderSyncState(deviceId: string): FolderSyncState {
  return {
    deviceId: deviceId.toLowerCase(),
    recentWriteHashes: [],
    lastContentFingerprint: null,
    mergedFiles: {},
  };
}

export interface FolderSyncHost {
  /** Exports the local database as a snapshot (after `applyRemote` has run). */
  exportLocal(): CadenceSyncSnapshot | Promise<CadenceSyncSnapshot>;
  /** Merges a remote snapshot into the local database. */
  applyRemote(snapshot: CadenceSyncSnapshot): MergeStats | Promise<MergeStats>;
  /** Creates a new device ID, used when another install turns out to share ours. */
  newDeviceId(): string;
  nowMillis(): number;
}

export interface StaleDevice {
  deviceId: string;
  exportedAtMillis: number;
}

export interface FolderSyncResult {
  state: FolderSyncState;
  /** True when our device ID was replaced because another install was using it. */
  deviceIdChanged: boolean;
  /** Other devices with a readable file in the folder. */
  otherDeviceCount: number;
  mergeStats: MergeStats;
  wroteOwnFile: boolean;
  /** Our own conflicted copies, moved to the archive after merging. */
  archived: string[];
  /** Files left alone this cycle (still syncing, unreadable, or from a newer Cadence). */
  skipped: SkippedSyncFile[];
  /** Other devices whose files haven't changed in STALE_DEVICE_DAYS. */
  staleDevices: StaleDevice[];
}

export class FolderSyncError extends Error {
  constructor(
    message: string,
    readonly kind: 'unsupported-folder' | 'not-a-cadence-folder',
  ) {
    super(message);
    this.name = 'FolderSyncError';
  }
}

/** A fast, stable 53-bit string hash (cyrb53). Only used to recognise our own writes. */
export function hashContent(text: string): string {
  let h1 = 0xdeadbeef;
  let h2 = 0x41c6ce57;
  for (let i = 0; i < text.length; i++) {
    const ch = text.charCodeAt(i);
    h1 = Math.imul(h1 ^ ch, 2654435761);
    h2 = Math.imul(h2 ^ ch, 1597334677);
  }
  h1 = Math.imul(h1 ^ (h1 >>> 16), 2246822507) ^ Math.imul(h2 ^ (h2 >>> 13), 3266489909);
  h2 = Math.imul(h2 ^ (h2 >>> 16), 2246822507) ^ Math.imul(h1 ^ (h1 >>> 13), 3266489909);
  return (4294967296 * (2097151 & h2) + (h1 >>> 0)).toString(16);
}

const join = (...parts: string[]) => parts.filter(Boolean).join('/');
const stamp = (e: FolderEntry) => `${e.modifiedMillis}:${e.size}`;
const isoDay = (millis: number) => new Date(millis).toISOString().slice(0, 10);

async function ensureManifest(folder: SyncFolder, nowMillis: number): Promise<void> {
  const raw = await folder.read(MANIFEST_NAME);
  if (raw === null) {
    const entries = await folder.list('');
    const foreign = entries.filter(
      (e) => !e.name.startsWith('.') && ![DEVICES_DIR, 'archive'].includes(e.name),
    );
    if (foreign.length > 0) {
      throw new FolderSyncError(
        'This folder already has other files in it. Pick an empty folder, or a folder Cadence created.',
        'not-a-cadence-folder',
      );
    }
    const manifest = {
      format: FOLDER_FORMAT,
      formatVersion: FOLDER_FORMAT_VERSION,
      createdAtMillis: nowMillis,
    };
    await folder.writeAtomic(MANIFEST_NAME, JSON.stringify(manifest, null, 2));
    return;
  }
  let parsed: { format?: unknown; formatVersion?: unknown };
  try {
    parsed = JSON.parse(raw);
  } catch {
    // Likely still syncing. Don't write until it can be read.
    throw new FolderSyncError(
      `${MANIFEST_NAME} can't be read yet. It may still be syncing; try again shortly.`,
      'unsupported-folder',
    );
  }
  if (parsed.format !== FOLDER_FORMAT) {
    throw new FolderSyncError(`${MANIFEST_NAME} isn't a Cadence folder manifest.`, 'not-a-cadence-folder');
  }
  const version = typeof parsed.formatVersion === 'number' ? parsed.formatVersion : 0;
  if (version > FOLDER_FORMAT_VERSION) {
    throw new FolderSyncError(
      `This folder was set up by a newer version of Cadence (format ${version}). Update Cadence to sync with it.`,
      'unsupported-folder',
    );
  }
}

async function pruneArchive(folder: SyncFolder, nowMillis: number): Promise<void> {
  const cutoff = isoDay(nowMillis - ARCHIVE_RETENTION_DAYS * DAY_MILLIS);
  for (const entry of await folder.list(ARCHIVE_DIR)) {
    if (entry.isDirectory && /^\d{4}-\d{2}-\d{2}$/.test(entry.name) && entry.name < cutoff) {
      await folder.remove(join(ARCHIVE_DIR, entry.name));
    }
  }
}

/** Runs one sync cycle. Throws FolderSyncError when the folder can't be used. */
export async function runFolderSync(
  folder: SyncFolder,
  previous: FolderSyncState,
  host: FolderSyncHost,
): Promise<FolderSyncResult> {
  const now = host.nowMillis();
  await ensureManifest(folder, now);
  await folder.ensureDir(DEVICES_DIR);

  let state: FolderSyncState = { ...previous, deviceId: previous.deviceId.toLowerCase() };
  let deviceIdChanged = false;

  const entries = (await folder.list(DEVICES_DIR)).filter((e) => !e.isDirectory);
  const byName = new Map(entries.map((e) => [e.name, e]));
  const groups = groupSyncFiles(
    entries.map((e) => e.name),
    isDeviceFileName,
  );

  const readGroup = async (canonicalName: string, names: string[]): Promise<SyncFolderFile[]> => {
    const files: SyncFolderFile[] = [];
    for (const name of names) {
      const content = await folder.read(join(DEVICES_DIR, name));
      if (content !== null) files.push({ name, content });
    }
    return files.sort((a, b) => (a.name === canonicalName ? -1 : b.name === canonicalName ? 1 : 0));
  };

  // Another install using our device ID (for example a phone restored from a backup)
  // shows up as our file holding content we never wrote. Move to a new ID and treat the
  // old file as that other device's.
  const ownName = deviceFileName(state.deviceId);
  const ownGroup = groups.find((g) => g.canonicalName === ownName);
  if (ownGroup?.canonicalPresent) {
    const content = await folder.read(join(DEVICES_DIR, ownName));
    const ours =
      content !== null && state.recentWriteHashes.includes(hashContent(content));
    const ourCopy = await (async () => {
      for (const name of ownGroup.conflicts) {
        const copy = await folder.read(join(DEVICES_DIR, name));
        if (copy !== null && state.recentWriteHashes.includes(hashContent(copy))) return true;
      }
      return false;
    })();
    if (content !== null && content.trim() && !ours && !ourCopy) {
      state = initialFolderSyncState(host.newDeviceId());
      deviceIdChanged = true;
    }
  }
  const ownFileName = deviceFileName(state.deviceId);

  const snapshots: CadenceSyncSnapshot[] = [];
  const skipped: SkippedSyncFile[] = [];
  const nextMerged: FolderSyncState['mergedFiles'] = {};
  const staleDevices: StaleDevice[] = [];
  let otherDeviceCount = 0;
  let ownAbsorbed: string[] = [];
  let ownFileReadable = true;

  for (const group of groups) {
    const isOwn = group.canonicalName === ownFileName;
    const names = [...(group.canonicalPresent ? [group.canonicalName] : []), ...group.conflicts];

    // Skip another device's file when nothing about it changed since we merged it.
    if (!isOwn && group.conflicts.length === 0 && group.canonicalPresent) {
      const entry = byName.get(group.canonicalName)!;
      const known = state.mergedFiles[group.canonicalName];
      if (known && known.stamp === stamp(entry)) {
        nextMerged[group.canonicalName] = known;
        otherDeviceCount++;
        continue;
      }
    }

    const files = await readGroup(group.canonicalName, names);
    const resolution = resolveSyncConflicts(files, group.canonicalName, state.deviceId);
    skipped.push(...resolution.skipped);

    if (isOwn) {
      ownAbsorbed = resolution.absorbed;
      ownFileReadable = !resolution.skipped.some((s) => s.name === ownFileName);
      if (resolution.merged) snapshots.push(resolution.merged);
      continue;
    }

    if (!resolution.merged) continue;
    otherDeviceCount++;
    snapshots.push(resolution.merged);
    const entry = byName.get(group.canonicalName);
    const fullyRead = resolution.skipped.length === 0 && group.conflicts.length === 0;
    if (entry && fullyRead) {
      nextMerged[group.canonicalName] = {
        stamp: stamp(entry),
        exportedAtMillis: resolution.merged.exportedAtMillis,
      };
    }
  }

  // Export times, not file times: sync clients reset file times when they download.
  for (const [name, info] of Object.entries(nextMerged)) {
    if (now - info.exportedAtMillis > STALE_DEVICE_DAYS * DAY_MILLIS) {
      staleDevices.push({ deviceId: name.replace(/\.json$/, ''), exportedAtMillis: info.exportedAtMillis });
    }
  }

  let mergeStats: MergeStats = { insertedCount: 0, updatedCount: 0, deletedCount: 0 };
  if (snapshots.length > 0) {
    mergeStats = await host.applyRemote(mergeSnapshots(snapshots, state.deviceId));
  }

  // Write our own file, unless it exists but can't be read yet (it may still be syncing,
  // or come from a newer Cadence). Skip the write when nothing changed.
  let wroteOwnFile = false;
  let archived: string[] = [];
  if (ownFileReadable) {
    const local = await host.exportLocal();
    const snapshot: CadenceSyncSnapshot = { ...local, deviceId: state.deviceId, exportedAtMillis: now };
    const fingerprint = hashContent(encodeBackupJson({ ...snapshot, exportedAtMillis: 0 }, false));
    const ownPresent = byName.has(ownFileName) && !deviceIdChanged;
    const mustWrite =
      !ownPresent || ownAbsorbed.length > 0 || fingerprint !== state.lastContentFingerprint;

    if (mustWrite) {
      const content = encodeBackupJson(snapshot, false);
      await folder.writeAtomic(join(DEVICES_DIR, ownFileName), content);
      wroteOwnFile = true;
      state = {
        ...state,
        recentWriteHashes: [...state.recentWriteHashes, hashContent(content)].slice(-RECENT_WRITE_HASHES),
        lastContentFingerprint: fingerprint,
      };
    }

    // Our copies' data is now in the file we just wrote (or already in the one on disk).
    if (ownAbsorbed.length > 0) {
      const day = isoDay(now);
      for (const name of ownAbsorbed) {
        await folder.move(join(DEVICES_DIR, name), join(ARCHIVE_DIR, day, name));
      }
      archived = ownAbsorbed;
    }
  }

  await pruneArchive(folder, now);

  return {
    state: { ...state, mergedFiles: nextMerged },
    deviceIdChanged,
    otherDeviceCount,
    mergeStats,
    wroteOwnFile,
    archived,
    skipped: skipped.sort((a, b) => (a.name < b.name ? -1 : a.name > b.name ? 1 : 0)),
    staleDevices,
  };
}
