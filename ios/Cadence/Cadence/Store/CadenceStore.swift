import Foundation
import Observation
import SwiftData

@Observable
@MainActor
final class CadenceStore {
    let modelContext: ModelContext
    let settings: SettingsStore
    let notificationManager: NotificationManager

    var authorProvider: () -> AuthorIdentity? = { nil }
    var onDataChanged: () -> Void = {}

    var profiles: [ProfileModel] = []
    var allTags: [TagModel] = []
    var allRoutines: [RoutineModel] = []
    var allLogs: [EventLogModel] = []
    var nowMillis: Int64 = TimeFormatters.nowMillis

    private var tickerTask: Task<Void, Never>?

    var activeProfile: ProfileModel? {
        profiles.first(where: { $0.syncUuid == settings.activeProfileSyncUuid }) ?? profiles.first
    }

    var activeProfileSyncUuid: String {
        activeProfile?.syncUuid ?? settings.activeProfileSyncUuid
    }

    var activeTags: [TagModel] {
        let pUuid = activeProfileSyncUuid
        return allTags
            .filter { $0.profileSyncUuid == pUuid }
            .sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
    }

    var activeRoutines: [RoutineModel] {
        let pUuid = activeProfileSyncUuid
        return allRoutines.filter { $0.profileSyncUuid == pUuid }
    }

    var activeLogs: [EventLogModel] {
        let pUuid = activeProfileSyncUuid
        return allLogs
            .filter { $0.profileSyncUuid == pUuid }
            .sorted { $0.loggedAtMillis > $1.loggedAtMillis }
    }

    var tagsByUuid: [String: TagModel] {
        Dictionary(uniqueKeysWithValues: allTags.map { ($0.syncUuid, $0) })
    }

    var routinesByUuid: [String: RoutineModel] {
        Dictionary(uniqueKeysWithValues: allRoutines.map { ($0.syncUuid, $0) })
    }

    init(
        modelContext: ModelContext,
        settings: SettingsStore,
        notificationManager: NotificationManager
    ) {
        self.modelContext = modelContext
        self.settings = settings
        self.notificationManager = notificationManager
        refreshFromSwiftData()
        startTicker()
    }

