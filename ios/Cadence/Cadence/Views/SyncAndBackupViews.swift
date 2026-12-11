import SwiftUI
import UIKit
import UniformTypeIdentifiers

struct SyncAndBackupView: View {
    @Environment(\.colorScheme) private var colorScheme
    let store: CadenceStore
    let coordinator: SyncCoordinator

    @State private var davServerUrl: String
    @State private var davUsername: String
    @State private var davPassword: String = ""
    @State private var davRemotePath: String
    @State private var calDavUrl: String
    @State private var allowHttp: Bool
    @State private var authError: String? = nil

    @State private var exportDocument: BackupFileDocument? = nil
    @State private var exportFilename: String = "cadence-backup.json"
    @State private var showExporter = false
    @State private var showImporter = false
    @State private var pendingPreview: BackupPreview? = nil
    @State private var selectedRestoreMode: RestoreMode = .mergeLatestWins
    @State private var backupBanner: String? = nil

    init(store: CadenceStore, coordinator: SyncCoordinator) {
        self.store = store
        self.coordinator = coordinator
        _davServerUrl = State(initialValue: coordinator.settings.davServerUrl)
        _davUsername = State(initialValue: coordinator.settings.davUsername)
        _davRemotePath = State(initialValue: coordinator.settings.davRemotePath)
        _calDavUrl = State(initialValue: coordinator.settings.calDavCollectionUrl)
        _allowHttp = State(initialValue: coordinator.settings.davAllowInsecureHttp)
    }

