import Foundation

enum BackupJsonCodec {
    enum CodecError: LocalizedError {
        case invalidJson(String)

        var errorDescription: String? {
            switch self {
            case .invalidJson(let reason): return reason
            }
        }
    }

    static func encode(_ snapshot: CadenceSyncSnapshot, pretty: Bool = true) throws -> Data {
        let encoder = JSONEncoder()
        var formatting: JSONEncoder.OutputFormatting = [.sortedKeys]
        if pretty {
            formatting.insert(.prettyPrinted)
        }
        encoder.outputFormatting = formatting
        return try encoder.encode(snapshot)
    }

    static func encodeString(_ snapshot: CadenceSyncSnapshot, pretty: Bool = true) throws -> String {
        let data = try encode(snapshot, pretty: pretty)
        return String(data: data, encoding: .utf8) ?? "{}"
    }

    static func decode(_ data: Data) throws -> CadenceSyncSnapshot {
        guard let root = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw CodecError.invalidJson("File is not a valid JSON object.")
        }
        let schemaVersion = root["schemaVersion"] as? Int ?? 0
        guard schemaVersion >= 1 else {
            throw CodecError.invalidJson("Unsupported or missing Cadence backup schemaVersion.")
        }
        guard root["profiles"] != nil || root["routines"] != nil else {
            throw CodecError.invalidJson("File does not appear to be a valid Cadence backup.")
        }

        var settingsPayload: PortableSettingsPayload? = nil
        if let s = root["settings"] as? [String: Any] {
            settingsPayload = PortableSettingsPayload(
                themePreference: s["themePreference"] as? String ?? ThemePreference.system.rawValue,
                useDynamicColor: s["useDynamicColor"] as? Bool ?? false,
                notificationsEnabled: s["notificationsEnabled"] as? Bool ?? true,
                defaultLeadMinutes: s["defaultLeadMinutes"] as? Int ?? 0,
                defaultSnoozeMinutes: s["defaultSnoozeMinutes"] as? Int ?? 15,
                quietHoursEnabled: s["quietHoursEnabled"] as? Bool ?? false,
                quietStartMinutes: s["quietStartMinutes"] as? Int ?? 22 * 60,
                quietEndMinutes: s["quietEndMinutes"] as? Int ?? 7 * 60,
                use24HourFormat: s["use24HourFormat"] as? Bool ?? false,
                showSecondsInTimers: s["showSecondsInTimers"] as? Bool ?? true,
                activeProfileSyncUuid: nullableString(s["activeProfileSyncUuid"])
            )
        }

        let rawProfiles = root["profiles"] as? [[String: Any]] ?? []
        let profiles: [SyncProfileRecord] = rawProfiles.compactMap { o in
            guard let syncUuid = nullableString(o["syncUuid"]),
                  let name = nullableString(o["name"]) else { return nil }
            let rawMembers = o["memberUids"] as? [Any] ?? []
            var seenMembers = Set<String>()
            let memberUids = rawMembers.compactMap { nullableString($0) }
                .filter { seenMembers.insert($0).inserted }
            let rawMemberNames = o["memberNames"] as? [String: Any] ?? [:]
            var memberNames: [String: String] = [:]
            for (k, v) in rawMemberNames {
                let key = k.trimmingCharacters(in: .whitespacesAndNewlines)
                if !key.isEmpty, let val = nullableString(v) {
                    memberNames[key] = val
                }
            }
            return SyncProfileRecord(
                syncUuid: syncUuid,
                name: name,
                iconKey: nullableString(o["iconKey"]) ?? "schedule",
                colorArgb: int64Value(o["colorArgb"]) ?? CadenceTagPalette.colorArgb(at: 0),
                packKey: nullableString(o["packKey"]),
                createdAtMillis: int64Value(o["createdAtMillis"]) ?? 0,
                updatedAtMillis: int64Value(o["updatedAtMillis"]) ?? 0,
                isShared: o["isShared"] as? Bool ?? false,
                ownerUid: nullableString(o["ownerUid"]),
                inviteCode: nullableString(o["inviteCode"]),
                memberUids: memberUids,
                memberNames: memberNames
            )
        }

