"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.conflictBaseCandidates = conflictBaseCandidates;
exports.conflictBaseName = conflictBaseName;
exports.groupSyncFiles = groupSyncFiles;
exports.mergeSnapshots = mergeSnapshots;
exports.readSyncFile = readSyncFile;
exports.resolveSyncConflicts = resolveSyncConflicts;
/**
 * Resolves conflicted copies of Cadence sync files.
 *
 * When two devices write the same file before a cloud client (Dropbox, iCloud Drive,
 * OneDrive, Google Drive, Nextcloud, Syncthing, ...) has synced, the client keeps one
 * version and saves the other as a "conflicted copy" next to it. This module:
 *
 *   1. recognises those copies by name (`conflictBaseCandidates`, `groupSyncFiles`),
 *   2. merges any number of snapshots into one (`mergeSnapshots`), and
 *   3. plans the resolution of one sync file and its copies (`resolveSyncConflicts`).
 *
 * It does no I/O. Adapters write `merged` to the canonical file (write a temp file, then
 * rename) and only then archive the `absorbed` copies. Files that can't be read, or that
 * were written by a newer schema, are reported in `skipped` and must be left in place.
 *
 * Merge rules match `mergeSnapshot` in syncSnapshotStore.ts:
 *   - a tombstone deletes a record when deletedAtMillis >= the record's updatedAtMillis;
 *   - otherwise the record with the greater updatedAtMillis wins.
 * Ties are broken by snapshot rank (exportedAtMillis, then deviceId), which every platform
 * computes identically, so devices that resolve the same files reach the same result.
 *
 * Keep this file in step with the Kotlin (SyncConflictResolver.kt) and Swift
 * (SyncConflictResolver.swift) ports; the shared test cases live in each platform's tests.
 */
const syncTypes_1 = require("./syncTypes");
const backupJsonCodec_1 = require("./backupJsonCodec");
const MAX_SUFFIX_DEPTH = 3;
function splitExtension(name) {
    const dot = name.lastIndexOf('.');
    if (dot <= 0)
        return { stem: name, ext: '' };
    return { stem: name.slice(0, dot), ext: name.slice(dot) };
}
/** Candidate original names for one level of conflict suffix, most specific first. */
function stripOneSuffix(name) {
    const candidates = [];
    // Syncthing: name.sync-conflict-20261213-090512-ABCDEF7.json
    const syncthing = /^(.+)\.sync-conflict-\d{8}-\d{6}(?:-[A-Za-z0-9]+)?(\.[^.]+)?$/.exec(name);
    if (syncthing)
        candidates.push(syncthing[1] + (syncthing[2] ?? ''));
    const { stem, ext } = splitExtension(name);
    // Dropbox, Nextcloud/ownCloud, Seafile:
    //   name (conflicted copy).json, name (Alex's conflicted copy 2026-12-13).json,
    //   name (conflicted copy 2026-12-13 090512).json, name (SFConflict a@b.c 2026-12-13-09-05-12).json
    const labelled = /^(.+?) \((?:[^()]|\(\d+\))*?(?:conflicted copy|conflict|SFConflict)(?:[^()]|\(\d+\))*\)$/i.exec(stem);
    if (labelled)
        candidates.push(labelled[1] + ext);
    // Google Drive and most desktop clients: name (1).json
    const numbered = /^(.+?) \(\d+\)$/.exec(stem);
    if (numbered)
        candidates.push(numbered[1] + ext);
    // iCloud Drive: name 2.json
    const iCloud = /^(.+?) \d+$/.exec(stem);
    if (iCloud)
        candidates.push(iCloud[1] + ext);
    // OneDrive: name-COMPUTERNAME.json (the computer name may itself contain hyphens),
    // so offer every split point. Callers only accept a candidate that is a known sync file.
    for (let i = stem.indexOf('-'); i > 0; i = stem.indexOf('-', i + 1)) {
        const suffix = stem.slice(i + 1);
        if (/^[A-Za-z0-9][A-Za-z0-9_-]{0,62}$/.test(suffix))
            candidates.push(stem.slice(0, i) + ext);
    }
    return candidates.filter((c) => c !== name);
}
/**
 * Every name `name` could be a conflicted copy of, following up to three nested suffixes
 * (e.g. "file (conflicted copy) (1).json"). Callers decide which candidate is real.
 */
function conflictBaseCandidates(name) {
    const seen = new Set();
    let frontier = [name];
    for (let depth = 0; depth < MAX_SUFFIX_DEPTH && frontier.length > 0; depth++) {
        const next = [];
        for (const current of frontier) {
            for (const candidate of stripOneSuffix(current)) {
                if (!seen.has(candidate)) {
                    seen.add(candidate);
                    next.push(candidate);
                }
            }
        }
        frontier = next;
    }
    return [...seen];
}
/** The sync file `name` is a conflicted copy of, or null if it isn't one. */
function conflictBaseName(name, isSyncFileName) {
    if (isSyncFileName(name))
        return null;
    return conflictBaseCandidates(name).find(isSyncFileName) ?? null;
}
/**
 * Groups the names in a folder into sync files and their conflicted copies.
 * `isSyncFileName` says which names are real sync files (e.g. "cadence-sync.json", or a
 * per-device file name). A group is returned even when only copies exist, which happens
 * when a client renames the original away.
 */
