"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.exportSnapshot = exportSnapshot;
exports.mergeSnapshot = mergeSnapshot;
exports.replaceWithSnapshot = replaceWithSnapshot;
const focusPacks_1 = require("../models/focusPacks");
const syncTypes_1 = require("./syncTypes");
function exportSnapshot(db, includeSettings = true, nowMillis = Date.now()) {
    const profileUuidById = new Map(db.profiles.map((p) => [p.id, p.syncUuid]));
    const routineUuidById = new Map(db.routines.map((r) => [r.id, r.syncUuid]));
    const tagUuidById = new Map(db.tags.map((t) => [t.id, t.syncUuid]));
    const tagUuidsByRoutineId = new Map();
    for (const cr of db.crossRefs) {
        const tUuid = tagUuidById.get(cr.tagId);
        if (!tUuid)
            continue;
        const arr = tagUuidsByRoutineId.get(cr.routineId) ?? [];
        arr.push(tUuid);
        tagUuidsByRoutineId.set(cr.routineId, arr);
    }
    const activeProfileUuid = profileUuidById.get(db.settings.activeProfileId) ??
        db.profiles[0]?.syncUuid ??
        null;
    const settings = includeSettings
        ? {
            themePreference: db.settings.themePreference,
            useDynamicColor: db.settings.useDynamicColor,
            notificationsEnabled: db.settings.notificationsEnabled,
            defaultLeadMinutes: db.settings.defaultLeadMinutes,
            defaultSnoozeMinutes: db.settings.defaultSnoozeMinutes,
            quietHoursEnabled: db.settings.quietHoursEnabled,
            quietStartMinutes: db.settings.quietStartMinutes,
            quietEndMinutes: db.settings.quietEndMinutes,
            use24HourFormat: db.settings.use24HourFormat,
            showSecondsInTimers: db.settings.showSecondsInTimers,
            activeProfileSyncUuid: activeProfileUuid,
        }
        : null;
    return {
        // Schema 1 apps can still read everything until a routine uses At Set Times.
        schemaVersion: db.routines.some((r) => r.ruleType === 'SET_TIMES')
            ? syncTypes_1.CURRENT_BACKUP_SCHEMA_VERSION
            : 1,
        exportedAtMillis: nowMillis,
        deviceId: db.settings.deviceId,
        settings,
        profiles: db.profiles.map((p) => ({
            syncUuid: p.syncUuid,
            name: p.name,
            iconKey: p.iconKey,
            colorArgb: p.colorArgb,
            packKey: p.packKey,
            createdAtMillis: p.createdAtMillis,
            updatedAtMillis: p.updatedAtMillis,
            isShared: p.isShared,
            ownerUid: p.ownerUid,
            inviteCode: p.inviteCode,
            inviteExpiresAtMillis: p.inviteExpiresAtMillis ?? null,
            memberUids: [...p.memberUids],
            memberNames: { ...p.memberNames },
        })),
        tags: db.tags.flatMap((t) => {
            const pUuid = profileUuidById.get(t.profileId);
            if (!pUuid)
                return [];
            return [
                {
                    syncUuid: t.syncUuid,
                    profileSyncUuid: pUuid,
                    name: t.name,
                    colorArgb: t.colorArgb,
                    iconKey: t.iconKey,
                    updatedAtMillis: t.updatedAtMillis,
                },
            ];
        }),
        routines: db.routines.flatMap((r) => {
            const pUuid = profileUuidById.get(r.profileId);
            if (!pUuid)
                return [];
            return [
                {
                    syncUuid: r.syncUuid,
                    profileSyncUuid: pUuid,
                    name: r.name,
                    notes: r.notes,
                    iconKey: r.iconKey,
                    colorArgb: r.colorArgb,
                    ruleType: r.ruleType,
                    setTimes: r.setTimes ?? null,
                    intervalMinutes: r.intervalMinutes,
                    loopWindowStartMinutes: r.loopWindowStartMinutes,
                    loopWindowEndMinutes: r.loopWindowEndMinutes,
                    dependsOnSyncUuid: r.dependsOnRoutineId != null ? (routineUuidById.get(r.dependsOnRoutineId) ?? null) : null,
                    dependencyDelayMinutes: r.dependencyDelayMinutes,
                    reminderEnabled: r.reminderEnabled,
                    alertQuality: r.alertQuality,
                    reminderOffsetMinutes: r.reminderOffsetMinutes,
                    customReminderText: r.customReminderText,
                    isActive: r.isActive,
                    nextDueAtMillis: r.nextDueAtMillis,
                    lastLoggedAtMillis: r.lastLoggedAtMillis,
                    snoozedUntilMillis: r.snoozedUntilMillis,
                    tagSyncUuids: tagUuidsByRoutineId.get(r.id) ?? [],
                    createdAtMillis: r.createdAtMillis,
                    updatedAtMillis: r.updatedAtMillis,
                },
            ];
        }),
        eventLogs: db.eventLogs.flatMap((l) => {
            const pUuid = profileUuidById.get(l.profileId);
            if (!pUuid)
                return [];
            const mappedTagUuids = l.tagIdsCsv
                .split(',')
                .map((s) => Number.parseInt(s.trim(), 10))
                .map((tid) => (Number.isNaN(tid) ? undefined : tagUuidById.get(tid)))
                .filter((u) => Boolean(u))
                .join(',');
            return [
                {
                    syncUuid: l.syncUuid,
                    profileSyncUuid: pUuid,
                    routineSyncUuid: l.routineId != null ? (routineUuidById.get(l.routineId) ?? null) : null,
                    routineNameSnapshot: l.routineNameSnapshot,
                    routineIconSnapshot: l.routineIconSnapshot,
                    routineColorArgb: l.routineColorArgb,
                    loggedAtMillis: l.loggedAtMillis,
                    elapsedSincePreviousMillis: l.elapsedSincePreviousMillis,
                    triggeredByRoutineName: l.triggeredByRoutineName,
                    triggeredDownstreamNames: l.triggeredDownstreamNames,
                    tagSyncUuidsCsv: mappedTagUuids,
                    note: l.note,
                    loggedByUid: l.loggedByUid,
                    loggedByName: l.loggedByName,
                    updatedAtMillis: l.updatedAtMillis,
                },
            ];
        }),
        tombstones: db.tombstones.map((t) => ({
            syncUuid: t.syncUuid,
            entityType: t.entityType,
            deletedAtMillis: t.deletedAtMillis,
        })),
    };
}
function sameStringArray(a, b) {
    if (a.length !== b.length)
        return false;
    return a.every((v, i) => v === b[i]);
}
function sameRecord(a, b) {
    const keysA = Object.keys(a);
    const keysB = Object.keys(b);
    if (keysA.length !== keysB.length)
        return false;
    return keysA.every((k) => a[k] === b[k]);
}
function applyPortableSettings(current, portable) {
    const theme = portable.themePreference === 'LIGHT' ||
        portable.themePreference === 'DARK' ||
        portable.themePreference === 'SYSTEM'
        ? portable.themePreference
        : current.themePreference;
    return {
        ...current,
        themePreference: theme,
        useDynamicColor: portable.useDynamicColor,
        notificationsEnabled: portable.notificationsEnabled,
        defaultLeadMinutes: portable.defaultLeadMinutes,
        defaultSnoozeMinutes: portable.defaultSnoozeMinutes,
        quietHoursEnabled: portable.quietHoursEnabled,
        quietStartMinutes: portable.quietStartMinutes,
        quietEndMinutes: portable.quietEndMinutes,
        use24HourFormat: portable.use24HourFormat,
        showSecondsInTimers: portable.showSecondsInTimers,
    };
}
function mergeSnapshot(db, remote, applyPortable = false) {
    let cursor = db.nextId;
    let inserted = 0;
    let updated = 0;
    let deleted = 0;
    const tombMap = new Map();
    db.tombstones.forEach((t) => tombMap.set(t.syncUuid, { ...t }));
    for (const rTomb of remote.tombstones) {
        const existing = tombMap.get(rTomb.syncUuid);
        if (!existing || rTomb.deletedAtMillis > existing.deletedAtMillis) {
            tombMap.set(rTomb.syncUuid, {
                syncUuid: rTomb.syncUuid,
                entityType: rTomb.entityType,
                deletedAtMillis: rTomb.deletedAtMillis,
            });
        }
    }
    // 1. Profiles (Latest Edit Wins)
    const profilesByUuid = new Map();
    db.profiles.forEach((p) => profilesByUuid.set(p.syncUuid, { ...p }));
    for (const rp of remote.profiles) {
        const tomb = tombMap.get(rp.syncUuid);
        if (tomb && tomb.deletedAtMillis >= rp.updatedAtMillis)
            continue;
        const local = profilesByUuid.get(rp.syncUuid);
        if (!local) {
            profilesByUuid.set(rp.syncUuid, {
                id: cursor++,
                name: rp.name,
                iconKey: rp.iconKey,
                colorArgb: rp.colorArgb,
                packKey: rp.packKey,
                createdAtMillis: rp.createdAtMillis,
                syncUuid: rp.syncUuid,
                updatedAtMillis: rp.updatedAtMillis,
                isShared: rp.isShared,
                ownerUid: rp.ownerUid,
                inviteCode: rp.inviteCode,
                inviteExpiresAtMillis: rp.inviteExpiresAtMillis ?? null,
                memberUids: [...rp.memberUids],
                memberNames: { ...rp.memberNames },
            });
            tombMap.delete(rp.syncUuid);
            inserted++;
        }
        else if (rp.updatedAtMillis > local.updatedAtMillis) {
            profilesByUuid.set(rp.syncUuid, {
                ...local,
                name: rp.name,
                iconKey: rp.iconKey,
                colorArgb: rp.colorArgb,
                packKey: rp.packKey,
                updatedAtMillis: rp.updatedAtMillis,
                isShared: rp.isShared,
                ownerUid: rp.ownerUid,
                inviteCode: rp.inviteCode,
                inviteExpiresAtMillis: rp.inviteExpiresAtMillis ?? null,
                memberUids: [...rp.memberUids],
                memberNames: { ...rp.memberNames },
            });
            updated++;
        }
        else if (rp.isShared &&
            (!local.isShared ||
                !sameStringArray(rp.memberUids, local.memberUids) ||
                !sameRecord(rp.memberNames, local.memberNames) ||
                rp.inviteCode !== local.inviteCode ||
                (rp.inviteExpiresAtMillis ?? null) !== (local.inviteExpiresAtMillis ?? null))) {
            profilesByUuid.set(rp.syncUuid, {
                ...local,
                isShared: rp.isShared,
                ownerUid: rp.ownerUid ?? local.ownerUid,
                // The cloud decides the current code: none after it's used, revoked, or retired.
                inviteCode: rp.inviteCode,
                inviteExpiresAtMillis: rp.inviteExpiresAtMillis ?? null,
                memberUids: rp.memberUids.length > 0 ? [...rp.memberUids] : local.memberUids,
                memberNames: Object.keys(rp.memberNames).length > 0 ? { ...rp.memberNames } : local.memberNames,
            });
            updated++;
        }
    }
    for (const [uuid, localP] of Array.from(profilesByUuid.entries())) {
        const tomb = tombMap.get(uuid);
        if (tomb &&
            tomb.entityType === 'PROFILE' &&
            tomb.deletedAtMillis > localP.updatedAtMillis &&
            profilesByUuid.size > 1) {
            profilesByUuid.delete(uuid);
            deleted++;
        }
    }
    const profileIdByUuid = new Map();
    const validProfileIds = new Set();
    profilesByUuid.forEach((p, uuid) => {
        profileIdByUuid.set(uuid, p.id);
        validProfileIds.add(p.id);
    });
    // 2. Tags (Latest Edit Wins)
    const tagsByUuid = new Map();
    db.tags
        .filter((t) => validProfileIds.has(t.profileId))
        .forEach((t) => tagsByUuid.set(t.syncUuid, { ...t }));
    for (const rt of remote.tags) {
        const tomb = tombMap.get(rt.syncUuid);
        if (tomb && tomb.deletedAtMillis >= rt.updatedAtMillis)
            continue;
        const targetProfileId = profileIdByUuid.get(rt.profileSyncUuid);
        if (targetProfileId == null)
            continue;
        const local = tagsByUuid.get(rt.syncUuid);
        if (!local) {
            tagsByUuid.set(rt.syncUuid, {
                id: cursor++,
                profileId: targetProfileId,
                name: rt.name,
                colorArgb: rt.colorArgb,
                iconKey: rt.iconKey,
                syncUuid: rt.syncUuid,
                updatedAtMillis: rt.updatedAtMillis,
            });
            tombMap.delete(rt.syncUuid);
            inserted++;
        }
        else if (rt.updatedAtMillis > local.updatedAtMillis) {
            tagsByUuid.set(rt.syncUuid, {
                ...local,
                profileId: targetProfileId,
                name: rt.name,
                colorArgb: rt.colorArgb,
                iconKey: rt.iconKey,
                updatedAtMillis: rt.updatedAtMillis,
            });
            updated++;
        }
    }
    for (const [uuid, localT] of Array.from(tagsByUuid.entries())) {
        const tomb = tombMap.get(uuid);
        if (tomb && tomb.entityType === 'TAG' && tomb.deletedAtMillis > localT.updatedAtMillis) {
            tagsByUuid.delete(uuid);
            deleted++;
        }
    }
    const tagIdByUuid = new Map();
    const validTagIds = new Set();
    tagsByUuid.forEach((t, uuid) => {
        tagIdByUuid.set(uuid, t.id);
        validTagIds.add(t.id);
    });
    // 3. Routines Pass 1
    const routinesByUuid = new Map();
    db.routines
        .filter((r) => validProfileIds.has(r.profileId))
        .forEach((r) => routinesByUuid.set(r.syncUuid, { ...r }));
    const routinesNeedingLinks = [];
    for (const rr of remote.routines) {
        const tomb = tombMap.get(rr.syncUuid);
        if (tomb && tomb.deletedAtMillis >= rr.updatedAtMillis)
            continue;
        const targetProfileId = profileIdByUuid.get(rr.profileSyncUuid);
        if (targetProfileId == null)
            continue;
        const local = routinesByUuid.get(rr.syncUuid);
        if (!local) {
            routinesByUuid.set(rr.syncUuid, {
                id: cursor++,
                profileId: targetProfileId,
                name: rr.name,
                notes: rr.notes,
                iconKey: rr.iconKey,
                colorArgb: rr.colorArgb,
                ruleType: rr.ruleType,
                setTimes: rr.setTimes ?? null,
                intervalMinutes: rr.intervalMinutes,
                loopWindowStartMinutes: rr.loopWindowStartMinutes,
                loopWindowEndMinutes: rr.loopWindowEndMinutes,
                dependsOnRoutineId: null,
                dependencyDelayMinutes: rr.dependencyDelayMinutes,
                reminderEnabled: rr.reminderEnabled,
                alertQuality: rr.alertQuality,
                reminderOffsetMinutes: rr.reminderOffsetMinutes,
                customReminderText: rr.customReminderText,
                isActive: rr.isActive,
                nextDueAtMillis: rr.nextDueAtMillis,
                lastLoggedAtMillis: rr.lastLoggedAtMillis,
                snoozedUntilMillis: rr.snoozedUntilMillis,
                createdAtMillis: rr.createdAtMillis,
                syncUuid: rr.syncUuid,
                updatedAtMillis: rr.updatedAtMillis,
            });
            routinesNeedingLinks.push(rr);
            tombMap.delete(rr.syncUuid);
            inserted++;
        }
        else if (rr.updatedAtMillis > local.updatedAtMillis) {
            routinesByUuid.set(rr.syncUuid, {
                ...local,
                profileId: targetProfileId,
                name: rr.name,
                notes: rr.notes,
                iconKey: rr.iconKey,
                colorArgb: rr.colorArgb,
                ruleType: rr.ruleType,
                setTimes: rr.setTimes ?? null,
                intervalMinutes: rr.intervalMinutes,
                loopWindowStartMinutes: rr.loopWindowStartMinutes,
                loopWindowEndMinutes: rr.loopWindowEndMinutes,
                dependencyDelayMinutes: rr.dependencyDelayMinutes,
                reminderEnabled: rr.reminderEnabled,
                alertQuality: rr.alertQuality,
                reminderOffsetMinutes: rr.reminderOffsetMinutes,
                customReminderText: rr.customReminderText,
                isActive: rr.isActive,
                nextDueAtMillis: rr.nextDueAtMillis,
                lastLoggedAtMillis: rr.lastLoggedAtMillis,
                snoozedUntilMillis: rr.snoozedUntilMillis,
                updatedAtMillis: rr.updatedAtMillis,
            });
            routinesNeedingLinks.push(rr);
            updated++;
        }
    }
    for (const [uuid, localR] of Array.from(routinesByUuid.entries())) {
        const tomb = tombMap.get(uuid);
        if (tomb && tomb.entityType === 'ROUTINE' && tomb.deletedAtMillis > localR.updatedAtMillis) {
            routinesByUuid.delete(uuid);
            deleted++;
        }
    }
    const routineIdByUuid = new Map();
    const validRoutineIds = new Set();
    routinesByUuid.forEach((r, uuid) => {
        routineIdByUuid.set(uuid, r.id);
        validRoutineIds.add(r.id);
    });
    // 4. Routines Pass 2 (dependencies + crossRefs)
    let crossRefs = db.crossRefs.filter((cr) => validRoutineIds.has(cr.routineId) && validTagIds.has(cr.tagId));
    for (const rr of routinesNeedingLinks) {
        const localR = routinesByUuid.get(rr.syncUuid);
        if (!localR)
            continue;
        const resolvedDepId = rr.dependsOnSyncUuid != null ? (routineIdByUuid.get(rr.dependsOnSyncUuid) ?? null) : null;
        if (localR.dependsOnRoutineId !== resolvedDepId) {
            routinesByUuid.set(rr.syncUuid, { ...localR, dependsOnRoutineId: resolvedDepId });
        }
        const resolvedTagIds = rr.tagSyncUuids
            .map((tu) => tagIdByUuid.get(tu))
            .filter((id) => id != null);
        crossRefs = [
            ...crossRefs.filter((cr) => cr.routineId !== localR.id),
            ...Array.from(new Set(resolvedTagIds)).map((tagId) => ({ routineId: localR.id, tagId })),
        ];
    }
    // 5. Event Logs (Latest Edit Wins)
    const logsByUuid = new Map();
    db.eventLogs
        .filter((l) => validProfileIds.has(l.profileId))
        .forEach((l) => logsByUuid.set(l.syncUuid, { ...l }));
    for (const rl of remote.eventLogs) {
        const tomb = tombMap.get(rl.syncUuid);
        if (tomb && tomb.deletedAtMillis >= rl.updatedAtMillis)
            continue;
        const targetProfileId = profileIdByUuid.get(rl.profileSyncUuid);
        if (targetProfileId == null)
            continue;
        const targetRoutineId = rl.routineSyncUuid != null ? (routineIdByUuid.get(rl.routineSyncUuid) ?? null) : null;
        const mappedTagIdsCsv = rl.tagSyncUuidsCsv
            .split(',')
            .map((s) => s.trim())
            .filter(Boolean)
            .map((tu) => tagIdByUuid.get(tu))
            .filter((id) => id != null)
            .join(',');
        const local = logsByUuid.get(rl.syncUuid);
        if (!local) {
            logsByUuid.set(rl.syncUuid, {
                id: cursor++,
                profileId: targetProfileId,
                routineId: targetRoutineId,
                routineNameSnapshot: rl.routineNameSnapshot,
                routineIconSnapshot: rl.routineIconSnapshot,
                routineColorArgb: rl.routineColorArgb,
                loggedAtMillis: rl.loggedAtMillis,
                elapsedSincePreviousMillis: rl.elapsedSincePreviousMillis,
                triggeredByRoutineName: rl.triggeredByRoutineName,
                triggeredDownstreamNames: rl.triggeredDownstreamNames,
                tagIdsCsv: mappedTagIdsCsv,
                note: rl.note,
                loggedByUid: rl.loggedByUid,
                loggedByName: rl.loggedByName,
                syncUuid: rl.syncUuid,
                updatedAtMillis: rl.updatedAtMillis,
            });
            tombMap.delete(rl.syncUuid);
            inserted++;
        }
        else if (rl.updatedAtMillis > local.updatedAtMillis) {
            logsByUuid.set(rl.syncUuid, {
                ...local,
                profileId: targetProfileId,
                routineId: targetRoutineId,
                routineNameSnapshot: rl.routineNameSnapshot,
                routineIconSnapshot: rl.routineIconSnapshot,
                routineColorArgb: rl.routineColorArgb,
                loggedAtMillis: rl.loggedAtMillis,
                elapsedSincePreviousMillis: rl.elapsedSincePreviousMillis,
                triggeredByRoutineName: rl.triggeredByRoutineName,
                triggeredDownstreamNames: rl.triggeredDownstreamNames,
                tagIdsCsv: mappedTagIdsCsv,
                note: rl.note,
                loggedByUid: rl.loggedByUid,
                loggedByName: rl.loggedByName,
                updatedAtMillis: rl.updatedAtMillis,
            });
            updated++;
        }
    }
    for (const [uuid, localL] of Array.from(logsByUuid.entries())) {
        const tomb = tombMap.get(uuid);
        if (tomb && tomb.entityType === 'EVENT_LOG' && tomb.deletedAtMillis > localL.updatedAtMillis) {
            logsByUuid.delete(uuid);
            deleted++;
        }
    }
    let nextSettings = applyPortable && remote.settings
        ? applyPortableSettings(db.settings, remote.settings)
        : { ...db.settings };
    const profiles = Array.from(profilesByUuid.values());
    const preferredId = applyPortable && remote.settings?.activeProfileSyncUuid
        ? profileIdByUuid.get(remote.settings.activeProfileSyncUuid)
        : undefined;
    if (preferredId != null) {
        nextSettings = { ...nextSettings, activeProfileId: preferredId };
    }
    else if (!profiles.some((p) => p.id === nextSettings.activeProfileId)) {
        nextSettings = { ...nextSettings, activeProfileId: profiles[0]?.id ?? 0 };
    }
    const eventLogs = Array.from(logsByUuid.values()).sort((a, b) => b.loggedAtMillis - a.loggedAtMillis);
    return {
        stats: { insertedCount: inserted, updatedCount: updated, deletedCount: deleted },
        state: {
            nextId: cursor,
            profiles,
            tags: Array.from(tagsByUuid.values()),
            routines: Array.from(routinesByUuid.values()),
            crossRefs,
            eventLogs,
            tombstones: Array.from(tombMap.values()),
            settings: nextSettings,
        },
    };
}
function replaceWithSnapshot(db, snapshot, nowMillis = Date.now()) {
    let cursor = 1;
    let inserted = 0;
    const profileIdByUuid = new Map();
    const profiles = [];
    for (const p of snapshot.profiles) {
        const id = cursor++;
        profileIdByUuid.set(p.syncUuid, id);
        profiles.push({
            id,
            name: p.name,
            iconKey: p.iconKey,
            colorArgb: p.colorArgb,
            packKey: p.packKey,
            createdAtMillis: p.createdAtMillis,
            syncUuid: p.syncUuid,
            updatedAtMillis: p.updatedAtMillis,
            isShared: p.isShared,
            ownerUid: p.ownerUid,
            inviteCode: p.inviteCode,
            inviteExpiresAtMillis: p.inviteExpiresAtMillis ?? null,
            memberUids: [...p.memberUids],
            memberNames: { ...p.memberNames },
        });
        inserted++;
    }
    if (profiles.length === 0) {
        const fallback = (0, focusPacks_1.makeDefaultPersonalProfile)(cursor++, nowMillis);
        profiles.push(fallback);
        profileIdByUuid.set(fallback.syncUuid, fallback.id);
    }
    const tagIdByUuid = new Map();
    const tags = [];
    for (const t of snapshot.tags) {
        const profileId = profileIdByUuid.get(t.profileSyncUuid);
        if (profileId == null)
            continue;
        const id = cursor++;
        tagIdByUuid.set(t.syncUuid, id);
        tags.push({
            id,
            profileId,
            name: t.name,
            colorArgb: t.colorArgb,
            iconKey: t.iconKey,
            syncUuid: t.syncUuid,
            updatedAtMillis: t.updatedAtMillis,
        });
        inserted++;
    }
    const routineIdByUuid = new Map();
    const routines = [];
    for (const r of snapshot.routines) {
        const profileId = profileIdByUuid.get(r.profileSyncUuid);
        if (profileId == null)
            continue;
        const id = cursor++;
        routineIdByUuid.set(r.syncUuid, id);
        routines.push({
            id,
            profileId,
            name: r.name,
            notes: r.notes,
            iconKey: r.iconKey,
            colorArgb: r.colorArgb,
            ruleType: r.ruleType,
            setTimes: r.setTimes ?? null,
            intervalMinutes: r.intervalMinutes,
            loopWindowStartMinutes: r.loopWindowStartMinutes,
            loopWindowEndMinutes: r.loopWindowEndMinutes,
            dependsOnRoutineId: null,
            dependencyDelayMinutes: r.dependencyDelayMinutes,
            reminderEnabled: r.reminderEnabled,
            alertQuality: r.alertQuality,
            reminderOffsetMinutes: r.reminderOffsetMinutes,
            customReminderText: r.customReminderText,
            isActive: r.isActive,
            nextDueAtMillis: r.nextDueAtMillis,
            lastLoggedAtMillis: r.lastLoggedAtMillis,
            snoozedUntilMillis: r.snoozedUntilMillis,
            createdAtMillis: r.createdAtMillis,
            syncUuid: r.syncUuid,
            updatedAtMillis: r.updatedAtMillis,
        });
        inserted++;
    }
    const crossRefs = [];
    for (const rr of snapshot.routines) {
        const id = routineIdByUuid.get(rr.syncUuid);
        if (id == null)
            continue;
        const depId = rr.dependsOnSyncUuid ? (routineIdByUuid.get(rr.dependsOnSyncUuid) ?? null) : null;
        if (depId != null) {
            const target = routines.find((x) => x.id === id);
            if (target)
                target.dependsOnRoutineId = depId;
        }
        const resolvedTags = Array.from(new Set(rr.tagSyncUuids
            .map((tu) => tagIdByUuid.get(tu))
            .filter((tid) => tid != null)));
        resolvedTags.forEach((tagId) => crossRefs.push({ routineId: id, tagId }));
    }
    const eventLogs = [];
    for (const l of snapshot.eventLogs) {
        const profileId = profileIdByUuid.get(l.profileSyncUuid);
        if (profileId == null)
            continue;
        const routineId = l.routineSyncUuid ? (routineIdByUuid.get(l.routineSyncUuid) ?? null) : null;
        const tagIdsCsv = l.tagSyncUuidsCsv
            .split(',')
            .map((s) => s.trim())
            .filter(Boolean)
            .map((tu) => tagIdByUuid.get(tu))
            .filter((tid) => tid != null)
            .join(',');
        eventLogs.push({
            id: cursor++,
            profileId,
            routineId,
            routineNameSnapshot: l.routineNameSnapshot,
            routineIconSnapshot: l.routineIconSnapshot,
            routineColorArgb: l.routineColorArgb,
            loggedAtMillis: l.loggedAtMillis,
            elapsedSincePreviousMillis: l.elapsedSincePreviousMillis,
            triggeredByRoutineName: l.triggeredByRoutineName,
            triggeredDownstreamNames: l.triggeredDownstreamNames,
            tagIdsCsv,
            note: l.note,
            loggedByUid: l.loggedByUid,
            loggedByName: l.loggedByName,
            syncUuid: l.syncUuid,
            updatedAtMillis: l.updatedAtMillis,
        });
        inserted++;
    }
    eventLogs.sort((a, b) => b.loggedAtMillis - a.loggedAtMillis);
    let nextSettings = snapshot.settings
        ? applyPortableSettings(db.settings, snapshot.settings)
        : { ...db.settings };
    if (snapshot.profiles.length > 0) {
        nextSettings = { ...nextSettings, hasCompletedOnboarding: true };
    }
    const preferredId = snapshot.settings?.activeProfileSyncUuid
        ? profileIdByUuid.get(snapshot.settings.activeProfileSyncUuid)
        : undefined;
    nextSettings = {
        ...nextSettings,
        activeProfileId: preferredId ?? profiles[0]?.id ?? 0,
    };
    return {
        stats: { insertedCount: inserted, updatedCount: 0, deletedCount: 0 },
        state: {
            nextId: cursor,
            profiles,
            tags,
            routines,
            crossRefs,
            eventLogs,
            tombstones: snapshot.tombstones.map((t) => ({
                syncUuid: t.syncUuid,
                entityType: t.entityType,
                deletedAtMillis: t.deletedAtMillis,
            })),
            settings: nextSettings,
        },
    };
}
