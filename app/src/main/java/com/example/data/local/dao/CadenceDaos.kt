package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.data.local.entity.EventLogEntity
import com.example.data.local.entity.ProfileEntity
import com.example.data.local.entity.RoutineEntity
import com.example.data.local.entity.RoutineTagCrossRef
import com.example.data.local.entity.RoutineWithTagsRelation
import com.example.data.local.entity.SyncTombstoneEntity
import com.example.data.local.entity.TagEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profiles ORDER BY createdAtMillis ASC, id ASC")
    fun observeAllProfiles(): Flow<List<ProfileEntity>>

    @Query("SELECT * FROM profiles ORDER BY createdAtMillis ASC, id ASC")
    suspend fun getAllProfiles(): List<ProfileEntity>

    @Query("SELECT * FROM profiles WHERE id = :profileId")
    suspend fun getProfileById(profileId: Long): ProfileEntity?

    @Query("SELECT * FROM profiles WHERE syncUuid = :syncUuid LIMIT 1")
    suspend fun getProfileBySyncUuid(syncUuid: String): ProfileEntity?

    @Query("SELECT COUNT(*) FROM profiles")
    suspend fun getProfileCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProfile(profile: ProfileEntity): Long

    @Update
    suspend fun updateProfile(profile: ProfileEntity)

    @Query("DELETE FROM profiles WHERE id = :profileId")
    suspend fun deleteProfileById(profileId: Long)

    @Query("DELETE FROM profiles")
    suspend fun deleteAllProfiles()
}

@Dao
interface RoutineDao {
    @Transaction
    @Query("SELECT * FROM routines ORDER BY isActive DESC, createdAtMillis ASC")
    fun observeAllRoutinesWithTags(): Flow<List<RoutineWithTagsRelation>>

    @Transaction
    @Query("SELECT * FROM routines ORDER BY isActive DESC, createdAtMillis ASC")
    suspend fun getAllRoutinesWithTags(): List<RoutineWithTagsRelation>

    @Query("SELECT * FROM routines ORDER BY createdAtMillis ASC, id ASC")
    suspend fun getAllRoutines(): List<RoutineEntity>

    @Transaction
    @Query("SELECT * FROM routines WHERE id = :routineId")
    fun observeRoutineWithTags(routineId: Long): Flow<RoutineWithTagsRelation?>

    @Transaction
    @Query("SELECT * FROM routines WHERE id = :routineId")
    suspend fun getRoutineWithTags(routineId: Long): RoutineWithTagsRelation?

    @Query("SELECT * FROM routines WHERE id = :routineId")
    suspend fun getRoutineById(routineId: Long): RoutineEntity?

    @Query("SELECT * FROM routines WHERE syncUuid = :syncUuid LIMIT 1")
    suspend fun getRoutineBySyncUuid(syncUuid: String): RoutineEntity?

    @Query("SELECT * FROM routines WHERE profileId = :profileId")
    suspend fun getRoutinesByProfileId(profileId: Long): List<RoutineEntity>

    @Query("SELECT * FROM routines WHERE dependsOnRoutineId = :parentId AND isActive = 1")
    suspend fun getDependentRoutines(parentId: Long): List<RoutineEntity>

    @Query("SELECT * FROM routines WHERE isActive = 1 AND reminderEnabled = 1 AND nextDueAtMillis IS NOT NULL")
    suspend fun getRoutinesWithPendingReminders(): List<RoutineEntity>

    @Query("SELECT COUNT(*) FROM routines")
    suspend fun getRoutineCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRoutine(routine: RoutineEntity): Long

    @Update
    suspend fun updateRoutine(routine: RoutineEntity)

    @Query("DELETE FROM routines WHERE id = :routineId")
    suspend fun deleteRoutineById(routineId: Long)

    @Query("DELETE FROM routines WHERE profileId = :profileId")
    suspend fun deleteRoutinesByProfileId(profileId: Long)

    @Query("DELETE FROM routines")
    suspend fun deleteAllRoutines()

    @Query("DELETE FROM routine_tag_cross_ref WHERE routineId = :routineId")
    suspend fun clearTagsForRoutine(routineId: Long)

    @Query("DELETE FROM routine_tag_cross_ref")
    suspend fun deleteAllCrossRefs()

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRoutineTagCrossRefs(refs: List<RoutineTagCrossRef>)

    @Transaction
    suspend fun setRoutineTags(routineId: Long, tagIds: List<Long>) {
        clearTagsForRoutine(routineId)
        if (tagIds.isNotEmpty()) {
            insertRoutineTagCrossRefs(
                tagIds.distinct().map { tagId -> RoutineTagCrossRef(routineId = routineId, tagId = tagId) },
            )
        }
    }
}

