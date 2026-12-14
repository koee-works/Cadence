import Foundation
import SwiftData

enum ScheduleRuleType: String, Codable, CaseIterable, Identifiable {
    case afterCompletion = "AFTER_COMPLETION"
    case dailyLoop = "DAILY_LOOP"
    case afterDependency = "AFTER_DEPENDENCY"
    case manualOnly = "MANUAL_ONLY"
    case setTimes = "SET_TIMES"

    var id: String { rawValue }

    var title: String {
        switch self {
        case .afterCompletion: return "From Logged Event"
        case .dailyLoop: return "Loop in Day"
        case .afterDependency: return "Dependent Chain"
        case .manualOnly: return "On-Demand"
        case .setTimes: return "At Set Times"
        }
    }

    var subtitle: String {
        switch self {
        case .afterCompletion: return "Flexible timer starts from whenever you log now (e.g., +3h)"
        case .dailyLoop: return "Repeats across a daily active window (e.g., 8 AM – 8 PM)"
        case .afterDependency: return "Starts automatically once a prerequisite activity is completed"
        case .manualOnly: return "Log whenever needed without automatic countdowns"
        case .setTimes: return "Due at chosen times on chosen days (e.g., 8 AM and 8 PM on weekdays)"
        }
    }
}

enum AlertQuality: String, Codable, CaseIterable, Identifiable {
    case silentNotification = "SILENT_NOTIFICATION"
    case standardNotification = "STANDARD_NOTIFICATION"
    case alarm = "ALARM"

    var id: String { rawValue }

    var label: String {
        switch self {
        case .silentNotification: return "Silent"
        case .standardNotification: return "Standard"
        case .alarm: return "Alarm"
        }
    }

    var detail: String {
        switch self {
        case .silentNotification: return "Quiet banner with no sound"
        case .standardNotification: return "Notification banner with chime"
        case .alarm: return "Time-Sensitive alert that breaks through Focus"
        }
    }
}

enum SyncEntityType: String, Codable {
    case profile = "PROFILE"
    case routine = "ROUTINE"
    case tag = "TAG"
    case eventLog = "EVENT_LOG"
}

enum ThemePreference: String, Codable, CaseIterable, Identifiable {
    case system = "SYSTEM"
    case light = "LIGHT"
    case dark = "DARK"

    var id: String { rawValue }

    var label: String {
        switch self {
        case .system: return "System"
        case .light: return "Light"
        case .dark: return "Dark"
        }
    }
}

enum RoutineUrgency: Int, Comparable {
    case overdue = 0
    case dueSoon = 1
    case onTrack = 2
    case waitingDependency = 3
    case onDemand = 4
    case paused = 5

    static func < (lhs: RoutineUrgency, rhs: RoutineUrgency) -> Bool {
        lhs.rawValue < rhs.rawValue
    }

    var label: String {
        switch self {
        case .overdue: return "Overdue"
        case .dueSoon: return "Due Soon"
        case .onTrack: return "On Track"
        case .waitingDependency: return "Waiting Chain"
        case .onDemand: return "On-Demand"
        case .paused: return "Paused"
        }
    }
}

enum FocusPack: String, CaseIterable, Identifiable {
    case babyParenting = "BABY_PARENTING"
    case workFocus = "WORK_FOCUS"
    case fitnessHealth = "FITNESS_HEALTH"
    case homePets = "HOME_PETS"
    case medsWellness = "MEDS_WELLNESS"

    var id: String { rawValue }

    var title: String {
        switch self {
        case .babyParenting: return "Baby & Parenting"
        case .workFocus: return "Work & Deep Focus"
        case .fitnessHealth: return "Fitness & Recovery"
        case .homePets: return "Home & Pet Care"
        case .medsWellness: return "Meds & Wellness"
        }
    }

    var subtitle: String {
        switch self {
        case .babyParenting: return "Care loops, 3h feeding timers, and diaper-to-wipe chains"
        case .workFocus: return "Flexible sprint intervals, eye-rest loops, and break chains"
        case .fitnessHealth: return "Training logs with post-workout refuel & mobility chains"
        case .homePets: return "Potty break timers, pet meal triggers, and daily tidy loops"
        case .medsWellness: return "Morning/evening dose loops with follow-up check-in timers"
        }
    }

