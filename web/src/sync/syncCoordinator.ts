import { CadenceDatabaseState, generateUuid } from '../models/types';
import { applyLogRoutine } from '../storage/localDb';
import { DEFAULT_SAGE_COLOR_ARGB } from '../utils/colorCodec';
import {
  CalDavTodoItem,
  pullCalDavVtodos,
  pushCalDavRoutines,
  testCalDavConnection,
} from './calDavSyncAdapter';
import {
  getCurrentAuthorIdentity,
  getCurrentGoogleUser,
  pullGoogleCloudSnapshot,
  pushMergedGoogleCloudSnapshot,
} from './googleCloudSyncAdapter';
import { exportSnapshot, mergeSnapshot } from './syncSnapshotStore';
import {
  FolderSyncResult,
  initialFolderSyncState,
  runFolderSync,
} from './folderSyncEngine';
import { FileSystemSyncFolder, folderPermission } from './fileSystemSyncFolder';
import { loadSyncFolderHandle } from './syncFolderHandleStore';
import {
  DavConnectionConfig,
  MergeStats,
} from './syncTypes';
import {
  pullWebDavSnapshot,
  pushWebDavSnapshot,
  testWebDavConnection,
} from './webDavSyncAdapter';

export function buildDavConfig(db: CadenceDatabaseState): DavConnectionConfig {
  return {
    serverUrl: db.settings.davServerUrl,
    username: db.settings.davUsername,
    password: db.settings.davPassword,
    webDavRemotePath: db.settings.davRemotePath,
    calDavCollectionUrl: db.settings.calDavCollectionUrl,
    allowInsecureHttp: db.settings.davAllowInsecureHttp,
  };
}

export async function testDavServer(
  provider: 'WEBDAV' | 'CALDAV',
  config: DavConnectionConfig,
): Promise<string> {
  return provider === 'WEBDAV'
    ? testWebDavConnection(config)
    : testCalDavConnection(config);
}

function formatSyncSummary(providerName: string, merge: MergeStats, pushed: number): string {
  const pulled = merge.insertedCount + merge.updatedCount + merge.deletedCount;
  if (pulled === 0 && pushed === 0) return `${providerName} is up to date`;
  if (pulled > 0 && pushed > 0) return `${providerName} synced (${pulled} pulled, ${pushed} pushed)`;
  if (pulled > 0) return `${providerName} pulled ${pulled} update${pulled === 1 ? '' : 's'}`;
  return `${providerName} pushed ${pushed} item${pushed === 1 ? '' : 's'}`;
}