    func startTicker() {
        tickerTask?.cancel()
        tickerTask = Task { [weak self] in
            var ticks = 0
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                guard let self else { return }
                self.nowMillis = TimeFormatters.nowMillis
                ticks += 1
                // At Set Times routines move on when a slot is missed, with no change to trigger it.
                if ticks % 15 == 0, self.refreshSetTimesDue() {
                    try? self.modelContext.save()
                    self.notificationManager.rescheduleAll(routines: self.allRoutines, settings: self.settings)
                }
            }
        }
    }

    func refreshFromSwiftData() {
        profiles = (try? modelContext.fetch(
            FetchDescriptor<ProfileModel>(sortBy: [SortDescriptor(\.createdAtMillis, order: .forward)])
        )) ?? []
        allTags = (try? modelContext.fetch(
            FetchDescriptor<TagModel>(sortBy: [SortDescriptor(\.name, order: .forward)])
        )) ?? []
        allRoutines = (try? modelContext.fetch(
            FetchDescriptor<RoutineModel>(sortBy: [SortDescriptor(\.createdAtMillis, order: .forward)])
        )) ?? []
        allLogs = (try? modelContext.fetch(
            FetchDescriptor<EventLogModel>(sortBy: [SortDescriptor(\.loggedAtMillis, order: .reverse)])
        )) ?? []

        if !profiles.isEmpty && profiles.first(where: { $0.syncUuid == settings.activeProfileSyncUuid }) == nil {
            settings.activeProfileSyncUuid = profiles[0].syncUuid
        }
        nowMillis = TimeFormatters.nowMillis
    }

    func selectProfile(_ syncUuid: String) {
        guard profiles.contains(where: { $0.syncUuid == syncUuid }) else { return }
        settings.activeProfileSyncUuid = syncUuid
    }

    func createProfile(name: String, iconKey: String, colorArgb: Int64) {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        let now = TimeFormatters.nowMillis
        let profile = ProfileModel(
            name: trimmed,
            iconKey: iconKey,
            colorArgb: colorArgb,
            createdAtMillis: now,
            updatedAtMillis: now
        )
        modelContext.insert(profile)
        settings.activeProfileSyncUuid = profile.syncUuid
        persistAndNotify()
    }

    func renameProfile(syncUuid: String, newName: String, iconKey: String, colorArgb: Int64) {
        guard let profile = profiles.first(where: { $0.syncUuid == syncUuid }) else { return }
        let trimmed = newName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        profile.name = trimmed
        profile.iconKey = iconKey
        profile.colorArgb = colorArgb
        profile.updatedAtMillis = TimeFormatters.nowMillis
        persistAndNotify()
    }

    func deleteProfile(syncUuid: String) {
        guard profiles.count > 1, let target = profiles.first(where: { $0.syncUuid == syncUuid }) else { return }
        let now = TimeFormatters.nowMillis
        for log in allLogs where log.profileSyncUuid == syncUuid {
            recordTombstone(uuid: log.syncUuid, type: .eventLog, deletedAtMillis: now)
            modelContext.delete(log)
        }
        for routine in allRoutines where routine.profileSyncUuid == syncUuid {
            notificationManager.cancelReminder(routineSyncUuid: routine.syncUuid)
            recordTombstone(uuid: routine.syncUuid, type: .routine, deletedAtMillis: now)
            modelContext.delete(routine)
        }
        for tag in allTags where tag.profileSyncUuid == syncUuid {
            recordTombstone(uuid: tag.syncUuid, type: .tag, deletedAtMillis: now)
            modelContext.delete(tag)
        }
        recordTombstone(uuid: target.syncUuid, type: .profile, deletedAtMillis: now)
        modelContext.delete(target)
        if settings.activeProfileSyncUuid == syncUuid,
           let next = profiles.first(where: { $0.syncUuid != syncUuid }) {
            settings.activeProfileSyncUuid = next.syncUuid
        }
        persistAndNotify()
    }

    func updateProfileSharingDirect(
        profileSyncUuid: String,
        isShared: Bool,
        ownerUid: String?,
        inviteCode: String?,
        inviteExpiresAtMillis: Int64? = nil,
        memberUids: [String],
        memberNames: [String: String],
        updatedAtMillis: Int64
    ) {
        guard let profile = profiles.first(where: { $0.syncUuid == profileSyncUuid }) else { return }
        profile.isShared = isShared
        profile.ownerUid = ownerUid
        profile.inviteCode = inviteCode
        profile.inviteExpiresAtMillis = inviteExpiresAtMillis
        profile.memberUidsCsv = SharedProfileCodec.encodeMemberUids(memberUids)
        profile.memberNamesJson = SharedProfileCodec.encodeMemberNames(memberNames)
        profile.updatedAtMillis = updatedAtMillis
        try? modelContext.save()
        refreshFromSwiftData()
    }

    func leaveSharedProfileLocally(profileSyncUuid: String) {
        guard let target = profiles.first(where: { $0.syncUuid == profileSyncUuid }) else { return }
        for log in allLogs where log.profileSyncUuid == profileSyncUuid { modelContext.delete(log) }
        for routine in allRoutines where routine.profileSyncUuid == profileSyncUuid {
            notificationManager.cancelReminder(routineSyncUuid: routine.syncUuid)
            modelContext.delete(routine)
        }
        for tag in allTags where tag.profileSyncUuid == profileSyncUuid { modelContext.delete(tag) }
        modelContext.delete(target)

        if profiles.count <= 1 {
            let fallback = ProfileModel(name: "Personal", iconKey: "schedule")
            modelContext.insert(fallback)
            settings.activeProfileSyncUuid = fallback.syncUuid
        } else if settings.activeProfileSyncUuid == profileSyncUuid,
                  let next = profiles.first(where: { $0.syncUuid != profileSyncUuid }) {
            settings.activeProfileSyncUuid = next.syncUuid
        }
        try? modelContext.save()
        refreshFromSwiftData()
        notificationManager.rescheduleAll(routines: allRoutines, settings: settings)
    }

    func saveTag(existingUuid: String?, name: String, colorArgb: Int64, iconKey: String) {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, !activeProfileSyncUuid.isEmpty else { return }
        let now = TimeFormatters.nowMillis
        if let existingUuid, let tag = allTags.first(where: { $0.syncUuid == existingUuid }) {
            tag.name = trimmed
            tag.colorArgb = colorArgb
            tag.iconKey = iconKey
            tag.updatedAtMillis = now
        } else {
            let tag = TagModel(
                profileSyncUuid: activeProfileSyncUuid,
                name: trimmed,
                colorArgb: colorArgb,
                iconKey: iconKey,
                updatedAtMillis: now
            )
            modelContext.insert(tag)
        }
        persistAndNotify()
    }

    func deleteTag(_ tagSyncUuid: String) {
        guard let tag = allTags.first(where: { $0.syncUuid == tagSyncUuid }) else { return }
        let now = TimeFormatters.nowMillis
        for routine in allRoutines where routine.tagSyncUuids.contains(tagSyncUuid) {
            routine.tagSyncUuids.removeAll { $0 == tagSyncUuid }
            routine.updatedAtMillis = now
        }
        recordTombstone(uuid: tag.syncUuid, type: .tag, deletedAtMillis: now)
        modelContext.delete(tag)
        persistAndNotify()
    }

    func saveRoutine(
        existingUuid: String?,
        name: String,
        notes: String,
        iconKey: String,
        colorArgb: Int64,
        ruleType: ScheduleRuleType,
        intervalMinutes: Int,
        loopWindowStartMinutes: Int,
        loopWindowEndMinutes: Int,
        dependsOnSyncUuid: String?,
        dependencyDelayMinutes: Int,
        reminderEnabled: Bool,
        alertQuality: AlertQuality,
        reminderOffsetMinutes: Int,
        customReminderText: String,
        isActive: Bool,
        tagSyncUuids: [String],
        setTimes: SetTimesSchedule? = nil
    ) {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, !activeProfileSyncUuid.isEmpty else { return }
        let now = TimeFormatters.nowMillis
        // At Set Times: changing the schedule restarts the tally; other edits keep it.
        func storedSchedule(previous: SetTimesSchedule?) -> String? {
            guard ruleType == .setTimes, var incoming = setTimes, incoming.problem == nil else { return nil }
            if let previous, !incoming.scheduleDiffers(from: previous) {
                incoming.editedAtMillis = previous.editedAtMillis
            } else {
                incoming.editedAtMillis = now
            }
            incoming.tallyResetAtMillis = previous?.tallyResetAtMillis
            return incoming.toJsonString()
        }
        if let existingUuid, let existing = allRoutines.first(where: { $0.syncUuid == existingUuid }) {
            if let json = storedSchedule(previous: existing.setTimesSchedule) { existing.setTimesJson = json }
            let timingChanged = existing.ruleType != ruleType ||
                existing.intervalMinutes != intervalMinutes ||
                existing.loopWindowStartMinutes != loopWindowStartMinutes ||
                existing.loopWindowEndMinutes != loopWindowEndMinutes ||
                existing.dependsOnSyncUuid != dependsOnSyncUuid ||
                existing.dependencyDelayMinutes != dependencyDelayMinutes ||
                existing.isActive != isActive
            // Note schedule changes on this device for the suggestion cooldown (not name, icon, tags…).
            if existing.ruleType != ruleType || existing.intervalMinutes != intervalMinutes ||
                existing.loopWindowStartMinutes != loopWindowStartMinutes ||
                existing.loopWindowEndMinutes != loopWindowEndMinutes ||
                existing.dependsOnSyncUuid != dependsOnSyncUuid ||
                existing.dependencyDelayMinutes != dependencyDelayMinutes {
                settings.noteScheduleEdited(existing.syncUuid)
            }

            existing.name = trimmed
            existing.notes = notes
            existing.iconKey = iconKey
            existing.colorArgb = colorArgb
            existing.ruleType = ruleType
            existing.intervalMinutes = max(1, intervalMinutes)
            existing.loopWindowStartMinutes = loopWindowStartMinutes
            existing.loopWindowEndMinutes = loopWindowEndMinutes
            existing.dependsOnSyncUuid = dependsOnSyncUuid
            existing.dependencyDelayMinutes = max(0, dependencyDelayMinutes)
            existing.reminderEnabled = reminderEnabled
            existing.alertQuality = alertQuality
            existing.reminderOffsetMinutes = max(0, reminderOffsetMinutes)
            existing.customReminderText = customReminderText
            existing.isActive = isActive
            existing.tagSyncUuids = tagSyncUuids
            if timingChanged {
                existing.snoozedUntilMillis = nil
                existing.nextDueAtMillis = existing.lastLoggedAtMillis.map {
                    RoutineScheduleEngine.computeNextDueAfterLog(routine: existing, loggedAtMillis: $0)
                } ?? RoutineScheduleEngine.computeInitialNextDue(routine: existing, nowMillis: now)
            }
            existing.updatedAtMillis = now
        } else {
            let created = RoutineModel(
                profileSyncUuid: activeProfileSyncUuid,
                name: trimmed,
                notes: notes,
                iconKey: iconKey,
                colorArgb: colorArgb,
                ruleType: ruleType,
                intervalMinutes: max(1, intervalMinutes),
                loopWindowStartMinutes: loopWindowStartMinutes,
                loopWindowEndMinutes: loopWindowEndMinutes,
                dependsOnSyncUuid: dependsOnSyncUuid,
                dependencyDelayMinutes: max(0, dependencyDelayMinutes),
                reminderEnabled: reminderEnabled,
                alertQuality: alertQuality,
                reminderOffsetMinutes: max(0, reminderOffsetMinutes),
                customReminderText: customReminderText,
                isActive: isActive,
                tagSyncUuids: tagSyncUuids,
                createdAtMillis: now,
                updatedAtMillis: now,
                setTimesJson: storedSchedule(previous: nil)
            )
            created.nextDueAtMillis = RoutineScheduleEngine.computeInitialNextDue(routine: created, nowMillis: now)
            settings.noteScheduleEdited(created.syncUuid)
            modelContext.insert(created)
        }
        persistAndNotify()
    }

    func deleteRoutine(_ routineSyncUuid: String) {
        guard let target = allRoutines.first(where: { $0.syncUuid == routineSyncUuid }) else { return }
        let now = TimeFormatters.nowMillis
        notificationManager.cancelReminder(routineSyncUuid: routineSyncUuid)
        for child in allRoutines where child.dependsOnSyncUuid == routineSyncUuid {
            child.dependsOnSyncUuid = nil
            child.updatedAtMillis = now
        }
        recordTombstone(uuid: target.syncUuid, type: .routine, deletedAtMillis: now)
        modelContext.delete(target)
        persistAndNotify()
    }

    func toggleRoutineActive(_ routineSyncUuid: String) {
        guard let routine = allRoutines.first(where: { $0.syncUuid == routineSyncUuid }) else { return }
        let now = TimeFormatters.nowMillis
        routine.isActive.toggle()
        if !routine.isActive {
            routine.snoozedUntilMillis = nil
            notificationManager.cancelReminder(routineSyncUuid: routineSyncUuid)
        } else if routine.nextDueAtMillis == nil {
            routine.nextDueAtMillis = RoutineScheduleEngine.computeInitialNextDue(routine: routine, nowMillis: now)
        }
        routine.updatedAtMillis = now
        persistAndNotify()
    }

    func snoozeRoutine(_ routineSyncUuid: String, minutes: Int? = nil) {
        guard let routine = allRoutines.first(where: { $0.syncUuid == routineSyncUuid }) else { return }
        let now = TimeFormatters.nowMillis
        let mins = minutes ?? settings.defaultSnoozeMinutes
        let base = max(now, routine.effectiveDueMillis ?? now)
        routine.snoozedUntilMillis = base + Int64(max(1, mins)) * 60_000
        routine.updatedAtMillis = now
        persistAndNotify()
    }

    func logRoutine(
        routineSyncUuid: String,
        note: String = "",
        loggedAtMillis: Int64 = TimeFormatters.nowMillis
    ) -> [String] {
        guard let routine = allRoutines.first(where: { $0.syncUuid == routineSyncUuid }) else { return [] }
        let now = TimeFormatters.nowMillis

        let previousForRoutine = allLogs
            .filter { $0.routineSyncUuid == routineSyncUuid && $0.loggedAtMillis <= loggedAtMillis }
            .max(by: { $0.loggedAtMillis < $1.loggedAtMillis })
        let elapsed = previousForRoutine.map { max(0, loggedAtMillis - $0.loggedAtMillis) }

        let dependents = allRoutines.filter { $0.isActive && $0.dependsOnSyncUuid == routineSyncUuid }
        var triggeredNames: [String] = []
        for dep in dependents {
            if let depDue = RoutineScheduleEngine.computeDependencyTriggeredDue(dependentRoutine: dep, parentLoggedAtMillis: loggedAtMillis) {
                dep.nextDueAtMillis = depDue
                dep.snoozedUntilMillis = nil
                dep.updatedAtMillis = now
                triggeredNames.append(dep.name)
            }
        }

        let author = authorProvider()
        let log = EventLogModel(
            profileSyncUuid: routine.profileSyncUuid,
            routineSyncUuid: routine.syncUuid,
            routineNameSnapshot: routine.name,
            routineIconSnapshot: routine.iconKey,
            routineColorArgb: routine.colorArgb,
            loggedAtMillis: loggedAtMillis,
            elapsedSincePreviousMillis: elapsed,
            triggeredByRoutineName: nil,
            triggeredDownstreamNames: triggeredNames.joined(separator: ", "),
            tagSyncUuidsCsv: routine.tagSyncUuids.joined(separator: ","),
            note: note.trimmingCharacters(in: .whitespacesAndNewlines),
            loggedByUid: author?.uid,
            loggedByName: author?.displayName,
            updatedAtMillis: now
        )
        modelContext.insert(log)

        let latestTimestamp = max(routine.lastLoggedAtMillis ?? 0, loggedAtMillis)
        routine.lastLoggedAtMillis = latestTimestamp
        routine.snoozedUntilMillis = nil
        routine.nextDueAtMillis = RoutineScheduleEngine.computeNextDueAfterLog(
            routine: routine,
            loggedAtMillis: latestTimestamp
        )
        routine.updatedAtMillis = now

        persistAndNotify()
        return triggeredNames
    }

    func updateLogEntry(logSyncUuid: String, newLoggedAtMillis: Int64, newNote: String) {
        guard let target = allLogs.first(where: { $0.syncUuid == logSyncUuid }) else { return }
        let now = TimeFormatters.nowMillis
        target.loggedAtMillis = newLoggedAtMillis
        target.note = newNote.trimmingCharacters(in: .whitespacesAndNewlines)
        target.updatedAtMillis = now

        if let routineUuid = target.routineSyncUuid,
           let routine = allRoutines.first(where: { $0.syncUuid == routineUuid }) {
            let asc = allLogs
                .filter { $0.routineSyncUuid == routineUuid }
                .sorted { $0.loggedAtMillis < $1.loggedAtMillis }
            var prevTime: Int64? = nil
            for item in asc {
                item.elapsedSincePreviousMillis = prevTime.map { max(0, item.loggedAtMillis - $0) }
                if item.syncUuid == target.syncUuid { item.updatedAtMillis = now }
                prevTime = item.loggedAtMillis
            }
            if let latest = asc.last {
                routine.lastLoggedAtMillis = latest.loggedAtMillis
                routine.nextDueAtMillis = RoutineScheduleEngine.computeNextDueAfterLog(
                    routine: routine,
                    loggedAtMillis: latest.loggedAtMillis
                )
                routine.updatedAtMillis = now
            }
        }
        persistAndNotify()
    }

    func deleteLogEntry(_ logSyncUuid: String) {
        guard let target = allLogs.first(where: { $0.syncUuid == logSyncUuid }) else { return }
        let routineUuid = target.routineSyncUuid
        let now = TimeFormatters.nowMillis
        recordTombstone(uuid: target.syncUuid, type: .eventLog, deletedAtMillis: now)
        modelContext.delete(target)

        if let routineUuid, let routine = allRoutines.first(where: { $0.syncUuid == routineUuid }) {
            let remaining = allLogs
                .filter { $0.routineSyncUuid == routineUuid && $0.syncUuid != logSyncUuid }
                .sorted { $0.loggedAtMillis < $1.loggedAtMillis }
            var prev: Int64? = nil
            for item in remaining {
                item.elapsedSincePreviousMillis = prev.map { max(0, item.loggedAtMillis - $0) }
                prev = item.loggedAtMillis
            }
            routine.lastLoggedAtMillis = remaining.last?.loggedAtMillis
            routine.nextDueAtMillis = remaining.last.flatMap {
                RoutineScheduleEngine.computeNextDueAfterLog(routine: routine, loggedAtMillis: $0.loggedAtMillis)
            }
            routine.updatedAtMillis = now
        }
        persistAndNotify()
    }

    func applyStarterPack(_ pack: FocusPack, skipSampleData: Bool = false) {
        let now = TimeFormatters.nowMillis
        if profiles.isEmpty {
            let profile = ProfileModel(
                name: pack.title,
                iconKey: pack.iconKey,
                colorArgb: CadenceTagPalette.colorArgb(at: pack.paletteIndex),
                packKey: pack.rawValue,
                createdAtMillis: now,
                updatedAtMillis: now
            )
            modelContext.insert(profile)
            settings.activeProfileSyncUuid = profile.syncUuid

            if !skipSampleData {
                seedPackItems(pack: pack, profileSyncUuid: profile.syncUuid, now: now)
            }
        } else if !skipSampleData, let existing = activeProfile {
            seedPackItems(pack: pack, profileSyncUuid: existing.syncUuid, now: now)
        }
        settings.hasCompletedOnboarding = true
        persistAndNotify()
    }

    private func seedPackItems(pack: FocusPack, profileSyncUuid: String, now: Int64) {
        let primaryColor = CadenceTagPalette.colorArgb(at: pack.paletteIndex)
        let secondaryColor = CadenceTagPalette.colorArgb(at: pack.paletteIndex + 1)
        let tertiaryColor = CadenceTagPalette.colorArgb(at: pack.paletteIndex + 2)

        let primaryTag = TagModel(profileSyncUuid: profileSyncUuid, name: "Priority", colorArgb: primaryColor, iconKey: "star", updatedAtMillis: now)
        let secondaryTag = TagModel(profileSyncUuid: profileSyncUuid, name: "Follow-up", colorArgb: secondaryColor, iconKey: "label", updatedAtMillis: now)
        modelContext.insert(primaryTag)
        modelContext.insert(secondaryTag)

        switch pack {
        case .babyParenting:
            let diaper = RoutineModel(
                profileSyncUuid: profileSyncUuid,
                name: "Diaper Change",
                notes: "Check barrier cream & wet count",
                iconKey: "baby_changing_station",
                colorArgb: primaryColor,
                ruleType: .afterCompletion,
                intervalMinutes: 150,
                nextDueAtMillis: now + 95 * 60_000,
                lastLoggedAtMillis: now - 55 * 60_000,
                tagSyncUuids: [primaryTag.syncUuid],
                createdAtMillis: now,
                updatedAtMillis: now
            )
            let wipe = RoutineModel(
                profileSyncUuid: profileSyncUuid,
                name: "Gentle Wipe & Wash",
                notes: "Auto-triggered after diaper change",
                iconKey: "water_drop",
                colorArgb: secondaryColor,
                ruleType: .afterDependency,
                intervalMinutes: 30,
                dependsOnSyncUuid: diaper.syncUuid,
                dependencyDelayMinutes: 5,
                nextDueAtMillis: now + 15 * 60_000,
                tagSyncUuids: [secondaryTag.syncUuid],
                createdAtMillis: now,
                updatedAtMillis: now
            )
            let feeding = RoutineModel(
                profileSyncUuid: profileSyncUuid,
                name: "Feeding",
                notes: "Bottle or nursing session",
                iconKey: "local_cafe",
                colorArgb: tertiaryColor,
                ruleType: .afterCompletion,
                intervalMinutes: 180,
                alertQuality: .alarm,
                nextDueAtMillis: now + 45 * 60_000,
                lastLoggedAtMillis: now - 135 * 60_000,
                tagSyncUuids: [primaryTag.syncUuid],
                createdAtMillis: now,
                updatedAtMillis: now
            )
            [diaper, wipe, feeding].forEach { modelContext.insert($0) }

        case .workFocus:
            let sprint = RoutineModel(
                profileSyncUuid: profileSyncUuid,
                name: "Deep Work Sprint",
                notes: "90m uninterrupted focus block",
                iconKey: "laptop_mac",
                colorArgb: primaryColor,
                ruleType: .afterCompletion,
                intervalMinutes: 90,
                nextDueAtMillis: now + 50 * 60_000,
                lastLoggedAtMillis: now - 40 * 60_000,
                tagSyncUuids: [primaryTag.syncUuid],
                createdAtMillis: now,
                updatedAtMillis: now
            )
            let stretch = RoutineModel(
                profileSyncUuid: profileSyncUuid,
                name: "Stretch & Walk",
                iconKey: "directions_walk",
                colorArgb: secondaryColor,
                ruleType: .afterDependency,
                intervalMinutes: 30,
                dependsOnSyncUuid: sprint.syncUuid,
                dependencyDelayMinutes: 5,
                tagSyncUuids: [secondaryTag.syncUuid],
                createdAtMillis: now,
                updatedAtMillis: now
            )
            let eyes = RoutineModel(
                profileSyncUuid: profileSyncUuid,
                name: "Hydration & Eye Rest",
                iconKey: "water_drop",
                colorArgb: tertiaryColor,
                ruleType: .dailyLoop,
                intervalMinutes: 60,
                loopWindowStartMinutes: 9 * 60,
                loopWindowEndMinutes: 18 * 60,
                nextDueAtMillis: now + 20 * 60_000,
                createdAtMillis: now,
                updatedAtMillis: now
            )
            [sprint, stretch, eyes].forEach { modelContext.insert($0) }

        case .fitnessHealth:
            let workout = RoutineModel(
                profileSyncUuid: profileSyncUuid,
                name: "Training Session",
                iconKey: "fitness_center",
                colorArgb: primaryColor,
                ruleType: .manualOnly,
                intervalMinutes: 1440,
                tagSyncUuids: [primaryTag.syncUuid],
                createdAtMillis: now,
                updatedAtMillis: now
            )
            let refuel = RoutineModel(
                profileSyncUuid: profileSyncUuid,
                name: "Protein Refuel",
                iconKey: "restaurant",
                colorArgb: secondaryColor,
                ruleType: .afterDependency,
                intervalMinutes: 60,
                dependsOnSyncUuid: workout.syncUuid,
                dependencyDelayMinutes: 15,
                tagSyncUuids: [secondaryTag.syncUuid],
                createdAtMillis: now,
                updatedAtMillis: now
            )
            [workout, refuel].forEach { modelContext.insert($0) }

        case .homePets:
            let walk = RoutineModel(
                profileSyncUuid: profileSyncUuid,
                name: "Pet Walk",
                iconKey: "pets",
                colorArgb: primaryColor,
                ruleType: .afterCompletion,
                intervalMinutes: 240,
                nextDueAtMillis: now + 110 * 60_000,
                tagSyncUuids: [primaryTag.syncUuid],
                createdAtMillis: now,
                updatedAtMillis: now
            )
            let water = RoutineModel(
                profileSyncUuid: profileSyncUuid,
                name: "Fresh Water Bowl",
                iconKey: "water_drop",
                colorArgb: secondaryColor,
                ruleType: .afterDependency,
                intervalMinutes: 60,
                dependsOnSyncUuid: walk.syncUuid,
                dependencyDelayMinutes: 5,
                tagSyncUuids: [secondaryTag.syncUuid],
                createdAtMillis: now,
                updatedAtMillis: now
            )
            [walk, water].forEach { modelContext.insert($0) }

        case .medsWellness:
            let dose = RoutineModel(
                profileSyncUuid: profileSyncUuid,
                name: "Morning Dose",
                iconKey: "medication",
                colorArgb: primaryColor,
                ruleType: .dailyLoop,
                intervalMinutes: 720,
                loopWindowStartMinutes: 8 * 60,
                loopWindowEndMinutes: 20 * 60,
                alertQuality: .alarm,
                nextDueAtMillis: now + 60 * 60_000,
                tagSyncUuids: [primaryTag.syncUuid],
                createdAtMillis: now,
                updatedAtMillis: now
            )
            let checkIn = RoutineModel(
                profileSyncUuid: profileSyncUuid,
                name: "Symptom Check-in",
                iconKey: "monitor_heart",
                colorArgb: secondaryColor,
                ruleType: .afterDependency,
                intervalMinutes: 60,
                dependsOnSyncUuid: dose.syncUuid,
                dependencyDelayMinutes: 60,
                tagSyncUuids: [secondaryTag.syncUuid],
                createdAtMillis: now,
                updatedAtMillis: now
            )
            [dose, checkIn].forEach { modelContext.insert($0) }
        }
    }

    private func recordTombstone(uuid: String, type: SyncEntityType, deletedAtMillis: Int64) {
        let tomb = SyncTombstoneModel(syncUuid: uuid, entityType: type, deletedAtMillis: deletedAtMillis)
        modelContext.insert(tomb)
    }

    private func persistAndNotify() {
        try? modelContext.save()
        refreshFromSwiftData()
        if refreshSetTimesDue() { try? modelContext.save() }
        notificationManager.rescheduleAll(routines: allRoutines, settings: settings)
        onDataChanged()
    }

    /// Log times for a routine.
    func logMillis(for routineSyncUuid: String) -> [Int64] {
        allLogs.filter { $0.routineSyncUuid == routineSyncUuid }.map(\.loggedAtMillis)
    }

    /// Slots, missed tally and the current slot for an At Set Times routine.
    func setTimesStatus(for routine: RoutineModel) -> SetTimesStatus? {
        routine.evaluateSetTimes(logMillis: logMillis(for: routine.syncUuid), nowMillis: nowMillis)
    }

    /// Brings At Set Times routines' nextDueAtMillis up to date with their logs: the current
    /// slot's time, or nil once a one-off schedule has finished. Missed slots move the routine
    /// on without any change, so this also runs on the ticker. Returns true if anything changed.
    @discardableResult
    func refreshSetTimesDue(nowMillis: Int64 = TimeFormatters.nowMillis) -> Bool {
        var changed = false
        for routine in allRoutines where routine.ruleType == .setTimes {
            let due = routine.isActive
                ? routine.evaluateSetTimes(logMillis: logMillis(for: routine.syncUuid), nowMillis: nowMillis)?.current?.atMillis
                : nil
            if due != routine.nextDueAtMillis {
                routine.nextDueAtMillis = due
                // A snooze ends once the slot it was for is over.
                routine.snoozedUntilMillis = nil
                changed = true
            }
        }
        return changed
    }

    /// Applies a schedule suggestion. No edit cooldown: the applied value now matches the
    /// logs, so it won't be suggested again, and the routine's other suggestions stay.
    func applySuggestion(_ suggestion: TimeSuggestion, to routineSyncUuid: String) {
        guard let routine = allRoutines.first(where: { $0.syncUuid == routineSyncUuid }) else { return }
        let now = TimeFormatters.nowMillis
        switch suggestion.kind {
        case .setTime:
            guard let schedule = routine.setTimesSchedule else { return }
            // Restart the missed tally, not the 14-day suggestion wait, so the routine's other
            // suggestions stay (docs/insights.md).
            var next = ScheduleSuggestions.apply(schedule, suggestion)
            next.tallyResetAtMillis = now
            routine.setTimesJson = next.toJsonString()
        case .interval, .loopStart, .delay:
            let oldDelay = routine.dependencyDelayMinutes
            switch suggestion.kind {
            case .interval: routine.intervalMinutes = suggestion.toMinutes
            case .loopStart: routine.loopWindowStartMinutes = suggestion.toMinutes
            default: routine.dependencyDelayMinutes = suggestion.toMinutes
            }
            // Move the current due time with the change.
            if routine.isActive && routine.snoozedUntilMillis == nil {
                if suggestion.kind == .delay {
                    routine.nextDueAtMillis = routine.nextDueAtMillis.map { $0 + Int64(routine.dependencyDelayMinutes - oldDelay) * 60_000 }
                } else if let last = routine.lastLoggedAtMillis {
                    routine.nextDueAtMillis = RoutineScheduleEngine.computeNextDueAfterLog(routine: routine, loggedAtMillis: last)
                }
            }
        }
        routine.updatedAtMillis = now
        persistAndNotify()
    }

    /// The Suggested Timing row: suggestions for the profile's owner (docs/insights.md), or why
    /// there are none right now.
    func timingStatus(for routine: RoutineModel) -> TimingStatus {
        let profile = profiles.first { $0.syncUuid == routine.profileSyncUuid }
        let shared = (profile?.memberUidsList.count ?? 0) > 1
        let isOwner = !shared || (profile?.ownerUid != nil && profile?.ownerUid == authorProvider()?.uid)
        return ScheduleSuggestions.timingStatus(
            for: routine,
            logMillis: logMillis(for: routine.syncUuid),
            nowMillis: nowMillis / 60_000 * 60_000,
            isOwner: isOwner,
            parentLogMillis: routine.dependsOnSyncUuid.map { logMillis(for: $0) } ?? [],
            dismissed: settings.dismissedSuggestions,
            scheduleEditedAtMillis: settings.scheduleEditedAt[routine.syncUuid]
        )
    }

    /// Suggestions for a routine, for the profile's owner only (docs/insights.md).
    func suggestions(for routine: RoutineModel) -> [TimeSuggestion] {
        if case let .suggestions(list) = timingStatus(for: routine) { return list }
        return []
    }

    /// "Reset tally": stop counting missed slots before now.
    func resetSetTimesTally(_ routineSyncUuid: String) {
        guard let routine = allRoutines.first(where: { $0.syncUuid == routineSyncUuid }),
              var schedule = routine.setTimesSchedule else { return }
        let now = TimeFormatters.nowMillis
        schedule.tallyResetAtMillis = now
        routine.setTimesJson = schedule.toJsonString()
        routine.updatedAtMillis = now
        persistAndNotify()
    }
}
