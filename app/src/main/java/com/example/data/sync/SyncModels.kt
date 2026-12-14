package com.example.data.sync

import com.example.domain.engine.SetTimesSchedule
import com.example.data.local.entity.AlertQuality
import com.example.data.local.entity.ScheduleRuleType
import com.example.data.local.entity.SyncEntityType
import com.example.ui.theme.ThemePreference

enum class SyncProvider(
    val label: String,
    val subtitle: String,
) {
    LOCAL(
        label = "Local Only",
        subtitle = "Default — all routines & history stay on this device",
    ),
    GOOGLE_CLOUD(
        label = "Google Cloud",
        subtitle = "Sync across devices using Google Sign-In",
    ),
    WEBDAV(
        label = "WebDAV / Nextcloud",
        subtitle = "Sync encrypted JSON snapshots to your DAV server",
    ),
    CALDAV(
        label = "CalDAV Server",
        subtitle = "Sync due routines as iCalendar tasks (VTODO)",
    ),
    FOLDER(
        label = "Synced Folder",
        subtitle = "Use a folder kept in sync by Syncthing, Nextcloud, Dropbox, or similar",
    ),
}

enum class RestoreMode {
    MERGE_LATEST_WINS,
    REPLACE_ALL,
}

data class DavConnectionConfig(
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val webDavRemotePath: String = "/cadence/cadence-sync.json",
    val calDavCollectionUrl: String = "",
    val allowInsecureHttp: Boolean = false,
)

data class PortableSettingsPayload(
    val themePreference: String = ThemePreference.SYSTEM.name,
    val useDynamicColor: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val defaultLeadMinutes: Int = 0,
    val defaultSnoozeMinutes: Int = 15,
    val quietHoursEnabled: Boolean = false,
    val quietStartMinutes: Int = 22 * 60,
    val quietEndMinutes: Int = 7 * 60,
    val use24HourFormat: Boolean = false,
    val showSecondsInTimers: Boolean = true,
    val activeProfileSyncUuid: String? = null,
)

data class SyncProfileRecord(
    val syncUuid: String,
    val name: String,
    val iconKey: String,
    val colorArgb: Long,
    val packKey: String? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val isShared: Boolean = false,
    val ownerUid: String? = null,
    val inviteCode: String? = null,
    /** When the current invite code stops working (owner-facing; enforced by the rules). */
    val inviteExpiresAtMillis: Long? = null,
    val memberUids: List<String> = emptyList(),
    val memberNames: Map<String, String> = emptyMap(),
)

data class SyncTagRecord(
    val syncUuid: String,
    val profileSyncUuid: String,
    val name: String,
    val colorArgb: Long,
    val iconKey: String,
    val updatedAtMillis: Long,
)

data class SyncRoutineRecord(
    val syncUuid: String,
    val profileSyncUuid: String,
    val name: String,
    val notes: String,
    val iconKey: String,
    val colorArgb: Long,
    val ruleType: ScheduleRuleType,
    val intervalMinutes: Int,
    val loopWindowStartMinutes: Int,
    val loopWindowEndMinutes: Int,
    val dependsOnSyncUuid: String? = null,
    val dependencyDelayMinutes: Int = 0,
    val reminderEnabled: Boolean = true,
    val alertQuality: AlertQuality = AlertQuality.STANDARD_NOTIFICATION,
    val reminderOffsetMinutes: Int = 0,
    val customReminderText: String = "",
    val isActive: Boolean = true,
    val nextDueAtMillis: Long? = null,
    val lastLoggedAtMillis: Long? = null,
    val snoozedUntilMillis: Long? = null,
    val tagSyncUuids: List<String> = emptyList(),
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    /** The schedule for SET_TIMES routines. */
    val setTimes: SetTimesSchedule? = null,
)

data class SyncEventLogRecord(
    val syncUuid: String,
    val profileSyncUuid: String,
    val routineSyncUuid: String? = null,
    val routineNameSnapshot: String,
    val routineIconSnapshot: String,
    val routineColorArgb: Long,
    val loggedAtMillis: Long,
    val elapsedSincePreviousMillis: Long? = null,
    val triggeredByRoutineName: String? = null,
    val triggeredDownstreamNames: String = "",
    val tagSyncUuidsCsv: String = "",
    val note: String = "",
    val loggedByUid: String? = null,
    val loggedByName: String? = null,
    val updatedAtMillis: Long,
)

data class SyncTombstoneRecord(
    val syncUuid: String,
    val entityType: SyncEntityType,
    val deletedAtMillis: Long,
)

data class CadenceSyncSnapshot(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAtMillis: Long = System.currentTimeMillis(),
    val deviceId: String = "",
    val settings: PortableSettingsPayload? = null,
    val profiles: List<SyncProfileRecord> = emptyList(),
    val tags: List<SyncTagRecord> = emptyList(),
    val routines: List<SyncRoutineRecord> = emptyList(),
    val eventLogs: List<SyncEventLogRecord> = emptyList(),
    val tombstones: List<SyncTombstoneRecord> = emptyList(),
) {
    companion object {
        // 2: routines can use SET_TIMES and carry `setTimes`. Exports say 2 only when a routine
        // uses it; older apps skip those files instead of dropping the schedule.
        const val CURRENT_SCHEMA_VERSION = 2

        /** The schema a snapshot needs: 2 once a routine uses At Set Times, else 1. */
        fun schemaFor(routines: List<SyncRoutineRecord>): Int =
            if (routines.any { it.ruleType == ScheduleRuleType.SET_TIMES }) CURRENT_SCHEMA_VERSION else 1
    }
}

data class BackupPreview(
    val displayName: String,
    val schemaVersion: Int,
    val exportedAtMillis: Long,
    val profileCount: Int,
    val routineCount: Int,
    val tagCount: Int,
    val logCount: Int,
    val snapshot: CadenceSyncSnapshot,
)

data class MergeStats(
    val insertedCount: Int = 0,
    val updatedCount: Int = 0,
    val deletedCount: Int = 0,
) {
    val totalChanges: Int get() = insertedCount + updatedCount + deletedCount
}

sealed interface SyncOperationState {
    data object Idle : SyncOperationState
    data object Syncing : SyncOperationState
    data class Success(val message: String, val timestampMillis: Long) : SyncOperationState
    data class Error(val message: String) : SyncOperationState
}

sealed interface DavTestState {
    data object Idle : DavTestState
    data object Testing : DavTestState
    data class Success(val message: String) : DavTestState
    data class Failure(val message: String) : DavTestState
}
