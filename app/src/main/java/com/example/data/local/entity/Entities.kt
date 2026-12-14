package com.example.data.local.entity

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Junction
import androidx.room.PrimaryKey
import androidx.room.Relation
import org.json.JSONObject
import java.util.UUID

enum class ScheduleRuleType {
    AFTER_COMPLETION,
    DAILY_LOOP,
    AFTER_DEPENDENCY,
    MANUAL_ONLY,
    /** Due at chosen times on chosen days; the schedule is in [RoutineEntity.setTimesJson]. */
    SET_TIMES,
}

enum class AlertQuality {
    SILENT_NOTIFICATION,
    STANDARD_NOTIFICATION,
    ALARM,
}

enum class SyncEntityType {
    PROFILE,
    ROUTINE,
    TAG,
    EVENT_LOG,
}

object SharedProfileCodec {
    fun parseMemberUids(csv: String): List<String> =
        csv.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    fun encodeMemberUids(uids: List<String>): String =
        uids.map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(",")

    fun parseMemberNames(json: String): Map<String, String> {
        if (json.isBlank()) return emptyMap()
        return try {
            val obj = JSONObject(json)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = obj.optString(key, "").trim()
                    if (key.isNotBlank() && value.isNotEmpty()) {
                        put(key, value)
                    }
                }
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun encodeMemberNames(names: Map<String, String>): String {
        if (names.isEmpty()) return ""
        val obj = JSONObject()
        names.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) {
                obj.put(k.trim(), v.trim())
            }
        }
        return obj.toString()
    }
}

@Entity(
    tableName = "profiles",
    indices = [Index(value = ["syncUuid"], unique = true)],
)
data class ProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val iconKey: String = "schedule",
    val colorArgb: Long,
    val packKey: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val syncUuid: String = UUID.randomUUID().toString(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val isShared: Boolean = false,
    val ownerUid: String? = null,
    val inviteCode: String? = null,
    /** When [inviteCode] stops working; shown to the owner, enforced by the Firestore rules. */
    val inviteExpiresAtMillis: Long? = null,
    val memberUidsCsv: String = "",
    val memberNamesJson: String = "",
) {
    fun memberUidsList(): List<String> = SharedProfileCodec.parseMemberUids(memberUidsCsv)
    fun memberNamesMap(): Map<String, String> = SharedProfileCodec.parseMemberNames(memberNamesJson)
}

@Entity(
    tableName = "routines",
    indices = [
        Index(value = ["dependsOnRoutineId"]),
        Index(value = ["profileId"]),
        Index(value = ["syncUuid"], unique = true),
    ],
)
data class RoutineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileId: Long = 1L,
    val name: String,
    val notes: String = "",
    val iconKey: String = "schedule",
    val colorArgb: Long,
    val ruleType: ScheduleRuleType = ScheduleRuleType.AFTER_COMPLETION,
    val intervalMinutes: Int = 180,
    val loopWindowStartMinutes: Int = 7 * 60,
    val loopWindowEndMinutes: Int = 21 * 60,
    val dependsOnRoutineId: Long? = null,
    val dependencyDelayMinutes: Int = 0,
    val reminderEnabled: Boolean = true,
    val alertQuality: AlertQuality = AlertQuality.STANDARD_NOTIFICATION,
    val reminderOffsetMinutes: Int = 0,
    val customReminderText: String = "",
    val isActive: Boolean = true,
    val nextDueAtMillis: Long? = null,
    val lastLoggedAtMillis: Long? = null,
    val snoozedUntilMillis: Long? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val syncUuid: String = UUID.randomUUID().toString(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    /** At Set Times schedule as JSON (SetTimesSchedule.toJson), when ruleType is SET_TIMES. */
    val setTimesJson: String? = null,
)

@Entity(
    tableName = "tags",
    indices = [
        Index(value = ["profileId"]),
        Index(value = ["syncUuid"], unique = true),
    ],
)
data class TagEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileId: Long = 1L,
    val name: String,
    val colorArgb: Long,
    val iconKey: String = "label",
    val syncUuid: String = UUID.randomUUID().toString(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "routine_tag_cross_ref",
    primaryKeys = ["routineId", "tagId"],
    foreignKeys = [
        ForeignKey(
            entity = RoutineEntity::class,
            parentColumns = ["id"],
            childColumns = ["routineId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["id"],
            childColumns = ["tagId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["tagId"])],
)
data class RoutineTagCrossRef(
    val routineId: Long,
    val tagId: Long,
)

@Entity(
    tableName = "event_logs",
    foreignKeys = [
        ForeignKey(
            entity = RoutineEntity::class,
            parentColumns = ["id"],
            childColumns = ["routineId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["routineId"]),
        Index(value = ["loggedAtMillis"]),
        Index(value = ["profileId"]),
        Index(value = ["syncUuid"], unique = true),
    ],
)
data class EventLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileId: Long = 1L,
    val routineId: Long?,
    val routineNameSnapshot: String,
    val routineIconSnapshot: String,
    val routineColorArgb: Long,
    val loggedAtMillis: Long,
    val elapsedSincePreviousMillis: Long? = null,
    val triggeredByRoutineName: String? = null,
    val triggeredDownstreamNames: String = "",
    val tagIdsCsv: String = "",
    val note: String = "",
    val loggedByUid: String? = null,
    val loggedByName: String? = null,
    val syncUuid: String = UUID.randomUUID().toString(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
)

@Entity(tableName = "sync_tombstones")
data class SyncTombstoneEntity(
    @PrimaryKey val syncUuid: String,
    val entityType: SyncEntityType,
    val deletedAtMillis: Long,
)

data class RoutineWithTagsRelation(
    @Embedded val routine: RoutineEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = RoutineTagCrossRef::class,
            parentColumn = "routineId",
            entityColumn = "tagId",
        ),
    )
    val tags: List<TagEntity>,
)
