import { TimingStatus, timingStatus } from '../engine/scheduleSuggestions';
import { Routine } from '../models/types';
import { CadenceUiState } from '../store/useCadenceStore';

/**
 * A routine's Suggested Timing status, from the app state. Shared by the routine detail
 * section and the hint on the Today card so the two always agree.
 * Suggestions show to the profile's owner only (docs/insights.md).
 */
export function suggestedTimingFor(uiState: CadenceUiState, routine: Routine, nowMillis: number): TimingStatus {
  const profile = uiState.activeProfile;
  const shared = (profile?.memberUids.length ?? 0) > 1;
  const isOwner = !shared || (profile?.ownerUid != null && profile.ownerUid === uiState.currentUserUid);
  const logsOf = (id: number | null) =>
    id == null ? [] : uiState.allLogs.filter((l) => l.routineId === id).map((l) => l.loggedAtMillis);
  return timingStatus(
    {
      routine,
      logMillis: logsOf(routine.id),
      parentLogMillis: logsOf(routine.dependsOnRoutineId),
      nowMillis,
      dismissed: uiState.settings.dismissedSuggestions ?? {},
      scheduleEditedAtMillis: uiState.settings.scheduleEditedAt?.[routine.syncUuid] ?? null,
    },
    { isOwner, isActive: routine.isActive },
  );
}

/** Black or white, whichever reads better on the given colour (WCAG relative luminance). */
export function readableOn(hex: string): '#000000' | '#ffffff' {
  const n = parseInt(hex.replace('#', '').slice(0, 6), 16);
  const lin = (c: number) => {
    const v = c / 255;
    return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4;
  };
  const l = 0.2126 * lin((n >> 16) & 255) + 0.7152 * lin((n >> 8) & 255) + 0.0722 * lin(n & 255);
  // Contrast with white is 1.05 / (l + 0.05); with black, (l + 0.05) / 0.05.
  return 1.05 / (l + 0.05) >= (l + 0.05) / 0.05 ? '#ffffff' : '#000000';
}
