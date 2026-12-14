package com.example.data.sync

/**
 * Resolves conflicted copies of Cadence sync files.
 *
 * When two devices write the same file before a cloud client (Dropbox, iCloud Drive,
 * OneDrive, Google Drive, Nextcloud, Syncthing, ...) has synced, the client keeps one
 * version and saves the other as a "conflicted copy" next to it. This object recognises
 * those copies by name, merges any number of snapshots into one, and plans the resolution
 * of a sync file and its copies.
 *
 * It does no I/O. Adapters write `merged` to the canonical file (temp file, then rename)
 * and only then archive the `absorbed` copies. Files in `skipped` must be left in place.
 *
 * Merge rules match [SyncSnapshotStore.mergeSnapshot]: a tombstone deletes a record when
 * deletedAtMillis >= the record's updatedAtMillis; otherwise the newer updatedAtMillis wins.
 * Ties go to the higher-ranked snapshot (exportedAtMillis, then deviceId), which every
 * platform computes identically.
 *
 * Port of web/src/sync/syncConflictResolver.ts; keep the two (and the Swift port) in step.
 */
object SyncConflictResolver {

    data class SyncFolderFile(val name: String, val content: String)

    data class SkippedSyncFile(val name: String, val reason: String)

    data class ConflictResolution(
        val canonicalName: String,
        /** Snapshot to write to [canonicalName]; null when nothing was readable or the canonical file is skipped. */
        val merged: CadenceSyncSnapshot?,
        /** Conflicted copies whose data is in [merged]; archive them after [merged] is written. */
        val absorbed: List<String>,
        /** Files left untouched: unreadable, partially synced, or from a newer schema. */
        val skipped: List<SkippedSyncFile>,
        val hadConflicts: Boolean,
    )

    data class SyncFileGroup(
        val canonicalName: String,
        val canonicalPresent: Boolean,
        val conflicts: List<String>,
    )

    private const val MAX_SUFFIX_DEPTH = 3

    private val syncthingPattern =
        Regex("""^(.+)\.sync-conflict-\d{8}-\d{6}(?:-[A-Za-z0-9]+)?(\.[^.]+)?$""")
    private val labelledPattern = Regex(
        """^(.+?) \((?:[^()]|\(\d+\))*?(?:conflicted copy|conflict|SFConflict)(?:[^()]|\(\d+\))*\)$""",
        RegexOption.IGNORE_CASE,
    )
    private val numberedPattern = Regex("""^(.+?) \(\d+\)$""")
    private val iCloudPattern = Regex("""^(.+?) \d+$""")
    private val computerNamePattern = Regex("""^[A-Za-z0-9][A-Za-z0-9_-]{0,62}$""")

    private fun splitExtension(name: String): Pair<String, String> {
        val dot = name.lastIndexOf('.')
        return if (dot <= 0) name to "" else name.substring(0, dot) to name.substring(dot)
    }

    private fun stripOneSuffix(name: String): List<String> {
        val candidates = mutableListOf<String>()
        syncthingPattern.find(name)?.let { m ->
            candidates += m.groupValues[1] + m.groupValues[2]
        }
        val (stem, ext) = splitExtension(name)
        labelledPattern.find(stem)?.let { candidates += it.groupValues[1] + ext }
        numberedPattern.find(stem)?.let { candidates += it.groupValues[1] + ext }
        iCloudPattern.find(stem)?.let { candidates += it.groupValues[1] + ext }
        var i = stem.indexOf('-')
        while (i > 0) {
            if (computerNamePattern.matches(stem.substring(i + 1))) {
                candidates += stem.substring(0, i) + ext
            }
            i = stem.indexOf('-', i + 1)
        }
        return candidates.filter { it != name }
    }

    /** Every name [name] could be a conflicted copy of, following up to three nested suffixes. */
    fun conflictBaseCandidates(name: String): List<String> {
        val seen = LinkedHashSet<String>()
        var frontier = listOf(name)
        repeat(MAX_SUFFIX_DEPTH) {
            val next = mutableListOf<String>()
            for (current in frontier) {
                for (candidate in stripOneSuffix(current)) {
                    if (seen.add(candidate)) next += candidate
                }
            }
            frontier = next
        }
        return seen.toList()
    }

    /** The sync file [name] is a conflicted copy of, or null if it isn't one. */
    fun conflictBaseName(name: String, isSyncFileName: (String) -> Boolean): String? {
        if (isSyncFileName(name)) return null
        return conflictBaseCandidates(name).firstOrNull(isSyncFileName)
    }

    /** Groups folder entries into sync files and their conflicted copies, sorted by name. */
    fun groupSyncFiles(names: List<String>, isSyncFileName: (String) -> Boolean): List<SyncFileGroup> {
        val present = mutableSetOf<String>()
        val conflicts = sortedMapOf<String, MutableList<String>>()
        for (name in names) {
            if (isSyncFileName(name)) {
                present += name
                conflicts.getOrPut(name) { mutableListOf() }
                continue
            }
            val base = conflictBaseName(name, isSyncFileName) ?: continue
            conflicts.getOrPut(base) { mutableListOf() } += name
        }
        return conflicts.map { (canonical, copies) ->
            SyncFileGroup(canonical, canonical in present, copies.sorted())
        }
    }

    private val rankOrder =
        compareBy<CadenceSyncSnapshot> { it.exportedAtMillis }.thenBy { it.deviceId }

