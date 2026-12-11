import { computeReminderTriggerMillis } from '../engine/scheduleEngine';
import { AlertQuality, Routine, UserSettings } from '../models/types';

export type NotificationPermissionState = 'granted' | 'denied' | 'default' | 'unsupported';

const FIRED_NOTIFICATIONS_KEY = 'cadence.web.fired_reminders.v1';

export function getNotificationPermissionState(): NotificationPermissionState {
  if (typeof window === 'undefined' || !('Notification' in window)) {
    return 'unsupported';
  }
  return Notification.permission;
}

export async function requestBrowserNotificationPermission(): Promise<NotificationPermissionState> {
  if (typeof window === 'undefined' || !('Notification' in window)) {
    return 'unsupported';
  }
  try {
    const result = await Notification.requestPermission();
    return result;
  } catch {
    return Notification.permission;
  }
}

export function playAlertSound(quality: AlertQuality): void {
  if (quality === 'SILENT_NOTIFICATION') return;
  if (typeof window === 'undefined') return;
  const AudioCtx =
    window.AudioContext ||
    (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
  if (!AudioCtx) return;

  try {
    const ctx = new AudioCtx();
    const now = ctx.currentTime;
    const playTone = (freq: number, startOffset: number, duration: number, peakGain: number) => {
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = quality === 'ALARM' ? 'triangle' : 'sine';
      osc.frequency.setValueAtTime(freq, now + startOffset);
      gain.gain.setValueAtTime(0.0001, now + startOffset);
      gain.gain.exponentialRampToValueAtTime(peakGain, now + startOffset + 0.02);
      gain.gain.exponentialRampToValueAtTime(0.0001, now + startOffset + duration);
      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start(now + startOffset);
      osc.stop(now + startOffset + duration + 0.02);
    };

    if (quality === 'ALARM') {
      playTone(659.25, 0.0, 0.22, 0.16);
      playTone(880.0, 0.25, 0.25, 0.18);
      playTone(659.25, 0.55, 0.22, 0.16);
      playTone(880.0, 0.8, 0.35, 0.18);
    } else {
      playTone(587.33, 0.0, 0.18, 0.11);
      playTone(880.0, 0.16, 0.32, 0.1);
    }
    window.setTimeout(() => {
      void ctx.close().catch(() => {});
    }, 1500);
  } catch {
    // Ignore autoplay blocks when user hasn't interacted yet
  }
}

function loadFiredMap(): Record<string, number> {
  try {
    const raw = localStorage.getItem(FIRED_NOTIFICATIONS_KEY);
    if (!raw) return {};
    return JSON.parse(raw) as Record<string, number>;
  } catch {
    return {};
  }
}

function saveFiredMap(map: Record<string, number>): void {
  try {
    const cutoff = Date.now() - 48 * 3600_000;
    const pruned: Record<string, number> = {};
    for (const [k, v] of Object.entries(map)) {
      if (typeof v === 'number' && v >= cutoff) {
        pruned[k] = v;
      }
    }
    localStorage.setItem(FIRED_NOTIFICATIONS_KEY, JSON.stringify(pruned));
  } catch {
    // Ignore storage quota errors
  }
}

export function checkAndDispatchDueReminders(
  routines: Routine[],
  settings: UserSettings,
  nowMillis: number,
  onRoutineClick?: (routineId: number) => void,
  onInAppReminder?: (title: string, body: string, routineId: number) => void,
): void {
  if (!settings.notificationsEnabled) return;
  const firedMap = loadFiredMap();
  let mutated = false;

  for (const routine of routines) {
    if (!routine.isActive || !routine.reminderEnabled) continue;
    const effectiveDue = routine.snoozedUntilMillis ?? routine.nextDueAtMillis;
    if (effectiveDue == null) continue;

    const triggerMillis = computeReminderTriggerMillis(
      effectiveDue,
      routine.reminderOffsetMinutes,
      settings.defaultLeadMinutes,
      settings.quietHoursEnabled,
      settings.quietStartMinutes,
      settings.quietEndMinutes,
    );

    if (nowMillis < triggerMillis) continue;
    // Do not fire stale alerts more than 12 hours old on first load
    if (nowMillis - triggerMillis > 12 * 3600_000) continue;

    const dedupeKey = `${routine.syncUuid}:${effectiveDue}`;
    if (firedMap[dedupeKey]) continue;

    firedMap[dedupeKey] = nowMillis;
    mutated = true;

    const title =
      routine.alertQuality === 'ALARM' ? `Due Now: ${routine.name}` : routine.name;
    const body =
      routine.customReminderText.trim().length > 0
        ? routine.customReminderText.trim()
        : `${routine.name} is due — tap to log completion or snooze.`;

    playAlertSound(routine.alertQuality);
    onInAppReminder?.(title, body, routine.id);

    if (typeof window !== 'undefined' && 'Notification' in window && Notification.permission === 'granted') {
      try {
        const notif = new Notification(title, {
          body,
          tag: `cadence-${routine.syncUuid}`,
          silent: routine.alertQuality === 'SILENT_NOTIFICATION',
        });
        notif.onclick = () => {
          window.focus();
          onRoutineClick?.(routine.id);
          notif.close();
        };
      } catch {
        // Fallback already surfaced via onInAppReminder
      }
    }
  }

  if (mutated) {
    saveFiredMap(firedMap);
  }
}

export function sendTestAlertNotification(quality: AlertQuality): string {
  playAlertSound(quality);
  if (typeof window !== 'undefined' && 'Notification' in window && Notification.permission === 'granted') {
    try {
      new Notification('Cadence Alert Check', {
        body:
          quality === 'ALARM'
            ? 'Loud alarm tone & reminder preview'
            : quality === 'SILENT_NOTIFICATION'
              ? 'Silent notification banner preview'
              : 'Standard gentle chime reminder preview',
        silent: quality === 'SILENT_NOTIFICATION',
      });
      return 'Sent test browser notification';
    } catch {
      return 'Played alert chime in browser';
    }
  }
  return quality === 'SILENT_NOTIFICATION'
    ? 'Silent alert preview triggered'
    : 'Played alert chime in browser';
}
