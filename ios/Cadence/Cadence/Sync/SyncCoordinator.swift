import Foundation
import Observation
import SwiftData
import UIKit

@Observable
@MainActor
final class SyncCoordinator {
    let store: CadenceStore
    let settings: SettingsStore
    let snapshotStore: SyncSnapshotStore
    let googleAdapter: GoogleCloudSyncAdapter
    let webDavAdapter: WebDavSyncAdapter
    let calDavAdapter: CalDavSyncAdapter

    var syncState: SyncOperationState = .idle
    var davTestState: DavTestState = .idle
    var signedInUser: GoogleAccountSummary?

    private var autoSyncTask: Task<Void, Never>?
    private var realtimeSharedTask: Task<Void, Never>?
    private var isSyncingNow = false

    init(
        store: CadenceStore,
        settings: SettingsStore,
        snapshotStore: SyncSnapshotStore,
        // Default arguments are evaluated outside the main actor, so the main-actor
        // GoogleCloudSyncAdapter is created in the body instead.
        googleAdapter injectedGoogleAdapter: GoogleCloudSyncAdapter? = nil,
        webDavAdapter: WebDavSyncAdapter = WebDavSyncAdapter(),
        calDavAdapter: CalDavSyncAdapter = CalDavSyncAdapter()
    ) {
        let googleAdapter = injectedGoogleAdapter ?? GoogleCloudSyncAdapter()
        self.store = store
        self.settings = settings
        self.snapshotStore = snapshotStore
        self.googleAdapter = googleAdapter
        self.webDavAdapter = webDavAdapter
        self.calDavAdapter = calDavAdapter
        self.signedInUser = googleAdapter.currentUser

        self.store.authorProvider = { [weak googleAdapter] in
            googleAdapter?.currentAuthorIdentity
        }
        self.store.onDataChanged = { [weak self] in
            self?.scheduleAutoSync()
        }
        startRealtimeSharedObserver()
    }

    func startRealtimeSharedObserver() {
        realtimeSharedTask?.cancel()
        guard googleAdapter.currentUser != nil else { return }
        realtimeSharedTask = Task { [weak self] in
            guard let self else { return }
            let stream = self.googleAdapter.observeSharedProfilesSignals()
            for await _ in stream {
                if Task.isCancelled { break }
                try? await Task.sleep(for: .milliseconds(1200))
                if Task.isCancelled { break }
                if self.settings.syncProvider == .googleCloud &&
                    self.settings.autoSyncEnabled &&
                    self.googleAdapter.currentUser != nil {
                    _ = await self.syncNow(isBackground: true)
                }
            }
        }
    }