    var iconKey: String {
        switch self {
        case .babyParenting: return "child_care"
        case .workFocus: return "self_improvement"
        case .fitnessHealth: return "directions_walk"
        case .homePets: return "favorite"
        case .medsWellness: return "medication"
        }
    }

    var paletteIndex: Int {
        switch self {
        case .babyParenting: return 0
        case .workFocus: return 4
        case .fitnessHealth: return 1
        case .homePets: return 6
        case .medsWellness: return 2
        }
    }

    var previewItems: [String] {
        switch self {
        case .babyParenting:
            return ["Diaper Change (2.5h)", "Gentle Wipe (after Diaper)", "Feeding (3h)", "Tummy Time"]
        case .workFocus:
            return ["Deep Work Sprint (90m)", "Stretch & Walk (after Sprint)", "Hydration & Eyes (60m)"]
        case .fitnessHealth:
            return ["Workout Session", "Protein Refuel (+15m after)", "Mobility Stretch (+30m after)"]
        case .homePets:
            return ["Pet Walk (4h)", "Fresh Water & Meal (after Walk)", "Kitchen Reset (Daily)"]
        case .medsWellness:
            return ["Morning Dose (Daily)", "Check-in (+60m after Dose)", "Mindful Pause (3h)"]
        }
    }
}

enum SharedProfileCodec {
    static func encodeMemberUids(_ uids: [String]) -> String {
        Array(NSOrderedSet(array: uids.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }))
            .compactMap { $0 as? String }
            .joined(separator: ",")
    }

    static func decodeMemberUids(_ csv: String) -> [String] {
        var seen = Set<String>()
        return csv.split(separator: ",")
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty && seen.insert($0).inserted }
    }

    static func encodeMemberNames(_ map: [String: String]) -> String {
        guard !map.isEmpty else { return "{}" }
        let cleaned = map.reduce(into: [String: String]()) { acc, entry in
            let k = entry.key.trimmingCharacters(in: .whitespacesAndNewlines)
            let v = entry.value.trimmingCharacters(in: .whitespacesAndNewlines)
            if !k.isEmpty && !v.isEmpty {
                acc[k] = String(v.prefix(64))
            }
        }
        guard !cleaned.isEmpty,
              let data = try? JSONSerialization.data(withJSONObject: cleaned, options: []),
              let json = String(data: data, encoding: .utf8) else {
            return "{}"
        }
        return json
    }

    static func decodeMemberNames(_ rawJson: String) -> [String: String] {
        let trimmed = rawJson.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty,
              let data = trimmed.data(using: .utf8),
              let dict = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            return [:]
        }
        var out: [String: String] = [:]
        for (k, v) in dict {
            let key = k.trimmingCharacters(in: .whitespacesAndNewlines)
            let val = (v as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            if !key.isEmpty && !val.isEmpty {
                out[key] = val
            }
        }
        return out
    }
}

@Model
final class ProfileModel {
    @Attribute(.unique) var syncUuid: String
    var name: String
    var iconKey: String
    var colorArgb: Int64
    var packKey: String?
    var createdAtMillis: Int64
    var updatedAtMillis: Int64
    var isShared: Bool
    var ownerUid: String?
    var inviteCode: String?
    /// When `inviteCode` stops working; shown to the owner, enforced by the Firestore rules.
    var inviteExpiresAtMillis: Int64?
    var memberUidsCsv: String
    var memberNamesJson: String

    var memberUidsList: [String] {
        SharedProfileCodec.decodeMemberUids(memberUidsCsv)
    }

    var memberNamesMap: [String: String] {
        SharedProfileCodec.decodeMemberNames(memberNamesJson)
    }