@Dao
interface TagDao {
    @Query("SELECT * FROM tags ORDER BY name COLLATE NOCASE ASC")
    fun observeAllTags(): Flow<List<TagEntity>>

    @Query("SELECT * FROM tags ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAllTags(): List<TagEntity>

    @Query("SELECT * FROM tags WHERE profileId = :profileId ORDER BY name COLLATE NOCASE ASC")
    suspend fun getTagsByProfileId(profileId: Long): List<TagEntity>

    @Query("SELECT * FROM tags WHERE id = :tagId")
    fun observeTagById(tagId: Long): Flow<TagEntity?>

    @Query("SELECT * FROM tags WHERE id = :tagId")
    suspend fun getTagById(tagId: Long): TagEntity?

    @Query("SELECT * FROM tags WHERE syncUuid = :syncUuid LIMIT 1")
    suspend fun getTagBySyncUuid(syncUuid: String): TagEntity?

    @Query("SELECT * FROM routine_tag_cross_ref")
    fun observeAllCrossRefs(): Flow<List<RoutineTagCrossRef>>

    @Query("SELECT * FROM routine_tag_cross_ref")
    suspend fun getAllCrossRefs(): List<RoutineTagCrossRef>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTag(tag: TagEntity): Long

    @Update
    suspend fun updateTag(tag: TagEntity)

    @Query("DELETE FROM tags WHERE id = :tagId")
    suspend fun deleteTagById(tagId: Long)

    @Query("DELETE FROM tags WHERE profileId = :profileId")
    suspend fun deleteTagsByProfileId(profileId: Long)

    @Query("DELETE FROM tags")
    suspend fun deleteAllTags()
}

@Dao
interface EventLogDao {
    @Query("SELECT * FROM event_logs WHERE loggedAtMillis >= :startMillis AND loggedAtMillis < :endMillis ORDER BY loggedAtMillis DESC")
    fun observeLogsInRange(startMillis: Long, endMillis: Long): Flow<List<EventLogEntity>>

    @Query("SELECT * FROM event_logs ORDER BY loggedAtMillis DESC")
    fun observeAllLogs(): Flow<List<EventLogEntity>>

    @Query("SELECT * FROM event_logs ORDER BY loggedAtMillis DESC")
    suspend fun getAllLogs(): List<EventLogEntity>

    @Query("SELECT * FROM event_logs WHERE routineId = :routineId ORDER BY loggedAtMillis DESC")
    fun observeLogsForRoutine(routineId: Long): Flow<List<EventLogEntity>>

    @Query("SELECT * FROM event_logs WHERE profileId = :profileId")
    suspend fun getLogsByProfileId(profileId: Long): List<EventLogEntity>

    @Query("SELECT * FROM event_logs WHERE id = :logId LIMIT 1")
    suspend fun getLogById(logId: Long): EventLogEntity?

    @Query("SELECT * FROM event_logs WHERE syncUuid = :syncUuid LIMIT 1")
    suspend fun getLogBySyncUuid(syncUuid: String): EventLogEntity?

    @Query("SELECT * FROM event_logs WHERE routineId = :routineId ORDER BY loggedAtMillis ASC, id ASC")
    suspend fun getLogsForRoutineAsc(routineId: Long): List<EventLogEntity>

    @Query("SELECT * FROM event_logs WHERE routineId = :routineId ORDER BY loggedAtMillis DESC LIMIT 1")
    suspend fun getLatestLogForRoutine(routineId: Long): EventLogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: EventLogEntity): Long

    @Update
    suspend fun updateLog(log: EventLogEntity)

    @Query("DELETE FROM event_logs WHERE id = :logId")
    suspend fun deleteLogById(logId: Long)

    @Query("DELETE FROM event_logs WHERE profileId = :profileId")
    suspend fun deleteLogsByProfileId(profileId: Long)

    @Query("DELETE FROM event_logs")
    suspend fun deleteAllLogs()
}

@Dao
interface SyncTombstoneDao {
    @Query("SELECT * FROM sync_tombstones")
    suspend fun getAllTombstones(): List<SyncTombstoneEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTombstone(tombstone: SyncTombstoneEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTombstones(tombstones: List<SyncTombstoneEntity>)

    @Query("DELETE FROM sync_tombstones WHERE syncUuid = :syncUuid")
    suspend fun deleteTombstone(syncUuid: String)

    @Query("DELETE FROM sync_tombstones")
    suspend fun deleteAllTombstones()
}
