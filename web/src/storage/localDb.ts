import { SetTimesSchedule, evaluateRoutineSetTimes } from '../engine/setTimesSchedule';
import {
  DISMISS_DAYS,
  EDIT_COOLDOWN_DAYS,
  TimeSuggestion,
  applyTimeSuggestion,
  suggestionChanges,
} from '../engine/scheduleSuggestions';
import {
  computeDependencyTriggeredDue,
  computeInitialNextDue,
  computeNextDailyLoopOccurrence,
  computeNextDueAfterLog,
} from '../engine/scheduleEngine';
import {
  FOCUS_PACK_BY_KEY,
  createSeedForFocusPack,
  makeDefaultPersonalProfile,
} from '../models/focusPacks';
import {
  AlertQuality,
  AuthorIdentity,
  CadenceDatabaseState,
  EventLog,
  FocusPackKey,
  Profile,
  Routine,
  ScheduleRuleType,
  Tag,
  UserSettings,
  defaultUserSettings,
  generateUuid,
} from '../models/types';
import { TAG_PALETTE } from '../utils/colorCodec';

export const CADENCE_DB_STORAGE_KEY = 'cadence.web.db.v1';

export function createInitialDatabaseState(): CadenceDatabaseState {
  return {
    nextId: 1,
    profiles: [],
    tags: [],
    routines: [],
    crossRefs: [],
    eventLogs: [],
    tombstones: [],
    settings: defaultUserSettings(),
  };
}

export function loadDatabaseState(): CadenceDatabaseState {
  if (typeof window === 'undefined' || !window.localStorage) {
    return createInitialDatabaseState();
  }
  try {
    const raw = window.localStorage.getItem(CADENCE_DB_STORAGE_KEY);
    if (!raw) return createInitialDatabaseState();
    const parsed = JSON.parse(raw) as Partial<CadenceDatabaseState>;
    return {
      nextId: typeof parsed.nextId === 'number' && parsed.nextId > 0 ? parsed.nextId : 1,
      profiles: Array.isArray(parsed.profiles) ? parsed.profiles : [],
      tags: Array.isArray(parsed.tags) ? parsed.tags : [],
      routines: Array.isArray(parsed.routines) ? parsed.routines : [],
      crossRefs: Array.isArray(parsed.crossRefs) ? parsed.crossRefs : [],
      eventLogs: Array.isArray(parsed.eventLogs) ? parsed.eventLogs : [],
      tombstones: Array.isArray(parsed.tombstones) ? parsed.tombstones : [],
      settings: {
        ...defaultUserSettings(),
        ...(parsed.settings ?? {}),
      },
    };
  } catch {
    return createInitialDatabaseState();
  }
}

export function saveDatabaseState(state: CadenceDatabaseState): void {
  if (typeof window === 'undefined' || !window.localStorage) return;
  try {
    window.localStorage.setItem(CADENCE_DB_STORAGE_KEY, JSON.stringify(state));
  } catch {
    // Ignore localStorage quota failures cleanly
  }
}

export function applyCompleteOnboarding(
  state: CadenceDatabaseState,
  packs: FocusPackKey[],
  nowMillis = Date.now(),
): CadenceDatabaseState {
  let cursor = state.nextId;
  const profiles = [...state.profiles];
  let tags = [...state.tags];
  let routines = [...state.routines];
  let crossRefs = [...state.crossRefs];
  let firstTargetProfileId: number | null = null;

  if (packs.length === 0) {
    if (profiles.length === 0) {
      const p = makeDefaultPersonalProfile(cursor++, nowMillis);
      profiles.push(p);
      firstTargetProfileId = p.id;
    } else {
      firstTargetProfileId = profiles[0].id;
    }
  } else {
    const orderedKeys = Object.keys(FOCUS_PACK_BY_KEY) as FocusPackKey[];
    for (const key of orderedKeys) {
      if (!packs.includes(key)) continue;
      const existing = profiles.find((p) => p.packKey === key);
      if (existing) {
        if (firstTargetProfileId == null) firstTargetProfileId = existing.id;
      } else {
        const def = FOCUS_PACK_BY_KEY[key];
        const profileId = cursor++;
        const profile: Profile = {
          id: profileId,
          name: def.title,
          iconKey: def.iconKey,
          colorArgb: TAG_PALETTE[def.paletteIndex % TAG_PALETTE.length].colorArgb,
          packKey: key,
          createdAtMillis: nowMillis,
          syncUuid: generateUuid(),
          updatedAtMillis: nowMillis,
          isShared: false,
          ownerUid: null,
          inviteCode: null,
          memberUids: [],
          memberNames: {},
        };
        profiles.push(profile);
        const seed = createSeedForFocusPack(profileId, key, cursor, nowMillis);
        cursor = seed.nextId;
        tags = [...tags, ...seed.tags];
        routines = [...routines, ...seed.routines];
        crossRefs = [...crossRefs, ...seed.crossRefs];
        if (firstTargetProfileId == null) firstTargetProfileId = profileId;
      }
    }
  }

  return {
    ...state,
    nextId: cursor,
    profiles,
    tags,
    routines,
    crossRefs,
    settings: {
      ...state.settings,
      hasCompletedOnboarding: true,
      selectedFocusPacks: packs,
      activeProfileId: firstTargetProfileId ?? state.settings.activeProfileId,
    },
  };
}

