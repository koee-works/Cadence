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

/**
 * A system notification. Goes through the service worker when there is one: Chrome on Android
 * (and installed web apps) refuse `new Notification()`, and only service-worker notifications
 * can carry Log Now / Snooze buttons. Falls back to `new Notification()` on desktop browsers
 * without a worker. Alarms stay on screen until handled.
 */
async function showSystemNotification(n: {
  title: string;
  body: string;
  tag: string;
  quality: AlertQuality;
  routineId: number | null;
  snoozeMinutes: number;
  onClick?: () => void;
}): Promise<boolean> {
  if (typeof window === 'undefined' || !('Notification' in window) || Notification.permission !== 'granted') return false;
  const options: NotificationOptions & { renotify?: boolean; actions?: { action: string; title: string }[] } = {
    body: n.body,
    tag: n.tag,
    silent: n.quality === 'SILENT_NOTIFICATION',
    requireInteraction: n.quality === 'ALARM',
    renotify: n.quality !== 'SILENT_NOTIFICATION',
    icon: new URL('icon-192.png', document.baseURI).href,
    data: { routineId: n.routineId },
  };
  try {
    const reg = 'serviceWorker' in navigator ? await navigator.serviceWorker.getRegistration() : undefined;
    if (reg) {
      if (n.routineId != null) {
        options.actions = [
          { action: 'log', title: 'Log Now' },
          { action: 'snooze', title: `Snooze ${n.snoozeMinutes}m` },
        ];
      }
      await reg.showNotification(n.title, options);
      return true;
    }
    const notif = new Notification(n.title, options);
    notif.onclick = () => {
      window.focus();
      n.onClick?.();
      notif.close();
    };
    return true;
  } catch {
    return false;
  }
}

let alarmTimer: number | null = null;
let alarmStopAt = 0;

/** Stops a repeating alarm tone. Called on any tap or key press, and when the alarm is handled. */
export function stopAlarmTone(): void {
  if (alarmTimer != null) window.clearInterval(alarmTimer);
  alarmTimer = null;
}

/** Alarm: repeat the tone every 4 seconds for up to a minute, until the person taps or types. */
function startAlarmTone(): void {
  if (typeof window === 'undefined') return;
  playAlertSound('ALARM');
  alarmStopAt = Date.now() + 60_000;
  if (alarmTimer != null) return;
  alarmTimer = window.setInterval(() => {
    if (Date.now() > alarmStopAt) stopAlarmTone();
    else playAlertSound('ALARM');
  }, 4_000);
  const stop = () => {
    stopAlarmTone();
    window.removeEventListener('pointerdown', stop);
    window.removeEventListener('keydown', stop);
  };
  window.addEventListener('pointerdown', stop);
  window.addEventListener('keydown', stop);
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

    const triggerMillis = computeReminderTriggerMillis({
      dueAtMillis: effectiveDue,
      offsetMinutes: routine.reminderOffsetMinutes,
      snoozed: routine.snoozedUntilMillis != null,
      alertQuality: routine.alertQuality,
      quietHoursEnabled: settings.quietHoursEnabled,
      quietStartMinutes: settings.quietStartMinutes,
      quietEndMinutes: settings.quietEndMinutes,
    });

    if (nowMillis < triggerMillis) continue;
    // Do not fire stale alerts more than 12 hours old on first load
    if (nowMillis - triggerMillis > 12 * 3600_000) continue;

    const dedupeKey = `${routine.syncUuid}:${effectiveDue}`;
    if (firedMap[dedupeKey]) continue;

    firedMap[dedupeKey] = nowMillis;
    mutated = true;

    const title = routine.alertQuality === 'ALARM' ? `Alarm: ${routine.name}` : routine.name;
    // Same wording as Android: custom text, then the routine's notes, then "Time for …".
    const lead = routine.snoozedUntilMillis != null ? 0 : routine.reminderOffsetMinutes;
    const body =
      routine.customReminderText.trim() ||
      routine.notes.trim() ||
      (lead > 0 ? `${routine.name} is due in ${lead} min` : `Time for ${routine.name}`);

    if (routine.alertQuality === 'ALARM') startAlarmTone();
    else playAlertSound(routine.alertQuality);
    onInAppReminder?.(title, body, routine.id);
    void showSystemNotification({
      title,
      body,
      tag: `cadence-${routine.syncUuid}`,
      quality: routine.alertQuality,
      routineId: routine.id,
      snoozeMinutes: settings.defaultSnoozeMinutes,
      onClick: () => onRoutineClick?.(routine.id),
    });
  }

  if (mutated) {
    saveFiredMap(firedMap);
  }
}

export function sendTestAlertNotification(quality: AlertQuality): string {
  if (quality === 'ALARM') startAlarmTone();
  else playAlertSound(quality);
  const granted = typeof window !== 'undefined' && 'Notification' in window && Notification.permission === 'granted';
  if (granted) {
    void showSystemNotification({
      title: 'Cadence Alert Check',
      body:
        quality === 'ALARM'
          ? 'Alarm: repeats its tone and stays on screen until you handle it.'
          : quality === 'SILENT_NOTIFICATION'
            ? 'Silent: a quiet notification, no sound.'
            : 'Standard: a notification with a chime.',
      tag: `cadence-test-${quality}`,
      quality,
      routineId: null,
      snoozeMinutes: 0,
    });
    return 'Sent a test notification';
  }
  return quality === 'SILENT_NOTIFICATION' ? 'Silent alert preview triggered' : 'Played alert chime in browser';
}
