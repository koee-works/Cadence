import Foundation

enum SyncProvider: String, Codable, CaseIterable, Identifiable {
    case local = "LOCAL"
    case googleCloud = "GOOGLE_CLOUD"
    case webDav = "WEBDAV"
    case calDav = "CALDAV"

    var id: String { rawValue }

    var label: String {
        switch self {
        case .local: return "Local Only"
        case .googleCloud: return "Google Cloud"
        case .webDav: return "WebDAV / Nextcloud"
        case .calDav: return "CalDAV Server"
        }
    }

    var subtitle: String {
        switch self {
        case .local: return "Default — all routines & history stay on this iPhone"
        case .googleCloud: return "Sync private & shared profiles across Android & iPhone"
        case .webDav: return "Sync JSON snapshots to your WebDAV or Nextcloud server"
        case .calDav: return "Sync due routines as iCalendar tasks (VTODO)"
        }
    }

    var sfSymbol: String {
        switch self {
        case .local: return "iphone"
        case .googleCloud: return "icloud.and.arrow.up"
        case .webDav: return "externaldrive.connected.to.line.below"
        case .calDav: return "calendar.badge.clock"
        }
    }
}

enum RestoreMode: String, CaseIterable, Identifiable {
    case mergeLatestWins = "MERGE_LATEST_WINS"
    case replaceAll = "REPLACE_ALL"

    var id: String { rawValue }

    var title: String {
        switch self {
        case .mergeLatestWins: return "Merge (Latest Edit Wins)"
        case .replaceAll: return "Replace All Local Data"
        }
    }

    var subtitle: String {
        switch self {
        case .mergeLatestWins: return "Combines backup with this iPhone; newer edits win cleanly"
        case .replaceAll: return "Wipes local routines & logs first, then restores backup verbatim"
        }
    }
}

struct DavConnectionConfig: Sendable {
    var serverUrl: String = ""
    var username: String = ""
    var password: String = ""
    var webDavRemotePath: String = "/cadence/cadence-sync.json"
    var calDavCollectionUrl: String = ""
    var allowInsecureHttp: Bool = false
}

struct SyncProfileRecord: Codable, Equatable, Sendable {
    var syncUuid: String
    var name: String
    var iconKey: String
    var colorArgb: Int64
    var packKey: String? = nil
    var createdAtMillis: Int64
    var updatedAtMillis: Int64
    var isShared: Bool = false
    var ownerUid: String? = nil
    var inviteCode: String? = nil
    /// When the current invite code stops working (owner-facing; enforced by the rules).
    var inviteExpiresAtMillis: Int64? = nil
    var memberUids: [String] = []
    var memberNames: [String: String] = [:]

    enum CodingKeys: String, CodingKey {
        case syncUuid, name, iconKey, colorArgb, packKey, createdAtMillis, updatedAtMillis
        case isShared, ownerUid, inviteCode, inviteExpiresAtMillis, memberUids, memberNames
    }

    init(
        syncUuid: String,
        name: String,
        iconKey: String,
        colorArgb: Int64,
        packKey: String? = nil,
        createdAtMillis: Int64,
        updatedAtMillis: Int64,
        isShared: Bool = false,
        ownerUid: String? = nil,
        inviteCode: String? = nil,
        inviteExpiresAtMillis: Int64? = nil,
        memberUids: [String] = [],
        memberNames: [String: String] = [:]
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
        self.memberUids = memberUids
        self.memberNames = memberNames
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        syncUuid = try c.decode(String.self, forKey: .syncUuid)
        name = try c.decode(String.self, forKey: .name)
        iconKey = try c.decodeIfPresent(String.self, forKey: .iconKey) ?? "schedule"
        colorArgb = try c.decodeIfPresent(Int64.self, forKey: .colorArgb) ?? CadenceTagPalette.colorArgb(at: 0)
        packKey = try c.decodeIfPresent(String.self, forKey: .packKey)
        createdAtMillis = try c.decodeIfPresent(Int64.self, forKey: .createdAtMillis) ?? 0
        updatedAtMillis = try c.decodeIfPresent(Int64.self, forKey: .updatedAtMillis) ?? 0
        isShared = try c.decodeIfPresent(Bool.self, forKey: .isShared) ?? false
        ownerUid = try c.decodeIfPresent(String.self, forKey: .ownerUid)
        inviteCode = try c.decodeIfPresent(String.self, forKey: .inviteCode)
        inviteExpiresAtMillis = try c.decodeIfPresent(Int64.self, forKey: .inviteExpiresAtMillis)
        memberUids = try c.decodeIfPresent([String].self, forKey: .memberUids) ?? []
        memberNames = try c.decodeIfPresent([String: String].self, forKey: .memberNames) ?? [:]
    }
}