export function applyCreateProfile(
  state: CadenceDatabaseState,
  name: string,
  iconKey: string,
  colorArgb: number,
  starterPack: FocusPackKey | null = null,
  nowMillis = Date.now(),
): { state: CadenceDatabaseState; createdProfileId: number } {
  let cursor = state.nextId;
  const packDef = starterPack ? FOCUS_PACK_BY_KEY[starterPack] : null;
  const cleanName = name.trim() || packDef?.title || 'New Profile';
  const profileId = cursor++;
  const newProfile: Profile = {
    id: profileId,
    name: cleanName,
    iconKey,
    colorArgb,
    packKey: starterPack,
    createdAtMillis: nowMillis,
    syncUuid: generateUuid(),
    updatedAtMillis: nowMillis,
    isShared: false,
    ownerUid: null,
    inviteCode: null,
    memberUids: [],
    memberNames: {},
  };

  let tags = [...state.tags];
  let routines = [...state.routines];
  let crossRefs = [...state.crossRefs];
  if (starterPack) {
    const seed = createSeedForFocusPack(profileId, starterPack, cursor, nowMillis);
    cursor = seed.nextId;
    tags = [...tags, ...seed.tags];
    routines = [...routines, ...seed.routines];
    crossRefs = [...crossRefs, ...seed.crossRefs];
  }

  return {
    createdProfileId: profileId,
    state: {
      ...state,
      nextId: cursor,
      profiles: [...state.profiles, newProfile],
      tags,
      routines,
      crossRefs,
      settings: {
        ...state.settings,
        activeProfileId: profileId,
      },
    },
  };
}

export function applyAddFocusPackAsProfile(
  state: CadenceDatabaseState,
  packKey: FocusPackKey,
  nowMillis = Date.now(),
): CadenceDatabaseState {
  const def = FOCUS_PACK_BY_KEY[packKey];
  const existing = state.profiles.filter((p) => p.packKey === packKey);
  const profileName = existing.length === 0 ? def.title : `${def.title} ${existing.length + 1}`;
  return applyCreateProfile(
    state,
    profileName,
    def.iconKey,
    TAG_PALETTE[def.paletteIndex % TAG_PALETTE.length].colorArgb,
    packKey,
    nowMillis,
  ).state;
}

export function applyUpdateProfile(
  state: CadenceDatabaseState,
  updated: Profile,
  nowMillis = Date.now(),
): CadenceDatabaseState {
  if (!updated.name.trim()) return state;
  return {
    ...state,
    profiles: state.profiles.map((p) =>
      p.id === updated.id
        ? { ...updated, name: updated.name.trim(), updatedAtMillis: nowMillis }
        : p,
    ),
  };
}

