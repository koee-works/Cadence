import type { TimeSuggestion } from '../engine/scheduleSuggestions';
import { suggestionTarget } from '../components/ScheduleSuggestionCard';
import { evaluateRoutineSetTimes } from '../engine/setTimesSchedule';
import React, {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import {
  computeProgressFraction,
  evaluateUrgency,
  urgencyRank,
} from '../engine/scheduleEngine';
import {
  CadenceDatabaseState,
  EventLog,
  FocusPackKey,
  GoogleUserSummary,
  Profile,
  ProfileSummaryUi,
  RestoreMode,
  RoutineItemUi,
  RoutineSummaryRow,
  AnimationStyle,
  SyncProvider,
  Tag,
  TagSummaryRow,
  TagWithStatsUi,
  ThemePreference,
  UserSettings,
} from '../models/types';
import { FOCUS_PACK_BY_KEY } from '../models/focusPacks';
import {
  checkAndDispatchDueReminders,
  stopAlarmTone,
  requestBrowserNotificationPermission,
  sendTestAlertNotification,
} from '../notifications/browserAlerts';
import {
  CADENCE_DB_STORAGE_KEY,
  SaveRoutineInput,
  applyAddFocusPackAsProfile,
  applyCompleteOnboarding,
  applyCreateProfile,
  applyDeleteLog,
  applyDeleteProfile,
  applyDeleteRoutine,
  applyDeleteTag,
  applyLeaveSharedProfileLocally,
  applyLogRoutine,
  applySaveRoutine,
  applySaveTag,
  applySnoozeRoutine,
  applyToggleRoutineActive,
  applyResetSetTimesTally,
  applySuggestion,
  applyDismissSuggestion,
  applyShowSuggestionsAgain,
  refreshSetTimesDue,
  applyUpdateLogEntry,
  applyUpdateProfile,
  loadDatabaseState,
  saveDatabaseState,
} from '../storage/localDb';
import { buildBackupPreview, encodeBackupJson } from '../sync/backupJsonCodec';
import {
  enableSharingForProfileRemote,
  getCurrentAuthorIdentity,
  getCurrentGoogleUser,
  joinSharedProfileByCodeRemote,
  leaveSharedProfileRemote,
  signInWithGooglePopup,
  signOutGoogleWeb,
  subscribeGoogleAuthState,
  subscribeSharedProfilesSignals,
} from '../sync/googleCloudSyncAdapter';
import { FolderAccessNeededError, runSyncCycle, testDavServer } from '../sync/syncCoordinator';
import {
  folderPermission,
  isFolderSyncSupported,
  pickSyncFolder,
  requestFolderPermission,
} from '../sync/fileSystemSyncFolder';
import { loadSyncFolderHandle, saveSyncFolderHandle } from '../sync/syncFolderHandleStore';
import { exportSnapshot, mergeSnapshot, replaceWithSnapshot } from '../sync/syncSnapshotStore';
import {
  BackupPreview,
  DavConnectionConfig,
  DavTestState,
  SYNC_PROVIDER_META,
  SyncOperationState,
} from '../sync/syncTypes';
import { dayRangeMillis } from '../utils/timeFormatters';

export interface CadenceUiState {
  nowMillis: number;
  profiles: ProfileSummaryUi[];
  activeProfile: Profile | null;
  routines: RoutineItemUi[];
  tags: Tag[];
  tagsWithStats: TagWithStatsUi[];
  selectedDashboardTagId: number | null;
  selectedDayOffset: number;
  dayLogs: EventLog[];
  allLogs: EventLog[];
  dayRoutineSummary: RoutineSummaryRow[];
  dayTagSummary: TagSummaryRow[];
  settings: UserSettings;
  bannerMessage: string | null;
  syncOperationState: SyncOperationState;
  davTestState: DavTestState;
  backupPreview: BackupPreview | null;
  googleAccountEmail: string | null;
  currentUserUid: string | null;
  isGoogleSignedIn: boolean;
  /** Folder sync availability in this browser and for the stored folder. */
  folderAccess: FolderAccess;
}

export type FolderAccess = 'unsupported' | 'none' | 'granted' | 'needs-permission';

interface CadenceStoreActions {
  completeOnboarding: (packs: FocusPackKey[]) => void;
  reopenOnboarding: () => void;
  addFocusPackAsProfile: (pack: FocusPackKey) => void;
  switchProfile: (profileId: number) => void;
  createProfile: (
    name: string,
    iconKey: string,
    colorArgb: number,
    starterPack: FocusPackKey | null,
  ) => void;
  updateProfile: (profile: Profile) => void;
  deleteProfile: (profileId: number) => void;
  enableProfileSharing: (profileId: number, regenerateCode?: boolean) => Promise<void>;
  joinSharedProfile: (inviteCode: string) => Promise<void>;
  leaveSharedProfile: (profileId: number) => Promise<void>;
  logRoutine: (routineId: number, note?: string, loggedAtMillis?: number) => void;
  snoozeRoutine: (routineId: number, snoozeMinutes?: number) => void;
  resetSetTimesTally: (routineId: number) => void;
  applySuggestion: (routineId: number, suggestion: TimeSuggestion) => void;
  dismissSuggestion: (key: string) => void;
  showSuggestionsAgain: (keys: string[]) => void;
  saveRoutine: (input: SaveRoutineInput) => number;
  toggleRoutineActive: (routineId: number, active: boolean) => void;
  deleteRoutine: (routineId: number) => void;
  saveTag: (tagId: number | null, name: string, colorArgb: number, iconKey: string) => void;
  deleteTag: (tagId: number) => void;
  selectDashboardTag: (tagId: number | null) => void;
  setSelectedDayOffset: (offset: number) => void;
  updateLogEntry: (logId: number, newLoggedAtMillis: number, newNote: string) => void;
  deleteLog: (logId: number) => void;
  setThemePreference: (pref: ThemePreference) => void;
  setNotificationsEnabled: (enabled: boolean) => void;
  setDefaultLeadMinutes: (minutes: number) => void;
  setDefaultSnoozeMinutes: (minutes: number) => void;
  setQuietHoursEnabled: (enabled: boolean) => void;
  setQuietStartMinutes: (minutes: number) => void;
  setQuietEndMinutes: (minutes: number) => void;
  setUse24HourFormat: (enabled: boolean) => void;
  setShowSecondsInTimers: (enabled: boolean) => void;
  setAnimationStyle: (style: AnimationStyle) => void;
  requestNotificationAccess: () => Promise<void>;
  triggerTestAlert: (quality: 'SILENT_NOTIFICATION' | 'STANDARD_NOTIFICATION' | 'ALARM') => void;
  selectSyncProvider: (provider: SyncProvider) => void;
  setAutoSyncEnabled: (enabled: boolean) => void;
  /** Opens the folder picker (call from a click) and starts folder sync. */
  chooseSyncFolder: () => Promise<void>;
  /** Asks the browser for access to the stored folder again (call from a click). */
  reconnectSyncFolder: () => Promise<void>;
  syncNow: (isBackground?: boolean) => Promise<void>;
  signInGoogle: () => Promise<void>;
  signOutGoogle: () => Promise<void>;
  testDavConnection: (provider: 'WEBDAV' | 'CALDAV', config: DavConnectionConfig) => Promise<void>;
  clearDavTestState: () => void;
  saveDavConfigAndEnable: (provider: 'WEBDAV' | 'CALDAV', config: DavConnectionConfig) => void;
  exportBackupDownload: () => void;
  loadBackupPreviewFile: (file: File) => Promise<void>;
  confirmRestoreBackup: (mode: RestoreMode) => void;
  dismissBackupPreview: () => void;
  dismissBanner: () => void;
  showBanner: (message: string) => void;
}

export interface CadenceContextValue {
  uiState: CadenceUiState;
  actions: CadenceStoreActions;
  db: CadenceDatabaseState;
}

const CadenceContext = createContext<CadenceContextValue | null>(null);

export const CadenceProvider: React.FC<{
  children: React.ReactNode;
  onNavigateToRoutine?: (routineId: number) => void;
}> = ({ children, onNavigateToRoutine }) => {
  const [db, setDb] = useState<CadenceDatabaseState>(() => loadDatabaseState());
  const dbRef = useRef<CadenceDatabaseState>(db);
  const [nowMillis, setNowMillis] = useState<number>(() => Date.now());
  const [selectedDashboardTagId, setSelectedDashboardTagId] = useState<number | null>(null);
  const [selectedDayOffset, setSelectedDayOffsetState] = useState<number>(0);
  const [bannerMessage, setBannerMessage] = useState<string | null>(null);
  const [syncOperationState, setSyncOperationState] = useState<SyncOperationState>({
    kind: 'idle',
  });
  const [davTestState, setDavTestState] = useState<DavTestState>({ kind: 'idle' });
  const [backupPreview, setBackupPreview] = useState<BackupPreview | null>(null);
  const [googleUser, setGoogleUser] = useState<GoogleUserSummary | null>(() =>
    getCurrentGoogleUser(),
  );

  const [folderAccess, setFolderAccess] = useState<FolderAccess>(() =>
    isFolderSyncSupported() ? 'none' : 'unsupported',
  );
  const folderAccessRef = useRef<FolderAccess>(folderAccess);
  // Kept in memory so "Allow Access" can ask for permission straight from the click.
  const folderHandleRef = useRef<FileSystemDirectoryHandle | null>(null);

  const refreshFolderAccess = useCallback(async (): Promise<FolderAccess> => {
    let next: FolderAccess;
    if (!isFolderSyncSupported()) {
      next = 'unsupported';
    } else {
      const handle = await loadSyncFolderHandle();
      folderHandleRef.current = handle;
      if (!handle) next = 'none';
      else next = (await folderPermission(handle)) === 'granted' ? 'granted' : 'needs-permission';
    }
    folderAccessRef.current = next;
    setFolderAccess(next);
    return next;
  }, []);

  useEffect(() => {
    void refreshFolderAccess();
  }, [refreshFolderAccess]);

  const syncBusyRef = useRef(false);
  const autoSyncTimerRef = useRef<number | null>(null);
  const realtimeTimerRef = useRef<number | null>(null);
  const bannerTimerRef = useRef<number | null>(null);

  const commitDb = useCallback((updater: (prev: CadenceDatabaseState) => CadenceDatabaseState) => {
    setDb((prev) => {
      const next = refreshSetTimesDue(updater(prev));
      dbRef.current = next;
      saveDatabaseState(next);
      return next;
    });
  }, []);

  const showBanner = useCallback((msg: string) => {
    setBannerMessage(msg);
    if (bannerTimerRef.current != null) {
      window.clearTimeout(bannerTimerRef.current);
    }
    bannerTimerRef.current = window.setTimeout(() => {
      setBannerMessage((cur) => (cur === msg ? null : cur));
    }, 4500);
  }, []);

  const dismissBanner = useCallback(() => {
    setBannerMessage(null);
  }, []);

  // Theme application
  useEffect(() => {
    const pref = db.settings.themePreference;
    const applyTheme = () => {
      const systemDark =
        typeof window !== 'undefined' &&
        window.matchMedia('(prefers-color-scheme: dark)').matches;
      const dark = pref === 'DARK' || (pref === 'SYSTEM' && systemDark);
      document.documentElement.dataset.theme = dark ? 'dark' : 'light';
    };
    applyTheme();
    if (pref === 'SYSTEM' && typeof window !== 'undefined') {
      const mq = window.matchMedia('(prefers-color-scheme: dark)');
      mq.addEventListener('change', applyTheme);
      return () => mq.removeEventListener('change', applyTheme);
    }
    return undefined;
  }, [db.settings.themePreference]);

  // Motion: every transition reads CSS variables set by data-motion on <html>.
  useEffect(() => {
    const style = db.settings.animationStyle ?? 'AUTO';
    const applyMotion = () => {
      const reduce =
        typeof window !== 'undefined' &&
        window.matchMedia('(prefers-reduced-motion: reduce)').matches;
      const resolved =
        style === 'AUTO' ? (reduce ? 'none' : 'snappy') : style.toLowerCase();
      document.documentElement.dataset.motion = resolved;
    };
    applyMotion();
    if (style === 'AUTO' && typeof window !== 'undefined') {
      const mq = window.matchMedia('(prefers-reduced-motion: reduce)');
      mq.addEventListener('change', applyMotion);
      return () => mq.removeEventListener('change', applyMotion);
    }
    return undefined;
  }, [db.settings.animationStyle]);

  // 1-second ticker & due notification check
  useEffect(() => {
    const id = window.setInterval(() => {
      const now = Date.now();
      setNowMillis(now);
      // At Set Times routines move on when a slot is missed, with no change to trigger it.
      if (dbRef.current.routines.some((r) => r.ruleType === 'SET_TIMES') && Math.floor(now / 1000) % 15 === 0) {
        if (refreshSetTimesDue(dbRef.current, now) !== dbRef.current) commitDb((prev) => prev);
      }
      const current = dbRef.current;
      if (current.settings.hasCompletedOnboarding) {
        checkAndDispatchDueReminders(
          current.routines,
          current.settings,
          now,
          onNavigateToRoutine,
          (title) => {
            showBanner(`Reminder: ${title}`);
          },
        );
      }
    }, 1000);
    return () => window.clearInterval(id);
  }, [commitDb, onNavigateToRoutine, showBanner]);

  // Taps on system notifications (public/notification-sw.js): Log Now, Snooze, or open the
  // routine. From an open window they arrive as a message; otherwise in the URL that opened it.
  const actionsRef = useRef<{ log: (id: number) => void; snooze: (id: number) => void } | null>(null);
  useEffect(() => {
    const handle = (action: string | null, routineId: number | null) => {
      if (routineId == null || !Number.isFinite(routineId)) return;
      stopAlarmTone();
      if (action === 'log') actionsRef.current?.log(routineId);
      else if (action === 'snooze') actionsRef.current?.snooze(routineId);
      else onNavigateToRoutine?.(routineId);
    };
    const params = new URLSearchParams(window.location.search);
    if (params.has('notification')) {
      const routine = params.get('routine');
      handle(params.get('notification'), routine == null ? null : Number(routine));
      params.delete('notification');
      params.delete('routine');
      const rest = params.toString();
      window.history.replaceState(null, '', window.location.pathname + (rest ? `?${rest}` : '') + window.location.hash);
    }
    if (!('serviceWorker' in navigator)) return undefined;
    const onMessage = (e: MessageEvent) => {
      const d = e.data as { type?: string; action?: string; routineId?: number } | null;
      if (d?.type === 'cadence-notification') handle(d.action ?? null, d.routineId ?? null);
    };
    navigator.serviceWorker.addEventListener('message', onMessage);
    return () => navigator.serviceWorker.removeEventListener('message', onMessage);
  }, [onNavigateToRoutine]);

  // Sync localStorage edits from sibling tabs
  useEffect(() => {
    const handleStorage = (e: StorageEvent) => {
      if (e.key === CADENCE_DB_STORAGE_KEY && e.newValue) {
        const refreshed = loadDatabaseState();
        dbRef.current = refreshed;
        setDb(refreshed);
      }
    };
    window.addEventListener('storage', handleStorage);
    return () => window.removeEventListener('storage', handleStorage);
  }, []);

  const syncNow = useCallback(
    async (isBackground = false) => {
      if (syncBusyRef.current) return;
      const current = dbRef.current;
      if (current.settings.syncProvider === 'LOCAL') {
        setSyncOperationState({ kind: 'idle' });
        if (!isBackground) {
          showBanner('Local-only mode active (no remote server)');
        }
        return;
      }

      syncBusyRef.current = true;
      setSyncOperationState({ kind: 'syncing' });
      try {
        const result = await runSyncCycle(() => dbRef.current);
        commitDb(() => result.nextDb);
        setSyncOperationState({
          kind: 'success',
          message: result.message,
          timestampMillis: result.timestampMillis,
        });
        if (!isBackground) {
          showBanner(result.message);
        }
      } catch (err) {
        const friendly = err instanceof Error ? err.message : 'Sync failed';
        const details = (err as { details?: string } | null)?.details ?? null;
        if (err instanceof FolderAccessNeededError) void refreshFolderAccess();
        commitDb((prev) => ({
          ...prev,
          settings: {
            ...prev.settings,
            lastSyncStatus: isBackground ? 'Auto-sync deferred' : 'Sync failed',
            lastSyncError: friendly,
            lastSyncErrorDetails: details,
          },
        }));
        setSyncOperationState({ kind: 'error', message: friendly });
        if (!isBackground) {
          showBanner(`Sync failed: ${friendly}`);
        }
      } finally {
        syncBusyRef.current = false;
      }
    },
    [commitDb, refreshFolderAccess, showBanner],
  );

  // Folder sync has no change notifications: check the folder when the tab comes back into
  // view and every minute while it's visible.
  useEffect(() => {
    const folderSyncDue = () => {
      const s = dbRef.current.settings;
      return (
        s.syncProvider === 'FOLDER' &&
        s.autoSyncEnabled &&
        folderAccessRef.current === 'granted' &&
        document.visibilityState === 'visible'
      );
    };
    const onVisible = () => {
      if (folderSyncDue()) void syncNow(true);
    };
    document.addEventListener('visibilitychange', onVisible);
    window.addEventListener('focus', onVisible);
    const timer = window.setInterval(onVisible, 60_000);
    return () => {
      document.removeEventListener('visibilitychange', onVisible);
      window.removeEventListener('focus', onVisible);
      window.clearInterval(timer);
    };
  }, [syncNow]);

  const scheduleAutoSync = useCallback(() => {
    if (autoSyncTimerRef.current != null) {
      window.clearTimeout(autoSyncTimerRef.current);
    }
    autoSyncTimerRef.current = window.setTimeout(() => {
      const s = dbRef.current.settings;
      if (!s.autoSyncEnabled || s.syncProvider === 'LOCAL') return;
      if (s.syncProvider === 'GOOGLE_CLOUD' && !getCurrentGoogleUser()) return;
      if (s.syncProvider === 'FOLDER' && folderAccessRef.current !== 'granted') return;
      void syncNow(true);
    }, 2500);
  }, [syncNow]);

  // Auth listener & real-time shared profile listener
  useEffect(() => {
    let unsubShared: (() => void) | null = null;
    const unsubAuth = subscribeGoogleAuthState((user) => {
      setGoogleUser(user);
      unsubShared?.();
      unsubShared = null;
      if (user) {
        unsubShared = subscribeSharedProfilesSignals(() => {
          if (realtimeTimerRef.current != null) {
            window.clearTimeout(realtimeTimerRef.current);
          }
          realtimeTimerRef.current = window.setTimeout(() => {
            const s = dbRef.current.settings;
            if (s.syncProvider === 'GOOGLE_CLOUD' && s.autoSyncEnabled) {
              void syncNow(true);
            }
          }, 1200);
        });
      }
    });
    return () => {
      unsubShared?.();
      unsubAuth();
    };
  }, [syncNow]);

  const actions: CadenceStoreActions = useMemo(
    () => ({
      completeOnboarding: (packs) => {
        commitDb((prev) => applyCompleteOnboarding(prev, packs, Date.now()));
        if (packs.length > 1) {
          showBanner(`Created ${packs.length} profiles`);
        } else if (packs.length === 1) {
          showBanner(`Created ${FOCUS_PACK_BY_KEY[packs[0]].title} profile`);
        }
        scheduleAutoSync();
      },
      reopenOnboarding: () => {
        commitDb((prev) => ({
          ...prev,
          settings: { ...prev.settings, hasCompletedOnboarding: false },
        }));
      },
      addFocusPackAsProfile: (pack) => {
        setSelectedDashboardTagId(null);
        commitDb((prev) => applyAddFocusPackAsProfile(prev, pack, Date.now()));
        showBanner(`Created ${FOCUS_PACK_BY_KEY[pack].title} profile`);
        scheduleAutoSync();
      },
      switchProfile: (profileId) => {
        setSelectedDashboardTagId(null);
        commitDb((prev) => {
          if (!prev.profiles.some((p) => p.id === profileId)) return prev;
          return {
            ...prev,
            settings: { ...prev.settings, activeProfileId: profileId },
          };
        });
      },
      createProfile: (name, iconKey, colorArgb, starterPack) => {
        setSelectedDashboardTagId(null);
        const packDef = starterPack ? FOCUS_PACK_BY_KEY[starterPack] : null;
        const cleanName = name.trim() || packDef?.title || 'New Profile';
        commitDb((prev) =>
          applyCreateProfile(prev, cleanName, iconKey, colorArgb, starterPack, Date.now()).state,
        );
        showBanner(`Created profile ${cleanName}`);
        scheduleAutoSync();
      },
      updateProfile: (profile) => {
        commitDb((prev) => applyUpdateProfile(prev, profile, Date.now()));
        showBanner(`Updated ${profile.name}`);
        scheduleAutoSync();
      },
      deleteProfile: (profileId) => {
        commitDb((prev) => applyDeleteProfile(prev, profileId, Date.now()));
        setSelectedDashboardTagId(null);
        showBanner('Profile removed');
        scheduleAutoSync();
      },
      enableProfileSharing: async (profileId, regenerateCode = false) => {
        if (!getCurrentGoogleUser()) {
          showBanner('Sign in with Google in Settings to share a profile.');
          return;
        }
        const current = dbRef.current;
        const localProfile = current.profiles.find((p) => p.id === profileId);
        if (!localProfile) {
          showBanner('Profile not found.');
          return;
        }
        try {
          const snapshot = exportSnapshot(current, false);
          const syncProfile = snapshot.profiles.find((p) => p.syncUuid === localProfile.syncUuid);
          if (!syncProfile) throw new Error('Profile snapshot unavailable.');
          const updatedRemote = await enableSharingForProfileRemote(
            syncProfile,
            snapshot,
            regenerateCode,
          );
          commitDb((prev) => ({
            ...prev,
            profiles: prev.profiles.map((p) =>
              p.syncUuid === updatedRemote.syncUuid
                ? {
                    ...p,
                    isShared: true,
                    ownerUid: updatedRemote.ownerUid,
                    inviteCode: updatedRemote.inviteCode,
                    inviteExpiresAtMillis: updatedRemote.inviteExpiresAtMillis ?? null,
                    memberUids: updatedRemote.memberUids,
                    memberNames: updatedRemote.memberNames,
                    updatedAtMillis: updatedRemote.updatedAtMillis,
                  }
                : p,
            ),
            settings: { ...prev.settings, syncProvider: 'GOOGLE_CLOUD' },
          }));
          showBanner(
            updatedRemote.inviteCode
              ? `Invite code ${updatedRemote.inviteCode} · works once, expires in 24 hours`
              : 'Sharing enabled',
          );
        } catch (err) {
          showBanner(err instanceof Error ? err.message : 'Unable to share profile');
        }
      },
      joinSharedProfile: async (inviteCode) => {
        if (!getCurrentGoogleUser()) {
          showBanner('Sign in with Google in Settings before joining a shared profile.');
          return;
        }
        setSelectedDashboardTagId(null);
        try {
          const joinedProfile = await joinSharedProfileByCodeRemote(inviteCode);
          commitDb((prev) => ({
            ...prev,
            settings: { ...prev.settings, syncProvider: 'GOOGLE_CLOUD' },
          }));
          await syncNow(false);
          commitDb((prev) => {
            const matched = prev.profiles.find((p) => p.syncUuid === joinedProfile.syncUuid);
            if (!matched) return prev;
            return {
              ...prev,
              settings: { ...prev.settings, activeProfileId: matched.id },
            };
          });
          showBanner(`Joined shared profile ${joinedProfile.name}`);
        } catch (err) {
          showBanner(err instanceof Error ? err.message : 'Unable to join shared profile');
        }
      },
      leaveSharedProfile: async (profileId) => {
        setSelectedDashboardTagId(null);
        const profile = dbRef.current.profiles.find((p) => p.id === profileId);
        if (!profile) return;
        try {
          if (getCurrentGoogleUser() && profile.isShared) {
            await leaveSharedProfileRemote(profile.syncUuid);
          }
          commitDb((prev) => applyLeaveSharedProfileLocally(prev, profileId, Date.now()));
          showBanner(`Left shared profile ${profile.name}`);
        } catch (err) {
          showBanner(err instanceof Error ? err.message : 'Unable to leave shared profile');
        }
      },
      logRoutine: (routineId, note = '', loggedAtMillis = Date.now()) => {
        const author = getCurrentAuthorIdentity();
        let loggedName = 'Routine';
        let triggered: string[] = [];
        commitDb((prev) => {
          const res = applyLogRoutine(prev, routineId, note, loggedAtMillis, author, Date.now());
          loggedName = res.routineName;
          triggered = res.triggeredNames;
          return res.state;
        });
        showBanner(
          triggered.length > 0
            ? `Logged ${loggedName} • Started ${triggered.join(', ')}`
            : `Logged ${loggedName}`,
        );
        scheduleAutoSync();
      },
      snoozeRoutine: (routineId, snoozeMinutes) => {
        const mins = snoozeMinutes ?? dbRef.current.settings.defaultSnoozeMinutes;
        commitDb((prev) => applySnoozeRoutine(prev, routineId, mins, Date.now()));
        showBanner(`Snoozed for ${mins}m`);
        scheduleAutoSync();
      },
      saveRoutine: (input) => {
        let savedId = 0;
        let savedName = input.name.trim();
        commitDb((prev) => {
          const res = applySaveRoutine(prev, input, Date.now());
          savedId = res.savedId;
          savedName = res.routineName;
          return res.state;
        });
        showBanner(input.existingId == null ? `Created ${savedName}` : `Updated ${savedName}`);
        scheduleAutoSync();
        return savedId;
      },
      applySuggestion: (routineId, suggestion) => {
        commitDb((prev) => applySuggestion(prev, routineId, suggestion, Date.now()));
        showBanner(`Changed to ${suggestionTarget(suggestion, dbRef.current.settings.use24HourFormat)}`);
        scheduleAutoSync();
      },
      showSuggestionsAgain: (keys) => {
        commitDb((prev) => applyShowSuggestionsAgain(prev, keys));
      },
      dismissSuggestion: (key) => {
        commitDb((prev) => applyDismissSuggestion(prev, key, Date.now()));
      },
      resetSetTimesTally: (routineId) => {
        commitDb((prev) => applyResetSetTimesTally(prev, routineId, Date.now()));
        showBanner('Missed tally reset');
        scheduleAutoSync();
      },
      toggleRoutineActive: (routineId, active) => {
        commitDb((prev) => applyToggleRoutineActive(prev, routineId, active, Date.now()));
        scheduleAutoSync();
      },
      deleteRoutine: (routineId) => {
        commitDb((prev) => applyDeleteRoutine(prev, routineId, Date.now()));
        showBanner('Routine deleted');
        scheduleAutoSync();
      },
      saveTag: (tagId, name, colorArgb, iconKey) => {
        if (!name.trim()) return;
        commitDb((prev) => applySaveTag(prev, tagId, name, colorArgb, iconKey, Date.now()));
        scheduleAutoSync();
      },
      deleteTag: (tagId) => {
        setSelectedDashboardTagId((cur) => (cur === tagId ? null : cur));
        commitDb((prev) => applyDeleteTag(prev, tagId, Date.now()));
        scheduleAutoSync();
      },
      selectDashboardTag: (tagId) => {
        setSelectedDashboardTagId((cur) => (cur === tagId ? null : tagId));
      },
      setSelectedDayOffset: (offset) => {
        setSelectedDayOffsetState(Math.min(0, offset));
      },
      updateLogEntry: (logId, newLoggedAtMillis, newNote) => {
        let adjusted: string[] = [];
        commitDb((prev) => {
          const res = applyUpdateLogEntry(prev, logId, newLoggedAtMillis, newNote, Date.now());
          adjusted = res.adjustedNames;
          return res.state;
        });
        showBanner(
          adjusted.length > 0
            ? `Updated time • Adjusted ${adjusted.join(', ')}`
            : 'Updated log entry',
        );
        scheduleAutoSync();
      },
      deleteLog: (logId) => {
        commitDb((prev) => applyDeleteLog(prev, logId, Date.now()));
        showBanner('Log entry removed');
        scheduleAutoSync();
      },
      setThemePreference: (themePreference) => {
        commitDb((prev) => ({
          ...prev,
          settings: { ...prev.settings, themePreference },
        }));
      },
      setNotificationsEnabled: (notificationsEnabled) => {
        commitDb((prev) => ({
          ...prev,
          settings: { ...prev.settings, notificationsEnabled },
        }));
      },
      setDefaultLeadMinutes: (defaultLeadMinutes) => {
        commitDb((prev) => ({
          ...prev,
          settings: { ...prev.settings, defaultLeadMinutes },
        }));
      },
      setDefaultSnoozeMinutes: (defaultSnoozeMinutes) => {
        commitDb((prev) => ({
          ...prev,
          settings: { ...prev.settings, defaultSnoozeMinutes },
        }));
      },
      setQuietHoursEnabled: (quietHoursEnabled) => {
        commitDb((prev) => ({
          ...prev,
          settings: { ...prev.settings, quietHoursEnabled },
        }));
      },
      setQuietStartMinutes: (quietStartMinutes) => {
        commitDb((prev) => ({
          ...prev,
          settings: { ...prev.settings, quietStartMinutes },
        }));
      },
      setQuietEndMinutes: (quietEndMinutes) => {
        commitDb((prev) => ({
          ...prev,
          settings: { ...prev.settings, quietEndMinutes },
        }));
      },
      setUse24HourFormat: (use24HourFormat) => {
        commitDb((prev) => ({
          ...prev,
          settings: { ...prev.settings, use24HourFormat },
        }));
      },
      setShowSecondsInTimers: (showSecondsInTimers) => {
        commitDb((prev) => ({
          ...prev,
          settings: { ...prev.settings, showSecondsInTimers },
        }));
      },
      setAnimationStyle: (animationStyle) => {
        commitDb((prev) => ({
          ...prev,
          settings: { ...prev.settings, animationStyle },
        }));
      },
      requestNotificationAccess: async () => {
        const res = await requestBrowserNotificationPermission();
        if (res === 'granted') {
          commitDb((prev) => ({
            ...prev,
            settings: { ...prev.settings, notificationsEnabled: true },
          }));
          showBanner('Browser notifications enabled');
        } else if (res === 'denied') {
          showBanner('Browser notifications blocked — enable in browser site settings');
        }
      },
      triggerTestAlert: (quality) => {
        const msg = sendTestAlertNotification(quality);
        showBanner(msg);
      },
      selectSyncProvider: (provider) => {
        commitDb((prev) => ({
          ...prev,
          settings: {
            ...prev.settings,
            syncProvider: provider,
            lastSyncStatus: `${SYNC_PROVIDER_META[provider].label} selected`,
          },
        }));
        if (provider === 'LOCAL') {
          showBanner('Switched to Local-only mode');
        } else if (provider === 'GOOGLE_CLOUD') {
          if (getCurrentGoogleUser()) {
            void syncNow(false);
          } else {
            showBanner('Sign in with Google to start Google Cloud sync');
          }
        } else if (provider === 'FOLDER') {
          const access = folderAccessRef.current;
          if (access === 'granted') void syncNow(false);
          else if (access === 'needs-permission') showBanner('Allow access to your sync folder again to start syncing');
          else if (access === 'none') showBanner('Choose a folder to start folder sync');
          else showBanner('Folder sync needs Chrome or Edge on a computer');
        } else if (
          dbRef.current.settings.davServerUrl.trim() ||
          dbRef.current.settings.calDavCollectionUrl.trim()
        ) {
          void syncNow(false);
        }
      },
      setAutoSyncEnabled: (autoSyncEnabled) => {
        commitDb((prev) => ({
          ...prev,
          settings: { ...prev.settings, autoSyncEnabled },
        }));
      },
      chooseSyncFolder: async () => {
        let handle: FileSystemDirectoryHandle;
        try {
          handle = await pickSyncFolder();
        } catch (err) {
          if (err instanceof DOMException && err.name === 'AbortError') return; // picker closed
          showBanner(err instanceof Error ? err.message : 'Couldn’t open that folder');
          return;
        }
        await saveSyncFolderHandle(handle);
        commitDb((prev) => ({
          ...prev,
          settings: {
            ...prev.settings,
            syncProvider: 'FOLDER',
            syncFolderName: handle.name,
            // A different folder starts with fresh engine state; the device ID carries over.
            folderSyncState: null,
            lastSyncStatus: `${SYNC_PROVIDER_META.FOLDER.label} selected`,
            lastSyncError: null,
          lastSyncErrorDetails: null,
          },
        }));
        if ((await refreshFolderAccess()) === 'granted') await syncNow(false);
      },
      reconnectSyncFolder: async () => {
        const handle = folderHandleRef.current;
        if (!handle) {
          showBanner('Choose a folder to start folder sync');
          return;
        }
        await requestFolderPermission(handle).catch(() => 'denied');
        if ((await refreshFolderAccess()) === 'granted') await syncNow(false);
        else showBanner(`Cadence still can’t open “${handle.name}”. Choose the folder again.`);
      },
      syncNow,
      signInGoogle: async () => {
        try {
          const user = await signInWithGooglePopup();
          setGoogleUser(user);
          commitDb((prev) => ({
            ...prev,
            settings: { ...prev.settings, syncProvider: 'GOOGLE_CLOUD' },
          }));
          showBanner(`Signed in as ${user.email ?? user.displayName ?? 'Google user'}`);
          await syncNow(false);
        } catch (err) {
          showBanner(err instanceof Error ? err.message : 'Google Sign-In failed');
        }
      },
      signOutGoogle: async () => {
        await signOutGoogleWeb();
        setGoogleUser(null);
        commitDb((prev) => ({
          ...prev,
          settings: {
            ...prev.settings,
            syncProvider:
              prev.settings.syncProvider === 'GOOGLE_CLOUD'
                ? 'LOCAL'
                : prev.settings.syncProvider,
          },
        }));
        showBanner('Signed out of Google Cloud (local data kept)');
      },
      testDavConnection: async (provider, config) => {
        setDavTestState({ kind: 'testing' });
        const effectivePassword =
          config.password.length > 0 ? config.password : dbRef.current.settings.davPassword;
        try {
          const msg = await testDavServer(provider, { ...config, password: effectivePassword });
          setDavTestState({ kind: 'success', message: msg });
        } catch (err) {
          setDavTestState({
            kind: 'failure',
            message: err instanceof Error ? err.message : 'Connection failed',
          });
        }
      },
      clearDavTestState: () => {
        setDavTestState({ kind: 'idle' });
      },
      saveDavConfigAndEnable: (provider, config) => {
        commitDb((prev) => ({
          ...prev,
          settings: {
            ...prev.settings,
            davServerUrl: config.serverUrl.trim(),
            davUsername: config.username.trim(),
            davPassword: config.password.length > 0 ? config.password : prev.settings.davPassword,
            davRemotePath: config.webDavRemotePath.trim() || '/cadence/cadence-sync.json',
            calDavCollectionUrl: config.calDavCollectionUrl.trim(),
            davAllowInsecureHttp: config.allowInsecureHttp,
            syncProvider: provider,
          },
        }));
        setDavTestState({ kind: 'idle' });
        void syncNow(false);
      },
      exportBackupDownload: () => {
        const snapshot = exportSnapshot(dbRef.current, true);
        const json = encodeBackupJson(snapshot, true);
        const blob = new Blob([json], { type: 'application/json' });
        const stamp = new Date(snapshot.exportedAtMillis)
          .toISOString()
          .slice(0, 16)
          .replace(/[:T]/g, '-');
        const filename = `cadence-backup-${stamp}.json`;
        const url = URL.createObjectURL(blob);
        const anchor = document.createElement('a');
        anchor.href = url;
        anchor.download = filename;
        document.body.appendChild(anchor);
        anchor.click();
        document.body.removeChild(anchor);
        URL.revokeObjectURL(url);

        commitDb((prev) => ({
          ...prev,
          settings: { ...prev.settings, lastBackupMillis: snapshot.exportedAtMillis },
        }));
        showBanner(
          `Backed up ${snapshot.routines.length} routines & ${snapshot.eventLogs.length} logs`,
        );
      },
      loadBackupPreviewFile: async (file) => {
        try {
          const raw = await file.text();
          const preview = buildBackupPreview(file.name, raw);
          setBackupPreview(preview);
        } catch (err) {
          showBanner(
            `Invalid backup file: ${err instanceof Error ? err.message : 'Unable to read JSON'}`,
          );
        }
      },
      confirmRestoreBackup: (mode) => {
        const preview = backupPreview;
        if (!preview) return;
        setBackupPreview(null);
        commitDb((prev) => {
          const res =
            mode === 'MERGE_LATEST_WINS'
              ? mergeSnapshot(prev, preview.snapshot, false)
              : replaceWithSnapshot(prev, preview.snapshot, Date.now());
          showBanner(
            mode === 'MERGE_LATEST_WINS'
              ? `Merged backup (+${res.stats.insertedCount} new, ${res.stats.updatedCount} updated)`
              : `Restored ${preview.routineCount} routines & ${preview.logCount} logs`,
          );
          return res.state;
        });
        scheduleAutoSync();
      },
      dismissBackupPreview: () => {
        setBackupPreview(null);
      },
      dismissBanner,
      showBanner,
    }),
    [backupPreview, commitDb, dismissBanner, refreshFolderAccess, scheduleAutoSync, showBanner, syncNow],
  );

  // Derived ViewModel UI state
  const uiState = useMemo<CadenceUiState>(() => {
    const activeProfile =
      db.profiles.find((p) => p.id === db.settings.activeProfileId) ?? db.profiles[0] ?? null;
    const activeProfileId = activeProfile?.id ?? null;

    const profileSummaries: ProfileSummaryUi[] = db.profiles.map((profile) => {
      const pRoutines = db.routines.filter((r) => r.profileId === profile.id);
      const activeTimerCount = pRoutines.filter(
        (r) => r.isActive && (r.snoozedUntilMillis ?? r.nextDueAtMillis) != null,
      ).length;
      const dueCount = pRoutines.filter((r) => {
        if (!r.isActive) return false;
        const u = evaluateUrgency(r, nowMillis);
        return u === 'OVERDUE' || u === 'DUE_SOON';
      }).length;
      return {
        profile,
        routineCount: pRoutines.length,
        activeTimerCount,
        dueCount,
      };
    });

    const scopedRoutines =
      activeProfileId == null
        ? db.routines
        : db.routines.filter((r) => r.profileId === activeProfileId);
    const scopedTags =
      activeProfileId == null ? db.tags : db.tags.filter((t) => t.profileId === activeProfileId);
    const scopedAllLogs = (
      activeProfileId == null
        ? db.eventLogs
        : db.eventLogs.filter((l) => l.profileId === activeProfileId)
    )
      .slice()
      .sort((a, b) => b.loggedAtMillis - a.loggedAtMillis);

    const [dayStart, dayEnd] = dayRangeMillis(selectedDayOffset, nowMillis);
    const scopedDayLogs = scopedAllLogs.filter(
      (l) => l.loggedAtMillis >= dayStart && l.loggedAtMillis < dayEnd,
    );

    const [todayStart, todayEnd] = dayRangeMillis(0, nowMillis);
    const todayLogs = scopedAllLogs.filter(
      (l) => l.loggedAtMillis >= todayStart && l.loggedAtMillis < todayEnd,
    );

    const routineById = new Map(scopedRoutines.map((r) => [r.id, r]));
    const tagById = new Map(scopedTags.map((t) => [t.id, t]));

    const downstreamByParent = new Map<number, typeof scopedRoutines>();
    scopedRoutines.forEach((r) => {
      if (r.dependsOnRoutineId != null) {
        const arr = downstreamByParent.get(r.dependsOnRoutineId) ?? [];
        arr.push(r);
        downstreamByParent.set(r.dependsOnRoutineId, arr);
      }
    });

    const todayCountByRoutine = new Map<number, number>();
    todayLogs.forEach((l) => {
      if (l.routineId != null) {
        todayCountByRoutine.set(l.routineId, (todayCountByRoutine.get(l.routineId) ?? 0) + 1);
      }
    });

    const tagsByRoutineId = new Map<number, Tag[]>();
    const routineIdsByTag = new Map<number, Set<number>>();
    db.crossRefs.forEach((cr) => {
      if (!routineById.has(cr.routineId)) return;
      const t = tagById.get(cr.tagId);
      if (!t) return;
      const tList = tagsByRoutineId.get(cr.routineId) ?? [];
      tList.push(t);
      tagsByRoutineId.set(cr.routineId, tList);

      const rSet = routineIdsByTag.get(cr.tagId) ?? new Set<number>();
      rSet.add(cr.routineId);
      routineIdsByTag.set(cr.tagId, rSet);
    });

    const logsByRoutine = new Map<number, number[]>();
    scopedAllLogs.forEach((l) => {
      if (l.routineId == null) return;
      const arr = logsByRoutine.get(l.routineId) ?? [];
      arr.push(l.loggedAtMillis);
      logsByRoutine.set(l.routineId, arr);
    });

    const routineItems: RoutineItemUi[] = scopedRoutines
      .map((routine) => {
        const setTimesStatus =
          routine.ruleType === 'SET_TIMES'
            ? evaluateRoutineSetTimes(
                routine,
                (logsByRoutine.get(routine.id) ?? []),
                nowMillis,
              )
            : null;
        // The stored due time catches up every few seconds; show the live slot meanwhile.
        const timed =
          setTimesStatus && routine.isActive
            ? {
                ...routine,
                nextDueAtMillis: setTimesStatus.current?.atMillis ?? null,
                snoozedUntilMillis:
                  setTimesStatus.current?.atMillis === routine.nextDueAtMillis ? routine.snoozedUntilMillis : null,
              }
            : routine;
        const urgency = evaluateUrgency(timed, nowMillis);
        const progressFraction = computeProgressFraction(timed, nowMillis);
        const effectiveDueMillis = timed.snoozedUntilMillis ?? timed.nextDueAtMillis;
        return {
          setTimesStatus,
          routine,
          tags: tagsByRoutineId.get(routine.id) ?? [],
          dependsOnRoutine:
            routine.dependsOnRoutineId != null
              ? (routineById.get(routine.dependsOnRoutineId) ?? null)
              : null,
          downstreamRoutines: downstreamByParent.get(routine.id) ?? [],
          urgency,
          progressFraction,
          effectiveDueMillis,
          todayCount: todayCountByRoutine.get(routine.id) ?? 0,
          isActiveTimer: routine.isActive && effectiveDueMillis != null,
        };
      })
      .sort((a, b) => {
        const aTimer = a.isActiveTimer ? 0 : 1;
        const bTimer = b.isActiveTimer ? 0 : 1;
        if (aTimer !== bTimer) return aTimer - bTimer;
        const uDiff = urgencyRank(a.urgency) - urgencyRank(b.urgency);
        if (uDiff !== 0) return uDiff;
        const aDue = a.effectiveDueMillis ?? Number.MAX_SAFE_INTEGER;
        const bDue = b.effectiveDueMillis ?? Number.MAX_SAFE_INTEGER;
        if (aDue !== bDue) return aDue - bDue;
        return a.routine.name.toLowerCase().localeCompare(b.routine.name.toLowerCase());
      });

    const tagsWithStats: TagWithStatsUi[] = scopedTags.map((tag) => {
      const tagStr = String(tag.id);
      const matchingAllLogs = scopedAllLogs.filter((l) =>
        l.tagIdsCsv.split(',').some((s) => s.trim() === tagStr),
      );
      const matchingTodayLogs = todayLogs.filter((l) =>
        l.tagIdsCsv.split(',').some((s) => s.trim() === tagStr),
      );
      const taggedRoutineIds = routineIdsByTag.get(tag.id) ?? new Set<number>();
      const activeTimerCount = routineItems.filter(
        (item) =>
          taggedRoutineIds.has(item.routine.id) &&
          item.effectiveDueMillis != null &&
          item.routine.isActive,
      ).length;
      const lastLoggedAtMillis =
        matchingAllLogs.length > 0
          ? Math.max(...matchingAllLogs.map((l) => l.loggedAtMillis))
          : null;
      return {
        tag,
        routineCount: taggedRoutineIds.size,
        todayLogCount: matchingTodayLogs.length,
        totalLogCount: matchingAllLogs.length,
        activeTimerCount,
        lastLoggedAtMillis,
      };
    });

    const dayLogsByName = new Map<string, EventLog[]>();
    scopedDayLogs.forEach((l) => {
      const arr = dayLogsByName.get(l.routineNameSnapshot) ?? [];
      arr.push(l);
      dayLogsByName.set(l.routineNameSnapshot, arr);
    });
    const dayRoutineSummary: RoutineSummaryRow[] = Array.from(dayLogsByName.entries())
      .map(([name, logs]) => {
        const sample = logs[0];
        const intervals = logs
          .map((x) => x.elapsedSincePreviousMillis)
          .filter((x): x is number => x != null);
        const avgIntervalMinutes =
          intervals.length > 0
            ? Math.floor(intervals.reduce((sum, x) => sum + x, 0) / intervals.length / 60_000)
            : null;
        return {
          routineId: sample.routineId,
          name,
          colorArgb: sample.routineColorArgb,
          iconKey: sample.routineIconSnapshot,
          count: logs.length,
          avgIntervalMinutes,
        };
      })
      .sort((a, b) => b.count - a.count);

    const dayTagCounts = new Map<number, number>();
    scopedDayLogs.forEach((l) => {
      l.tagIdsCsv
        .split(',')
        .map((s) => Number.parseInt(s.trim(), 10))
        .filter((tid) => !Number.isNaN(tid) && tagById.has(tid))
        .forEach((tid) => {
          dayTagCounts.set(tid, (dayTagCounts.get(tid) ?? 0) + 1);
        });
    });
    const dayTagSummary: TagSummaryRow[] = Array.from(dayTagCounts.entries())
      .map(([tid, count]) => {
        const t = tagById.get(tid);
        return t ? { tag: t, count } : null;
      })
      .filter((x): x is TagSummaryRow => x != null)
      .sort((a, b) => b.count - a.count);

    const validActiveTagFilter =
      selectedDashboardTagId != null && tagById.has(selectedDashboardTagId)
        ? selectedDashboardTagId
        : null;

    return {
      nowMillis,
      profiles: profileSummaries,
      activeProfile,
      routines: routineItems,
      tags: scopedTags,
      tagsWithStats,
      selectedDashboardTagId: validActiveTagFilter,
      selectedDayOffset,
      dayLogs: scopedDayLogs,
      allLogs: scopedAllLogs,
      dayRoutineSummary,
      dayTagSummary,
      settings: db.settings,
      bannerMessage,
      syncOperationState,
      davTestState,
      backupPreview,
      googleAccountEmail: googleUser?.email ?? null,
      currentUserUid: googleUser?.uid ?? null,
      isGoogleSignedIn: googleUser != null,
      folderAccess,
    };
  }, [
    backupPreview,
    folderAccess,
    bannerMessage,
    davTestState,
    db,
    googleUser,
    nowMillis,
    selectedDashboardTagId,
    selectedDayOffset,
    syncOperationState,
  ]);

  actionsRef.current = { log: (id) => actions.logRoutine(id), snooze: (id) => actions.snoozeRoutine(id) };

  const value = useMemo(() => ({ uiState, actions, db }), [uiState, actions, db]);

  return <CadenceContext.Provider value={value}>{children}</CadenceContext.Provider>;
};

export function useCadenceStore(): CadenceContextValue {
  const ctx = useContext(CadenceContext);
  if (!ctx) {
    throw new Error('useCadenceStore must be used inside CadenceProvider');
  }
  return ctx;
}
