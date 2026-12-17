import type { FolderSyncState } from '../sync/folderSyncEngine';
import type { SetTimesConfig, SetTimesStatus } from '../engine/setTimesSchedule';
export type ThemePreference = 'SYSTEM' | 'LIGHT' | 'DARK';

export type ScheduleRuleType =
  | 'AFTER_COMPLETION'
  | 'DAILY_LOOP'
  | 'AFTER_DEPENDENCY'
  | 'MANUAL_ONLY'
  | 'SET_TIMES';

export type AlertQuality =
  | 'SILENT_NOTIFICATION'
  | 'STANDARD_NOTIFICATION'
  | 'ALARM';

export type SyncEntityType = 'PROFILE' | 'ROUTINE' | 'TAG' | 'EVENT_LOG';

export type FocusPackKey =
  | 'BABY_PARENTING'
  | 'WORK_FOCUS'
  | 'FITNESS_HEALTH'
  | 'HOME_PETS'
  | 'MEDS_WELLNESS';

/** None: instant. Snappy: about 150-200 ms. Graceful: about 300-450 ms. Auto: follows Reduce motion. */
export type AnimationStyle = 'AUTO' | 'NONE' | 'SNAPPY' | 'GRACEFUL';

export type SyncProvider = 'LOCAL' | 'GOOGLE_CLOUD' | 'WEBDAV' | 'CALDAV' | 'FOLDER';

export type RestoreMode = 'MERGE_LATEST_WINS' | 'REPLACE_ALL';

export type RoutineUrgency =
  | 'OVERDUE'
  | 'DUE_SOON'
  | 'ON_TRACK'
  | 'WAITING_DEPENDENCY'
  | 'ON_DEMAND'
  | 'PAUSED';

export interface Profile {
  id: number;
  name: string;
  iconKey: string;
  colorArgb: number;
  packKey: string | null;
  createdAtMillis: number;
  syncUuid: string;
  updatedAtMillis: number;
  isShared: boolean;
  ownerUid: string | null;
  inviteCode: string | null;
  /** When the current invite code stops working (owner-facing; enforced by the rules). */
  inviteExpiresAtMillis?: number | null;
  memberUids: string[];
  memberNames: Record<string, string>;
}

export interface Tag {
  id: number;
  profileId: number;
  name: string;
  colorArgb: number;
  iconKey: string;
  syncUuid: string;
  updatedAtMillis: number;
}

export interface Routine {
  id: number;
  profileId: number;
  name: string;
  notes: string;
  iconKey: string;
  colorArgb: number;
  ruleType: ScheduleRuleType;
  intervalMinutes: number;
  loopWindowStartMinutes: number;
  loopWindowEndMinutes: number;
  dependsOnRoutineId: number | null;
  dependencyDelayMinutes: number;
  reminderEnabled: boolean;
  alertQuality: AlertQuality;
  reminderOffsetMinutes: number;
  customReminderText: string;
  isActive: boolean;
  nextDueAtMillis: number | null;
  lastLoggedAtMillis: number | null;
  snoozedUntilMillis: number | null;
  createdAtMillis: number;
  syncUuid: string;
  updatedAtMillis: number;
  /** The schedule for SET_TIMES routines (docs/scheduled-times.md). */
  setTimes?: SetTimesConfig | null;
}

export interface RoutineTagCrossRef {
  routineId: number;
  tagId: number;
}

export interface EventLog {
  id: number;
  profileId: number;
  routineId: number | null;
  routineNameSnapshot: string;
  routineIconSnapshot: string;
  routineColorArgb: number;
  loggedAtMillis: number;
  elapsedSincePreviousMillis: number | null;
  triggeredByRoutineName: string | null;
  triggeredDownstreamNames: string;
  tagIdsCsv: string;
  note: string;
  loggedByUid: string | null;
  loggedByName: string | null;
  syncUuid: string;
  updatedAtMillis: number;
}

export interface SyncTombstone {
  syncUuid: string;
  entityType: SyncEntityType;
  deletedAtMillis: number;
}

