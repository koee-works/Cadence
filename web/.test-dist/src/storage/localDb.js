"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.CADENCE_DB_STORAGE_KEY = void 0;
exports.createInitialDatabaseState = createInitialDatabaseState;
exports.loadDatabaseState = loadDatabaseState;
exports.saveDatabaseState = saveDatabaseState;
exports.applyCompleteOnboarding = applyCompleteOnboarding;
exports.applyCreateProfile = applyCreateProfile;
exports.applyAddFocusPackAsProfile = applyAddFocusPackAsProfile;
exports.applyUpdateProfile = applyUpdateProfile;
exports.applyDeleteProfile = applyDeleteProfile;
exports.applyLeaveSharedProfileLocally = applyLeaveSharedProfileLocally;
exports.applyLogRoutine = applyLogRoutine;
exports.applySnoozeRoutine = applySnoozeRoutine;
exports.refreshSetTimesDue = refreshSetTimesDue;
exports.applySuggestion = applySuggestion;
exports.applyShowSuggestionsAgain = applyShowSuggestionsAgain;
exports.applyDismissSuggestion = applyDismissSuggestion;
exports.applyResetSetTimesTally = applyResetSetTimesTally;
exports.applySaveRoutine = applySaveRoutine;
exports.applyToggleRoutineActive = applyToggleRoutineActive;
exports.applyDeleteRoutine = applyDeleteRoutine;
exports.applySaveTag = applySaveTag;
exports.applyDeleteTag = applyDeleteTag;
exports.applyUpdateLogEntry = applyUpdateLogEntry;
exports.applyDeleteLog = applyDeleteLog;
const setTimesSchedule_1 = require("../engine/setTimesSchedule");
const scheduleSuggestions_1 = require("../engine/scheduleSuggestions");
const scheduleEngine_1 = require("../engine/scheduleEngine");
const focusPacks_1 = require("../models/focusPacks");
const types_1 = require("../models/types");
const colorCodec_1 = require("../utils/colorCodec");
exports.CADENCE_DB_STORAGE_KEY = 'cadence.web.db.v1';
function createInitialDatabaseState() {
    return {
        nextId: 1,
        profiles: [],
        tags: [],
        routines: [],
        crossRefs: [],
        eventLogs: [],
        tombstones: [],
        settings: (0, types_1.defaultUserSettings)(),
    };
}
function loadDatabaseState() {
    if (typeof window === 'undefined' || !window.localStorage) {
        return createInitialDatabaseState();
    }
    try {
        const raw = window.localStorage.getItem(exports.CADENCE_DB_STORAGE_KEY);
        if (!raw)
            return createInitialDatabaseState();
        const parsed = JSON.parse(raw);
        return {
            nextId: typeof parsed.nextId === 'number' && parsed.nextId > 0 ? parsed.nextId : 1,
            profiles: Array.isArray(parsed.profiles) ? parsed.profiles : [],
            tags: Array.isArray(parsed.tags) ? parsed.tags : [],
            routines: Array.isArray(parsed.routines) ? parsed.routines : [],
            crossRefs: Array.isArray(parsed.crossRefs) ? parsed.crossRefs : [],
            eventLogs: Array.isArray(parsed.eventLogs) ? parsed.eventLogs : [],
            tombstones: Array.isArray(parsed.tombstones) ? parsed.tombstones : [],
            settings: {
                ...(0, types_1.defaultUserSettings)(),
                ...(parsed.settings ?? {}),
            },
        };
    }
    catch {
        return createInitialDatabaseState();
    }
}
function saveDatabaseState(state) {
    if (typeof window === 'undefined' || !window.localStorage)
        return;
    try {
        window.localStorage.setItem(exports.CADENCE_DB_STORAGE_KEY, JSON.stringify(state));
    }
    catch {
        // Ignore localStorage quota failures cleanly
    }
}
function applyCompleteOnboarding(state, packs, nowMillis = Date.now()) {
    let cursor = state.nextId;
    const profiles = [...state.profiles];
    let tags = [...state.tags];
    let routines = [...state.routines];
    let crossRefs = [...state.crossRefs];
    let firstTargetProfileId = null;
    if (packs.length === 0) {
        if (profiles.length === 0) {
            const p = (0, focusPacks_1.makeDefaultPersonalProfile)(cursor++, nowMillis);
            profiles.push(p);
            firstTargetProfileId = p.id;
        }
        else {
            firstTargetProfileId = profiles[0].id;
        }
    }
    else {
        const orderedKeys = Object.keys(focusPacks_1.FOCUS_PACK_BY_KEY);
        for (const key of orderedKeys) {
            if (!packs.includes(key))
                continue;
            const existing = profiles.find((p) => p.packKey === key);
            if (existing) {
                if (firstTargetProfileId == null)
                    firstTargetProfileId = existing.id;
            }
            else {
                const def = focusPacks_1.FOCUS_PACK_BY_KEY[key];
                const profileId = cursor++;
                const profile = {
                    id: profileId,
                    name: def.title,
                    iconKey: def.iconKey,
                    colorArgb: colorCodec_1.TAG_PALETTE[def.paletteIndex % colorCodec_1.TAG_PALETTE.length].colorArgb,
                    packKey: key,
                    createdAtMillis: nowMillis,
                    syncUuid: (0, types_1.generateUuid)(),
                    updatedAtMillis: nowMillis,
                    isShared: false,
                    ownerUid: null,
                    inviteCode: null,
                    memberUids: [],
                    memberNames: {},
                };
                profiles.push(profile);
                const seed = (0, focusPacks_1.createSeedForFocusPack)(profileId, key, cursor, nowMillis);
                cursor = seed.nextId;
                tags = [...tags, ...seed.tags];
                routines = [...routines, ...seed.routines];
                crossRefs = [...crossRefs, ...seed.crossRefs];
                if (firstTargetProfileId == null)
                    firstTargetProfileId = profileId;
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
function applyCreateProfile(state, name, iconKey, colorArgb, starterPack = null, nowMillis = Date.now()) {
    let cursor = state.nextId;
    const packDef = starterPack ? focusPacks_1.FOCUS_PACK_BY_KEY[starterPack] : null;
    const cleanName = name.trim() || packDef?.title || 'New Profile';
    const profileId = cursor++;
    const newProfile = {
        id: profileId,
        name: cleanName,
        iconKey,
        colorArgb,
        packKey: starterPack,
        createdAtMillis: nowMillis,
        syncUuid: (0, types_1.generateUuid)(),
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
        const seed = (0, focusPacks_1.createSeedForFocusPack)(profileId, starterPack, cursor, nowMillis);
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
function applyAddFocusPackAsProfile(state, packKey, nowMillis = Date.now()) {
    const def = focusPacks_1.FOCUS_PACK_BY_KEY[packKey];
    const existing = state.profiles.filter((p) => p.packKey === packKey);
    const profileName = existing.length === 0 ? def.title : `${def.title} ${existing.length + 1}`;
    return applyCreateProfile(state, profileName, def.iconKey, colorCodec_1.TAG_PALETTE[def.paletteIndex % colorCodec_1.TAG_PALETTE.length].colorArgb, packKey, nowMillis).state;
}
function applyUpdateProfile(state, updated, nowMillis = Date.now()) {
    if (!updated.name.trim())
        return state;
    return {
        ...state,
        profiles: state.profiles.map((p) => p.id === updated.id
            ? { ...updated, name: updated.name.trim(), updatedAtMillis: nowMillis }
            : p),
    };
}
function applyDeleteProfile(state, profileId, nowMillis = Date.now()) {
    if (state.profiles.length <= 1)
        return state;
    const target = state.profiles.find((p) => p.id === profileId);
    const removedRoutines = state.routines.filter((r) => r.profileId === profileId);
    const removedRoutineIds = new Set(removedRoutines.map((r) => r.id));
    const removedTags = state.tags.filter((t) => t.profileId === profileId);
    const removedLogs = state.eventLogs.filter((l) => l.profileId === profileId);
    const tombstones = [...state.tombstones];
    const pushTomb = (syncUuid, entityType) => {
        const idx = tombstones.findIndex((t) => t.syncUuid === syncUuid);
        const rec = { syncUuid, entityType, deletedAtMillis: nowMillis };
        if (idx >= 0)
            tombstones[idx] = rec;
        else
            tombstones.push(rec);
    };
    if (target)
        pushTomb(target.syncUuid, 'PROFILE');
    removedRoutines.forEach((r) => pushTomb(r.syncUuid, 'ROUTINE'));
    removedTags.forEach((t) => pushTomb(t.syncUuid, 'TAG'));
    removedLogs.forEach((l) => pushTomb(l.syncUuid, 'EVENT_LOG'));
    const remainingProfiles = state.profiles.filter((p) => p.id !== profileId);
    const nextActiveId = state.settings.activeProfileId === profileId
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
function applyLeaveSharedProfileLocally(state, profileId, nowMillis = Date.now()) {
    const removedRoutineIds = new Set(state.routines.filter((r) => r.profileId === profileId).map((r) => r.id));
    let remainingProfiles = state.profiles.filter((p) => p.id !== profileId);
    let cursor = state.nextId;
    let nextActiveId = state.settings.activeProfileId;
    if (remainingProfiles.length === 0) {
        const fallback = (0, focusPacks_1.makeDefaultPersonalProfile)(cursor++, nowMillis);
        remainingProfiles = [fallback];
        nextActiveId = fallback.id;
    }
    else if (nextActiveId === profileId) {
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
function applyLogRoutine(state, routineId, note = '', loggedAtMillis = Date.now(), author = null, nowMillis = Date.now()) {
    const routine = state.routines.find((r) => r.id === routineId);
    if (!routine)
        return { state, routineName: 'Routine', triggeredNames: [] };
    const previousLogs = state.eventLogs
        .filter((l) => l.routineId === routineId)
        .sort((a, b) => b.loggedAtMillis - a.loggedAtMillis);
    const previousLog = previousLogs[0];
    const elapsedSincePrevious = previousLog && loggedAtMillis - previousLog.loggedAtMillis >= 0
        ? loggedAtMillis - previousLog.loggedAtMillis
        : null;
    const parentRoutine = routine.dependsOnRoutineId != null
        ? state.routines.find((r) => r.id === routine.dependsOnRoutineId)
        : undefined;
    const nextDue = (0, scheduleEngine_1.computeNextDueAfterLog)(routine, loggedAtMillis);
    const triggeredNames = [];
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
            const childDue = (0, scheduleEngine_1.computeDependencyTriggeredDue)(r, loggedAtMillis);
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
    const newLog = {
        id: cursor++,
        profileId: routine.profileId,
        routineId: routine.id,
        routineNameSnapshot: routine.name,
        routineIconSnapshot: routine.iconKey,
        routineColorArgb: routine.colorArgb,
        loggedAtMillis,
        elapsedSincePreviousMillis: elapsedSincePrevious,
        triggeredByRoutineName: routine.ruleType === 'AFTER_DEPENDENCY' ? (parentRoutine?.name ?? null) : null,
        triggeredDownstreamNames: triggeredNames.join(', '),
        tagIdsCsv,
        note: note.trim(),
        loggedByUid: author?.uid ?? null,
        loggedByName: author?.displayName ?? null,
        syncUuid: (0, types_1.generateUuid)(),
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
function applySnoozeRoutine(state, routineId, snoozeMinutes, nowMillis = Date.now()) {
    const snoozedUntil = nowMillis + Math.max(1, snoozeMinutes) * 60_000;
    return {
        ...state,
        routines: state.routines.map((r) => r.id === routineId
            ? {
                ...r,
                snoozedUntilMillis: snoozedUntil,
                nextDueAtMillis: snoozedUntil,
                updatedAtMillis: nowMillis,
            }
            : r),
    };
}
/** True if two schedules would produce different slots. */
function scheduleChanged(a, b) {
    const key = (s) => s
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
function refreshSetTimesDue(state, nowMillis = Date.now()) {
    let changed = false;
    const routines = state.routines.map((r) => {
        if (r.ruleType !== 'SET_TIMES')
            return r;
        let due = null;
        if (r.isActive && r.setTimes) {
            const logs = state.eventLogs.filter((l) => l.routineId === r.id).map((l) => l.loggedAtMillis);
            due = (0, setTimesSchedule_1.evaluateRoutineSetTimes)(r, logs, nowMillis)?.current?.atMillis ?? null;
        }
        // A snooze ends once the slot it was for is over.
        const snooze = r.snoozedUntilMillis != null && due !== r.nextDueAtMillis ? null : r.snoozedUntilMillis;
        if (due === r.nextDueAtMillis && snooze === r.snoozedUntilMillis)
            return r;
        changed = true;
        return { ...r, nextDueAtMillis: due, snoozedUntilMillis: snooze };
    });
    return changed ? { ...state, routines } : state;
}
/** Applies a schedule suggestion: moves one time. Counts as a schedule change. */
function applySuggestion(state, routineId, suggestion, nowMillis = Date.now()) {
    const routines = state.routines.map((r) => {
        if (r.id !== routineId)
            return r;
        if (suggestion.kind === 'SET_TIME') {
            return r.setTimes
                ? { ...r, setTimes: { ...(0, scheduleSuggestions_1.applyTimeSuggestion)(r.setTimes, suggestion), editedAtMillis: nowMillis }, updatedAtMillis: nowMillis }
                : r;
        }
        const changed = { ...r, ...(0, scheduleSuggestions_1.suggestionChanges)(suggestion), updatedAtMillis: nowMillis };
        // Move the current due time with the change.
        let nextDue = r.nextDueAtMillis;
        if (r.isActive && r.snoozedUntilMillis == null) {
            if (suggestion.kind === 'DELAY') {
                nextDue = nextDue == null ? null : nextDue + (changed.dependencyDelayMinutes - r.dependencyDelayMinutes) * 60_000;
            }
            else if (r.lastLoggedAtMillis != null) {
                nextDue = (0, scheduleEngine_1.computeNextDueAfterLog)(changed, r.lastLoggedAtMillis);
            }
        }
        return { ...changed, nextDueAtMillis: nextDue };
    });
    // No edit cooldown here: the applied value now matches the logs, so it won't be suggested
    // again, and the routine's other suggestions stay.
    return refreshSetTimesDue({ ...state, routines }, nowMillis);
}
/** Notes when this device changed a routine's schedule, for the suggestion cooldown. */
function withScheduleEdited(settings, syncUuid, nowMillis) {
    const cutoff = nowMillis - scheduleSuggestions_1.EDIT_COOLDOWN_DAYS * 86_400_000;
    const kept = Object.fromEntries(Object.entries(settings.scheduleEditedAt ?? {}).filter(([, t]) => t > cutoff));
    return { ...settings, scheduleEditedAt: { ...kept, [syncUuid]: nowMillis } };
}
/** "Not now": hides a suggestion on this device for DISMISS_DAYS. */
/** "Show Again": bring back suggestions hidden with "Hide for 30 Days". */
function applyShowSuggestionsAgain(state, keys) {
    const drop = new Set(keys);
    const kept = Object.fromEntries(Object.entries(state.settings.dismissedSuggestions ?? {}).filter(([k]) => !drop.has(k)));
    return { ...state, settings: { ...state.settings, dismissedSuggestions: kept } };
}
function applyDismissSuggestion(state, key, nowMillis = Date.now()) {
    // Drop expired entries while we're here.
    const kept = Object.fromEntries(Object.entries(state.settings.dismissedSuggestions ?? {}).filter(([, until]) => until > nowMillis));
    return {
        ...state,
        settings: {
            ...state.settings,
            dismissedSuggestions: { ...kept, [key]: nowMillis + scheduleSuggestions_1.DISMISS_DAYS * 86_400_000 },
        },
    };
}
/** "Reset tally": stop counting missed slots before now. */
function applyResetSetTimesTally(state, routineId, nowMillis = Date.now()) {
    return refreshSetTimesDue({
        ...state,
        routines: state.routines.map((r) => r.id === routineId && r.setTimes
            ? { ...r, setTimes: { ...r.setTimes, tallyResetAtMillis: nowMillis }, updatedAtMillis: nowMillis }
            : r),
    }, nowMillis);
}
function applySaveRoutine(state, input, nowMillis = Date.now()) {
    let cursor = state.nextId;
    const profiles = [...state.profiles];
    let targetProfileId = state.settings.activeProfileId;
    if (!profiles.some((p) => p.id === targetProfileId)) {
        if (profiles.length > 0) {
            targetProfileId = profiles[0].id;
        }
        else {
            const p = (0, focusPacks_1.makeDefaultPersonalProfile)(cursor++, nowMillis);
            profiles.push(p);
            targetProfileId = p.id;
        }
    }
    const existing = input.existingId != null ? state.routines.find((r) => r.id === input.existingId) : undefined;
    const isNew = !existing;
    const isActive = existing ? existing.isActive : true;
    const cleanName = input.name.trim();
    const candidate = {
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
        dependsOnRoutineId: input.ruleType === 'AFTER_DEPENDENCY' ? input.dependsOnRoutineId : null,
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
        syncUuid: existing?.syncUuid ?? (0, types_1.generateUuid)(),
        updatedAtMillis: nowMillis,
        setTimes: input.setTimes != null
            ? {
                ...input.setTimes,
                // Changing the schedule starts the tally again from now; other edits keep it.
                editedAtMillis: existing?.setTimes && !scheduleChanged(existing.setTimes, input.setTimes)
                    ? existing.setTimes.editedAtMillis
                    : nowMillis,
                tallyResetAtMillis: existing?.setTimes?.tallyResetAtMillis ?? null,
            }
            : (existing?.setTimes ?? null),
    };
    let computedNextDue;
    if (!candidate.isActive) {
        computedNextDue = null;
    }
    else if (isNew && input.startTimerImmediately) {
        computedNextDue = (0, scheduleEngine_1.computeInitialNextDue)(candidate, nowMillis);
    }
    else if (!isNew && candidate.ruleType === 'AFTER_COMPLETION' && candidate.lastLoggedAtMillis != null) {
        computedNextDue = (0, scheduleEngine_1.computeNextDueAfterLog)(candidate, candidate.lastLoggedAtMillis);
    }
    else if (!isNew && candidate.ruleType === 'DAILY_LOOP') {
        computedNextDue = (0, scheduleEngine_1.computeNextDailyLoopOccurrence)(nowMillis, candidate.intervalMinutes, candidate.loopWindowStartMinutes, candidate.loopWindowEndMinutes);
    }
    else if (candidate.ruleType === 'AFTER_DEPENDENCY') {
        computedNextDue = candidate.nextDueAtMillis;
    }
    else if (candidate.ruleType === 'MANUAL_ONLY') {
        computedNextDue = null;
    }
    else {
        computedNextDue = candidate.nextDueAtMillis;
    }
    const finalEntity = {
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
function scheduleFieldsChanged(a, b) {
    return (a.ruleType !== b.ruleType ||
        a.intervalMinutes !== b.intervalMinutes ||
        a.loopWindowStartMinutes !== b.loopWindowStartMinutes ||
        a.loopWindowEndMinutes !== b.loopWindowEndMinutes ||
        a.dependsOnRoutineId !== b.dependsOnRoutineId ||
        a.dependencyDelayMinutes !== b.dependencyDelayMinutes);
}
function applyToggleRoutineActive(state, routineId, active, nowMillis = Date.now()) {
    return {
        ...state,
        routines: state.routines.map((r) => {
            if (r.id !== routineId)
                return r;
            const nextDue = active
                ? (r.nextDueAtMillis ?? (0, scheduleEngine_1.computeInitialNextDue)({ ...r, isActive: true }, nowMillis))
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
function applyDeleteRoutine(state, routineId, nowMillis = Date.now()) {
    const existing = state.routines.find((r) => r.id === routineId);
    const tombstones = [...state.tombstones];
    if (existing) {
        const rec = {
            syncUuid: existing.syncUuid,
            entityType: 'ROUTINE',
            deletedAtMillis: nowMillis,
        };
        const idx = tombstones.findIndex((t) => t.syncUuid === existing.syncUuid);
        if (idx >= 0)
            tombstones[idx] = rec;
        else
            tombstones.push(rec);
    }
    return {
        ...state,
        routines: state.routines
            .filter((r) => r.id !== routineId)
            .map((r) => r.dependsOnRoutineId === routineId ? { ...r, dependsOnRoutineId: null } : r),
        crossRefs: state.crossRefs.filter((cr) => cr.routineId !== routineId),
        eventLogs: state.eventLogs.map((l) => l.routineId === routineId ? { ...l, routineId: null } : l),
        tombstones,
    };
}
function applySaveTag(state, tagId, name, colorArgb, iconKey, nowMillis = Date.now()) {
    if (!name.trim())
        return state;
    let cursor = state.nextId;
    const profiles = [...state.profiles];
    let targetProfileId = state.settings.activeProfileId;
    if (!profiles.some((p) => p.id === targetProfileId)) {
        if (profiles.length > 0)
            targetProfileId = profiles[0].id;
        else {
            const p = (0, focusPacks_1.makeDefaultPersonalProfile)(cursor++, nowMillis);
            profiles.push(p);
            targetProfileId = p.id;
        }
    }
    const existing = tagId != null ? state.tags.find((t) => t.id === tagId) : undefined;
    const tagEntity = {
        id: existing?.id ?? cursor++,
        profileId: existing?.profileId ?? targetProfileId,
        name: name.trim(),
        colorArgb,
        iconKey,
        syncUuid: existing?.syncUuid ?? (0, types_1.generateUuid)(),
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
function applyDeleteTag(state, tagId, nowMillis = Date.now()) {
    const existing = state.tags.find((t) => t.id === tagId);
    const tombstones = [...state.tombstones];
    if (existing) {
        const rec = {
            syncUuid: existing.syncUuid,
            entityType: 'TAG',
            deletedAtMillis: nowMillis,
        };
        const idx = tombstones.findIndex((t) => t.syncUuid === existing.syncUuid);
        if (idx >= 0)
            tombstones[idx] = rec;
        else
            tombstones.push(rec);
    }
    return {
        ...state,
        tags: state.tags.filter((t) => t.id !== tagId),
        crossRefs: state.crossRefs.filter((cr) => cr.tagId !== tagId),
        tombstones,
    };
}
function applyUpdateLogEntry(state, logId, newLoggedAtMillis, newNote, nowMillis = Date.now()) {
    const existing = state.eventLogs.find((l) => l.id === logId);
    if (!existing)
        return { state, adjustedNames: [] };
    let logs = state.eventLogs.map((l) => l.id === logId
        ? {
            ...l,
            loggedAtMillis: newLoggedAtMillis,
            note: newNote.trim(),
            updatedAtMillis: nowMillis,
        }
        : l);
    const routineId = existing.routineId;
    if (routineId == null) {
        return { state: { ...state, eventLogs: logs }, adjustedNames: [] };
    }
    const routineLogs = logs
        .filter((l) => l.routineId === routineId)
        .sort((a, b) => a.loggedAtMillis - b.loggedAtMillis);
    const gapByLogId = new Map();
    for (let i = 0; i < routineLogs.length; i++) {
        const item = routineLogs[i];
        const expectedGap = i === 0 ? null : Math.max(0, item.loggedAtMillis - routineLogs[i - 1].loggedAtMillis);
        if (item.elapsedSincePreviousMillis !== expectedGap) {
            gapByLogId.set(item.id, expectedGap);
        }
    }
    if (gapByLogId.size > 0) {
        logs = logs.map((l) => gapByLogId.has(l.id)
            ? {
                ...l,
                elapsedSincePreviousMillis: gapByLogId.get(l.id) ?? null,
                updatedAtMillis: nowMillis,
            }
            : l);
    }
    const routine = state.routines.find((r) => r.id === routineId);
    const latestLog = routineLogs[routineLogs.length - 1];
    if (!routine || !latestLog) {
        return { state: { ...state, eventLogs: logs }, adjustedNames: [] };
    }
    const adjustedNames = [];
    let routines = state.routines;
    if (routine.lastLoggedAtMillis !== latestLog.loggedAtMillis) {
        const recalculatedDue = routine.isActive &&
            routine.nextDueAtMillis != null &&
            (routine.ruleType === 'AFTER_COMPLETION' || routine.ruleType === 'DAILY_LOOP')
            ? (0, scheduleEngine_1.computeNextDueAfterLog)(routine, latestLog.loggedAtMillis)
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
                    snoozedUntilMillis: recalculatedDue !== r.nextDueAtMillis ? null : r.snoozedUntilMillis,
                    updatedAtMillis: nowMillis,
                };
            }
            if (r.dependsOnRoutineId === routineId &&
                r.isActive &&
                r.ruleType === 'AFTER_DEPENDENCY' &&
                r.nextDueAtMillis != null) {
                const childDue = (0, scheduleEngine_1.computeDependencyTriggeredDue)(r, latestLog.loggedAtMillis);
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
function applyDeleteLog(state, logId, nowMillis = Date.now()) {
    const existing = state.eventLogs.find((l) => l.id === logId);
    const tombstones = [...state.tombstones];
    if (existing) {
        const rec = {
            syncUuid: existing.syncUuid,
            entityType: 'EVENT_LOG',
            deletedAtMillis: nowMillis,
        };
        const idx = tombstones.findIndex((t) => t.syncUuid === existing.syncUuid);
        if (idx >= 0)
            tombstones[idx] = rec;
        else
            tombstones.push(rec);
    }
    return {
        ...state,
        eventLogs: state.eventLogs.filter((l) => l.id !== logId),
        tombstones,
    };
}
