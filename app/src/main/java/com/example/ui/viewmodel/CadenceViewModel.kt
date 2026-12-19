package com.example.ui.viewmodel

import android.content.ContentResolver
import android.net.Uri
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.entity.AlertQuality
import com.example.data.local.entity.EventLogEntity
import com.example.data.local.entity.ProfileEntity
import com.example.data.local.entity.RoutineEntity
import com.example.data.local.entity.RoutineTagCrossRef
import com.example.data.local.entity.RoutineWithTagsRelation
import com.example.data.local.entity.ScheduleRuleType
import com.example.data.local.entity.TagEntity
import com.example.data.preferences.SettingsDataStore
import com.example.data.preferences.UserSettings
import com.example.data.repository.CadenceRepository
import com.example.data.sync.BackupPreview
import com.example.data.sync.DavConnectionConfig
import com.example.data.sync.DavTestState
import com.example.data.sync.GoogleAuthHelper
import com.example.data.sync.RestoreMode
import com.example.data.sync.SyncCoordinator
import com.example.data.sync.SyncOperationState
import com.example.data.sync.SyncProvider
import com.example.data.sync.safeFirebaseAuthStateFlow
import com.example.domain.engine.RoutineScheduleEngine
import com.example.domain.engine.RoutineUrgency
import com.example.domain.engine.ScheduleSuggestions
import com.example.domain.engine.SetTimesStatus
import com.example.domain.engine.TimeSuggestion
import com.example.domain.engine.evaluateSetTimes
import com.example.domain.model.FocusPack
import com.example.ui.theme.ThemePreference
import com.example.ui.util.TimeFormatters
import com.example.ui.components.suggestionTarget
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ProfileSummaryUi(
    val profile: ProfileEntity,
    val routineCount: Int,
    val activeTimerCount: Int,
    val dueCount: Int,
)

data class RoutineItemUi(
    val routine: RoutineEntity,
    val tags: List<TagEntity>,
    val dependsOnRoutine: RoutineEntity?,
    val downstreamRoutines: List<RoutineEntity>,
    val urgency: RoutineUrgency,
    val progressFraction: Float,
    val effectiveDueMillis: Long?,
    val todayCount: Int,
    /** Slots, missed tally and the current slot, for At Set Times routines. */
    val setTimesStatus: SetTimesStatus? = null,
) {
    val isActiveTimer: Boolean
        get() = routine.isActive && effectiveDueMillis != null
}

data class TagWithStatsUi(
    val tag: TagEntity,
    val routineCount: Int,
    val todayLogCount: Int,
    val totalLogCount: Int,
    val activeTimerCount: Int,
    val lastLoggedAtMillis: Long?,
)

data class RoutineSummaryRow(
    val routineId: Long?,
    val name: String,
    val colorArgb: Long,
    val iconKey: String,
    val count: Int,
    val avgIntervalMinutes: Int?,
)

data class TagSummaryRow(
    val tag: TagEntity,
    val count: Int,
)

