package com.example

import com.example.data.local.entity.ScheduleRuleType
import com.example.data.local.entity.SyncEntityType
import com.example.data.sync.BackupJsonCodec
import com.example.data.sync.CadenceSyncSnapshot
import com.example.data.sync.PortableSettingsPayload
import com.example.data.sync.SyncConflictResolver
import com.example.data.sync.SyncConflictResolver.SyncFileGroup
import com.example.data.sync.SyncConflictResolver.SyncFolderFile
import com.example.data.sync.SyncRoutineRecord
import com.example.data.sync.SyncTombstoneRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Mirrors web/tests/syncConflictResolver.test.ts. Keep the cases in step. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SyncConflictResolverTest {

    private val canonical = "cadence-sync.json"
    private val isCanonical = { n: String -> n == canonical }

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
        createdAtMillis = 1000L,
        updatedAtMillis = updatedAtMillis,
    )

    private fun tombstone(syncUuid: String, deletedAtMillis: Long) =
        SyncTombstoneRecord(syncUuid, SyncEntityType.ROUTINE, deletedAtMillis)

    private fun snapshot(
        deviceId: String,
        exportedAtMillis: Long,
        routines: List<SyncRoutineRecord> = emptyList(),
        tombstones: List<SyncTombstoneRecord> = emptyList(),
        settings: PortableSettingsPayload? = null,
        schemaVersion: Int = 1,
    ) = CadenceSyncSnapshot(
        schemaVersion = schemaVersion,
        exportedAtMillis = exportedAtMillis,
        deviceId = deviceId,
        settings = settings,
        routines = routines,
        tombstones = tombstones,
    )

    private fun file(name: String, s: CadenceSyncSnapshot) = SyncFolderFile(name, BackupJsonCodec.encode(s, pretty = false))

    private fun names(s: CadenceSyncSnapshot) = s.routines.map { "${it.syncUuid}:${it.name}" }

    @Test
    fun recognisesConflictedCopiesFromCommonSyncClients() {
        listOf(
            "cadence-sync (conflicted copy).json",
            "cadence-sync (Alex's conflicted copy 2026-12-13).json",
            "cadence-sync (Alex's conflicted copy 2026-12-13 (1)).json",
            "cadence-sync (conflicted copy 2026-12-13 090512).json",
            "cadence-sync (SFConflict alex@example.com 2026-12-13-09-05-12).json",
            "cadence-sync.sync-conflict-20261213-090512-ABCDEF7.json",
            "cadence-sync (1).json",
            "cadence-sync 2.json",
            "cadence-sync-DESKTOP-AB12CD.json",
            "cadence-sync (conflicted copy) (1).json",
        ).forEach { assertEquals(it, canonical, SyncConflictResolver.conflictBaseName(it, isCanonical)) }
    }

    @Test
    fun doesNotTreatOtherFilesAsConflictedCopies() {
        listOf(
            canonical,
            "other.json",
            "cadence-sync.json.tmp",
            "cadence-syncx.json",
            "cadence-sync (1).txt",
            "notes (conflicted copy).json",
        ).forEach { assertNull(it, SyncConflictResolver.conflictBaseName(it, isCanonical)) }
    }

    @Test
    fun groupsPerDeviceFilesWithTheirCopies() {
        val a = "device-3f2a1b4c-0000-4000-8000-000000000001.json"
        val b = "device-3f2a1b4c-0000-4000-8000-000000000002.json"
        val isDeviceFile = { n: String -> Regex("""^device-[0-9a-f-]{36}\.json$""").matches(n) }
        val groups = SyncConflictResolver.groupSyncFiles(
            listOf(
                a,
                "device-3f2a1b4c-0000-4000-8000-000000000001 (conflicted copy).json",
                b,
                "device-3f2a1b4c-0000-4000-8000-000000000003 2.json",
                "README.md",
            ),
            isDeviceFile,
        )
        assertEquals(
            listOf(
                SyncFileGroup(a, true, listOf("device-3f2a1b4c-0000-4000-8000-000000000001 (conflicted copy).json")),
                SyncFileGroup(b, true, emptyList()),
                SyncFileGroup(
                    "device-3f2a1b4c-0000-4000-8000-000000000003.json",
                    false,
                    listOf("device-3f2a1b4c-0000-4000-8000-000000000003 2.json"),
                ),
            ),
            groups,
        )
    }

    @Test
    fun newestEditWinsRegardlessOfInputOrder() {
        val s1 = snapshot("phone", 100, routines = listOf(routine("r1", "Old", 10), routine("r2", "Only on phone", 10)))
        val s2 = snapshot("laptop", 200, routines = listOf(routine("r1", "New", 20)))
        val s3 = snapshot("tablet", 150, routines = listOf(routine("r3", "Only on tablet", 5)))
        for (order in listOf(listOf(s1, s2, s3), listOf(s3, s2, s1), listOf(s2, s1, s3))) {
            val merged = SyncConflictResolver.mergeSnapshots(order, "resolver")
            assertEquals(listOf("r1:New", "r2:Only on phone", "r3:Only on tablet"), names(merged))
            assertEquals("resolver", merged.deviceId)
            assertEquals(200L, merged.exportedAtMillis)
        }
    }

    @Test
    fun tombstonesDeleteOlderEditsButNotNewerOnes() {
        val merged = SyncConflictResolver.mergeSnapshots(
            listOf(
                snapshot("a", 100, routines = listOf(routine("gone", "Deleted", 10), routine("kept", "Edited after delete", 30))),
                snapshot("b", 100, tombstones = listOf(tombstone("gone", 10), tombstone("kept", 20))),
            ),
            "resolver",
        )
        assertEquals(listOf("kept:Edited after delete"), names(merged))
        assertEquals(listOf("gone", "kept"), merged.tombstones.map { it.syncUuid })
    }

    @Test
    fun tiesGoToLaterExportThenLargerDeviceId() {
        val laterExport = SyncConflictResolver.mergeSnapshots(
            listOf(
                snapshot("zzz", 100, routines = listOf(routine("r1", "Earlier export", 50))),
                snapshot("aaa", 200, routines = listOf(routine("r1", "Later export", 50))),
            ),
            "x",
        )
        assertEquals(listOf("r1:Later export"), names(laterExport))

        val largerDevice = SyncConflictResolver.mergeSnapshots(
            listOf(
                snapshot("bbb", 100, routines = listOf(routine("r1", "From bbb", 50))),
                snapshot("aaa", 100, routines = listOf(routine("r1", "From aaa", 50))),
            ),
            "x",
        )
        assertEquals(listOf("r1:From bbb"), names(largerDevice))
    }

    @Test
    fun settingsComeFromLatestSnapshotThatHasThem() {
        val merged = SyncConflictResolver.mergeSnapshots(
            listOf(
                snapshot("a", 100, settings = PortableSettingsPayload(defaultSnoozeMinutes = 5)),
                snapshot("b", 300, settings = null),
                snapshot("c", 200, settings = PortableSettingsPayload(defaultSnoozeMinutes = 15)),
            ),
            "x",
        )
        assertEquals(15, merged.settings?.defaultSnoozeMinutes)
    }

    @Test
    fun resolvesFileAndCopiesSkippingOnesStillSyncing() {
        val resolution = SyncConflictResolver.resolveSyncConflicts(
            listOf(
                file(canonical, snapshot("phone", 100, routines = listOf(routine("r1", "Phone", 10)))),
                file("cadence-sync (conflicted copy).json", snapshot("laptop", 200, routines = listOf(routine("r2", "Laptop", 20)))),
                SyncFolderFile("cadence-sync 2.json", ""),
                SyncFolderFile("cadence-sync (1).json", """{"schemaVersion": 1, "profiles": ["""),
                file("unrelated.json", snapshot("other", 300, routines = listOf(routine("r9", "Ignored", 99)))),
            ),
            canonical,
            "resolver",
        )
        assertTrue(resolution.hadConflicts)
        assertEquals(listOf("r1:Phone", "r2:Laptop"), names(resolution.merged!!))
        assertEquals(listOf("cadence-sync (conflicted copy).json"), resolution.absorbed)
        assertEquals(listOf("cadence-sync (1).json", "cadence-sync 2.json"), resolution.skipped.map { it.name })
    }

    @Test
    fun leavesEverythingAloneWhenCanonicalCannotBeRead() {
        val resolution = SyncConflictResolver.resolveSyncConflicts(
            listOf(
                SyncFolderFile(canonical, """{"truncated"""),
                file("cadence-sync (1).json", snapshot("laptop", 200, routines = listOf(routine("r2", "Laptop", 20)))),
            ),
            canonical,
            "resolver",
        )
        assertNull(resolution.merged)
        assertEquals(emptyList<String>(), resolution.absorbed)
        assertEquals(listOf(canonical), resolution.skipped.map { it.name })
    }

    @Test
    fun skipsCopiesWrittenByNewerSchema() {
        val resolution = SyncConflictResolver.resolveSyncConflicts(
            listOf(
                file(canonical, snapshot("phone", 100, routines = listOf(routine("r1", "Phone", 10)))),
                file("cadence-sync (1).json", snapshot("future", 200, routines = listOf(routine("r2", "Future", 20)), schemaVersion = 3)),
            ),
            canonical,
            "resolver",
        )
        assertEquals(listOf("r1:Phone"), names(resolution.merged!!))
        assertEquals(emptyList<String>(), resolution.absorbed)
        assertTrue(resolution.skipped.single().reason.contains("newer version"))
    }

    @Test
    fun loneFileHasNoConflictsAndOrphanedCopiesStillMerge() {
        val lone = SyncConflictResolver.resolveSyncConflicts(
            listOf(file(canonical, snapshot("phone", 100, routines = listOf(routine("r1", "Phone", 10))))),
            canonical,
            "resolver",
        )
        assertEquals(false, lone.hadConflicts)
        assertEquals(emptyList<String>(), lone.absorbed)

        val orphaned = SyncConflictResolver.resolveSyncConflicts(
            listOf(
                file("cadence-sync 2.json", snapshot("a", 100, routines = listOf(routine("r1", "A", 10)))),
                file("cadence-sync 3.json", snapshot("b", 200, routines = listOf(routine("r1", "B", 20)))),
            ),
            canonical,
            "resolver",
        )
        assertEquals(listOf("r1:B"), names(orphaned.merged!!))
        assertEquals(listOf("cadence-sync 2.json", "cadence-sync 3.json"), orphaned.absorbed)
    }
}
