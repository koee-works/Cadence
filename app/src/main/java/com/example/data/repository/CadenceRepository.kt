package com.example.data.repository

import com.example.data.local.dao.EventLogDao
import com.example.data.local.dao.ProfileDao
import com.example.data.local.dao.RoutineDao
import com.example.data.local.dao.SyncTombstoneDao
import com.example.data.local.dao.TagDao
import com.example.data.local.entity.EventLogEntity
import com.example.data.local.entity.ProfileEntity
import com.example.data.local.entity.RoutineEntity
import com.example.data.local.entity.RoutineTagCrossRef
import com.example.data.local.entity.RoutineWithTagsRelation
import com.example.data.local.entity.ScheduleRuleType
import com.example.data.local.entity.SyncEntityType
import com.example.data.local.entity.SyncTombstoneEntity
import com.example.data.local.entity.TagEntity
import com.example.data.preferences.SettingsDataStore
import com.example.domain.engine.RoutineScheduleEngine
import com.example.domain.engine.ScheduleSuggestions
import com.example.domain.engine.SetTimesSchedule
import com.example.domain.engine.SuggestionKind
import com.example.domain.engine.TimeSuggestion
import com.example.domain.engine.evaluateSetTimes
import com.example.domain.engine.setTimesSchedule
import com.example.domain.model.FocusPack
import com.example.notifications.ReminderScheduler
import com.example.ui.theme.TagPalette
import com.example.data.sync.AuthorIdentity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