export function applyDeleteProfile(
  state: CadenceDatabaseState,
  profileId: number,
  nowMillis = Date.now(),
): CadenceDatabaseState {
  if (state.profiles.length <= 1) return state;
  const target = state.profiles.find((p) => p.id === profileId);
  const removedRoutines = state.routines.filter((r) => r.profileId === profileId);
  const removedRoutineIds = new Set(removedRoutines.map((r) => r.id));
  const removedTags = state.tags.filter((t) => t.profileId === profileId);
  const removedLogs = state.eventLogs.filter((l) => l.profileId === profileId);

  const tombstones = [...state.tombstones];
  const pushTomb = (syncUuid: string, entityType: 'PROFILE' | 'ROUTINE' | 'TAG' | 'EVENT_LOG') => {
    const idx = tombstones.findIndex((t) => t.syncUuid === syncUuid);
    const rec = { syncUuid, entityType, deletedAtMillis: nowMillis };
    if (idx >= 0) tombstones[idx] = rec;
    else tombstones.push(rec);
  };
  if (target) pushTomb(target.syncUuid, 'PROFILE');
  removedRoutines.forEach((r) => pushTomb(r.syncUuid, 'ROUTINE'));
  removedTags.forEach((t) => pushTomb(t.syncUuid, 'TAG'));
  removedLogs.forEach((l) => pushTomb(l.syncUuid, 'EVENT_LOG'));

  const remainingProfiles = state.profiles.filter((p) => p.id !== profileId);
  const nextActiveId =
    state.settings.activeProfileId === profileId
      ? (remainingProfiles[0]?.id ?? 0)
      : state.settings.activeProfileId;

  return {
    ...state,
    profiles: remainingProfiles,
    routines: state.routines.filter((r) => r.profileId !== profileId),
    tags: state.tags.filter((t) => t.profileId !== profileId),
    crossRefs: state.crossRefs.filter((cr) => !removedRoutineIds.has(cr.routineId)),
    eventLogs: state.eventLogs.filter((l) => l.profileId !== profileId),
    tombstones,
    settings: {
      ...state.settings,
      activeProfileId: nextActiveId,
    },
  };
}

export function applyLeaveSharedProfileLocally(
  state: CadenceDatabaseState,
  profileId: number,
  nowMillis = Date.now(),
): CadenceDatabaseState {
  const removedRoutineIds = new Set(
    state.routines.filter((r) => r.profileId === profileId).map((r) => r.id),
  );
  let remainingProfiles = state.profiles.filter((p) => p.id !== profileId);
  let cursor = state.nextId;
  let nextActiveId = state.settings.activeProfileId;

  if (remainingProfiles.length === 0) {
    const fallback = makeDefaultPersonalProfile(cursor++, nowMillis);
    remainingProfiles = [fallback];
    nextActiveId = fallback.id;
  } else if (nextActiveId === profileId) {
    nextActiveId = remainingProfiles[0].id;
  }

  return {
    ...state,
    nextId: cursor,
    profiles: remainingProfiles,
    routines: state.routines.filter((r) => r.profileId !== profileId),
    tags: state.tags.filter((t) => t.profileId !== profileId),
    crossRefs: state.crossRefs.filter((cr) => !removedRoutineIds.has(cr.routineId)),
    eventLogs: state.eventLogs.filter((l) => l.profileId !== profileId),
    settings: {
      ...state.settings,
      activeProfileId: nextActiveId,
    },
  };
}

export function applyLogRoutine(
  state: CadenceDatabaseState,
  routineId: number,
  note = '',
  loggedAtMillis = Date.now(),
  author: AuthorIdentity | null = null,
  nowMillis = Date.now(),
): { state: CadenceDatabaseState; routineName: string; triggeredNames: string[] } {
  const routine = state.routines.find((r) => r.id === routineId);
  if (!routine) return { state, routineName: 'Routine', triggeredNames: [] };

  const previousLogs = state.eventLogs
    .filter((l) => l.routineId === routineId)
    .sort((a, b) => b.loggedAtMillis - a.loggedAtMillis);
  const previousLog = previousLogs[0];
  const elapsedSincePrevious =
    previousLog && loggedAtMillis - previousLog.loggedAtMillis >= 0
      ? loggedAtMillis - previousLog.loggedAtMillis
      : null;

  const parentRoutine =
    routine.dependsOnRoutineId != null
      ? state.routines.find((r) => r.id === routine.dependsOnRoutineId)
      : undefined;

  const nextDue = computeNextDueAfterLog(routine, loggedAtMillis);
  const triggeredNames: string[] = [];

  const updatedRoutines = state.routines.map((r) => {
    if (r.id === routineId) {
      return {
        ...r,
        lastLoggedAtMillis: loggedAtMillis,
        nextDueAtMillis: nextDue,
        snoozedUntilMillis: null,
        updatedAtMillis: nowMillis,
      };
    }
    if (r.dependsOnRoutineId === routineId && r.isActive && r.ruleType === 'AFTER_DEPENDENCY') {
      const childDue = computeDependencyTriggeredDue(r, loggedAtMillis);
      if (childDue != null) {
        triggeredNames.push(r.name);
        return {
          ...r,
          nextDueAtMillis: childDue,
          snoozedUntilMillis: null,
          updatedAtMillis: nowMillis,
        };
      }
    }
    return r;
  });

  const routineTagIds = state.crossRefs
    .filter((cr) => cr.routineId === routineId)
    .map((cr) => cr.tagId);
  const tagIdsCsv = routineTagIds.join(',');

  let cursor = state.nextId;
  const newLog: EventLog = {
    id: cursor++,
    profileId: routine.profileId,
    routineId: routine.id,
    routineNameSnapshot: routine.name,
    routineIconSnapshot: routine.iconKey,
    routineColorArgb: routine.colorArgb,
    loggedAtMillis,
    elapsedSincePreviousMillis: elapsedSincePrevious,
    triggeredByRoutineName:
      routine.ruleType === 'AFTER_DEPENDENCY' ? (parentRoutine?.name ?? null) : null,
    triggeredDownstreamNames: triggeredNames.join(', '),
    tagIdsCsv,
    note: note.trim(),
    loggedByUid: author?.uid ?? null,
    loggedByName: author?.displayName ?? null,
    syncUuid: generateUuid(),
    updatedAtMillis: nowMillis,
  };

  return {
    routineName: routine.name,
    triggeredNames,
    state: {
      ...state,
      nextId: cursor,
      routines: updatedRoutines,
      eventLogs: [newLog, ...state.eventLogs],
    },
  };
}

