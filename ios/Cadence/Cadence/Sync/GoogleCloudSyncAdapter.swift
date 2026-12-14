import Foundation
import UIKit

#if canImport(FirebaseCore)
import FirebaseCore
#endif
#if canImport(FirebaseAuth)
import FirebaseAuth
#endif
#if canImport(FirebaseFirestore)
import FirebaseFirestore
#endif
#if canImport(GoogleSignIn)
import GoogleSignIn
#endif

struct GoogleAccountSummary: Equatable, Sendable {
    let uid: String
    let email: String?
    let displayName: String?
}

@MainActor
final class GoogleCloudSyncAdapter {
    static let firestoreDatabaseId = "ai-studio-android-cadence-497afb5e-7bd2-4d5f-ad18-55dd6744702c"

    enum GoogleCloudError: LocalizedError {
        case notConfigured
        case signedOut
        case invalidInput(String)
        case message(String)

        var errorDescription: String? {
            switch self {
            case .notConfigured:
                return "Add GoogleService-Info.plist to the Xcode target (and REVERSED_CLIENT_ID URL scheme) to enable Google Cloud Sync & Shared Profiles."
            case .signedOut:
                return "Sign in with Google to sync or share profiles across devices."
            case .invalidInput(let msg), .message(let msg):
                return msg
            }
        }
    }

    var isFirebaseConfigured: Bool {
#if canImport(FirebaseCore)
        return FirebaseApp.app() != nil
#else
        return false
#endif
    }

    var currentUser: GoogleAccountSummary? {
#if canImport(FirebaseCore) && canImport(FirebaseAuth)
        guard FirebaseApp.app() != nil, let user = Auth.auth().currentUser else { return nil }
        return GoogleAccountSummary(uid: user.uid, email: user.email, displayName: user.displayName)
#else
        return nil
#endif
    }

    var currentAuthorIdentity: AuthorIdentity? {
        guard let user = currentUser else { return nil }
        return AuthorIdentity(uid: user.uid, displayName: resolvedDisplayName(for: user))
    }

    func resolvedDisplayName(for user: GoogleAccountSummary? = nil) -> String {
        let target = user ?? currentUser
        if let explicit = target?.displayName?.trimmingCharacters(in: .whitespacesAndNewlines), !explicit.isEmpty {
            return String(explicit.prefix(60))
        }
        if let email = target?.email, let prefix = email.split(separator: "@").first {
            let trimmed = String(prefix).trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty {
                return String(trimmed.prefix(60))
            }
        }
        return "Member"
    }

    func signIn(from presentingVC: UIViewController) async throws -> GoogleAccountSummary {
#if canImport(FirebaseCore) && canImport(FirebaseAuth) && canImport(GoogleSignIn)
        guard let clientID = FirebaseApp.app()?.options.clientID else {
            throw GoogleCloudError.notConfigured
        }
        GIDSignIn.sharedInstance.configuration = GIDConfiguration(clientID: clientID)
        let result = try await GIDSignIn.sharedInstance.signIn(withPresenting: presentingVC)
        guard let idToken = result.user.idToken?.tokenString else {
            throw GoogleCloudError.message("Missing Google ID token.")
        }
        let accessToken = result.user.accessToken.tokenString
        let credential = GoogleAuthProvider.credential(withIDToken: idToken, accessToken: accessToken)
        let authResult = try await Auth.auth().signIn(with: credential)
        let fbUser = authResult.user
        return GoogleAccountSummary(uid: fbUser.uid, email: fbUser.email, displayName: fbUser.displayName)
#else
        throw GoogleCloudError.notConfigured
#endif
    }

    func signOut() {
#if canImport(FirebaseCore) && canImport(FirebaseAuth)
        if FirebaseApp.app() != nil {
            try? Auth.auth().signOut()
        }
#endif
#if canImport(GoogleSignIn)
        GIDSignIn.sharedInstance.signOut()
#endif
    }

    func observeSharedProfilesSignals() -> AsyncStream<Int64> {
        AsyncStream { continuation in
#if canImport(FirebaseCore) && canImport(FirebaseFirestore) && canImport(FirebaseAuth)
            guard FirebaseApp.app() != nil, let uid = Auth.auth().currentUser?.uid, !uid.isEmpty else {
                continuation.finish()
                return
            }
            let db = Firestore.firestore(database: Self.firestoreDatabaseId)
            let registration = db.collection("sharedProfiles")
                .whereField("memberUids", arrayContains: uid)
                .addSnapshotListener { snapshot, error in
                    if error == nil, let snapshot, !snapshot.metadata.hasPendingWrites {
                        continuation.yield(TimeFormatters.nowMillis)
                    }
                }
            continuation.onTermination = { _ in
                registration.remove()
            }
#else
            continuation.finish()
#endif
        }
    }

