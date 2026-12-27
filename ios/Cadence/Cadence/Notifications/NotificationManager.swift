import Foundation
import UserNotifications

@MainActor
final class NotificationManager: NSObject, UNUserNotificationCenterDelegate {
    static let shared = NotificationManager()

    var onLogFromNotification: ((String) -> Void)?
    var onSnoozeFromNotification: ((String) -> Void)?

    private enum Constants {
        static let categoryId = "CADENCE_ROUTINE_REMINDER"
        static let logActionId = "CADENCE_ACTION_LOG_DONE"
        static let snoozeActionId = "CADENCE_ACTION_SNOOZE"
        /// Slots queued after the current one for At Set Times routines.
        static let extraSetTimesSlots = 3
        /// Under iOS's limit of 64 pending local notifications.
        static let maxPending = 60
    }

    /// The snooze length the notification button currently names.
    private var configuredSnoozeMinutes = 15

    override init() {
        super.init()
    }

    func configure(snoozeMinutes: Int = 15) {
        let center = UNUserNotificationCenter.current()
        center.delegate = self
        configuredSnoozeMinutes = snoozeMinutes

        let logAction = UNNotificationAction(
            identifier: Constants.logActionId,
            title: "Log Now",
            options: [.authenticationRequired]
        )
        let snoozeAction = UNNotificationAction(
            identifier: Constants.snoozeActionId,
            title: "Snooze \(snoozeMinutes)m",
            options: []
        )
        let category = UNNotificationCategory(
            identifier: Constants.categoryId,
            actions: [logAction, snoozeAction],
            intentIdentifiers: [],
            options: [.customDismissAction]
        )
        center.setNotificationCategories([category])
    }

    func requestPermissionIfNeeded() async -> Bool {
        let center = UNUserNotificationCenter.current()
        let settings = await center.notificationSettings()
        switch settings.authorizationStatus {
        case .authorized, .provisional, .ephemeral:
            return true
        case .notDetermined:
            return (try? await center.requestAuthorization(options: [.alert, .sound, .badge])) ?? false
        case .denied:
            return false
        @unknown default:
            return false
        }
    }

    func rescheduleAll(routines: [RoutineModel], settings: SettingsStore) {
        let center = UNUserNotificationCenter.current()
        center.removeAllPendingNotificationRequests()
        // Keep the Snooze button's label in step with the setting.
        if settings.defaultSnoozeMinutes != configuredSnoozeMinutes { configure(snoozeMinutes: settings.defaultSnoozeMinutes) }
        guard settings.notificationsEnabled else { return }

        let now = TimeFormatters.nowMillis
        // iOS keeps at most 64 pending notifications; count each one queued, soonest first, so
        // At Set Times' extra slots can't push the total over.
        var budget = Constants.maxPending
        let active = routines
            .filter { $0.isActive && $0.reminderEnabled && $0.effectiveDueMillis != nil }
            .sorted { ($0.effectiveDueMillis ?? 0) < ($1.effectiveDueMillis ?? 0) }

        for routine in active where budget > 0 {
            guard let due = routine.effectiveDueMillis else { continue }
            if scheduleReminder(for: routine, dueAtMillis: due, identifier: "cadence_routine_\(routine.syncUuid)", settings: settings, now: now) {
                budget -= 1
            }
        }
        // Then, with what's left: At Set Times' next few slots, since the app may not run between them.
        for routine in active where budget > 0 {
            guard routine.ruleType == .setTimes, routine.snoozedUntilMillis == nil,
                  let schedule = routine.setTimesSchedule, var slot = routine.effectiveDueMillis else { continue }
            for n in 1...Constants.extraSetTimesSlots where budget > 0 {
                guard let next = SetTimesEngine.nextSlot(schedule, after: slot) else { break }
                if scheduleReminder(for: routine, dueAtMillis: next, identifier: "cadence_routine_\(routine.syncUuid)_\(n)", settings: settings, now: now) {
                    budget -= 1
                }
                slot = next
            }
        }
    }

