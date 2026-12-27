package com.example.ui.util

import com.example.data.local.entity.RoutineEntity
import com.example.domain.engine.ScheduleSuggestions
import com.example.domain.engine.TimingStatus
import com.example.ui.viewmodel.CadenceUiState

/**
 * A routine's Suggested Timing status, from the app state. Shared by the routine detail
 * section and the hint on the Today card so the two always agree.
 * Suggestions show to the profile's owner only (docs/insights.md). Mirrors the web helper.
 */
fun suggestedTimingFor(uiState: CadenceUiState, routine: RoutineEntity, nowMillis: Long): TimingStatus {
    val profile = uiState.activeProfile
    val shared = (profile?.memberUidsList()?.size ?: 0) > 1
    val isOwner = !shared || (profile?.ownerUid != null && profile.ownerUid == uiState.currentUserUid)
    fun logsOf(id: Long?) = if (id == null) emptyList() else uiState.allLogs.filter { it.routineId == id }.map { it.loggedAtMillis }
    return ScheduleSuggestions.timingStatus(
        routine = routine,
        logMillis = logsOf(routine.id),
        nowMillis = nowMillis,
        isOwner = isOwner,
        parentLogMillis = logsOf(routine.dependsOnRoutineId),
        dismissed = uiState.settings.dismissedSuggestions,
        scheduleEditedAtMillis = uiState.settings.scheduleEditedAt[routine.syncUuid],
    )
}