    func pullRemoteSnapshot() async throws -> CadenceSyncSnapshot {
#if canImport(FirebaseCore) && canImport(FirebaseFirestore) && canImport(FirebaseAuth)
        guard FirebaseApp.app() != nil else { throw GoogleCloudError.notConfigured }
        guard let uid = Auth.auth().currentUser?.uid, !uid.isEmpty else {
            throw GoogleCloudError.signedOut
        }
        let db = Firestore.firestore(database: Self.firestoreDatabaseId)
        let userDoc = db.collection("users").document(uid)

        var privateProfiles: [SyncProfileRecord] = []
        var sharedProfiles: [SyncProfileRecord] = []
        var tags: [SyncTagRecord] = []
        var routines: [SyncRoutineRecord] = []
        var logs: [SyncEventLogRecord] = []
        var tombstones: [SyncTombstoneRecord] = []

        for doc in try await userDoc.collection("profiles").getDocuments().documents {
            if let parsed = parsePrivateProfileDoc(doc) { privateProfiles.append(parsed) }
        }
        for doc in try await userDoc.collection("tags").getDocuments().documents {
            if let parsed = parseTagDoc(doc) { tags.append(parsed) }
        }
        for doc in try await userDoc.collection("routines").getDocuments().documents {
            if let parsed = parseRoutineDoc(doc) { routines.append(parsed) }
        }
        for doc in try await userDoc.collection("eventLogs").getDocuments().documents {
            if let parsed = parseEventLogDoc(doc) { logs.append(parsed) }
        }
        for doc in try await userDoc.collection("tombstones").getDocuments().documents {
            if let parsed = parseTombstoneDoc(doc) { tombstones.append(parsed) }
        }

        let sharedSnap = try await db.collection("sharedProfiles")
            .whereField("memberUids", arrayContains: uid)
            .getDocuments()
        var sharedUuids = Set<String>()

        for spDoc in sharedSnap.documents {
            guard let parsedProfile = parseSharedProfileDoc(spDoc) else { continue }
            sharedProfiles.append(parsedProfile)
            sharedUuids.insert(parsedProfile.syncUuid)
            let ref = spDoc.reference

            for doc in try await ref.collection("tags").getDocuments().documents {
                if let parsed = parseTagDoc(doc) { tags.append(parsed) }
            }
            for doc in try await ref.collection("routines").getDocuments().documents {
                if let parsed = parseRoutineDoc(doc) { routines.append(parsed) }
            }
            for doc in try await ref.collection("eventLogs").getDocuments().documents {
                if let parsed = parseEventLogDoc(doc) { logs.append(parsed) }
            }
            for doc in try await ref.collection("tombstones").getDocuments().documents {
                if let parsed = parseTombstoneDoc(doc) { tombstones.append(parsed) }
            }
        }

        let mergedProfiles = sharedProfiles + privateProfiles.filter { !sharedUuids.contains($0.syncUuid) }
        return CadenceSyncSnapshot(
            profiles: mergedProfiles,
            tags: tags,
            routines: routines,
            eventLogs: logs,
            tombstones: tombstones
        )
#else
        throw GoogleCloudError.notConfigured
#endif
    }

