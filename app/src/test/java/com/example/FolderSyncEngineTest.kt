package com.example

import com.example.data.local.entity.ScheduleRuleType
import com.example.data.local.entity.SyncEntityType
import com.example.data.sync.BackupJsonCodec
import com.example.data.sync.CadenceSyncSnapshot
import com.example.data.sync.FolderSyncEngine
import com.example.data.sync.FolderSyncEngine.ARCHIVE_DIR
import com.example.data.sync.FolderSyncEngine.DEVICES_DIR
import com.example.data.sync.FolderSyncEngine.MANIFEST_NAME
import com.example.data.sync.FolderSyncEngine.deviceFileName
import com.example.data.sync.FolderSyncException
import com.example.data.sync.FolderSyncHost
import com.example.data.sync.FolderSyncResult
import com.example.data.sync.FolderSyncState
import com.example.data.sync.MergeStats
import com.example.data.sync.SyncConflictResolver
import com.example.data.sync.SyncRoutineRecord
import com.example.data.sync.SyncTombstoneRecord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset

/** Mirrors web/tests/folderSyncEngine.test.ts. Keep the cases in step. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FolderSyncEngineTest {

    private val day = 24L * 60 * 60 * 1000
    private val idA = "aaaaaaaa-0000-4000-8000-000000000001"
    private val idB = "bbbbbbbb-0000-4000-8000-000000000002"
    private val idNew = "cccccccc-0000-4000-8000-000000000003"
    private val t0 = LocalDate.of(2026, 12, 13).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun routine(syncUuid: String, name: String, updatedAtMillis: Long) = SyncRoutineRecord(
        syncUuid = syncUuid,
        profileSyncUuid = "profile-1",
        name = name,
        notes = "",
        iconKey = "schedule",
        colorArgb = -11042731L,
        ruleType = ScheduleRuleType.AFTER_COMPLETION,
        intervalMinutes = 180,
        loopWindowStartMinutes = 420,
        loopWindowEndMinutes = 1260,
        createdAtMillis = 1L,
        updatedAtMillis = updatedAtMillis,
    )

    /** A device with a local database (kept as a snapshot) and its own engine state. */
    private inner class Device(val folder: MemorySyncFolder, deviceId: String, private val nextId: String = idNew) {
        var db = CadenceSyncSnapshot(schemaVersion = 1, exportedAtMillis = 0, deviceId = deviceId)
        var state = FolderSyncState.initial(deviceId)
        var now = t0

        fun add(r: SyncRoutineRecord) {
            db = db.copy(routines = db.routines.filter { it.syncUuid != r.syncUuid } + r)
        }

        fun delete(syncUuid: String, at: Long) {
            db = db.copy(
                routines = db.routines.filter { it.syncUuid != syncUuid },
                tombstones = db.tombstones + SyncTombstoneRecord(syncUuid, SyncEntityType.ROUTINE, at),
            )
        }

        fun names() = db.routines.map { it.name }.sorted()

        fun sync(): FolderSyncResult = runBlocking {
            val result = FolderSyncEngine.run(folder, state, object : FolderSyncHost {
                override suspend fun exportLocal() = db
                override suspend fun applyRemote(snapshot: CadenceSyncSnapshot): MergeStats {
                    val before = db.routines.size
                    db = SyncConflictResolver.mergeSnapshots(listOf(db, snapshot), db.deviceId)
                    return MergeStats(insertedCount = maxOf(0, db.routines.size - before))
                }
                override fun newDeviceId() = nextId
                override fun nowMillis() = now
            })
            state = result.state
            db = db.copy(deviceId = result.state.deviceId)
            result
        }
    }

    private fun devicePath(id: String) = "$DEVICES_DIR/${deviceFileName(id)}"

    @Test
    fun firstSyncSetsUpFolderAndUnchangedSecondSyncWritesNothing() {
        val folder = MemorySyncFolder()
        val a = Device(folder, idA)
        a.add(routine("r1", "Feed", 10))

        val first = a.sync()
        assertTrue(first.wroteOwnFile)
        assertTrue(MANIFEST_NAME in folder.files)
        assertEquals(listOf(deviceFileName(idA)), folder.names(DEVICES_DIR))

        folder.writes.clear()
        a.now += 60_000
        val second = a.sync()
        assertFalse(second.wroteOwnFile)
        assertEquals(emptyList<String>(), folder.writes)
    }

    @Test
    fun twoDevicesExchangeDataThroughTheFolder() {
        val folder = MemorySyncFolder()
        val a = Device(folder, idA)
        val b = Device(folder, idB)
        a.add(routine("r1", "Feed", 10))
        b.add(routine("r2", "Nap", 10))

        a.sync()
        val bResult = b.sync()
        assertEquals(listOf("Feed", "Nap"), b.names())
        assertEquals(1, bResult.otherDeviceCount)

        a.sync()
        assertEquals(listOf("Feed", "Nap"), a.names())
    }

    @Test
    fun deletionsSpreadToOtherDevices() {
        val folder = MemorySyncFolder()
        val a = Device(folder, idA)
        val b = Device(folder, idB)
        a.add(routine("r1", "Feed", 10))
        a.sync()
        b.sync()
        assertEquals(listOf("Feed"), b.names())

        a.delete("r1", 20)
        a.sync()
        b.sync()
        assertEquals(emptyList<String>(), b.names())
    }

    @Test
    fun anotherDevicesUnchangedFileIsNotReadAgain() {
        val folder = MemorySyncFolder()
        val a = Device(folder, idA)
        val b = Device(folder, idB)
        a.add(routine("r1", "Feed", 10))
        a.sync()
        b.sync()

        folder.reads.clear()
        b.sync()
        assertFalse(devicePath(idA) in folder.reads)
    }

    @Test
    fun mergesAndArchivesConflictedCopiesOfOurOwnFile() {
        val folder = MemorySyncFolder()
        val a = Device(folder, idA)
        a.add(routine("r1", "Feed", 10))
        a.sync()

        val copyName = "$idA (conflicted copy).json"
        val lost = a.db.copy(exportedAtMillis = t0 - 1, routines = listOf(routine("r1", "Feed", 10), routine("r2", "Lost edit", 11)))
        folder.put("$DEVICES_DIR/$copyName", BackupJsonCodec.encode(lost, pretty = false))

        a.now += day
        val result = a.sync()
        assertEquals(listOf("Feed", "Lost edit"), a.names())
        assertEquals(listOf(copyName), result.archived)
        assertTrue(result.wroteOwnFile)
        assertEquals(listOf(deviceFileName(idA)), folder.names(DEVICES_DIR))
        assertTrue("$ARCHIVE_DIR/2026-12-14/$copyName" in folder.files)
    }

    @Test
    fun fileStillSyncingIsSkippedThenMergedOnceComplete() {
        val folder = MemorySyncFolder()
        val a = Device(folder, idA)
        val b = Device(folder, idB)
        b.add(routine("r2", "Nap", 10))
        b.sync()

        val full = folder.files.getValue(devicePath(idB)).content
        folder.put(devicePath(idB), full.take(20))
        val partial = a.sync()
        assertEquals(listOf(deviceFileName(idB)), partial.skipped.map { it.name })
        assertEquals(emptyList<String>(), a.names())

        folder.put(devicePath(idB), full)
        a.sync()
        assertEquals(listOf("Nap"), a.names())
    }

    @Test
    fun installSharingOurDeviceIdMovesToNewOneAndKeepsBothFiles() {
        val folder = MemorySyncFolder()
        val a = Device(folder, idA)
        a.add(routine("r1", "Feed", 10))
        a.sync()

        val restored = Device(folder, idA, idNew)
        restored.add(routine("r3", "Bath", 12))
        val result = restored.sync()

        assertTrue(result.deviceIdChanged)
        assertEquals(idNew, result.state.deviceId)
        assertEquals(listOf("Bath", "Feed"), restored.names())
        assertEquals(listOf(deviceFileName(idA), deviceFileName(idNew)).sorted(), folder.names(DEVICES_DIR))

        val again = a.sync()
        assertFalse(again.deviceIdChanged)
        assertEquals(listOf("Bath", "Feed"), a.names())
    }

    @Test
    fun doesNotOverwriteOurOwnFileWhileItCannotBeRead() {
        val folder = MemorySyncFolder()
        val a = Device(folder, idA)
        a.add(routine("r1", "Feed", 10))
        a.sync()

        folder.put(devicePath(idA), "")
        a.add(routine("r2", "Nap", 20))
        folder.writes.clear()
        val result = a.sync()
        assertFalse(result.wroteOwnFile)
        assertEquals(emptyList<String>(), folder.writes)
    }

    @Test
    fun refusesFoldersFromNewerCadenceAndFoldersWithOtherFiles() {
        val newer = MemorySyncFolder()
        newer.put(MANIFEST_NAME, """{"format":"cadence-folder","formatVersion":2}""")
        try {
            Device(newer, idA).sync()
            fail("expected FolderSyncException")
        } catch (e: FolderSyncException) {
            assertEquals(FolderSyncException.Kind.UNSUPPORTED_FOLDER, e.kind)
        }
        assertEquals(emptyList<String>(), newer.names(DEVICES_DIR))

        val foreign = MemorySyncFolder()
        foreign.put("Taxes 2026.pdf", "%PDF")
        try {
            Device(foreign, idA).sync()
            fail("expected FolderSyncException")
        } catch (e: FolderSyncException) {
            assertEquals(FolderSyncException.Kind.NOT_A_CADENCE_FOLDER, e.kind)
        }
        assertFalse(MANIFEST_NAME in foreign.files)
    }

    @Test
    fun prunesArchivedCopiesAfter30Days() {
        val folder = MemorySyncFolder()
        folder.put("$ARCHIVE_DIR/2026-10-01/old.json", "{}")
        folder.put("$ARCHIVE_DIR/2026-12-01/recent.json", "{}")
        Device(folder, idA).sync()
        assertFalse("$ARCHIVE_DIR/2026-10-01/old.json" in folder.files)
        assertTrue("$ARCHIVE_DIR/2026-12-01/recent.json" in folder.files)
    }

    @Test
    fun reportsDevicesThatHaveNotSyncedIn90Days() {
        val folder = MemorySyncFolder()
        val old = Device(folder, idB)
        old.now = t0 - (FolderSyncEngine.STALE_DEVICE_DAYS + 1) * day
        old.add(routine("r2", "Nap", 10))
        old.sync()

        val a = Device(folder, idA)
        assertEquals(listOf(idB), a.sync().staleDevices.map { it.deviceId })
        assertEquals(listOf(idB), a.sync().staleDevices.map { it.deviceId })
    }

    @Test
    fun stateSurvivesJsonRoundTrip() {
        val folder = MemorySyncFolder()
        val a = Device(folder, idA)
        val b = Device(folder, idB)
        a.add(routine("r1", "Feed", 10))
        a.sync()
        b.sync()
        val restored = FolderSyncState.fromJson(b.state.toJson(), "ignored")
        assertEquals(b.state, restored)
        assertEquals(FolderSyncState.initial(idA), FolderSyncState.fromJson("not json", idA))
    }
}
