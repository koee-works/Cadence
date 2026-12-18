import Foundation
import Observation
import Security

enum KeychainSecretBox {
    private static let service = "com.aistudio.cadence.ios.dav"
    private static let account = "dav_password_v1"

    static func savePassword(_ password: String) {
        guard !password.isEmpty else { return }
        let data = Data(password.utf8)
        let baseQuery: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
        SecItemDelete(baseQuery as CFDictionary)

        var addQuery = baseQuery
        addQuery[kSecValueData as String] = data
        addQuery[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlock
        SecItemAdd(addQuery as CFDictionary, nil)
    }

    static func loadPassword() -> String {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var result: AnyObject?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        guard status == errSecSuccess, let data = result as? Data else {
            return ""
        }
        return String(data: data, encoding: .utf8) ?? ""
    }

    static func hasPassword() -> Bool {
        !loadPassword().isEmpty
    }

    static func deletePassword() {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
        SecItemDelete(query as CFDictionary)
    }
}

struct PortableSettingsPayload: Codable {
    var themePreference: String = ThemePreference.system.rawValue
    var useDynamicColor: Bool = false
    var notificationsEnabled: Bool = true
    var defaultLeadMinutes: Int = 0
    var defaultSnoozeMinutes: Int = 15
    var quietHoursEnabled: Bool = false
    var quietStartMinutes: Int = 22 * 60
    var quietEndMinutes: Int = 7 * 60
    var use24HourFormat: Bool = false
    var showSecondsInTimers: Bool = true
    var activeProfileSyncUuid: String?
}

@Observable
final class SettingsStore {
    private enum Keys {
        static let themePreference = "cadence_theme_preference"
        static let notificationsEnabled = "cadence_notifications_enabled"
        static let defaultLeadMinutes = "cadence_default_lead_minutes"
        static let defaultSnoozeMinutes = "cadence_default_snooze_minutes"
        static let quietHoursEnabled = "cadence_quiet_hours_enabled"
        static let quietStartMinutes = "cadence_quiet_start_minutes"
        static let quietEndMinutes = "cadence_quiet_end_minutes"
        static let use24HourFormat = "cadence_use_24_hour"
        static let showSecondsInTimers = "cadence_show_seconds"
        static let animationStyle = "cadence_animation_style"
        static let dismissedSuggestions = "cadence_dismissed_suggestions"
        static let scheduleEditedAt = "cadence_schedule_edited_at"
        static let hasCompletedOnboarding = "cadence_has_completed_onboarding"
        static let activeProfileSyncUuid = "cadence_active_profile_uuid"
        static let syncProvider = "cadence_sync_provider"
        static let autoSyncEnabled = "cadence_auto_sync_enabled"
        static let lastSyncAtMillis = "cadence_last_sync_at_millis"
        static let lastSyncStatus = "cadence_last_sync_status"
        static let lastSyncError = "cadence_last_sync_error"
        static let lastBackupAtMillis = "cadence_last_backup_at_millis"
        static let davServerUrl = "cadence_dav_server_url"
        static let davUsername = "cadence_dav_username"
        static let davRemotePath = "cadence_dav_remote_path"
        static let calDavCollectionUrl = "cadence_caldav_collection_url"
        static let davAllowInsecureHttp = "cadence_dav_allow_insecure_http"
        static let davLastEtag = "cadence_dav_last_etag"
        static let deviceId = "cadence_device_id"
    }

    private let defaults: UserDefaults

