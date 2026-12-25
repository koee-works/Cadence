"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.encodeBackupJson = encodeBackupJson;
exports.decodeBackupJson = decodeBackupJson;
exports.buildBackupPreview = buildBackupPreview;
const setTimesSchedule_1 = require("../engine/setTimesSchedule");
const colorCodec_1 = require("../utils/colorCodec");
const VALID_RULES = [
    'AFTER_COMPLETION',
    'DAILY_LOOP',
    'AFTER_DEPENDENCY',
    'MANUAL_ONLY',
    'SET_TIMES',
];
const VALID_ALERTS = [
    'SILENT_NOTIFICATION',
    'STANDARD_NOTIFICATION',
    'ALARM',
];
const VALID_TOMB_TYPES = ['PROFILE', 'ROUTINE', 'TAG', 'EVENT_LOG'];
function optNullableString(obj, key) {
    const val = obj[key];
    if (typeof val !== 'string')
        return null;
    const trimmed = val.trim();
    return trimmed.length > 0 ? trimmed : null;
}
function optNumber(obj, key, fallback) {
    const val = obj[key];
    return typeof val === 'number' && Number.isFinite(val) ? val : fallback;
}
function optNullableNumber(obj, key) {
    const val = obj[key];
    return typeof val === 'number' && Number.isFinite(val) ? val : null;
}
function encodeBackupJson(snapshot, pretty = true) {
    const payload = {
        schemaVersion: snapshot.schemaVersion,
        exportedAtMillis: snapshot.exportedAtMillis,
        deviceId: snapshot.deviceId,
    };
    if (snapshot.settings) {
        const s = snapshot.settings;
        const settingsObj = {
            themePreference: s.themePreference,
            useDynamicColor: s.useDynamicColor,
            notificationsEnabled: s.notificationsEnabled,
            defaultLeadMinutes: s.defaultLeadMinutes,
            defaultSnoozeMinutes: s.defaultSnoozeMinutes,
            quietHoursEnabled: s.quietHoursEnabled,
            quietStartMinutes: s.quietStartMinutes,
            quietEndMinutes: s.quietEndMinutes,
            use24HourFormat: s.use24HourFormat,
            showSecondsInTimers: s.showSecondsInTimers,
        };
        if (s.activeProfileSyncUuid) {
            settingsObj.activeProfileSyncUuid = s.activeProfileSyncUuid;
        }
        payload.settings = settingsObj;
    }
    payload.profiles = snapshot.profiles.map((p) => {
        const obj = {
            syncUuid: p.syncUuid,
            name: p.name,
            iconKey: p.iconKey,
            colorArgb: p.colorArgb,
            createdAtMillis: p.createdAtMillis,
            updatedAtMillis: p.updatedAtMillis,
            isShared: p.isShared,
        };
        if (p.packKey)
            obj.packKey = p.packKey;
        if (p.ownerUid)
            obj.ownerUid = p.ownerUid;
        if (p.inviteCode)
            obj.inviteCode = p.inviteCode;
        if (p.memberUids.length > 0)
            obj.memberUids = p.memberUids;
        if (Object.keys(p.memberNames).length > 0)
            obj.memberNames = p.memberNames;
        return obj;
    });
    payload.tags = snapshot.tags.map((t) => ({
        syncUuid: t.syncUuid,
        profileSyncUuid: t.profileSyncUuid,
        name: t.name,
        colorArgb: t.colorArgb,
        iconKey: t.iconKey,
        updatedAtMillis: t.updatedAtMillis,
    }));
    payload.routines = snapshot.routines.map((r) => {
        const obj = {
            syncUuid: r.syncUuid,
            profileSyncUuid: r.profileSyncUuid,
            name: r.name,
            notes: r.notes,
            iconKey: r.iconKey,
            colorArgb: r.colorArgb,
            ruleType: r.ruleType,
            setTimes: r.setTimes ?? null,
            intervalMinutes: r.intervalMinutes,
            loopWindowStartMinutes: r.loopWindowStartMinutes,
            loopWindowEndMinutes: r.loopWindowEndMinutes,
            dependencyDelayMinutes: r.dependencyDelayMinutes,
            reminderEnabled: r.reminderEnabled,
            alertQuality: r.alertQuality,
            reminderOffsetMinutes: r.reminderOffsetMinutes,
            customReminderText: r.customReminderText,
            isActive: r.isActive,
            tagSyncUuids: r.tagSyncUuids,
            createdAtMillis: r.createdAtMillis,
            updatedAtMillis: r.updatedAtMillis,
        };
        if (r.dependsOnSyncUuid)
            obj.dependsOnSyncUuid = r.dependsOnSyncUuid;
        if (r.nextDueAtMillis != null)
            obj.nextDueAtMillis = r.nextDueAtMillis;
        if (r.lastLoggedAtMillis != null)
            obj.lastLoggedAtMillis = r.lastLoggedAtMillis;
        if (r.snoozedUntilMillis != null)
            obj.snoozedUntilMillis = r.snoozedUntilMillis;
        return obj;
    });
    payload.eventLogs = snapshot.eventLogs.map((l) => {
        const obj = {
            syncUuid: l.syncUuid,
            profileSyncUuid: l.profileSyncUuid,
            routineNameSnapshot: l.routineNameSnapshot,
            routineIconSnapshot: l.routineIconSnapshot,
            routineColorArgb: l.routineColorArgb,
            loggedAtMillis: l.loggedAtMillis,
            triggeredDownstreamNames: l.triggeredDownstreamNames,
            tagSyncUuidsCsv: l.tagSyncUuidsCsv,
            note: l.note,
            updatedAtMillis: l.updatedAtMillis,
        };
        if (l.routineSyncUuid)
            obj.routineSyncUuid = l.routineSyncUuid;
        if (l.elapsedSincePreviousMillis != null) {
            obj.elapsedSincePreviousMillis = l.elapsedSincePreviousMillis;
        }
        if (l.triggeredByRoutineName)
            obj.triggeredByRoutineName = l.triggeredByRoutineName;
        if (l.loggedByUid)
            obj.loggedByUid = l.loggedByUid;
        if (l.loggedByName)
            obj.loggedByName = l.loggedByName;
        return obj;
    });
    payload.tombstones = snapshot.tombstones.map((t) => ({
        syncUuid: t.syncUuid,
        entityType: t.entityType,
        deletedAtMillis: t.deletedAtMillis,
    }));
    return JSON.stringify(payload, null, pretty ? 2 : undefined);
}
function decodeBackupJson(rawJson) {
    const parsed = JSON.parse(rawJson);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
        throw new Error('File does not appear to be a valid Cadence backup.');
    }
    const schemaVersion = optNumber(parsed, 'schemaVersion', 0);
    if (schemaVersion < 1) {
        throw new Error('Unsupported or missing Cadence backup schemaVersion.');
    }
    if (!('profiles' in parsed) && !('routines' in parsed)) {
        throw new Error('File does not appear to be a valid Cadence backup.');
    }
    let settings = null;
    if (parsed.settings && typeof parsed.settings === 'object' && !Array.isArray(parsed.settings)) {
        const s = parsed.settings;
        settings = {
            themePreference: typeof s.themePreference === 'string' ? s.themePreference : 'SYSTEM',
            useDynamicColor: Boolean(s.useDynamicColor ?? false),
            notificationsEnabled: s.notificationsEnabled !== false,
            defaultLeadMinutes: optNumber(s, 'defaultLeadMinutes', 0),
            defaultSnoozeMinutes: optNumber(s, 'defaultSnoozeMinutes', 15),
            quietHoursEnabled: Boolean(s.quietHoursEnabled ?? false),
            quietStartMinutes: optNumber(s, 'quietStartMinutes', 22 * 60),
            quietEndMinutes: optNumber(s, 'quietEndMinutes', 7 * 60),
            use24HourFormat: Boolean(s.use24HourFormat ?? false),
            showSecondsInTimers: s.showSecondsInTimers !== false,
            activeProfileSyncUuid: optNullableString(s, 'activeProfileSyncUuid'),
        };
    }
    const rawProfiles = Array.isArray(parsed.profiles) ? parsed.profiles : [];
    const profiles = [];
    for (const item of rawProfiles) {
        if (!item || typeof item !== 'object')
            continue;
        const o = item;
        const syncUuid = typeof o.syncUuid === 'string' ? o.syncUuid.trim() : '';
        const name = typeof o.name === 'string' ? o.name.trim() : '';
        if (!syncUuid || !name)
            continue;
        const memberUids = Array.isArray(o.memberUids)
            ? Array.from(new Set(o.memberUids
                .filter((u) => typeof u === 'string')
                .map((u) => u.trim())
                .filter(Boolean)))
            : [];
        const memberNames = {};
        if (o.memberNames && typeof o.memberNames === 'object' && !Array.isArray(o.memberNames)) {
            for (const [k, v] of Object.entries(o.memberNames)) {
                if (k.trim() && typeof v === 'string' && v.trim()) {
                    memberNames[k] = v.trim();
                }
            }
        }
        profiles.push({
            syncUuid,
            name,
            iconKey: typeof o.iconKey === 'string' && o.iconKey.trim() ? o.iconKey : 'schedule',
            colorArgb: optNumber(o, 'colorArgb', colorCodec_1.DEFAULT_SAGE_COLOR_ARGB),
            packKey: optNullableString(o, 'packKey'),
            createdAtMillis: optNumber(o, 'createdAtMillis', 0),
            updatedAtMillis: optNumber(o, 'updatedAtMillis', 0),
            isShared: Boolean(o.isShared ?? false),
            ownerUid: optNullableString(o, 'ownerUid'),
            inviteCode: optNullableString(o, 'inviteCode'),
            memberUids,
            memberNames,
        });
    }
    const rawTags = Array.isArray(parsed.tags) ? parsed.tags : [];
    const tags = [];
    for (const item of rawTags) {
        if (!item || typeof item !== 'object')
            continue;
        const o = item;
        const syncUuid = typeof o.syncUuid === 'string' ? o.syncUuid.trim() : '';
        const profileSyncUuid = typeof o.profileSyncUuid === 'string' ? o.profileSyncUuid.trim() : '';
        const name = typeof o.name === 'string' ? o.name.trim() : '';
        if (!syncUuid || !profileSyncUuid || !name)
            continue;
        tags.push({
            syncUuid,
            profileSyncUuid,
            name,
            colorArgb: optNumber(o, 'colorArgb', colorCodec_1.DEFAULT_SAGE_COLOR_ARGB),
            iconKey: typeof o.iconKey === 'string' && o.iconKey.trim() ? o.iconKey : 'label',
            updatedAtMillis: optNumber(o, 'updatedAtMillis', 0),
        });
    }
    const rawRoutines = Array.isArray(parsed.routines) ? parsed.routines : [];
    const routines = [];
    for (const item of rawRoutines) {
        if (!item || typeof item !== 'object')
            continue;
        const o = item;
        const syncUuid = typeof o.syncUuid === 'string' ? o.syncUuid.trim() : '';
        const profileSyncUuid = typeof o.profileSyncUuid === 'string' ? o.profileSyncUuid.trim() : '';
        const name = typeof o.name === 'string' ? o.name.trim() : '';
        if (!syncUuid || !profileSyncUuid || !name)
            continue;
        const ruleType = VALID_RULES.includes(o.ruleType)
            ? o.ruleType
            : 'AFTER_COMPLETION';
        const alertQuality = VALID_ALERTS.includes(o.alertQuality)
            ? o.alertQuality
            : 'STANDARD_NOTIFICATION';
        const tagSyncUuids = Array.isArray(o.tagSyncUuids)
            ? o.tagSyncUuids
                .filter((t) => typeof t === 'string')
                .map((t) => t.trim())
                .filter(Boolean)
            : [];
        const setTimes = (0, setTimesSchedule_1.sanitizeSetTimes)(o.setTimes);
        routines.push({
            syncUuid,
            profileSyncUuid,
            name,
            notes: typeof o.notes === 'string' ? o.notes : '',
            iconKey: typeof o.iconKey === 'string' && o.iconKey.trim() ? o.iconKey : 'schedule',
            colorArgb: optNumber(o, 'colorArgb', colorCodec_1.DEFAULT_SAGE_COLOR_ARGB),
            ruleType: ruleType === 'SET_TIMES' && !setTimes ? 'MANUAL_ONLY' : ruleType,
            setTimes,
            intervalMinutes: Math.max(1, optNumber(o, 'intervalMinutes', 180)),
            loopWindowStartMinutes: Math.max(0, Math.min(1439, optNumber(o, 'loopWindowStartMinutes', 7 * 60))),
            loopWindowEndMinutes: Math.max(0, Math.min(1439, optNumber(o, 'loopWindowEndMinutes', 21 * 60))),
            dependsOnSyncUuid: optNullableString(o, 'dependsOnSyncUuid'),
            dependencyDelayMinutes: Math.max(0, optNumber(o, 'dependencyDelayMinutes', 0)),
            reminderEnabled: o.reminderEnabled !== false,
            alertQuality,
            reminderOffsetMinutes: Math.max(0, optNumber(o, 'reminderOffsetMinutes', 0)),
            customReminderText: typeof o.customReminderText === 'string' ? o.customReminderText : '',
            isActive: o.isActive !== false,
            nextDueAtMillis: optNullableNumber(o, 'nextDueAtMillis'),
            lastLoggedAtMillis: optNullableNumber(o, 'lastLoggedAtMillis'),
            snoozedUntilMillis: optNullableNumber(o, 'snoozedUntilMillis'),
            tagSyncUuids,
            createdAtMillis: optNumber(o, 'createdAtMillis', 0),
            updatedAtMillis: optNumber(o, 'updatedAtMillis', 0),
        });
    }
    const rawLogs = Array.isArray(parsed.eventLogs) ? parsed.eventLogs : [];
    const eventLogs = [];
    for (const item of rawLogs) {
        if (!item || typeof item !== 'object')
            continue;
        const o = item;
        const syncUuid = typeof o.syncUuid === 'string' ? o.syncUuid.trim() : '';
        const profileSyncUuid = typeof o.profileSyncUuid === 'string' ? o.profileSyncUuid.trim() : '';
        if (!syncUuid || !profileSyncUuid)
            continue;
        eventLogs.push({
            syncUuid,
            profileSyncUuid,
            routineSyncUuid: optNullableString(o, 'routineSyncUuid'),
            routineNameSnapshot: typeof o.routineNameSnapshot === 'string' && o.routineNameSnapshot.trim()
                ? o.routineNameSnapshot
                : 'Routine',
            routineIconSnapshot: typeof o.routineIconSnapshot === 'string' && o.routineIconSnapshot.trim()
                ? o.routineIconSnapshot
                : 'schedule',
            routineColorArgb: optNumber(o, 'routineColorArgb', colorCodec_1.DEFAULT_SAGE_COLOR_ARGB),
            loggedAtMillis: optNumber(o, 'loggedAtMillis', 0),
            elapsedSincePreviousMillis: optNullableNumber(o, 'elapsedSincePreviousMillis'),
            triggeredByRoutineName: optNullableString(o, 'triggeredByRoutineName'),
            triggeredDownstreamNames: typeof o.triggeredDownstreamNames === 'string' ? o.triggeredDownstreamNames : '',
            tagSyncUuidsCsv: typeof o.tagSyncUuidsCsv === 'string' ? o.tagSyncUuidsCsv : '',
            note: typeof o.note === 'string' ? o.note : '',
            loggedByUid: optNullableString(o, 'loggedByUid'),
            loggedByName: optNullableString(o, 'loggedByName'),
            updatedAtMillis: optNumber(o, 'updatedAtMillis', 0),
        });
    }
    const rawTombs = Array.isArray(parsed.tombstones) ? parsed.tombstones : [];
    const tombstones = [];
    for (const item of rawTombs) {
        if (!item || typeof item !== 'object')
            continue;
        const o = item;
        const syncUuid = typeof o.syncUuid === 'string' ? o.syncUuid.trim() : '';
        const entityType = o.entityType;
        if (!syncUuid || !VALID_TOMB_TYPES.includes(entityType))
            continue;
        tombstones.push({
            syncUuid,
            entityType,
            deletedAtMillis: optNumber(o, 'deletedAtMillis', 0),
        });
    }
    return {
        schemaVersion,
        exportedAtMillis: optNumber(parsed, 'exportedAtMillis', Date.now()),
        deviceId: typeof parsed.deviceId === 'string' ? parsed.deviceId : '',
        settings,
        profiles,
        tags,
        routines,
        eventLogs,
        tombstones,
    };
}
function buildBackupPreview(displayName, rawJson) {
    const snapshot = decodeBackupJson(rawJson);
    return {
        displayName,
        schemaVersion: snapshot.schemaVersion,
        exportedAtMillis: snapshot.exportedAtMillis,
        profileCount: snapshot.profiles.length,
        routineCount: snapshot.routines.length,
        tagCount: snapshot.tags.length,
        logCount: snapshot.eventLogs.length,
        snapshot,
    };
}