function groupSyncFiles(names, isSyncFileName) {
    const groups = new Map();
    const group = (canonicalName) => {
        let g = groups.get(canonicalName);
        if (!g) {
            g = { canonicalName, canonicalPresent: false, conflicts: [] };
            groups.set(canonicalName, g);
        }
        return g;
    };
    for (const name of names) {
        if (isSyncFileName(name)) {
            group(name).canonicalPresent = true;
            continue;
        }
        const base = conflictBaseName(name, isSyncFileName);
        if (base)
            group(base).conflicts.push(name);
    }
    return [...groups.values()]
        .map((g) => ({ ...g, conflicts: [...g.conflicts].sort() }))
        .sort((a, b) => (a.canonicalName < b.canonicalName ? -1 : a.canonicalName > b.canonicalName ? 1 : 0));
}
function compareRank(a, b) {
    if (a.exportedAtMillis !== b.exportedAtMillis)
        return a.exportedAtMillis - b.exportedAtMillis;
    if (a.deviceId === b.deviceId)
        return 0;
    return a.deviceId < b.deviceId ? -1 : 1;
}
function bySyncUuid(a, b) {
    return a.syncUuid < b.syncUuid ? -1 : a.syncUuid > b.syncUuid ? 1 : 0;
}
function mergeRecords(ranked, pick, tombstones) {
    const winners = new Map();
    // `ranked` is lowest rank first, so ">=" lets a higher-ranked snapshot win a tie.
    for (const snapshot of ranked) {
        for (const record of pick(snapshot)) {
            const current = winners.get(record.syncUuid);
            if (!current || record.updatedAtMillis >= current.updatedAtMillis) {
                winners.set(record.syncUuid, record);
            }
        }
    }
    return [...winners.values()]
        .filter((r) => {
        const tomb = tombstones.get(r.syncUuid);
        return !tomb || tomb.deletedAtMillis < r.updatedAtMillis;
    })
        .sort(bySyncUuid);
}
/**
 * Merges snapshots into one. The result is independent of input order.
 * Settings come from the highest-ranked snapshot that has them. The result is stamped
 * with `deviceId` and the latest `exportedAtMillis` of the inputs.
 */
function mergeSnapshots(snapshots, deviceId) {
    const ranked = [...snapshots].sort(compareRank);
    const tombstones = new Map();
    for (const snapshot of ranked) {
        for (const tomb of snapshot.tombstones) {
            const current = tombstones.get(tomb.syncUuid);
            if (!current || tomb.deletedAtMillis >= current.deletedAtMillis) {
                tombstones.set(tomb.syncUuid, tomb);
            }
        }
    }
    let settings = null;
    for (const snapshot of ranked) {
        if (snapshot.settings)
            settings = snapshot.settings;
    }
    const routines = mergeRecords(ranked, (s) => s.routines, tombstones);
    return {
        // As in exportSnapshot: schema 2 only once a routine needs it.
        schemaVersion: routines.some((r) => r.ruleType === 'SET_TIMES') ? syncTypes_1.CURRENT_BACKUP_SCHEMA_VERSION : 1,
        exportedAtMillis: ranked.reduce((max, s) => Math.max(max, s.exportedAtMillis), 0),
        deviceId,
        settings,
        profiles: mergeRecords(ranked, (s) => s.profiles, tombstones),
        tags: mergeRecords(ranked, (s) => s.tags, tombstones),
        routines,
        eventLogs: mergeRecords(ranked, (s) => s.eventLogs, tombstones),
        tombstones: [...tombstones.values()].sort(bySyncUuid),
    };
}
/** Decodes a sync file, or explains why it must be left alone. */
function readSyncFile(file) {
    if (!file.content.trim()) {
        return { skipped: { name: file.name, reason: 'File is empty (it may still be syncing).' } };
    }
    let snapshot;
    try {
        snapshot = (0, backupJsonCodec_1.decodeBackupJson)(file.content);
    }
    catch (err) {
        const detail = err instanceof Error ? err.message : String(err);
        return {
            skipped: { name: file.name, reason: `Unreadable (it may still be syncing): ${detail}` },
        };
    }
    if (snapshot.schemaVersion > syncTypes_1.CURRENT_BACKUP_SCHEMA_VERSION) {
        return {
            skipped: {
                name: file.name,
                reason: `Written by a newer version of Cadence (schema ${snapshot.schemaVersion}). Update Cadence to merge it.`,
            },
        };
    }
    return { snapshot };
}
/**
 * Plans the resolution of `canonicalName` and its conflicted copies among `files`.
 * Files that are neither are ignored.
 */
function resolveSyncConflicts(files, canonicalName, deviceId) {
    const isCanonical = (n) => n === canonicalName;
    const relevant = files.filter((f) => f.name === canonicalName || conflictBaseName(f.name, isCanonical) === canonicalName);
    const snapshots = [];
    const absorbed = [];
    const skipped = [];
    let hadConflicts = false;
    for (const file of relevant) {
        const isCopy = file.name !== canonicalName;
        if (isCopy)
            hadConflicts = true;
        const read = readSyncFile(file);
        if ('skipped' in read) {
            skipped.push(read.skipped);
            continue;
        }
        snapshots.push(read.snapshot);
        if (isCopy)
            absorbed.push(file.name);
    }
    // Never overwrite a canonical file that couldn't be read: it may still be syncing, or
    // hold fields from a newer schema. Resolve on a later sync once it's readable.
    const canonicalBlocked = skipped.some((s) => s.name === canonicalName);
    if (canonicalBlocked) {
        return {
            canonicalName,
            merged: null,
            absorbed: [],
            skipped: skipped.sort((a, b) => (a.name < b.name ? -1 : a.name > b.name ? 1 : 0)),
            hadConflicts,
        };
    }
    return {
        canonicalName,
        merged: snapshots.length > 0 ? mergeSnapshots(snapshots, deviceId) : null,
        absorbed: absorbed.sort(),
        skipped: skipped.sort((a, b) => (a.name < b.name ? -1 : a.name > b.name ? 1 : 0)),
        hadConflicts,
    };
}