    func pushMergedSnapshot(
        localSnapshot: CadenceSyncSnapshot,
        remoteSnapshot: CadenceSyncSnapshot
    ) async throws -> Int {
#if canImport(FirebaseCore) && canImport(FirebaseFirestore) && canImport(FirebaseAuth)
        guard FirebaseApp.app() != nil else { throw GoogleCloudError.notConfigured }
        guard let uid = Auth.auth().currentUser?.uid, !uid.isEmpty else {
            throw GoogleCloudError.signedOut
        }
        let displayName = resolvedDisplayName()
        let db = Firestore.firestore(database: Self.firestoreDatabaseId)
        let userDoc = db.collection("users").document(uid)
        var pushedCount = 0

        let sharedProfilesByUuid = Dictionary(
            uniqueKeysWithValues: localSnapshot.profiles.filter(\.isShared).map { ($0.syncUuid, $0) }
        )

        // 1. Profiles
        let remoteProfiles = Dictionary(uniqueKeysWithValues: remoteSnapshot.profiles.map { ($0.syncUuid, $0) })
        for p in localSnapshot.profiles {
            if let remote = remoteProfiles[p.syncUuid], p.updatedAtMillis <= remote.updatedAtMillis {
                continue
            }
            let cleanName = String(p.name.trimmingCharacters(in: .whitespacesAndNewlines).prefix(120)).ifEmpty("Profile")
            let cleanIcon = String(p.iconKey.trimmingCharacters(in: .whitespacesAndNewlines).prefix(64)).ifEmpty("schedule")

            if p.isShared {
                let sharedRef = db.collection("sharedProfiles").document(p.syncUuid)
                let owner = (p.ownerUid?.isEmpty == false) ? p.ownerUid! : uid
                let members = Array(NSOrderedSet(array: p.memberUids + [owner, uid])).compactMap { $0 as? String }.prefix(20).map { $0 }
                var memberNames = p.memberNames
                memberNames[uid] = displayName
                let remoteP = remoteProfiles[p.syncUuid]
                if remoteP == nil || !(remoteP?.isShared ?? false) {
                    // Recreating a missing shared profile: no invite until the owner creates one.
                    var payload: [String: Any] = [
                        "syncUuid": p.syncUuid,
                        "ownerUid": owner,
                        "inviteCode": "",
                        "memberUids": members,
                        "memberNames": memberNames,
                        "name": cleanName,
                        "iconKey": cleanIcon,
                        "colorArgb": p.colorArgb,
                        "createdAtMillis": max(0, p.createdAtMillis),
                        "updatedAtMillis": max(0, p.updatedAtMillis),
                        "createdAt": FieldValue.serverTimestamp(),
                        "updatedAt": FieldValue.serverTimestamp(),
                    ]
                    if let pack = p.packKey?.trimmingCharacters(in: .whitespacesAndNewlines), !pack.isEmpty {
                        payload["packKey"] = String(pack.prefix(64))
                    }
                    try await sharedRef.setData(payload)
                } else {
                    // Members and the invite code are managed by joining, leaving, and the owner's
                    // invite actions. Sending this device's copies here could undo someone else's
                    // join or bring back a used code, so only details and this person's name are sent.
                    var updatePayload: [String: Any] = [
                        "name": cleanName,
                        "iconKey": cleanIcon,
                        "colorArgb": p.colorArgb,
                        "memberNames.\(uid)": displayName,
                        "updatedAtMillis": max(0, p.updatedAtMillis),
                        "updatedAt": FieldValue.serverTimestamp(),
                    ]
                    if let pack = p.packKey?.trimmingCharacters(in: .whitespacesAndNewlines), !pack.isEmpty {
                        updatePayload["packKey"] = String(pack.prefix(64))
                    } else {
                        updatePayload["packKey"] = FieldValue.delete()
                    }
                    try await sharedRef.updateData(updatePayload)
                }
            } else {
                let ref = userDoc.collection("profiles").document(p.syncUuid)
                if remoteProfiles[p.syncUuid] == nil {
                    var payload: [String: Any] = [
                        "userId": uid,
                        "syncUuid": p.syncUuid,
                        "name": cleanName,
                        "iconKey": cleanIcon,
                        "colorArgb": p.colorArgb,
                        "createdAtMillis": max(0, p.createdAtMillis),
                        "updatedAtMillis": max(0, p.updatedAtMillis),
                        "createdAt": FieldValue.serverTimestamp(),
                        "updatedAt": FieldValue.serverTimestamp(),
                    ]
                    if let pack = p.packKey?.trimmingCharacters(in: .whitespacesAndNewlines), !pack.isEmpty {
                        payload["packKey"] = String(pack.prefix(64))
                    }
                    try await ref.setData(payload)
                } else {
                    var updatePayload: [String: Any] = [
                        "name": cleanName,
                        "iconKey": cleanIcon,
                        "colorArgb": p.colorArgb,
                        "updatedAtMillis": max(0, p.updatedAtMillis),
                        "updatedAt": FieldValue.serverTimestamp(),
                    ]
                    if let pack = p.packKey?.trimmingCharacters(in: .whitespacesAndNewlines), !pack.isEmpty {
                        updatePayload["packKey"] = String(pack.prefix(64))
                    } else {
                        updatePayload["packKey"] = FieldValue.delete()
                    }
                    try await ref.updateData(updatePayload)
                }
            }
            pushedCount += 1
        }

        // 2. Tags
        let remoteTags = Dictionary(uniqueKeysWithValues: remoteSnapshot.tags.map { ($0.syncUuid, $0) })
        for t in localSnapshot.tags {
            if let remote = remoteTags[t.syncUuid], t.updatedAtMillis <= remote.updatedAtMillis {
                continue
            }
            let cleanName = String(t.name.trimmingCharacters(in: .whitespacesAndNewlines).prefix(120)).ifEmpty("Tag")
            let cleanIcon = String(t.iconKey.trimmingCharacters(in: .whitespacesAndNewlines).prefix(64)).ifEmpty("label")
            if let sp = sharedProfilesByUuid[t.profileSyncUuid] {
                let ref = db.collection("sharedProfiles").document(sp.syncUuid).collection("tags").document(t.syncUuid)
                let members = Array(NSOrderedSet(array: sp.memberUids + [uid])).compactMap { $0 as? String }.prefix(20).map { $0 }
                if remoteTags[t.syncUuid] == nil {
                    try await ref.setData([
                        "syncUuid": t.syncUuid,
                        "profileSyncUuid": t.profileSyncUuid,
                        "updatedByUid": uid,
                        "memberUids": members,
                        "name": cleanName,
                        "colorArgb": t.colorArgb,
                        "iconKey": cleanIcon,
                        "updatedAtMillis": max(0, t.updatedAtMillis),
                        "createdAt": FieldValue.serverTimestamp(),
                        "updatedAt": FieldValue.serverTimestamp(),
                    ])
                } else {
                    try await ref.updateData([
                        "updatedByUid": uid,
                        "memberUids": members,
                        "name": cleanName,
                        "colorArgb": t.colorArgb,
                        "iconKey": cleanIcon,
                        "updatedAtMillis": max(0, t.updatedAtMillis),
                        "updatedAt": FieldValue.serverTimestamp(),
                    ])
                }
            } else {
                let ref = userDoc.collection("tags").document(t.syncUuid)
                if remoteTags[t.syncUuid] == nil {
                    try await ref.setData([
                        "userId": uid,
                        "syncUuid": t.syncUuid,
                        "profileSyncUuid": t.profileSyncUuid,
                        "name": cleanName,
                        "colorArgb": t.colorArgb,
                        "iconKey": cleanIcon,
                        "updatedAtMillis": max(0, t.updatedAtMillis),
                        "createdAt": FieldValue.serverTimestamp(),
                        "updatedAt": FieldValue.serverTimestamp(),
                    ])
                } else {
                    try await ref.updateData([
                        "profileSyncUuid": t.profileSyncUuid,
                        "name": cleanName,
                        "colorArgb": t.colorArgb,
                        "iconKey": cleanIcon,
                        "updatedAtMillis": max(0, t.updatedAtMillis),
                        "updatedAt": FieldValue.serverTimestamp(),
                    ])
                }
            }
            pushedCount += 1
        }

        // 3. Routines
        let remoteRoutines = Dictionary(uniqueKeysWithValues: remoteSnapshot.routines.map { ($0.syncUuid, $0) })
        for r in localSnapshot.routines {
            if let remote = remoteRoutines[r.syncUuid], r.updatedAtMillis <= remote.updatedAtMillis {
                continue
            }
            let cleanName = String(r.name.trimmingCharacters(in: .whitespacesAndNewlines).prefix(160)).ifEmpty("Routine")
            let cleanIcon = String(r.iconKey.trimmingCharacters(in: .whitespacesAndNewlines).prefix(64)).ifEmpty("schedule")
            let cleanTags = Array(r.tagSyncUuids.prefix(25))
            let sp = sharedProfilesByUuid[r.profileSyncUuid]
            let ref = sp != nil
                ? db.collection("sharedProfiles").document(sp!.syncUuid).collection("routines").document(r.syncUuid)
                : userDoc.collection("routines").document(r.syncUuid)

            if remoteRoutines[r.syncUuid] == nil {
                var payload: [String: Any] = [
                    "syncUuid": r.syncUuid,
                    "profileSyncUuid": r.profileSyncUuid,
                    "name": cleanName,
                    "notes": String(r.notes.prefix(2000)),
                    "iconKey": cleanIcon,
                    "colorArgb": r.colorArgb,
                    "ruleType": r.ruleType,
                    "intervalMinutes": min(max(1, r.intervalMinutes), 525_600),
                    "loopWindowStartMinutes": min(max(0, r.loopWindowStartMinutes), 1439),
                    "loopWindowEndMinutes": min(max(0, r.loopWindowEndMinutes), 1439),
                    "dependencyDelayMinutes": min(max(0, r.dependencyDelayMinutes), 525_600),
                    "reminderEnabled": r.reminderEnabled,
                    "alertQuality": r.alertQuality,
                    "reminderOffsetMinutes": min(max(0, r.reminderOffsetMinutes), 1440),
                    "customReminderText": String(r.customReminderText.prefix(500)),
                    "active": r.isActive,
                    "tagSyncUuids": cleanTags,
                    "createdAtMillis": max(0, r.createdAtMillis),
                    "updatedAtMillis": max(0, r.updatedAtMillis),
                    "createdAt": FieldValue.serverTimestamp(),
                    "updatedAt": FieldValue.serverTimestamp(),
                ]
                if let sp {
                    payload["updatedByUid"] = uid
                    payload["memberUids"] = Array(NSOrderedSet(array: sp.memberUids + [uid])).compactMap { $0 as? String }.prefix(20).map { $0 }
                } else {
                    payload["userId"] = uid
                }
                if let dep = r.dependsOnSyncUuid, !dep.isEmpty { payload["dependsOnSyncUuid"] = dep }
                if let nextDue = r.nextDueAtMillis { payload["nextDueAtMillis"] = nextDue }
                if let lastLogged = r.lastLoggedAtMillis { payload["lastLoggedAtMillis"] = lastLogged }
                if let snoozed = r.snoozedUntilMillis { payload["snoozedUntilMillis"] = snoozed }
                // Only SET_TIMES routines carry the key, so other routines still sync under older rules.
                if r.ruleType == ScheduleRuleType.setTimes.rawValue, let setTimes = r.setTimes {
                    payload["setTimes"] = setTimes.toDictionary()
                }
                try await ref.setData(payload)
            } else {
                var updatePayload: [String: Any] = [
                    "name": cleanName,
                    "notes": String(r.notes.prefix(2000)),
                    "iconKey": cleanIcon,
                    "colorArgb": r.colorArgb,
                    "ruleType": r.ruleType,
                    "intervalMinutes": min(max(1, r.intervalMinutes), 525_600),
                    "loopWindowStartMinutes": min(max(0, r.loopWindowStartMinutes), 1439),
                    "loopWindowEndMinutes": min(max(0, r.loopWindowEndMinutes), 1439),
                    "dependencyDelayMinutes": min(max(0, r.dependencyDelayMinutes), 525_600),
                    "reminderEnabled": r.reminderEnabled,
                    "alertQuality": r.alertQuality,
                    "reminderOffsetMinutes": min(max(0, r.reminderOffsetMinutes), 1440),
                    "customReminderText": String(r.customReminderText.prefix(500)),
                    "active": r.isActive,
                    "tagSyncUuids": cleanTags,
                    "updatedAtMillis": max(0, r.updatedAtMillis),
                    "updatedAt": FieldValue.serverTimestamp(),
                    "dependsOnSyncUuid": (r.dependsOnSyncUuid?.isEmpty == false) ? (r.dependsOnSyncUuid! as Any) : FieldValue.delete(),
                    "nextDueAtMillis": r.nextDueAtMillis.map { $0 as Any } ?? FieldValue.delete(),
                    "lastLoggedAtMillis": r.lastLoggedAtMillis.map { $0 as Any } ?? FieldValue.delete(),
                    "snoozedUntilMillis": r.snoozedUntilMillis.map { $0 as Any } ?? FieldValue.delete(),
                ]
                if let sp {
                    updatePayload["updatedByUid"] = uid
                    updatePayload["memberUids"] = Array(NSOrderedSet(array: sp.memberUids + [uid])).compactMap { $0 as? String }.prefix(20).map { $0 }
                } else {
                    updatePayload["profileSyncUuid"] = r.profileSyncUuid
                }
                if r.ruleType == ScheduleRuleType.setTimes.rawValue, let setTimes = r.setTimes {
                    updatePayload["setTimes"] = setTimes.toDictionary()
                }
                try await ref.updateData(updatePayload)
            }
            pushedCount += 1
        }

        // 4. Event Logs
        let remoteLogs = Dictionary(uniqueKeysWithValues: remoteSnapshot.eventLogs.map { ($0.syncUuid, $0) })
        for l in localSnapshot.eventLogs {
            if let remote = remoteLogs[l.syncUuid], l.updatedAtMillis <= remote.updatedAtMillis {
                continue
            }
            let cleanName = String(l.routineNameSnapshot.trimmingCharacters(in: .whitespacesAndNewlines).prefix(160)).ifEmpty("Routine")
            let cleanIcon = String(l.routineIconSnapshot.trimmingCharacters(in: .whitespacesAndNewlines).prefix(64)).ifEmpty("schedule")
            let sp = sharedProfilesByUuid[l.profileSyncUuid]
            let ref = sp != nil
                ? db.collection("sharedProfiles").document(sp!.syncUuid).collection("eventLogs").document(l.syncUuid)
                : userDoc.collection("eventLogs").document(l.syncUuid)

            let existingRemote = remoteLogs[l.syncUuid]
            if existingRemote == nil {
                var payload: [String: Any] = [
                    "syncUuid": l.syncUuid,
                    "profileSyncUuid": l.profileSyncUuid,
                    "routineNameSnapshot": cleanName,
                    "routineIconSnapshot": cleanIcon,
                    "routineColorArgb": l.routineColorArgb,
                    "loggedAtMillis": max(0, l.loggedAtMillis),
                    "triggeredDownstreamNames": String(l.triggeredDownstreamNames.prefix(1000)),
                    "tagSyncUuidsCsv": String(l.tagSyncUuidsCsv.prefix(2000)),
                    "note": String(l.note.prefix(2000)),
                    "updatedAtMillis": max(0, l.updatedAtMillis),
                    "createdAt": FieldValue.serverTimestamp(),
                    "updatedAt": FieldValue.serverTimestamp(),
                ]
                if let sp {
                    payload["memberUids"] = Array(NSOrderedSet(array: sp.memberUids + [uid])).compactMap { $0 as? String }.prefix(20).map { $0 }
                    payload["loggedByUid"] = uid
                    payload["loggedByName"] = (l.loggedByName?.isEmpty == false) ? String(l.loggedByName!.prefix(120)) : displayName
                } else {
                    payload["userId"] = uid
                    if let authorUid = l.loggedByUid, !authorUid.isEmpty { payload["loggedByUid"] = authorUid }
                    if let authorName = l.loggedByName, !authorName.isEmpty { payload["loggedByName"] = String(authorName.prefix(120)) }
                }
                if let ru = l.routineSyncUuid, !ru.isEmpty { payload["routineSyncUuid"] = ru }
                if let el = l.elapsedSincePreviousMillis { payload["elapsedSincePreviousMillis"] = max(0, el) }
                if let trig = l.triggeredByRoutineName, !trig.isEmpty { payload["triggeredByRoutineName"] = String(trig.prefix(160)) }
                try await ref.setData(payload)
            } else {
                var updatePayload: [String: Any] = [
                    "routineNameSnapshot": cleanName,
                    "routineIconSnapshot": cleanIcon,
                    "routineColorArgb": l.routineColorArgb,
                    "loggedAtMillis": max(0, l.loggedAtMillis),
                    "triggeredDownstreamNames": String(l.triggeredDownstreamNames.prefix(1000)),
                    "tagSyncUuidsCsv": String(l.tagSyncUuidsCsv.prefix(2000)),
                    "note": String(l.note.prefix(2000)),
                    "updatedAtMillis": max(0, l.updatedAtMillis),
                    "updatedAt": FieldValue.serverTimestamp(),
                    "routineSyncUuid": (l.routineSyncUuid?.isEmpty == false) ? (l.routineSyncUuid! as Any) : FieldValue.delete(),
                    "elapsedSincePreviousMillis": l.elapsedSincePreviousMillis.map { max(0, $0) as Any } ?? FieldValue.delete(),
                    "triggeredByRoutineName": (l.triggeredByRoutineName?.isEmpty == false) ? (String(l.triggeredByRoutineName!.prefix(160)) as Any) : FieldValue.delete(),
                    "loggedByName": (l.loggedByName?.isEmpty == false) ? (String(l.loggedByName!.prefix(120)) as Any) : FieldValue.delete(),
                ]
                if let sp {
                    updatePayload["memberUids"] = Array(NSOrderedSet(array: sp.memberUids + [uid])).compactMap { $0 as? String }.prefix(20).map { $0 }
                } else {
                    updatePayload["profileSyncUuid"] = l.profileSyncUuid
                    updatePayload["loggedByUid"] = (l.loggedByUid?.isEmpty == false) ? (l.loggedByUid! as Any) : FieldValue.delete()
                }
                try await ref.updateData(updatePayload)
            }
            pushedCount += 1
        }

        // 5. Tombstones
        let remoteTombstones = Dictionary(uniqueKeysWithValues: remoteSnapshot.tombstones.map { ($0.syncUuid, $0) })
        let localTagProfile = Dictionary(uniqueKeysWithValues: localSnapshot.tags.map { ($0.syncUuid, $0.profileSyncUuid) })
        let localRoutineProfile = Dictionary(uniqueKeysWithValues: localSnapshot.routines.map { ($0.syncUuid, $0.profileSyncUuid) })
        let localLogProfile = Dictionary(uniqueKeysWithValues: localSnapshot.eventLogs.map { ($0.syncUuid, $0.profileSyncUuid) })
        let remoteTagProfile = Dictionary(uniqueKeysWithValues: remoteSnapshot.tags.map { ($0.syncUuid, $0.profileSyncUuid) })
        let remoteRoutineProfile = Dictionary(uniqueKeysWithValues: remoteSnapshot.routines.map { ($0.syncUuid, $0.profileSyncUuid) })
        let remoteLogProfile = Dictionary(uniqueKeysWithValues: remoteSnapshot.eventLogs.map { ($0.syncUuid, $0.profileSyncUuid) })

        for tomb in localSnapshot.tombstones {
            if let existing = remoteTombstones[tomb.syncUuid], tomb.deletedAtMillis <= existing.deletedAtMillis {
                continue
            }
            let targetProfileUuid: String? = switch tomb.entityType {
            case SyncEntityType.tag.rawValue: localTagProfile[tomb.syncUuid] ?? remoteTagProfile[tomb.syncUuid]
            case SyncEntityType.routine.rawValue: localRoutineProfile[tomb.syncUuid] ?? remoteRoutineProfile[tomb.syncUuid]
            case SyncEntityType.eventLog.rawValue: localLogProfile[tomb.syncUuid] ?? remoteLogProfile[tomb.syncUuid]
            default: nil
            }
            let sharedProfile = targetProfileUuid.flatMap { sharedProfilesByUuid[$0] }
            let colName: String = switch tomb.entityType {
            case SyncEntityType.profile.rawValue: "profiles"
            case SyncEntityType.tag.rawValue: "tags"
            case SyncEntityType.routine.rawValue: "routines"
            default: "eventLogs"
            }

            if let sharedProfile, tomb.entityType != SyncEntityType.profile.rawValue {
                let sharedDoc = db.collection("sharedProfiles").document(sharedProfile.syncUuid)
                let tombRef = sharedDoc.collection("tombstones").document(tomb.syncUuid)
                let members = Array(NSOrderedSet(array: sharedProfile.memberUids + [uid])).compactMap { $0 as? String }.prefix(20).map { $0 }
                if remoteTombstones[tomb.syncUuid] == nil {
                    try await tombRef.setData([
                        "syncUuid": tomb.syncUuid,
                        "entityType": tomb.entityType,
                        "deletedByUid": uid,
                        "memberUids": members,
                        "deletedAtMillis": max(0, tomb.deletedAtMillis),
                        "createdAt": FieldValue.serverTimestamp(),
                        "updatedAt": FieldValue.serverTimestamp(),
                    ])
                } else {
                    try await tombRef.updateData([
                        "deletedByUid": uid,
                        "memberUids": members,
                        "deletedAtMillis": max(0, tomb.deletedAtMillis),
                        "updatedAt": FieldValue.serverTimestamp(),
                    ])
                }
                try? await sharedDoc.collection(colName).document(tomb.syncUuid).delete()
            } else {
                let ref = userDoc.collection("tombstones").document(tomb.syncUuid)
                if remoteTombstones[tomb.syncUuid] == nil {
                    try await ref.setData([
                        "userId": uid,
                        "syncUuid": tomb.syncUuid,
                        "entityType": tomb.entityType,
                        "deletedAtMillis": max(0, tomb.deletedAtMillis),
                        "createdAt": FieldValue.serverTimestamp(),
                        "updatedAt": FieldValue.serverTimestamp(),
                    ])
                } else {
                    try await ref.updateData([
                        "deletedAtMillis": max(0, tomb.deletedAtMillis),
                        "updatedAt": FieldValue.serverTimestamp(),
                    ])
                }
                if tomb.entityType == SyncEntityType.profile.rawValue,
                   let remoteShared = remoteProfiles[tomb.syncUuid],
                   remoteShared.isShared,
                   remoteShared.ownerUid == uid {
                    if let code = remoteShared.inviteCode {
                        try? await db.collection("profileInvites").document(code).delete()
                    }
                    try? await db.collection("sharedProfiles").document(tomb.syncUuid).delete()
                } else {
                    try? await userDoc.collection(colName).document(tomb.syncUuid).delete()
                }
            }
            pushedCount += 1
        }

        if pushedCount > 0 && !sharedProfilesByUuid.isEmpty {
            for spUuid in sharedProfilesByUuid.keys {
                let touched = localSnapshot.tags.contains { $0.profileSyncUuid == spUuid } ||
                    localSnapshot.routines.contains { $0.profileSyncUuid == spUuid } ||
                    localSnapshot.eventLogs.contains { $0.profileSyncUuid == spUuid }
                if touched {
                    try? await db.collection("sharedProfiles").document(spUuid).updateData([
                        "updatedAt": FieldValue.serverTimestamp()
                    ])
                }
            }
        }

        return pushedCount
#else
        throw GoogleCloudError.notConfigured
#endif
    }

