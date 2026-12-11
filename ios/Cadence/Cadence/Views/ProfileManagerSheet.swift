import SwiftUI
import UIKit

struct ProfileManagerSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme
    let store: CadenceStore
    let coordinator: SyncCoordinator

    @State private var showCreateForm = false
    @State private var newName = ""
    @State private var newIcon = "schedule"
    @State private var newSwatchIdx = 0

    @State private var showJoinForm = false
    @State private var joinCodeInput = ""
    @State private var joinBusy = false
    @State private var joinFeedback: String? = nil

    @State private var sharingTarget: ProfileModel? = nil
    @State private var shareBusy = false
    @State private var shareError: String? = nil

    @State private var leaveTarget: ProfileModel? = nil

    var body: some View {
        let palette = CadencePalette(colorScheme: colorScheme)
        NavigationStack {
            List {
                // Join by Invite Code section
                Section {
                    Button {
                        withAnimation { showJoinForm.toggle() }
                    } label: {
                        Label("Join Shared Profile with Code", systemImage: "person.badge.plus")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(palette.primary)
                    }

                    if showJoinForm {
                        VStack(alignment: .leading, spacing: 8) {
                            TextField("Invite code (e.g. H7K9-M2PQ)", text: $joinCodeInput)
                                .textInputAutocapitalization(.characters)
                                .autocorrectionDisabled()
                                .font(.system(.body, design: .monospaced))

                            if let joinFeedback {
                                Text(joinFeedback)
                                    .font(.caption)
                                    .foregroundStyle(.red)
                            }

                            Button {
                                joinBusy = true
                                joinFeedback = nil
                                Task {
                                    let res = await coordinator.joinSharedProfile(code: joinCodeInput)
                                    joinBusy = false
                                    switch res {
                                    case .success:
                                        joinCodeInput = ""
                                        showJoinForm = false
                                    case .failure(let err):
                                        joinFeedback = err.localizedDescription
                                    }
                                }
                            } label: {
                                if joinBusy {
                                    ProgressView().frame(maxWidth: .infinity)
                                } else {
                                    Text("Join Profile")
                                        .font(.subheadline.weight(.semibold))
                                        .frame(maxWidth: .infinity)
                                }
                            }
                            .buttonStyle(.borderedProminent)
                            .disabled(joinBusy || joinCodeInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        }
                        .padding(.vertical, 4)
                    }
                } header: {
                    Text("Collaborate (Parenting / Family)")
                }

                // Existing Profiles
                Section("Your Profiles") {
                    ForEach(store.profiles) { profile in
                        let isActive = profile.syncUuid == store.activeProfileSyncUuid
                        HStack(spacing: 12) {
                            RoutineIconCircle(iconKey: profile.iconKey, colorArgb: profile.colorArgb, size: 38)
                            VStack(alignment: .leading, spacing: 3) {
                                HStack(spacing: 6) {
                                    Text(profile.name).font(.headline)
                                    if isActive {
                                        Text("Active")
                                            .font(.caption2.weight(.bold))
                                            .padding(.horizontal, 6)
                                            .padding(.vertical, 2)
                                            .background(palette.primaryContainer, in: Capsule())
                                            .foregroundStyle(palette.onPrimaryContainer)
                                    }
                                }
                                if profile.isShared {
                                    HStack(spacing: 4) {
                                        Image(systemName: "person.2.fill").font(.caption2)
                                        Text("Shared • \(max(1, profile.memberUidsList.count)) member\(profile.memberUidsList.count == 1 ? "" : "s")")
                                    }
                                    .font(.caption)
                                    .foregroundStyle(palette.primary)
                                } else {
                                    Text("Private profile")
                                        .font(.caption)
                                        .foregroundStyle(palette.onSurfaceVariant)
                                }
                            }

                            Spacer()

                            Button {
                                shareError = nil
                                if profile.isShared {
                                    sharingTarget = profile
                                } else {
                                    shareBusy = true
                                    sharingTarget = profile
                                    Task {
                                        let res = await coordinator.enableProfileSharing(profileSyncUuid: profile.syncUuid)
                                        shareBusy = false
                                        if case .failure(let err) = res {
                                            shareError = err.localizedDescription
                                        }
                                    }
                                }
                            } label: {
                                Image(systemName: profile.isShared ? "person.2.circle.fill" : "square.and.arrow.up")
                                    .font(.title3)
                                    .foregroundStyle(palette.primary)
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(profile.isShared ? "Manage sharing" : "Share profile")

                            if profile.isShared && profile.ownerUid != coordinator.signedInUser?.uid {
                                Button(role: .destructive) {
                                    leaveTarget = profile
                                } label: {
                                    Image(systemName: "rectangle.portrait.and.arrow.right")
                                        .font(.body)
                                }
                                .buttonStyle(.plain)
                                .accessibilityLabel("Leave shared profile")
                            }
                        }
                        .contentShape(Rectangle())
                        .onTapGesture {
                            store.selectProfile(profile.syncUuid)
                            dismiss()
                        }
                        .swipeActions(edge: .trailing) {
                            if store.profiles.count > 1 && (!profile.isShared || profile.ownerUid == coordinator.signedInUser?.uid) {
                                Button("Delete", role: .destructive) {
                                    store.deleteProfile(profile.syncUuid)
                                }
                            }
                        }
                    }
                }

                // Create New Profile
                Section {
                    if showCreateForm {
                        TextField("Profile name (e.g. Baby Leo)", text: $newName)
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                ForEach(CadenceTagPalette.swatches) { sw in
                                    Button { newSwatchIdx = sw.index } label: {
                                        Circle()
                                            .fill(sw.color)
                                            .frame(width: 26, height: 26)
                                            .overlay(Circle().stroke(Color.primary, lineWidth: newSwatchIdx == sw.index ? 2.5 : 0))
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 8) {
                                ForEach(RoutineIcons.allChoices.prefix(12)) { ch in
                                    Button { newIcon = ch.key } label: {
                                        Image(systemName: ch.sfSymbol)
                                            .frame(width: 32, height: 32)
                                            .background(newIcon == ch.key ? palette.primaryContainer : palette.sectionSurface, in: Circle())
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                        HStack {
                            Button("Cancel") { showCreateForm = false }
                            Spacer()
                            Button("Create") {
                                store.createProfile(
                                    name: newName,
                                    iconKey: newIcon,
                                    colorArgb: CadenceTagPalette.colorArgb(at: newSwatchIdx)
                                )
                                newName = ""
                                showCreateForm = false
                            }
                            .buttonStyle(.borderedProminent)
                            .disabled(newName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        }
                    } else {
                        Button {
                            showCreateForm = true
                        } label: {
                            Label("New Profile", systemImage: "plus.circle.fill")
                        }
                    }
                }
            }
            .navigationTitle("Profiles")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
            .sheet(item: $sharingTarget) { profile in
                ShareProfileSheet(
                    profile: store.profiles.first(where: { $0.syncUuid == profile.syncUuid }) ?? profile,
                    currentUid: coordinator.signedInUser?.uid,
                    isBusy: shareBusy,
                    errorMessage: shareError,
                    onEnableOrRegenerate: { regen in
                        shareBusy = true
                        shareError = nil
                        Task {
                            let res = await coordinator.enableProfileSharing(profileSyncUuid: profile.syncUuid, regenerateCode: regen)
                            shareBusy = false
                            if case .failure(let err) = res {
                                shareError = err.localizedDescription
                            }
                        }
                    },
                    onLeave: {
                        Task {
                            _ = await coordinator.leaveSharedProfile(profileSyncUuid: profile.syncUuid)
                            sharingTarget = nil
                        }
                    }
                )
            }
            .alert("Leave Shared Profile?", isPresented: Binding(
                get: { leaveTarget != nil },
                set: { if !$0 { leaveTarget = nil } }
            )) {
                Button("Cancel", role: .cancel) { leaveTarget = nil }
                Button("Leave", role: .destructive) {
                    if let target = leaveTarget {
                        Task { _ = await coordinator.leaveSharedProfile(profileSyncUuid: target.syncUuid) }
                    }
                    leaveTarget = nil
                }
            } message: {
                Text("This removes \(leaveTarget?.name ?? "this profile") from your iPhone. The owner's data stays intact.")
            }
        }
    }
}

private struct ShareProfileSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme
    let profile: ProfileModel
    let currentUid: String?
    let isBusy: Bool
    let errorMessage: String?
    let onEnableOrRegenerate: (Bool) -> Void
    let onLeave: () -> Void

    @State private var copied = false

    var body: some View {
        let palette = CadencePalette(colorScheme: colorScheme)
        let isOwner = profile.ownerUid == nil || profile.ownerUid == currentUid

        NavigationStack {
            Form {
                if let errorMessage {
                    Section {
                        Text(errorMessage)
                            .font(.subheadline)
                            .foregroundStyle(.red)
                    }
                }

                if isBusy && profile.inviteCode == nil {
                    Section {
                        HStack(spacing: 12) {
                            ProgressView()
                            Text("Enabling shared workspace...")
                        }
                    }
                } else if let code = profile.inviteCode, !code.isEmpty {
                    Section("Invite Code") {
                        HStack {
                            Text(code)
                                .font(.system(.title2, design: .monospaced).bold())
                                .foregroundStyle(palette.primary)
                            Spacer()
                            Button {
                                UIPasteboard.general.string = code
                                copied = true
                            } label: {
                                Label(copied ? "Copied" : "Copy", systemImage: copied ? "checkmark" : "doc.on.doc")
                            }
                            .buttonStyle(.borderedProminent)
                        }
                        Text("Share this 8-character code with a partner on Android or iPhone so they can join \(profile.name).")
                            .font(.caption)
                            .foregroundStyle(palette.onSurfaceVariant)

                        if isOwner {
                            Button("Regenerate Code") {
                                onEnableOrRegenerate(true)
                            }
                            .disabled(isBusy)
                        }
                    }
                } else {
                    Section {
                        Button("Enable Sharing & Generate Code") {
                            onEnableOrRegenerate(false)
                        }
                        .disabled(isBusy)
                    }
                }

                Section("Collaborators (\(max(1, profile.memberUidsList.count)))") {
                    let members = profile.memberUidsList
                    let names = profile.memberNamesMap
                    if members.isEmpty {
                        Text("You (Owner)").font(.subheadline)
                    } else {
                        ForEach(members, id: \.self) { uid in
                            HStack {
                                Image(systemName: "person.circle.fill")
                                    .foregroundStyle(palette.primary)
                                Text(names[uid] ?? "Member")
                                Spacer()
                                if uid == profile.ownerUid {
                                    Text("Owner")
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(palette.primary)
                                }
                            }
                        }
                    }
                }

                if !isOwner && profile.isShared {
                    Section {
                        Button("Leave Shared Profile", role: .destructive, action: onLeave)
                    }
                }
            }
            .navigationTitle("Share \"\(profile.name)\"")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}