    var body: some View {
        let palette = CadencePalette(colorScheme: colorScheme)
        List {
            Section {
                ForEach(SyncProvider.allCases) { provider in
                    let selected = coordinator.settings.syncProvider == provider
                    Button {
                        coordinator.settings.syncProvider = provider
                    } label: {
                        HStack(spacing: 12) {
                            Image(systemName: provider.sfSymbol)
                                .font(.title3)
                                .frame(width: 28)
                                .foregroundStyle(selected ? palette.primary : palette.onSurfaceVariant)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(provider.label)
                                    .font(.headline)
                                    .foregroundStyle(palette.onSurface)
                                Text(provider.subtitle)
                                    .font(.caption)
                                    .foregroundStyle(palette.onSurfaceVariant)
                            }
                            Spacer()
                            Image(systemName: selected ? "checkmark.circle.fill" : "circle")
                                .foregroundStyle(selected ? palette.primary : palette.onSurfaceVariant)
                        }
                    }
                    .buttonStyle(.plain)
                }
            } header: {
                Text("Sync Server")
            }

            if coordinator.settings.syncProvider == .googleCloud {
                googleCloudSection(palette: palette)
            } else if coordinator.settings.syncProvider == .webDav || coordinator.settings.syncProvider == .calDav {
                davConfigSection(palette: palette)
            }

            if coordinator.settings.syncProvider != .local {
                Section("Sync Actions") {
                    Toggle("Auto-Sync Changes", isOn: Binding(
                        get: { coordinator.settings.autoSyncEnabled },
                        set: { coordinator.settings.autoSyncEnabled = $0 }
                    ))

                    Button {
                        Task { _ = await coordinator.syncNow(isBackground: false) }
                    } label: {
                        HStack {
                            Label("Sync Now", systemImage: "arrow.triangle.2.circlepath")
                            Spacer()
                            if case .syncing = coordinator.syncState {
                                ProgressView()
                            }
                        }
                    }

                    if !coordinator.settings.lastSyncStatus.isEmpty {
                        Text(coordinator.settings.lastSyncStatus)
                            .font(.caption)
                            .foregroundStyle(palette.onSurfaceVariant)
                    }
                    if let err = coordinator.settings.lastSyncError {
                        Text(err)
                            .font(.caption)
                            .foregroundStyle(.red)
                    }
                }
            }

            Section {
                Button {
                    do {
                        let exported = try coordinator.exportBackupData()
                        exportDocument = BackupFileDocument(data: exported.data)
                        exportFilename = exported.suggestedFilename
                        showExporter = true
                    } catch {
                        backupBanner = error.localizedDescription
                    }
                } label: {
                    Label("Export JSON Backup", systemImage: "square.and.arrow.up.on.square")
                }

                Button {
                    showImporter = true
                } label: {
                    Label("Restore from JSON File", systemImage: "square.and.arrow.down.on.square")
                }

                if let lastBackup = coordinator.settings.lastBackupAtMillis {
                    Text("Last exported \(TimeFormatters.formatDateTime(lastBackup, use24Hour: coordinator.settings.use24HourFormat))")
                        .font(.caption)
                        .foregroundStyle(palette.onSurfaceVariant)
                }
                if let backupBanner {
                    Text(backupBanner)
                        .font(.caption)
                        .foregroundStyle(palette.primary)
                }
            } header: {
                Text("JSON File Backup")
            } footer: {
                Text("Exports & restores v1 JSON files compatible 1:1 with Cadence on Android.")
            }
        }
        .navigationTitle("Sync & Backup")
        .fileExporter(
            isPresented: $showExporter,
            document: exportDocument,
            contentType: .json,
            defaultFilename: exportFilename
        ) { result in
            switch result {
            case .success:
                backupBanner = "Backup saved to Files."
            case .failure(let err):
                backupBanner = "Export failed: \(err.localizedDescription)"
            }
        }
        .fileImporter(
            isPresented: $showImporter,
            allowedContentTypes: [.json],
            allowsMultipleSelection: false
        ) { result in
            switch result {
            case .success(let urls):
                guard let url = urls.first else { return }
                let scoped = url.startAccessingSecurityScopedResource()
                defer { if scoped { url.stopAccessingSecurityScopedResource() } }
                do {
                    let data = try Data(contentsOf: url)
                    pendingPreview = try BackupJsonCodec.buildPreview(displayName: url.lastPathComponent, data: data)
                } catch {
                    backupBanner = "Unable to read backup: \(error.localizedDescription)"
                }
            case .failure(let err):
                backupBanner = err.localizedDescription
            }
        }
        .sheet(item: $pendingPreview) { preview in
            RestorePreviewSheet(
                preview: preview,
                mode: $selectedRestoreMode,
                onConfirm: {
                    do {
                        let stats = try coordinator.restoreFromBackup(snapshot: preview.snapshot, mode: selectedRestoreMode)
                        backupBanner = "Restored \(stats.insertedCount) new, \(stats.updatedCount) updated."
                        pendingPreview = nil
                    } catch {
                        backupBanner = error.localizedDescription
                    }
                }
            )
        }
    }

    @ViewBuilder
    private func googleCloudSection(palette: CadencePalette) -> some View {
        Section("Google Account & Shared Profiles") {
            if !coordinator.googleAdapter.isFirebaseConfigured {
                Text("Add GoogleService-Info.plist and REVERSED_CLIENT_ID URL scheme in Xcode to connect to Firebase project gen-lang-client-0071358815.")
                    .font(.caption)
                    .foregroundStyle(.orange)
            }

            if let user = coordinator.signedInUser {
                VStack(alignment: .leading, spacing: 4) {
                    Text(user.displayName ?? "Signed In")
                        .font(.headline)
                    if let email = user.email {
                        Text(email).font(.caption).foregroundStyle(palette.onSurfaceVariant)
                    }
                }
                Button("Sign Out", role: .destructive) {
                    coordinator.signOutGoogle()
                }
            } else {
                Button {
                    authError = nil
                    guard let rootVC = UIApplication.shared.connectedScenes
                        .compactMap({ $0 as? UIWindowScene })
                        .flatMap({ $0.windows })
                        .first(where: { $0.isKeyWindow })?.rootViewController else {
                        authError = "Unable to locate presenter window."
                        return
                    }
                    Task {
                        let res = await coordinator.signInWithGoogle(from: rootVC)
                        if case .failure(let err) = res {
                            authError = err.localizedDescription
                        }
                    }
                } label: {
                    Label("Sign In with Google", systemImage: "person.crop.circle.badge.checkmark")
                }
                if let authError {
                    Text(authError).font(.caption).foregroundStyle(.red)
                }
            }
        }
    }

    @ViewBuilder
    private func davConfigSection(palette: CadencePalette) -> some View {
        let isCalDav = coordinator.settings.syncProvider == .calDav
        Section(isCalDav ? "CalDAV Server Settings" : "WebDAV / Nextcloud Settings") {
            TextField(isCalDav ? "CalDAV Collection URL" : "Server Base URL (https://...)", text: isCalDav ? $calDavUrl : $davServerUrl)
                .keyboardType(.URL)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
            TextField("Username", text: $davUsername)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
            SecureField(coordinator.settings.davHasPassword ? "Password saved in Keychain (leave blank to keep)" : "App Password", text: $davPassword)
            if !isCalDav {
                TextField("Remote JSON Path", text: $davRemotePath)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
            }
            Toggle("Allow local HTTP (LAN only)", isOn: $allowHttp)

            Button("Save & Test Connection") {
                coordinator.settings.saveDavConfig(
                    serverUrl: davServerUrl,
                    username: davUsername,
                    password: davPassword.isEmpty ? nil : davPassword,
                    remotePath: davRemotePath,
                    calDavCollectionUrl: calDavUrl,
                    allowInsecureHttp: allowHttp
                )
                davPassword = ""
                let config = coordinator.settings.buildSavedDavConfig()
                Task {
                    await coordinator.testDavConnection(provider: coordinator.settings.syncProvider, config: config)
                }
            }

            switch coordinator.davTestState {
            case .idle: EmptyView()
            case .testing: ProgressView("Testing connection...")
            case .success(let msg): Text(msg).font(.caption).foregroundStyle(.green)
            case .failure(let msg): Text(msg).font(.caption).foregroundStyle(.red)
            }
        }
    }
}

private struct RestorePreviewSheet: View {
    @Environment(\.dismiss) private var dismiss
    let preview: BackupPreview
    @Binding var mode: RestoreMode
    let onConfirm: () -> Void

    var body: some View {
        NavigationStack {
            Form {
                Section("Backup File") {
                    LabeledContent("File", value: preview.displayName)
                    LabeledContent("Profiles", value: "\(preview.profileCount)")
                    LabeledContent("Routines", value: "\(preview.routineCount)")
                    LabeledContent("Tags", value: "\(preview.tagCount)")
                    LabeledContent("Logs", value: "\(preview.logCount)")
                }

                Section("Restore Mode") {
                    ForEach(RestoreMode.allCases) { item in
                        Button {
                            mode = item
                        } label: {
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(item.title).font(.headline).foregroundStyle(.primary)
                                    Text(item.subtitle).font(.caption).foregroundStyle(.secondary)
                                }
                                Spacer()
                                if mode == item {
                                    Image(systemName: "checkmark.circle.fill").foregroundStyle(.tint)
                                }
                            }
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
            .navigationTitle("Restore Backup")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(mode == .replaceAll ? "Replace All" : "Merge") {
                        onConfirm()
                    }
                    .fontWeight(.semibold)
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}
