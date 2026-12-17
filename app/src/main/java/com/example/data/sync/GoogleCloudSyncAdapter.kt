package com.example.data.sync

import com.example.domain.engine.SetTimesSchedule
import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.R
import com.example.data.local.entity.AlertQuality
import com.example.data.local.entity.ScheduleRuleType
import com.example.data.local.entity.SyncEntityType
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.Timestamp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?,
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = try {
        Firebase.auth.currentUser
    } catch (_: Exception) {
        null
    }

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

internal fun safeCurrentFirebaseUser(): FirebaseUser? = try {
    Firebase.auth.currentUser
} catch (_: Exception) {
    null
}

internal fun safeFirebaseAuthStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val auth = try {
        Firebase.auth
    } catch (_: Exception) {
        trySend(null)
        awaitClose { }
        return@callbackFlow
    }
    trySend(auth.currentUser)
    val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        trySend(firebaseAuth.currentUser)
    }
    auth.addAuthStateListener(listener)
    awaitClose { auth.removeAuthStateListener(listener) }
}

object GoogleAuthHelper {

    /**
     * The OAuth web client ID generated from google-services.json. Looked up at runtime so the app
     * still builds without that file (CI, forks); Google sign-in then reports it as unconfigured.
     */
    @android.annotation.SuppressLint("DiscouragedApi")
    private fun webClientId(context: Context): String? {
        val id = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        return if (id == 0) null else context.getString(id).takeIf { it.isNotBlank() }
    }

    /** False for builds made without google-services.json, where Google sign-in can't work. */
    fun isConfigured(context: Context): Boolean = webClientId(context) != null

    const val NOT_CONFIGURED_MESSAGE =
        "Google sign-in isn't set up in this version of Cadence. Use Synced Folder, WebDAV, or backups instead."

    fun attemptAutoSignIn(
        context: Context,
        credentialManager: CredentialManager,
        onAuthSuccess: () -> Unit,
        onUnauthenticated: () -> Unit,
        scope: CoroutineScope,
    ) {
        val currentUser = safeCurrentFirebaseUser()
        if (currentUser != null) {
            onAuthSuccess()
            return
        }
        val clientId = webClientId(context) ?: run {
            onUnauthenticated()
            return
        }
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()
        scope.launch {
            try {
                val cred = credentialManager.getCredential(context, request).credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                    onAuthSuccess()
                } else {
                    onUnauthenticated()
                }
            } catch (_: Exception) {
                onUnauthenticated()
            }
        }
    }

    fun onGoogleSignInClicked(
        context: Context,
        credentialManager: CredentialManager,
        onAuthSuccess: () -> Unit,
        onAuthError: (String) -> Unit,
        scope: CoroutineScope,
        onAuthCancelled: () -> Unit = {},
    ) {
        val clientId = webClientId(context) ?: run {
            onAuthError(NOT_CONFIGURED_MESSAGE)
            return
        }
        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()
        scope.launch {
            try {
                val activityContext = context as? Activity
                if (activityContext == null) {
                    onAuthError("Google Sign-In requires an active screen")
                    return@launch
                }
                val cred = credentialManager.getCredential(activityContext, request).credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                    onAuthSuccess()
                } else {
                    onAuthError("Unexpected credential type returned by Google Sign-In")
                }
            } catch (e: GetCredentialCancellationException) {
                Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
                onAuthCancelled()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("Auth", "Google Sign-In failed", e)
                onAuthError(e.localizedMessage ?: "Google Sign-In failed")
            }
        }
    }

    suspend fun signOutSuspend(credentialManager: CredentialManager) {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                try {
                    Firebase.auth.signOut()
                } catch (_: Exception) {
                }
            }
        }
    }
}

data class AuthorIdentity(
    val uid: String,
    val displayName: String,
)