class CadenceRepository(
    private val profileDao: ProfileDao,
    private val routineDao: RoutineDao,
    private val tagDao: TagDao,
    private val eventLogDao: EventLogDao,
    private val settingsDataStore: SettingsDataStore,
    private val reminderScheduler: ReminderScheduler,
    private val syncTombstoneDao: SyncTombstoneDao? = null,
    private val onLocalDataChanged: (() -> Unit)? = null,
    private val authorProvider: (() -> AuthorIdentity?)? = null,
) {

    fun observeAllProfiles(): Flow<List<ProfileEntity>> = profileDao.observeAllProfiles()

    fun observeAllRoutinesWithTags(): Flow<List<RoutineWithTagsRelation>> =
        routineDao.observeAllRoutinesWithTags()

    fun observeRoutineWithTags(routineId: Long): Flow<RoutineWithTagsRelation?> =
        routineDao.observeRoutineWithTags(routineId)

    fun observeAllTags(): Flow<List<TagEntity>> = tagDao.observeAllTags()

    fun observeTagById(tagId: Long): Flow<TagEntity?> = tagDao.observeTagById(tagId)

    fun observeAllCrossRefs(): Flow<List<RoutineTagCrossRef>> = tagDao.observeAllCrossRefs()

    fun observeLogsInRange(startMillis: Long, endMillis: Long): Flow<List<EventLogEntity>> =
        eventLogDao.observeLogsInRange(startMillis, endMillis)

    fun observeAllLogs(): Flow<List<EventLogEntity>> = eventLogDao.observeAllLogs()

    fun observeLogsForRoutine(routineId: Long): Flow<List<EventLogEntity>> =
        eventLogDao.observeLogsForRoutine(routineId)

    suspend fun getRoutineById(routineId: Long): RoutineEntity? =
        routineDao.getRoutineById(routineId)

    suspend fun switchActiveProfile(profileId: Long) {
        if (profileDao.getProfileById(profileId) != null) {
            settingsDataStore.setActiveProfileId(profileId)
        }
    }

    suspend fun ensureActiveProfileForRoutine(routineId: Long) {
        val routine = routineDao.getRoutineById(routineId) ?: return
        settingsDataStore.setActiveProfileId(routine.profileId)
    }

    suspend fun createProfile(
        name: String,
        iconKey: String,
        colorArgb: Long,
        starterPack: FocusPack? = null,
    ): Long {
        val cleanName = name.trim().ifBlank { starterPack?.title ?: "New Profile" }
        val profileId = profileDao.insertProfile(
            ProfileEntity(
                name = cleanName,
                iconKey = iconKey,
                colorArgb = colorArgb,
                packKey = starterPack?.name,
            ),
        )
        if (starterPack != null) {
            seedPackIntoProfile(profileId = profileId, pack = starterPack)
        }
        settingsDataStore.setActiveProfileId(profileId)
        notifyChanged()
        return profileId
    }

    suspend fun getProfileById(profileId: Long): ProfileEntity? =
        profileDao.getProfileById(profileId)

    suspend fun updateProfile(profile: ProfileEntity) {
        if (profile.name.isBlank()) return
        profileDao.updateProfile(
            profile.copy(
                name = profile.name.trim(),
                updatedAtMillis = System.currentTimeMillis(),
            ),
        )
        notifyChanged()
    }

    suspend fun updateProfileSharingDirect(profile: ProfileEntity) {
        profileDao.updateProfile(profile)
    }

    suspend fun leaveSharedProfileLocally(profileId: Long) {
        val allProfiles = profileDao.getAllProfiles()
        val routinesInProfile = routineDao.getRoutinesByProfileId(profileId)
        routinesInProfile.forEach { reminderScheduler.cancelForRoutine(it.id) }
        eventLogDao.deleteLogsByProfileId(profileId)
        routineDao.deleteRoutinesByProfileId(profileId)
        tagDao.deleteTagsByProfileId(profileId)
        profileDao.deleteProfileById(profileId)

        if (allProfiles.size <= 1) {
            val fallbackId = profileDao.insertProfile(
                ProfileEntity(
                    name = "Personal",
                    iconKey = "schedule",
                    colorArgb = TagPalette[0].value.toLong(),
                ),
            )
            settingsDataStore.setActiveProfileId(fallbackId)
        } else {
            val currentActive = settingsDataStore.settingsFlow.first().activeProfileId
            if (currentActive == profileId) {
                val fallbackId = profileDao.getAllProfiles().firstOrNull()?.id ?: 0L
                settingsDataStore.setActiveProfileId(fallbackId)
            }
        }
    }

    suspend fun deleteProfile(profileId: Long) {
        val allProfiles = profileDao.getAllProfiles()
        if (allProfiles.size <= 1) return

        val now = System.currentTimeMillis()
        val targetProfile = profileDao.getProfileById(profileId)
        val routinesInProfile = routineDao.getRoutinesByProfileId(profileId)
        val tagsInProfile = tagDao.getTagsByProfileId(profileId)
        val logsInProfile = eventLogDao.getLogsByProfileId(profileId)
        routinesInProfile.forEach { reminderScheduler.cancelForRoutine(it.id) }

        val tombstones = buildList {
            if (targetProfile != null) {
                add(SyncTombstoneEntity(targetProfile.syncUuid, SyncEntityType.PROFILE, now))
            }
            routinesInProfile.forEach { add(SyncTombstoneEntity(it.syncUuid, SyncEntityType.ROUTINE, now)) }
            tagsInProfile.forEach { add(SyncTombstoneEntity(it.syncUuid, SyncEntityType.TAG, now)) }
            logsInProfile.forEach { add(SyncTombstoneEntity(it.syncUuid, SyncEntityType.EVENT_LOG, now)) }
        }
        if (tombstones.isNotEmpty()) {
            syncTombstoneDao?.upsertTombstones(tombstones)
        }

        eventLogDao.deleteLogsByProfileId(profileId)
        routineDao.deleteRoutinesByProfileId(profileId)
        tagDao.deleteTagsByProfileId(profileId)
        profileDao.deleteProfileById(profileId)

        val currentActive = settingsDataStore.settingsFlow.first().activeProfileId
        if (currentActive == profileId) {
            val fallbackId = profileDao.getAllProfiles().firstOrNull()?.id ?: 0L
            settingsDataStore.setActiveProfileId(fallbackId)
        }
        notifyChanged()
    }

    suspend fun completeOnboardingWithPacks(packs: Set<FocusPack>) {
        val existingProfiles = profileDao.getAllProfiles()
        var firstTargetProfileId: Long? = null

        if (packs.isEmpty()) {
            if (existingProfiles.isEmpty()) {
                val id = profileDao.insertProfile(
                    ProfileEntity(
                        name = "Personal",
                        iconKey = "schedule",
                        colorArgb = TagPalette[0].value.toLong(),
                    ),
                )
                firstTargetProfileId = id
            } else {
                firstTargetProfileId = existingProfiles.first().id
            }
        } else {
            val orderedPacks = FocusPack.entries.filter { it in packs }
            for (pack in orderedPacks) {
                val existingForPack = existingProfiles.firstOrNull { it.packKey == pack.name }
                if (existingForPack != null) {
                    if (firstTargetProfileId == null) firstTargetProfileId = existingForPack.id
                } else {
                    val profileId = profileDao.insertProfile(
                        ProfileEntity(
                            name = pack.title,
                            iconKey = pack.iconKey,
                            colorArgb = TagPalette[pack.paletteIndex % TagPalette.size].value.toLong(),
                            packKey = pack.name,
                        ),
                    )
                    seedPackIntoProfile(profileId = profileId, pack = pack)
                    if (firstTargetProfileId == null) firstTargetProfileId = profileId
                }
            }
        }

        firstTargetProfileId?.let { settingsDataStore.setActiveProfileId(it) }
        settingsDataStore.setOnboardingCompleted(
            completed = true,
            packs = packs.map { it.name }.toSet(),
        )
        notifyChanged()
    }

    suspend fun resetOnboardingFlag() {
        settingsDataStore.setOnboardingCompleted(completed = false)
    }

    suspend fun addFocusPackAsProfile(pack: FocusPack): Long {
        val existing = profileDao.getAllProfiles().filter { it.packKey == pack.name }
        val profileName = if (existing.isEmpty()) {
            pack.title
        } else {
            "${pack.title} ${existing.size + 1}"
        }
        return createProfile(
            name = profileName,
            iconKey = pack.iconKey,
            colorArgb = TagPalette[pack.paletteIndex % TagPalette.size].value.toLong(),
            starterPack = pack,
        )
    }

    private suspend fun seedPackIntoProfile(profileId: Long, pack: FocusPack) {
        val now = System.currentTimeMillis()
        val existingTagsByName = tagDao.getTagsByProfileId(profileId)
            .associateBy { it.name.trim().lowercase() }
            .toMutableMap()

        suspend fun ensureTag(name: String, paletteIdx: Int, iconKey: String): Long {
            val key = name.trim().lowercase()
            existingTagsByName[key]?.let { return it.id }
            val entity = TagEntity(
                profileId = profileId,
                name = name,
                colorArgb = TagPalette[paletteIdx % TagPalette.size].value.toLong(),
                iconKey = iconKey,
            )
            val id = tagDao.insertTag(entity)
            existingTagsByName[key] = entity.copy(id = id)
            return id
        }

        when (pack) {
            FocusPack.BABY_PARENTING -> seedBabyParentingPack(profileId, now, ::ensureTag)
            FocusPack.WORK_FOCUS -> seedWorkFocusPack(profileId, now, ::ensureTag)
            FocusPack.FITNESS_HEALTH -> seedFitnessPack(profileId, now, ::ensureTag)
            FocusPack.HOME_PETS -> seedHomePetsPack(profileId, now, ::ensureTag)
            FocusPack.MEDS_WELLNESS -> seedMedsWellnessPack(profileId, now, ::ensureTag)
        }
    }

    private suspend fun seedBabyParentingPack(
        profileId: Long,
        now: Long,
        ensureTag: suspend (String, Int, String) -> Long,
    ) {
        val babyCareTagId = ensureTag("Baby Care", 0, "child_care")
        val feedingTagId = ensureTag("Feeding", 1, "restaurant")
        val hygieneTagId = ensureTag("Hygiene", 4, "water_drop")
        val nightTagId = ensureTag("Night Shift", 2, "bedtime")

        val diaperRoutine = RoutineEntity(
            profileId = profileId,
            name = "Diaper Change",
            notes = "Check wetness & skin comfort; start next timer from actual change.",
            iconKey = "child_care",
            colorArgb = TagPalette[0].value.toLong(),
            ruleType = ScheduleRuleType.AFTER_COMPLETION,
            intervalMinutes = 150,
            reminderEnabled = true,
            reminderOffsetMinutes = 0,
            customReminderText = "Time for a quick diaper check and change.",
            isActive = true,
            lastLoggedAtMillis = null,
            nextDueAtMillis = null,
            createdAtMillis = now,
        )
        val diaperId = routineDao.insertRoutine(diaperRoutine)
        routineDao.setRoutineTags(diaperId, listOf(babyCareTagId, hygieneTagId, nightTagId))

        val wipeRoutine = RoutineEntity(
            profileId = profileId,
            name = "Gentle Wipe & Rash Check",
            notes = "Follows each diaper change for clean skin & barrier cream.",
            iconKey = "water_drop",
            colorArgb = TagPalette[4].value.toLong(),
            ruleType = ScheduleRuleType.AFTER_DEPENDENCY,
            intervalMinutes = 30,
            dependsOnRoutineId = diaperId,
            dependencyDelayMinutes = 0,
            reminderEnabled = true,
            reminderOffsetMinutes = 0,
            customReminderText = "Diaper change logged — finish gentle wipe & rash check.",
            isActive = true,
            lastLoggedAtMillis = null,
            nextDueAtMillis = null,
            createdAtMillis = now,
        )
        val wipeId = routineDao.insertRoutine(wipeRoutine)
        routineDao.setRoutineTags(wipeId, listOf(babyCareTagId, hygieneTagId))

        val feedingRoutine = RoutineEntity(
            profileId = profileId,
            name = "Feeding",
            notes = "3-hour timer starts when this feeding finishes.",
            iconKey = "restaurant",
            colorArgb = TagPalette[1].value.toLong(),
            ruleType = ScheduleRuleType.AFTER_COMPLETION,
            intervalMinutes = 180,
            reminderEnabled = true,
            reminderOffsetMinutes = 10,
            customReminderText = "Feeding window approaching (3h since last feed).",
            isActive = true,
            lastLoggedAtMillis = null,
            nextDueAtMillis = null,
            createdAtMillis = now,
        )
        val feedingId = routineDao.insertRoutine(feedingRoutine)
        routineDao.setRoutineTags(feedingId, listOf(babyCareTagId, feedingTagId, nightTagId))

        val tummyTimeRoutine = RoutineEntity(
            profileId = profileId,
            name = "Tummy Time & Burp",
            notes = "Short daily loop session during awake windows.",
            iconKey = "wb_sunny",
            colorArgb = TagPalette[3].value.toLong(),
            ruleType = ScheduleRuleType.DAILY_LOOP,
            intervalMinutes = 240,
            loopWindowStartMinutes = 8 * 60,
            loopWindowEndMinutes = 20 * 60,
            reminderEnabled = true,
            reminderOffsetMinutes = 0,
            customReminderText = "Scheduled awake-window tummy time loop.",
            isActive = true,
            lastLoggedAtMillis = null,
            nextDueAtMillis = null,
            createdAtMillis = now,
        )
        val tummyId = routineDao.insertRoutine(tummyTimeRoutine)
        routineDao.setRoutineTags(tummyId, listOf(babyCareTagId))
    }

    private suspend fun seedWorkFocusPack(
        profileId: Long,
        now: Long,
        ensureTag: suspend (String, Int, String) -> Long,
    ) {
        val focusTagId = ensureTag("Deep Work", 4, "self_improvement")
        val breakTagId = ensureTag("Breaks", 6, "spa")

        val sprintRoutine = RoutineEntity(
            profileId = profileId,
            name = "Deep Focus Sprint",
            notes = "90-minute focus timer starts once the previous sprint is logged.",
            iconKey = "self_improvement",
            colorArgb = TagPalette[4].value.toLong(),
            ruleType = ScheduleRuleType.AFTER_COMPLETION,
            intervalMinutes = 90,
            reminderEnabled = true,
            customReminderText = "Ready for your next deep work block.",
            isActive = true,
            lastLoggedAtMillis = null,
            nextDueAtMillis = null,
            createdAtMillis = now,
        )
        val sprintId = routineDao.insertRoutine(sprintRoutine)
        routineDao.setRoutineTags(sprintId, listOf(focusTagId))

        val stretchRoutine = RoutineEntity(
            profileId = profileId,
            name = "Stretch & Eye Rest",
            notes = "Look 20 ft away and stand up for 5 minutes after each sprint.",
            iconKey = "spa",
            colorArgb = TagPalette[6].value.toLong(),
            ruleType = ScheduleRuleType.AFTER_DEPENDENCY,
            intervalMinutes = 15,
            dependsOnRoutineId = sprintId,
            dependencyDelayMinutes = 0,
            reminderEnabled = true,
            customReminderText = "Focus sprint logged — take a quick stretch & eye break.",
            isActive = true,
            lastLoggedAtMillis = null,
            nextDueAtMillis = null,
            createdAtMillis = now,
        )
        val stretchId = routineDao.insertRoutine(stretchRoutine)
        routineDao.setRoutineTags(stretchId, listOf(breakTagId, focusTagId))

        val hydrationRoutine = RoutineEntity(
            profileId = profileId,
            name = "Hydration Check",
            notes = "Hourly water refill loop during work hours.",
            iconKey = "water_drop",
            colorArgb = TagPalette[0].value.toLong(),
            ruleType = ScheduleRuleType.DAILY_LOOP,
            intervalMinutes = 60,
            loopWindowStartMinutes = 9 * 60,
            loopWindowEndMinutes = 18 * 60,
            reminderEnabled = true,
            isActive = true,
            lastLoggedAtMillis = null,
            nextDueAtMillis = null,
            createdAtMillis = now,
        )
        val hydrationId = routineDao.insertRoutine(hydrationRoutine)
        routineDao.setRoutineTags(hydrationId, listOf(breakTagId))
    }

    private suspend fun seedFitnessPack(
        profileId: Long,
        now: Long,
        ensureTag: suspend (String, Int, String) -> Long,
    ) {
        val trainingTagId = ensureTag("Training", 1, "directions_walk")
        val recoveryTagId = ensureTag("Recovery", 5, "favorite")

        val workoutRoutine = RoutineEntity(
            profileId = profileId,
            name = "Workout Session",
            notes = "Log strength, cardio, or run to trigger recovery chain.",
            iconKey = "directions_walk",
            colorArgb = TagPalette[1].value.toLong(),
            ruleType = ScheduleRuleType.MANUAL_ONLY,
            intervalMinutes = 60,
            reminderEnabled = false,
            isActive = true,
            lastLoggedAtMillis = null,
            nextDueAtMillis = null,
            createdAtMillis = now,
        )
        val workoutId = routineDao.insertRoutine(workoutRoutine)
        routineDao.setRoutineTags(workoutId, listOf(trainingTagId))

        val refuelRoutine = RoutineEntity(
            profileId = profileId,
            name = "Protein & Electrolyte Refuel",
            notes = "Starts 15m after logging a workout.",
            iconKey = "restaurant",
            colorArgb = TagPalette[3].value.toLong(),
            ruleType = ScheduleRuleType.AFTER_DEPENDENCY,
            intervalMinutes = 30,
            dependsOnRoutineId = workoutId,
            dependencyDelayMinutes = 15,
            reminderEnabled = true,
            customReminderText = "Post-workout refuel window is open.",
            isActive = true,
            lastLoggedAtMillis = null,
            nextDueAtMillis = null,
            createdAtMillis = now,
        )
        val refuelId = routineDao.insertRoutine(refuelRoutine)
        routineDao.setRoutineTags(refuelId, listOf(recoveryTagId))

        val mobilityRoutine = RoutineEntity(
            profileId = profileId,
            name = "Mobility & Foam Roll",
            notes = "Evening cooldown or 12h recovery timer.",
            iconKey = "favorite",
            colorArgb = TagPalette[5].value.toLong(),
            ruleType = ScheduleRuleType.AFTER_COMPLETION,
            intervalMinutes = 12 * 60,
            reminderEnabled = true,
            isActive = true,
            lastLoggedAtMillis = null,
            nextDueAtMillis = null,
            createdAtMillis = now,
        )
        val mobilityId = routineDao.insertRoutine(mobilityRoutine)
        routineDao.setRoutineTags(mobilityId, listOf(recoveryTagId, trainingTagId))
    }

    private suspend fun seedHomePetsPack(
        profileId: Long,
        now: Long,
        ensureTag: suspend (String, Int, String) -> Long,
    ) {
        val petsTagId = ensureTag("Pets", 6, "favorite")
        val homeTagId = ensureTag("Home", 7, "cleaning_services")

        val walkRoutine = RoutineEntity(
            profileId = profileId,
            name = "Pet Walk & Potty Break",
            notes = "4-hour timer starts from last walk.",
            iconKey = "directions_walk",
            colorArgb = TagPalette[6].value.toLong(),
            ruleType = ScheduleRuleType.AFTER_COMPLETION,
            intervalMinutes = 240,
            reminderEnabled = true,
            isActive = true,
            lastLoggedAtMillis = null,
            nextDueAtMillis = null,
            createdAtMillis = now,
        )
        val walkId = routineDao.insertRoutine(walkRoutine)
        routineDao.setRoutineTags(walkId, listOf(petsTagId))

        val waterBowlRoutine = RoutineEntity(
            profileId = profileId,
            name = "Fresh Water & Paw Wipe",
            notes = "Follows every pet walk.",
            iconKey = "water_drop",
            colorArgb = TagPalette[4].value.toLong(),
            ruleType = ScheduleRuleType.AFTER_DEPENDENCY,
            dependsOnRoutineId = walkId,
            dependencyDelayMinutes = 0,
            reminderEnabled = true,
            isActive = true,
            lastLoggedAtMillis = null,
            nextDueAtMillis = null,
            createdAtMillis = now,
        )
        val bowlId = routineDao.insertRoutine(waterBowlRoutine)
        routineDao.setRoutineTags(bowlId, listOf(petsTagId))

        val resetRoutine = RoutineEntity(
            profileId = profileId,
            name = "10-Min Kitchen Reset",
            notes = "Daily loop tidy check.",
            iconKey = "cleaning_services",
            colorArgb = TagPalette[7].value.toLong(),
            ruleType = ScheduleRuleType.DAILY_LOOP,
            intervalMinutes = 360,
            loopWindowStartMinutes = 9 * 60,
            loopWindowEndMinutes = 21 * 60,
            reminderEnabled = true,
            isActive = true,
            lastLoggedAtMillis = null,
            nextDueAtMillis = null,
            createdAtMillis = now,
        )
        val resetId = routineDao.insertRoutine(resetRoutine)
        routineDao.setRoutineTags(resetId, listOf(homeTagId))
    }

    private suspend fun seedMedsWellnessPack(
        profileId: Long,
        now: Long,
        ensureTag: suspend (String, Int, String) -> Long,
    ) {
        val medsTagId = ensureTag("Meds", 2, "medication")
        val wellnessTagId = ensureTag("Wellness", 0, "spa")

        val doseRoutine = RoutineEntity(
            profileId = profileId,
            name = "Daily Medication",
            notes = "Repeats on a 12-hour daily loop.",
            iconKey = "medication",
            colorArgb = TagPalette[2].value.toLong(),
            ruleType = ScheduleRuleType.DAILY_LOOP,
            intervalMinutes = 12 * 60,
            loopWindowStartMinutes = 8 * 60,
            loopWindowEndMinutes = 20 * 60,
            reminderEnabled = true,
            isActive = true,
            lastLoggedAtMillis = null,
            nextDueAtMillis = null,
            createdAtMillis = now,
        )
        val doseId = routineDao.insertRoutine(doseRoutine)
        routineDao.setRoutineTags(doseId, listOf(medsTagId))

        val checkinRoutine = RoutineEntity(
            profileId = profileId,
            name = "Symptom & Energy Check-in",
            notes = "Triggers 60m after logging medication.",
            iconKey = "favorite",
            colorArgb = TagPalette[0].value.toLong(),
            ruleType = ScheduleRuleType.AFTER_DEPENDENCY,
            dependsOnRoutineId = doseId,
            dependencyDelayMinutes = 60,
            reminderEnabled = true,
            isActive = true,
            lastLoggedAtMillis = null,
            nextDueAtMillis = null,
            createdAtMillis = now,
        )
        val checkinId = routineDao.insertRoutine(checkinRoutine)
        routineDao.setRoutineTags(checkinId, listOf(medsTagId, wellnessTagId))
    }

    suspend fun logRoutine(
        routineId: Long,
        note: String = "",
        loggedAtMillis: Long = System.currentTimeMillis(),
    ): List<String> {
        val relation = routineDao.getRoutineWithTags(routineId) ?: return emptyList()
        val routine = relation.routine
        val settings = settingsDataStore.settingsFlow.first()

        val previousLog = eventLogDao.getLatestLogForRoutine(routineId)
        val elapsedSincePrevious = previousLog?.let {
            (loggedAtMillis - it.loggedAtMillis).takeIf { diff -> diff >= 0L }
        }

        val parentName = routine.dependsOnRoutineId?.let { parentId ->
            routineDao.getRoutineById(parentId)?.name
        }

        val now = System.currentTimeMillis()
        val nextDue = RoutineScheduleEngine.computeNextDueAfterLog(routine, loggedAtMillis)
        val updatedRoutine = routine.copy(
            lastLoggedAtMillis = loggedAtMillis,
            nextDueAtMillis = nextDue,
            snoozedUntilMillis = null,
            updatedAtMillis = now,
        )
        routineDao.updateRoutine(updatedRoutine)
        reminderScheduler.scheduleForRoutine(updatedRoutine, settings)

        val dependents = routineDao.getDependentRoutines(routineId)
        val triggeredNames = mutableListOf<String>()
        for (child in dependents) {
            val childDue = RoutineScheduleEngine.computeDependencyTriggeredDue(child, loggedAtMillis)
            if (childDue != null) {
                val updatedChild = child.copy(
                    nextDueAtMillis = childDue,
                    snoozedUntilMillis = null,
                    updatedAtMillis = now,
                )
                routineDao.updateRoutine(updatedChild)
                reminderScheduler.scheduleForRoutine(updatedChild, settings)
                triggeredNames.add(child.name)
            }
        }

        val tagIdsCsv = relation.tags.joinToString(",") { it.id.toString() }
        val author = authorProvider?.invoke()
        eventLogDao.insertLog(
            EventLogEntity(
                profileId = routine.profileId,
                routineId = routine.id,
                routineNameSnapshot = routine.name,
                routineIconSnapshot = routine.iconKey,
                routineColorArgb = routine.colorArgb,
                loggedAtMillis = loggedAtMillis,
                elapsedSincePreviousMillis = elapsedSincePrevious,
                triggeredByRoutineName = if (routine.ruleType == ScheduleRuleType.AFTER_DEPENDENCY) parentName else null,
                triggeredDownstreamNames = triggeredNames.joinToString(", "),
                tagIdsCsv = tagIdsCsv,
                note = note.trim(),
                loggedByUid = author?.uid,
                loggedByName = author?.displayName,
                updatedAtMillis = now,
            ),
        )
        if (routine.ruleType == ScheduleRuleType.SET_TIMES) refreshSetTimesDue(routine.id)

        notifyChanged()
        return triggeredNames
    }

    suspend fun snoozeRoutine(routineId: Long, snoozeMinutes: Int) {
        val routine = routineDao.getRoutineById(routineId) ?: return
        val settings = settingsDataStore.settingsFlow.first()
        val now = System.currentTimeMillis()
        val snoozedUntil = now + snoozeMinutes.coerceAtLeast(1) * 60_000L
        val updated = routine.copy(
            snoozedUntilMillis = snoozedUntil,
            // At Set Times keeps the slot it's snoozing, so the snooze ends with that slot.
            nextDueAtMillis = if (routine.ruleType == ScheduleRuleType.SET_TIMES) routine.nextDueAtMillis else snoozedUntil,
            updatedAtMillis = now,
        )
        routineDao.updateRoutine(updated)
        reminderScheduler.scheduleForRoutine(updated, settings)
        notifyChanged()
    }

    suspend fun saveRoutine(
        routine: RoutineEntity,
        tagIds: List<Long>,
        startTimerImmediately: Boolean = true,
    ): Long {
        val settings = settingsDataStore.settingsFlow.first()
        val now = System.currentTimeMillis()
        val targetProfileId = if (routine.profileId > 0L) {
            routine.profileId
        } else {
            resolveOrCreateFallbackProfileId(settings.activeProfileId)
        }

        // At Set Times: changing the schedule restarts the tally; other edits keep it.
        val previous = if (routine.id != 0L) routineDao.getRoutineById(routine.id) else null
        val previousSchedule = previous?.setTimesSchedule()
        // Note schedule changes on this device for the suggestion cooldown (not name, icon, tags…).
        if (previous == null || previous.ruleType != routine.ruleType ||
            previous.intervalMinutes != routine.intervalMinutes ||
            previous.loopWindowStartMinutes != routine.loopWindowStartMinutes ||
            previous.loopWindowEndMinutes != routine.loopWindowEndMinutes ||
            previous.dependsOnRoutineId != routine.dependsOnRoutineId ||
            previous.dependencyDelayMinutes != routine.dependencyDelayMinutes
        ) {
            settingsDataStore.noteScheduleEdited(routine.syncUuid, now)
        }
        val incomingSchedule = if (routine.ruleType == ScheduleRuleType.SET_TIMES) SetTimesSchedule.sanitize(routine.setTimesJson) else null
        val setTimesJson = incomingSchedule?.let { incoming ->
            incoming.copy(
                editedAtMillis = if (previousSchedule != null && !incoming.scheduleDiffers(previousSchedule)) {
                    previousSchedule.editedAtMillis
                } else {
                    now
                },
                tallyResetAtMillis = previousSchedule?.tallyResetAtMillis,
            ).toJson().toString()
        } ?: routine.setTimesJson
        // A rule we can't run without a schedule falls back to On-Demand.
        val ruleType = if (routine.ruleType == ScheduleRuleType.SET_TIMES && incomingSchedule == null) {
            ScheduleRuleType.MANUAL_ONLY
        } else {
            routine.ruleType
        }

        val computedNextDue = when {
            !routine.isActive -> null
            ruleType == ScheduleRuleType.SET_TIMES -> null // set by refreshSetTimesDue below
            routine.id == 0L && startTimerImmediately -> {
                RoutineScheduleEngine.computeInitialNextDue(routine, now)
            }
            routine.id != 0L && routine.ruleType == ScheduleRuleType.AFTER_COMPLETION && routine.lastLoggedAtMillis != null -> {
                RoutineScheduleEngine.computeNextDueAfterLog(routine, routine.lastLoggedAtMillis)
            }
            routine.id != 0L && routine.ruleType == ScheduleRuleType.DAILY_LOOP -> {
                RoutineScheduleEngine.computeNextDailyLoopOccurrence(
                    referenceMillis = now,
                    intervalMinutes = routine.intervalMinutes.coerceAtLeast(15),
                    windowStartMinutes = routine.loopWindowStartMinutes,
                    windowEndMinutes = routine.loopWindowEndMinutes,
                )
            }
            routine.ruleType == ScheduleRuleType.AFTER_DEPENDENCY -> routine.nextDueAtMillis
            routine.ruleType == ScheduleRuleType.MANUAL_ONLY -> null
            else -> routine.nextDueAtMillis
        }

        val entityToSave = routine.copy(
            profileId = targetProfileId,
            ruleType = ruleType,
            setTimesJson = setTimesJson,
            nextDueAtMillis = computedNextDue,
            snoozedUntilMillis = null,
            updatedAtMillis = now,
        )

        val savedId = if (entityToSave.id == 0L) {
            routineDao.insertRoutine(entityToSave)
        } else {
            routineDao.updateRoutine(entityToSave)
            entityToSave.id
        }

        routineDao.setRoutineTags(savedId, tagIds)
        val savedEntity = entityToSave.copy(id = savedId)
        reminderScheduler.scheduleForRoutine(savedEntity, settings)
        if (ruleType == ScheduleRuleType.SET_TIMES) refreshSetTimesDue(savedId, force = true)
        notifyChanged()
        return savedId
    }

    suspend fun toggleRoutineActive(routineId: Long, active: Boolean) {
        val routine = routineDao.getRoutineById(routineId) ?: return
        val settings = settingsDataStore.settingsFlow.first()
        val now = System.currentTimeMillis()
        val nextDue = if (active) {
            routine.nextDueAtMillis ?: RoutineScheduleEngine.computeInitialNextDue(
                routine.copy(isActive = true),
                now,
            )
        } else {
            null
        }
        val updated = routine.copy(
            isActive = active,
            nextDueAtMillis = nextDue,
            snoozedUntilMillis = null,
            updatedAtMillis = now,
        )
        routineDao.updateRoutine(updated)
        reminderScheduler.scheduleForRoutine(updated, settings)
        if (updated.ruleType == ScheduleRuleType.SET_TIMES) refreshSetTimesDue(routineId, force = true)
        notifyChanged()
    }

    suspend fun deleteRoutine(routineId: Long) {
        val existing = routineDao.getRoutineById(routineId)
        if (existing != null) {
            syncTombstoneDao?.upsertTombstone(
                SyncTombstoneEntity(
                    syncUuid = existing.syncUuid,
                    entityType = SyncEntityType.ROUTINE,
                    deletedAtMillis = System.currentTimeMillis(),
                ),
            )
        }
        reminderScheduler.cancelForRoutine(routineId)
        routineDao.deleteRoutineById(routineId)
        notifyChanged()
    }

    suspend fun saveTag(tag: TagEntity): Long {
        val settings = settingsDataStore.settingsFlow.first()
        val now = System.currentTimeMillis()
        val targetProfileId = if (tag.profileId > 0L) {
            tag.profileId
        } else {
            resolveOrCreateFallbackProfileId(settings.activeProfileId)
        }
        val scopedTag = tag.copy(profileId = targetProfileId, updatedAtMillis = now)
        val id = if (scopedTag.id == 0L) {
            tagDao.insertTag(scopedTag)
        } else {
            tagDao.updateTag(scopedTag)
            scopedTag.id
        }
        notifyChanged()
        return id
    }

    suspend fun deleteTag(tagId: Long) {
        val existing = tagDao.getTagById(tagId)
        if (existing != null) {
            syncTombstoneDao?.upsertTombstone(
                SyncTombstoneEntity(
                    syncUuid = existing.syncUuid,
                    entityType = SyncEntityType.TAG,
                    deletedAtMillis = System.currentTimeMillis(),
                ),
            )
        }
        tagDao.deleteTagById(tagId)
        notifyChanged()
    }

    suspend fun updateLogNote(logId: Long, note: String) {
        val existing = eventLogDao.getLogById(logId) ?: return
        eventLogDao.updateLog(
            existing.copy(
                note = note.trim(),
                updatedAtMillis = System.currentTimeMillis(),
            ),
        )
        notifyChanged()
    }

    suspend fun updateLogEntry(
        logId: Long,
        newLoggedAtMillis: Long,
        newNote: String,
    ): List<String> {
        val now = System.currentTimeMillis()
        val existing = eventLogDao.getLogById(logId) ?: return emptyList()
        val updatedEntry = existing.copy(
            loggedAtMillis = newLoggedAtMillis,
            note = newNote.trim(),
            updatedAtMillis = now,
        )
        eventLogDao.updateLog(updatedEntry)

        val routineId = existing.routineId ?: return emptyList()
        val routineLogs = eventLogDao.getLogsForRoutineAsc(routineId)
        for (i in routineLogs.indices) {
            val item = routineLogs[i]
            val expectedGap = if (i == 0) {
                null
            } else {
                (item.loggedAtMillis - routineLogs[i - 1].loggedAtMillis).coerceAtLeast(0L)
            }
            if (item.elapsedSincePreviousMillis != expectedGap) {
                eventLogDao.updateLog(
                    item.copy(
                        elapsedSincePreviousMillis = expectedGap,
                        updatedAtMillis = now,
                    ),
                )
            }
        }

        refreshSetTimesDue(routineId)
        val routine = routineDao.getRoutineById(routineId) ?: return emptyList()
        val settings = settingsDataStore.settingsFlow.first()
        val latestLog = routineLogs.lastOrNull() ?: return emptyList()
        val adjustedNames = mutableListOf<String>()

        if (routine.lastLoggedAtMillis != latestLog.loggedAtMillis) {
            val recalculatedDue = if (routine.isActive && routine.nextDueAtMillis != null &&
                (routine.ruleType == ScheduleRuleType.AFTER_COMPLETION ||
                    routine.ruleType == ScheduleRuleType.DAILY_LOOP)
            ) {
                RoutineScheduleEngine.computeNextDueAfterLog(routine, latestLog.loggedAtMillis)
            } else {
                routine.nextDueAtMillis
            }

            val updatedRoutine = routine.copy(
                lastLoggedAtMillis = latestLog.loggedAtMillis,
                nextDueAtMillis = recalculatedDue,
                snoozedUntilMillis = if (recalculatedDue != routine.nextDueAtMillis) null else routine.snoozedUntilMillis,
                updatedAtMillis = now,
            )
            routineDao.updateRoutine(updatedRoutine)
            reminderScheduler.scheduleForRoutine(updatedRoutine, settings)
            if (recalculatedDue != routine.nextDueAtMillis && recalculatedDue != null) {
                adjustedNames.add(routine.name)
            }

            val dependents = routineDao.getDependentRoutines(routineId)
            for (child in dependents) {
                if (child.isActive &&
                    child.ruleType == ScheduleRuleType.AFTER_DEPENDENCY &&
                    child.nextDueAtMillis != null
                ) {
                    val childDue = RoutineScheduleEngine.computeDependencyTriggeredDue(
                        child,
                        latestLog.loggedAtMillis,
                    )
                    if (childDue != null && childDue != child.nextDueAtMillis) {
                        val updatedChild = child.copy(
                            nextDueAtMillis = childDue,
                            snoozedUntilMillis = null,
                            updatedAtMillis = now,
                        )
                        routineDao.updateRoutine(updatedChild)
                        reminderScheduler.scheduleForRoutine(updatedChild, settings)
                        adjustedNames.add(child.name)
                    }
                }
            }
        }

        notifyChanged()
        return adjustedNames
    }

    suspend fun deleteLog(logId: Long) {
        val existing = eventLogDao.getLogById(logId)
        if (existing != null) {
            syncTombstoneDao?.upsertTombstone(
                SyncTombstoneEntity(
                    syncUuid = existing.syncUuid,
                    entityType = SyncEntityType.EVENT_LOG,
                    deletedAtMillis = System.currentTimeMillis(),
                ),
            )
        }
        eventLogDao.deleteLogById(logId)
        existing?.routineId?.let { refreshSetTimesDue(it) }
        notifyChanged()
    }

    /**
     * Brings At Set Times routines' nextDueAtMillis up to date with their logs: the current
     * slot's time, or null once a one-off schedule has finished. Missed slots move the routine
     * on without any change, so this also runs from reminders, on boot and when the app opens.
     * [routineId] null means every such routine. [force] reschedules the reminder even when the
     * due time didn't change.
     */
    suspend fun refreshSetTimesDue(
        routineId: Long? = null,
        nowMillis: Long = System.currentTimeMillis(),
        force: Boolean = false,
    ) {
        val all = if (routineId != null) {
            listOfNotNull(routineDao.getRoutineById(routineId))
        } else {
            routineDao.getAllRoutines()
        }
        val candidates = all.filter { it.ruleType == ScheduleRuleType.SET_TIMES }
        if (candidates.isEmpty()) return
        val settings = settingsDataStore.settingsFlow.first()
        for (routine in candidates) {
            val due = if (routine.isActive) {
                val logs = eventLogDao.getLogsForRoutineAsc(routine.id).map { it.loggedAtMillis }
                routine.evaluateSetTimes(logs, nowMillis)?.current?.atMillis
            } else {
                null
            }
            if (due == routine.nextDueAtMillis && !force) continue
            // A snooze ends once the slot it was for is over.
            val updated = if (due == routine.nextDueAtMillis) {
                routine
            } else {
                routine.copy(nextDueAtMillis = due, snoozedUntilMillis = null)
            }
            if (updated !== routine) routineDao.updateRoutine(updated)
            reminderScheduler.scheduleForRoutine(updated, settings)
        }
    }

    fun scheduleSetTimesAdvance(routine: RoutineEntity, slotMillis: Long) =
        reminderScheduler.scheduleSetTimesAdvance(routine, slotMillis)

    /** Applies a schedule suggestion: moves one time. Counts as a schedule change. */
    suspend fun applySuggestion(routineId: Long, suggestion: TimeSuggestion) {
        val routine = routineDao.getRoutineById(routineId) ?: return
        val now = System.currentTimeMillis()
        if (suggestion.kind == SuggestionKind.SET_TIME) {
            val schedule = routine.setTimesSchedule() ?: return
            routineDao.updateRoutine(
                routine.copy(
                    // Restart the missed tally, not the 14-day suggestion wait (docs/insights.md).
                    setTimesJson = ScheduleSuggestions.apply(schedule, suggestion).copy(tallyResetAtMillis = now).toJson().toString(),
                    updatedAtMillis = now,
                ),
            )
            refreshSetTimesDue(routineId, now, force = true)
        } else {
            val changed = ScheduleSuggestions.apply(routine, suggestion).copy(updatedAtMillis = now)
            // Move the current due time with the change.
            var nextDue = routine.nextDueAtMillis
            if (routine.isActive && routine.snoozedUntilMillis == null) {
                if (suggestion.kind == SuggestionKind.DELAY) {
                    nextDue = nextDue?.plus((changed.dependencyDelayMinutes - routine.dependencyDelayMinutes) * 60_000L)
                } else {
                    routine.lastLoggedAtMillis?.let { nextDue = RoutineScheduleEngine.computeNextDueAfterLog(changed, it) }
                }
            }
            val updated = changed.copy(nextDueAtMillis = nextDue)
            routineDao.updateRoutine(updated)
            reminderScheduler.scheduleForRoutine(updated, settingsDataStore.settingsFlow.first())
        }
        // No edit cooldown here: the applied value now matches the logs, so it won't be
        // suggested again, and the routine's other suggestions stay.
        notifyChanged()
    }

    /** "Reset tally": stop counting missed slots before now. */
    suspend fun resetSetTimesTally(routineId: Long) {
        val routine = routineDao.getRoutineById(routineId) ?: return
        val schedule = routine.setTimesSchedule() ?: return
        val now = System.currentTimeMillis()
        routineDao.updateRoutine(
            routine.copy(
                setTimesJson = schedule.copy(tallyResetAtMillis = now).toJson().toString(),
                updatedAtMillis = now,
            ),
        )
        refreshSetTimesDue(routineId, now)
        notifyChanged()
    }

    /** Sets one routine's reminder from its current state (e.g. a stale alarm found it changed). */
    suspend fun rescheduleReminder(routineId: Long) {
        val routine = routineDao.getRoutineById(routineId) ?: return
        reminderScheduler.scheduleForRoutine(routine, settingsDataStore.settingsFlow.first())
    }

    suspend fun rescheduleAllReminders() {
        refreshSetTimesDue()
        val settings = settingsDataStore.settingsFlow.first()
        val pending = routineDao.getRoutinesWithPendingReminders()
        for (routine in pending) {
            reminderScheduler.scheduleForRoutine(routine, settings)
        }
    }

    @Volatile
    private var dynamicMutationListener: (() -> Unit)? = null

    fun setMutationListener(listener: (() -> Unit)?) {
        dynamicMutationListener = listener
    }

    private fun notifyChanged() {
        onLocalDataChanged?.invoke()
        dynamicMutationListener?.invoke()
    }

    private suspend fun resolveOrCreateFallbackProfileId(preferredId: Long): Long {
        if (preferredId > 0L && profileDao.getProfileById(preferredId) != null) {
            return preferredId
        }
        val firstExisting = profileDao.getAllProfiles().firstOrNull()
        if (firstExisting != null) return firstExisting.id
        val createdId = profileDao.insertProfile(
            ProfileEntity(
                name = "Personal",
                iconKey = "schedule",
                colorArgb = TagPalette[0].value.toLong(),
            ),
        )
        settingsDataStore.setActiveProfileId(createdId)
        return createdId
    }
}
