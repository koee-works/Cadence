package com.example.data.sync

import android.content.ContentResolver
import android.net.Uri
import com.example.data.local.CadenceDatabase
import com.example.data.local.dao.EventLogDao
import com.example.data.local.dao.ProfileDao
import com.example.data.local.dao.RoutineDao
import com.example.data.local.dao.SyncTombstoneDao
import com.example.data.local.dao.TagDao
import com.example.data.local.entity.AlertQuality
import com.example.data.local.entity.RoutineEntity
import com.example.data.local.entity.ScheduleRuleType
import com.example.data.preferences.SettingsDataStore
import com.example.data.repository.CadenceRepository
import com.example.ui.theme.TagPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

import com.example.data.local.entity.SharedProfileCodec
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.FlowPreview

@OptIn(FlowPreview::class)
class SyncCoordinator(
    private val database: CadenceDatabase,
    private val profileDao: ProfileDao,
    private val routineDao: RoutineDao,
    private val tagDao: TagDao,
    private val eventLogDao: EventLogDao,
    private val tombstoneDao: SyncTombstoneDao,
    private val settingsDataStore: SettingsDataStore,
    private val repository: CadenceRepository,
    private val snapshotStore: SyncSnapshotStore,
    private val googleCloudAdapter: GoogleCloudSyncAdapter,
    private val webDavAdapter: WebDavSyncAdapter,
    private val calDavAdapter: CalDavSyncAdapter,
    /** Needed for folder sync; folder sync reports an error without it. */
    private val contentResolver: ContentResolver? = null,
    private val externalScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val syncMutex = Mutex()
    private var autoSyncJob: Job? = null
    private var realtimeSharedJob: Job? = null

    private val _syncState = MutableStateFlow<SyncOperationState>(SyncOperationState.Idle)
    val syncState: StateFlow<SyncOperationState> = _syncState.asStateFlow()

    fun startRealtimeSharedSyncObserver() {
        realtimeSharedJob?.cancel()
        realtimeSharedJob = externalScope.launch {
            if (safeCurrentFirebaseUser() == null) return@launch
            googleCloudAdapter.observeSharedProfilesSignals()
                .debounce(1_200L)
                .collect {
                    val settings = settingsDataStore.settingsFlow.first()
                    if (settings.syncProvider == SyncProvider.GOOGLE_CLOUD &&
                        settings.autoSyncEnabled &&
                        safeCurrentFirebaseUser() != null
                    ) {
                        syncNow(isBackground = true)
                    }
                }
        }
    }

    fun onLocalDataChanged() {
        autoSyncJob?.cancel()
        autoSyncJob = externalScope.launch {
            delay(2_500L)
            val settings = settingsDataStore.settingsFlow.first()
            if (!settings.autoSyncEnabled) return@launch
            if (settings.syncProvider == SyncProvider.LOCAL) return@launch
            if (settings.syncProvider == SyncProvider.GOOGLE_CLOUD && safeCurrentFirebaseUser() == null) {
                return@launch
            }
            if (settings.syncProvider == SyncProvider.FOLDER && settings.syncFolderUri.isBlank()) {
                return@launch
            }
            syncNow(isBackground = true)
        }
    }

    suspend fun testDavConnection(
        provider: SyncProvider,
        config: DavConnectionConfig,
    ): Result<String> {
        return when (provider) {
            SyncProvider.WEBDAV -> webDavAdapter.testConnection(config)
            SyncProvider.CALDAV -> calDavAdapter.testConnection(config)
            else -> Result.failure(IllegalArgumentException("Unsupported DAV provider: $provider"))
        }
    }

    suspend fun syncNow(isBackground: Boolean = false): Result<String> = syncMutex.withLock {
        val settings = settingsDataStore.settingsFlow.first()
        if (settings.syncProvider == SyncProvider.LOCAL) {
            val msg = "Local-only mode active (no remote server)"
            _syncState.value = SyncOperationState.Idle
            return Result.success(msg)
        }

        _syncState.value = SyncOperationState.Syncing

        return try {
            val message = when (settings.syncProvider) {
                SyncProvider.LOCAL -> "Local-only mode active"
                SyncProvider.GOOGLE_CLOUD -> syncWithGoogleCloud()
                SyncProvider.WEBDAV -> syncWithWebDav()
                SyncProvider.CALDAV -> syncWithCalDav()
                SyncProvider.FOLDER -> syncWithFolder()
            }
            val now = System.currentTimeMillis()
            settingsDataStore.recordSyncResult(
                success = true,
                statusMessage = message,
                timestampMillis = now,
            )
            _syncState.value = SyncOperationState.Success(message, now)
            Result.success(message)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val friendly = e.localizedMessage ?: e.message ?: "Sync failed"
            if (!isBackground) {
                settingsDataStore.recordSyncResult(
                    success = false,
                    statusMessage = "Sync failed",
                    errorMessage = friendly,
                )
            } else {
                settingsDataStore.recordSyncResult(
                    success = false,
                    statusMessage = "Auto-sync deferred",
                    errorMessage = friendly,
                )
            }
            _syncState.value = SyncOperationState.Error(friendly)
            Result.failure(e)
        }
    }

    private suspend fun syncWithGoogleCloud(): String {
        if (safeCurrentFirebaseUser() == null) {
            throw IllegalStateException("Sign in with Google to sync with Google Cloud.")
        }
        val remote = googleCloudAdapter.pullRemoteSnapshot().getOrThrow()
        val mergeStats = snapshotStore.mergeSnapshot(remote, applyPortableSettings = false)
        val mergedLocal = snapshotStore.exportSnapshot(includeSettings = false)
        val pushed = googleCloudAdapter.pushMergedSnapshot(mergedLocal, remote).getOrThrow()
        return formatSyncSummary("Google Cloud", mergeStats, pushed)
    }

    suspend fun enableProfileSharing(
        profileId: Long,
        regenerateCode: Boolean = false,
    ): Result<SyncProfileRecord> = syncMutex.withLock {
        if (safeCurrentFirebaseUser() == null) {
            return Result.failure(IllegalStateException("Sign in with Google in Settings to share a profile."))
        }
        val profile = profileDao.getProfileById(profileId)
            ?: return Result.failure(IllegalStateException("Profile not found."))
        val snapshot = snapshotStore.exportSnapshot(includeSettings = false)
        val syncProfile = snapshot.profiles.firstOrNull { it.syncUuid == profile.syncUuid }
            ?: return Result.failure(IllegalStateException("Profile snapshot unavailable."))

        return googleCloudAdapter.enableSharingForProfile(
            profile = syncProfile,
            localSnapshot = snapshot,
            regenerateCode = regenerateCode,
        ).map { updatedRemote ->
            repository.updateProfileSharingDirect(
                profile.copy(
                    isShared = true,
                    ownerUid = updatedRemote.ownerUid,
                    inviteCode = updatedRemote.inviteCode,
                    inviteExpiresAtMillis = updatedRemote.inviteExpiresAtMillis,
                    memberUidsCsv = SharedProfileCodec.encodeMemberUids(updatedRemote.memberUids),
                    memberNamesJson = SharedProfileCodec.encodeMemberNames(updatedRemote.memberNames),
                    updatedAtMillis = updatedRemote.updatedAtMillis,
                ),
            )
            settingsDataStore.setSyncProvider(SyncProvider.GOOGLE_CLOUD)
            startRealtimeSharedSyncObserver()
            updatedRemote
        }
    }

    suspend fun joinSharedProfileByCode(inviteCode: String): Result<String> {
        if (safeCurrentFirebaseUser() == null) {
            return Result.failure(IllegalStateException("Sign in with Google in Settings before joining a shared profile."))
        }
        val joinedProfile = syncMutex.withLock {
            googleCloudAdapter.joinSharedProfileByCode(inviteCode)
        }.getOrElse { return Result.failure(it) }

        settingsDataStore.setSyncProvider(SyncProvider.GOOGLE_CLOUD)
        val syncResult = syncNow(isBackground = false)
        if (syncResult.isFailure) {
            return Result.failure(syncResult.exceptionOrNull() ?: IllegalStateException("Joined, but initial sync failed."))
        }
        val localJoined = profileDao.getProfileBySyncUuid(joinedProfile.syncUuid)
        if (localJoined != null) {
            settingsDataStore.setActiveProfileId(localJoined.id)
        }
        startRealtimeSharedSyncObserver()
        return Result.success(joinedProfile.name)
    }

    suspend fun leaveSharedProfile(profileId: Long): Result<String> = syncMutex.withLock {
        val profile = profileDao.getProfileById(profileId)
            ?: return Result.failure(IllegalStateException("Profile not found."))
        val remoteResult = if (safeCurrentFirebaseUser() != null && profile.isShared) {
            googleCloudAdapter.leaveSharedProfile(profile.syncUuid)
        } else {
            Result.success(Unit)
        }
        if (remoteResult.isFailure) {
            return Result.failure(remoteResult.exceptionOrNull() ?: IllegalStateException("Failed to leave shared profile."))
        }
        val name = profile.name
        repository.leaveSharedProfileLocally(profileId)
        Result.success(name)
    }

    private suspend fun syncWithWebDav(): String {
        val config = buildSavedDavConfig()
        val pullResult = webDavAdapter.pullSnapshot(config).getOrThrow()
        val mergeStats = if (pullResult.snapshot != null) {
            snapshotStore.mergeSnapshot(pullResult.snapshot, applyPortableSettings = false)
        } else {
            MergeStats()
        }
        val mergedLocal = snapshotStore.exportSnapshot(includeSettings = true)
        val newEtag = webDavAdapter.pushSnapshot(config, mergedLocal).getOrThrow()
        settingsDataStore.setDavLastEtag(newEtag)
        return if (pullResult.snapshot == null) {
            "Uploaded initial backup to WebDAV (${mergedLocal.routines.size} routines)"
        } else {
            formatSyncSummary("WebDAV", mergeStats, mergedLocal.routines.size)
        }
    }

    private suspend fun syncWithFolder(): String {
        val settings = settingsDataStore.settingsFlow.first()
        val resolver = contentResolver
            ?: throw IllegalStateException("Folder sync isn't available in this build.")
        if (settings.syncFolderUri.isBlank()) {
            throw IllegalStateException("Choose a folder to sync with.")
        }
        val treeUri = Uri.parse(settings.syncFolderUri)
        val hasAccess = resolver.persistedUriPermissions.any {
            it.uri == treeUri && it.isReadPermission && it.isWritePermission
        }
        if (!hasAccess) {
            throw IllegalStateException("Cadence no longer has access to \"${settings.syncFolderName}\". Choose the folder again.")
        }

        val deviceId = settingsDataStore.getOrCreateDeviceId()
        val previous = FolderSyncState.fromJson(settingsDataStore.getFolderSyncStateJson(), deviceId)
        val result = FolderSyncEngine.run(
            folder = DocumentTreeSyncFolder(resolver, treeUri),
            previous = previous,
            host = object : FolderSyncHost {
                // Same as WebDAV: share settings in the file, but don't apply other devices' settings.
                override suspend fun exportLocal() = snapshotStore.exportSnapshot(includeSettings = true)
                override suspend fun applyRemote(snapshot: CadenceSyncSnapshot) =
                    snapshotStore.mergeSnapshot(snapshot, applyPortableSettings = false)
                override fun newDeviceId() = java.util.UUID.randomUUID().toString()
                override fun nowMillis() = System.currentTimeMillis()
            },
        )
        settingsDataStore.saveFolderSyncState(result.state.toJson(), result.state.deviceId)
        return formatFolderSyncSummary(result)
    }

    private fun formatFolderSyncSummary(result: FolderSyncResult): String {
        val parts = mutableListOf<String>()
        val devices = result.otherDeviceCount
        parts += when (devices) {
            0 -> "No other devices in the folder yet"
            1 -> "Synced with 1 other device"
            else -> "Synced with $devices other devices"
        }
        if (result.mergeStats.totalChanges > 0) parts += "${result.mergeStats.totalChanges} changes merged"
        if (result.archived.isNotEmpty()) parts += "resolved ${result.archived.size} conflicted copy(ies)"
        if (result.skipped.isNotEmpty()) parts += "${result.skipped.size} file(s) still syncing or from a newer Cadence"
        if (result.deviceIdChanged) parts += "this device now has a new sync ID"
        return parts.joinToString(" · ")
    }

    private suspend fun syncWithCalDav(): String {
        val config = buildSavedDavConfig()
        val remoteTodos = calDavAdapter.pullVtodos(config).getOrThrow()
        val mergeStats = mergeCalDavTodos(remoteTodos)

        val profilesById = profileDao.getAllProfiles().associate { it.id to it.name }
        val routinesWithTags = routineDao.getAllRoutinesWithTags()
        val tombstones = tombstoneDao.getAllTombstones()
        val pushed = calDavAdapter.pushRoutines(
            config = config,
            routinesWithTags = routinesWithTags,
            profileNamesById = profilesById,
            tombstones = tombstones,
        ).getOrThrow()

        return formatSyncSummary("CalDAV", mergeStats, pushed)
    }

    private suspend fun mergeCalDavTodos(remoteTodos: List<CalDavTodoItem>): MergeStats {
        if (remoteTodos.isEmpty()) return MergeStats()
        var inserted = 0
        var updated = 0
        val tombstonesByUuid = tombstoneDao.getAllTombstones().associateBy { it.syncUuid }
        val profiles = profileDao.getAllProfiles()
        val settings = settingsDataStore.settingsFlow.first()
        val fallbackProfileId = profiles.firstOrNull { it.id == settings.activeProfileId }?.id
            ?: profiles.firstOrNull()?.id
            ?: 1L

        for (item in remoteTodos) {
            val tomb = tombstonesByUuid[item.syncUuid]
            if (tomb != null && tomb.deletedAtMillis >= item.lastModifiedMillis) continue

            val local = routineDao.getRoutineBySyncUuid(item.syncUuid)
            if (local == null) {
                val targetProfileId = profiles.firstOrNull {
                    item.profileName != null && it.name.equals(item.profileName, ignoreCase = true)
                }?.id ?: fallbackProfileId
                val newRoutine = RoutineEntity(
                    profileId = targetProfileId,
                    name = item.summary,
                    notes = item.description,
                    iconKey = item.iconKey ?: "schedule",
                    colorArgb = item.colorArgb ?: TagPalette[0].value.toLong(),
                    ruleType = item.ruleType ?: ScheduleRuleType.AFTER_COMPLETION,
                    setTimesJson = item.setTimes?.toJson()?.toString(),
                    intervalMinutes = (item.intervalMinutes ?: 180).coerceAtLeast(1),
                    alertQuality = item.alertQuality ?: AlertQuality.STANDARD_NOTIFICATION,
                    isActive = item.isActive ?: (item.status != "CANCELLED"),
                    nextDueAtMillis = item.dueAtMillis,
                    lastLoggedAtMillis = item.completedAtMillis,
                    syncUuid = item.syncUuid,
                    updatedAtMillis = item.lastModifiedMillis.coerceAtLeast(System.currentTimeMillis()),
                )
                routineDao.insertRoutine(newRoutine)
                inserted++
            } else if (item.lastModifiedMillis > local.updatedAtMillis) {
                if (item.status == "COMPLETED" &&
                    item.completedAtMillis != null &&
                    item.completedAtMillis > (local.lastLoggedAtMillis ?: 0L) + 1_000L
                ) {
                    repository.logRoutine(
                        routineId = local.id,
                        note = "Completed via CalDAV",
                        loggedAtMillis = item.completedAtMillis,
                    )
                    updated++
                } else {
                    val updatedRoutine = local.copy(
                        name = item.summary,
                        notes = item.description,
                        isActive = item.isActive ?: (item.status != "CANCELLED"),
                        nextDueAtMillis = item.dueAtMillis ?: local.nextDueAtMillis,
                        updatedAtMillis = item.lastModifiedMillis,
                    )
                    routineDao.updateRoutine(updatedRoutine)
                    updated++
                }
            }
        }
        if (inserted > 0 || updated > 0) {
            repository.rescheduleAllReminders()
        }
        return MergeStats(insertedCount = inserted, updatedCount = updated)
    }

    private suspend fun buildSavedDavConfig(): DavConnectionConfig {
        val settings = settingsDataStore.settingsFlow.first()
        val password = settingsDataStore.getDecryptedDavPassword()
        return DavConnectionConfig(
            serverUrl = settings.davServerUrl,
            username = settings.davUsername,
            password = password,
            webDavRemotePath = settings.davRemotePath,
            calDavCollectionUrl = settings.calDavCollectionUrl,
            allowInsecureHttp = settings.davAllowInsecureHttp,
        )
    }

    suspend fun exportBackupToUri(
        contentResolver: ContentResolver,
        uri: Uri,
        fileName: String,
    ): Result<BackupPreview> = withContext(Dispatchers.IO) {
        try {
            val snapshot = snapshotStore.exportSnapshot(includeSettings = true)
            val stream = contentResolver.openOutputStream(uri)
                ?: throw IOException("Unable to open destination file for writing.")
            stream.use { BackupJsonCodec.writeToStream(snapshot, it) }
            settingsDataStore.recordBackupExported(snapshot.exportedAtMillis)
            Result.success(
                BackupPreview(
                    displayName = fileName,
                    schemaVersion = snapshot.schemaVersion,
                    exportedAtMillis = snapshot.exportedAtMillis,
                    profileCount = snapshot.profiles.size,
                    routineCount = snapshot.routines.size,
                    tagCount = snapshot.tags.size,
                    logCount = snapshot.eventLogs.size,
                    snapshot = snapshot,
                ),
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun readBackupPreviewFromUri(
        contentResolver: ContentResolver,
        uri: Uri,
        displayName: String,
    ): Result<BackupPreview> = withContext(Dispatchers.IO) {
        try {
            val stream = contentResolver.openInputStream(uri)
                ?: throw IOException("Unable to open selected backup file.")
            val preview = stream.use { BackupJsonCodec.readPreviewFromStream(displayName, it) }
            Result.success(preview)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun restoreFromBackup(
        snapshot: CadenceSyncSnapshot,
        mode: RestoreMode,
    ): Result<MergeStats> {
        return try {
            val stats = when (mode) {
                RestoreMode.MERGE_LATEST_WINS -> snapshotStore.mergeSnapshot(
                    remote = snapshot,
                    applyPortableSettings = false,
                )
                RestoreMode.REPLACE_ALL -> snapshotStore.replaceWithSnapshot(snapshot)
            }
            onLocalDataChanged()
            Result.success(stats)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun formatSyncSummary(providerName: String, merge: MergeStats, pushed: Int): String {
        val pulled = merge.insertedCount + merge.updatedCount + merge.deletedCount
        return when {
            pulled == 0 && pushed == 0 -> "$providerName is up to date"
            pulled > 0 && pushed > 0 -> "$providerName synced ($pulled pulled, $pushed pushed)"
            pulled > 0 -> "$providerName pulled $pulled update${if (pulled == 1) "" else "s"}"
            else -> "$providerName pushed $pushed item${if (pushed == 1) "" else "s"}"
        }
    }
}