    func enableSharingForProfile(
        profile: SyncProfileRecord,
        localSnapshot: CadenceSyncSnapshot,
        regenerateCode: Bool = false
    ) async throws -> SyncProfileRecord {
#if canImport(FirebaseCore) && canImport(FirebaseFirestore) && canImport(FirebaseAuth)
        guard FirebaseApp.app() != nil else { throw GoogleCloudError.notConfigured }
        guard let uid = Auth.auth().currentUser?.uid, !uid.isEmpty else {
            throw GoogleCloudError.signedOut
        }
        let displayName = resolvedDisplayName()
        let now = TimeFormatters.nowMillis
        let db = Firestore.firestore(database: Self.firestoreDatabaseId)

        let cleanName = String(profile.name.trimmingCharacters(in: .whitespacesAndNewlines).prefix(120)).ifEmpty("Shared Profile")
        let cleanIcon = String(profile.iconKey.trimmingCharacters(in: .whitespacesAndNewlines).prefix(64)).ifEmpty("schedule")
        let packKey = profile.packKey?.trimmingCharacters(in: .whitespacesAndNewlines).prefix(64).description
        let nextUpdatedMillis = max(profile.updatedAtMillis, now)

        let sharedRef = db.collection("sharedProfiles").document(profile.syncUuid)
        let existingDoc = try await sharedRef.getDocument()
        let existing = existingDoc.exists ? parseSharedProfileDoc(existingDoc) : nil
        let ownerUid = [existing?.ownerUid, profile.ownerUid, uid]
            .compactMap { $0 }
            .first { !$0.isEmpty } ?? uid
        let isOwner = ownerUid == uid

        // Keep the current code while it still works; otherwise (or when asked) issue a new one.
        let currentCode = InviteCodes.normalize(existing?.inviteCode)
        let currentStillValid = currentCode != nil && (existing?.inviteExpiresAtMillis ?? 0) > now
        let issueNewCode = isOwner && (regenerateCode || !currentStillValid)
        let code = issueNewCode ? InviteCodes.generate() : currentCode
        let expiresAtMillis = issueNewCode ? now + InviteCodes.lifetimeMillis : existing?.inviteExpiresAtMillis

        let memberUids = (existing?.memberUids.isEmpty == false)
            ? existing!.memberUids
            : Array(NSOrderedSet(array: [ownerUid, uid])).compactMap { $0 as? String }
        var memberNames = existing?.memberNames ?? [:]
        memberNames[uid] = displayName

        if existing == nil {
            var payload: [String: Any] = [
                "syncUuid": profile.syncUuid,
                "ownerUid": ownerUid,
                "inviteCode": code ?? "",
                "memberUids": memberUids,
                "memberNames": memberNames,
                "name": cleanName,
                "iconKey": cleanIcon,
                "colorArgb": profile.colorArgb,
                "createdAtMillis": max(0, profile.createdAtMillis),
                "updatedAtMillis": nextUpdatedMillis,
                "createdAt": FieldValue.serverTimestamp(),
                "updatedAt": FieldValue.serverTimestamp(),
            ]
            if let expiresAtMillis { payload["inviteExpiresAtMillis"] = expiresAtMillis }
            if let packKey, !packKey.isEmpty { payload["packKey"] = packKey }
            try await sharedRef.setData(payload)
        } else if isOwner {
            // Members aren't sent: joins happen on the server and this copy may be out of date.
            var updatePayload: [String: Any] = [
                "name": cleanName,
                "iconKey": cleanIcon,
                "colorArgb": profile.colorArgb,
                "inviteCode": code ?? "",
                "inviteExpiresAtMillis": expiresAtMillis.map { $0 as Any } ?? FieldValue.delete(),
                "memberNames.\(uid)": displayName,
                "updatedAtMillis": nextUpdatedMillis,
                "updatedAt": FieldValue.serverTimestamp(),
            ]
            if let packKey, !packKey.isEmpty {
                updatePayload["packKey"] = packKey
            } else {
                updatePayload["packKey"] = FieldValue.delete()
            }
            try await sharedRef.updateData(updatePayload)
        }

        if issueNewCode, let code {
            if let old = currentCode, old != code {
                // Already gone, or a pre-keycard invite: it can't be used either way.
                try? await db.collection("profileInvites").document(old).delete()
            }
            try await db.collection("profileInvites").document(code).setData([
                "inviteCode": code,
                "profileSyncUuid": profile.syncUuid,
                "profileName": cleanName,
                "ownerUid": ownerUid,
                "ownerName": displayName,
                "expiresAt": Timestamp(date: Date(timeIntervalSince1970: TimeInterval(now + InviteCodes.lifetimeMillis) / 1000)),
                "createdAt": FieldValue.serverTimestamp(),
                "updatedAt": FieldValue.serverTimestamp(),
            ])
        }

        var updatedRecord = profile
        updatedRecord.isShared = true
        updatedRecord.ownerUid = ownerUid
        updatedRecord.inviteCode = isOwner ? code : existing?.inviteCode
        updatedRecord.inviteExpiresAtMillis = isOwner ? expiresAtMillis : existing?.inviteExpiresAtMillis
        updatedRecord.memberUids = memberUids
        updatedRecord.memberNames = memberNames
        updatedRecord.updatedAtMillis = nextUpdatedMillis

        let profileOnlyLocal = CadenceSyncSnapshot(
            profiles: [updatedRecord],
            tags: localSnapshot.tags.filter { $0.profileSyncUuid == profile.syncUuid },
            routines: localSnapshot.routines.filter { $0.profileSyncUuid == profile.syncUuid },
            eventLogs: localSnapshot.eventLogs.filter { $0.profileSyncUuid == profile.syncUuid }
        )
        _ = try await pushMergedSnapshot(
            localSnapshot: profileOnlyLocal,
            remoteSnapshot: CadenceSyncSnapshot(profiles: [updatedRecord])
        )

        try? await db.collection("users").document(uid)
            .collection("profiles").document(profile.syncUuid).delete()

        return updatedRecord
#else
        throw GoogleCloudError.notConfigured
#endif
    }