    private fun <T> mergeRecords(
        ranked: List<CadenceSyncSnapshot>,
        pick: (CadenceSyncSnapshot) -> List<T>,
        uuid: (T) -> String,
        updatedAt: (T) -> Long,
        tombstones: Map<String, SyncTombstoneRecord>,
    ): List<T> {
        val winners = LinkedHashMap<String, T>()
        // `ranked` is lowest rank first, so ">=" lets a higher-ranked snapshot win a tie.
        for (snapshot in ranked) {
            for (record in pick(snapshot)) {
                val current = winners[uuid(record)]
                if (current == null || updatedAt(record) >= updatedAt(current)) {
                    winners[uuid(record)] = record
                }
            }
        }
        return winners.values
            .filter { r -> tombstones[uuid(r)]?.let { it.deletedAtMillis < updatedAt(r) } ?: true }
            .sortedBy(uuid)
    }

    /** Merges snapshots into one; the result is independent of input order. */
    fun mergeSnapshots(snapshots: List<CadenceSyncSnapshot>, deviceId: String): CadenceSyncSnapshot {
        val ranked = snapshots.sortedWith(rankOrder)

        val tombstones = LinkedHashMap<String, SyncTombstoneRecord>()
        for (snapshot in ranked) {
            for (tomb in snapshot.tombstones) {
                val current = tombstones[tomb.syncUuid]
                if (current == null || tomb.deletedAtMillis >= current.deletedAtMillis) {
                    tombstones[tomb.syncUuid] = tomb
                }
            }
        }

        val routines = mergeRecords(ranked, { it.routines }, { it.syncUuid }, { it.updatedAtMillis }, tombstones)
        return CadenceSyncSnapshot(
            schemaVersion = CadenceSyncSnapshot.schemaFor(routines),
            exportedAtMillis = ranked.maxOfOrNull { it.exportedAtMillis } ?: 0L,
            deviceId = deviceId,
            settings = ranked.lastOrNull { it.settings != null }?.settings,
            profiles = mergeRecords(ranked, { it.profiles }, { it.syncUuid }, { it.updatedAtMillis }, tombstones),
            tags = mergeRecords(ranked, { it.tags }, { it.syncUuid }, { it.updatedAtMillis }, tombstones),
            routines = routines,
            eventLogs = mergeRecords(ranked, { it.eventLogs }, { it.syncUuid }, { it.updatedAtMillis }, tombstones),
            tombstones = tombstones.values.sortedBy { it.syncUuid },
        )
    }

    sealed interface ReadResult {
        data class Read(val snapshot: CadenceSyncSnapshot) : ReadResult
        data class Skipped(val file: SkippedSyncFile) : ReadResult
    }

    /** Decodes a sync file, or explains why it must be left alone. */
    fun readSyncFile(
        file: SyncFolderFile,
        decode: (String) -> CadenceSyncSnapshot = BackupJsonCodec::decode,
    ): ReadResult {
        if (file.content.isBlank()) {
            return ReadResult.Skipped(SkippedSyncFile(file.name, "File is empty (it may still be syncing)."))
        }
        val snapshot = try {
            decode(file.content)
        } catch (e: Exception) {
            return ReadResult.Skipped(
                SkippedSyncFile(file.name, "Unreadable (it may still be syncing): ${e.message}"),
            )
        }
        if (snapshot.schemaVersion > CadenceSyncSnapshot.CURRENT_SCHEMA_VERSION) {
            return ReadResult.Skipped(
                SkippedSyncFile(
                    file.name,
                    "Written by a newer version of Cadence (schema ${snapshot.schemaVersion}). Update Cadence to merge it.",
                ),
            )
        }
        return ReadResult.Read(snapshot)
    }

    /** Plans the resolution of [canonicalName] and its conflicted copies among [files]. */
    fun resolveSyncConflicts(
        files: List<SyncFolderFile>,
        canonicalName: String,
        deviceId: String,
        decode: (String) -> CadenceSyncSnapshot = BackupJsonCodec::decode,
    ): ConflictResolution {
        val isCanonical = { n: String -> n == canonicalName }
        val relevant = files.filter {
            it.name == canonicalName || conflictBaseName(it.name, isCanonical) == canonicalName
        }

        val snapshots = mutableListOf<CadenceSyncSnapshot>()
        val absorbed = mutableListOf<String>()
        val skipped = mutableListOf<SkippedSyncFile>()
        var hadConflicts = false

        for (file in relevant) {
            val isCopy = file.name != canonicalName
            if (isCopy) hadConflicts = true
            when (val read = readSyncFile(file, decode)) {
                is ReadResult.Skipped -> skipped += read.file
                is ReadResult.Read -> {
                    snapshots += read.snapshot
                    if (isCopy) absorbed += file.name
                }
            }
        }
        val sortedSkipped = skipped.sortedBy { it.name }

        // Never overwrite a canonical file that couldn't be read: it may still be syncing,
        // or hold fields from a newer schema. Resolve on a later sync once it's readable.
        if (sortedSkipped.any { it.name == canonicalName }) {
            return ConflictResolution(canonicalName, null, emptyList(), sortedSkipped, hadConflicts)
        }

        return ConflictResolution(
            canonicalName = canonicalName,
            merged = if (snapshots.isEmpty()) null else mergeSnapshots(snapshots, deviceId),
            absorbed = absorbed.sorted(),
            skipped = sortedSkipped,
            hadConflicts = hadConflicts,
        )
    }
}