function mergeCalDavItemsIntoDb(
  db: CadenceDatabaseState,
  remoteTodos: CalDavTodoItem[],
  nowMillis = Date.now(),
): { state: CadenceDatabaseState; stats: MergeStats } {
  if (remoteTodos.length === 0) {
    return { state: db, stats: { insertedCount: 0, updatedCount: 0, deletedCount: 0 } };
  }

  let current = db;
  let inserted = 0;
  let updated = 0;
  const tombsByUuid = new Map(current.tombstones.map((t) => [t.syncUuid, t]));
  const fallbackProfileId =
    current.profiles.find((p) => p.id === current.settings.activeProfileId)?.id ??
    current.profiles[0]?.id ??
    1;

  for (const item of remoteTodos) {
    const tomb = tombsByUuid.get(item.syncUuid);
    if (tomb && tomb.deletedAtMillis >= item.lastModifiedMillis) continue;

    const local = current.routines.find((r) => r.syncUuid === item.syncUuid);
    if (!local) {
      const matchedProfile = current.profiles.find(
        (p) => item.profileName && p.name.toLowerCase() === item.profileName.toLowerCase(),
      );
      const targetProfileId = matchedProfile?.id ?? fallbackProfileId;
      let cursor = current.nextId;
      const newRoutine = {
        id: cursor++,
        profileId: targetProfileId,
        name: item.summary,
        notes: item.description,
        iconKey: item.iconKey ?? 'schedule',
        colorArgb: item.colorArgb ?? DEFAULT_SAGE_COLOR_ARGB,
        ruleType: item.ruleType ?? ('AFTER_COMPLETION' as const),
        setTimes: item.setTimes,
        intervalMinutes: Math.max(1, item.intervalMinutes ?? 180),
        loopWindowStartMinutes: 7 * 60,
        loopWindowEndMinutes: 21 * 60,
        dependsOnRoutineId: null,
        dependencyDelayMinutes: 0,
        reminderEnabled: true,
        alertQuality: item.alertQuality ?? ('STANDARD_NOTIFICATION' as const),
        reminderOffsetMinutes: 0,
        customReminderText: '',
        isActive: item.isActive ?? item.status !== 'CANCELLED',
        nextDueAtMillis: item.dueAtMillis,
        lastLoggedAtMillis: item.completedAtMillis,
        snoozedUntilMillis: null,
        createdAtMillis: nowMillis,
        syncUuid: item.syncUuid || generateUuid(),
        updatedAtMillis: Math.max(item.lastModifiedMillis, nowMillis),
      };
      current = {
        ...current,
        nextId: cursor,
        routines: [...current.routines, newRoutine],
      };
      inserted++;
    } else if (item.lastModifiedMillis > local.updatedAtMillis) {
      if (
        item.status === 'COMPLETED' &&
        item.completedAtMillis != null &&
        item.completedAtMillis > (local.lastLoggedAtMillis ?? 0) + 1000
      ) {
        const logged = applyLogRoutine(
          current,
          local.id,
          'Completed via CalDAV',
          item.completedAtMillis,
          getCurrentAuthorIdentity(),
          nowMillis,
        );
        current = logged.state;
        updated++;
      } else {
        current = {
          ...current,
          routines: current.routines.map((r) =>
            r.id === local.id
              ? {
                  ...r,
                  name: item.summary,
                  notes: item.description,
                  isActive: item.isActive ?? item.status !== 'CANCELLED',
                  nextDueAtMillis: item.dueAtMillis ?? r.nextDueAtMillis,
                  updatedAtMillis: item.lastModifiedMillis,
                }
              : r,
          ),
        };
        updated++;
      }
    }
  }

  return {
    state: current,
    stats: { insertedCount: inserted, updatedCount: updated, deletedCount: 0 },
  };
}

export async function runSyncCycle(
  getLatestDb: () => CadenceDatabaseState,
): Promise<{ nextDb: CadenceDatabaseState; message: string; timestampMillis: number }> {
  const initialDb = getLatestDb();
  const provider = initialDb.settings.syncProvider;
  const now = Date.now();

  if (provider === 'LOCAL') {
    return {
      nextDb: initialDb,
      message: 'Local-only mode active (no remote server)',
      timestampMillis: now,
    };
  }

  if (provider === 'GOOGLE_CLOUD') {
    if (!getCurrentGoogleUser()) {
      throw new Error('Sign in with Google to sync with Google Cloud.');
    }
    const remote = await pullGoogleCloudSnapshot();
    const { state: mergedDb, stats } = mergeSnapshot(getLatestDb(), remote, false);
    const localAfterMerge = exportSnapshot(mergedDb, false);
    const pushed = await pushMergedGoogleCloudSnapshot(localAfterMerge, remote);
    const message = formatSyncSummary('Google Cloud', stats, pushed);
    return {
      nextDb: {
        ...mergedDb,
        settings: {
          ...mergedDb.settings,
          lastSyncMillis: now,
          lastSyncStatus: message,
          lastSyncError: null,
        },
      },
      message,
      timestampMillis: now,
    };
  }

  if (provider === 'FOLDER') {
    return runFolderSyncCycle(getLatestDb, now);
  }

  if (provider === 'WEBDAV') {
    const config = buildDavConfig(initialDb);
    const pullRes = await pullWebDavSnapshot(config);
    let workingDb = getLatestDb();
    let mergeStats: MergeStats = { insertedCount: 0, updatedCount: 0, deletedCount: 0 };
    if (pullRes.snapshot) {
      const res = mergeSnapshot(workingDb, pullRes.snapshot, false);
      workingDb = res.state;
      mergeStats = res.stats;
    }
    const toPush = exportSnapshot(workingDb, true);
    const newEtag = await pushWebDavSnapshot(config, toPush);
    const message = pullRes.snapshot
      ? formatSyncSummary('WebDAV', mergeStats, toPush.routines.length)
      : `Uploaded initial backup to WebDAV (${toPush.routines.length} routines)`;

    return {
      nextDb: {
        ...workingDb,
        settings: {
          ...workingDb.settings,
          davLastEtag: newEtag ?? workingDb.settings.davLastEtag,
          lastSyncMillis: now,
          lastSyncStatus: message,
          lastSyncError: null,
        },
      },
      message,
      timestampMillis: now,
    };
  }

  // CALDAV
  const config = buildDavConfig(initialDb);
  const remoteTodos = await pullCalDavVtodos(config);
  const { state: mergedDb, stats } = mergeCalDavItemsIntoDb(getLatestDb(), remoteTodos, now);
  const tagById = new Map(mergedDb.tags.map((t) => [t.id, t]));
  const profileNamesById = new Map(mergedDb.profiles.map((p) => [p.id, p.name]));
  const routinesWithTags = mergedDb.routines.map((r) => ({
    routine: r,
    tags: mergedDb.crossRefs
      .filter((cr) => cr.routineId === r.id)
      .map((cr) => tagById.get(cr.tagId))
      .filter((t): t is NonNullable<typeof t> => Boolean(t)),
  }));
  const pushed = await pushCalDavRoutines(
    config,
    routinesWithTags,
    profileNamesById,
    mergedDb.tombstones,
  );
  const message = formatSyncSummary('CalDAV', stats, pushed);
  return {
    nextDb: {
      ...mergedDb,
      settings: {
        ...mergedDb.settings,
        lastSyncMillis: now,
        lastSyncStatus: message,
        lastSyncError: null,
      },
    },
    message,
    timestampMillis: now,
  };
}