    func joinSharedProfileByCode(_ rawCode: String) async throws -> SyncProfileRecord {
#if canImport(FirebaseCore) && canImport(FirebaseFirestore) && canImport(FirebaseAuth)
        guard FirebaseApp.app() != nil else { throw GoogleCloudError.notConfigured }
        guard let uid = Auth.auth().currentUser?.uid, !uid.isEmpty else {
            throw GoogleCloudError.signedOut
        }
        let displayName = resolvedDisplayName()
        let code: String
        switch InviteCodes.parse(rawCode) {
        case .valid(let parsed): code = parsed
        case .wrongLength: throw GoogleCloudError.invalidInput(InviteCodes.lengthMessage)
        case .typo: throw GoogleCloudError.invalidInput(InviteCodes.typoMessage)
        }
        let db = Firestore.firestore(database: Self.firestoreDatabaseId)
        let inviteRef = db.collection("profileInvites").document(code)
        let invite = try await inviteRef.getDocument()
        guard invite.exists else {
            throw GoogleCloudError.invalidInput("This code isn’t active. It may have been replaced by a newer one, so ask for a new code.")
        }
        if let usedBy = invite.get("usedByUid") as? String {
            throw GoogleCloudError.invalidInput(
                usedBy == uid ? "You’ve already joined with this code." : "This code has already been used. Ask for a new one."
            )
        }
        let expiresAt = (invite.get("expiresAt") as? Timestamp)?.dateValue() ?? .distantPast
        guard expiresAt > Date() else {
            throw GoogleCloudError.invalidInput("This code has expired. Ask for a new one.")
        }
        guard let profileSyncUuid = invite.get("profileSyncUuid") as? String, !profileSyncUuid.isEmpty else {
            throw GoogleCloudError.invalidInput("This invite is missing its profile. Ask for a new code.")
        }

        // Add yourself and use the code up in one write: the rules require both together.
        let sharedRef = db.collection("sharedProfiles").document(profileSyncUuid)
        let batch = db.batch()
        batch.updateData([
            FieldPath(["memberUids"]): FieldValue.arrayUnion([uid]),
            FieldPath(["memberNames", uid]): displayName,
            FieldPath(["inviteCode"]): "",
            FieldPath(["updatedAt"]): FieldValue.serverTimestamp(),
        ], forDocument: sharedRef)
        batch.updateData([
            "usedByUid": uid,
            "usedAt": FieldValue.serverTimestamp(),
            "updatedAt": FieldValue.serverTimestamp(),
        ], forDocument: inviteRef)
        do {
            try await batch.commit()
        } catch let error as FirestoreErrorCode where error.code == .permissionDenied {
            throw GoogleCloudError.invalidInput("This code can’t be used anymore. Ask for a new one.")
        }

        let sharedSnap = try await sharedRef.getDocument()
        guard sharedSnap.exists, let parsed = parseSharedProfileDoc(sharedSnap) else {
            throw GoogleCloudError.message("Joined, but the shared profile couldn’t be read yet. Try syncing again.")
        }
        return parsed
#else
        throw GoogleCloudError.notConfigured
#endif
    }

