package com.example.data.sync

import org.json.JSONObject
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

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
 * The engine only talks to storage through [SyncFolder], so it runs and is tested without
 * Android. [DocumentTreeSyncFolder] is the Storage Access Framework implementation.
 *
 * Port of web/src/sync/folderSyncEngine.ts; keep the two in step.
 */
object FolderSyncEngine {

    const val FOLDER_FORMAT = "cadence-folder"
    const val FOLDER_FORMAT_VERSION = 1
    const val MANIFEST_NAME = "cadence-folder.json"
    const val DEVICES_DIR = "devices"
    const val ARCHIVE_DIR = "archive/conflicts"
    const val ARCHIVE_RETENTION_DAYS = 30
    const val STALE_DEVICE_DAYS = 90

    /** How many of our recent writes we remember, to tell our own file from another install's. */
    private const val RECENT_WRITE_HASHES = 8
    private const val DAY_MILLIS = 24L * 60 * 60 * 1000

    private val deviceFilePattern =
        Regex("""^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.json$""")
    private val archiveDayPattern = Regex("""^\d{4}-\d{2}-\d{2}$""")
    private val isoDayFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC)

    fun isDeviceFileName(name: String): Boolean = deviceFilePattern.matches(name)
    fun deviceFileName(deviceId: String): String = "${deviceId.lowercase()}.json"

    /** Hex SHA-256 of [text]; only used to recognise our own writes. */
    fun hashContent(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun join(vararg parts: String) = parts.filter { it.isNotEmpty() }.joinToString("/")
    private fun stamp(e: FolderEntry) = "${e.modifiedMillis}:${e.size}"
    private fun isoDay(millis: Long) = isoDayFormat.format(Instant.ofEpochMilli(millis))

    private suspend fun ensureManifest(folder: SyncFolder, nowMillis: Long) {
        val raw = folder.read(MANIFEST_NAME)
        if (raw == null) {
            val foreign = folder.list("").filter {
                !it.name.startsWith(".") && it.name != DEVICES_DIR && it.name != "archive"
            }
            if (foreign.isNotEmpty()) {
                throw FolderSyncException(
                    "This folder already has other files in it. Pick an empty folder, or a folder Cadence created.",
                    FolderSyncException.Kind.NOT_A_CADENCE_FOLDER,
                )
            }
            val manifest = JSONObject()
                .put("format", FOLDER_FORMAT)
                .put("formatVersion", FOLDER_FORMAT_VERSION)
                .put("createdAtMillis", nowMillis)
            folder.writeAtomic(MANIFEST_NAME, manifest.toString(2))
            return
        }
        val parsed = try {
            JSONObject(raw)
        } catch (_: Exception) {
            // Likely still syncing. Don't write until it can be read.
            throw FolderSyncException(
                "$MANIFEST_NAME can't be read yet. It may still be syncing; try again shortly.",
                FolderSyncException.Kind.UNSUPPORTED_FOLDER,
            )
        }
        if (parsed.optString("format") != FOLDER_FORMAT) {
            throw FolderSyncException(
                "$MANIFEST_NAME isn't a Cadence folder manifest.",
                FolderSyncException.Kind.NOT_A_CADENCE_FOLDER,
            )
        }
        val version = parsed.optInt("formatVersion", 0)
        if (version > FOLDER_FORMAT_VERSION) {
            throw FolderSyncException(
                "This folder was set up by a newer version of Cadence (format $version). Update Cadence to sync with it.",
                FolderSyncException.Kind.UNSUPPORTED_FOLDER,
            )
        }
    }

    private suspend fun pruneArchive(folder: SyncFolder, nowMillis: Long) {
        val cutoff = isoDay(nowMillis - ARCHIVE_RETENTION_DAYS * DAY_MILLIS)
        for (entry in folder.list(ARCHIVE_DIR)) {
            if (entry.isDirectory && archiveDayPattern.matches(entry.name) && entry.name < cutoff) {
                folder.remove(join(ARCHIVE_DIR, entry.name))
            }
        }
    }

    /** Runs one sync cycle. Throws [FolderSyncException] when the folder can't be used. */
    suspend fun run(folder: SyncFolder, previous: FolderSyncState, host: FolderSyncHost): FolderSyncResult {
        val now = host.nowMillis()
        ensureManifest(folder, now)
        folder.ensureDir(DEVICES_DIR)

        var state = previous.copy(deviceId = previous.deviceId.lowercase())
        var deviceIdChanged = false

        val entries = folder.list(DEVICES_DIR).filter { !it.isDirectory }
        val byName = entries.associateBy { it.name }
        val groups = SyncConflictResolver.groupSyncFiles(entries.map { it.name }, ::isDeviceFileName)

        suspend fun readGroup(canonicalName: String, names: List<String>): List<SyncConflictResolver.SyncFolderFile> =
            names.mapNotNull { name ->
                folder.read(join(DEVICES_DIR, name))?.let { SyncConflictResolver.SyncFolderFile(name, it) }
            }.sortedBy { if (it.name == canonicalName) 0 else 1 }

        // Another install using our device ID (for example a phone restored from a backup)
        // shows up as our file holding content we never wrote. Move to a new ID and treat the
        // old file as that other device's.
        val ownName = deviceFileName(state.deviceId)
        val ownGroup = groups.firstOrNull { it.canonicalName == ownName }
        if (ownGroup != null && ownGroup.canonicalPresent) {
            val content = folder.read(join(DEVICES_DIR, ownName))
            val ours = content != null && hashContent(content) in state.recentWriteHashes
            val ourCopy = ownGroup.conflicts.any { name ->
                folder.read(join(DEVICES_DIR, name))?.let { hashContent(it) in state.recentWriteHashes } == true
            }
            if (content != null && content.isNotBlank() && !ours && !ourCopy) {
                state = FolderSyncState.initial(host.newDeviceId())
                deviceIdChanged = true
            }
        }
        val ownFileName = deviceFileName(state.deviceId)

        val snapshots = mutableListOf<CadenceSyncSnapshot>()
        val skipped = mutableListOf<SyncConflictResolver.SkippedSyncFile>()
        val nextMerged = linkedMapOf<String, MergedFileInfo>()
        var otherDeviceCount = 0
        var ownAbsorbed = emptyList<String>()
        var ownFileReadable = true

        for (group in groups) {
            val isOwn = group.canonicalName == ownFileName
            val names = (if (group.canonicalPresent) listOf(group.canonicalName) else emptyList()) + group.conflicts

            // Skip another device's file when nothing about it changed since we merged it.
            if (!isOwn && group.conflicts.isEmpty() && group.canonicalPresent) {
                val entry = byName.getValue(group.canonicalName)
                val known = state.mergedFiles[group.canonicalName]
                if (known != null && known.stamp == stamp(entry)) {
                    nextMerged[group.canonicalName] = known
                    otherDeviceCount++
                    continue
                }
            }

            val files = readGroup(group.canonicalName, names)
            val resolution = SyncConflictResolver.resolveSyncConflicts(files, group.canonicalName, state.deviceId)
            skipped += resolution.skipped

            if (isOwn) {
                ownAbsorbed = resolution.absorbed
                ownFileReadable = resolution.skipped.none { it.name == ownFileName }
                resolution.merged?.let { snapshots += it }
                continue
            }

            val merged = resolution.merged ?: continue
            otherDeviceCount++
            snapshots += merged
            val entry = byName[group.canonicalName]
            if (entry != null && resolution.skipped.isEmpty() && group.conflicts.isEmpty()) {
                nextMerged[group.canonicalName] = MergedFileInfo(stamp(entry), merged.exportedAtMillis)
            }
        }

        // Export times, not file times: sync clients reset file times when they download.
        val staleDevices = nextMerged
            .filter { (_, info) -> now - info.exportedAtMillis > STALE_DEVICE_DAYS * DAY_MILLIS }
            .map { (name, info) -> StaleDevice(name.removeSuffix(".json"), info.exportedAtMillis) }

        val mergeStats = if (snapshots.isNotEmpty()) {
            host.applyRemote(SyncConflictResolver.mergeSnapshots(snapshots, state.deviceId))
        } else {
            MergeStats()
        }

        // Write our own file, unless it exists but can't be read yet (it may still be syncing,
        // or come from a newer Cadence). Skip the write when nothing changed.
        var wroteOwnFile = false
        var archived = emptyList<String>()
        if (ownFileReadable) {
            val snapshot = host.exportLocal().copy(deviceId = state.deviceId, exportedAtMillis = now)
            val fingerprint = hashContent(BackupJsonCodec.encode(snapshot.copy(exportedAtMillis = 0), pretty = false))
            val ownPresent = ownFileName in byName && !deviceIdChanged
            val mustWrite = !ownPresent || ownAbsorbed.isNotEmpty() || fingerprint != state.lastContentFingerprint

            if (mustWrite) {
                val content = BackupJsonCodec.encode(snapshot, pretty = false)
                folder.writeAtomic(join(DEVICES_DIR, ownFileName), content)
                wroteOwnFile = true
                state = state.copy(
                    recentWriteHashes = (state.recentWriteHashes + hashContent(content)).takeLast(RECENT_WRITE_HASHES),
                    lastContentFingerprint = fingerprint,
                )
            }

            // Our copies' data is now in the file we just wrote (or already in the one on disk).
            if (ownAbsorbed.isNotEmpty()) {
                val day = isoDay(now)
                for (name in ownAbsorbed) {
                    folder.move(join(DEVICES_DIR, name), join(ARCHIVE_DIR, day, name))
                }
                archived = ownAbsorbed
            }
        }

        pruneArchive(folder, now)

        return FolderSyncResult(
            state = state.copy(mergedFiles = nextMerged),
            deviceIdChanged = deviceIdChanged,
            otherDeviceCount = otherDeviceCount,
            mergeStats = mergeStats,
            wroteOwnFile = wroteOwnFile,
            archived = archived,
            skipped = skipped.sortedBy { it.name },
            staleDevices = staleDevices,
        )
    }
}