    var themePreference: ThemePreference {
        didSet { defaults.set(themePreference.rawValue, forKey: Keys.themePreference) }
    }
    var notificationsEnabled: Bool {
        didSet { defaults.set(notificationsEnabled, forKey: Keys.notificationsEnabled) }
    }
    var defaultLeadMinutes: Int {
        didSet { defaults.set(min(max(0, defaultLeadMinutes), 60), forKey: Keys.defaultLeadMinutes) }
    }
    var defaultSnoozeMinutes: Int {
        didSet { defaults.set(min(max(1, defaultSnoozeMinutes), 120), forKey: Keys.defaultSnoozeMinutes) }
    }
    var quietHoursEnabled: Bool {
        didSet { defaults.set(quietHoursEnabled, forKey: Keys.quietHoursEnabled) }
    }
    var quietStartMinutes: Int {
        didSet { defaults.set(min(max(0, quietStartMinutes), 1439), forKey: Keys.quietStartMinutes) }
    }
    var quietEndMinutes: Int {
        didSet { defaults.set(min(max(0, quietEndMinutes), 1439), forKey: Keys.quietEndMinutes) }
    }
    var use24HourFormat: Bool {
        didSet { defaults.set(use24HourFormat, forKey: Keys.use24HourFormat) }
    }
    /// This device's motion setting (not synced: Auto follows each device's Reduce Motion).
    var animationStyle: AnimationStyle {
        didSet { defaults.set(animationStyle.rawValue, forKey: Keys.animationStyle) }
    }
    /// Schedule suggestions hidden with "Not now": key → when that ends. This device only.
    var dismissedSuggestions: [String: Int64] {
        didSet { defaults.set(dismissedSuggestions.mapValues { NSNumber(value: $0) }, forKey: Keys.dismissedSuggestions) }
    }

    /// When this device last changed each routine's schedule (by sync UUID), for the suggestion cooldown.
    var scheduleEditedAt: [String: Int64] {
        didSet { defaults.set(scheduleEditedAt.mapValues { NSNumber(value: $0) }, forKey: Keys.scheduleEditedAt) }
    }

    /// Notes that this device changed a routine's schedule. Drops entries past the cooldown.
    func noteScheduleEdited(_ routineSyncUuid: String, nowMillis: Int64 = TimeFormatters.nowMillis) {
        let cutoff = nowMillis - Int64(ScheduleSuggestions.editCooldownDays) * 86_400_000
        var kept = scheduleEditedAt.filter { $0.value > cutoff }
        kept[routineSyncUuid] = nowMillis
        scheduleEditedAt = kept
    }

    /// "Show Again": bring back suggestions hidden with "Hide for 30 Days".
    func showSuggestionsAgain(_ keys: [String]) {
        let drop = Set(keys)
        dismissedSuggestions = dismissedSuggestions.filter { !drop.contains($0.key) }
    }

