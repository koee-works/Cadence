import Foundation

/// Resolves conflicted copies of Cadence sync files.
///
/// When two devices write the same file before a cloud client (Dropbox, iCloud Drive,
/// OneDrive, Google Drive, Nextcloud, Syncthing, ...) has synced, the client keeps one
/// version and saves the other as a "conflicted copy" next to it. This type recognises
/// those copies by name, merges any number of snapshots into one, and plans the resolution
/// of a sync file and its copies.
///
/// It does no I/O. Adapters write `merged` to the canonical file (temp file, then rename)
/// and only then archive the `absorbed` copies. Files in `skipped` must be left in place.
///
/// Merge rules match `SyncSnapshotStore.mergeSnapshot`: a tombstone deletes a record when
/// deletedAtMillis >= the record's updatedAtMillis; otherwise the newer updatedAtMillis wins.
/// Ties go to the higher-ranked snapshot (exportedAtMillis, then deviceId compared by UTF-16
/// code units), which every platform computes identically.
///
/// Port of web/src/sync/syncConflictResolver.ts; keep the three ports in step.
enum SyncConflictResolver {

    struct SyncFolderFile {
        var name: String
        var content: Data
    }

    struct SkippedSyncFile: Equatable {
        var name: String
        var reason: String
    }

    struct ConflictResolution {
        var canonicalName: String
        /// Snapshot to write to `canonicalName`; nil when nothing was readable or the canonical file is skipped.
        var merged: CadenceSyncSnapshot?
        /// Conflicted copies whose data is in `merged`; archive them after `merged` is written.
        var absorbed: [String]
        /// Files left untouched: unreadable, partially synced, or from a newer schema.
        var skipped: [SkippedSyncFile]
        var hadConflicts: Bool
    }

    struct SyncFileGroup: Equatable {
        var canonicalName: String
        var canonicalPresent: Bool
        var conflicts: [String]
    }

    private static let maxSuffixDepth = 3

