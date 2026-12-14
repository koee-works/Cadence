package com.example.data.sync

import com.example.domain.engine.setTimesSchedule
import com.example.data.local.dao.EventLogDao
import com.example.data.local.dao.ProfileDao
import com.example.data.local.dao.RoutineDao
import com.example.data.local.dao.SyncTombstoneDao
import com.example.data.local.dao.TagDao
import com.example.data.local.entity.EventLogEntity
import com.example.data.local.entity.ProfileEntity
import com.example.data.local.entity.RoutineEntity
import com.example.data.local.entity.SharedProfileCodec
import com.example.data.local.entity.SyncEntityType
import com.example.data.local.entity.SyncTombstoneEntity
import com.example.data.local.entity.TagEntity
import com.example.data.preferences.SettingsDataStore
import com.example.notifications.ReminderScheduler
import kotlinx.coroutines.flow.first

class SyncSnapshotStore(
    private val profileDao: ProfileDao,
    private val routineDao: RoutineDao,
    private val tagDao: TagDao,
    private val eventLogDao: EventLogDao,
    private val syncTombstoneDao: SyncTombstoneDao?,
    private val settingsDataStore: SettingsDataStore,
    private val reminderScheduler: ReminderScheduler,
) {

    suspend fun exportSnapshot(includeSettings: Boolean = true): CadenceSyncSnapshot {
        val profiles = profileDao.getAllProfiles()
        val tags = tagDao.getAllTags()
        val routinesWithTags = routineDao.getAllRoutinesWithTags()
        val logs = eventLogDao.getAllLogs()
        val tombstones = syncTombstoneDao?.getAllTombstones().orEmpty()
        val settings = settingsDataStore.settingsFlow.first()
        val deviceId = settingsDataStore.getOrCreateDeviceId()

        val profileUuidById = profiles.associate { it.id to it.syncUuid }
        val routineUuidById = routinesWithTags.associate { it.routine.id to it.routine.syncUuid }
        val tagUuidById = tags.associate { it.id to it.syncUuid }

        val activeProfileUuid = profileUuidById[settings.activeProfileId]
            ?: profiles.firstOrNull()?.syncUuid

        val portableSettings = if (includeSettings) {
            PortableSettingsPayload(
                themePreference = settings.themePreference.name,
                useDynamicColor = settings.useDynamicColor,
                notificationsEnabled = settings.notificationsEnabled,
                defaultLeadMinutes = settings.defaultLeadMinutes,
                defaultSnoozeMinutes = settings.defaultSnoozeMinutes,
                quietHoursEnabled = settings.quietHoursEnabled,
                quietStartMinutes = settings.quietStartMinutes,
                quietEndMinutes = settings.quietEndMinutes,
                use24HourFormat = settings.use24HourFormat,
                showSecondsInTimers = settings.showSecondsInTimers,
                activeProfileSyncUuid = activeProfileUuid,
            )
        } else {
            null
        }

        return CadenceSyncSnapshot(
            schemaVersion = CadenceSyncSnapshot.CURRENT_SCHEMA_VERSION, // narrowed below
            exportedAtMillis = System.currentTimeMillis(),
            deviceId = deviceId,
            settings = portableSettings,
            profiles = profiles.map { p ->
                SyncProfileRecord(
                    syncUuid = p.syncUuid,
                    name = p.name,
                    iconKey = p.iconKey,
                    colorArgb = p.colorArgb,
                    packKey = p.packKey,
                    createdAtMillis = p.createdAtMillis,
                    updatedAtMillis = p.updatedAtMillis,
                    isShared = p.isShared,
                    ownerUid = p.ownerUid,
                    inviteCode = p.inviteCode,
                    inviteExpiresAtMillis = p.inviteExpiresAtMillis,
                    memberUids = p.memberUidsList(),
                    memberNames = p.memberNamesMap(),
                )
            },
            tags = tags.mapNotNull { t ->
                val pUuid = profileUuidById[t.profileId] ?: return@mapNotNull null
                SyncTagRecord(
                    syncUuid = t.syncUuid,
                    profileSyncUuid = pUuid,
                    name = t.name,
                    colorArgb = t.colorArgb,
                    iconKey = t.iconKey,
                    updatedAtMillis = t.updatedAtMillis,
                )
            },
            routines = routinesWithTags.mapNotNull { rel ->
                val r = rel.routine
                val pUuid = profileUuidById[r.profileId] ?: return@mapNotNull null
                SyncRoutineRecord(
                    syncUuid = r.syncUuid,
                    profileSyncUuid = pUuid,
                    name = r.name,
                    notes = r.notes,
                    iconKey = r.iconKey,
                    colorArgb = r.colorArgb,
                    ruleType = r.ruleType,
                    setTimes = r.setTimesSchedule(),
                    intervalMinutes = r.intervalMinutes,
                    loopWindowStartMinutes = r.loopWindowStartMinutes,
                    loopWindowEndMinutes = r.loopWindowEndMinutes,
                    dependsOnSyncUuid = r.dependsOnRoutineId?.let { routineUuidById[it] },
                    dependencyDelayMinutes = r.dependencyDelayMinutes,
                    reminderEnabled = r.reminderEnabled,
                    alertQuality = r.alertQuality,
                    reminderOffsetMinutes = r.reminderOffsetMinutes,
                    customReminderText = r.customReminderText,
                    isActive = r.isActive,
                    nextDueAtMillis = r.nextDueAtMillis,
                    lastLoggedAtMillis = r.lastLoggedAtMillis,
                    snoozedUntilMillis = r.snoozedUntilMillis,
                    tagSyncUuids = rel.tags.map { it.syncUuid },
                    createdAtMillis = r.createdAtMillis,
                    updatedAtMillis = r.updatedAtMillis,
                )
            },
            eventLogs = logs.mapNotNull { l ->
                val pUuid = profileUuidById[l.profileId] ?: return@mapNotNull null
                val mappedTagUuids = l.tagIdsCsv.split(",")
                    .mapNotNull { it.trim().toLongOrNull() }
                    .mapNotNull { tagUuidById[it] }
                    .joinToString(",")
                SyncEventLogRecord(
                    syncUuid = l.syncUuid,
                    profileSyncUuid = pUuid,
                    routineSyncUuid = l.routineId?.let { routineUuidById[it] },
                    routineNameSnapshot = l.routineNameSnapshot,
                    routineIconSnapshot = l.routineIconSnapshot,
                    routineColorArgb = l.routineColorArgb,
                    loggedAtMillis = l.loggedAtMillis,
                    elapsedSincePreviousMillis = l.elapsedSincePreviousMillis,
                    triggeredByRoutineName = l.triggeredByRoutineName,
                    triggeredDownstreamNames = l.triggeredDownstreamNames,
                    tagSyncUuidsCsv = mappedTagUuids,
                    note = l.note,
                    loggedByUid = l.loggedByUid,
                    loggedByName = l.loggedByName,
                    updatedAtMillis = l.updatedAtMillis,
                )
            },
            tombstones = tombstones.map {
                SyncTombstoneRecord(
                    syncUuid = it.syncUuid,
                    entityType = it.entityType,
                    deletedAtMillis = it.deletedAtMillis,
                )
            },
        ).let { it.copy(schemaVersion = CadenceSyncSnapshot.schemaFor(it.routines)) }
    }

    suspend fun mergeSnapshot(
        remote: CadenceSyncSnapshot,
        applyPortableSettings: Boolean = false,
    ): MergeStats {
        var inserted = 0
        var updated = 0
        var deleted = 0

        val tombstoneByUuid = syncTombstoneDao?.getAllTombstones()
            ?.associateBy { it.syncUuid }
            ?.toMutableMap()
            ?: mutableMapOf()

        for (rTomb in remote.tombstones) {
            val existing = tombstoneByUuid[rTomb.syncUuid]
            if (existing == null || rTomb.deletedAtMillis > existing.deletedAtMillis) {
                val merged = SyncTombstoneEntity(
                    syncUuid = rTomb.syncUuid,
                    entityType = rTomb.entityType,
                    deletedAtMillis = rTomb.deletedAtMillis,
                )
                tombstoneByUuid[rTomb.syncUuid] = merged
                syncTombstoneDao?.upsertTombstone(merged)
            }
        }

        // 1. Profiles (Latest Edit Wins)
        val localProfilesByUuid = profileDao.getAllProfiles().associateBy { it.syncUuid }.toMutableMap()
        for (remoteP in remote.profiles) {
            val tomb = tombstoneByUuid[remoteP.syncUuid]
            if (tomb != null && tomb.deletedAtMillis >= remoteP.updatedAtMillis) {
                continue
            }
            val local = localProfilesByUuid[remoteP.syncUuid]
            val encodedMembers = SharedProfileCodec.encodeMemberUids(remoteP.memberUids)
            val encodedMemberNames = SharedProfileCodec.encodeMemberNames(remoteP.memberNames)
            if (local == null) {
                val insertedProfile = ProfileEntity(
                    name = remoteP.name,
                    iconKey = remoteP.iconKey,
                    colorArgb = remoteP.colorArgb,
                    packKey = remoteP.packKey,
                    createdAtMillis = remoteP.createdAtMillis,
                    syncUuid = remoteP.syncUuid,
                    updatedAtMillis = remoteP.updatedAtMillis,
                    isShared = remoteP.isShared,
                    ownerUid = remoteP.ownerUid,
                    inviteCode = remoteP.inviteCode,
                    inviteExpiresAtMillis = remoteP.inviteExpiresAtMillis,
                    memberUidsCsv = encodedMembers,
                    memberNamesJson = encodedMemberNames,
                )
                val newId = profileDao.insertProfile(insertedProfile)
                localProfilesByUuid[remoteP.syncUuid] = insertedProfile.copy(id = newId)
                syncTombstoneDao?.deleteTombstone(remoteP.syncUuid)
                tombstoneByUuid.remove(remoteP.syncUuid)
                inserted++
            } else if (remoteP.updatedAtMillis > local.updatedAtMillis) {
                val updatedEntity = local.copy(
                    name = remoteP.name,
                    iconKey = remoteP.iconKey,
                    colorArgb = remoteP.colorArgb,
                    packKey = remoteP.packKey,
                    updatedAtMillis = remoteP.updatedAtMillis,
                    isShared = remoteP.isShared,
                    ownerUid = remoteP.ownerUid,
                    inviteCode = remoteP.inviteCode,
                    inviteExpiresAtMillis = remoteP.inviteExpiresAtMillis,
                    memberUidsCsv = encodedMembers,
                    memberNamesJson = encodedMemberNames,
                )
                profileDao.updateProfile(updatedEntity)
                localProfilesByUuid[remoteP.syncUuid] = updatedEntity
                updated++
            } else if (remoteP.isShared && (!local.isShared || remoteP.memberUids != local.memberUidsList() || remoteP.memberNames != local.memberNamesMap() || remoteP.inviteCode != local.inviteCode || remoteP.inviteExpiresAtMillis != local.inviteExpiresAtMillis)) {
                val syncedMembership = local.copy(
                    isShared = remoteP.isShared,
                    ownerUid = remoteP.ownerUid ?: local.ownerUid,
                    // The cloud decides the current code: none after it's used, revoked, or retired.
                    inviteCode = remoteP.inviteCode,
                    inviteExpiresAtMillis = remoteP.inviteExpiresAtMillis,
                    memberUidsCsv = encodedMembers.ifBlank { local.memberUidsCsv },
                    memberNamesJson = encodedMemberNames.ifBlank { local.memberNamesJson },
                )
                profileDao.updateProfile(syncedMembership)
                localProfilesByUuid[remoteP.syncUuid] = syncedMembership
                updated++
            }
        }

        // Apply profile deletions from tombstones (keep at least 1 profile if deleting all)
        for ((uuid, localP) in localProfilesByUuid.toList()) {
            val tomb = tombstoneByUuid[uuid]
            if (tomb != null && tomb.entityType == SyncEntityType.PROFILE && tomb.deletedAtMillis > localP.updatedAtMillis) {
                if (localProfilesByUuid.size > 1) {
                    val profileRoutines = routineDao.getRoutinesByProfileId(localP.id)
                    profileRoutines.forEach { reminderScheduler.cancelForRoutine(it.id) }
                    eventLogDao.deleteLogsByProfileId(localP.id)
                    routineDao.deleteRoutinesByProfileId(localP.id)
                    tagDao.deleteTagsByProfileId(localP.id)
                    profileDao.deleteProfileById(localP.id)
                    localProfilesByUuid.remove(uuid)
                    deleted++
                }
            }
        }

        val profileIdByUuid = localProfilesByUuid.mapValues { it.value.id }

        // 2. Tags (Latest Edit Wins)
        val localTagsByUuid = tagDao.getAllTags().associateBy { it.syncUuid }.toMutableMap()
        for (remoteT in remote.tags) {
            val tomb = tombstoneByUuid[remoteT.syncUuid]
            if (tomb != null && tomb.deletedAtMillis >= remoteT.updatedAtMillis) continue
            val targetProfileId = profileIdByUuid[remoteT.profileSyncUuid] ?: continue
            val local = localTagsByUuid[remoteT.syncUuid]
            if (local == null) {
                val newId = tagDao.insertTag(
                    TagEntity(
                        profileId = targetProfileId,
                        name = remoteT.name,
                        colorArgb = remoteT.colorArgb,
                        iconKey = remoteT.iconKey,
                        syncUuid = remoteT.syncUuid,
                        updatedAtMillis = remoteT.updatedAtMillis,
                    ),
                )
                localTagsByUuid[remoteT.syncUuid] = TagEntity(
                    id = newId,
                    profileId = targetProfileId,
                    name = remoteT.name,
                    colorArgb = remoteT.colorArgb,
                    iconKey = remoteT.iconKey,
                    syncUuid = remoteT.syncUuid,
                    updatedAtMillis = remoteT.updatedAtMillis,
                )
                syncTombstoneDao?.deleteTombstone(remoteT.syncUuid)
                tombstoneByUuid.remove(remoteT.syncUuid)
                inserted++
            } else if (remoteT.updatedAtMillis > local.updatedAtMillis) {
                val updatedTag = local.copy(
                    profileId = targetProfileId,
                    name = remoteT.name,
                    colorArgb = remoteT.colorArgb,
                    iconKey = remoteT.iconKey,
                    updatedAtMillis = remoteT.updatedAtMillis,
                )
                tagDao.updateTag(updatedTag)
                localTagsByUuid[remoteT.syncUuid] = updatedTag
                updated++
            }
        }

        for ((uuid, localT) in localTagsByUuid.toList()) {
            val tomb = tombstoneByUuid[uuid]
            if (tomb != null && tomb.entityType == SyncEntityType.TAG && tomb.deletedAtMillis > localT.updatedAtMillis) {
                tagDao.deleteTagById(localT.id)
                localTagsByUuid.remove(uuid)
                deleted++
            }
        }

        val tagIdByUuid = localTagsByUuid.mapValues { it.value.id }

        // 3. Routines Pass 1 (insert/update scalar fields & schedule state)
        val localRoutinesByUuid = routineDao.getAllRoutines().associateBy { it.syncUuid }.toMutableMap()
        val routinesNeedingLinkOrTagSync = mutableListOf<SyncRoutineRecord>()
        for (remoteR in remote.routines) {
            val tomb = tombstoneByUuid[remoteR.syncUuid]
            if (tomb != null && tomb.deletedAtMillis >= remoteR.updatedAtMillis) continue
            val targetProfileId = profileIdByUuid[remoteR.profileSyncUuid] ?: continue
            val local = localRoutinesByUuid[remoteR.syncUuid]
            if (local == null) {
                val insertedEntity = RoutineEntity(
                    profileId = targetProfileId,
                    name = remoteR.name,
                    notes = remoteR.notes,
                    iconKey = remoteR.iconKey,
                    colorArgb = remoteR.colorArgb,
                    ruleType = remoteR.ruleType,
                    setTimesJson = remoteR.setTimes?.toJson()?.toString(),
                    intervalMinutes = remoteR.intervalMinutes,
                    loopWindowStartMinutes = remoteR.loopWindowStartMinutes,
                    loopWindowEndMinutes = remoteR.loopWindowEndMinutes,
                    dependsOnRoutineId = null,
                    dependencyDelayMinutes = remoteR.dependencyDelayMinutes,
                    reminderEnabled = remoteR.reminderEnabled,
                    alertQuality = remoteR.alertQuality,
                    reminderOffsetMinutes = remoteR.reminderOffsetMinutes,
                    customReminderText = remoteR.customReminderText,
                    isActive = remoteR.isActive,
                    nextDueAtMillis = remoteR.nextDueAtMillis,
                    lastLoggedAtMillis = remoteR.lastLoggedAtMillis,
                    snoozedUntilMillis = remoteR.snoozedUntilMillis,
                    createdAtMillis = remoteR.createdAtMillis,
                    syncUuid = remoteR.syncUuid,
                    updatedAtMillis = remoteR.updatedAtMillis,
                )
                val newId = routineDao.insertRoutine(insertedEntity)
                localRoutinesByUuid[remoteR.syncUuid] = insertedEntity.copy(id = newId)
                routinesNeedingLinkOrTagSync.add(remoteR)
                syncTombstoneDao?.deleteTombstone(remoteR.syncUuid)
                tombstoneByUuid.remove(remoteR.syncUuid)
                inserted++
            } else if (remoteR.updatedAtMillis > local.updatedAtMillis) {
                val updatedEntity = local.copy(
                    profileId = targetProfileId,
                    name = remoteR.name,
                    notes = remoteR.notes,
                    iconKey = remoteR.iconKey,
                    colorArgb = remoteR.colorArgb,
                    ruleType = remoteR.ruleType,
                    setTimesJson = remoteR.setTimes?.toJson()?.toString(),
                    intervalMinutes = remoteR.intervalMinutes,
                    loopWindowStartMinutes = remoteR.loopWindowStartMinutes,
                    loopWindowEndMinutes = remoteR.loopWindowEndMinutes,
                    dependencyDelayMinutes = remoteR.dependencyDelayMinutes,
                    reminderEnabled = remoteR.reminderEnabled,
                    alertQuality = remoteR.alertQuality,
                    reminderOffsetMinutes = remoteR.reminderOffsetMinutes,
                    customReminderText = remoteR.customReminderText,
                    isActive = remoteR.isActive,
                    nextDueAtMillis = remoteR.nextDueAtMillis,
                    lastLoggedAtMillis = remoteR.lastLoggedAtMillis,
                    snoozedUntilMillis = remoteR.snoozedUntilMillis,
                    updatedAtMillis = remoteR.updatedAtMillis,
                )
                routineDao.updateRoutine(updatedEntity)
                localRoutinesByUuid[remoteR.syncUuid] = updatedEntity
                routinesNeedingLinkOrTagSync.add(remoteR)
                updated++
            }
        }

        // Apply routine deletions from tombstones
        for ((uuid, localR) in localRoutinesByUuid.toList()) {
            val tomb = tombstoneByUuid[uuid]
            if (tomb != null && tomb.entityType == SyncEntityType.ROUTINE && tomb.deletedAtMillis > localR.updatedAtMillis) {
                reminderScheduler.cancelForRoutine(localR.id)
                routineDao.deleteRoutineById(localR.id)
                localRoutinesByUuid.remove(uuid)
                deleted++
            }
        }

        val routineIdByUuid = localRoutinesByUuid.mapValues { it.value.id }

        // 4. Routines Pass 2 (resolve dependsOnRoutineId & tag cross-refs)
        for (remoteR in routinesNeedingLinkOrTagSync) {
            val localR = localRoutinesByUuid[remoteR.syncUuid] ?: continue
            val resolvedDepId = remoteR.dependsOnSyncUuid?.let { routineIdByUuid[it] }
            if (localR.dependsOnRoutineId != resolvedDepId) {
                val linked = localR.copy(dependsOnRoutineId = resolvedDepId)
                routineDao.updateRoutine(linked)
                localRoutinesByUuid[remoteR.syncUuid] = linked
            }
            val resolvedTags = remoteR.tagSyncUuids.mapNotNull { tagIdByUuid[it] }
            routineDao.setRoutineTags(localR.id, resolvedTags)
        }

        // 5. Event Logs (Latest Edit Wins)
        val localLogsByUuid = eventLogDao.getAllLogs().associateBy { it.syncUuid }.toMutableMap()
        for (remoteL in remote.eventLogs) {
            val tomb = tombstoneByUuid[remoteL.syncUuid]
            if (tomb != null && tomb.deletedAtMillis >= remoteL.updatedAtMillis) continue
            val targetProfileId = profileIdByUuid[remoteL.profileSyncUuid] ?: continue
            val targetRoutineId = remoteL.routineSyncUuid?.let { routineIdByUuid[it] }
            val mappedTagIdsCsv = remoteL.tagSyncUuidsCsv.split(",")
                .mapNotNull { it.trim().takeIf(String::isNotEmpty) }
                .mapNotNull { tagIdByUuid[it] }
                .joinToString(",")

            val local = localLogsByUuid[remoteL.syncUuid]
            if (local == null) {
                val insertedLog = EventLogEntity(
                    profileId = targetProfileId,
                    routineId = targetRoutineId,
                    routineNameSnapshot = remoteL.routineNameSnapshot,
                    routineIconSnapshot = remoteL.routineIconSnapshot,
                    routineColorArgb = remoteL.routineColorArgb,
                    loggedAtMillis = remoteL.loggedAtMillis,
                    elapsedSincePreviousMillis = remoteL.elapsedSincePreviousMillis,
                    triggeredByRoutineName = remoteL.triggeredByRoutineName,
                    triggeredDownstreamNames = remoteL.triggeredDownstreamNames,
                    tagIdsCsv = mappedTagIdsCsv,
                    note = remoteL.note,
                    loggedByUid = remoteL.loggedByUid,
                    loggedByName = remoteL.loggedByName,
                    syncUuid = remoteL.syncUuid,
                    updatedAtMillis = remoteL.updatedAtMillis,
                )
                val newId = eventLogDao.insertLog(insertedLog)
                localLogsByUuid[remoteL.syncUuid] = insertedLog.copy(id = newId)
                syncTombstoneDao?.deleteTombstone(remoteL.syncUuid)
                tombstoneByUuid.remove(remoteL.syncUuid)
                inserted++
            } else if (remoteL.updatedAtMillis > local.updatedAtMillis) {
                val updatedLog = local.copy(
                    profileId = targetProfileId,
                    routineId = targetRoutineId,
                    routineNameSnapshot = remoteL.routineNameSnapshot,
                    routineIconSnapshot = remoteL.routineIconSnapshot,
                    routineColorArgb = remoteL.routineColorArgb,
                    loggedAtMillis = remoteL.loggedAtMillis,
                    elapsedSincePreviousMillis = remoteL.elapsedSincePreviousMillis,
                    triggeredByRoutineName = remoteL.triggeredByRoutineName,
                    triggeredDownstreamNames = remoteL.triggeredDownstreamNames,
                    tagIdsCsv = mappedTagIdsCsv,
                    note = remoteL.note,
                    loggedByUid = remoteL.loggedByUid,
                    loggedByName = remoteL.loggedByName,
                    updatedAtMillis = remoteL.updatedAtMillis,
                )
                eventLogDao.updateLog(updatedLog)
                localLogsByUuid[remoteL.syncUuid] = updatedLog
                updated++
            }
        }

        for ((uuid, localL) in localLogsByUuid.toList()) {
            val tomb = tombstoneByUuid[uuid]
            if (tomb != null && tomb.entityType == SyncEntityType.EVENT_LOG && tomb.deletedAtMillis > localL.updatedAtMillis) {
                eventLogDao.deleteLogById(localL.id)
                localLogsByUuid.remove(uuid)
                deleted++
            }
        }

        if (applyPortableSettings && remote.settings != null) {
            settingsDataStore.applyPortableSettings(remote.settings)
        }

        ensureValidActiveProfile(
            profileIdByUuid = profileIdByUuid,
            preferredSyncUuid = if (applyPortableSettings) remote.settings?.activeProfileSyncUuid else null,
        )
        rescheduleReminders()
        return MergeStats(insertedCount = inserted, updatedCount = updated, deletedCount = deleted)
    }

    suspend fun replaceWithSnapshot(snapshot: CadenceSyncSnapshot): MergeStats {
        val currentRoutines = routineDao.getAllRoutines()
        currentRoutines.forEach { reminderScheduler.cancelForRoutine(it.id) }

        syncTombstoneDao?.deleteAllTombstones()
        eventLogDao.deleteAllLogs()
        routineDao.deleteAllCrossRefs()
        routineDao.deleteAllRoutines()
        tagDao.deleteAllTags()
        profileDao.deleteAllProfiles()

        var inserted = 0
        val profileIdByUuid = mutableMapOf<String, Long>()
        for (p in snapshot.profiles) {
            val id = profileDao.insertProfile(
                ProfileEntity(
                    name = p.name,
                    iconKey = p.iconKey,
                    colorArgb = p.colorArgb,
                    packKey = p.packKey,
                    createdAtMillis = p.createdAtMillis,
                    syncUuid = p.syncUuid,
                    updatedAtMillis = p.updatedAtMillis,
                    isShared = p.isShared,
                    ownerUid = p.ownerUid,
                    inviteCode = p.inviteCode,
                    inviteExpiresAtMillis = p.inviteExpiresAtMillis,
                    memberUidsCsv = SharedProfileCodec.encodeMemberUids(p.memberUids),
                    memberNamesJson = SharedProfileCodec.encodeMemberNames(p.memberNames),
                ),
            )
            profileIdByUuid[p.syncUuid] = id
            inserted++
        }

        val tagIdByUuid = mutableMapOf<String, Long>()
        for (t in snapshot.tags) {
            val profileId = profileIdByUuid[t.profileSyncUuid] ?: continue
            val id = tagDao.insertTag(
                TagEntity(
                    profileId = profileId,
                    name = t.name,
                    colorArgb = t.colorArgb,
                    iconKey = t.iconKey,
                    syncUuid = t.syncUuid,
                    updatedAtMillis = t.updatedAtMillis,
                ),
            )
            tagIdByUuid[t.syncUuid] = id
            inserted++
        }

        val routineByUuid = mutableMapOf<String, RoutineEntity>()
        for (r in snapshot.routines) {
            val profileId = profileIdByUuid[r.profileSyncUuid] ?: continue
            val entity = RoutineEntity(
                profileId = profileId,
                name = r.name,
                notes = r.notes,
                iconKey = r.iconKey,
                colorArgb = r.colorArgb,
                ruleType = r.ruleType,
                setTimesJson = r.setTimes?.toJson()?.toString(),
                intervalMinutes = r.intervalMinutes,
                loopWindowStartMinutes = r.loopWindowStartMinutes,
                loopWindowEndMinutes = r.loopWindowEndMinutes,
                dependsOnRoutineId = null,
                dependencyDelayMinutes = r.dependencyDelayMinutes,
                reminderEnabled = r.reminderEnabled,
                alertQuality = r.alertQuality,
                reminderOffsetMinutes = r.reminderOffsetMinutes,
                customReminderText = r.customReminderText,
                isActive = r.isActive,
                nextDueAtMillis = r.nextDueAtMillis,
                lastLoggedAtMillis = r.lastLoggedAtMillis,
                snoozedUntilMillis = r.snoozedUntilMillis,
                createdAtMillis = r.createdAtMillis,
                syncUuid = r.syncUuid,
                updatedAtMillis = r.updatedAtMillis,
            )
            val id = routineDao.insertRoutine(entity)
            routineByUuid[r.syncUuid] = entity.copy(id = id)
            inserted++
        }

        for (r in snapshot.routines) {
            val saved = routineByUuid[r.syncUuid] ?: continue
            val depId = r.dependsOnSyncUuid?.let { routineByUuid[it]?.id }
            if (depId != null) {
                routineDao.updateRoutine(saved.copy(dependsOnRoutineId = depId))
            }
            val tagIds = r.tagSyncUuids.mapNotNull { tagIdByUuid[it] }
            routineDao.setRoutineTags(saved.id, tagIds)
        }

        for (l in snapshot.eventLogs) {
            val profileId = profileIdByUuid[l.profileSyncUuid] ?: continue
            val routineId = l.routineSyncUuid?.let { routineByUuid[it]?.id }
            val tagIdsCsv = l.tagSyncUuidsCsv.split(",")
                .mapNotNull { it.trim().takeIf(String::isNotEmpty) }
                .mapNotNull { tagIdByUuid[it] }
                .joinToString(",")
            eventLogDao.insertLog(
                EventLogEntity(
                    profileId = profileId,
                    routineId = routineId,
                    routineNameSnapshot = l.routineNameSnapshot,
                    routineIconSnapshot = l.routineIconSnapshot,
                    routineColorArgb = l.routineColorArgb,
                    loggedAtMillis = l.loggedAtMillis,
                    elapsedSincePreviousMillis = l.elapsedSincePreviousMillis,
                    triggeredByRoutineName = l.triggeredByRoutineName,
                    triggeredDownstreamNames = l.triggeredDownstreamNames,
                    tagIdsCsv = tagIdsCsv,
                    note = l.note,
                    loggedByUid = l.loggedByUid,
                    loggedByName = l.loggedByName,
                    syncUuid = l.syncUuid,
                    updatedAtMillis = l.updatedAtMillis,
                ),
            )
            inserted++
        }

        if (snapshot.tombstones.isNotEmpty()) {
            syncTombstoneDao?.upsertTombstones(
                snapshot.tombstones.map {
                    SyncTombstoneEntity(
                        syncUuid = it.syncUuid,
                        entityType = it.entityType,
                        deletedAtMillis = it.deletedAtMillis,
                    )
                },
            )
        }

        snapshot.settings?.let { settingsDataStore.applyPortableSettings(it) }
        if (snapshot.profiles.isNotEmpty()) {
            settingsDataStore.setOnboardingCompleted(completed = true)
        }
        ensureValidActiveProfile(
            profileIdByUuid = profileIdByUuid,
            preferredSyncUuid = snapshot.settings?.activeProfileSyncUuid,
        )
        rescheduleReminders()
        return MergeStats(insertedCount = inserted)
    }

    private suspend fun ensureValidActiveProfile(
        profileIdByUuid: Map<String, Long>,
        preferredSyncUuid: String?,
    ) {
        val currentSettings = settingsDataStore.settingsFlow.first()
        val preferredId = preferredSyncUuid?.let { profileIdByUuid[it] }
        if (preferredId != null) {
            settingsDataStore.setActiveProfileId(preferredId)
            return
        }
        val currentExists = profileDao.getProfileById(currentSettings.activeProfileId) != null
        if (!currentExists) {
            val fallbackId = profileDao.getAllProfiles().firstOrNull()?.id ?: 0L
            settingsDataStore.setActiveProfileId(fallbackId)
        }
    }

    private suspend fun rescheduleReminders() {
        val settings = settingsDataStore.settingsFlow.first()
        val pending = routineDao.getRoutinesWithPendingReminders()
        for (routine in pending) {
            reminderScheduler.scheduleForRoutine(routine, settings)
        }
    }
}