        let rawTags = root["tags"] as? [[String: Any]] ?? []
        let tags: [SyncTagRecord] = rawTags.compactMap { o in
            guard let syncUuid = nullableString(o["syncUuid"]),
                  let profileSyncUuid = nullableString(o["profileSyncUuid"]),
                  let name = nullableString(o["name"]) else { return nil }
            return SyncTagRecord(
                syncUuid: syncUuid,
                profileSyncUuid: profileSyncUuid,
                name: name,
                colorArgb: int64Value(o["colorArgb"]) ?? CadenceTagPalette.colorArgb(at: 0),
                iconKey: nullableString(o["iconKey"]) ?? "label",
                updatedAtMillis: int64Value(o["updatedAtMillis"]) ?? 0
            )
        }

        let rawRoutines = root["routines"] as? [[String: Any]] ?? []
        let routines: [SyncRoutineRecord] = rawRoutines.compactMap { o in
            guard let syncUuid = nullableString(o["syncUuid"]),
                  let profileSyncUuid = nullableString(o["profileSyncUuid"]),
                  let name = nullableString(o["name"]) else { return nil }
            let tagSyncUuids = (o["tagSyncUuids"] as? [Any] ?? []).compactMap { nullableString($0) }
            let setTimes = SetTimesSchedule.sanitize(o["setTimes"])
            var ruleType = ScheduleRuleType(rawValue: o["ruleType"] as? String ?? "")?.rawValue
                ?? ScheduleRuleType.afterCompletion.rawValue
            // A rule we can't run without its schedule falls back to On-Demand.
            if ruleType == ScheduleRuleType.setTimes.rawValue && setTimes == nil {
                ruleType = ScheduleRuleType.manualOnly.rawValue
            }
            let alertQuality = AlertQuality(rawValue: o["alertQuality"] as? String ?? "")?.rawValue
                ?? AlertQuality.standardNotification.rawValue

            return SyncRoutineRecord(
                syncUuid: syncUuid,
                profileSyncUuid: profileSyncUuid,
                name: name,
                notes: o["notes"] as? String ?? "",
                iconKey: nullableString(o["iconKey"]) ?? "schedule",
                colorArgb: int64Value(o["colorArgb"]) ?? CadenceTagPalette.colorArgb(at: 0),
                ruleType: ruleType,
                intervalMinutes: max(1, intValue(o["intervalMinutes"]) ?? 180),
                loopWindowStartMinutes: min(max(0, intValue(o["loopWindowStartMinutes"]) ?? (7 * 60)), 1439),
                loopWindowEndMinutes: min(max(0, intValue(o["loopWindowEndMinutes"]) ?? (21 * 60)), 1439),
                dependsOnSyncUuid: nullableString(o["dependsOnSyncUuid"]),
                dependencyDelayMinutes: max(0, intValue(o["dependencyDelayMinutes"]) ?? 0),
                reminderEnabled: o["reminderEnabled"] as? Bool ?? true,
                alertQuality: alertQuality,
                reminderOffsetMinutes: max(0, intValue(o["reminderOffsetMinutes"]) ?? 0),
                customReminderText: o["customReminderText"] as? String ?? "",
                isActive: o["isActive"] as? Bool ?? true,
                nextDueAtMillis: int64Value(o["nextDueAtMillis"]),
                lastLoggedAtMillis: int64Value(o["lastLoggedAtMillis"]),
                snoozedUntilMillis: int64Value(o["snoozedUntilMillis"]),
                tagSyncUuids: tagSyncUuids,
                createdAtMillis: int64Value(o["createdAtMillis"]) ?? 0,
                updatedAtMillis: int64Value(o["updatedAtMillis"]) ?? 0,
                setTimes: setTimes
            )
        }

