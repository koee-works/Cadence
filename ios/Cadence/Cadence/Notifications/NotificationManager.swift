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
    }

    override init() {
        super.init()
    }

    func configure() {
        let center = UNUserNotificationCenter.current()
        center.delegate = self

        let logAction = UNNotificationAction(
            identifier: Constants.logActionId,
            title: "Log Now",
            options: [.authenticationRequired]
        )
        let snoozeAction = UNNotificationAction(
            identifier: Constants.snoozeActionId,
            title: "Snooze",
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
        guard settings.notificationsEnabled else { return }

        let now = TimeFormatters.nowMillis
        let active = routines
            .filter { $0.isActive && $0.reminderEnabled && $0.effectiveDueMillis != nil }
            .prefix(56) // Stay well under iOS 64 pending local notification limit

        for routine in active {
            guard let due = routine.effectiveDueMillis else { continue }
            scheduleReminder(for: routine, dueAtMillis: due, identifier: "cadence_routine_\(routine.syncUuid)", settings: settings, now: now)
            // At Set Times: the app may not run between slots, so queue the next few as well.
            if routine.ruleType == .setTimes, routine.snoozedUntilMillis == nil, let schedule = routine.setTimesSchedule {
                var slot = due
                for n in 1...Constants.extraSetTimesSlots {
                    guard let next = SetTimesEngine.nextSlot(schedule, after: slot) else { break }
                    scheduleReminder(for: routine, dueAtMillis: next, identifier: "cadence_routine_\(routine.syncUuid)_\(n)", settings: settings, now: now)
                    slot = next
                }
            }
        }
    }

    private func scheduleReminder(
        for routine: RoutineModel,
        dueAtMillis due: Int64,
        identifier: String,
        settings: SettingsStore,
        now: Int64
    ) {
        let center = UNUserNotificationCenter.current()
        do {
            var triggerMillis = RoutineScheduleEngine.computeReminderTriggerMillis(
                dueAtMillis: due,
                routineOffsetMinutes: routine.reminderOffsetMinutes,
                globalDefaultLeadMinutes: settings.defaultLeadMinutes,
                quietHoursEnabled: settings.quietHoursEnabled,
                quietStartMinutes: settings.quietStartMinutes,
                quietEndMinutes: settings.quietEndMinutes
            )
            if triggerMillis <= now {
                if due > now {
                    triggerMillis = now + 5_000
                } else {
                    return
                }
            }

            let content = UNMutableNotificationContent()
            content.title = routine.name
            let bodyText = routine.customReminderText.trimmingCharacters(in: .whitespacesAndNewlines)
            if !bodyText.isEmpty {
                content.body = bodyText
            } else if routine.reminderOffsetMinutes > 0 {
                content.body = "Due in \(routine.reminderOffsetMinutes) min"
            } else {
                content.body = "Scheduled routine reminder"
            }
            content.categoryIdentifier = Constants.categoryId
            content.userInfo = ["routineSyncUuid": routine.syncUuid]

            switch routine.alertQuality {
            case .silentNotification:
                content.sound = nil
                content.interruptionLevel = .passive
            case .standardNotification:
                content.sound = .default
                content.interruptionLevel = .active
            case .alarm:
                content.sound = .defaultCritical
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
        [.banner, .list, .sound]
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