    func leaveSharedProfile(profileSyncUuid: String) async throws {
#if canImport(FirebaseCore) && canImport(FirebaseFirestore) && canImport(FirebaseAuth)
        guard FirebaseApp.app() != nil else { return }
        guard let uid = Auth.auth().currentUser?.uid, !uid.isEmpty else { return }
        let db = Firestore.firestore(database: Self.firestoreDatabaseId)
        let sharedRef = db.collection("sharedProfiles").document(profileSyncUuid)
        let snap = try await sharedRef.getDocument()
        guard snap.exists, let parsed = parseSharedProfileDoc(snap),
              parsed.ownerUid != uid,
              parsed.memberUids.contains(uid) else {
            return
        }
        let remainingMembers = parsed.memberUids.filter { $0 != uid }
        let remainingNames = parsed.memberNames.filter { $0.key != uid }
        try await sharedRef.updateData([
            "memberUids": remainingMembers,
            "memberNames": remainingNames,
            "updatedAt": FieldValue.serverTimestamp(),
        ])
#endif
    }

#if canImport(FirebaseFirestore)
    private func parsePrivateProfileDoc(_ doc: DocumentSnapshot) -> SyncProfileRecord? {
        guard let name = doc.get("name") as? String else { return nil }
        let syncUuid = (doc.get("syncUuid") as? String) ?? doc.documentID
        return SyncProfileRecord(
            syncUuid: syncUuid,
            name: name,
            iconKey: (doc.get("iconKey") as? String) ?? "schedule",
            colorArgb: int64Field(doc.get("colorArgb")) ?? CadenceTagPalette.colorArgb(at: 0),
            packKey: doc.get("packKey") as? String,
            createdAtMillis: int64Field(doc.get("createdAtMillis")) ?? 0,
            updatedAtMillis: int64Field(doc.get("updatedAtMillis")) ?? 0,
            isShared: false
        )
    }