export function applySnoozeRoutine(
  state: CadenceDatabaseState,
  routineId: number,
  snoozeMinutes: number,
  nowMillis = Date.now(),
): CadenceDatabaseState {
  const snoozedUntil = nowMillis + Math.max(1, snoozeMinutes) * 60_000;
  return {
    ...state,
    routines: state.routines.map((r) =>
      r.id === routineId
        ? {
            ...r,
            snoozedUntilMillis: snoozedUntil,
            nextDueAtMillis: snoozedUntil,
            updatedAtMillis: nowMillis,
          }
        : r,
    ),
  };
}

export interface SaveRoutineInput {
  existingId: number | null;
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
  tagIds: number[];
  startTimerImmediately: boolean;
  /** The schedule, when ruleType is SET_TIMES. */
  setTimes?: SetTimesSchedule | null;
}

/** True if two schedules would produce different slots. */
function scheduleChanged(a: SetTimesSchedule | null | undefined, b: SetTimesSchedule | null | undefined): boolean {
  const key = (s: SetTimesSchedule | null | undefined) =>
    s
      ? JSON.stringify([
          [...s.timesMinutes].sort((x, y) => x - y),
          s.repeats,
          s.pattern,
          s.daysOfWeek,
          [...s.daysOfMonth].sort((x, y) => x - y),
          s.everyNDays,
          s.startDate,
          [...s.dates].sort(),
          s.graceMinutes,
        ])
      : '';
  return key(a) !== key(b);
}

/**
 * Brings each SET_TIMES routine's nextDueAtMillis up to date with its logs: the current
 * slot's time, or null when a one-off schedule has finished. Returns the same state object
 * when nothing changed. Reminders and urgency read nextDueAtMillis, so this runs after every
 * change and on a timer (missed slots move the routine on without any change).
 */
export function refreshSetTimesDue(state: CadenceDatabaseState, nowMillis = Date.now()): CadenceDatabaseState {
  let changed = false;
  const routines = state.routines.map((r) => {
    if (r.ruleType !== 'SET_TIMES') return r;
    let due: number | null = null;
    if (r.isActive && r.setTimes) {
      const logs = state.eventLogs.filter((l) => l.routineId === r.id).map((l) => l.loggedAtMillis);
      due = evaluateRoutineSetTimes(r, logs, nowMillis)?.current?.atMillis ?? null;
    }
    // A snooze ends once the slot it was for is over.
    const snooze = r.snoozedUntilMillis != null && due !== r.nextDueAtMillis ? null : r.snoozedUntilMillis;
    if (due === r.nextDueAtMillis && snooze === r.snoozedUntilMillis) return r;
    changed = true;
    return { ...r, nextDueAtMillis: due, snoozedUntilMillis: snooze };
  });
  return changed ? { ...state, routines } : state;
}