data class FolderEntry(
    val name: String,
    val isDirectory: Boolean,
    val modifiedMillis: Long,
    val size: Long,
)

/** Storage for one picked folder. Paths are relative to it and use "/". */
interface SyncFolder {
    /** Entries directly inside [dir]; empty if [dir] doesn't exist. */
    suspend fun list(dir: String): List<FolderEntry>
    /** File contents, or null if the file doesn't exist. */
    suspend fun read(path: String): String?
    /** Replaces the file so readers never see a partial write. */
    suspend fun writeAtomic(path: String, content: String)
    /** Moves a file; creates the destination's parent folders. */
    suspend fun move(from: String, to: String)
    /** Removes a file or folder (recursively). Missing paths are not an error. */
    suspend fun remove(path: String)
    suspend fun ensureDir(path: String)
}

data class MergedFileInfo(val stamp: String, val exportedAtMillis: Long)

/** What the engine remembers between cycles for one device and folder. */
data class FolderSyncState(
    val deviceId: String,
    /** Hashes of the exact content of our recent writes, newest last. */
    val recentWriteHashes: List<String> = emptyList(),
    /** Hash of our last write with exportedAtMillis removed, to skip unchanged writes. */
    val lastContentFingerprint: String? = null,
    /** Per other device file we merged: "modifiedMillis:size" and its export time. */
    val mergedFiles: Map<String, MergedFileInfo> = emptyMap(),
) {
    fun toJson(): String = JSONObject()
        .put("deviceId", deviceId)
        .put("recentWriteHashes", org.json.JSONArray(recentWriteHashes))
        .put("lastContentFingerprint", lastContentFingerprint ?: JSONObject.NULL)
        .put(
            "mergedFiles",
            JSONObject().also { obj ->
                mergedFiles.forEach { (name, info) ->
                    obj.put(name, JSONObject().put("stamp", info.stamp).put("exportedAtMillis", info.exportedAtMillis))
                }
            },
        )
        .toString()

    companion object {
        fun initial(deviceId: String) = FolderSyncState(deviceId = deviceId.lowercase())

        /** Restores saved state; falls back to a fresh state for [deviceId] if it can't be read. */
        fun fromJson(json: String?, deviceId: String): FolderSyncState {
            if (json.isNullOrBlank()) return initial(deviceId)
            return try {
                val obj = JSONObject(json)
                val hashes = obj.optJSONArray("recentWriteHashes")
                val files = obj.optJSONObject("mergedFiles")
                FolderSyncState(
                    deviceId = obj.optString("deviceId").ifBlank { deviceId }.lowercase(),
                    recentWriteHashes = (0 until (hashes?.length() ?: 0)).map { hashes!!.getString(it) },
                    lastContentFingerprint = if (obj.isNull("lastContentFingerprint")) null
                    else obj.optString("lastContentFingerprint"),
                    mergedFiles = files?.keys()?.asSequence()?.associateWith { name ->
                        val f = files.getJSONObject(name)
                        MergedFileInfo(f.getString("stamp"), f.getLong("exportedAtMillis"))
                    } ?: emptyMap(),
                )
            } catch (_: Exception) {
                initial(deviceId)
            }
        }
    }
}