data class CadenceUiState(
    val isLoading: Boolean = true,
    val nowMillis: Long = System.currentTimeMillis(),
    val profiles: List<ProfileSummaryUi> = emptyList(),
    val activeProfile: ProfileEntity? = null,
    val routines: List<RoutineItemUi> = emptyList(),
    val tags: List<TagEntity> = emptyList(),
    val tagsWithStats: List<TagWithStatsUi> = emptyList(),
    val selectedDashboardTagId: Long? = null,
    val selectedDayOffset: Int = 0,
    val dayLogs: List<EventLogEntity> = emptyList(),
    val allLogs: List<EventLogEntity> = emptyList(),
    val dayRoutineSummary: List<RoutineSummaryRow> = emptyList(),
    val dayTagSummary: List<TagSummaryRow> = emptyList(),
    val settings: UserSettings = UserSettings(),
    val bannerMessage: String? = null,
    val syncOperationState: SyncOperationState = SyncOperationState.Idle,
    val davTestState: DavTestState = DavTestState.Idle,
    val backupPreview: BackupPreview? = null,
    val googleAccountEmail: String? = null,
    val currentUserUid: String? = null,
    val isGoogleSignedIn: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
class CadenceViewModel(
    private val repository: CadenceRepository,
    private val settingsDataStore: SettingsDataStore,
    private val syncCoordinator: SyncCoordinator? = null,
) : ViewModel() {

    private val selectedDashboardTagId = MutableStateFlow<Long?>(null)
    private val selectedDayOffset = MutableStateFlow(0)
    private val bannerMessage = MutableStateFlow<String?>(null)
    private val davTestState = MutableStateFlow<DavTestState>(DavTestState.Idle)
    private val backupPreview = MutableStateFlow<BackupPreview?>(null)

    private val tickerFlow = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(1_000L)
        }
    }

    init {
        // At Set Times routines may have missed slots while the app was closed.
        viewModelScope.launch { repository.refreshSetTimesDue() }
    }

    private val dayLogsFlow = selectedDayOffset.flatMapLatest { offset ->
        val (start, end) = TimeFormatters.dayRangeMillis(offset)
        repository.observeLogsInRange(start, end)
    }

    private data class CoreSnapshot(
        val profiles: List<ProfileEntity>,
        val routines: List<RoutineWithTagsRelation>,
        val tags: List<TagEntity>,
        val crossRefs: List<RoutineTagCrossRef>,
        val allLogs: List<EventLogEntity>,
        val dayLogs: List<EventLogEntity>,
    )

    private data class SyncUiSnapshot(
        val banner: String?,
        val syncOperationState: SyncOperationState,
        val davTestState: DavTestState,
        val backupPreview: BackupPreview?,
        val googleEmail: String?,
        val googleUid: String?,
        val isGoogleSignedIn: Boolean,
    )

    private val coreSnapshotFlow = combine(
        repository.observeAllProfiles(),
        repository.observeAllRoutinesWithTags(),
        repository.observeAllTags(),
        repository.observeAllCrossRefs(),
        repository.observeAllLogs(),
        dayLogsFlow,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        CoreSnapshot(
            profiles = values[0] as List<ProfileEntity>,
            routines = values[1] as List<RoutineWithTagsRelation>,
            tags = values[2] as List<TagEntity>,
            crossRefs = values[3] as List<RoutineTagCrossRef>,
            allLogs = values[4] as List<EventLogEntity>,
            dayLogs = values[5] as List<EventLogEntity>,
        )
    }

    private val syncUiFlow = combine(
        bannerMessage,
        syncCoordinator?.syncState ?: flowOf(SyncOperationState.Idle),
        davTestState,
        backupPreview,
        safeFirebaseAuthStateFlow(),
    ) { banner, syncOp, davTest, preview, firebaseUser ->
        SyncUiSnapshot(
            banner = banner,
            syncOperationState = syncOp,
            davTestState = davTest,
            backupPreview = preview,
            googleEmail = firebaseUser?.email,
            googleUid = firebaseUser?.uid,
            isGoogleSignedIn = firebaseUser != null,
        )
    }

    val uiState: StateFlow<CadenceUiState> = combine(
        coreSnapshotFlow,
        settingsDataStore.settingsFlow,
        tickerFlow,
        selectedDashboardTagId,
        selectedDayOffset,
        syncUiFlow,
    ) { values ->
        val snapshot = values[0] as CoreSnapshot
        val settings = values[1] as UserSettings
        val nowMillis = values[2] as Long
        val activeTagFilter = values[3] as Long?
        val dayOffset = values[4] as Int
        val syncUi = values[5] as SyncUiSnapshot

        val activeProfile = snapshot.profiles.firstOrNull { it.id == settings.activeProfileId }
            ?: snapshot.profiles.firstOrNull()
        val activeProfileId = activeProfile?.id

        val profileSummaries = snapshot.profiles.map { profile ->
            val pRoutines = snapshot.routines.filter { it.routine.profileId == profile.id }.map { it.routine }
            val activeTimerCount = pRoutines.count {
                it.isActive && (it.snoozedUntilMillis ?: it.nextDueAtMillis) != null
            }
            val dueCount = pRoutines.count { r ->
                if (!r.isActive) return@count false
                val urgency = RoutineScheduleEngine.evaluateUrgency(r, nowMillis)
                urgency == RoutineUrgency.OVERDUE || urgency == RoutineUrgency.DUE_SOON
            }
            ProfileSummaryUi(
                profile = profile,
                routineCount = pRoutines.size,
                activeTimerCount = activeTimerCount,
                dueCount = dueCount,
            )
        }

        val scopedRoutines = if (activeProfileId == null) {
            snapshot.routines
        } else {
            snapshot.routines.filter { it.routine.profileId == activeProfileId }
        }
        val scopedTags = if (activeProfileId == null) {
            snapshot.tags
        } else {
            snapshot.tags.filter { it.profileId == activeProfileId }
        }
        val scopedAllLogs = if (activeProfileId == null) {
            snapshot.allLogs
        } else {
            snapshot.allLogs.filter { it.profileId == activeProfileId }
        }
        val scopedDayLogs = if (activeProfileId == null) {
            snapshot.dayLogs
        } else {
            snapshot.dayLogs.filter { it.profileId == activeProfileId }
        }

        val (todayStart, todayEnd) = TimeFormatters.dayRangeMillis(0)
        val todayLogs = scopedAllLogs.filter { it.loggedAtMillis in todayStart until todayEnd }

        val routineById = scopedRoutines.associate { it.routine.id to it.routine }
        val downstreamByParent = scopedRoutines
            .map { it.routine }
            .filter { it.dependsOnRoutineId != null }
            .groupBy { it.dependsOnRoutineId!! }

        val todayCountByRoutine = todayLogs
            .filter { it.routineId != null }
            .groupingBy { it.routineId!! }
            .eachCount()

        val logsByRoutine = scopedAllLogs
            .filter { it.routineId != null }
            .groupBy({ it.routineId!! }, { it.loggedAtMillis })

        val routineItems = scopedRoutines.map { relation ->
            val stored = relation.routine
            val setTimesStatus = stored.evaluateSetTimes(logsByRoutine[stored.id].orEmpty(), nowMillis)
            // The stored due time catches up on each change and at slot deadlines; show the
            // live slot meanwhile.
            val routine = if (setTimesStatus != null && stored.isActive) {
                val due = setTimesStatus.current?.atMillis
                stored.copy(
                    nextDueAtMillis = due,
                    snoozedUntilMillis = stored.snoozedUntilMillis.takeIf { due == stored.nextDueAtMillis },
                )
            } else {
                stored
            }
            val urgency = RoutineScheduleEngine.evaluateUrgency(routine, nowMillis)
            val progress = RoutineScheduleEngine.computeProgressFraction(routine, nowMillis)
            val effectiveDue = routine.snoozedUntilMillis ?: routine.nextDueAtMillis
            RoutineItemUi(
                setTimesStatus = setTimesStatus,
                routine = routine,
                tags = relation.tags,
                dependsOnRoutine = routine.dependsOnRoutineId?.let { routineById[it] },
                downstreamRoutines = downstreamByParent[routine.id].orEmpty(),
                urgency = urgency,
                progressFraction = progress,
                effectiveDueMillis = effectiveDue,
                todayCount = todayCountByRoutine[routine.id] ?: 0,
            )
        }.sortedWith(
            compareBy<RoutineItemUi>(
                { if (it.isActiveTimer) 0 else 1 },
                { urgencyRank(it.urgency) },
                { it.effectiveDueMillis ?: Long.MAX_VALUE },
                { it.routine.name.lowercase() },
            ),
        )

        val scopedRoutineIds = routineById.keys
        val routineIdsByTag = snapshot.crossRefs
            .filter { it.routineId in scopedRoutineIds }
            .groupBy({ it.tagId }, { it.routineId })

        val tagsWithStats = scopedTags.map { tag ->
            val tagStr = tag.id.toString()
            val matchingAllLogs = scopedAllLogs.filter { log ->
                log.tagIdsCsv.split(",").any { it.trim() == tagStr }
            }
            val matchingTodayLogs = todayLogs.filter { log ->
                log.tagIdsCsv.split(",").any { it.trim() == tagStr }
            }
            val taggedRoutineIds = routineIdsByTag[tag.id].orEmpty().toSet()
            val activeTimers = routineItems.count {
                it.routine.id in taggedRoutineIds && it.effectiveDueMillis != null && it.routine.isActive
            }
            TagWithStatsUi(
                tag = tag,
                routineCount = taggedRoutineIds.size,
                todayLogCount = matchingTodayLogs.size,
                totalLogCount = matchingAllLogs.size,
                activeTimerCount = activeTimers,
                lastLoggedAtMillis = matchingAllLogs.maxOfOrNull { it.loggedAtMillis },
            )
        }

        val dayRoutineSummary = scopedDayLogs
            .groupBy { it.routineNameSnapshot }
            .map { (name, logs) ->
                val sample = logs.first()
                val intervals = logs.mapNotNull { it.elapsedSincePreviousMillis }
                val avgMins = if (intervals.isNotEmpty()) {
                    (intervals.average() / 60_000.0).toInt()
                } else {
                    null
                }
                RoutineSummaryRow(
                    routineId = sample.routineId,
                    name = name,
                    colorArgb = sample.routineColorArgb,
                    iconKey = sample.routineIconSnapshot,
                    count = logs.size,
                    avgIntervalMinutes = avgMins,
                )
            }
            .sortedByDescending { it.count }

        val tagsById = scopedTags.associateBy { it.id }
        val dayTagCounts = mutableMapOf<Long, Int>()
        scopedDayLogs.forEach { log ->
            log.tagIdsCsv.split(",")
                .mapNotNull { it.trim().toLongOrNull() }
                .forEach { tid ->
                    if (tagsById.containsKey(tid)) {
                        dayTagCounts[tid] = (dayTagCounts[tid] ?: 0) + 1
                    }
                }
        }
        val dayTagSummary = dayTagCounts.entries
            .mapNotNull { (tid, count) -> tagsById[tid]?.let { TagSummaryRow(it, count) } }
            .sortedByDescending { it.count }

        val validActiveTagFilter = if (activeTagFilter != null && tagsById.containsKey(activeTagFilter)) {
            activeTagFilter
        } else {
            null
        }

        CadenceUiState(
            isLoading = false,
            nowMillis = nowMillis,
            profiles = profileSummaries,
            activeProfile = activeProfile,
            routines = routineItems,
            tags = scopedTags,
            tagsWithStats = tagsWithStats,
            selectedDashboardTagId = validActiveTagFilter,
            selectedDayOffset = dayOffset,
            dayLogs = scopedDayLogs,
            allLogs = scopedAllLogs,
            dayRoutineSummary = dayRoutineSummary,
            dayTagSummary = dayTagSummary,
            settings = settings,
            bannerMessage = syncUi.banner,
            syncOperationState = syncUi.syncOperationState,
            davTestState = syncUi.davTestState,
            backupPreview = syncUi.backupPreview,
            googleAccountEmail = syncUi.googleEmail,
            currentUserUid = syncUi.googleUid,
            isGoogleSignedIn = syncUi.isGoogleSignedIn,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CadenceUiState(),
    )

    private fun urgencyRank(urgency: RoutineUrgency): Int = when (urgency) {
        RoutineUrgency.OVERDUE -> 0
        RoutineUrgency.DUE_SOON -> 1
        RoutineUrgency.ON_TRACK -> 2
        RoutineUrgency.WAITING_DEPENDENCY -> 3
        RoutineUrgency.ON_DEMAND -> 4
        RoutineUrgency.PAUSED -> 5
    }

    fun switchProfile(profileId: Long) {
        selectedDashboardTagId.value = null
        viewModelScope.launch {
            repository.switchActiveProfile(profileId)
        }
    }

    fun createProfile(
        name: String,
        iconKey: String,
        colorArgb: Long,
        starterPack: FocusPack? = null,
    ) {
        selectedDashboardTagId.value = null
        viewModelScope.launch {
            repository.createProfile(name, iconKey, colorArgb, starterPack)
            bannerMessage.value = "Created profile ${name.trim().ifBlank { starterPack?.title ?: "New Profile" }}"
        }
    }

    fun updateProfile(profile: ProfileEntity) {
        viewModelScope.launch {
            repository.updateProfile(profile)
            bannerMessage.value = "Updated ${profile.name}"
        }
    }

    fun deleteProfile(profileId: Long) {
        viewModelScope.launch {
            repository.deleteProfile(profileId)
            selectedDashboardTagId.value = null
            bannerMessage.value = "Profile removed"
        }
    }

    fun enableProfileSharing(profileId: Long, regenerateCode: Boolean = false) {
        val coordinator = syncCoordinator ?: return
        viewModelScope.launch {
            val result = coordinator.enableProfileSharing(profileId, regenerateCode)
            result.onSuccess { shared ->
                bannerMessage.value = shared.inviteCode?.let {
                    "Invite code $it · works once, expires in 24 hours"
                } ?: "Sharing enabled"
            }.onFailure { err ->
                bannerMessage.value = err.localizedMessage ?: "Unable to share profile"
            }
        }
    }

    fun joinSharedProfile(inviteCode: String) {
        val coordinator = syncCoordinator ?: return
        selectedDashboardTagId.value = null
        viewModelScope.launch {
            val result = coordinator.joinSharedProfileByCode(inviteCode)
            result.onSuccess { profileName ->
                bannerMessage.value = "Joined shared profile $profileName"
            }.onFailure { err ->
                bannerMessage.value = err.localizedMessage ?: "Unable to join shared profile"
            }
        }
    }

    fun leaveSharedProfile(profileId: Long) {
        val coordinator = syncCoordinator ?: return
        selectedDashboardTagId.value = null
        viewModelScope.launch {
            val result = coordinator.leaveSharedProfile(profileId)
            result.onSuccess { name ->
                bannerMessage.value = "Left shared profile $name"
            }.onFailure { err ->
                bannerMessage.value = err.localizedMessage ?: "Unable to leave shared profile"
            }
        }
    }

    fun ensureProfileForRoutine(routineId: Long) {
        viewModelScope.launch {
            repository.ensureActiveProfileForRoutine(routineId)
        }
    }

    fun logRoutine(
        routineId: Long,
        note: String = "",
        loggedAtMillis: Long = System.currentTimeMillis(),
    ) {
        viewModelScope.launch {
            val routine = repository.getRoutineById(routineId)
            val triggered = repository.logRoutine(routineId, note, loggedAtMillis)
            val name = routine?.name ?: "Routine"
            bannerMessage.value = if (triggered.isNotEmpty()) {
                "Logged $name • Started ${triggered.joinToString(", ")}"
            } else {
                "Logged $name"
            }
        }
    }

    fun snoozeRoutine(routineId: Long, snoozeMinutes: Int? = null) {
        viewModelScope.launch {
            val mins = snoozeMinutes ?: uiState.value.settings.defaultSnoozeMinutes
            repository.snoozeRoutine(routineId, mins)
            bannerMessage.value = "Snoozed for ${mins}m"
        }
    }

    fun saveRoutine(
        existingId: Long?,
        name: String,
        notes: String,
        iconKey: String,
        colorArgb: Long,
        ruleType: ScheduleRuleType,
        intervalMinutes: Int,
        loopWindowStartMinutes: Int,
        loopWindowEndMinutes: Int,
        dependsOnRoutineId: Long?,
        dependencyDelayMinutes: Int,
        reminderEnabled: Boolean,
        alertQuality: AlertQuality,
        reminderOffsetMinutes: Int,
        customReminderText: String,
        tagIds: List<Long>,
        startTimerImmediately: Boolean,
        setTimesJson: String?,
    ) {
        viewModelScope.launch {
            val existing = existingId?.let { repository.getRoutineById(it) }
            val activeProfileId = uiState.value.activeProfile?.id ?: 0L
            val entity = (existing ?: RoutineEntity(
                profileId = activeProfileId,
                name = name.trim(),
                colorArgb = colorArgb,
            )).copy(
                name = name.trim(),
                notes = notes.trim(),
                iconKey = iconKey,
                colorArgb = colorArgb,
                ruleType = ruleType,
                intervalMinutes = intervalMinutes.coerceAtLeast(1),
                loopWindowStartMinutes = loopWindowStartMinutes,
                loopWindowEndMinutes = loopWindowEndMinutes,
                dependsOnRoutineId = if (ruleType == ScheduleRuleType.AFTER_DEPENDENCY) dependsOnRoutineId else null,
                dependencyDelayMinutes = dependencyDelayMinutes.coerceAtLeast(0),
                reminderEnabled = reminderEnabled,
                alertQuality = alertQuality,
                reminderOffsetMinutes = reminderOffsetMinutes.coerceAtLeast(0),
                customReminderText = customReminderText.trim(),
                setTimesJson = if (ruleType == ScheduleRuleType.SET_TIMES) setTimesJson else existing?.setTimesJson,
            )
            repository.saveRoutine(entity, tagIds, startTimerImmediately)
            bannerMessage.value = if (existingId == null) "Created ${entity.name}" else "Updated ${entity.name}"
        }
    }

    fun applySuggestion(routineId: Long, suggestion: TimeSuggestion) {
        viewModelScope.launch {
            repository.applySuggestion(routineId, suggestion)
            bannerMessage.value = "Changed to ${suggestionTarget(suggestion, uiState.value.settings.use24HourFormat)}"
        }
    }

    fun showSuggestionsAgain(keys: List<String>) {
        viewModelScope.launch { settingsDataStore.showSuggestionsAgain(keys) }
    }

    fun dismissSuggestion(key: String) {
        viewModelScope.launch {
            settingsDataStore.dismissSuggestion(key, System.currentTimeMillis() + ScheduleSuggestions.DISMISS_DAYS * 86_400_000L)
        }
    }

    fun resetSetTimesTally(routineId: Long) {
        viewModelScope.launch {
            repository.resetSetTimesTally(routineId)
            bannerMessage.value = "Missed tally reset"
        }
    }

    fun toggleRoutineActive(routineId: Long, active: Boolean) {
        viewModelScope.launch {
            repository.toggleRoutineActive(routineId, active)
        }
    }

    fun deleteRoutine(routineId: Long) {
        viewModelScope.launch {
            repository.deleteRoutine(routineId)
            bannerMessage.value = "Routine deleted"
        }
    }

    fun saveTag(
        tagId: Long? = null,
        name: String,
        colorArgb: Long,
        iconKey: String,
    ) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val activeProfileId = uiState.value.activeProfile?.id ?: 0L
            repository.saveTag(
                TagEntity(
                    id = tagId ?: 0L,
                    profileId = activeProfileId,
                    name = name.trim(),
                    colorArgb = colorArgb,
                    iconKey = iconKey,
                ),
            )
        }
    }

    fun deleteTag(tagId: Long) {
        viewModelScope.launch {
            if (selectedDashboardTagId.value == tagId) {
                selectedDashboardTagId.value = null
            }
            repository.deleteTag(tagId)
        }
    }

    fun selectDashboardTag(tagId: Long?) {
        selectedDashboardTagId.value = if (selectedDashboardTagId.value == tagId) null else tagId
    }

    fun setSelectedDayOffset(offset: Int) {
        selectedDayOffset.value = offset.coerceAtMost(0)
    }

    fun updateLogNote(logId: Long, note: String) {
        viewModelScope.launch {
            repository.updateLogNote(logId, note)
        }
    }

    fun updateLogEntry(logId: Long, newLoggedAtMillis: Long, newNote: String) {
        viewModelScope.launch {
            val adjusted = repository.updateLogEntry(logId, newLoggedAtMillis, newNote)
            bannerMessage.value = if (adjusted.isNotEmpty()) {
                "Updated time • Adjusted ${adjusted.joinToString(", ")}"
            } else {
                "Updated log entry"
            }
        }
    }

    fun deleteLog(logId: Long) {
        viewModelScope.launch {
            repository.deleteLog(logId)
            bannerMessage.value = "Log entry removed"
        }
    }

    fun dismissBanner() {
        bannerMessage.value = null
    }

    fun setThemePreference(preference: ThemePreference) {
        viewModelScope.launch { settingsDataStore.setThemePreference(preference) }
    }

    fun setUseDynamicColor(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setUseDynamicColor(enabled) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setNotificationsEnabled(enabled)
            repository.rescheduleAllReminders()
        }
    }

    fun setDefaultLeadMinutes(minutes: Int) {
        viewModelScope.launch {
            settingsDataStore.setDefaultLeadMinutes(minutes)
            repository.rescheduleAllReminders()
        }
    }

    fun setDefaultSnoozeMinutes(minutes: Int) {
        viewModelScope.launch { settingsDataStore.setDefaultSnoozeMinutes(minutes) }
    }

    fun setQuietHoursEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setQuietHoursEnabled(enabled)
            repository.rescheduleAllReminders()
        }
    }

    fun setQuietStartMinutes(minutes: Int) {
        viewModelScope.launch {
            settingsDataStore.setQuietStartMinutes(minutes)
            repository.rescheduleAllReminders()
        }
    }

    fun setQuietEndMinutes(minutes: Int) {
        viewModelScope.launch {
            settingsDataStore.setQuietEndMinutes(minutes)
            repository.rescheduleAllReminders()
        }
    }

    fun setUse24HourFormat(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setUse24HourFormat(enabled) }
    }

    fun setAnimationStyle(style: com.example.ui.theme.AnimationStyle) {
        viewModelScope.launch { settingsDataStore.setAnimationStyle(style) }
    }

    fun setShowSecondsInTimers(enabled: Boolean) {
        viewModelScope.launch { settingsDataStore.setShowSecondsInTimers(enabled) }
    }

    fun completeOnboarding(packs: Set<FocusPack>) {
        viewModelScope.launch {
            repository.completeOnboardingWithPacks(packs)
            if (packs.size > 1) {
                bannerMessage.value = "Created ${packs.size} profiles"
            } else if (packs.size == 1) {
                bannerMessage.value = "Created ${packs.first().title} profile"
            }
        }
    }

    fun reopenOnboarding() {
        viewModelScope.launch {
            repository.resetOnboardingFlag()
        }
    }

    fun addFocusPackAsProfile(pack: FocusPack) {
        selectedDashboardTagId.value = null
        viewModelScope.launch {
            repository.addFocusPackAsProfile(pack)
            bannerMessage.value = "Created ${pack.title} profile"
        }
    }

    fun onNotificationPermissionGranted() {
        viewModelScope.launch {
            settingsDataStore.setNotificationsEnabled(true)
            repository.rescheduleAllReminders()
        }
    }

    fun selectSyncProvider(provider: SyncProvider) {
        viewModelScope.launch {
            settingsDataStore.setSyncProvider(provider)
            when (provider) {
                SyncProvider.LOCAL -> bannerMessage.value = "Switched to Local-only mode"
                SyncProvider.GOOGLE_CLOUD -> {
                    if (uiState.value.isGoogleSignedIn) {
                        syncNow()
                    } else {
                        bannerMessage.value = "Sign in with Google to start Google Cloud sync"
                    }
                }
                SyncProvider.WEBDAV, SyncProvider.CALDAV -> {
                    if (uiState.value.settings.davServerUrl.isNotBlank() ||
                        uiState.value.settings.calDavCollectionUrl.isNotBlank()
                    ) {
                        syncNow()
                    }
                }
                SyncProvider.FOLDER -> {
                    if (uiState.value.settings.syncFolderUri.isNotBlank()) {
                        syncNow()
                    } else {
                        bannerMessage.value = "Choose a folder to start folder sync"
                    }
                }
            }
        }
    }

    /**
     * Called with the folder picked for folder sync. Keeps access to it across restarts,
     * releases access to the previously picked folder, and starts syncing.
     */
    fun onSyncFolderPicked(contentResolver: ContentResolver, uri: Uri) {
        viewModelScope.launch {
            val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            val granted = runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
            if (granted.isFailure) {
                bannerMessage.value = "Cadence couldn't keep access to that folder. Try another one."
                return@launch
            }
            val previous = uiState.value.settings.syncFolderUri
            if (previous.isNotBlank() && previous != uri.toString()) {
                runCatching { contentResolver.releasePersistableUriPermission(Uri.parse(previous), flags) }
            }
            val name = com.example.data.sync.DocumentTreeSyncFolder.displayName(contentResolver, uri)
                ?: uri.lastPathSegment.orEmpty()
            settingsDataStore.setSyncFolder(uri.toString(), name)
            settingsDataStore.setSyncProvider(SyncProvider.FOLDER)
            syncNow()
        }
    }

    /** Folder sync has no change notifications, so the app checks the folder when it returns. */
    fun syncFolderOnForeground() {
        val coordinator = syncCoordinator ?: return
        viewModelScope.launch {
            val settings = settingsDataStore.settingsFlow.first()
            if (settings.syncProvider == SyncProvider.FOLDER &&
                settings.autoSyncEnabled &&
                settings.syncFolderUri.isNotBlank()
            ) {
                coordinator.syncNow(isBackground = true)
            }
        }
    }

    fun setAutoSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setAutoSyncEnabled(enabled)
        }
    }

    fun testDavConnection(provider: SyncProvider, config: DavConnectionConfig) {
        val coordinator = syncCoordinator ?: return
        viewModelScope.launch {
            davTestState.value = DavTestState.Testing
            val effectivePassword = if (config.password.isEmpty()) {
                settingsDataStore.getDecryptedDavPassword()
            } else {
                config.password
            }
            val result = coordinator.testDavConnection(provider, config.copy(password = effectivePassword))
            davTestState.value = result.fold(
                onSuccess = { DavTestState.Success(it) },
                onFailure = { DavTestState.Failure(it.localizedMessage ?: "Connection failed") },
            )
        }
    }

    fun clearDavTestState() {
        davTestState.value = DavTestState.Idle
    }

    fun saveDavConfigAndEnable(provider: SyncProvider, config: DavConnectionConfig) {
        viewModelScope.launch {
            settingsDataStore.saveDavConfig(
                serverUrl = config.serverUrl,
                username = config.username,
                password = config.password.takeIf { it.isNotEmpty() },
                remotePath = config.webDavRemotePath,
                calDavCollectionUrl = config.calDavCollectionUrl,
                allowInsecureHttp = config.allowInsecureHttp,
            )
            settingsDataStore.setSyncProvider(provider)
            davTestState.value = DavTestState.Idle
            syncNow()
        }
    }

    fun syncNow() {
        val coordinator = syncCoordinator ?: return
        viewModelScope.launch {
            val result = coordinator.syncNow(isBackground = false)
            result.onSuccess { msg ->
                bannerMessage.value = msg
            }.onFailure { err ->
                bannerMessage.value = "Sync failed: ${err.localizedMessage ?: "Check settings"}"
            }
        }
    }

    fun onGoogleSignedIn() {
        viewModelScope.launch {
            settingsDataStore.setSyncProvider(SyncProvider.GOOGLE_CLOUD)
            syncCoordinator?.startRealtimeSharedSyncObserver()
            syncNow()
        }
    }

    fun onGoogleAuthError(message: String) {
        bannerMessage.value = message
    }

    fun signOutGoogle(credentialManager: CredentialManager) {
        viewModelScope.launch {
            GoogleAuthHelper.signOutSuspend(credentialManager)
            if (uiState.value.settings.syncProvider == SyncProvider.GOOGLE_CLOUD) {
                settingsDataStore.setSyncProvider(SyncProvider.LOCAL)
            }
            bannerMessage.value = "Signed out of Google Cloud (local data kept)"
        }
    }

    fun exportBackupToUri(
        contentResolver: ContentResolver,
        uri: Uri,
        fileName: String,
    ) {
        val coordinator = syncCoordinator ?: return
        viewModelScope.launch {
            val result = coordinator.exportBackupToUri(contentResolver, uri, fileName)
            result.onSuccess { preview ->
                bannerMessage.value =
                    "Backed up ${preview.routineCount} routines & ${preview.logCount} logs"
            }.onFailure { err ->
                bannerMessage.value = "Export failed: ${err.localizedMessage ?: "Unable to write file"}"
            }
        }
    }

    fun loadBackupPreviewFromUri(
        contentResolver: ContentResolver,
        uri: Uri,
        displayName: String,
    ) {
        val coordinator = syncCoordinator ?: return
        viewModelScope.launch {
            val result = coordinator.readBackupPreviewFromUri(contentResolver, uri, displayName)
            result.onSuccess { preview ->
                backupPreview.value = preview
            }.onFailure { err ->
                bannerMessage.value = "Invalid backup file: ${err.localizedMessage ?: "Unable to read JSON"}"
            }
        }
    }

    fun dismissBackupPreview() {
        backupPreview.value = null
    }

    fun confirmRestoreBackup(mode: RestoreMode) {
        val coordinator = syncCoordinator ?: return
        val preview = backupPreview.value ?: return
        viewModelScope.launch {
            backupPreview.value = null
            val result = coordinator.restoreFromBackup(preview.snapshot, mode)
            result.onSuccess { stats ->
                bannerMessage.value = when (mode) {
                    RestoreMode.MERGE_LATEST_WINS ->
                        "Merged backup (+${stats.insertedCount} new, ${stats.updatedCount} updated)"
                    RestoreMode.REPLACE_ALL ->
                        "Restored ${preview.routineCount} routines & ${preview.logCount} logs"
                }
            }.onFailure { err ->
                bannerMessage.value = "Restore failed: ${err.localizedMessage ?: "Error applying backup"}"
            }
        }
    }

    class Factory(
        private val repository: CadenceRepository,
        private val settingsDataStore: SettingsDataStore,
        private val syncCoordinator: SyncCoordinator? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CadenceViewModel(repository, settingsDataStore, syncCoordinator) as T
        }
    }
}
