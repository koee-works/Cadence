package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CadenceDatabase
import com.example.data.local.entity.AlertQuality
import com.example.data.local.entity.ProfileEntity
import com.example.data.local.entity.RoutineEntity
import com.example.data.local.entity.RoutineWithTagsRelation
import com.example.data.local.entity.ScheduleRuleType
import com.example.data.local.entity.SyncEntityType
import com.example.data.local.entity.TagEntity
import com.example.data.preferences.SettingsDataStore
import com.example.data.repository.CadenceRepository
import com.example.data.sync.BackupJsonCodec
import com.example.data.sync.CadenceSyncSnapshot
import com.example.data.sync.DavConnectionConfig
import com.example.data.sync.ICalVTodoCodec
import com.example.data.sync.KeystoreSecretBox
import com.example.data.sync.PortableSettingsPayload
import com.example.data.sync.SyncEventLogRecord
import com.example.data.sync.SyncProfileRecord
import com.example.data.sync.SyncRoutineRecord
import com.example.data.sync.SyncSnapshotStore
import com.example.data.sync.SyncTagRecord
import com.example.data.sync.SyncTombstoneRecord
import com.example.data.sync.WebDavSyncAdapter
import com.example.notifications.ReminderScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SyncAndBackupTest {

    private lateinit var context: Context
    private lateinit var db: CadenceDatabase
    private lateinit var settingsDataStore: SettingsDataStore
    private lateinit var reminderScheduler: ReminderScheduler
    private lateinit var repository: CadenceRepository
    private lateinit var snapshotStore: SyncSnapshotStore

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CadenceDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsDataStore = SettingsDataStore(context)
        reminderScheduler = ReminderScheduler(context)
        repository = CadenceRepository(
            profileDao = db.profileDao(),
            routineDao = db.routineDao(),
            tagDao = db.tagDao(),
            eventLogDao = db.eventLogDao(),
            settingsDataStore = settingsDataStore,
            reminderScheduler = reminderScheduler,
            syncTombstoneDao = db.syncTombstoneDao(),
        )
        snapshotStore = SyncSnapshotStore(
            profileDao = db.profileDao(),
            routineDao = db.routineDao(),
            tagDao = db.tagDao(),
            eventLogDao = db.eventLogDao(),
            syncTombstoneDao = db.syncTombstoneDao(),
            settingsDataStore = settingsDataStore,
            reminderScheduler = reminderScheduler,
        )
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun backupJsonCodec_roundTripsSnapshotAndRejectsMalformedJson() {
        val snapshot = CadenceSyncSnapshot(
            schemaVersion = 1,
            exportedAtMillis = 1_700_000_000_000L,
            deviceId = "device-abc",
            settings = PortableSettingsPayload(
                themePreference = "DARK",
                defaultSnoozeMinutes = 10,
                use24HourFormat = true,
                activeProfileSyncUuid = "prof-1",
            ),
            profiles = listOf(
                SyncProfileRecord(
                    syncUuid = "prof-1",
                    name = "Personal",
                    iconKey = "schedule",
                    colorArgb = 4281031502L,
                    packKey = "MORNING",
                    createdAtMillis = 1_699_000_000_000L,
                    updatedAtMillis = 1_699_500_000_000L,
                ),
            ),
            tags = listOf(
                SyncTagRecord(
                    syncUuid = "tag-1",
                    profileSyncUuid = "prof-1",
                    name = "Health",
                    colorArgb = 4281031502L,
                    iconKey = "favorite",
                    updatedAtMillis = 1_699_500_000_000L,
                ),
            ),
            routines = listOf(
                SyncRoutineRecord(
                    syncUuid = "rout-1",
                    profileSyncUuid = "prof-1",
                    name = "Hydrate",
                    notes = "Drink 250ml",
                    iconKey = "water_drop",
                    colorArgb = 4281031502L,
                    ruleType = ScheduleRuleType.AFTER_COMPLETION,
                    intervalMinutes = 90,
                    loopWindowStartMinutes = 420,
                    loopWindowEndMinutes = 1260,
                    alertQuality = AlertQuality.ALARM,
                    isActive = true,
                    nextDueAtMillis = 1_700_005_400_000L,
                    lastLoggedAtMillis = 1_700_000_000_000L,
                    tagSyncUuids = listOf("tag-1"),
                    createdAtMillis = 1_699_000_000_000L,
                    updatedAtMillis = 1_699_500_000_000L,
                ),
            ),
            eventLogs = listOf(
                SyncEventLogRecord(
                    syncUuid = "log-1",
                    profileSyncUuid = "prof-1",
                    routineSyncUuid = "rout-1",
                    routineNameSnapshot = "Hydrate",
                    routineIconSnapshot = "water_drop",
                    routineColorArgb = 4281031502L,
                    loggedAtMillis = 1_700_000_000_000L,
                    tagSyncUuidsCsv = "tag-1",
                    note = "Morning glass",
                    updatedAtMillis = 1_700_000_000_000L,
                ),
            ),
            tombstones = listOf(
                SyncTombstoneRecord(
                    syncUuid = "old-rout",
                    entityType = SyncEntityType.ROUTINE,
                    deletedAtMillis = 1_699_900_000_000L,
                ),
            ),
        )

        val encoded = BackupJsonCodec.encode(snapshot)
        val decoded = BackupJsonCodec.decode(encoded)

        assertEquals(1, decoded.schemaVersion)
        assertEquals("device-abc", decoded.deviceId)
        assertEquals("DARK", decoded.settings?.themePreference)
        assertEquals(true, decoded.settings?.use24HourFormat)
        assertEquals(1, decoded.profiles.size)
        assertEquals(1, decoded.tags.size)
        assertEquals(1, decoded.routines.size)
        assertEquals(AlertQuality.ALARM, decoded.routines.first().alertQuality)
        assertEquals(listOf("tag-1"), decoded.routines.first().tagSyncUuids)
        assertEquals(1, decoded.eventLogs.size)
        assertEquals(1, decoded.tombstones.size)

        var threw = false
        try {
            BackupJsonCodec.decode("""{"hello":"world"}""")
        } catch (_: Exception) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun mergeSnapshot_enforcesLatestEditWinsTombstonesAndRemapsDependencies() = runTest {
        val profileId = db.profileDao().insertProfile(
            ProfileEntity(
                name = "Personal",
                iconKey = "schedule",
                colorArgb = 4281031502L,
                syncUuid = "prof-main",
                createdAtMillis = 1_000L,
                updatedAtMillis = 1_000L,
            ),
        )
        val olderLocalRoutineId = db.routineDao().insertRoutine(
            RoutineEntity(
                profileId = profileId,
                name = "Old Local Title",
                colorArgb = 4281031502L,
                syncUuid = "rout-remote-newer",
                createdAtMillis = 1_000L,
                updatedAtMillis = 2_000L,
            ),
        )
        val newerLocalRoutineId = db.routineDao().insertRoutine(
            RoutineEntity(
                profileId = profileId,
                name = "New Local Title",
                colorArgb = 4281031502L,
                syncUuid = "rout-local-newer",
                createdAtMillis = 1_000L,
                updatedAtMillis = 9_000L,
            ),
        )
        db.routineDao().insertRoutine(
            RoutineEntity(
                profileId = profileId,
                name = "Soon To Be Deleted",
                colorArgb = 4281031502L,
                syncUuid = "rout-deleted",
                createdAtMillis = 1_000L,
                updatedAtMillis = 3_000L,
            ),
        )

        val remote = CadenceSyncSnapshot(
            profiles = listOf(
                SyncProfileRecord(
                    syncUuid = "prof-main",
                    name = "Personal",
                    iconKey = "schedule",
                    colorArgb = 4281031502L,
                    createdAtMillis = 1_000L,
                    updatedAtMillis = 1_000L,
                ),
            ),
            tags = listOf(
                SyncTagRecord(
                    syncUuid = "tag-remote",
                    profileSyncUuid = "prof-main",
                    name = "Chained",
                    colorArgb = 4281031502L,
                    iconKey = "link",
                    updatedAtMillis = 5_000L,
                ),
            ),
            routines = listOf(
                SyncRoutineRecord(
                    syncUuid = "rout-remote-newer",
                    profileSyncUuid = "prof-main",
                    name = "Remote Winner Title",
                    notes = "Updated remotely",
                    iconKey = "bolt",
                    colorArgb = 4281031502L,
                    ruleType = ScheduleRuleType.AFTER_COMPLETION,
                    intervalMinutes = 60,
                    loopWindowStartMinutes = 420,
                    loopWindowEndMinutes = 1260,
                    tagSyncUuids = listOf("tag-remote"),
                    createdAtMillis = 1_000L,
                    updatedAtMillis = 8_000L,
                ),
                SyncRoutineRecord(
                    syncUuid = "rout-local-newer",
                    profileSyncUuid = "prof-main",
                    name = "Stale Remote Title",
                    notes = "",
                    iconKey = "schedule",
                    colorArgb = 4281031502L,
                    ruleType = ScheduleRuleType.AFTER_COMPLETION,
                    intervalMinutes = 60,
                    loopWindowStartMinutes = 420,
                    loopWindowEndMinutes = 1260,
                    createdAtMillis = 1_000L,
                    updatedAtMillis = 4_000L,
                ),
                SyncRoutineRecord(
                    syncUuid = "rout-child",
                    profileSyncUuid = "prof-main",
                    name = "Downstream Follow-Up",
                    notes = "",
                    iconKey = "link",
                    colorArgb = 4281031502L,
                    ruleType = ScheduleRuleType.AFTER_DEPENDENCY,
                    intervalMinutes = 30,
                    loopWindowStartMinutes = 420,
                    loopWindowEndMinutes = 1260,
                    dependsOnSyncUuid = "rout-remote-newer",
                    dependencyDelayMinutes = 15,
                    tagSyncUuids = listOf("tag-remote"),
                    createdAtMillis = 5_000L,
                    updatedAtMillis = 5_000L,
                ),
            ),
            tombstones = listOf(
                SyncTombstoneRecord(
                    syncUuid = "rout-deleted",
                    entityType = SyncEntityType.ROUTINE,
                    deletedAtMillis = 7_000L,
                ),
            ),
        )

        val stats = snapshotStore.mergeSnapshot(remote)
        assertEquals(2, stats.insertedCount) // tag-remote + rout-child
        assertEquals(1, stats.updatedCount) // rout-remote-newer
        assertEquals(1, stats.deletedCount) // rout-deleted

        val updatedWinner = db.routineDao().getRoutineById(olderLocalRoutineId)!!
        assertEquals("Remote Winner Title", updatedWinner.name)

        val keptLocal = db.routineDao().getRoutineById(newerLocalRoutineId)!!
        assertEquals("New Local Title", keptLocal.name)

        assertNull(db.routineDao().getRoutineBySyncUuid("rout-deleted"))

        val child = db.routineDao().getRoutineBySyncUuid("rout-child")!!
        assertEquals(olderLocalRoutineId, child.dependsOnRoutineId)

        val childWithTags = db.routineDao().getAllRoutinesWithTags()
            .first { it.routine.syncUuid == "rout-child" }
        assertEquals(listOf("Chained"), childWithTags.tags.map { it.name })
    }

    @Test
    fun replaceWithSnapshot_wipesExistingDataAndRestoresBackupVerbatim() = runTest {
        db.profileDao().insertProfile(
            ProfileEntity(
                name = "Disposable Local",
                iconKey = "schedule",
                colorArgb = 4281031502L,
                syncUuid = "prof-old",
                createdAtMillis = 1_000L,
                updatedAtMillis = 1_000L,
            ),
        )

        val backup = CadenceSyncSnapshot(
            settings = PortableSettingsPayload(
                use24HourFormat = true,
                defaultSnoozeMinutes = 25,
                activeProfileSyncUuid = "prof-restored",
            ),
            profiles = listOf(
                SyncProfileRecord(
                    syncUuid = "prof-restored",
                    name = "Restored Profile",
                    iconKey = "home",
                    colorArgb = 4281031502L,
                    createdAtMillis = 2_000L,
                    updatedAtMillis = 2_000L,
                ),
            ),
            routines = listOf(
                SyncRoutineRecord(
                    syncUuid = "rout-restored",
                    profileSyncUuid = "prof-restored",
                    name = "Restored Habit",
                    notes = "Imported",
                    iconKey = "check",
                    colorArgb = 4281031502L,
                    ruleType = ScheduleRuleType.DAILY_LOOP,
                    intervalMinutes = 120,
                    loopWindowStartMinutes = 480,
                    loopWindowEndMinutes = 1200,
                    createdAtMillis = 2_000L,
                    updatedAtMillis = 2_000L,
                ),
            ),
        )

        snapshotStore.replaceWithSnapshot(backup)

        val profiles = db.profileDao().getAllProfiles()
        assertEquals(1, profiles.size)
        assertEquals("Restored Profile", profiles.first().name)
        assertNull(db.profileDao().getProfileBySyncUuid("prof-old"))

        val routines = db.routineDao().getAllRoutines()
        assertEquals(1, routines.size)
        assertEquals("Restored Habit", routines.first().name)

        val settings = settingsDataStore.settingsFlow.first()
        assertTrue(settings.use24HourFormat)
        assertEquals(25, settings.defaultSnoozeMinutes)
        assertEquals(profiles.first().id, settings.activeProfileId)
    }

    @Test
    fun repositoryDeleteRoutine_createsTombstoneForSync() = runTest {
        val profileId = db.profileDao().insertProfile(
            ProfileEntity(
                name = "Main",
                iconKey = "schedule",
                colorArgb = 4281031502L,
                syncUuid = "prof-tomb",
                createdAtMillis = 1_000L,
                updatedAtMillis = 1_000L,
            ),
        )
        val routineId = db.routineDao().insertRoutine(
            RoutineEntity(
                profileId = profileId,
                name = "Stretch",
                colorArgb = 4281031502L,
                syncUuid = "rout-to-tombstone",
                createdAtMillis = 1_000L,
                updatedAtMillis = 1_000L,
            ),
        )

        repository.deleteRoutine(routineId)

        val tomb = db.syncTombstoneDao().getAllTombstones()
            .firstOrNull { it.syncUuid == "rout-to-tombstone" }
        assertNotNull(tomb)
        assertEquals(SyncEntityType.ROUTINE, tomb?.entityType)
    }

    @Test
    fun iCalVTodoCodec_roundTripsCadenceRoutineAndParsesExternalTasks() {
        val relation = RoutineWithTagsRelation(
            routine = RoutineEntity(
                id = 5L,
                profileId = 1L,
                name = "Water Plants, Patio; Herbs",
                notes = "Line 1\nLine 2",
                iconKey = "eco",
                colorArgb = 4281031502L,
                ruleType = ScheduleRuleType.AFTER_COMPLETION,
                intervalMinutes = 720,
                alertQuality = AlertQuality.ALARM,
                isActive = true,
                nextDueAtMillis = 1_700_040_000_000L,
                lastLoggedAtMillis = 1_700_000_000_000L,
                syncUuid = "plant-uuid-42",
                updatedAtMillis = 1_700_000_000_000L,
            ),
            tags = listOf(
                TagEntity(id = 1L, profileId = 1L, name = "Home", colorArgb = 4281031502L, iconKey = "home"),
            ),
        )

        val ics = ICalVTodoCodec.encodeVTodo(relation, profileName = "Garden")
        val parsed = ICalVTodoCodec.parseVTodos(ics, href = "/dav/plant-uuid-42.ics")

        assertEquals(1, parsed.size)
        val item = parsed.first()
        assertEquals("plant-uuid-42", item.syncUuid)
        assertEquals("Water Plants, Patio; Herbs", item.summary)
        assertEquals("Line 1\nLine 2", item.description)
        assertEquals("Garden", item.profileName)
        assertEquals(AlertQuality.ALARM, item.alertQuality)
        assertEquals(720, item.intervalMinutes)
        assertEquals(listOf("Home"), item.categories)

        // External CalDAV task completed in Nextcloud Tasks
        val externalIcs = """
            BEGIN:VCALENDAR
            VERSION:2.0
            BEGIN:VTODO
            UID:external.task@nextcloud
            SUMMARY:Pay Utility Bill
            STATUS:COMPLETED
            COMPLETED:20261201T120000Z
            LAST-MODIFIED:20261201T120005Z
            END:VTODO
            END:VCALENDAR
        """.trimIndent()
        val externalParsed = ICalVTodoCodec.parseVTodos(externalIcs)
        assertEquals(1, externalParsed.size)
        assertEquals("external_task_nextcloud", externalParsed.first().syncUuid)
        assertEquals("COMPLETED", externalParsed.first().status)
        assertNotNull(externalParsed.first().completedAtMillis)
    }

    @Test
    fun keystoreSecretBoxAndWebDavHttpsEnforcement_workSafely() = runTest {
        val cipher = KeystoreSecretBox.encrypt("my-super-secret-app-pw")
        assertTrue(cipher.isNotEmpty())
        assertFalse(cipher.contains("my-super-secret-app-pw"))
        assertEquals("my-super-secret-app-pw", KeystoreSecretBox.decrypt(cipher))

        val adapter = WebDavSyncAdapter()
        val insecureResult = adapter.testConnection(
            DavConnectionConfig(
                serverUrl = "http://example.com/dav",
                allowInsecureHttp = false,
            ),
        )
        assertTrue(insecureResult.isFailure)
        assertTrue(insecureResult.exceptionOrNull()?.message?.contains("HTTPS") == true)
    }

    @Test
    fun sharedProfiles_jsonRoundTripMergeAndAuthorAttribution() = runTest {
        val sharedSnapshot = CadenceSyncSnapshot(
            schemaVersion = 1,
            exportedAtMillis = 1_700_000_500_000L,
            deviceId = "partner-device",
            profiles = listOf(
                SyncProfileRecord(
                    syncUuid = "sp-baby-leo",
                    name = "Baby Leo",
                    iconKey = "favorite",
                    colorArgb = 4281031502L,
                    isShared = true,
                    ownerUid = "alice_uid",
                    inviteCode = "H7K9-M2PQ",
                    memberUids = listOf("alice_uid", "bob_uid"),
                    memberNames = mapOf("alice_uid" to "Alice", "bob_uid" to "Bob"),
                    createdAtMillis = 1_700_000_000_000L,
                    updatedAtMillis = 1_700_000_400_000L,
                ),
            ),
            routines = listOf(
                SyncRoutineRecord(
                    syncUuid = "rout-bottle",
                    profileSyncUuid = "sp-baby-leo",
                    name = "Bottle Feed",
                    notes = "120ml",
                    iconKey = "water_drop",
                    colorArgb = 4281031502L,
                    ruleType = ScheduleRuleType.AFTER_COMPLETION,
                    intervalMinutes = 180,
                    loopWindowStartMinutes = 420,
                    loopWindowEndMinutes = 1260,
                    createdAtMillis = 1_700_000_000_000L,
                    updatedAtMillis = 1_700_000_400_000L,
                ),
            ),
            eventLogs = listOf(
                SyncEventLogRecord(
                    syncUuid = "log-bottle-1",
                    profileSyncUuid = "sp-baby-leo",
                    routineSyncUuid = "rout-bottle",
                    routineNameSnapshot = "Bottle Feed",
                    routineIconSnapshot = "water_drop",
                    routineColorArgb = 4281031502L,
                    loggedAtMillis = 1_700_000_300_000L,
                    note = "Finished well",
                    loggedByUid = "bob_uid",
                    loggedByName = "Bob",
                    updatedAtMillis = 1_700_000_300_000L,
                ),
            ),
        )

        val encoded = BackupJsonCodec.encode(sharedSnapshot)
        val decoded = BackupJsonCodec.decode(encoded)

        val decodedProfile = decoded.profiles.single()
        assertTrue(decodedProfile.isShared)
        assertEquals("alice_uid", decodedProfile.ownerUid)
        assertEquals("H7K9-M2PQ", decodedProfile.inviteCode)
        assertEquals(listOf("alice_uid", "bob_uid"), decodedProfile.memberUids)
        assertEquals("Bob", decodedProfile.memberNames["bob_uid"])
        assertEquals("bob_uid", decoded.eventLogs.single().loggedByUid)
        assertEquals("Bob", decoded.eventLogs.single().loggedByName)

        snapshotStore.mergeSnapshot(decoded)
        val localProfile = db.profileDao().getProfileBySyncUuid("sp-baby-leo")!!
        assertTrue(localProfile.isShared)
        assertEquals("alice_uid", localProfile.ownerUid)
        assertEquals("H7K9-M2PQ", localProfile.inviteCode)
        assertEquals(listOf("alice_uid", "bob_uid"), localProfile.memberUidsList())
        assertEquals("Alice", localProfile.memberNamesMap()["alice_uid"])

        val logs = db.eventLogDao().getLogsByProfileId(localProfile.id)
        assertEquals(1, logs.size)
        assertEquals("bob_uid", logs.first().loggedByUid)
        assertEquals("Bob", logs.first().loggedByName)

        // Leaving a shared profile removes local copy without creating a global PROFILE tombstone
        repository.leaveSharedProfileLocally(localProfile.id)
        assertNull(db.profileDao().getProfileBySyncUuid("sp-baby-leo"))
        val profileTombstone = db.syncTombstoneDao().getAllTombstones()
            .firstOrNull { it.syncUuid == "sp-baby-leo" && it.entityType == SyncEntityType.PROFILE }
        assertNull(profileTombstone)
    }
}