    init(
        syncUuid: String = UUID().uuidString.lowercased(),
        name: String,
        iconKey: String = "schedule",
        colorArgb: Int64 = CadenceTagPalette.colorArgb(at: 0),
        packKey: String? = nil,
        createdAtMillis: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        updatedAtMillis: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        isShared: Bool = false,
        ownerUid: String? = nil,
        inviteCode: String? = nil,
        inviteExpiresAtMillis: Int64? = nil,
        memberUidsCsv: String = "",
        memberNamesJson: String = "{}"
    ) {
        self.syncUuid = syncUuid
        self.name = name
        self.iconKey = iconKey
        self.colorArgb = colorArgb
        self.packKey = packKey
        self.createdAtMillis = createdAtMillis
        self.updatedAtMillis = updatedAtMillis
        self.isShared = isShared
        self.ownerUid = ownerUid
        self.inviteCode = inviteCode
        self.inviteExpiresAtMillis = inviteExpiresAtMillis
        self.memberUidsCsv = memberUidsCsv
        self.memberNamesJson = memberNamesJson
    }
}

@Model
final class TagModel {
    @Attribute(.unique) var syncUuid: String
    var profileSyncUuid: String
    var name: String
    var colorArgb: Int64
    var iconKey: String
    var updatedAtMillis: Int64

    init(
        syncUuid: String = UUID().uuidString.lowercased(),
        profileSyncUuid: String,
        name: String,
        colorArgb: Int64 = CadenceTagPalette.colorArgb(at: 0),
        iconKey: String = "label",
        updatedAtMillis: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) {
        self.syncUuid = syncUuid
        self.profileSyncUuid = profileSyncUuid
        self.name = name
        self.colorArgb = colorArgb
        self.iconKey = iconKey
        self.updatedAtMillis = updatedAtMillis
    }
}

@Model
final class RoutineModel {
    @Attribute(.unique) var syncUuid: String
    var profileSyncUuid: String
    var name: String
    var notes: String
    var iconKey: String
    var colorArgb: Int64
    var ruleTypeRaw: String
    var intervalMinutes: Int
    var loopWindowStartMinutes: Int
    var loopWindowEndMinutes: Int
    var dependsOnSyncUuid: String?
    var dependencyDelayMinutes: Int
    var reminderEnabled: Bool
    var alertQualityRaw: String
    var reminderOffsetMinutes: Int
    var customReminderText: String
    var isActive: Bool
    var nextDueAtMillis: Int64?
    var lastLoggedAtMillis: Int64?
    var snoozedUntilMillis: Int64?
    var tagSyncUuids: [String]
    var createdAtMillis: Int64
    var updatedAtMillis: Int64
    /// At Set Times schedule as JSON (SetTimesSchedule.toJsonString), when ruleType is setTimes.
    var setTimesJson: String? = nil

    var ruleType: ScheduleRuleType {
        get { ScheduleRuleType(rawValue: ruleTypeRaw) ?? .afterCompletion }
        set { ruleTypeRaw = newValue.rawValue }
    }

    var alertQuality: AlertQuality {
        get { AlertQuality(rawValue: alertQualityRaw) ?? .standardNotification }
        set { alertQualityRaw = newValue.rawValue }
    }

    var effectiveDueMillis: Int64? {
        snoozedUntilMillis ?? nextDueAtMillis
    }

    var isActiveTimer: Bool {
        isActive && effectiveDueMillis != nil
    }