/** Applies a schedule suggestion: moves one time. Counts as a schedule change. */
export function applySuggestion(
  state: CadenceDatabaseState,
  routineId: number,
  suggestion: TimeSuggestion,
  nowMillis = Date.now(),
): CadenceDatabaseState {
  const routines = state.routines.map((r) => {
    if (r.id !== routineId) return r;
    if (suggestion.kind === 'SET_TIME') {
      return r.setTimes
        ? {
            ...r,
            // Restart the missed tally (tallyResetAtMillis), but not the 14-day suggestion wait
            // (editedAtMillis), so the routine's other suggestions stay (docs/insights.md).
            setTimes: { ...applyTimeSuggestion(r.setTimes, suggestion), tallyResetAtMillis: nowMillis },
            updatedAtMillis: nowMillis,
          }
        : r;
    }
    const changed = { ...r, ...suggestionChanges(suggestion), updatedAtMillis: nowMillis };
    // Move the current due time with the change.
    let nextDue = r.nextDueAtMillis;
    if (r.isActive && r.snoozedUntilMillis == null) {
      if (suggestion.kind === 'DELAY') {
        nextDue = nextDue == null ? null : nextDue + (changed.dependencyDelayMinutes - r.dependencyDelayMinutes) * 60_000;
      } else if (r.lastLoggedAtMillis != null) {
        nextDue = computeNextDueAfterLog(changed, r.lastLoggedAtMillis);
      }
    }
    return { ...changed, nextDueAtMillis: nextDue };
  });
  // No edit cooldown here: the applied value now matches the logs, so it won't be suggested
  // again, and the routine's other suggestions stay.
  return refreshSetTimesDue({ ...state, routines }, nowMillis);
}

/** Notes when this device changed a routine's schedule, for the suggestion cooldown. */
function withScheduleEdited(settings: UserSettings, syncUuid: string, nowMillis: number): UserSettings {
  const cutoff = nowMillis - EDIT_COOLDOWN_DAYS * 86_400_000;
  const kept = Object.fromEntries(Object.entries(settings.scheduleEditedAt ?? {}).filter(([, t]) => (t as number) > cutoff));
  return { ...settings, scheduleEditedAt: { ...kept, [syncUuid]: nowMillis } };
}

/** "Not now": hides a suggestion on this device for DISMISS_DAYS. */
/** "Show Again": bring back suggestions hidden with "Hide for 30 Days". */
export function applyShowSuggestionsAgain(state: CadenceDatabaseState, keys: string[]): CadenceDatabaseState {
  const drop = new Set(keys);
  const kept = Object.fromEntries(Object.entries(state.settings.dismissedSuggestions ?? {}).filter(([k]) => !drop.has(k)));
  return { ...state, settings: { ...state.settings, dismissedSuggestions: kept } };
}

export function applyDismissSuggestion(
  state: CadenceDatabaseState,
  key: string,
  nowMillis = Date.now(),
): CadenceDatabaseState {
  // Drop expired entries while we're here.
  const kept = Object.fromEntries(
    Object.entries(state.settings.dismissedSuggestions ?? {}).filter(([, until]) => until > nowMillis),
  );
  return {
    ...state,
    settings: {
      ...state.settings,
      dismissedSuggestions: { ...kept, [key]: nowMillis + DISMISS_DAYS * 86_400_000 },
    },
  };
}

/** "Reset tally": stop counting missed slots before now. */
export function applyResetSetTimesTally(
  state: CadenceDatabaseState,
  routineId: number,
  nowMillis = Date.now(),
): CadenceDatabaseState {
  return refreshSetTimesDue(
    {
      ...state,
      routines: state.routines.map((r) =>
        r.id === routineId && r.setTimes
          ? { ...r, setTimes: { ...r.setTimes, tallyResetAtMillis: nowMillis }, updatedAtMillis: nowMillis }
          : r,
      ),
    },
    nowMillis,
  );
}