    func scheduleAutoSync() {
        autoSyncTask?.cancel()
        autoSyncTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(2.5))
            guard let self, !Task.isCancelled else { return }
            guard self.settings.autoSyncEnabled, self.settings.syncProvider != .local else { return }
            if self.settings.syncProvider == .googleCloud && self.googleAdapter.currentUser == nil {
                return
            }
            _ = await self.syncNow(isBackground: true)
        }
    }

    func signInWithGoogle(from viewController: UIViewController) async -> Result<GoogleAccountSummary, Error> {
        do {
            let user = try await googleAdapter.signIn(from: viewController)
            signedInUser = user
            settings.syncProvider = .googleCloud
            startRealtimeSharedObserver()
            _ = await syncNow(isBackground: false)
            return .success(user)
        } catch {
            return .failure(error)
        }
    }

    func signOutGoogle() {
        realtimeSharedTask?.cancel()
        googleAdapter.signOut()
        signedInUser = nil
        if settings.syncProvider == .googleCloud {
            settings.syncProvider = .local
        }
        syncState = .idle
    }

    func testDavConnection(provider: SyncProvider, config: DavConnectionConfig) async {
        davTestState = .testing
        do {
            let msg: String
            switch provider {
            case .webDav:
                msg = try await webDavAdapter.testConnection(config: config)
            case .calDav:
                msg = try await calDavAdapter.testConnection(config: config)
            default:
                davTestState = .failure(message: "Unsupported DAV provider")
                return
            }
            davTestState = .success(message: msg)
        } catch {
            davTestState = .failure(message: error.localizedDescription)
        }
    }

    @discardableResult
    func syncNow(isBackground: Bool = false) async -> Result<String, Error> {
        guard !isSyncingNow else {
            return .success("Sync already in progress")
        }
        if settings.syncProvider == .local {
            syncState = .idle
            return .success("Local-only mode active")
        }
        isSyncingNow = true
        defer { isSyncingNow = false }
        syncState = .syncing

        do {
            let message: String
            switch settings.syncProvider {
            case .local:
                message = "Local-only mode active"
            case .googleCloud:
                message = try await syncWithGoogleCloud()
            case .webDav:
                message = try await syncWithWebDav()
            case .calDav:
                message = try await syncWithCalDav()
            }
            let now = TimeFormatters.nowMillis
            settings.recordSyncResult(success: true, statusMessage: message, timestampMillis: now)
            syncState = .success(message: message, timestampMillis: now)
            store.refreshFromSwiftData()
            return .success(message)
        } catch {
            let msg = error.localizedDescription
            settings.recordSyncResult(
                success: false,
                statusMessage: isBackground ? "Auto-sync deferred" : "Sync failed",
                errorMessage: msg
            )
            syncState = .error(message: msg)
            return .failure(error)
        }
    }

    func enableProfileSharing(profileSyncUuid: String, regenerateCode: Bool = false) async -> Result<SyncProfileRecord, Error> {
        guard googleAdapter.currentUser != nil else {
            return .failure(GoogleCloudSyncAdapter.GoogleCloudError.signedOut)
        }
        do {
            let snapshot = try snapshotStore.exportSnapshot(includeSettings: false)
            guard let target = snapshot.profiles.first(where: { $0.syncUuid == profileSyncUuid }) else {
                return .failure(GoogleCloudSyncAdapter.GoogleCloudError.message("Profile not found."))
            }
            let updated = try await googleAdapter.enableSharingForProfile(
                profile: target,
                localSnapshot: snapshot,
                regenerateCode: regenerateCode
            )
            store.updateProfileSharingDirect(
                profileSyncUuid: profileSyncUuid,
                isShared: true,
                ownerUid: updated.ownerUid,
                inviteCode: updated.inviteCode,
                inviteExpiresAtMillis: updated.inviteExpiresAtMillis,
                memberUids: updated.memberUids,
                memberNames: updated.memberNames,
                updatedAtMillis: updated.updatedAtMillis
            )
            settings.syncProvider = .googleCloud
            startRealtimeSharedObserver()
            return .success(updated)
        } catch {
            return .failure(error)
        }
    }

    func joinSharedProfile(code: String) async -> Result<String, Error> {
        guard googleAdapter.currentUser != nil else {
            return .failure(GoogleCloudSyncAdapter.GoogleCloudError.signedOut)
        }
        do {
            let joined = try await googleAdapter.joinSharedProfileByCode(code)
            settings.syncProvider = .googleCloud
            let syncRes = await syncNow(isBackground: false)
            if case .failure(let err) = syncRes {
                return .failure(err)
            }
            store.refreshFromSwiftData()
            store.selectProfile(joined.syncUuid)
            startRealtimeSharedObserver()
            return .success(joined.name)
        } catch {
            return .failure(error)
        }
    }

    func leaveSharedProfile(profileSyncUuid: String) async -> Result<String, Error> {
        let name = store.profiles.first(where: { $0.syncUuid == profileSyncUuid })?.name ?? "Profile"
        do {
            if googleAdapter.currentUser != nil {
                try await googleAdapter.leaveSharedProfile(profileSyncUuid: profileSyncUuid)
            }
            store.leaveSharedProfileLocally(profileSyncUuid: profileSyncUuid)
            return .success(name)
        } catch {
            return .failure(error)
        }
    }

    func exportBackupData() throws -> (data: Data, suggestedFilename: String) {
        let snapshot = try snapshotStore.exportSnapshot(includeSettings: true)
        let data = try BackupJsonCodec.encode(snapshot, pretty: true)
        settings.lastBackupAtMillis = snapshot.exportedAtMillis
        let fmt = DateFormatter()
        fmt.dateFormat = "yyyy-MM-dd_HHmm"
        let name = "cadence-backup-\(fmt.string(from: Date())).json"
        return (data, name)
    }

    func restoreFromBackup(snapshot: CadenceSyncSnapshot, mode: RestoreMode) throws -> MergeStats {
        let stats: MergeStats
        switch mode {
        case .mergeLatestWins:
            stats = try snapshotStore.mergeSnapshot(snapshot, applyPortableSettings: false)
        case .replaceAll:
            stats = try snapshotStore.replaceWithSnapshot(snapshot)
        }
        store.refreshFromSwiftData()
        scheduleAutoSync()
        return stats
    }

    private func syncWithGoogleCloud() async throws -> String {
        let remote = try await googleAdapter.pullRemoteSnapshot()
        let mergeStats = try snapshotStore.mergeSnapshot(remote, applyPortableSettings: false)
        let mergedLocal = try snapshotStore.exportSnapshot(includeSettings: false)
        let pushed = try await googleAdapter.pushMergedSnapshot(localSnapshot: mergedLocal, remoteSnapshot: remote)
        return formatSyncSummary(providerName: "Google Cloud", merge: mergeStats, pushed: pushed)
    }

    private func syncWithWebDav() async throws -> String {
        let config = settings.buildSavedDavConfig()
        let pull = try await webDavAdapter.pullSnapshot(config: config)
        let mergeStats = try pull.snapshot.map { try snapshotStore.mergeSnapshot($0, applyPortableSettings: false) } ?? MergeStats()
        let mergedLocal = try snapshotStore.exportSnapshot(includeSettings: true)
        let etag = try await webDavAdapter.pushSnapshot(config: config, snapshot: mergedLocal)
        settings.davLastEtag = etag
        if pull.snapshot == nil {
            return "Uploaded initial backup to WebDAV (\(mergedLocal.routines.count) routines)"
        }
        return formatSyncSummary(providerName: "WebDAV", merge: mergeStats, pushed: mergedLocal.routines.count)
    }

    private func syncWithCalDav() async throws -> String {
        let config = settings.buildSavedDavConfig()
        let remoteTodos = try await calDavAdapter.pullVtodos(config: config)
        let mergeStats = try mergeCalDavTodos(remoteTodos)
        store.refreshFromSwiftData()

        let routines = try store.modelContext.fetch(FetchDescriptor<RoutineModel>())
        let tombstones = try store.modelContext.fetch(FetchDescriptor<SyncTombstoneModel>())
        let profileNames = Dictionary(uniqueKeysWithValues: store.profiles.map { ($0.syncUuid, $0.name) })
        let pushed = try await calDavAdapter.pushRoutines(
            config: config,
            routines: routines,
            tagsByUuid: store.tagsByUuid,
            profileNamesByUuid: profileNames,
            tombstones: tombstones
        )
        return formatSyncSummary(providerName: "CalDAV", merge: mergeStats, pushed: pushed)
    }

    private func mergeCalDavTodos(_ remoteTodos: [CalDavTodoItem]) throws -> MergeStats {
        guard !remoteTodos.isEmpty else { return MergeStats() }
        var inserted = 0
        var updated = 0

        let tombstones = Dictionary(
            uniqueKeysWithValues: (try store.modelContext.fetch(FetchDescriptor<SyncTombstoneModel>())).map { ($0.syncUuid, $0) }
        )
        let profiles = store.profiles
        let fallbackProfileUuid = profiles.first(where: { $0.syncUuid == settings.activeProfileSyncUuid })?.syncUuid
            ?? profiles.first?.syncUuid
            ?? ""
        guard !fallbackProfileUuid.isEmpty else { return MergeStats() }

        for item in remoteTodos {
            if let tomb = tombstones[item.syncUuid], tomb.deletedAtMillis >= item.lastModifiedMillis {
                continue
            }
            if let local = store.routinesByUuid[item.syncUuid] {
                if item.lastModifiedMillis > local.updatedAtMillis {
                    if item.status == "COMPLETED",
                       let completedAt = item.completedAtMillis,
                       completedAt > (local.lastLoggedAtMillis ?? 0) + 1_000 {
                        _ = store.logRoutine(routineSyncUuid: local.syncUuid, note: "Completed via CalDAV", loggedAtMillis: completedAt)
                        updated += 1
                    } else {
                        local.name = item.summary
                        local.notes = item.description
                        local.isActive = item.isActive ?? (item.status != "CANCELLED")
                        if let due = item.dueAtMillis { local.nextDueAtMillis = due }
                        local.updatedAtMillis = item.lastModifiedMillis
                        updated += 1
                    }
                }
            } else {
                let targetProfile = profiles.first(where: {
                    item.profileName != nil && $0.name.caseInsensitiveCompare(item.profileName!) == .orderedSame
                })?.syncUuid ?? fallbackProfileUuid
                let created = RoutineModel(
                    syncUuid: item.syncUuid,
                    profileSyncUuid: targetProfile,
                    name: item.summary,
                    notes: item.description,
                    iconKey: item.iconKey ?? "schedule",
                    colorArgb: item.colorArgb ?? CadenceTagPalette.colorArgb(at: 0),
                    ruleType: item.ruleType ?? .afterCompletion,
                    intervalMinutes: max(1, item.intervalMinutes ?? 180),
                    alertQuality: item.alertQuality ?? .standardNotification,
                    isActive: item.isActive ?? (item.status != "CANCELLED"),
                    nextDueAtMillis: item.dueAtMillis,
                    lastLoggedAtMillis: item.completedAtMillis,
                    updatedAtMillis: max(item.lastModifiedMillis, TimeFormatters.nowMillis),
                    setTimesJson: item.setTimes?.toJsonString()
                )
                store.modelContext.insert(created)
                inserted += 1
            }
        }
        try store.modelContext.save()
        if inserted > 0 || updated > 0 {
            store.refreshFromSwiftData()
            store.notificationManager.rescheduleAll(routines: store.allRoutines, settings: settings)
        }
        return MergeStats(insertedCount: inserted, updatedCount: updated)
    }

    private func formatSyncSummary(providerName: String, merge: MergeStats, pushed: Int) -> String {
        let pulled = merge.insertedCount + merge.updatedCount + merge.deletedCount
        if pulled == 0 && pushed == 0 {
            return "\(providerName) is up to date"
        } else if pulled > 0 && pushed > 0 {
            return "\(providerName) synced (\(pulled) pulled, \(pushed) pushed)"
        } else if pulled > 0 {
            return "\(providerName) pulled \(pulled) update\(pulled == 1 ? "" : "s")"
        } else {
            return "\(providerName) pushed \(pushed) item\(pushed == 1 ? "" : "s")"
        }
    }
}
