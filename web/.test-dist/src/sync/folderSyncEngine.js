"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.FolderSyncError = exports.deviceFileName = exports.isDeviceFileName = exports.STALE_DEVICE_DAYS = exports.ARCHIVE_RETENTION_DAYS = exports.ARCHIVE_DIR = exports.DEVICES_DIR = exports.MANIFEST_NAME = exports.FOLDER_FORMAT_VERSION = exports.FOLDER_FORMAT = void 0;
exports.initialFolderSyncState = initialFolderSyncState;
exports.hashContent = hashContent;
exports.runFolderSync = runFolderSync;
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
const backupJsonCodec_1 = require("./backupJsonCodec");
const syncConflictResolver_1 = require("./syncConflictResolver");
exports.FOLDER_FORMAT = 'cadence-folder';
exports.FOLDER_FORMAT_VERSION = 1;
exports.MANIFEST_NAME = 'cadence-folder.json';
exports.DEVICES_DIR = 'devices';
exports.ARCHIVE_DIR = 'archive/conflicts';
exports.ARCHIVE_RETENTION_DAYS = 30;
exports.STALE_DEVICE_DAYS = 90;
/** How many of our recent writes we remember, to tell our own file from another install's. */
const RECENT_WRITE_HASHES = 8;
const DAY_MILLIS = 24 * 60 * 60 * 1000;
const DEVICE_FILE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.json$/;
const isDeviceFileName = (name) => DEVICE_FILE.test(name);
exports.isDeviceFileName = isDeviceFileName;
const deviceFileName = (deviceId) => `${deviceId.toLowerCase()}.json`;
exports.deviceFileName = deviceFileName;
function initialFolderSyncState(deviceId) {
    return {
        deviceId: deviceId.toLowerCase(),
        recentWriteHashes: [],
        lastContentFingerprint: null,
        mergedFiles: {},
    };
}
class FolderSyncError extends Error {
    kind;
    constructor(message, kind) {
        super(message);
        this.kind = kind;
        this.name = 'FolderSyncError';
    }
}
exports.FolderSyncError = FolderSyncError;
/** A fast, stable 53-bit string hash (cyrb53). Only used to recognise our own writes. */
function hashContent(text) {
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
const join = (...parts) => parts.filter(Boolean).join('/');
const stamp = (e) => `${e.modifiedMillis}:${e.size}`;
const isoDay = (millis) => new Date(millis).toISOString().slice(0, 10);
async function ensureManifest(folder, nowMillis) {
    const raw = await folder.read(exports.MANIFEST_NAME);
    if (raw === null) {
        const entries = await folder.list('');
        const foreign = entries.filter((e) => !e.name.startsWith('.') && ![exports.DEVICES_DIR, 'archive'].includes(e.name));
        if (foreign.length > 0) {
            throw new FolderSyncError('This folder already has other files in it. Pick an empty folder, or a folder Cadence created.', 'not-a-cadence-folder');
        }
        const manifest = {
            format: exports.FOLDER_FORMAT,
            formatVersion: exports.FOLDER_FORMAT_VERSION,
            createdAtMillis: nowMillis,
        };
        await folder.writeAtomic(exports.MANIFEST_NAME, JSON.stringify(manifest, null, 2));
        return;
    }
    let parsed;
    try {
        parsed = JSON.parse(raw);
    }
    catch {
        // Likely still syncing. Don't write until it can be read.
        throw new FolderSyncError(`${exports.MANIFEST_NAME} can't be read yet. It may still be syncing; try again shortly.`, 'unsupported-folder');
    }
    if (parsed.format !== exports.FOLDER_FORMAT) {
        throw new FolderSyncError(`${exports.MANIFEST_NAME} isn't a Cadence folder manifest.`, 'not-a-cadence-folder');
    }
    const version = typeof parsed.formatVersion === 'number' ? parsed.formatVersion : 0;
    if (version > exports.FOLDER_FORMAT_VERSION) {
        throw new FolderSyncError(`This folder was set up by a newer version of Cadence (format ${version}). Update Cadence to sync with it.`, 'unsupported-folder');
    }
}
async function pruneArchive(folder, nowMillis) {
    const cutoff = isoDay(nowMillis - exports.ARCHIVE_RETENTION_DAYS * DAY_MILLIS);
    for (const entry of await folder.list(exports.ARCHIVE_DIR)) {
        if (entry.isDirectory && /^\d{4}-\d{2}-\d{2}$/.test(entry.name) && entry.name < cutoff) {
            await folder.remove(join(exports.ARCHIVE_DIR, entry.name));
        }
    }
}
/** Runs one sync cycle. Throws FolderSyncError when the folder can't be used. */
async function runFolderSync(folder, previous, host) {
    const now = host.nowMillis();
    await ensureManifest(folder, now);
    await folder.ensureDir(exports.DEVICES_DIR);
    let state = { ...previous, deviceId: previous.deviceId.toLowerCase() };
    let deviceIdChanged = false;
    const entries = (await folder.list(exports.DEVICES_DIR)).filter((e) => !e.isDirectory);
    const byName = new Map(entries.map((e) => [e.name, e]));
    const groups = (0, syncConflictResolver_1.groupSyncFiles)(entries.map((e) => e.name), exports.isDeviceFileName);
    const readGroup = async (canonicalName, names) => {
        const files = [];
        for (const name of names) {
            const content = await folder.read(join(exports.DEVICES_DIR, name));
            if (content !== null)
                files.push({ name, content });
        }
        return files.sort((a, b) => (a.name === canonicalName ? -1 : b.name === canonicalName ? 1 : 0));
    };
    // Another install using our device ID (for example a phone restored from a backup)
    // shows up as our file holding content we never wrote. Move to a new ID and treat the
    // old file as that other device's.
    const ownName = (0, exports.deviceFileName)(state.deviceId);
    const ownGroup = groups.find((g) => g.canonicalName === ownName);
    if (ownGroup?.canonicalPresent) {
        const content = await folder.read(join(exports.DEVICES_DIR, ownName));
        const ours = content !== null && state.recentWriteHashes.includes(hashContent(content));
        const ourCopy = await (async () => {
            for (const name of ownGroup.conflicts) {
                const copy = await folder.read(join(exports.DEVICES_DIR, name));
                if (copy !== null && state.recentWriteHashes.includes(hashContent(copy)))
                    return true;
            }
            return false;
        })();
        if (content !== null && content.trim() && !ours && !ourCopy) {
            state = initialFolderSyncState(host.newDeviceId());
            deviceIdChanged = true;
        }
    }
    const ownFileName = (0, exports.deviceFileName)(state.deviceId);
    const snapshots = [];
    const skipped = [];
    const nextMerged = {};
    const staleDevices = [];
    let otherDeviceCount = 0;
    let ownAbsorbed = [];
    let ownFileReadable = true;
    for (const group of groups) {
        const isOwn = group.canonicalName === ownFileName;
        const names = [...(group.canonicalPresent ? [group.canonicalName] : []), ...group.conflicts];
        // Skip another device's file when nothing about it changed since we merged it.
        if (!isOwn && group.conflicts.length === 0 && group.canonicalPresent) {
            const entry = byName.get(group.canonicalName);
            const known = state.mergedFiles[group.canonicalName];
            if (known && known.stamp === stamp(entry)) {
                nextMerged[group.canonicalName] = known;
                otherDeviceCount++;
                continue;
            }
        }
        const files = await readGroup(group.canonicalName, names);
        const resolution = (0, syncConflictResolver_1.resolveSyncConflicts)(files, group.canonicalName, state.deviceId);
        skipped.push(...resolution.skipped);
        if (isOwn) {
            ownAbsorbed = resolution.absorbed;
            ownFileReadable = !resolution.skipped.some((s) => s.name === ownFileName);
            if (resolution.merged)
                snapshots.push(resolution.merged);
            continue;
        }
        if (!resolution.merged)
            continue;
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
        if (now - info.exportedAtMillis > exports.STALE_DEVICE_DAYS * DAY_MILLIS) {
            staleDevices.push({ deviceId: name.replace(/\.json$/, ''), exportedAtMillis: info.exportedAtMillis });
        }
    }
    let mergeStats = { insertedCount: 0, updatedCount: 0, deletedCount: 0 };
    if (snapshots.length > 0) {
        mergeStats = await host.applyRemote((0, syncConflictResolver_1.mergeSnapshots)(snapshots, state.deviceId));
    }
    // Write our own file, unless it exists but can't be read yet (it may still be syncing,
    // or come from a newer Cadence). Skip the write when nothing changed.
    let wroteOwnFile = false;
    let archived = [];
    if (ownFileReadable) {
        const local = await host.exportLocal();
        const snapshot = { ...local, deviceId: state.deviceId, exportedAtMillis: now };
        const fingerprint = hashContent((0, backupJsonCodec_1.encodeBackupJson)({ ...snapshot, exportedAtMillis: 0 }, false));
        const ownPresent = byName.has(ownFileName) && !deviceIdChanged;
        const mustWrite = !ownPresent || ownAbsorbed.length > 0 || fingerprint !== state.lastContentFingerprint;
        if (mustWrite) {
            const content = (0, backupJsonCodec_1.encodeBackupJson)(snapshot, false);
            await folder.writeAtomic(join(exports.DEVICES_DIR, ownFileName), content);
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
                await folder.move(join(exports.DEVICES_DIR, name), join(exports.ARCHIVE_DIR, day, name));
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