export function applySaveRoutine(
  state: CadenceDatabaseState,
  input: SaveRoutineInput,
  nowMillis = Date.now(),
): { state: CadenceDatabaseState; savedId: number; routineName: string } {
  let cursor = state.nextId;
  const profiles = [...state.profiles];
  let targetProfileId = state.settings.activeProfileId;
  if (!profiles.some((p) => p.id === targetProfileId)) {
    if (profiles.length > 0) {
      targetProfileId = profiles[0].id;
    } else {
      const p = makeDefaultPersonalProfile(cursor++, nowMillis);
      profiles.push(p);
      targetProfileId = p.id;
    }
  }

  const existing =
    input.existingId != null ? state.routines.find((r) => r.id === input.existingId) : undefined;
  const isNew = !existing;
  const isActive = existing ? existing.isActive : true;
  const cleanName = input.name.trim();

  const candidate: Routine = {
    id: existing?.id ?? cursor++,
    profileId: existing?.profileId ?? targetProfileId,
    name: cleanName,
    notes: input.notes.trim(),
    iconKey: input.iconKey,
    colorArgb: input.colorArgb,
    ruleType: input.ruleType,
    intervalMinutes: Math.max(1, input.intervalMinutes),
    loopWindowStartMinutes: input.loopWindowStartMinutes,
    loopWindowEndMinutes: input.loopWindowEndMinutes,
    dependsOnRoutineId:
      input.ruleType === 'AFTER_DEPENDENCY' ? input.dependsOnRoutineId : null,
    dependencyDelayMinutes: Math.max(0, input.dependencyDelayMinutes),
    reminderEnabled: input.reminderEnabled,
    alertQuality: input.alertQuality,
    reminderOffsetMinutes: Math.max(0, input.reminderOffsetMinutes),
    customReminderText: input.customReminderText.trim(),
    isActive,
    nextDueAtMillis: existing?.nextDueAtMillis ?? null,
    lastLoggedAtMillis: existing?.lastLoggedAtMillis ?? null,
    snoozedUntilMillis: null,
    createdAtMillis: existing?.createdAtMillis ?? nowMillis,
    syncUuid: existing?.syncUuid ?? generateUuid(),
    updatedAtMillis: nowMillis,
    setTimes:
      input.setTimes != null
        ? {
            ...input.setTimes,
            // Changing the schedule starts the tally again from now; other edits keep it.
            editedAtMillis:
              existing?.setTimes && !scheduleChanged(existing.setTimes, input.setTimes)
                ? existing.setTimes.editedAtMillis
                : nowMillis,
            tallyResetAtMillis: existing?.setTimes?.tallyResetAtMillis ?? null,
          }
        : (existing?.setTimes ?? null),
  };

  let computedNextDue: number | null;
  if (!candidate.isActive) {
    computedNextDue = null;
  } else if (isNew && input.startTimerImmediately) {
    computedNextDue = computeInitialNextDue(candidate, nowMillis);
  } else if (!isNew && candidate.ruleType === 'AFTER_COMPLETION' && candidate.lastLoggedAtMillis != null) {
    computedNextDue = computeNextDueAfterLog(candidate, candidate.lastLoggedAtMillis);
  } else if (!isNew && candidate.ruleType === 'DAILY_LOOP') {
    computedNextDue = computeNextDailyLoopOccurrence(
      nowMillis,
      candidate.intervalMinutes,
      candidate.loopWindowStartMinutes,
      candidate.loopWindowEndMinutes,
    );
  } else if (candidate.ruleType === 'AFTER_DEPENDENCY') {
    computedNextDue = candidate.nextDueAtMillis;
  } else if (candidate.ruleType === 'MANUAL_ONLY') {
    computedNextDue = null;
  } else {
    computedNextDue = candidate.nextDueAtMillis;
  }

  const finalEntity: Routine = {
    ...candidate,
    nextDueAtMillis: computedNextDue,
  };

  const routines = isNew
    ? [...state.routines, finalEntity]
    : state.routines.map((r) => (r.id === finalEntity.id ? finalEntity : r));

  const validTagIds = Array.from(new Set(input.tagIds));
  const filteredCrossRefs = state.crossRefs.filter((cr) => cr.routineId !== finalEntity.id);
  const nextCrossRefs = [
    ...filteredCrossRefs,
    ...validTagIds.map((tagId) => ({ routineId: finalEntity.id, tagId })),
  ];

  return {
    savedId: finalEntity.id,
    routineName: finalEntity.name,
    state: {
      ...state,
      nextId: cursor,
      profiles,
      routines,
      crossRefs: nextCrossRefs,
      settings: {
        ...(existing && !scheduleFieldsChanged(existing, finalEntity)
          ? state.settings
          : withScheduleEdited(state.settings, finalEntity.syncUuid, nowMillis)),
        activeProfileId: targetProfileId,
      },
    },
  };
}