struct SyncTagRecord: Codable, Equatable, Sendable {
    var syncUuid: String
    var profileSyncUuid: String
    var name: String
    var colorArgb: Int64
    var iconKey: String
    var updatedAtMillis: Int64
}

struct SyncRoutineRecord: Codable, Equatable, Sendable {
    var syncUuid: String
    var profileSyncUuid: String
    var name: String
    var notes: String = ""
    var iconKey: String = "schedule"
    var colorArgb: Int64 = CadenceTagPalette.colorArgb(at: 0)
    var ruleType: String = ScheduleRuleType.afterCompletion.rawValue
    var intervalMinutes: Int = 180
    var loopWindowStartMinutes: Int = 7 * 60
    var loopWindowEndMinutes: Int = 21 * 60
    var dependsOnSyncUuid: String? = nil
    var dependencyDelayMinutes: Int = 0
    var reminderEnabled: Bool = true
    var alertQuality: String = AlertQuality.standardNotification.rawValue
    var reminderOffsetMinutes: Int = 0
    var customReminderText: String = ""
    var isActive: Bool = true
    var nextDueAtMillis: Int64? = nil
    var lastLoggedAtMillis: Int64? = nil
    var snoozedUntilMillis: Int64? = nil
    var tagSyncUuids: [String] = []
    var createdAtMillis: Int64 = 0
    var updatedAtMillis: Int64 = 0
    /// The schedule for SET_TIMES routines.
    var setTimes: SetTimesSchedule? = nil
}

struct SyncEventLogRecord: Codable, Equatable, Sendable {
    var syncUuid: String
    var profileSyncUuid: String
    var routineSyncUuid: String? = nil
    var routineNameSnapshot: String = "Routine"
    var routineIconSnapshot: String = "schedule"
    var routineColorArgb: Int64 = CadenceTagPalette.colorArgb(at: 0)
    var loggedAtMillis: Int64 = 0
    var elapsedSincePreviousMillis: Int64? = nil
    var triggeredByRoutineName: String? = nil
    var triggeredDownstreamNames: String = ""
    var tagSyncUuidsCsv: String = ""
    var note: String = ""
    var loggedByUid: String? = nil
    var loggedByName: String? = nil
    var updatedAtMillis: Int64 = 0
}

struct SyncTombstoneRecord: Codable, Equatable, Sendable {
    var syncUuid: String
    var entityType: String
    var deletedAtMillis: Int64
}

struct CadenceSyncSnapshot: Codable, Sendable {
    // 2: routines can use SET_TIMES and carry `setTimes`. Exports say 2 only when a routine
    // uses it; older apps skip those files instead of dropping the schedule.
    static let currentSchemaVersion = 2

    /// The schema a snapshot needs: 2 once a routine uses At Set Times, else 1.
    static func schema(for routines: [SyncRoutineRecord]) -> Int {
        routines.contains { $0.ruleType == ScheduleRuleType.setTimes.rawValue } ? currentSchemaVersion : 1
    }

    var schemaVersion: Int = currentSchemaVersion
    var exportedAtMillis: Int64 = TimeFormatters.nowMillis
    var deviceId: String = ""
    var settings: PortableSettingsPayload? = nil
    var profiles: [SyncProfileRecord] = []
    var tags: [SyncTagRecord] = []
    var routines: [SyncRoutineRecord] = []
    var eventLogs: [SyncEventLogRecord] = []
    var tombstones: [SyncTombstoneRecord] = []
}

struct BackupPreview: Identifiable {
    let id = UUID()
    let displayName: String
    let schemaVersion: Int
    let exportedAtMillis: Int64
    let profileCount: Int
    let routineCount: Int
    let tagCount: Int
    let logCount: Int
    let snapshot: CadenceSyncSnapshot
}

struct MergeStats: Equatable {
    var insertedCount: Int = 0
    var updatedCount: Int = 0
    var deletedCount: Int = 0

    var totalChanges: Int { insertedCount + updatedCount + deletedCount }
}

enum SyncOperationState: Equatable {
    case idle
    case syncing
    case success(message: String, timestampMillis: Int64)
    case error(message: String)
}

enum DavTestState: Equatable {
    case idle
    case testing
    case success(message: String)
    case failure(message: String)
}

struct AuthorIdentity: Equatable, Sendable {
    let uid: String
    let displayName: String
}