class GoogleCloudSyncAdapter(
    private val dbProvider: () -> FirebaseFirestore,
    private val authProvider: () -> FirebaseAuth = { Firebase.auth },
) {
    constructor(db: FirebaseFirestore, auth: FirebaseAuth = Firebase.auth) : this(
        dbProvider = { db },
        authProvider = { auth },
    )

    constructor(context: Context) : this(
        dbProvider = {
            FirebaseFirestore.getInstance(
                context.applicationContext.getString(R.string.firestore_database_id),
            )
        },
        authProvider = { Firebase.auth },
    )

    private val db: FirebaseFirestore
        get() = dbProvider()

    private val auth: FirebaseAuth
        get() = authProvider()

    private fun currentAuthUserOrNull(): FirebaseUser? = try {
        auth.currentUser
    } catch (_: Exception) {
        null
    }

    private fun requireUserId(): String {
        return currentAuthUserOrNull()?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Please sign in with Google before syncing with Google Cloud.")
    }

    fun currentDisplayName(): String {
        val user = currentAuthUserOrNull()
        val explicit = user?.displayName?.trim()?.takeIf { it.isNotEmpty() }
        if (explicit != null) return explicit.take(60)
        val emailPrefix = user?.email?.substringBefore("@")?.trim()?.takeIf { it.isNotEmpty() }
        return emailPrefix?.take(60) ?: "Member"
    }

    fun currentAuthorIdentity(): AuthorIdentity? {
        val uid = currentAuthUserOrNull()?.uid?.takeIf { it.isNotBlank() } ?: return null
        return AuthorIdentity(uid = uid, displayName = currentDisplayName())
    }

    fun observeSharedProfilesSignals(): Flow<Long> = callbackFlow {
        val uid = currentAuthUserOrNull()?.uid?.takeIf { it.isNotBlank() }
        if (uid == null) {
            awaitClose { }
            return@callbackFlow
        }
        val registration = try {
            db.collection("sharedProfiles")
                .whereArrayContains("memberUids", uid)
                .addSnapshotListener { snap, error ->
                    if (error == null && snap != null && !snap.metadata.hasPendingWrites()) {
                        trySend(System.currentTimeMillis())
                    }
                }
        } catch (_: Exception) {
            null
        }
        awaitClose { registration?.remove() }
    }

    suspend fun pullRemoteSnapshot(): Result<CadenceSyncSnapshot> {
        var currentPath = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            val userDoc = db.collection("users").document(uid)

            val privateProfiles = mutableListOf<SyncProfileRecord>()
            val sharedProfiles = mutableListOf<SyncProfileRecord>()
            val tags = mutableListOf<SyncTagRecord>()
            val routines = mutableListOf<SyncRoutineRecord>()
            val logs = mutableListOf<SyncEventLogRecord>()
            val tombstones = mutableListOf<SyncTombstoneRecord>()

            currentPath = "users/$uid/profiles"
            val profilesSnap = userDoc.collection("profiles").get().await()
            profilesSnap.documents.mapNotNullTo(privateProfiles) { parsePrivateProfileDoc(it) }

            currentPath = "users/$uid/tags"
            val tagsSnap = userDoc.collection("tags").get().await()
            tagsSnap.documents.mapNotNullTo(tags) { parseTagDoc(it) }

            currentPath = "users/$uid/routines"
            val routinesSnap = userDoc.collection("routines").get().await()
            routinesSnap.documents.mapNotNullTo(routines) { parseRoutineDoc(it) }

            currentPath = "users/$uid/eventLogs"
            val logsSnap = userDoc.collection("eventLogs").get().await()
            logsSnap.documents.mapNotNullTo(logs) { parseEventLogDoc(it) }

            currentPath = "users/$uid/tombstones"
            val tombsSnap = userDoc.collection("tombstones").get().await()
            tombsSnap.documents.mapNotNullTo(tombstones) { parseTombstoneDoc(it) }

            // Pull collaborative /sharedProfiles where user is a member
            currentPath = "sharedProfiles"
            val sharedSnap = db.collection("sharedProfiles")
                .whereArrayContains("memberUids", uid)
                .get()
                .await()

            val sharedUuids = mutableSetOf<String>()
            for (spDoc in sharedSnap.documents) {
                val parsedProfile = parseSharedProfileDoc(spDoc) ?: continue
                sharedProfiles.add(parsedProfile)
                sharedUuids.add(parsedProfile.syncUuid)
                val sharedRef = spDoc.reference

                currentPath = "sharedProfiles/${parsedProfile.syncUuid}/tags"
                sharedRef.collection("tags").get().await().documents.mapNotNullTo(tags) { parseTagDoc(it) }

                currentPath = "sharedProfiles/${parsedProfile.syncUuid}/routines"
                sharedRef.collection("routines").get().await().documents.mapNotNullTo(routines) { parseRoutineDoc(it) }

                currentPath = "sharedProfiles/${parsedProfile.syncUuid}/eventLogs"
                sharedRef.collection("eventLogs").get().await().documents.mapNotNullTo(logs) { parseEventLogDoc(it) }

                currentPath = "sharedProfiles/${parsedProfile.syncUuid}/tombstones"
                sharedRef.collection("tombstones").get().await().documents.mapNotNullTo(tombstones) {
                    parseTombstoneDoc(it)
                }
            }

            // Shared profile copy overrides any legacy private profile doc with the same UUID
            val mergedProfiles = buildList {
                addAll(sharedProfiles)
                privateProfiles.filterTo(this) { it.syncUuid !in sharedUuids }
            }

            Result.success(
                CadenceSyncSnapshot(
                    profiles = mergedProfiles,
                    tags = tags,
                    routines = routines,
                    eventLogs = logs,
                    tombstones = tombstones,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, currentPath)
            Result.failure(e)
        }
    }

    suspend fun pushMergedSnapshot(
        localSnapshot: CadenceSyncSnapshot,
        remoteSnapshot: CadenceSyncSnapshot,
    ): Result<Int> {
        var docPath = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            val displayName = currentDisplayName()
            val userDoc = db.collection("users").document(uid)
            var pushedCount = 0

            val sharedProfilesByUuid = localSnapshot.profiles
                .filter { it.isShared }
                .associateBy { it.syncUuid }

            val remoteProfiles = remoteSnapshot.profiles.associateBy { it.syncUuid }
            for (p in localSnapshot.profiles) {
                val remote = remoteProfiles[p.syncUuid]
                if (remote != null && p.updatedAtMillis <= remote.updatedAtMillis) continue
                val cleanName = p.name.trim().take(120).ifBlank { "Profile" }
                val cleanIcon = p.iconKey.trim().take(64).ifBlank { "schedule" }

                if (p.isShared) {
                    val sharedRef = db.collection("sharedProfiles").document(p.syncUuid)
                    docPath = sharedRef.path
                    val owner = p.ownerUid?.takeIf { it.isNotBlank() } ?: uid
                    val members = (p.memberUids + uid + owner).distinct().take(20)
                    val memberNames = p.memberNames.toMutableMap().apply {
                        put(uid, displayName)
                    }
                    if (remote == null || !remote.isShared) {
                        // Recreating a missing shared profile: no invite until the owner creates one.
                        val payload = mapOf(
                            "syncUuid" to p.syncUuid,
                            "ownerUid" to owner,
                            "inviteCode" to "",
                            "memberUids" to members,
                            "memberNames" to memberNames,
                            "name" to cleanName,
                            "iconKey" to cleanIcon,
                            "colorArgb" to p.colorArgb,
                            "packKey" to p.packKey?.take(64)?.takeIf { it.isNotBlank() },
                            "createdAtMillis" to p.createdAtMillis.coerceAtLeast(0L),
                            "updatedAtMillis" to p.updatedAtMillis.coerceAtLeast(0L),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ).filterValues { it != null }
                        sharedRef.set(payload).await()
                    } else {
                        // Members and the invite code are managed by joining, leaving, and the
                        // owner's invite actions. Sending this device's copies here could undo
                        // someone else's join or bring back a used code, so only details and
                        // this person's name are sent.
                        val updatePayload = mutableMapOf<String, Any>(
                            "name" to cleanName,
                            "iconKey" to cleanIcon,
                            "colorArgb" to p.colorArgb,
                            "packKey" to (p.packKey?.take(64)?.takeIf { it.isNotBlank() } ?: FieldValue.delete()),
                            "memberNames.$uid" to displayName,
                            "updatedAtMillis" to p.updatedAtMillis.coerceAtLeast(0L),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                        sharedRef.update(updatePayload).await()
                    }
                } else {
                    val ref = userDoc.collection("profiles").document(p.syncUuid)
                    docPath = ref.path
                    if (remote == null) {
                        val payload = mapOf(
                            "userId" to uid,
                            "syncUuid" to p.syncUuid,
                            "name" to cleanName,
                            "iconKey" to cleanIcon,
                            "colorArgb" to p.colorArgb,
                            "packKey" to p.packKey?.take(64)?.takeIf { it.isNotBlank() },
                            "createdAtMillis" to p.createdAtMillis.coerceAtLeast(0L),
                            "updatedAtMillis" to p.updatedAtMillis.coerceAtLeast(0L),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ).filterValues { it != null }
                        ref.set(payload).await()
                    } else {
                        val updatePayload = mutableMapOf<String, Any>(
                            "name" to cleanName,
                            "iconKey" to cleanIcon,
                            "colorArgb" to p.colorArgb,
                            "updatedAtMillis" to p.updatedAtMillis.coerceAtLeast(0L),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                        val pack = p.packKey?.take(64)?.takeIf { it.isNotBlank() }
                        updatePayload["packKey"] = pack ?: FieldValue.delete()
                        ref.update(updatePayload).await()
                    }
                }
                pushedCount++
            }

            val remoteTags = remoteSnapshot.tags.associateBy { it.syncUuid }
            for (t in localSnapshot.tags) {
                val remote = remoteTags[t.syncUuid]
                if (remote != null && t.updatedAtMillis <= remote.updatedAtMillis) continue
                val sharedProfile = sharedProfilesByUuid[t.profileSyncUuid]
                val ref = if (sharedProfile != null) {
                    db.collection("sharedProfiles").document(sharedProfile.syncUuid)
                        .collection("tags").document(t.syncUuid)
                } else {
                    userDoc.collection("tags").document(t.syncUuid)
                }
                docPath = ref.path
                val cleanName = t.name.trim().take(120).ifBlank { "Tag" }
                val cleanIcon = t.iconKey.trim().take(64).ifBlank { "label" }

                if (sharedProfile != null) {
                    val members = (sharedProfile.memberUids + uid).distinct().take(20)
                    if (remote == null) {
                        ref.set(
                            mapOf(
                                "syncUuid" to t.syncUuid,
                                "profileSyncUuid" to t.profileSyncUuid,
                                "updatedByUid" to uid,
                                "memberUids" to members,
                                "name" to cleanName,
                                "colorArgb" to t.colorArgb,
                                "iconKey" to cleanIcon,
                                "updatedAtMillis" to t.updatedAtMillis.coerceAtLeast(0L),
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp(),
                            ),
                        ).await()
                    } else {
                        ref.update(
                            mapOf(
                                "updatedByUid" to uid,
                                "memberUids" to members,
                                "name" to cleanName,
                                "colorArgb" to t.colorArgb,
                                "iconKey" to cleanIcon,
                                "updatedAtMillis" to t.updatedAtMillis.coerceAtLeast(0L),
                                "updatedAt" to FieldValue.serverTimestamp(),
                            ),
                        ).await()
                    }
                } else if (remote == null) {
                    ref.set(
                        mapOf(
                            "userId" to uid,
                            "syncUuid" to t.syncUuid,
                            "profileSyncUuid" to t.profileSyncUuid,
                            "name" to cleanName,
                            "colorArgb" to t.colorArgb,
                            "iconKey" to cleanIcon,
                            "updatedAtMillis" to t.updatedAtMillis.coerceAtLeast(0L),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                } else {
                    ref.update(
                        mapOf(
                            "profileSyncUuid" to t.profileSyncUuid,
                            "name" to cleanName,
                            "colorArgb" to t.colorArgb,
                            "iconKey" to cleanIcon,
                            "updatedAtMillis" to t.updatedAtMillis.coerceAtLeast(0L),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                }
                pushedCount++
            }

            val remoteRoutines = remoteSnapshot.routines.associateBy { it.syncUuid }
            for (r in localSnapshot.routines) {
                val remote = remoteRoutines[r.syncUuid]
                if (remote != null && r.updatedAtMillis <= remote.updatedAtMillis) continue
                val sharedProfile = sharedProfilesByUuid[r.profileSyncUuid]
                val ref = if (sharedProfile != null) {
                    db.collection("sharedProfiles").document(sharedProfile.syncUuid)
                        .collection("routines").document(r.syncUuid)
                } else {
                    userDoc.collection("routines").document(r.syncUuid)
                }
                docPath = ref.path
                val cleanName = r.name.trim().take(160).ifBlank { "Routine" }
                val cleanNotes = r.notes.take(2000)
                val cleanIcon = r.iconKey.trim().take(64).ifBlank { "schedule" }
                val cleanReminderText = r.customReminderText.take(500)
                val boundedTags = r.tagSyncUuids.take(25)

                if (sharedProfile != null) {
                    val members = (sharedProfile.memberUids + uid).distinct().take(20)
                    if (remote == null) {
                        val payload = mapOf(
                            "syncUuid" to r.syncUuid,
                            "profileSyncUuid" to r.profileSyncUuid,
                            "updatedByUid" to uid,
                            "memberUids" to members,
                            "name" to cleanName,
                            "notes" to cleanNotes,
                            "iconKey" to cleanIcon,
                            "colorArgb" to r.colorArgb,
                            "ruleType" to r.ruleType.name,
                            "intervalMinutes" to r.intervalMinutes.coerceIn(1, 525600),
                            "loopWindowStartMinutes" to r.loopWindowStartMinutes.coerceIn(0, 1439),
                            "loopWindowEndMinutes" to r.loopWindowEndMinutes.coerceIn(0, 1439),
                            "dependsOnSyncUuid" to r.dependsOnSyncUuid?.takeIf { it.isNotBlank() },
                            "dependencyDelayMinutes" to r.dependencyDelayMinutes.coerceIn(0, 525600),
                            "reminderEnabled" to r.reminderEnabled,
                            "alertQuality" to r.alertQuality.name,
                            "reminderOffsetMinutes" to r.reminderOffsetMinutes.coerceIn(0, 1440),
                            "customReminderText" to cleanReminderText,
                            "active" to r.isActive,
                            "nextDueAtMillis" to r.nextDueAtMillis,
                            "lastLoggedAtMillis" to r.lastLoggedAtMillis,
                            "snoozedUntilMillis" to r.snoozedUntilMillis,
                            "tagSyncUuids" to boundedTags,
                            "createdAtMillis" to r.createdAtMillis.coerceAtLeast(0L),
                            "updatedAtMillis" to r.updatedAtMillis.coerceAtLeast(0L),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ).filterValues { it != null }
                        ref.set(payload + setTimesField(r)).await()
                    } else {
                        val updatePayload = mutableMapOf<String, Any>(
                            "updatedByUid" to uid,
                            "memberUids" to members,
                            "name" to cleanName,
                            "notes" to cleanNotes,
                            "iconKey" to cleanIcon,
                            "colorArgb" to r.colorArgb,
                            "ruleType" to r.ruleType.name,
                            "intervalMinutes" to r.intervalMinutes.coerceIn(1, 525600),
                            "loopWindowStartMinutes" to r.loopWindowStartMinutes.coerceIn(0, 1439),
                            "loopWindowEndMinutes" to r.loopWindowEndMinutes.coerceIn(0, 1439),
                            "dependsOnSyncUuid" to (r.dependsOnSyncUuid?.takeIf { it.isNotBlank() } ?: FieldValue.delete()),
                            "dependencyDelayMinutes" to r.dependencyDelayMinutes.coerceIn(0, 525600),
                            "reminderEnabled" to r.reminderEnabled,
                            "alertQuality" to r.alertQuality.name,
                            "reminderOffsetMinutes" to r.reminderOffsetMinutes.coerceIn(0, 1440),
                            "customReminderText" to cleanReminderText,
                            "active" to r.isActive,
                            "nextDueAtMillis" to (r.nextDueAtMillis ?: FieldValue.delete()),
                            "lastLoggedAtMillis" to (r.lastLoggedAtMillis ?: FieldValue.delete()),
                            "snoozedUntilMillis" to (r.snoozedUntilMillis ?: FieldValue.delete()),
                            "tagSyncUuids" to boundedTags,
                            "updatedAtMillis" to r.updatedAtMillis.coerceAtLeast(0L),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                        ref.update(updatePayload + setTimesField(r)).await()
                    }
                } else if (remote == null) {
                    val payload = mapOf(
                        "userId" to uid,
                        "syncUuid" to r.syncUuid,
                        "profileSyncUuid" to r.profileSyncUuid,
                        "name" to cleanName,
                        "notes" to cleanNotes,
                        "iconKey" to cleanIcon,
                        "colorArgb" to r.colorArgb,
                        "ruleType" to r.ruleType.name,
                        "intervalMinutes" to r.intervalMinutes.coerceIn(1, 525600),
                        "loopWindowStartMinutes" to r.loopWindowStartMinutes.coerceIn(0, 1439),
                        "loopWindowEndMinutes" to r.loopWindowEndMinutes.coerceIn(0, 1439),
                        "dependsOnSyncUuid" to r.dependsOnSyncUuid?.takeIf { it.isNotBlank() },
                        "dependencyDelayMinutes" to r.dependencyDelayMinutes.coerceIn(0, 525600),
                        "reminderEnabled" to r.reminderEnabled,
                        "alertQuality" to r.alertQuality.name,
                        "reminderOffsetMinutes" to r.reminderOffsetMinutes.coerceIn(0, 1440),
                        "customReminderText" to cleanReminderText,
                        "active" to r.isActive,
                        "nextDueAtMillis" to r.nextDueAtMillis,
                        "lastLoggedAtMillis" to r.lastLoggedAtMillis,
                        "snoozedUntilMillis" to r.snoozedUntilMillis,
                        "tagSyncUuids" to boundedTags,
                        "createdAtMillis" to r.createdAtMillis.coerceAtLeast(0L),
                        "updatedAtMillis" to r.updatedAtMillis.coerceAtLeast(0L),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ).filterValues { it != null }
                    ref.set(payload + setTimesField(r)).await()
                } else {
                    val updatePayload = mutableMapOf<String, Any>(
                        "profileSyncUuid" to r.profileSyncUuid,
                        "name" to cleanName,
                        "notes" to cleanNotes,
                        "iconKey" to cleanIcon,
                        "colorArgb" to r.colorArgb,
                        "ruleType" to r.ruleType.name,
                        "intervalMinutes" to r.intervalMinutes.coerceIn(1, 525600),
                        "loopWindowStartMinutes" to r.loopWindowStartMinutes.coerceIn(0, 1439),
                        "loopWindowEndMinutes" to r.loopWindowEndMinutes.coerceIn(0, 1439),
                        "dependsOnSyncUuid" to (r.dependsOnSyncUuid?.takeIf { it.isNotBlank() } ?: FieldValue.delete()),
                        "dependencyDelayMinutes" to r.dependencyDelayMinutes.coerceIn(0, 525600),
                        "reminderEnabled" to r.reminderEnabled,
                        "alertQuality" to r.alertQuality.name,
                        "reminderOffsetMinutes" to r.reminderOffsetMinutes.coerceIn(0, 1440),
                        "customReminderText" to cleanReminderText,
                        "active" to r.isActive,
                        "nextDueAtMillis" to (r.nextDueAtMillis ?: FieldValue.delete()),
                        "lastLoggedAtMillis" to (r.lastLoggedAtMillis ?: FieldValue.delete()),
                        "snoozedUntilMillis" to (r.snoozedUntilMillis ?: FieldValue.delete()),
                        "tagSyncUuids" to boundedTags,
                        "updatedAtMillis" to r.updatedAtMillis.coerceAtLeast(0L),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                    ref.update(updatePayload + setTimesField(r)).await()
                }
                pushedCount++
            }

            val remoteLogs = remoteSnapshot.eventLogs.associateBy { it.syncUuid }
            for (l in localSnapshot.eventLogs) {
                val remote = remoteLogs[l.syncUuid]
                if (remote != null && l.updatedAtMillis <= remote.updatedAtMillis) continue
                val sharedProfile = sharedProfilesByUuid[l.profileSyncUuid]
                val ref = if (sharedProfile != null) {
                    db.collection("sharedProfiles").document(sharedProfile.syncUuid)
                        .collection("eventLogs").document(l.syncUuid)
                } else {
                    userDoc.collection("eventLogs").document(l.syncUuid)
                }
                docPath = ref.path
                val cleanName = l.routineNameSnapshot.trim().take(160).ifBlank { "Routine" }
                val cleanIcon = l.routineIconSnapshot.trim().take(64).ifBlank { "schedule" }

                if (sharedProfile != null) {
                    val members = (sharedProfile.memberUids + uid).distinct().take(20)
                    val authorName = l.loggedByName?.take(120)?.takeIf { it.isNotBlank() } ?: displayName
                    if (remote == null) {
                        val payload = mapOf(
                            "syncUuid" to l.syncUuid,
                            "profileSyncUuid" to l.profileSyncUuid,
                            "memberUids" to members,
                            "routineSyncUuid" to l.routineSyncUuid?.takeIf { it.isNotBlank() },
                            "routineNameSnapshot" to cleanName,
                            "routineIconSnapshot" to cleanIcon,
                            "routineColorArgb" to l.routineColorArgb,
                            "loggedAtMillis" to l.loggedAtMillis.coerceAtLeast(0L),
                            "elapsedSincePreviousMillis" to l.elapsedSincePreviousMillis?.coerceAtLeast(0L),
                            "triggeredByRoutineName" to l.triggeredByRoutineName?.take(160),
                            "triggeredDownstreamNames" to l.triggeredDownstreamNames.take(1000),
                            "tagSyncUuidsCsv" to l.tagSyncUuidsCsv.take(2000),
                            "note" to l.note.take(2000),
                            "loggedByUid" to uid,
                            "loggedByName" to authorName,
                            "updatedAtMillis" to l.updatedAtMillis.coerceAtLeast(0L),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ).filterValues { it != null }
                        ref.set(payload).await()
                    } else {
                        val updatePayload = mutableMapOf<String, Any>(
                            "memberUids" to members,
                            "routineSyncUuid" to (l.routineSyncUuid?.takeIf { it.isNotBlank() } ?: FieldValue.delete()),
                            "routineNameSnapshot" to cleanName,
                            "routineIconSnapshot" to cleanIcon,
                            "routineColorArgb" to l.routineColorArgb,
                            "loggedAtMillis" to l.loggedAtMillis.coerceAtLeast(0L),
                            "elapsedSincePreviousMillis" to (l.elapsedSincePreviousMillis?.coerceAtLeast(0L) ?: FieldValue.delete()),
                            "triggeredByRoutineName" to (l.triggeredByRoutineName?.take(160) ?: FieldValue.delete()),
                            "triggeredDownstreamNames" to l.triggeredDownstreamNames.take(1000),
                            "tagSyncUuidsCsv" to l.tagSyncUuidsCsv.take(2000),
                            "note" to l.note.take(2000),
                            "loggedByName" to (remote.loggedByName ?: authorName),
                            "updatedAtMillis" to l.updatedAtMillis.coerceAtLeast(0L),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                        ref.update(updatePayload).await()
                    }
                } else if (remote == null) {
                    val payload = mapOf(
                        "userId" to uid,
                        "syncUuid" to l.syncUuid,
                        "profileSyncUuid" to l.profileSyncUuid,
                        "routineSyncUuid" to l.routineSyncUuid?.takeIf { it.isNotBlank() },
                        "routineNameSnapshot" to cleanName,
                        "routineIconSnapshot" to cleanIcon,
                        "routineColorArgb" to l.routineColorArgb,
                        "loggedAtMillis" to l.loggedAtMillis.coerceAtLeast(0L),
                        "elapsedSincePreviousMillis" to l.elapsedSincePreviousMillis?.coerceAtLeast(0L),
                        "triggeredByRoutineName" to l.triggeredByRoutineName?.take(160),
                        "triggeredDownstreamNames" to l.triggeredDownstreamNames.take(1000),
                        "tagSyncUuidsCsv" to l.tagSyncUuidsCsv.take(2000),
                        "note" to l.note.take(2000),
                        "loggedByUid" to l.loggedByUid?.takeIf { it.isNotBlank() },
                        "loggedByName" to l.loggedByName?.take(120)?.takeIf { it.isNotBlank() },
                        "updatedAtMillis" to l.updatedAtMillis.coerceAtLeast(0L),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ).filterValues { it != null }
                    ref.set(payload).await()
                } else {
                    val updatePayload = mutableMapOf<String, Any>(
                        "profileSyncUuid" to l.profileSyncUuid,
                        "routineSyncUuid" to (l.routineSyncUuid?.takeIf { it.isNotBlank() } ?: FieldValue.delete()),
                        "routineNameSnapshot" to cleanName,
                        "routineIconSnapshot" to cleanIcon,
                        "routineColorArgb" to l.routineColorArgb,
                        "loggedAtMillis" to l.loggedAtMillis.coerceAtLeast(0L),
                        "elapsedSincePreviousMillis" to (l.elapsedSincePreviousMillis?.coerceAtLeast(0L) ?: FieldValue.delete()),
                        "triggeredByRoutineName" to (l.triggeredByRoutineName?.take(160) ?: FieldValue.delete()),
                        "triggeredDownstreamNames" to l.triggeredDownstreamNames.take(1000),
                        "tagSyncUuidsCsv" to l.tagSyncUuidsCsv.take(2000),
                        "note" to l.note.take(2000),
                        "loggedByUid" to (l.loggedByUid?.takeIf { it.isNotBlank() } ?: FieldValue.delete()),
                        "loggedByName" to (l.loggedByName?.take(120)?.takeIf { it.isNotBlank() } ?: FieldValue.delete()),
                        "updatedAtMillis" to l.updatedAtMillis.coerceAtLeast(0L),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                    ref.update(updatePayload).await()
                }
                pushedCount++
            }

            // Index shared routines/tags/logs to know where tombstones go
            val sharedProfileOfRemoteEntity = buildMap {
                remoteSnapshot.tags.filter { it.profileSyncUuid in sharedProfilesByUuid }
                    .forEach { put(it.syncUuid, it.profileSyncUuid) }
                remoteSnapshot.routines.filter { it.profileSyncUuid in sharedProfilesByUuid }
                    .forEach { put(it.syncUuid, it.profileSyncUuid) }
                remoteSnapshot.eventLogs.filter { it.profileSyncUuid in sharedProfilesByUuid }
                    .forEach { put(it.syncUuid, it.profileSyncUuid) }
            }

            val remoteTombs = remoteSnapshot.tombstones.associateBy { it.syncUuid }
            for (t in localSnapshot.tombstones) {
                val existingTomb = remoteTombs[t.syncUuid]
                if (existingTomb == null || t.deletedAtMillis > existingTomb.deletedAtMillis) {
                    val colName = when (t.entityType) {
                        SyncEntityType.PROFILE -> "profiles"
                        SyncEntityType.ROUTINE -> "routines"
                        SyncEntityType.TAG -> "tags"
                        SyncEntityType.EVENT_LOG -> "eventLogs"
                    }
                    val sharedParentUuid = if (t.entityType == SyncEntityType.PROFILE) {
                        null
                    } else {
                        sharedProfileOfRemoteEntity[t.syncUuid]
                    }
                    if (sharedParentUuid != null) {
                        val sharedDoc = db.collection("sharedProfiles").document(sharedParentUuid)
                        val sp = sharedProfilesByUuid[sharedParentUuid]
                        val members = ((sp?.memberUids ?: emptyList()) + uid).distinct().take(20)
                        val tombRef = sharedDoc.collection("tombstones").document(t.syncUuid)
                        docPath = tombRef.path
                        if (existingTomb == null) {
                            tombRef.set(
                                mapOf(
                                    "syncUuid" to t.syncUuid,
                                    "entityType" to t.entityType.name,
                                    "deletedByUid" to uid,
                                    "memberUids" to members,
                                    "deletedAtMillis" to t.deletedAtMillis.coerceAtLeast(0L),
                                    "createdAt" to FieldValue.serverTimestamp(),
                                    "updatedAt" to FieldValue.serverTimestamp(),
                                ),
                            ).await()
                        } else {
                            tombRef.update(
                                mapOf(
                                    "deletedByUid" to uid,
                                    "memberUids" to members,
                                    "deletedAtMillis" to t.deletedAtMillis.coerceAtLeast(0L),
                                    "updatedAt" to FieldValue.serverTimestamp(),
                                ),
                            ).await()
                        }
                        val targetRef = sharedDoc.collection(colName).document(t.syncUuid)
                        docPath = targetRef.path
                        targetRef.delete().await()
                    } else {
                        val ref = userDoc.collection("tombstones").document(t.syncUuid)
                        docPath = ref.path
                        if (existingTomb == null) {
                            ref.set(
                                mapOf(
                                    "userId" to uid,
                                    "syncUuid" to t.syncUuid,
                                    "entityType" to t.entityType.name,
                                    "deletedAtMillis" to t.deletedAtMillis.coerceAtLeast(0L),
                                    "createdAt" to FieldValue.serverTimestamp(),
                                    "updatedAt" to FieldValue.serverTimestamp(),
                                ),
                            ).await()
                        } else {
                            ref.update(
                                mapOf(
                                    "deletedAtMillis" to t.deletedAtMillis.coerceAtLeast(0L),
                                    "updatedAt" to FieldValue.serverTimestamp(),
                                ),
                            ).await()
                        }
                        if (t.entityType == SyncEntityType.PROFILE) {
                            val sharedDel = remoteProfiles[t.syncUuid]
                            if (sharedDel != null && sharedDel.isShared && sharedDel.ownerUid == uid) {
                                sharedDel.inviteCode?.let { code ->
                                    try {
                                        db.collection("profileInvites").document(code).delete().await()
                                    } catch (_: Exception) {
                                    }
                                }
                                val sharedTarget = db.collection("sharedProfiles").document(t.syncUuid)
                                docPath = sharedTarget.path
                                sharedTarget.delete().await()
                            } else {
                                val targetRef = userDoc.collection(colName).document(t.syncUuid)
                                docPath = targetRef.path
                                targetRef.delete().await()
                            }
                        } else {
                            val targetRef = userDoc.collection(colName).document(t.syncUuid)
                            docPath = targetRef.path
                            targetRef.delete().await()
                        }
                    }
                    pushedCount++
                }
            }

            if (pushedCount > 0 && sharedProfilesByUuid.isNotEmpty()) {
                for (spUuid in sharedProfilesByUuid.keys) {
                    val touched = localSnapshot.tags.any { it.profileSyncUuid == spUuid } ||
                        localSnapshot.routines.any { it.profileSyncUuid == spUuid } ||
                        localSnapshot.eventLogs.any { it.profileSyncUuid == spUuid }
                    if (touched) {
                        try {
                            db.collection("sharedProfiles").document(spUuid)
                                .update("updatedAt", FieldValue.serverTimestamp())
                                .await()
                        } catch (_: Exception) {
                        }
                    }
                }
            }

            Result.success(pushedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun enableSharingForProfile(
        profile: SyncProfileRecord,
        localSnapshot: CadenceSyncSnapshot,
        regenerateCode: Boolean = false,
    ): Result<SyncProfileRecord> {
        var docPath = "sharedProfiles/${profile.syncUuid}"
        return try {
            val uid = requireUserId()
            val displayName = currentDisplayName()
            val now = System.currentTimeMillis()
            val cleanName = profile.name.trim().take(120).ifBlank { "Shared Profile" }
            val cleanIcon = profile.iconKey.trim().take(64).ifBlank { "schedule" }
            val packKey = profile.packKey?.take(64)?.takeIf { it.isNotBlank() }
            val nextUpdatedMillis = maxOf(profile.updatedAtMillis, now)

            val sharedRef = db.collection("sharedProfiles").document(profile.syncUuid)
            docPath = sharedRef.path
            val existingSnap = sharedRef.get().await()
            val existing = if (existingSnap.exists()) parseSharedProfileDoc(existingSnap) else null
            val ownerUid = existing?.ownerUid?.takeIf { it.isNotBlank() }
                ?: profile.ownerUid?.takeIf { it.isNotBlank() }
                ?: uid
            val isOwner = ownerUid == uid

            // Keep the current code while it still works; otherwise (or when asked) issue a new one.
            val currentCode = InviteCodes.normalize(existing?.inviteCode)
            val currentStillValid = currentCode != null && (existing?.inviteExpiresAtMillis ?: 0L) > now
            val issueNewCode = isOwner && (regenerateCode || !currentStillValid)
            val code = if (issueNewCode) InviteCodes.generate() else currentCode
            val expiresAtMillis = if (issueNewCode) now + InviteCodes.LIFETIME_MILLIS else existing?.inviteExpiresAtMillis

            val memberUids = existing?.memberUids?.takeIf { it.isNotEmpty() } ?: listOf(ownerUid, uid).distinct()
            val memberNames = (existing?.memberNames ?: emptyMap()) + (uid to displayName)

            if (existing == null) {
                val payload = mapOf(
                    "syncUuid" to profile.syncUuid,
                    "ownerUid" to ownerUid,
                    "inviteCode" to (code ?: ""),
                    "inviteExpiresAtMillis" to expiresAtMillis,
                    "memberUids" to memberUids,
                    "memberNames" to memberNames,
                    "name" to cleanName,
                    "iconKey" to cleanIcon,
                    "colorArgb" to profile.colorArgb,
                    "packKey" to packKey,
                    "createdAtMillis" to profile.createdAtMillis.coerceAtLeast(0L),
                    "updatedAtMillis" to nextUpdatedMillis,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ).filterValues { it != null }
                sharedRef.set(payload).await()
            } else if (isOwner) {
                // Members aren't sent: joins happen on the server and this copy may be out of date.
                sharedRef.update(
                    mapOf(
                        "name" to cleanName,
                        "iconKey" to cleanIcon,
                        "colorArgb" to profile.colorArgb,
                        "packKey" to (packKey ?: FieldValue.delete()),
                        "inviteCode" to (code ?: ""),
                        "inviteExpiresAtMillis" to (expiresAtMillis ?: FieldValue.delete()),
                        "memberNames.$uid" to displayName,
                        "updatedAtMillis" to nextUpdatedMillis,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }

            if (issueNewCode && code != null) {
                if (currentCode != null && currentCode != code) {
                    try {
                        db.collection("profileInvites").document(currentCode).delete().await()
                    } catch (_: Exception) {
                        // Already gone, or a pre-keycard invite: it can't be used either way.
                    }
                }
                val inviteRef = db.collection("profileInvites").document(code)
                docPath = inviteRef.path
                inviteRef.set(
                    mapOf(
                        "inviteCode" to code,
                        "profileSyncUuid" to profile.syncUuid,
                        "profileName" to cleanName,
                        "ownerUid" to ownerUid,
                        "ownerName" to displayName,
                        "expiresAt" to Timestamp(java.util.Date(now + InviteCodes.LIFETIME_MILLIS)),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }

            val updatedRecord = profile.copy(
                isShared = true,
                ownerUid = ownerUid,
                inviteCode = if (isOwner) code else existing?.inviteCode,
                inviteExpiresAtMillis = if (isOwner) expiresAtMillis else existing?.inviteExpiresAtMillis,
                memberUids = memberUids,
                memberNames = memberNames,
                updatedAtMillis = nextUpdatedMillis,
            )

            // Push all items inside this profile to /sharedProfiles/{uuid}/...
            val profileOnlyLocal = CadenceSyncSnapshot(
                profiles = listOf(updatedRecord),
                tags = localSnapshot.tags.filter { it.profileSyncUuid == profile.syncUuid },
                routines = localSnapshot.routines.filter { it.profileSyncUuid == profile.syncUuid },
                eventLogs = localSnapshot.eventLogs.filter { it.profileSyncUuid == profile.syncUuid },
                tombstones = emptyList(),
            )
            pushMergedSnapshot(
                localSnapshot = profileOnlyLocal,
                remoteSnapshot = CadenceSyncSnapshot(profiles = listOf(updatedRecord)),
            ).getOrThrow()

            // Remove stale private profile document if this profile used to live under /users/{uid}/profiles
            try {
                db.collection("users").document(uid)
                    .collection("profiles").document(profile.syncUuid)
                    .delete().await()
            } catch (_: Exception) {
            }

            Result.success(updatedRecord)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun joinSharedProfileByCode(rawCode: String): Result<SyncProfileRecord> {
        var docPath = "profileInvites"
        return try {
            val uid = requireUserId()
            val displayName = currentDisplayName()
            val code = when (val parsed = InviteCodes.parse(rawCode)) {
                is InviteCodes.Parsed.Valid -> parsed.code
                InviteCodes.Parsed.WrongLength -> return Result.failure(IllegalArgumentException(InviteCodes.LENGTH_MESSAGE))
                InviteCodes.Parsed.Typo -> return Result.failure(IllegalArgumentException(InviteCodes.TYPO_MESSAGE))
            }

            val inviteRef = db.collection("profileInvites").document(code)
            docPath = inviteRef.path
            val invite = inviteRef.get().await()
            if (!invite.exists()) {
                return Result.failure(
                    IllegalArgumentException("This code isn’t active. It may have been replaced by a newer one, so ask for a new code."),
                )
            }
            val usedBy = invite.getString("usedByUid")
            if (usedBy != null) {
                return Result.failure(
                    IllegalArgumentException(
                        if (usedBy == uid) "You’ve already joined with this code." else "This code has already been used. Ask for a new one.",
                    ),
                )
            }
            val expiresAt = invite.getTimestamp("expiresAt")?.toDate()?.time ?: 0L
            if (expiresAt <= System.currentTimeMillis()) {
                return Result.failure(IllegalArgumentException("This code has expired. Ask for a new one."))
            }
            val profileSyncUuid = invite.getString("profileSyncUuid")?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalStateException("This invite is missing its profile. Ask for a new code."))

            // Add yourself and use the code up in one write: the rules require both together.
            val sharedRef = db.collection("sharedProfiles").document(profileSyncUuid)
            docPath = sharedRef.path
            val batch = db.batch()
            batch.update(
                sharedRef,
                mapOf(
                    "memberUids" to FieldValue.arrayUnion(uid),
                    "memberNames.$uid" to displayName,
                    "inviteCode" to "",
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            )
            batch.update(
                inviteRef,
                mapOf(
                    "usedByUid" to uid,
                    "usedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            )
            try {
                batch.commit().await()
            } catch (e: FirebaseFirestoreException) {
                if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    return Result.failure(IllegalStateException("This code can’t be used anymore. Ask for a new one."))
                }
                throw e
            }

            val sharedSnap = sharedRef.get().await()
            val parsed = (if (sharedSnap.exists()) parseSharedProfileDoc(sharedSnap) else null)
                ?: return Result.failure(IllegalStateException("Joined, but the shared profile couldn’t be read yet. Try syncing again."))
            Result.success(parsed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun leaveSharedProfile(profileSyncUuid: String): Result<Unit> {
        val docPath = "sharedProfiles/$profileSyncUuid"
        return try {
            val uid = requireUserId()
            val sharedRef = db.collection("sharedProfiles").document(profileSyncUuid)
            val snap = sharedRef.get().await()
            if (snap.exists()) {
                val parsed = parseSharedProfileDoc(snap)
                if (parsed != null && parsed.ownerUid != uid && uid in parsed.memberUids) {
                    val remainingMembers = parsed.memberUids.filter { it != uid }
                    val remainingNames = parsed.memberNames.filterKeys { it != uid }
                    sharedRef.update(
                        mapOf(
                            "memberUids" to remainingMembers,
                            "memberNames" to remainingNames,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    private fun parsePrivateProfileDoc(doc: DocumentSnapshot): SyncProfileRecord? {
        val data = doc.data ?: return null
        val syncUuid = (data["syncUuid"] as? String)?.takeIf { it.isNotBlank() } ?: doc.id
        val name = (data["name"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        return SyncProfileRecord(
            syncUuid = syncUuid,
            name = name,
            iconKey = (data["iconKey"] as? String) ?: "schedule",
            colorArgb = (data["colorArgb"] as? Number)?.toLong() ?: 4281031502L,
            packKey = data["packKey"] as? String,
            createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L,
        )
    }

    private fun parseSharedProfileDoc(doc: DocumentSnapshot): SyncProfileRecord? {
        val data = doc.data ?: return null
        val syncUuid = (data["syncUuid"] as? String)?.takeIf { it.isNotBlank() } ?: doc.id
        val name = (data["name"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val members = (data["memberUids"] as? List<*>)?.mapNotNull { it as? String }?.distinct().orEmpty()
        val rawNames = data["memberNames"] as? Map<*, *>
        val memberNames = buildMap {
            rawNames?.forEach { (k, v) ->
                val uid = k as? String
                val n = v as? String
                if (!uid.isNullOrBlank() && !n.isNullOrBlank()) {
                    put(uid, n)
                }
            }
        }
        return SyncProfileRecord(
            syncUuid = syncUuid,
            name = name,
            iconKey = (data["iconKey"] as? String) ?: "schedule",
            colorArgb = (data["colorArgb"] as? Number)?.toLong() ?: 4281031502L,
            packKey = data["packKey"] as? String,
            createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L,
            isShared = true,
            ownerUid = data["ownerUid"] as? String,
            inviteCode = (data["inviteCode"] as? String)?.takeIf { it.isNotBlank() },
            inviteExpiresAtMillis = (data["inviteExpiresAtMillis"] as? Number)?.toLong(),
            memberUids = members,
            memberNames = memberNames,
        )
    }

    private fun parseTagDoc(doc: DocumentSnapshot): SyncTagRecord? {
        val data = doc.data ?: return null
        val syncUuid = (data["syncUuid"] as? String)?.takeIf { it.isNotBlank() } ?: doc.id
        val profileSyncUuid = (data["profileSyncUuid"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val name = (data["name"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        return SyncTagRecord(
            syncUuid = syncUuid,
            profileSyncUuid = profileSyncUuid,
            name = name,
            colorArgb = (data["colorArgb"] as? Number)?.toLong() ?: 4281031502L,
            iconKey = (data["iconKey"] as? String) ?: "label",
            updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L,
        )
    }

    /** Only SET_TIMES routines carry the key, so other routines still sync under older rules. */
    private fun setTimesField(r: SyncRoutineRecord): Map<String, Any> {
        val schedule = r.setTimes ?: return emptyMap()
        if (r.ruleType != ScheduleRuleType.SET_TIMES) return emptyMap()
        return mapOf("setTimes" to schedule.toMap())
    }

    private fun parseRoutineDoc(doc: DocumentSnapshot): SyncRoutineRecord? {
        val data = doc.data ?: return null
        val syncUuid = (data["syncUuid"] as? String)?.takeIf { it.isNotBlank() } ?: doc.id
        val profileSyncUuid = (data["profileSyncUuid"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val name = (data["name"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val rawRule = data["ruleType"] as? String
        val rawAlert = data["alertQuality"] as? String
        val rawTags = (data["tagSyncUuids"] as? List<*>)?.mapNotNull { it as? String }.orEmpty()
        val setTimes = SetTimesSchedule.sanitize(data["setTimes"])
        return SyncRoutineRecord(
            syncUuid = syncUuid,
            profileSyncUuid = profileSyncUuid,
            name = name,
            notes = (data["notes"] as? String) ?: "",
            iconKey = (data["iconKey"] as? String) ?: "schedule",
            colorArgb = (data["colorArgb"] as? Number)?.toLong() ?: 4281031502L,
            ruleType = (ScheduleRuleType.entries.firstOrNull { it.name == rawRule } ?: ScheduleRuleType.AFTER_COMPLETION)
                // A rule we can't run without its schedule falls back to On-Demand.
                .let { if (it == ScheduleRuleType.SET_TIMES && setTimes == null) ScheduleRuleType.MANUAL_ONLY else it },
            setTimes = setTimes,
            intervalMinutes = ((data["intervalMinutes"] as? Number)?.toInt() ?: 180).coerceAtLeast(1),
            loopWindowStartMinutes = ((data["loopWindowStartMinutes"] as? Number)?.toInt() ?: (7 * 60))
                .coerceIn(0, 1439),
            loopWindowEndMinutes = ((data["loopWindowEndMinutes"] as? Number)?.toInt() ?: (21 * 60))
                .coerceIn(0, 1439),
            dependsOnSyncUuid = data["dependsOnSyncUuid"] as? String,
            dependencyDelayMinutes = ((data["dependencyDelayMinutes"] as? Number)?.toInt() ?: 0)
                .coerceAtLeast(0),
            reminderEnabled = (data["reminderEnabled"] as? Boolean) ?: true,
            alertQuality = AlertQuality.entries.firstOrNull { it.name == rawAlert }
                ?: AlertQuality.STANDARD_NOTIFICATION,
            reminderOffsetMinutes = ((data["reminderOffsetMinutes"] as? Number)?.toInt() ?: 0)
                .coerceAtLeast(0),
            customReminderText = (data["customReminderText"] as? String) ?: "",
            isActive = (data["active"] as? Boolean) ?: true,
            nextDueAtMillis = (data["nextDueAtMillis"] as? Number)?.toLong(),
            lastLoggedAtMillis = (data["lastLoggedAtMillis"] as? Number)?.toLong(),
            snoozedUntilMillis = (data["snoozedUntilMillis"] as? Number)?.toLong(),
            tagSyncUuids = rawTags,
            createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: 0L,
            updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L,
        )
    }

    private fun parseEventLogDoc(doc: DocumentSnapshot): SyncEventLogRecord? {
        val data = doc.data ?: return null
        val syncUuid = (data["syncUuid"] as? String)?.takeIf { it.isNotBlank() } ?: doc.id
        val profileSyncUuid = (data["profileSyncUuid"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        return SyncEventLogRecord(
            syncUuid = syncUuid,
            profileSyncUuid = profileSyncUuid,
            routineSyncUuid = data["routineSyncUuid"] as? String,
            routineNameSnapshot = (data["routineNameSnapshot"] as? String)?.takeIf { it.isNotBlank() }
                ?: "Routine",
            routineIconSnapshot = (data["routineIconSnapshot"] as? String)?.takeIf { it.isNotBlank() }
                ?: "schedule",
            routineColorArgb = (data["routineColorArgb"] as? Number)?.toLong() ?: 4281031502L,
            loggedAtMillis = (data["loggedAtMillis"] as? Number)?.toLong() ?: 0L,
            elapsedSincePreviousMillis = (data["elapsedSincePreviousMillis"] as? Number)?.toLong(),
            triggeredByRoutineName = data["triggeredByRoutineName"] as? String,
            triggeredDownstreamNames = (data["triggeredDownstreamNames"] as? String) ?: "",
            tagSyncUuidsCsv = (data["tagSyncUuidsCsv"] as? String) ?: "",
            note = (data["note"] as? String) ?: "",
            loggedByUid = data["loggedByUid"] as? String,
            loggedByName = data["loggedByName"] as? String,
            updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L,
        )
    }

    private fun parseTombstoneDoc(doc: DocumentSnapshot): SyncTombstoneRecord? {
        val data = doc.data ?: return null
        val syncUuid = (data["syncUuid"] as? String)?.takeIf { it.isNotBlank() } ?: doc.id
        val typeRaw = data["entityType"] as? String ?: return null
        val entityType = SyncEntityType.entries.firstOrNull { it.name == typeRaw } ?: return null
        return SyncTombstoneRecord(
            syncUuid = syncUuid,
            entityType = entityType,
            deletedAtMillis = (data["deletedAtMillis"] as? Number)?.toLong() ?: 0L,
        )
    }

}