    init(
        syncUuid: String = UUID().uuidString.lowercased(),
        profileSyncUuid: String,
        name: String,
        notes: String = "",
        iconKey: String = "schedule",
        colorArgb: Int64 = CadenceTagPalette.colorArgb(at: 0),
        ruleType: ScheduleRuleType = .afterCompletion,
        intervalMinutes: Int = 180,
        loopWindowStartMinutes: Int = 7 * 60,
        loopWindowEndMinutes: Int = 21 * 60,
        dependsOnSyncUuid: String? = nil,
        dependencyDelayMinutes: Int = 0,
        reminderEnabled: Bool = true,
        alertQuality: AlertQuality = .standardNotification,
        reminderOffsetMinutes: Int = 0,
        customReminderText: String = "",
        isActive: Bool = true,
        nextDueAtMillis: Int64? = nil,
        lastLoggedAtMillis: Int64? = nil,
        snoozedUntilMillis: Int64? = nil,
        tagSyncUuids: [String] = [],
        createdAtMillis: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        updatedAtMillis: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        setTimesJson: String? = nil
    ) {
        self.syncUuid = syncUuid
        self.profileSyncUuid = profileSyncUuid
        self.name = name
        self.notes = notes
        self.iconKey = iconKey
        self.colorArgb = colorArgb
        self.setTimesJson = setTimesJson
        self.ruleTypeRaw = ruleType.rawValue
        self.intervalMinutes = intervalMinutes
        self.loopWindowStartMinutes = loopWindowStartMinutes
        self.loopWindowEndMinutes = loopWindowEndMinutes
        self.dependsOnSyncUuid = dependsOnSyncUuid
        self.dependencyDelayMinutes = dependencyDelayMinutes
        self.reminderEnabled = reminderEnabled
        self.alertQualityRaw = alertQuality.rawValue
        self.reminderOffsetMinutes = reminderOffsetMinutes
        self.customReminderText = customReminderText
        self.isActive = isActive
        self.nextDueAtMillis = nextDueAtMillis
        self.lastLoggedAtMillis = lastLoggedAtMillis
        self.snoozedUntilMillis = snoozedUntilMillis
        self.tagSyncUuids = tagSyncUuids
        self.createdAtMillis = createdAtMillis
        self.updatedAtMillis = updatedAtMillis
    }
}

@Model
final class EventLogModel {
    @Attribute(.unique) var syncUuid: String
    var profileSyncUuid: String
    var routineSyncUuid: String?
    var routineNameSnapshot: String
    var routineIconSnapshot: String
    var routineColorArgb: Int64
    var loggedAtMillis: Int64
    var elapsedSincePreviousMillis: Int64?
    var triggeredByRoutineName: String?
    var triggeredDownstreamNames: String
    var tagSyncUuidsCsv: String
    var note: String
    var loggedByUid: String?
    var loggedByName: String?
    var updatedAtMillis: Int64

    init(
        syncUuid: String = UUID().uuidString.lowercased(),
        profileSyncUuid: String,
        routineSyncUuid: String?,
        routineNameSnapshot: String,
        routineIconSnapshot: String,
        routineColorArgb: Int64,
        loggedAtMillis: Int64,
        elapsedSincePreviousMillis: Int64? = nil,
        triggeredByRoutineName: String? = nil,
        triggeredDownstreamNames: String = "",
        tagSyncUuidsCsv: String = "",
        note: String = "",
        loggedByUid: String? = nil,
        loggedByName: String? = nil,
        updatedAtMillis: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) {
        self.syncUuid = syncUuid
        self.profileSyncUuid = profileSyncUuid
        self.routineSyncUuid = routineSyncUuid
        self.routineNameSnapshot = routineNameSnapshot
        self.routineIconSnapshot = routineIconSnapshot
        self.routineColorArgb = routineColorArgb
        self.loggedAtMillis = loggedAtMillis
        self.elapsedSincePreviousMillis = elapsedSincePreviousMillis
        self.triggeredByRoutineName = triggeredByRoutineName
        self.triggeredDownstreamNames = triggeredDownstreamNames
        self.tagSyncUuidsCsv = tagSyncUuidsCsv
        self.note = note
        self.loggedByUid = loggedByUid
        self.loggedByName = loggedByName
        self.updatedAtMillis = updatedAtMillis
    }
}

@Model
final class SyncTombstoneModel {
    @Attribute(.unique) var syncUuid: String
    var entityTypeRaw: String
    var deletedAtMillis: Int64

    var entityType: SyncEntityType {
        get { SyncEntityType(rawValue: entityTypeRaw) ?? .routine }
        set { entityTypeRaw = newValue.rawValue }
    }

    init(
        syncUuid: String,
        entityType: SyncEntityType,
        deletedAtMillis: Int64 = Int64(Date().timeIntervalSince1970 * 1000)
    ) {
        self.syncUuid = syncUuid
        self.entityTypeRaw = entityType.rawValue
        self.deletedAtMillis = deletedAtMillis
    }
}