    /// "Not now" on a schedule suggestion. Drops expired entries.
    func dismissSuggestion(_ key: String, untilMillis: Int64, nowMillis: Int64 = TimeFormatters.nowMillis) {
        var kept = dismissedSuggestions.filter { $0.value > nowMillis }
        kept[key] = untilMillis
        dismissedSuggestions = kept
    }
    var showSecondsInTimers: Bool {
        didSet { defaults.set(showSecondsInTimers, forKey: Keys.showSecondsInTimers) }
    }
    var hasCompletedOnboarding: Bool {
        didSet { defaults.set(hasCompletedOnboarding, forKey: Keys.hasCompletedOnboarding) }
    }
    var activeProfileSyncUuid: String {
        didSet { defaults.set(activeProfileSyncUuid, forKey: Keys.activeProfileSyncUuid) }
    }
    var syncProvider: SyncProvider {
        didSet {
            defaults.set(syncProvider.rawValue, forKey: Keys.syncProvider)
            lastSyncError = nil
        }
    }
    var autoSyncEnabled: Bool {
        didSet { defaults.set(autoSyncEnabled, forKey: Keys.autoSyncEnabled) }
    }
    var lastSyncAtMillis: Int64? {
        didSet {
            if let v = lastSyncAtMillis { defaults.set(v, forKey: Keys.lastSyncAtMillis) }
            else { defaults.removeObject(forKey: Keys.lastSyncAtMillis) }
        }
    }
    var lastSyncStatus: String {
        didSet { defaults.set(lastSyncStatus, forKey: Keys.lastSyncStatus) }
    }
    var lastSyncError: String? {
        didSet {
            if let v = lastSyncError { defaults.set(v, forKey: Keys.lastSyncError) }
            else { defaults.removeObject(forKey: Keys.lastSyncError) }
        }
    }
    var lastBackupAtMillis: Int64? {
        didSet {
            if let v = lastBackupAtMillis { defaults.set(v, forKey: Keys.lastBackupAtMillis) }
            else { defaults.removeObject(forKey: Keys.lastBackupAtMillis) }
        }
    }
    var davServerUrl: String {
        didSet { defaults.set(davServerUrl, forKey: Keys.davServerUrl) }
    }
    var davUsername: String {
        didSet { defaults.set(davUsername, forKey: Keys.davUsername) }
    }
    var davHasPassword: Bool = false
    var davRemotePath: String {
        didSet { defaults.set(davRemotePath, forKey: Keys.davRemotePath) }
    }
    var calDavCollectionUrl: String {
        didSet { defaults.set(calDavCollectionUrl, forKey: Keys.calDavCollectionUrl) }
    }
    var davAllowInsecureHttp: Bool {
        didSet { defaults.set(davAllowInsecureHttp, forKey: Keys.davAllowInsecureHttp) }
    }
    var davLastEtag: String? {
        didSet {
            if let v = davLastEtag { defaults.set(v, forKey: Keys.davLastEtag) }
            else { defaults.removeObject(forKey: Keys.davLastEtag) }
        }
    }

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        let rawTheme = defaults.string(forKey: Keys.themePreference) ?? ThemePreference.system.rawValue
        self.themePreference = ThemePreference(rawValue: rawTheme) ?? .system
        self.notificationsEnabled = defaults.object(forKey: Keys.notificationsEnabled) as? Bool ?? true
        self.defaultLeadMinutes = defaults.object(forKey: Keys.defaultLeadMinutes) as? Int ?? 0
        self.defaultSnoozeMinutes = defaults.object(forKey: Keys.defaultSnoozeMinutes) as? Int ?? 15
        self.quietHoursEnabled = defaults.object(forKey: Keys.quietHoursEnabled) as? Bool ?? false
        self.quietStartMinutes = defaults.object(forKey: Keys.quietStartMinutes) as? Int ?? (22 * 60)
        self.quietEndMinutes = defaults.object(forKey: Keys.quietEndMinutes) as? Int ?? (7 * 60)
        self.use24HourFormat = defaults.object(forKey: Keys.use24HourFormat) as? Bool ?? false
        self.showSecondsInTimers = defaults.object(forKey: Keys.showSecondsInTimers) as? Bool ?? true
        self.animationStyle = AnimationStyle(rawValue: defaults.string(forKey: Keys.animationStyle) ?? "") ?? .auto
        self.dismissedSuggestions = (defaults.dictionary(forKey: Keys.dismissedSuggestions) ?? [:])
            .compactMapValues { ($0 as? NSNumber)?.int64Value }
        self.scheduleEditedAt = (defaults.dictionary(forKey: Keys.scheduleEditedAt) ?? [:])
            .compactMapValues { ($0 as? NSNumber)?.int64Value }
        self.hasCompletedOnboarding = defaults.object(forKey: Keys.hasCompletedOnboarding) as? Bool ?? false
        self.activeProfileSyncUuid = defaults.string(forKey: Keys.activeProfileSyncUuid) ?? ""