    private func parseSharedProfileDoc(_ doc: DocumentSnapshot) -> SyncProfileRecord? {
        guard let name = doc.get("name") as? String else { return nil }
        let syncUuid = (doc.get("syncUuid") as? String) ?? doc.documentID
        let memberUids = (doc.get("memberUids") as? [String]) ?? []
        let memberNames = (doc.get("memberNames") as? [String: String]) ?? [:]
        return SyncProfileRecord(
            syncUuid: syncUuid,
            name: name,
            iconKey: (doc.get("iconKey") as? String) ?? "schedule",
            colorArgb: int64Field(doc.get("colorArgb")) ?? CadenceTagPalette.colorArgb(at: 0),
            packKey: doc.get("packKey") as? String,
            createdAtMillis: int64Field(doc.get("createdAtMillis")) ?? 0,
            updatedAtMillis: int64Field(doc.get("updatedAtMillis")) ?? 0,
            isShared: true,
            ownerUid: doc.get("ownerUid") as? String,
            inviteCode: (doc.get("inviteCode") as? String).flatMap { $0.isEmpty ? nil : $0 },
            inviteExpiresAtMillis: int64Field(doc.get("inviteExpiresAtMillis")),
            memberUids: memberUids,
            memberNames: memberNames
        )
    }

    private func parseTagDoc(_ doc: DocumentSnapshot) -> SyncTagRecord? {
        guard let profileSyncUuid = doc.get("profileSyncUuid") as? String,
              let name = doc.get("name") as? String else { return nil }
        return SyncTagRecord(
            syncUuid: (doc.get("syncUuid") as? String) ?? doc.documentID,
            profileSyncUuid: profileSyncUuid,
            name: name,
            colorArgb: int64Field(doc.get("colorArgb")) ?? CadenceTagPalette.colorArgb(at: 0),
            iconKey: (doc.get("iconKey") as? String) ?? "label",
            updatedAtMillis: int64Field(doc.get("updatedAtMillis")) ?? 0
        )
    }

