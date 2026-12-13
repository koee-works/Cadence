package com.example

import android.app.Application
import com.example.data.local.CadenceDatabase
import com.example.data.preferences.SettingsDataStore
import com.example.data.repository.CadenceRepository
import com.example.data.sync.CalDavSyncAdapter
import com.example.data.sync.GoogleCloudSyncAdapter
import com.example.data.sync.SyncCoordinator
import com.example.data.sync.SyncSnapshotStore
import com.example.data.sync.WebDavSyncAdapter
import com.example.notifications.NotificationHelper
import com.example.notifications.ReminderScheduler

class CadenceApplication : Application() {

    val database: CadenceDatabase by lazy { CadenceDatabase.getInstance(this) }
    val settingsDataStore: SettingsDataStore by lazy { SettingsDataStore(this) }
    val reminderScheduler: ReminderScheduler by lazy { ReminderScheduler(this) }

    val googleCloudAdapter: GoogleCloudSyncAdapter by lazy { GoogleCloudSyncAdapter(this) }

    val repository: CadenceRepository by lazy {
        CadenceRepository(
            profileDao = database.profileDao(),
            routineDao = database.routineDao(),
            tagDao = database.tagDao(),
            eventLogDao = database.eventLogDao(),
            settingsDataStore = settingsDataStore,
            reminderScheduler = reminderScheduler,
            syncTombstoneDao = database.syncTombstoneDao(),
            authorProvider = { googleCloudAdapter.currentAuthorIdentity() },
        )
    }

    val snapshotStore: SyncSnapshotStore by lazy {
        SyncSnapshotStore(
            profileDao = database.profileDao(),
            routineDao = database.routineDao(),
            tagDao = database.tagDao(),
            eventLogDao = database.eventLogDao(),
            syncTombstoneDao = database.syncTombstoneDao(),
            settingsDataStore = settingsDataStore,
            reminderScheduler = reminderScheduler,
        )
    }

    val syncCoordinator: SyncCoordinator by lazy {
        SyncCoordinator(
            database = database,
            profileDao = database.profileDao(),
            routineDao = database.routineDao(),
            tagDao = database.tagDao(),
            eventLogDao = database.eventLogDao(),
            tombstoneDao = database.syncTombstoneDao(),
            settingsDataStore = settingsDataStore,
            repository = repository,
            snapshotStore = snapshotStore,
            googleCloudAdapter = googleCloudAdapter,
            webDavAdapter = WebDavSyncAdapter(),
            calDavAdapter = CalDavSyncAdapter(),
            contentResolver = contentResolver,
        )
    }

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
        repository.setMutationListener { syncCoordinator.onLocalDataChanged() }
        syncCoordinator.startRealtimeSharedSyncObserver()
    }
}
