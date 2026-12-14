import Foundation
import SwiftData

@MainActor
final class SyncSnapshotStore {
    private let modelContext: ModelContext
    private let settings: SettingsStore
    private let notificationManager: NotificationManager

    init(
        modelContext: ModelContext,
        settings: SettingsStore,
        notificationManager: NotificationManager
    ) {
        self.modelContext = modelContext
        self.settings = settings
        self.notificationManager = notificationManager
    }

    func exportSnapshot(includeSettings: Bool = true) throws -> CadenceSyncSnapshot {
        let profiles = try modelContext.fetch(FetchDescriptor<ProfileModel>())
        let tags = try modelContext.fetch(FetchDescriptor<TagModel>())
        let routines = try modelContext.fetch(FetchDescriptor<RoutineModel>())
        let logs = try modelContext.fetch(FetchDescriptor<EventLogModel>())
        let tombstones = try modelContext.fetch(FetchDescriptor<SyncTombstoneModel>())

        let activeUuid = profiles.first(where: { $0.syncUuid == settings.activeProfileSyncUuid })?.syncUuid
            ?? profiles.first?.syncUuid

        let portableSettings: PortableSettingsPayload? = includeSettings ? PortableSettingsPayload(
            themePreference: settings.themePreference.rawValue,
            useDynamicColor: false,
            notificationsEnabled: settings.notificationsEnabled,
            defaultLeadMinutes: settings.defaultLeadMinutes,
            defaultSnoozeMinutes: settings.defaultSnoozeMinutes,
            quietHoursEnabled: settings.quietHoursEnabled,
            quietStartMinutes: settings.quietStartMinutes,
            quietEndMinutes: settings.quietEndMinutes,
            use24HourFormat: settings.use24HourFormat,
            showSecondsInTimers: settings.showSecondsInTimers,
            activeProfileSyncUuid: activeUuid
        ) : nil

        return CadenceSyncSnapshot(
            // Schema 1 apps can still read everything until a routine uses At Set Times.
            schemaVersion: routines.contains { $0.ruleType == .setTimes } ? CadenceSyncSnapshot.currentSchemaVersion : 1,
            exportedAtMillis: TimeFormatters.nowMillis,
            deviceId: settings.getOrCreateDeviceId(),
            settings: portableSettings,
            profiles: profiles.map { p in
                SyncProfileRecord(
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
                    inviteExpiresAtMillis: p.inviteExpiresAtMillis,
                    memberUids: p.memberUidsList,
                    memberNames: p.memberNamesMap
                )
            },
            tags: tags.map { t in
                SyncTagRecord(
                    syncUuid: t.syncUuid,
                    profileSyncUuid: t.profileSyncUuid,
                    name: t.name,
                    colorArgb: t.colorArgb,
                    iconKey: t.iconKey,
                    updatedAtMillis: t.updatedAtMillis
                )
            },
            routines: routines.map { r in
                SyncRoutineRecord(
                    syncUuid: r.syncUuid,
                    profileSyncUuid: r.profileSyncUuid,
                    name: r.name,
                    notes: r.notes,
                    iconKey: r.iconKey,
                    colorArgb: r.colorArgb,
                    ruleType: r.ruleTypeRaw,
                    intervalMinutes: r.intervalMinutes,
                    loopWindowStartMinutes: r.loopWindowStartMinutes,
                    loopWindowEndMinutes: r.loopWindowEndMinutes,
                    dependsOnSyncUuid: r.dependsOnSyncUuid,
                    dependencyDelayMinutes: r.dependencyDelayMinutes,
                    reminderEnabled: r.reminderEnabled,
                    alertQuality: r.alertQualityRaw,
                    reminderOffsetMinutes: r.reminderOffsetMinutes,
                    customReminderText: r.customReminderText,
                    isActive: r.isActive,
                    nextDueAtMillis: r.nextDueAtMillis,
                    lastLoggedAtMillis: r.lastLoggedAtMillis,
                    snoozedUntilMillis: r.snoozedUntilMillis,
                    tagSyncUuids: r.tagSyncUuids,
                    createdAtMillis: r.createdAtMillis,
                    updatedAtMillis: r.updatedAtMillis,
                    setTimes: r.setTimesSchedule
                )
            },
            eventLogs: logs.map { l in
                SyncEventLogRecord(
                    syncUuid: l.syncUuid,
                    profileSyncUuid: l.profileSyncUuid,
                    routineSyncUuid: l.routineSyncUuid,
                    routineNameSnapshot: l.routineNameSnapshot,
                    routineIconSnapshot: l.routineIconSnapshot,
                    routineColorArgb: l.routineColorArgb,
                    loggedAtMillis: l.loggedAtMillis,
                    elapsedSincePreviousMillis: l.elapsedSincePreviousMillis,
                    triggeredByRoutineName: l.triggeredByRoutineName,
                    triggeredDownstreamNames: l.triggeredDownstreamNames,
                    tagSyncUuidsCsv: l.tagSyncUuidsCsv,
                    note: l.note,
                    loggedByUid: l.loggedByUid,
                    loggedByName: l.loggedByName,
                    updatedAtMillis: l.updatedAtMillis
                )
            },
            tombstones: tombstones.map { tomb in
                SyncTombstoneRecord(
                    syncUuid: tomb.syncUuid,
                    entityType: tomb.entityTypeRaw,
                    deletedAtMillis: tomb.deletedAtMillis
                )
            }
        )
    }