interface FolderSyncHost {
    /** Exports the local database as a snapshot (after [applyRemote] has run). */
    suspend fun exportLocal(): CadenceSyncSnapshot
    /** Merges a remote snapshot into the local database. */
    suspend fun applyRemote(snapshot: CadenceSyncSnapshot): MergeStats
    /** Creates a new device ID, used when another install turns out to share ours. */
    fun newDeviceId(): String
    fun nowMillis(): Long
}

data class StaleDevice(val deviceId: String, val exportedAtMillis: Long)

data class FolderSyncResult(
    val state: FolderSyncState,
    /** True when our device ID was replaced because another install was using it. */
    val deviceIdChanged: Boolean,
    /** Other devices with a readable file in the folder. */
    val otherDeviceCount: Int,
    val mergeStats: MergeStats,
    val wroteOwnFile: Boolean,
    /** Our own conflicted copies, moved to the archive after merging. */
    val archived: List<String>,
    /** Files left alone this cycle (still syncing, unreadable, or from a newer Cadence). */
    val skipped: List<SyncConflictResolver.SkippedSyncFile>,
    /** Other devices whose files haven't changed in STALE_DEVICE_DAYS. */
    val staleDevices: List<StaleDevice>,
)

class FolderSyncException(message: String, val kind: Kind) : Exception(message) {
    enum class Kind { UNSUPPORTED_FOLDER, NOT_A_CADENCE_FOLDER }
}