    // swiftlint:disable force_try
    private static let syncthingPattern = try! NSRegularExpression(
        pattern: #"^(.+)\.sync-conflict-\d{8}-\d{6}(?:-[A-Za-z0-9]+)?(\.[^.]+)?$"#)
    private static let labelledPattern = try! NSRegularExpression(
        pattern: #"^(.+?) \((?:[^()]|\(\d+\))*?(?:conflicted copy|conflict|SFConflict)(?:[^()]|\(\d+\))*\)$"#,
        options: [.caseInsensitive])
    private static let numberedPattern = try! NSRegularExpression(pattern: #"^(.+?) \(\d+\)$"#)
    private static let iCloudPattern = try! NSRegularExpression(pattern: #"^(.+?) \d+$"#)
    private static let computerNamePattern = try! NSRegularExpression(
        pattern: #"^[A-Za-z0-9][A-Za-z0-9_-]{0,62}$"#)
    // swiftlint:enable force_try

    /// Capture groups of the first match, with unmatched optional groups as "".
    private static func groups(_ regex: NSRegularExpression, _ text: String) -> [String]? {
        let range = NSRange(text.startIndex..., in: text)
        guard let match = regex.firstMatch(in: text, range: range) else { return nil }
        return (0..<match.numberOfRanges).map { i in
            let r = match.range(at: i)
            guard r.location != NSNotFound, let swiftRange = Range(r, in: text) else { return "" }
            return String(text[swiftRange])
        }
    }

    private static func splitExtension(_ name: String) -> (stem: String, ext: String) {
        guard let dot = name.lastIndex(of: "."), dot != name.startIndex else { return (name, "") }
        return (String(name[..<dot]), String(name[dot...]))
    }

    private static func stripOneSuffix(_ name: String) -> [String] {
        var candidates: [String] = []
        if let g = groups(syncthingPattern, name) { candidates.append(g[1] + g[2]) }
        let (stem, ext) = splitExtension(name)
        if let g = groups(labelledPattern, stem) { candidates.append(g[1] + ext) }
        if let g = groups(numberedPattern, stem) { candidates.append(g[1] + ext) }
        if let g = groups(iCloudPattern, stem) { candidates.append(g[1] + ext) }
        var index = stem.startIndex
        while let hyphen = stem[index...].firstIndex(of: "-") {
            if hyphen != stem.startIndex {
                let suffix = String(stem[stem.index(after: hyphen)...])
                if groups(computerNamePattern, suffix) != nil {
                    candidates.append(String(stem[..<hyphen]) + ext)
                }
            }
            index = stem.index(after: hyphen)
        }
        return candidates.filter { $0 != name }
    }

    /// Every name `name` could be a conflicted copy of, following up to three nested suffixes.
    static func conflictBaseCandidates(_ name: String) -> [String] {
        var seen: [String] = []
        var seenSet = Set<String>()
        var frontier = [name]
        for _ in 0..<maxSuffixDepth where !frontier.isEmpty {
            var next: [String] = []
            for current in frontier {
                for candidate in stripOneSuffix(current) where seenSet.insert(candidate).inserted {
                    seen.append(candidate)
                    next.append(candidate)
                }
            }
            frontier = next
        }
        return seen
    }

    /// The sync file `name` is a conflicted copy of, or nil if it isn't one.
    static func conflictBaseName(_ name: String, isSyncFileName: (String) -> Bool) -> String? {
        if isSyncFileName(name) { return nil }
        return conflictBaseCandidates(name).first(where: isSyncFileName)
    }

    /// Groups folder entries into sync files and their conflicted copies, sorted by name.
    static func groupSyncFiles(_ names: [String], isSyncFileName: (String) -> Bool) -> [SyncFileGroup] {
        var present = Set<String>()
        var conflicts: [String: [String]] = [:]
        for name in names {
            if isSyncFileName(name) {
                present.insert(name)
                if conflicts[name] == nil { conflicts[name] = [] }
                continue
            }
            guard let base = conflictBaseName(name, isSyncFileName: isSyncFileName) else { continue }
            conflicts[base, default: []].append(name)
        }
        return conflicts.keys.sorted(by: utf16Less).map { canonical in
            SyncFileGroup(
                canonicalName: canonical,
                canonicalPresent: present.contains(canonical),
                conflicts: (conflicts[canonical] ?? []).sorted(by: utf16Less))
        }
    }

    /// Orders strings by UTF-16 code units, matching JavaScript and Kotlin string comparison.
    static func utf16Less(_ a: String, _ b: String) -> Bool {
        a.utf16.lexicographicallyPrecedes(b.utf16)
    }

    private static func rankLess(_ a: CadenceSyncSnapshot, _ b: CadenceSyncSnapshot) -> Bool {
        if a.exportedAtMillis != b.exportedAtMillis { return a.exportedAtMillis < b.exportedAtMillis }
        return utf16Less(a.deviceId, b.deviceId)
    }

    private static func mergeRecords<T>(
        _ ranked: [CadenceSyncSnapshot],
        _ pick: (CadenceSyncSnapshot) -> [T],
        uuid: (T) -> String,
        updatedAt: (T) -> Int64,
        tombstones: [String: SyncTombstoneRecord]
    ) -> [T] {
        var winners: [String: T] = [:]
        // `ranked` is lowest rank first, so ">=" lets a higher-ranked snapshot win a tie.
        for snapshot in ranked {
            for record in pick(snapshot) {
                let key = uuid(record)
                if let current = winners[key], updatedAt(record) < updatedAt(current) { continue }
                winners[key] = record
            }
        }
        return winners.values
            .filter { record in
                guard let tomb = tombstones[uuid(record)] else { return true }
                return tomb.deletedAtMillis < updatedAt(record)
            }
            .sorted { utf16Less(uuid($0), uuid($1)) }
    }

    /// Merges snapshots into one; the result is independent of input order.
    static func mergeSnapshots(_ snapshots: [CadenceSyncSnapshot], deviceId: String) -> CadenceSyncSnapshot {
        // Stable ranking: sort by rank, keeping input order only for exact rank ties.
        let ranked = snapshots.enumerated()
            .sorted { lhs, rhs in
                if rankLess(lhs.element, rhs.element) { return true }
                if rankLess(rhs.element, lhs.element) { return false }
                return lhs.offset < rhs.offset
            }
            .map(\.element)

        var tombstones: [String: SyncTombstoneRecord] = [:]
        for snapshot in ranked {
            for tomb in snapshot.tombstones {
                if let current = tombstones[tomb.syncUuid], tomb.deletedAtMillis < current.deletedAtMillis { continue }
                tombstones[tomb.syncUuid] = tomb
            }
        }

        var merged = CadenceSyncSnapshot()
        merged.exportedAtMillis = ranked.map(\.exportedAtMillis).max() ?? 0
        merged.deviceId = deviceId
        merged.settings = ranked.last(where: { $0.settings != nil })?.settings
        merged.profiles = mergeRecords(ranked, { $0.profiles }, uuid: { $0.syncUuid }, updatedAt: { $0.updatedAtMillis }, tombstones: tombstones)
        merged.tags = mergeRecords(ranked, { $0.tags }, uuid: { $0.syncUuid }, updatedAt: { $0.updatedAtMillis }, tombstones: tombstones)
        merged.routines = mergeRecords(ranked, { $0.routines }, uuid: { $0.syncUuid }, updatedAt: { $0.updatedAtMillis }, tombstones: tombstones)
        // As in exportSnapshot: schema 2 only once a routine needs it.
        merged.schemaVersion = CadenceSyncSnapshot.schema(for: merged.routines)
        merged.eventLogs = mergeRecords(ranked, { $0.eventLogs }, uuid: { $0.syncUuid }, updatedAt: { $0.updatedAtMillis }, tombstones: tombstones)
        merged.tombstones = tombstones.values.sorted { utf16Less($0.syncUuid, $1.syncUuid) }
        return merged
    }

    enum ReadResult {
        case read(CadenceSyncSnapshot)
        case skipped(SkippedSyncFile)
    }

    /// Decodes a sync file, or explains why it must be left alone.
    static func readSyncFile(
        _ file: SyncFolderFile,
        decode: (Data) throws -> CadenceSyncSnapshot = BackupJsonCodec.decode
    ) -> ReadResult {
        let text = String(data: file.content, encoding: .utf8) ?? ""
        if text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return .skipped(SkippedSyncFile(name: file.name, reason: "File is empty (it may still be syncing)."))
        }
        let snapshot: CadenceSyncSnapshot
        do {
            snapshot = try decode(file.content)
        } catch {
            return .skipped(SkippedSyncFile(
                name: file.name,
                reason: "Unreadable (it may still be syncing): \(error.localizedDescription)"))
        }
        if snapshot.schemaVersion > CadenceSyncSnapshot.currentSchemaVersion {
            return .skipped(SkippedSyncFile(
                name: file.name,
                reason: "Written by a newer version of Cadence (schema \(snapshot.schemaVersion)). Update Cadence to merge it."))
        }
        return .read(snapshot)
    }

    /// Plans the resolution of `canonicalName` and its conflicted copies among `files`.
    static func resolveSyncConflicts(
        _ files: [SyncFolderFile],
        canonicalName: String,
        deviceId: String,
        decode: (Data) throws -> CadenceSyncSnapshot = BackupJsonCodec.decode
    ) -> ConflictResolution {
        let isCanonical: (String) -> Bool = { $0 == canonicalName }
        let relevant = files.filter {
            $0.name == canonicalName || conflictBaseName($0.name, isSyncFileName: isCanonical) == canonicalName
        }

        var snapshots: [CadenceSyncSnapshot] = []
        var absorbed: [String] = []
        var skipped: [SkippedSyncFile] = []
        var hadConflicts = false

        for file in relevant {
            let isCopy = file.name != canonicalName
            if isCopy { hadConflicts = true }
            switch readSyncFile(file, decode: decode) {
            case .skipped(let s):
                skipped.append(s)
            case .read(let snapshot):
                snapshots.append(snapshot)
                if isCopy { absorbed.append(file.name) }
            }
        }
        skipped.sort { utf16Less($0.name, $1.name) }

        // Never overwrite a canonical file that couldn't be read: it may still be syncing,
        // or hold fields from a newer schema. Resolve on a later sync once it's readable.
        if skipped.contains(where: { $0.name == canonicalName }) {
            return ConflictResolution(
                canonicalName: canonicalName, merged: nil, absorbed: [], skipped: skipped, hadConflicts: hadConflicts)
        }

        return ConflictResolution(
            canonicalName: canonicalName,
            merged: snapshots.isEmpty ? nil : mergeSnapshots(snapshots, deviceId: deviceId),
            absorbed: absorbed.sorted(by: utf16Less),
            skipped: skipped,
            hadConflicts: hadConflicts)
    }
}