    func mergeSnapshot(
        _ remote: CadenceSyncSnapshot,
        applyPortableSettings: Bool = false
    ) throws -> MergeStats {
        var inserted = 0
        var updated = 0
        var deleted = 0

        var tombstonesByUuid = Dictionary(
            uniqueKeysWithValues: try modelContext.fetch(FetchDescriptor<SyncTombstoneModel>()).map { ($0.syncUuid, $0) }
        )

        for rTomb in remote.tombstones {
            if let existing = tombstonesByUuid[rTomb.syncUuid] {
                if rTomb.deletedAtMillis > existing.deletedAtMillis {
                    existing.deletedAtMillis = rTomb.deletedAtMillis
                    existing.entityTypeRaw = rTomb.entityType
                }
            } else {
                let entityType = SyncEntityType(rawValue: rTomb.entityType) ?? .routine
                let model = SyncTombstoneModel(
                    syncUuid: rTomb.syncUuid,
                    entityType: entityType,
                    deletedAtMillis: rTomb.deletedAtMillis
                )
                modelContext.insert(model)
                tombstonesByUuid[rTomb.syncUuid] = model
            }
        }

        // 1. Profiles (Latest Edit Wins + live shared membership sync)
        var localProfilesByUuid = Dictionary(
            uniqueKeysWithValues: try modelContext.fetch(FetchDescriptor<ProfileModel>()).map { ($0.syncUuid, $0) }
        )
        for remoteP in remote.profiles {
            if let tomb = tombstonesByUuid[remoteP.syncUuid], tomb.deletedAtMillis >= remoteP.updatedAtMillis {
                continue
            }
            let encodedMembers = SharedProfileCodec.encodeMemberUids(remoteP.memberUids)
            let encodedNames = SharedProfileCodec.encodeMemberNames(remoteP.memberNames)
            if let local = localProfilesByUuid[remoteP.syncUuid] {
                if remoteP.updatedAtMillis > local.updatedAtMillis {
                    local.name = remoteP.name
                    local.iconKey = remoteP.iconKey
                    local.colorArgb = remoteP.colorArgb
                    local.packKey = remoteP.packKey
                    local.updatedAtMillis = remoteP.updatedAtMillis
                    local.isShared = remoteP.isShared
                    local.ownerUid = remoteP.ownerUid
                    local.inviteCode = remoteP.inviteCode
                    local.inviteExpiresAtMillis = remoteP.inviteExpiresAtMillis
                    local.memberUidsCsv = encodedMembers
                    local.memberNamesJson = encodedNames
                    updated += 1
                } else if remoteP.isShared && (
                    !local.isShared ||
                    remoteP.memberUids != local.memberUidsList ||
                    remoteP.memberNames != local.memberNamesMap ||
                    remoteP.inviteCode != local.inviteCode ||
                    remoteP.inviteExpiresAtMillis != local.inviteExpiresAtMillis
                ) {
                    local.isShared = remoteP.isShared
                    local.ownerUid = remoteP.ownerUid ?? local.ownerUid
                    // The cloud decides the current code: none after it's used, revoked, or retired.
                    local.inviteCode = remoteP.inviteCode
                    local.inviteExpiresAtMillis = remoteP.inviteExpiresAtMillis
                    if !encodedMembers.isEmpty { local.memberUidsCsv = encodedMembers }
                    if encodedNames != "{}" { local.memberNamesJson = encodedNames }
                    updated += 1
                }
            } else {
                let model = ProfileModel(
                    syncUuid: remoteP.syncUuid,
                    name: remoteP.name,
                    iconKey: remoteP.iconKey,
                    colorArgb: remoteP.colorArgb,
                    packKey: remoteP.packKey,
                    createdAtMillis: remoteP.createdAtMillis,
                    updatedAtMillis: remoteP.updatedAtMillis,
                    isShared: remoteP.isShared,
                    ownerUid: remoteP.ownerUid,
                    inviteCode: remoteP.inviteCode,
                    inviteExpiresAtMillis: remoteP.inviteExpiresAtMillis,
                    memberUidsCsv: encodedMembers,
                    memberNamesJson: encodedNames
                )
                modelContext.insert(model)
                localProfilesByUuid[remoteP.syncUuid] = model
                if let tomb = tombstonesByUuid.removeValue(forKey: remoteP.syncUuid) {
                    modelContext.delete(tomb)
                }
                inserted += 1
            }
        }

        // Apply profile tombstones (keep at least 1 profile locally)
        let allProfilesList = Array(localProfilesByUuid.values)
        for localP in allProfilesList {
            if let tomb = tombstonesByUuid[localP.syncUuid],
               tomb.entityType == .profile,
               tomb.deletedAtMillis > localP.updatedAtMillis,
               localProfilesByUuid.count > 1 {
                let uuid = localP.syncUuid
                for log in try modelContext.fetch(FetchDescriptor<EventLogModel>()) where log.profileSyncUuid == uuid {
                    modelContext.delete(log)
                }
                for rout in try modelContext.fetch(FetchDescriptor<RoutineModel>()) where rout.profileSyncUuid == uuid {
                    notificationManager.cancelReminder(routineSyncUuid: rout.syncUuid)
                    modelContext.delete(rout)
                }
                for tag in try modelContext.fetch(FetchDescriptor<TagModel>()) where tag.profileSyncUuid == uuid {
                    modelContext.delete(tag)
                }
                modelContext.delete(localP)
                localProfilesByUuid.removeValue(forKey: uuid)
                deleted += 1
            }
        }

        // 2. Tags
        var localTagsByUuid = Dictionary(
            uniqueKeysWithValues: try modelContext.fetch(FetchDescriptor<TagModel>()).map { ($0.syncUuid, $0) }
        )
        for remoteT in remote.tags {
            if let tomb = tombstonesByUuid[remoteT.syncUuid], tomb.deletedAtMillis >= remoteT.updatedAtMillis {
                continue
            }
            guard localProfilesByUuid[remoteT.profileSyncUuid] != nil else { continue }
            if let local = localTagsByUuid[remoteT.syncUuid] {
                if remoteT.updatedAtMillis > local.updatedAtMillis {
                    local.profileSyncUuid = remoteT.profileSyncUuid
                    local.name = remoteT.name
                    local.colorArgb = remoteT.colorArgb
                    local.iconKey = remoteT.iconKey
                    local.updatedAtMillis = remoteT.updatedAtMillis
                    updated += 1
                }
            } else {
                let model = TagModel(
                    syncUuid: remoteT.syncUuid,
                    profileSyncUuid: remoteT.profileSyncUuid,
                    name: remoteT.name,
                    colorArgb: remoteT.colorArgb,
                    iconKey: remoteT.iconKey,
                    updatedAtMillis: remoteT.updatedAtMillis
                )
                modelContext.insert(model)
                localTagsByUuid[remoteT.syncUuid] = model
                if let tomb = tombstonesByUuid.removeValue(forKey: remoteT.syncUuid) {
                    modelContext.delete(tomb)
                }
                inserted += 1
            }
        }

        for localT in Array(localTagsByUuid.values) {
            if let tomb = tombstonesByUuid[localT.syncUuid],
               tomb.entityType == .tag,
               tomb.deletedAtMillis > localT.updatedAtMillis {
                modelContext.delete(localT)
                localTagsByUuid.removeValue(forKey: localT.syncUuid)
                deleted += 1
            }
        }

        // 3. Routines
        var localRoutinesByUuid = Dictionary(
            uniqueKeysWithValues: try modelContext.fetch(FetchDescriptor<RoutineModel>()).map { ($0.syncUuid, $0) }
        )
        for remoteR in remote.routines {
            if let tomb = tombstonesByUuid[remoteR.syncUuid], tomb.deletedAtMillis >= remoteR.updatedAtMillis {
                continue
            }
            guard localProfilesByUuid[remoteR.profileSyncUuid] != nil else { continue }
            let filteredTags = remoteR.tagSyncUuids.filter { localTagsByUuid[$0] != nil }

            if let local = localRoutinesByUuid[remoteR.syncUuid] {
                if remoteR.updatedAtMillis > local.updatedAtMillis {
                    local.profileSyncUuid = remoteR.profileSyncUuid
                    local.name = remoteR.name
                    local.notes = remoteR.notes
                    local.iconKey = remoteR.iconKey
                    local.colorArgb = remoteR.colorArgb
                    local.ruleTypeRaw = remoteR.ruleType
                    local.setTimesJson = remoteR.setTimes?.toJsonString()
                    local.intervalMinutes = max(1, remoteR.intervalMinutes)
                    local.loopWindowStartMinutes = min(max(0, remoteR.loopWindowStartMinutes), 1439)
                    local.loopWindowEndMinutes = min(max(0, remoteR.loopWindowEndMinutes), 1439)
                    local.dependsOnSyncUuid = remoteR.dependsOnSyncUuid
                    local.dependencyDelayMinutes = max(0, remoteR.dependencyDelayMinutes)
                    local.reminderEnabled = remoteR.reminderEnabled
                    local.alertQualityRaw = remoteR.alertQuality
                    local.reminderOffsetMinutes = max(0, remoteR.reminderOffsetMinutes)
                    local.customReminderText = remoteR.customReminderText
                    local.isActive = remoteR.isActive
                    local.nextDueAtMillis = remoteR.nextDueAtMillis
                    local.lastLoggedAtMillis = remoteR.lastLoggedAtMillis
                    local.snoozedUntilMillis = remoteR.snoozedUntilMillis
                    local.tagSyncUuids = filteredTags
                    local.updatedAtMillis = remoteR.updatedAtMillis
                    updated += 1
                }
            } else {
                let model = RoutineModel(
                    syncUuid: remoteR.syncUuid,
                    profileSyncUuid: remoteR.profileSyncUuid,
                    name: remoteR.name,
                    notes: remoteR.notes,
                    iconKey: remoteR.iconKey,
                    colorArgb: remoteR.colorArgb,
                    ruleType: ScheduleRuleType(rawValue: remoteR.ruleType) ?? .afterCompletion,
                    intervalMinutes: max(1, remoteR.intervalMinutes),
                    loopWindowStartMinutes: min(max(0, remoteR.loopWindowStartMinutes), 1439),
                    loopWindowEndMinutes: min(max(0, remoteR.loopWindowEndMinutes), 1439),
                    dependsOnSyncUuid: remoteR.dependsOnSyncUuid,
                    dependencyDelayMinutes: max(0, remoteR.dependencyDelayMinutes),
                    reminderEnabled: remoteR.reminderEnabled,
                    alertQuality: AlertQuality(rawValue: remoteR.alertQuality) ?? .standardNotification,
                    reminderOffsetMinutes: max(0, remoteR.reminderOffsetMinutes),
                    customReminderText: remoteR.customReminderText,
                    isActive: remoteR.isActive,
                    nextDueAtMillis: remoteR.nextDueAtMillis,
                    lastLoggedAtMillis: remoteR.lastLoggedAtMillis,
                    snoozedUntilMillis: remoteR.snoozedUntilMillis,
                    tagSyncUuids: filteredTags,
                    createdAtMillis: remoteR.createdAtMillis,
                    updatedAtMillis: remoteR.updatedAtMillis
                )
                model.setTimesJson = remoteR.setTimes?.toJsonString()
                modelContext.insert(model)
                localRoutinesByUuid[remoteR.syncUuid] = model
                if let tomb = tombstonesByUuid.removeValue(forKey: remoteR.syncUuid) {
                    modelContext.delete(tomb)
                }
                inserted += 1
            }
        }

        for localR in Array(localRoutinesByUuid.values) {
            if let tomb = tombstonesByUuid[localR.syncUuid],
               tomb.entityType == .routine,
               tomb.deletedAtMillis > localR.updatedAtMillis {
                notificationManager.cancelReminder(routineSyncUuid: localR.syncUuid)
                modelContext.delete(localR)
                localRoutinesByUuid.removeValue(forKey: localR.syncUuid)
                deleted += 1
            }
        }

        // 4. Event Logs
        var localLogsByUuid = Dictionary(
            uniqueKeysWithValues: try modelContext.fetch(FetchDescriptor<EventLogModel>()).map { ($0.syncUuid, $0) }
        )
        for remoteL in remote.eventLogs {
            if let tomb = tombstonesByUuid[remoteL.syncUuid], tomb.deletedAtMillis >= remoteL.updatedAtMillis {
                continue
            }
            guard localProfilesByUuid[remoteL.profileSyncUuid] != nil else { continue }
            if let local = localLogsByUuid[remoteL.syncUuid] {
                if remoteL.updatedAtMillis > local.updatedAtMillis {
                    local.profileSyncUuid = remoteL.profileSyncUuid
                    local.routineSyncUuid = remoteL.routineSyncUuid
                    local.routineNameSnapshot = remoteL.routineNameSnapshot
                    local.routineIconSnapshot = remoteL.routineIconSnapshot
                    local.routineColorArgb = remoteL.routineColorArgb
                    local.loggedAtMillis = remoteL.loggedAtMillis
                    local.elapsedSincePreviousMillis = remoteL.elapsedSincePreviousMillis
                    local.triggeredByRoutineName = remoteL.triggeredByRoutineName
                    local.triggeredDownstreamNames = remoteL.triggeredDownstreamNames
                    local.tagSyncUuidsCsv = remoteL.tagSyncUuidsCsv
                    local.note = remoteL.note
                    local.loggedByUid = remoteL.loggedByUid
                    local.loggedByName = remoteL.loggedByName
                    local.updatedAtMillis = remoteL.updatedAtMillis
                    updated += 1
                }
            } else {
                let model = EventLogModel(
                    syncUuid: remoteL.syncUuid,
                    profileSyncUuid: remoteL.profileSyncUuid,
                    routineSyncUuid: remoteL.routineSyncUuid,
                    routineNameSnapshot: remoteL.routineNameSnapshot,
                    routineIconSnapshot: remoteL.routineIconSnapshot,
                    routineColorArgb: remoteL.routineColorArgb,
                    loggedAtMillis: remoteL.loggedAtMillis,
                    elapsedSincePreviousMillis: remoteL.elapsedSincePreviousMillis,
                    triggeredByRoutineName: remoteL.triggeredByRoutineName,
                    triggeredDownstreamNames: remoteL.triggeredDownstreamNames,
                    tagSyncUuidsCsv: remoteL.tagSyncUuidsCsv,
                    note: remoteL.note,
                    loggedByUid: remoteL.loggedByUid,
                    loggedByName: remoteL.loggedByName,
                    updatedAtMillis: remoteL.updatedAtMillis
                )
                modelContext.insert(model)
                localLogsByUuid[remoteL.syncUuid] = model
                if let tomb = tombstonesByUuid.removeValue(forKey: remoteL.syncUuid) {
                    modelContext.delete(tomb)
                }
                inserted += 1
            }
        }

        for localL in Array(localLogsByUuid.values) {
            if let tomb = tombstonesByUuid[localL.syncUuid],
               tomb.entityType == .eventLog,
               tomb.deletedAtMillis > localL.updatedAtMillis {
                modelContext.delete(localL)
                localLogsByUuid.removeValue(forKey: localL.syncUuid)
                deleted += 1
            }
        }

        if applyPortableSettings, let payload = remote.settings {
            settings.applyPortableSettings(payload)
        }
        if localProfilesByUuid[settings.activeProfileSyncUuid] == nil,
           let firstUuid = localProfilesByUuid.values.sorted(by: { $0.createdAtMillis < $1.createdAtMillis }).first?.syncUuid {
            settings.activeProfileSyncUuid = firstUuid
        }

        try modelContext.save()

        let currentRoutines = try modelContext.fetch(FetchDescriptor<RoutineModel>())
        notificationManager.rescheduleAll(routines: currentRoutines, settings: settings)

        return MergeStats(insertedCount: inserted, updatedCount: updated, deletedCount: deleted)
    }