    private func parseRoutineDoc(_ doc: DocumentSnapshot) -> SyncRoutineRecord? {
        guard let profileSyncUuid = doc.get("profileSyncUuid") as? String,
              let name = doc.get("name") as? String else { return nil }
        let setTimes = SetTimesSchedule.sanitize(doc.get("setTimes"))
        var ruleType = (doc.get("ruleType") as? String) ?? ScheduleRuleType.afterCompletion.rawValue
        // A rule we can't run without its schedule falls back to On-Demand.
        if ruleType == ScheduleRuleType.setTimes.rawValue && setTimes == nil {
            ruleType = ScheduleRuleType.manualOnly.rawValue
        }
        return SyncRoutineRecord(
            syncUuid: (doc.get("syncUuid") as? String) ?? doc.documentID,
            profileSyncUuid: profileSyncUuid,
            name: name,
            notes: (doc.get("notes") as? String) ?? "",
            iconKey: (doc.get("iconKey") as? String) ?? "schedule",
            colorArgb: int64Field(doc.get("colorArgb")) ?? CadenceTagPalette.colorArgb(at: 0),
            ruleType: ruleType,
            intervalMinutes: (doc.get("intervalMinutes") as? Int) ?? 180,
            loopWindowStartMinutes: (doc.get("loopWindowStartMinutes") as? Int) ?? 7 * 60,
            loopWindowEndMinutes: (doc.get("loopWindowEndMinutes") as? Int) ?? 21 * 60,
            dependsOnSyncUuid: doc.get("dependsOnSyncUuid") as? String,
            dependencyDelayMinutes: (doc.get("dependencyDelayMinutes") as? Int) ?? 0,
            reminderEnabled: (doc.get("reminderEnabled") as? Bool) ?? true,
            alertQuality: (doc.get("alertQuality") as? String) ?? AlertQuality.standardNotification.rawValue,
            reminderOffsetMinutes: (doc.get("reminderOffsetMinutes") as? Int) ?? 0,
            customReminderText: (doc.get("customReminderText") as? String) ?? "",
            isActive: (doc.get("active") as? Bool) ?? true,
            nextDueAtMillis: int64Field(doc.get("nextDueAtMillis")),
            lastLoggedAtMillis: int64Field(doc.get("lastLoggedAtMillis")),
            snoozedUntilMillis: int64Field(doc.get("snoozedUntilMillis")),
            tagSyncUuids: (doc.get("tagSyncUuids") as? [String]) ?? [],
            createdAtMillis: int64Field(doc.get("createdAtMillis")) ?? 0,
            updatedAtMillis: int64Field(doc.get("updatedAtMillis")) ?? 0,
            setTimes: setTimes
        )
    }

    private func parseEventLogDoc(_ doc: DocumentSnapshot) -> SyncEventLogRecord? {
        guard let profileSyncUuid = doc.get("profileSyncUuid") as? String,
              let routineName = doc.get("routineNameSnapshot") as? String else { return nil }
        return SyncEventLogRecord(
            syncUuid: (doc.get("syncUuid") as? String) ?? doc.documentID,
            profileSyncUuid: profileSyncUuid,
            routineSyncUuid: doc.get("routineSyncUuid") as? String,
            routineNameSnapshot: routineName,
            routineIconSnapshot: (doc.get("routineIconSnapshot") as? String) ?? "schedule",
            routineColorArgb: int64Field(doc.get("routineColorArgb")) ?? CadenceTagPalette.colorArgb(at: 0),
            loggedAtMillis: int64Field(doc.get("loggedAtMillis")) ?? 0,
            elapsedSincePreviousMillis: int64Field(doc.get("elapsedSincePreviousMillis")),
            triggeredByRoutineName: doc.get("triggeredByRoutineName") as? String,
            triggeredDownstreamNames: (doc.get("triggeredDownstreamNames") as? String) ?? "",
            tagSyncUuidsCsv: (doc.get("tagSyncUuidsCsv") as? String) ?? "",
            note: (doc.get("note") as? String) ?? "",
            loggedByUid: doc.get("loggedByUid") as? String,
            loggedByName: doc.get("loggedByName") as? String,
            updatedAtMillis: int64Field(doc.get("updatedAtMillis")) ?? 0
        )
    }

    private func parseTombstoneDoc(_ doc: DocumentSnapshot) -> SyncTombstoneRecord? {
        guard let entityType = doc.get("entityType") as? String else { return nil }
        return SyncTombstoneRecord(
            syncUuid: (doc.get("syncUuid") as? String) ?? doc.documentID,
            entityType: entityType,
            deletedAtMillis: int64Field(doc.get("deletedAtMillis")) ?? 0
        )
    }

    private func int64Field(_ value: Any?) -> Int64? {
        if let v = value as? Int64 { return v }
        if let v = value as? Int { return Int64(v) }
        if let v = value as? NSNumber { return v.int64Value }
        return nil
    }
#endif
}

private extension String {
    func ifEmpty(_ fallback: String) -> String {
        isEmpty ? fallback : self
    }
}
