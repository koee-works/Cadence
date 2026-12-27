# Reminders and alarms

How each reminder option behaves, on Android, iPhone and the web. The timing rule is shared:
`computeReminderTriggerMillis` in `scheduleEngine.ts`, `RoutineScheduleEngine.kt` and
`RoutineScheduleEngine.swift`, with matching tests (`cadence.test.ts`, `ReminderTimingTest.kt`).

## When a reminder fires

- **Lead time** is the routine's own setting, used as-is. "At due" (0) rings at the due time.
  Settings → *Lead Time for New Routines* only pre-fills the editor for new routines. (It used
  to override "At due" at runtime, so those routines rang early.)
- **Snooze** rings when the snooze ends. The lead time doesn't apply.
- **Quiet hours** hold Silent and Standard reminders until the quiet window ends. **Alarms ring
  anyway**, as do snoozes (you just asked for them).
- **Stale reminders are skipped.** If a routine was logged or snoozed elsewhere and synced, a
  reminder that no longer matches is replaced, not shown (Android checks when it fires; iPhone and
  the web reschedule from the current state).

## Alert levels

| | Android | iPhone | Web |
| --- | --- | --- | --- |
| **Silent** | Quiet notification (low-importance channel), no sound or vibration | Passive: list only, no sound; no banner while Cadence is open | Silent system notification |
| **Standard** | Notification with sound and vibration | Notification with sound | System notification and a chime |
| **Alarm** | Insistent alarm-sound notification, full-screen alarm screen over the lock screen with looping sound and vibration until Log, Snooze or Dismiss | Time-sensitive notification with sound* | Stays on screen until handled; the tone repeats every 4 s for up to a minute, until you tap or type |

All levels fire on time on Android when exact alarms are allowed (Settings → Alarms & reminders).
Without that permission Android may delay them.

\*iPhone: *time-sensitive* breaks through Focus only once the **Time Sensitive Notifications**
capability is added when setting up signing; until then it behaves like Standard. Critical alerts
(sound through silent mode) need Apple's approval and aren't used.

## Notification buttons

- **Log Now** and **Snooze _N_m** on every routine notification (Android, iPhone, and the web when
  a service worker is running). *N* is Settings → Default Snooze, and the label follows it.
- **Dismiss** on Android alarms.
- Web: taps are handled by `public/notification-sw.js` (imported into the generated service
  worker). With Cadence open it's told what was tapped; otherwise it opens Cadence with
  `?notification=log|snooze|open&routine=ID`.

## Text

Title: the routine's name ("Alarm: …" for alarms). Body: the custom alert message, else the
routine's notes, else "Time for Feeding", or "Feeding is due in 10 min" when the lead time is set.

## Rescheduling

Android sets every reminder again after a reboot, an exact-alarm permission change, a clock or
time-zone change, and an app update (`BootRescheduleReceiver`). Changing any reminder setting
reschedules all routines on every platform.