        let rawLogs = root["eventLogs"] as? [[String: Any]] ?? []
        let eventLogs: [SyncEventLogRecord] = rawLogs.compactMap { o in
            guard let syncUuid = nullableString(o["syncUuid"]),
                  let profileSyncUuid = nullableString(o["profileSyncUuid"]) else { return nil }
            return SyncEventLogRecord(
                syncUuid: syncUuid,
                profileSyncUuid: profileSyncUuid,
                routineSyncUuid: nullableString(o["routineSyncUuid"]),
                routineNameSnapshot: nullableString(o["routineNameSnapshot"]) ?? "Routine",
                routineIconSnapshot: nullableString(o["routineIconSnapshot"]) ?? "schedule",
                routineColorArgb: int64Value(o["routineColorArgb"]) ?? CadenceTagPalette.colorArgb(at: 0),
                loggedAtMillis: int64Value(o["loggedAtMillis"]) ?? 0,
                elapsedSincePreviousMillis: int64Value(o["elapsedSincePreviousMillis"]),
                triggeredByRoutineName: nullableString(o["triggeredByRoutineName"]),
                triggeredDownstreamNames: o["triggeredDownstreamNames"] as? String ?? "",
                tagSyncUuidsCsv: o["tagSyncUuidsCsv"] as? String ?? "",
                note: o["note"] as? String ?? "",
                loggedByUid: nullableString(o["loggedByUid"]),
                loggedByName: nullableString(o["loggedByName"]),
                updatedAtMillis: int64Value(o["updatedAtMillis"]) ?? 0
            )
        }

        let rawTombs = root["tombstones"] as? [[String: Any]] ?? []
        let tombstones: [SyncTombstoneRecord] = rawTombs.compactMap { o in
            guard let syncUuid = nullableString(o["syncUuid"]),
                  let entityType = SyncEntityType(rawValue: o["entityType"] as? String ?? "")?.rawValue else { return nil }
            return SyncTombstoneRecord(
                syncUuid: syncUuid,
                entityType: entityType,
                deletedAtMillis: int64Value(o["deletedAtMillis"]) ?? 0
            )
        }

        return CadenceSyncSnapshot(
            schemaVersion: schemaVersion,
            exportedAtMillis: int64Value(root["exportedAtMillis"]) ?? TimeFormatters.nowMillis,
            deviceId: root["deviceId"] as? String ?? "",
            settings: settingsPayload,
            profiles: profiles,
            tags: tags,
            routines: routines,
            eventLogs: eventLogs,
            tombstones: tombstones
        )
    }

    static func buildPreview(displayName: String, data: Data) throws -> BackupPreview {
        let snapshot = try decode(data)
        return BackupPreview(
            displayName: displayName,
            schemaVersion: snapshot.schemaVersion,
            exportedAtMillis: snapshot.exportedAtMillis,
            profileCount: snapshot.profiles.count,
            routineCount: snapshot.routines.count,
            tagCount: snapshot.tags.count,
            logCount: snapshot.eventLogs.count,
            snapshot: snapshot
        )
    }

    private static func nullableString(_ raw: Any?) -> String? {
        guard let str = raw as? String else { return nil }
        let trimmed = str.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }

    private static func int64Value(_ raw: Any?) -> Int64? {
        if let v = raw as? Int64 { return v }
        if let v = raw as? Int { return Int64(v) }
        if let v = raw as? NSNumber { return v.int64Value }
        if let s = raw as? String { return Int64(s.trimmingCharacters(in: .whitespacesAndNewlines)) }
        return nil
    }

    private static func intValue(_ raw: Any?) -> Int? {
        if let v = raw as? Int { return v }
        if let v = raw as? NSNumber { return v.intValue }
        if let s = raw as? String { return Int(s.trimmingCharacters(in: .whitespacesAndNewlines)) }
        return nil
    }
}