/** Thrown when the browser needs the user to allow access to the sync folder again. */
export class FolderAccessNeededError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'FolderAccessNeededError';
  }
}

function formatFolderSyncSummary(result: FolderSyncResult): string {
  const parts: string[] = [];
  const n = result.otherDeviceCount;
  parts.push(n === 0 ? 'No other devices in the folder yet' : n === 1 ? 'Synced with 1 other device' : `Synced with ${n} other devices`);
  const changes =
    result.mergeStats.insertedCount + result.mergeStats.updatedCount + result.mergeStats.deletedCount;
  if (changes > 0) parts.push(`${changes} changes merged`);
  if (result.archived.length > 0) parts.push(`resolved ${result.archived.length} conflicted copy(ies)`);
  if (result.skipped.length > 0) {
    parts.push(`${result.skipped.length} file(s) still syncing or from a newer Cadence`);
  }
  if (result.deviceIdChanged) parts.push('this browser now has a new sync ID');
  return parts.join(' · ');
}

async function runFolderSyncCycle(
  getLatestDb: () => CadenceDatabaseState,
  now: number,
): Promise<{ nextDb: CadenceDatabaseState; message: string; timestampMillis: number }> {
  const handle = await loadSyncFolderHandle();
  if (!handle) {
    throw new FolderAccessNeededError('Choose a folder to sync with.');
  }
  if ((await folderPermission(handle)) !== 'granted') {
    throw new FolderAccessNeededError(`Allow access to “${handle.name}” again to keep syncing.`);
  }

  const start = getLatestDb();
  let workingDb = start;
  const previous = start.settings.folderSyncState ?? initialFolderSyncState(start.settings.deviceId);
  const result = await runFolderSync(new FileSystemSyncFolder(handle), previous, {
    // Same as WebDAV: share settings in the file, but don't apply other devices' settings.
    exportLocal: () => exportSnapshot(workingDb, true),
    applyRemote: (snapshot) => {
      const merged = mergeSnapshot(workingDb, snapshot, false);
      workingDb = merged.state;
      return merged.stats;
    },
    newDeviceId: () => generateUuid(),
    nowMillis: () => now,
  });

  // Edits made while the folder was being read are kept: the merged result is applied to
  // whatever the latest local state is now.
  const latest = getLatestDb();
  const base = latest === start ? workingDb : mergeSnapshot(latest, exportSnapshot(workingDb, false), false).state;
  const message = formatFolderSyncSummary(result);
  return {
    nextDb: {
      ...base,
      settings: {
        ...base.settings,
        deviceId: result.state.deviceId,
        folderSyncState: result.state,
        syncFolderName: handle.name,
        lastSyncMillis: now,
        lastSyncStatus: message,
        lastSyncError: null,
      },
    },
    message,
    timestampMillis: now,
  };
}