/** True if a save changed when the routine is due (not its name, icon, tags…). */
function scheduleFieldsChanged(a: Routine, b: Routine): boolean {
  return (
    a.ruleType !== b.ruleType ||
    a.intervalMinutes !== b.intervalMinutes ||
    a.loopWindowStartMinutes !== b.loopWindowStartMinutes ||
    a.loopWindowEndMinutes !== b.loopWindowEndMinutes ||
    a.dependsOnRoutineId !== b.dependsOnRoutineId ||
    a.dependencyDelayMinutes !== b.dependencyDelayMinutes
  );
}

export function applyToggleRoutineActive(
  state: CadenceDatabaseState,
  routineId: number,
  active: boolean,
  nowMillis = Date.now(),
): CadenceDatabaseState {
  return {
    ...state,
    routines: state.routines.map((r) => {
      if (r.id !== routineId) return r;
      const nextDue = active
        ? (r.nextDueAtMillis ?? computeInitialNextDue({ ...r, isActive: true }, nowMillis))
        : null;
      return {
        ...r,
        isActive: active,
        nextDueAtMillis: nextDue,
        snoozedUntilMillis: null,
        updatedAtMillis: nowMillis,
      };
    }),
  };
}

export function applyDeleteRoutine(
  state: CadenceDatabaseState,
  routineId: number,
  nowMillis = Date.now(),
): CadenceDatabaseState {
  const existing = state.routines.find((r) => r.id === routineId);
  const tombstones = [...state.tombstones];
  if (existing) {
    const rec = {
      syncUuid: existing.syncUuid,
      entityType: 'ROUTINE' as const,
      deletedAtMillis: nowMillis,
    };
    const idx = tombstones.findIndex((t) => t.syncUuid === existing.syncUuid);
    if (idx >= 0) tombstones[idx] = rec;
    else tombstones.push(rec);
  }
  return {
    ...state,
    routines: state.routines
      .filter((r) => r.id !== routineId)
      .map((r) =>
        r.dependsOnRoutineId === routineId ? { ...r, dependsOnRoutineId: null } : r,
      ),
    crossRefs: state.crossRefs.filter((cr) => cr.routineId !== routineId),
    eventLogs: state.eventLogs.map((l) =>
      l.routineId === routineId ? { ...l, routineId: null } : l,
    ),
    tombstones,
  };
}

export function applySaveTag(
  state: CadenceDatabaseState,
  tagId: number | null,
  name: string,
  colorArgb: number,
  iconKey: string,
  nowMillis = Date.now(),
): CadenceDatabaseState {
  if (!name.trim()) return state;
  let cursor = state.nextId;
  const profiles = [...state.profiles];
  let targetProfileId = state.settings.activeProfileId;
  if (!profiles.some((p) => p.id === targetProfileId)) {
    if (profiles.length > 0) targetProfileId = profiles[0].id;
    else {
      const p = makeDefaultPersonalProfile(cursor++, nowMillis);
      profiles.push(p);
      targetProfileId = p.id;
    }
  }

  const existing = tagId != null ? state.tags.find((t) => t.id === tagId) : undefined;
  const tagEntity: Tag = {
    id: existing?.id ?? cursor++,
    profileId: existing?.profileId ?? targetProfileId,
    name: name.trim(),
    colorArgb,
    iconKey,
    syncUuid: existing?.syncUuid ?? generateUuid(),
    updatedAtMillis: nowMillis,
  };

  const tags = existing
    ? state.tags.map((t) => (t.id === existing.id ? tagEntity : t))
    : [...state.tags, tagEntity];

  return {
    ...state,
    nextId: cursor,
    profiles,
    tags,
  };
}

export function applyDeleteTag(
  state: CadenceDatabaseState,
  tagId: number,
  nowMillis = Date.now(),
): CadenceDatabaseState {
  const existing = state.tags.find((t) => t.id === tagId);
  const tombstones = [...state.tombstones];
  if (existing) {
    const rec = {
      syncUuid: existing.syncUuid,
      entityType: 'TAG' as const,
      deletedAtMillis: nowMillis,
    };
    const idx = tombstones.findIndex((t) => t.syncUuid === existing.syncUuid);
    if (idx >= 0) tombstones[idx] = rec;
    else tombstones.push(rec);
  }
  return {
    ...state,
    tags: state.tags.filter((t) => t.id !== tagId),
    crossRefs: state.crossRefs.filter((cr) => cr.tagId !== tagId),
    tombstones,
  };
}