    func replaceWithSnapshot(_ snapshot: CadenceSyncSnapshot) throws -> MergeStats {
        let existingRoutines = try modelContext.fetch(FetchDescriptor<RoutineModel>())
        existingRoutines.forEach { notificationManager.cancelReminder(routineSyncUuid: $0.syncUuid) }

        for item in try modelContext.fetch(FetchDescriptor<SyncTombstoneModel>()) { modelContext.delete(item) }
        for item in try modelContext.fetch(FetchDescriptor<EventLogModel>()) { modelContext.delete(item) }
        for item in existingRoutines { modelContext.delete(item) }
        for item in try modelContext.fetch(FetchDescriptor<TagModel>()) { modelContext.delete(item) }
        for item in try modelContext.fetch(FetchDescriptor<ProfileModel>()) { modelContext.delete(item) }

        var inserted = 0
        var insertedProfiles: [String: ProfileModel] = [:]

        for p in snapshot.profiles {
            let model = ProfileModel(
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
                inviteExpiresAtMillis: p.inviteExpiresAtMillis,
                memberUidsCsv: SharedProfileCodec.encodeMemberUids(p.memberUids),
                memberNamesJson: SharedProfileCodec.encodeMemberNames(p.memberNames)
            )
            modelContext.insert(model)
            insertedProfiles[p.syncUuid] = model
            inserted += 1
        }

        if insertedProfiles.isEmpty {
            let fallback = ProfileModel(name: "Personal", iconKey: "schedule")
            modelContext.insert(fallback)
            insertedProfiles[fallback.syncUuid] = fallback
            inserted += 1
        }

        for t in snapshot.tags where insertedProfiles[t.profileSyncUuid] != nil {
            let model = TagModel(
                syncUuid: t.syncUuid,
                profileSyncUuid: t.profileSyncUuid,
                name: t.name,
                colorArgb: t.colorArgb,
                iconKey: t.iconKey,
                updatedAtMillis: t.updatedAtMillis
            )
            modelContext.insert(model)
            inserted += 1
        }

        for r in snapshot.routines where insertedProfiles[r.profileSyncUuid] != nil {
            let model = RoutineModel(
                syncUuid: r.syncUuid,
                profileSyncUuid: r.profileSyncUuid,
                name: r.name,
                notes: r.notes,
                iconKey: r.iconKey,
                colorArgb: r.colorArgb,
                ruleType: ScheduleRuleType(rawValue: r.ruleType) ?? .afterCompletion,
                intervalMinutes: max(1, r.intervalMinutes),
                loopWindowStartMinutes: min(max(0, r.loopWindowStartMinutes), 1439),
                loopWindowEndMinutes: min(max(0, r.loopWindowEndMinutes), 1439),
                dependsOnSyncUuid: r.dependsOnSyncUuid,
                dependencyDelayMinutes: max(0, r.dependencyDelayMinutes),
                reminderEnabled: r.reminderEnabled,
                alertQuality: AlertQuality(rawValue: r.alertQuality) ?? .standardNotification,
                reminderOffsetMinutes: max(0, r.reminderOffsetMinutes),
                customReminderText: r.customReminderText,
                isActive: r.isActive,
                nextDueAtMillis: r.nextDueAtMillis,
                lastLoggedAtMillis: r.lastLoggedAtMillis,
                snoozedUntilMillis: r.snoozedUntilMillis,
                tagSyncUuids: r.tagSyncUuids,
                createdAtMillis: r.createdAtMillis,
                updatedAtMillis: r.updatedAtMillis
            )
            model.setTimesJson = r.setTimes?.toJsonString()
            modelContext.insert(model)
            inserted += 1
        }

        for l in snapshot.eventLogs where insertedProfiles[l.profileSyncUuid] != nil {
            let model = EventLogModel(
                syncUuid: l.syncUuid,
                profileSyncUuid: l.profileSyncUuid,
                routineSyncUuid: l.routineSyncUuid,
                routineNameSnapshot: l.routineNameSnapshot,
                routineIconSnapshot: l.routineIconSnapshot,
                routineColorArgb: l.routineColorArgb,
                loggedAtMillis: l.loggedAtMillis,
                elapsedSincePreviousMillis: l.elapsedSincePreviousMillis,
                triggeredByRoutineName: l.triggeredByRoutineName,
                triggeredDownstreamNames: l.triggeredDownstreamNames,
                tagSyncUuidsCsv: l.tagSyncUuidsCsv,
                note: l.note,
                loggedByUid: l.loggedByUid,
                loggedByName: l.loggedByName,
                updatedAtMillis: l.updatedAtMillis
            )
            modelContext.insert(model)
            inserted += 1
        }

        for tomb in snapshot.tombstones {
            let model = SyncTombstoneModel(
                syncUuid: tomb.syncUuid,
                entityType: SyncEntityType(rawValue: tomb.entityType) ?? .routine,
                deletedAtMillis: tomb.deletedAtMillis
            )
            modelContext.insert(model)
        }

        if let s = snapshot.settings {
            settings.applyPortableSettings(s)
            if let activeUuid = s.activeProfileSyncUuid, insertedProfiles[activeUuid] != nil {
                settings.activeProfileSyncUuid = activeUuid
            } else if let first = insertedProfiles.values.first {
                settings.activeProfileSyncUuid = first.syncUuid
            }
        } else if let first = insertedProfiles.values.first {
            settings.activeProfileSyncUuid = first.syncUuid
        }

        settings.hasCompletedOnboarding = true
        try modelContext.save()

        let currentRoutines = try modelContext.fetch(FetchDescriptor<RoutineModel>())
        notificationManager.rescheduleAll(routines: currentRoutines, settings: settings)

        return MergeStats(insertedCount: inserted)
    }
}
