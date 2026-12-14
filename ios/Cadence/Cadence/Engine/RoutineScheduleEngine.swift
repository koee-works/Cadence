import Foundation

enum RoutineScheduleEngine {
    private static let millisPerMinute: Int64 = 60_000

    static func computeNextDueAfterLog(
        routine: RoutineModel,
        loggedAtMillis: Int64
    ) -> Int64? {
        guard routine.isActive else { return nil }
        switch routine.ruleType {
        case .afterCompletion:
            let interval = Int64(max(1, routine.intervalMinutes))
            return loggedAtMillis + interval * millisPerMinute
        case .dailyLoop:
            return computeNextDailyLoopOccurrence(
                referenceMillis: loggedAtMillis,
                intervalMinutes: max(15, routine.intervalMinutes),
                windowStartMinutes: min(max(0, routine.loopWindowStartMinutes), 1439),
                windowEndMinutes: min(max(0, routine.loopWindowEndMinutes), 1439)
            )
        case .afterDependency, .manualOnly:
            return nil
        case .setTimes:
            // Needs the routine's logs: CadenceStore.refreshSetTimesDue works it out.
            return nil
        }
    }

    static func computeInitialNextDue(
        routine: RoutineModel,
        nowMillis: Int64
    ) -> Int64? {
        guard routine.isActive else { return nil }
        switch routine.ruleType {
        case .afterCompletion:
            return nowMillis + Int64(max(1, routine.intervalMinutes)) * millisPerMinute
        case .dailyLoop:
            return computeNextDailyLoopOccurrence(
                referenceMillis: nowMillis,
                intervalMinutes: max(15, routine.intervalMinutes),
                windowStartMinutes: min(max(0, routine.loopWindowStartMinutes), 1439),
                windowEndMinutes: min(max(0, routine.loopWindowEndMinutes), 1439)
            )
        case .afterDependency, .manualOnly:
            return nil
        case .setTimes:
            return routine.setTimesSchedule.flatMap { SetTimesEngine.nextSlot($0, after: nowMillis) }
        }
    }

    static func computeDependencyTriggeredDue(
        dependentRoutine: RoutineModel,
        parentLoggedAtMillis: Int64
    ) -> Int64? {
        guard dependentRoutine.isActive, dependentRoutine.ruleType == .afterDependency else {
            return nil
        }
        let delay = Int64(max(0, dependentRoutine.dependencyDelayMinutes))
        return parentLoggedAtMillis + delay * millisPerMinute
    }

    static func computeNextDailyLoopOccurrence(
        referenceMillis: Int64,
        intervalMinutes: Int,
        windowStartMinutes: Int,
        windowEndMinutes: Int
    ) -> Int64 {
        let cal = Calendar.current
        let refDate = Date(timeIntervalSince1970: Double(referenceMillis) / 1000.0)
        let comps = cal.dateComponents([.hour, .minute], from: refDate)
        let currentMinuteOfDay = (comps.hour ?? 0) * 60 + (comps.minute ?? 0)
        let effectiveEnd = windowEndMinutes > windowStartMinutes ? windowEndMinutes : (23 * 60 + 59)

        var candidate = windowStartMinutes
        while candidate <= effectiveEnd {
            if candidate > currentMinuteOfDay {
                return minuteOfDayOnSameOrNextDay(
                    baseMillis: referenceMillis,
                    minuteOfDay: candidate,
                    addDays: 0
                )
            }
            candidate += max(15, intervalMinutes)
        }
        return minuteOfDayOnSameOrNextDay(
            baseMillis: referenceMillis,
            minuteOfDay: windowStartMinutes,
            addDays: 1
        )
    }

    private static func minuteOfDayOnSameOrNextDay(
        baseMillis: Int64,
        minuteOfDay: Int,
        addDays: Int
    ) -> Int64 {
        let cal = Calendar.current
        let baseDate = Date(timeIntervalSince1970: Double(baseMillis) / 1000.0)
        let shifted = cal.date(byAdding: .day, value: addDays, to: baseDate) ?? baseDate
        var comps = cal.dateComponents([.year, .month, .day], from: shifted)
        comps.hour = (minuteOfDay / 60) % 24
        comps.minute = minuteOfDay % 60
        comps.second = 0
        comps.nanosecond = 0
        let target = cal.date(from: comps) ?? shifted
        return Int64(target.timeIntervalSince1970 * 1000)
    }

    static func evaluateUrgency(
        routine: RoutineModel,
        nowMillis: Int64
    ) -> RoutineUrgency {
        guard routine.isActive else { return .paused }
        guard let effectiveDue = routine.effectiveDueMillis else {
            return routine.ruleType == .afterDependency ? .waitingDependency : .onDemand
        }
        if effectiveDue <= nowMillis {
            return .overdue
        } else if effectiveDue - nowMillis <= 20 * millisPerMinute {
            return .dueSoon
        } else {
            return .onTrack
        }
    }

    static func computeProgressFraction(
        routine: RoutineModel,
        nowMillis: Int64
    ) -> Double {
        guard let effectiveDue = routine.effectiveDueMillis else { return 0 }
        let start = routine.lastLoggedAtMillis ?? routine.createdAtMillis
        let total = max(1, effectiveDue - start)
        let elapsed = min(max(0, nowMillis - start), total)
        return min(max(Double(elapsed) / Double(total), 0), 1)
    }

    static func computeReminderTriggerMillis(
        dueAtMillis: Int64,
        routineOffsetMinutes: Int,
        globalDefaultLeadMinutes: Int,
        quietHoursEnabled: Bool,
        quietStartMinutes: Int,
        quietEndMinutes: Int
    ) -> Int64 {
        let lead = routineOffsetMinutes > 0 ? routineOffsetMinutes : globalDefaultLeadMinutes
        var trigger = dueAtMillis - Int64(max(0, lead)) * millisPerMinute
        if quietHoursEnabled {
            trigger = deferOutOfQuietHours(
                triggerMillis: trigger,
                quietStartMinutes: quietStartMinutes,
                quietEndMinutes: quietEndMinutes
            )
        }
        return trigger
    }

    static func deferOutOfQuietHours(
        triggerMillis: Int64,
        quietStartMinutes: Int,
        quietEndMinutes: Int
    ) -> Int64 {
        let cal = Calendar.current
        let date = Date(timeIntervalSince1970: Double(triggerMillis) / 1000.0)
        let comps = cal.dateComponents([.hour, .minute], from: date)
        let minuteOfDay = (comps.hour ?? 0) * 60 + (comps.minute ?? 0)

        let inQuiet: Bool
        if quietStartMinutes > quietEndMinutes {
            inQuiet = minuteOfDay >= quietStartMinutes || minuteOfDay < quietEndMinutes
        } else if quietStartMinutes < quietEndMinutes {
            inQuiet = minuteOfDay >= quietStartMinutes && minuteOfDay < quietEndMinutes
        } else {
            inQuiet = false
        }

        guard inQuiet else { return triggerMillis }
        let addDay = (quietStartMinutes > quietEndMinutes && minuteOfDay >= quietStartMinutes) ? 1 : 0
        return minuteOfDayOnSameOrNextDay(
            baseMillis: triggerMillis,
            minuteOfDay: quietEndMinutes,
            addDays: addDay
        )
    }
}