export function applyUpdateLogEntry(
  state: CadenceDatabaseState,
  logId: number,
  newLoggedAtMillis: number,
  newNote: string,
  nowMillis = Date.now(),
): { state: CadenceDatabaseState; adjustedNames: string[] } {
  const existing = state.eventLogs.find((l) => l.id === logId);
  if (!existing) return { state, adjustedNames: [] };

  let logs = state.eventLogs.map((l) =>
    l.id === logId
      ? {
          ...l,
          loggedAtMillis: newLoggedAtMillis,
          note: newNote.trim(),
          updatedAtMillis: nowMillis,
        }
      : l,
  );

  const routineId = existing.routineId;
  if (routineId == null) {
    return { state: { ...state, eventLogs: logs }, adjustedNames: [] };
  }

  const routineLogs = logs
    .filter((l) => l.routineId === routineId)
    .sort((a, b) => a.loggedAtMillis - b.loggedAtMillis);

  const gapByLogId = new Map<number, number | null>();
  for (let i = 0; i < routineLogs.length; i++) {
    const item = routineLogs[i];
    const expectedGap =
      i === 0 ? null : Math.max(0, item.loggedAtMillis - routineLogs[i - 1].loggedAtMillis);
    if (item.elapsedSincePreviousMillis !== expectedGap) {
      gapByLogId.set(item.id, expectedGap);
    }
  }
  if (gapByLogId.size > 0) {
    logs = logs.map((l) =>
      gapByLogId.has(l.id)
        ? {
            ...l,
            elapsedSincePreviousMillis: gapByLogId.get(l.id) ?? null,
            updatedAtMillis: nowMillis,
          }
        : l,
    );
  }

  const routine = state.routines.find((r) => r.id === routineId);
  const latestLog = routineLogs[routineLogs.length - 1];
  if (!routine || !latestLog) {
    return { state: { ...state, eventLogs: logs }, adjustedNames: [] };
  }

  const adjustedNames: string[] = [];
  let routines = state.routines;

  if (routine.lastLoggedAtMillis !== latestLog.loggedAtMillis) {
    const recalculatedDue =
      routine.isActive &&
      routine.nextDueAtMillis != null &&
      (routine.ruleType === 'AFTER_COMPLETION' || routine.ruleType === 'DAILY_LOOP')
        ? computeNextDueAfterLog(routine, latestLog.loggedAtMillis)
        : routine.nextDueAtMillis;

    if (recalculatedDue !== routine.nextDueAtMillis && recalculatedDue != null) {
      adjustedNames.push(routine.name);
    }

    routines = state.routines.map((r) => {
      if (r.id === routineId) {
        return {
          ...r,
          lastLoggedAtMillis: latestLog.loggedAtMillis,
          nextDueAtMillis: recalculatedDue,
          snoozedUntilMillis:
            recalculatedDue !== r.nextDueAtMillis ? null : r.snoozedUntilMillis,
          updatedAtMillis: nowMillis,
        };
      }
      if (
        r.dependsOnRoutineId === routineId &&
        r.isActive &&
        r.ruleType === 'AFTER_DEPENDENCY' &&
        r.nextDueAtMillis != null
      ) {
        const childDue = computeDependencyTriggeredDue(r, latestLog.loggedAtMillis);
        if (childDue != null && childDue !== r.nextDueAtMillis) {
          adjustedNames.push(r.name);
          return {
            ...r,
            nextDueAtMillis: childDue,
            snoozedUntilMillis: null,
            updatedAtMillis: nowMillis,
          };
        }
      }
      return r;
    });
  }

  return {
    adjustedNames,
    state: {
      ...state,
      routines,
      eventLogs: logs,
    },
  };
}

export function applyDeleteLog(
  state: CadenceDatabaseState,
  logId: number,
  nowMillis = Date.now(),
): CadenceDatabaseState {
  const existing = state.eventLogs.find((l) => l.id === logId);
  const tombstones = [...state.tombstones];
  if (existing) {
    const rec = {
      syncUuid: existing.syncUuid,
      entityType: 'EVENT_LOG' as const,
      deletedAtMillis: nowMillis,
    };
    const idx = tombstones.findIndex((t) => t.syncUuid === existing.syncUuid);
    if (idx >= 0) tombstones[idx] = rec;
    else tombstones.push(rec);
  }
  return {
    ...state,
    eventLogs: state.eventLogs.filter((l) => l.id !== logId),
    tombstones,
  };
}
