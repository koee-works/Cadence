import type { SetTimesConfig } from '../engine/setTimesSchedule';
import {
  AlertQuality,
  ScheduleRuleType,
  SyncEntityType,
  SyncProvider,
} from '../models/types';

// 2: routines can use the SET_TIMES rule and carry a `setTimes` schedule. Exports say 2 only
// when a routine uses it; older apps skip those files instead of dropping the schedule.
export const CURRENT_BACKUP_SCHEMA_VERSION = 2;

export interface DavConnectionConfig {
  serverUrl: string;
  username: string;
  password: string;
  webDavRemotePath: string;
  calDavCollectionUrl: string;
  allowInsecureHttp: boolean;
}

export interface PortableSettingsPayload {
  themePreference: string;
  useDynamicColor: boolean;
  notificationsEnabled: boolean;
  defaultLeadMinutes: number;
  defaultSnoozeMinutes: number;
  quietHoursEnabled: boolean;
  quietStartMinutes: number;
  quietEndMinutes: number;
  use24HourFormat: boolean;
  showSecondsInTimers: boolean;
  activeProfileSyncUuid: string | null;
}

export interface SyncProfileRecord {
  syncUuid: string;
  name: string;
  iconKey: string;
  colorArgb: number;
  packKey: string | null;
  createdAtMillis: number;
  updatedAtMillis: number;
  isShared: boolean;
  ownerUid: string | null;
  inviteCode: string | null;
  /** When the current invite code stops working (owner-facing; enforced by the rules). */
  inviteExpiresAtMillis?: number | null;
  memberUids: string[];
  memberNames: Record<string, string>;
}

export interface SyncTagRecord {
  syncUuid: string;
  profileSyncUuid: string;
  name: string;
  colorArgb: number;
  iconKey: string;
  updatedAtMillis: number;
}

export interface SyncRoutineRecord {
  syncUuid: string;
  profileSyncUuid: string;
  name: string;
  notes: string;
  iconKey: string;
  colorArgb: number;
  ruleType: ScheduleRuleType;
  intervalMinutes: number;
  loopWindowStartMinutes: number;
  loopWindowEndMinutes: number;
  dependsOnSyncUuid: string | null;
  dependencyDelayMinutes: number;
  reminderEnabled: boolean;
  alertQuality: AlertQuality;
  reminderOffsetMinutes: number;
  customReminderText: string;
  isActive: boolean;
  nextDueAtMillis: number | null;
  lastLoggedAtMillis: number | null;
  snoozedUntilMillis: number | null;
  tagSyncUuids: string[];
  createdAtMillis: number;
  updatedAtMillis: number;
  /** The schedule for SET_TIMES routines. */
  setTimes?: SetTimesConfig | null;
}

export interface SyncEventLogRecord {
  syncUuid: string;
  profileSyncUuid: string;
  routineSyncUuid: string | null;
  routineNameSnapshot: string;
  routineIconSnapshot: string;
  routineColorArgb: number;
  loggedAtMillis: number;
  elapsedSincePreviousMillis: number | null;
  triggeredByRoutineName: string | null;
  triggeredDownstreamNames: string;
  tagSyncUuidsCsv: string;
  note: string;
  loggedByUid: string | null;
  loggedByName: string | null;
  updatedAtMillis: number;
}

export interface SyncTombstoneRecord {
  syncUuid: string;
  entityType: SyncEntityType;
  deletedAtMillis: number;
}

export interface CadenceSyncSnapshot {
  schemaVersion: number;
  exportedAtMillis: number;
  deviceId: string;
  settings: PortableSettingsPayload | null;
  profiles: SyncProfileRecord[];
  tags: SyncTagRecord[];
  routines: SyncRoutineRecord[];
  eventLogs: SyncEventLogRecord[];
  tombstones: SyncTombstoneRecord[];
}

export interface BackupPreview {
  displayName: string;
  schemaVersion: number;
  exportedAtMillis: number;
  profileCount: number;
  routineCount: number;
  tagCount: number;
  logCount: number;
  snapshot: CadenceSyncSnapshot;
}

export interface MergeStats {
  insertedCount: number;
  updatedCount: number;
  deletedCount: number;
}

export type SyncOperationState =
  | { kind: 'idle' }
  | { kind: 'syncing' }
  | { kind: 'success'; message: string; timestampMillis: number }
  | { kind: 'error'; message: string };

export type DavTestState =
  | { kind: 'idle' }
  | { kind: 'testing' }
  | { kind: 'success'; message: string }
  | { kind: 'failure'; message: string };

export const SYNC_PROVIDER_META: Record<SyncProvider, { label: string; subtitle: string }> = {
  LOCAL: {
    label: 'Local Only',
    subtitle: 'Default — all routines & history stay in this browser',
  },
  GOOGLE_CLOUD: {
    label: 'Google Cloud',
    subtitle: 'Sync across devices using Google Sign-In',
  },
  WEBDAV: {
    label: 'WebDAV / Nextcloud',
    subtitle: 'Sync JSON snapshots to your DAV server',
  },
  CALDAV: {
    label: 'CalDAV Server',
    subtitle: 'Sync due routines as iCalendar tasks (VTODO)',
  },
  FOLDER: {
    label: 'Synced Folder',
    subtitle: 'Use a folder kept in sync by Dropbox, OneDrive, iCloud Drive, or similar',
  },
};

export interface FirebaseWebConfigOverride {
  apiKey: string;
  appId: string;
  authDomain: string;
  projectId: string;
  storageBucket: string;
  messagingSenderId: string;
}