        let rawProvider = defaults.string(forKey: Keys.syncProvider) ?? SyncProvider.local.rawValue
        self.syncProvider = SyncProvider(rawValue: rawProvider) ?? .local
        self.autoSyncEnabled = defaults.object(forKey: Keys.autoSyncEnabled) as? Bool ?? true
        let syncTs = defaults.object(forKey: Keys.lastSyncAtMillis) as? Int64
        self.lastSyncAtMillis = syncTs
        self.lastSyncStatus = defaults.string(forKey: Keys.lastSyncStatus) ?? ""
        self.lastSyncError = defaults.string(forKey: Keys.lastSyncError)
        self.lastBackupAtMillis = defaults.object(forKey: Keys.lastBackupAtMillis) as? Int64
        self.davServerUrl = defaults.string(forKey: Keys.davServerUrl) ?? ""
        self.davUsername = defaults.string(forKey: Keys.davUsername) ?? ""
        self.davHasPassword = KeychainSecretBox.hasPassword()
        self.davRemotePath = defaults.string(forKey: Keys.davRemotePath) ?? "/cadence/cadence-sync.json"
        self.calDavCollectionUrl = defaults.string(forKey: Keys.calDavCollectionUrl) ?? ""
        self.davAllowInsecureHttp = defaults.object(forKey: Keys.davAllowInsecureHttp) as? Bool ?? false
        self.davLastEtag = defaults.string(forKey: Keys.davLastEtag)
    }

    func getOrCreateDeviceId() -> String {
        if let existing = defaults.string(forKey: Keys.deviceId), !existing.isEmpty {
            return existing
        }
        let created = UUID().uuidString.lowercased()
        defaults.set(created, forKey: Keys.deviceId)
        return created
    }

    func saveDavConfig(
        serverUrl: String,
        username: String,
        password: String?,
        remotePath: String,
        calDavCollectionUrl: String,
        allowInsecureHttp: Bool
    ) {
        davServerUrl = serverUrl.trimmingCharacters(in: .whitespacesAndNewlines).trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        davUsername = username.trimmingCharacters(in: .whitespacesAndNewlines)
        if let password, !password.isEmpty {
            KeychainSecretBox.savePassword(password)
            davHasPassword = true
        }
        let cleaned = remotePath.trimmingCharacters(in: .whitespacesAndNewlines)
        let normalized = cleaned.isEmpty ? "/cadence/cadence-sync.json" : cleaned
        davRemotePath = normalized.hasPrefix("/") ? normalized : "/\(normalized)"
        self.calDavCollectionUrl = calDavCollectionUrl.trimmingCharacters(in: .whitespacesAndNewlines).trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        davAllowInsecureHttp = allowInsecureHttp
        davLastEtag = nil
    }

    func buildSavedDavConfig() -> DavConnectionConfig {
        DavConnectionConfig(
            serverUrl: davServerUrl,
            username: davUsername,
            password: KeychainSecretBox.loadPassword(),
            webDavRemotePath: davRemotePath,
            calDavCollectionUrl: calDavCollectionUrl,
            allowInsecureHttp: davAllowInsecureHttp
        )
    }

    func recordSyncResult(
        success: Bool,
        statusMessage: String,
        errorMessage: String? = nil,
        timestampMillis: Int64 = TimeFormatters.nowMillis
    ) {
        if success {
            lastSyncAtMillis = timestampMillis
            lastSyncStatus = statusMessage
            lastSyncError = nil
        } else {
            lastSyncError = errorMessage ?? statusMessage
            lastSyncStatus = "Sync failed"
        }
    }

    func applyPortableSettings(_ payload: PortableSettingsPayload) {
        if let theme = ThemePreference(rawValue: payload.themePreference) {
            themePreference = theme
        }
        notificationsEnabled = payload.notificationsEnabled
        defaultLeadMinutes = min(max(0, payload.defaultLeadMinutes), 60)
        defaultSnoozeMinutes = min(max(1, payload.defaultSnoozeMinutes), 120)
        quietHoursEnabled = payload.quietHoursEnabled
        quietStartMinutes = min(max(0, payload.quietStartMinutes), 1439)
        quietEndMinutes = min(max(0, payload.quietEndMinutes), 1439)
        use24HourFormat = payload.use24HourFormat
        showSecondsInTimers = payload.showSecondsInTimers
    }
}