export interface UserSettings {
  themePreference: ThemePreference;
  useDynamicColor: boolean;
  notificationsEnabled: boolean;
  defaultLeadMinutes: number;
  defaultSnoozeMinutes: number;
  quietHoursEnabled: boolean;
  quietStartMinutes: number;
  quietEndMinutes: number;
  use24HourFormat: boolean;
  /** This device's motion setting (not synced: Auto follows each device's own system setting). */
  animationStyle: AnimationStyle;
  showSecondsInTimers: boolean;
  hasCompletedOnboarding: boolean;
  selectedFocusPacks: string[];
  activeProfileId: number;
  syncProvider: SyncProvider;
  autoSyncEnabled: boolean;
  deviceId: string;
  lastSyncMillis: number | null;
  lastSyncStatus: string;
  lastSyncError: string | null;
  /** Technical details for "Copy Error Details", when the last error has any. */
  lastSyncErrorDetails?: string | null;
  lastBackupMillis: number | null;
  davServerUrl: string;
  davUsername: string;
  davPassword: string;
  davRemotePath: string;
  calDavCollectionUrl: string;
  davAllowInsecureHttp: boolean;
  davLastEtag: string | null;
  /** Name of the folder picked for folder sync (its handle lives in IndexedDB). */
  syncFolderName: string;
  /** Folder sync engine state for this device and folder. */
  folderSyncState: FolderSyncState | null;
  /** Schedule suggestions hidden with "Not now": key → when that ends. This device only. */
  dismissedSuggestions: Record<string, number>;
  /** When this device last changed each routine's schedule (by sync UUID), for the suggestion cooldown. */
  scheduleEditedAt: Record<string, number>;
}

export interface RoutineItemUi {
  routine: Routine;
  tags: Tag[];
  dependsOnRoutine: Routine | null;
  downstreamRoutines: Routine[];
  urgency: RoutineUrgency;
  progressFraction: number;
  effectiveDueMillis: number | null;
  todayCount: number;
  isActiveTimer: boolean;
  /** Slots, missed tally and the current slot, for At Set Times routines. */
  setTimesStatus: SetTimesStatus | null;
}

export interface ProfileSummaryUi {
  profile: Profile;
  routineCount: number;
  activeTimerCount: number;
  dueCount: number;
}

export interface TagWithStatsUi {
  tag: Tag;
  routineCount: number;
  todayLogCount: number;
  totalLogCount: number;
  activeTimerCount: number;
  lastLoggedAtMillis: number | null;
}

export interface RoutineSummaryRow {
  routineId: number | null;
  name: string;
  colorArgb: number;
  iconKey: string;
  count: number;
  avgIntervalMinutes: number | null;
}

export interface TagSummaryRow {
  tag: Tag;
  count: number;
}

export interface AuthorIdentity {
  uid: string;
  displayName: string;
}

export interface GoogleUserSummary {
  uid: string;
  email: string | null;
  displayName: string | null;
}

export interface CadenceDatabaseState {
  nextId: number;
  profiles: Profile[];
  tags: Tag[];
  routines: Routine[];
  crossRefs: RoutineTagCrossRef[];
  eventLogs: EventLog[];
  tombstones: SyncTombstone[];
  settings: UserSettings;
}

export function generateUuid(): string {
  if (typeof globalThis.crypto !== 'undefined' && typeof globalThis.crypto.randomUUID === 'function') {
    return globalThis.crypto.randomUUID();
  }
  const s4 = () => Math.floor((1 + Math.random()) * 0x10000).toString(16).substring(1);
  return `${s4()}${s4()}-${s4()}-4${s4().slice(1)}-${((8 + Math.floor(Math.random() * 4)).toString(16))}${s4().slice(1)}-${s4()}${s4()}${s4()}`;
}

export function defaultUserSettings(): UserSettings {
  return {
    themePreference: 'SYSTEM',
    useDynamicColor: false,
    notificationsEnabled: true,
    defaultLeadMinutes: 0,
    defaultSnoozeMinutes: 15,
    quietHoursEnabled: false,
    quietStartMinutes: 22 * 60,
    quietEndMinutes: 7 * 60,
    use24HourFormat: false,
    animationStyle: 'AUTO',
    showSecondsInTimers: true,
    hasCompletedOnboarding: false,
    selectedFocusPacks: [],
    activeProfileId: 0,
    syncProvider: 'LOCAL',
    autoSyncEnabled: true,
    deviceId: generateUuid(),
    lastSyncMillis: null,
    lastSyncStatus: 'Not synced yet',
    lastSyncError: null,
    lastBackupMillis: null,
    davServerUrl: '',
    davUsername: '',
    davPassword: '',
    davRemotePath: '/cadence/cadence-sync.json',
    calDavCollectionUrl: '',
    davAllowInsecureHttp: false,
    davLastEtag: null,
    syncFolderName: '',
    folderSyncState: null,
    dismissedSuggestions: {},
    scheduleEditedAt: {},
  };
}