    /// Queues one reminder. Returns false when there's nothing to queue (already past).
    @discardableResult
    private func scheduleReminder(
        for routine: RoutineModel,
        dueAtMillis due: Int64,
        identifier: String,
        settings: SettingsStore,
        now: Int64
    ) -> Bool {
        let center = UNUserNotificationCenter.current()
        do {
            // Only the current due time can be a snooze; queued At Set Times slots never are.
            let snoozed = routine.snoozedUntilMillis != nil && due == routine.effectiveDueMillis
            var triggerMillis = RoutineScheduleEngine.computeReminderTriggerMillis(
                dueAtMillis: due,
                offsetMinutes: routine.reminderOffsetMinutes,
                snoozed: snoozed,
                alertQuality: routine.alertQuality,
                quietHoursEnabled: settings.quietHoursEnabled,
                quietStartMinutes: settings.quietStartMinutes,
                quietEndMinutes: settings.quietEndMinutes
            )
            if triggerMillis <= now {
                if due > now {
                    triggerMillis = now + 5_000
                } else {
                    return false
                }
            }

            let content = UNMutableNotificationContent()
            content.title = routine.alertQuality == .alarm ? "Alarm: \(routine.name)" : routine.name
            // Same wording as Android and the web.
            content.body = RoutineScheduleEngine.reminderBody(
                name: routine.name,
                customText: routine.customReminderText,
                notes: routine.notes,
                leadMinutes: snoozed ? 0 : routine.reminderOffsetMinutes
            )
            content.categoryIdentifier = Constants.categoryId
            content.userInfo = ["routineSyncUuid": routine.syncUuid, "alertQuality": routine.alertQuality.rawValue]

            switch routine.alertQuality {
            case .silentNotification:
                content.sound = nil
                content.interruptionLevel = .passive
            case .standardNotification:
                content.sound = .default
                content.interruptionLevel = .active
            case .alarm:
                // Critical sounds need Apple's critical-alerts entitlement, which the app doesn't
                // have; time-sensitive breaks through Focus once the Time Sensitive Notifications
                // capability is added at signing (docs/insights.md → Reminders).
                content.sound = .default
                content.interruptionLevel = .timeSensitive
            }

            let fireDate = Date(timeIntervalSince1970: Double(triggerMillis) / 1000.0)
            let comps = Calendar.current.dateComponents([.year, .month, .day, .hour, .minute, .second], from: fireDate)
            let trigger = UNCalendarNotificationTrigger(dateMatching: comps, repeats: false)
            let request = UNNotificationRequest(
                identifier: identifier,
                content: content,
                trigger: trigger
            )
            center.add(request)
            return true
        }
    }

    func cancelReminder(routineSyncUuid: String) {
        UNUserNotificationCenter.current().removePendingNotificationRequests(
            withIdentifiers: ["cadence_routine_\(routineSyncUuid)"] +
                (1...Constants.extraSetTimesSlots).map { "cadence_routine_\(routineSyncUuid)_\($0)" }
        )
    }

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification
    ) async -> UNNotificationPresentationOptions {
        // While Cadence is open: Silent stays in the list only; the others show and sound.
        let quality = notification.request.content.userInfo["alertQuality"] as? String
        return quality == AlertQuality.silentNotification.rawValue ? [.list] : [.banner, .list, .sound]
    }

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse
    ) async {
        let uuid = response.notification.request.content.userInfo["routineSyncUuid"] as? String
        guard let uuid, !uuid.isEmpty else { return }
        let actionId = response.actionIdentifier
        await MainActor.run {
            if actionId == Constants.logActionId {
                self.onLogFromNotification?(uuid)
            } else if actionId == Constants.snoozeActionId {
                self.onSnoozeFromNotification?(uuid)
            }
        }
    }
}
