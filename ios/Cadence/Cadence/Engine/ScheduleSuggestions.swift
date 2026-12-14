import Foundation

enum SuggestionKind: String { case setTime = "SET_TIME", interval = "INTERVAL", loopStart = "LOOP_START", delay = "DELAY" }

/// A suggested change to a routine's schedule, with its evidence.
struct TimeSuggestion: Equatable, Identifiable {
    /// Stable key for "Not now": routine + what it would change.
    let key: String
    let kind: SuggestionKind
    /// Current value: minute of day (setTime, loopStart) or minutes (interval, delay).
    let fromMinutes: Int
    let toMinutes: Int
    /// Samples behind it: logs, gaps, days or chains.
    let matched: Int
    /// Of those, within the "around" tolerance of the suggested value.
    let around: Int
    /// Days between the first and last sample.
    let spanDays: Int

    var id: String { key }
}

/// Smart schedule suggestions (docs/insights.md, step 2) for every rule with a schedule. A port
/// of web/src/engine/scheduleSuggestions.ts and ScheduleSuggestions.kt; keep the three in step.
enum ScheduleSuggestions {
    static let lookbackDays = 60
    static let minMatchedLogs = 10
    static let minSpanDays = 14
    static let minShiftMinutes = 15
    static let maxSpreadMinutes = 45
    static let editCooldownDays = 14
    static let dismissDays = 30
    private static let aroundMinutes = 15
    private static let maxGapIntervals = 2.5
    private static let minute: Int64 = 60_000
    private static let day: Int64 = 86_400_000

    private struct Sample { let value: Double; let at: Int64 }
    private struct Shift { let to: Int; let matched: Int; let around: Int; let spanDays: Int }

    private static func percentile(_ sorted: [Double], _ p: Double) -> Double {
        guard !sorted.isEmpty else { return 0 }
        let idx = Double(sorted.count - 1) * p
        let lo = Int(idx.rounded(.down)), hi = Int(idx.rounded(.up))
        return sorted[lo] + (sorted[hi] - sorted[lo]) * (idx - Double(lo))
    }

    private static func roundTo(_ m: Double, _ step: Int) -> Int { Int((m / Double(step)).rounded()) * step }

    /// The common test: enough samples over enough days, consistent, far enough from `current`.
    private static func shift(
        _ samples: [Sample],
        current: Int,
        step: Int,
        minShift: Int,
        relativeSpread: Bool = false,
        aroundTolerance: (Int) -> Int = { _ in aroundMinutes }
    ) -> Shift? {
        guard samples.count >= minMatchedLogs else { return nil }
        let ats = samples.map(\.at)
        let spanDays = Int(((ats.max() ?? 0) - (ats.min() ?? 0)) / day)
        guard spanDays >= minSpanDays else { return nil }
        let sorted = samples.map(\.value).sorted()
        let median = percentile(sorted, 0.5)
        let spreadLimit = relativeSpread ? max(Double(maxSpreadMinutes), median / 2) : Double(maxSpreadMinutes)
        guard percentile(sorted, 0.75) - percentile(sorted, 0.25) <= spreadLimit else { return nil }
        let to = roundTo(median, step)
        guard abs(to - current) >= minShift else { return nil }
        let tolerance = Double(aroundTolerance(to))
        return Shift(to: to, matched: sorted.count, around: sorted.filter { abs($0 - Double(to)) <= tolerance }.count, spanDays: spanDays)
    }

    private static func calendar(_ zone: TimeZone) -> Calendar {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = zone
        return cal
    }

    private static func date(_ millis: Int64) -> Date { Date(timeIntervalSince1970: Double(millis) / 1000) }

    private static func minuteOfDay(_ millis: Int64, _ cal: Calendar) -> Int {
        let c = cal.dateComponents([.hour, .minute], from: date(millis))
        return (c.hour ?? 0) * 60 + (c.minute ?? 0)
    }

    private static func dayKey(_ millis: Int64, _ cal: Calendar) -> DateComponents {
        cal.dateComponents([.year, .month, .day], from: date(millis))
    }

    private static func setTimeSuggestions(_ routine: RoutineModel, _ schedule: SetTimesSchedule, _ logs: [Int64], from: Int64, now: Int64, zone: TimeZone) -> [TimeSuggestion] {
        let cal = calendar(zone)
        let status = SetTimesEngine.evaluate(schedule, logMillis: logs, anchorMillis: from, nowMillis: now, zone: zone)
        // Each completed slot: how far its log was from the slot's time, by the slot's time of day.
        var byTime: [Int: [Sample]] = [:]
        for slot in status.slots where slot.state == .done {
            guard let logged = slot.loggedAtMillis else { continue }
            let offset = (Double(logged - slot.atMillis) / Double(minute)).rounded()
            byTime[minuteOfDay(slot.atMillis, cal), default: []].append(Sample(value: offset, at: logged))
        }
        let times = Array(Set(schedule.timesMinutes)).sorted()
        return times.compactMap { t -> TimeSuggestion? in
            guard let s = shift(byTime[t] ?? [], current: 0, step: 5, minShift: minShiftMinutes) else { return nil }
            let to = ((t + s.to) % 1440 + 1440) % 1440
            // Don't land on or cross another of the routine's times.
            if times.contains(where: { $0 != t && ($0 == to || (t < $0) != (to < $0)) }) { return nil }
            // Keys for this kind stay `uuid:minute`, as when only At Set Times had suggestions.
            return TimeSuggestion(key: "\(routine.syncUuid):\(t)", kind: .setTime, fromMinutes: t, toMinutes: to, matched: s.matched, around: s.around, spanDays: s.spanDays)
        }
    }

    private static func intervalSuggestion(_ routine: RoutineModel, _ logs: [Int64], sameDayOnly: Bool, minimum: Int, zone: TimeZone) -> TimeSuggestion? {
        let cal = calendar(zone)
        let current = max(1, routine.intervalMinutes)
        var samples: [Sample] = []
        for i in logs.indices.dropFirst() {
            if sameDayOnly && dayKey(logs[i], cal) != dayKey(logs[i - 1], cal) { continue }
            let gap = Double(logs[i] - logs[i - 1]) / Double(minute)
            if gap > Double(current) * maxGapIntervals { continue }
            samples.append(Sample(value: gap, at: logs[i]))
        }
        let median = samples.isEmpty ? Double(current) : percentile(samples.map(\.value).sorted(), 0.5)
        guard let s = shift(
            samples,
            current: current,
            step: median < 120 ? 5 : 15,
            minShift: max(minShiftMinutes, Int((Double(current) * 0.1).rounded())),
            relativeSpread: true,
            aroundTolerance: { max(aroundMinutes, Int((Double($0) * 0.1).rounded())) }
        ), s.to >= minimum else { return nil }
        return TimeSuggestion(key: "\(routine.syncUuid):INTERVAL", kind: .interval, fromMinutes: current, toMinutes: s.to, matched: s.matched, around: s.around, spanDays: s.spanDays)
    }

    private static func loopStartSuggestion(_ routine: RoutineModel, _ logs: [Int64], zone: TimeZone) -> TimeSuggestion? {
        let cal = calendar(zone)
        var seen = Set<DateComponents>()
        var samples: [Sample] = []
        for t in logs where seen.insert(dayKey(t, cal)).inserted {
            samples.append(Sample(value: Double(minuteOfDay(t, cal)), at: t))
        }
        guard let s = shift(samples, current: routine.loopWindowStartMinutes, step: 5, minShift: minShiftMinutes),
              // Keep at least one interval inside the window.
              s.to + max(15, routine.intervalMinutes) <= routine.loopWindowEndMinutes else { return nil }
        return TimeSuggestion(key: "\(routine.syncUuid):LOOP_START", kind: .loopStart, fromMinutes: routine.loopWindowStartMinutes, toMinutes: s.to, matched: s.matched, around: s.around, spanDays: s.spanDays)
    }

    private static func delaySuggestion(_ routine: RoutineModel, _ logs: [Int64], parents parentLogMillis: [Int64], from: Int64) -> TimeSuggestion? {
        let parents = parentLogMillis.filter { $0 >= from }.sorted()
        // Each prerequisite log and the first log after it, before the next prerequisite log.
        var samples: [Sample] = []
        var li = 0
        for p in parents.indices {
            while li < logs.count && logs[li] < parents[p] { li += 1 }
            if li >= logs.count { break }
            let next = p + 1 < parents.count ? parents[p + 1] : Int64.max
            if logs[li] < next { samples.append(Sample(value: Double(logs[li] - parents[p]) / Double(minute), at: logs[li])) }
        }
        let current = max(0, routine.dependencyDelayMinutes)
        guard let s = shift(samples, current: current, step: 5, minShift: minShiftMinutes) else { return nil }
        return TimeSuggestion(key: "\(routine.syncUuid):DELAY", kind: .delay, fromMinutes: current, toMinutes: max(0, s.to), matched: s.matched, around: s.around, spanDays: s.spanDays)
    }

    /// Suggestions for a routine. Empty when none qualify.
    static func suggest(
        for routine: RoutineModel,
        logMillis: [Int64],
        nowMillis: Int64,
        parentLogMillis: [Int64] = [],
        dismissed: [String: Int64] = [:],
        scheduleEditedAtMillis: Int64? = nil,
        zone: TimeZone = .current
    ) -> [TimeSuggestion] {
        let schedule = routine.ruleType == .setTimes ? routine.setTimesSchedule : nil
        let edited = max(schedule?.editedAtMillis ?? 0, scheduleEditedAtMillis ?? 0)
        if nowMillis - edited < Int64(editCooldownDays) * day { return [] }
        let from = max(routine.createdAtMillis, edited, nowMillis - Int64(lookbackDays) * day)
        let logs = logMillis.filter { $0 >= from && $0 <= nowMillis }.sorted()
        let out: [TimeSuggestion]
        switch routine.ruleType {
        case .setTimes:
            out = schedule.map { setTimeSuggestions(routine, $0, logs, from: from, now: nowMillis, zone: zone) } ?? []
        case .afterCompletion:
            out = [intervalSuggestion(routine, logs, sameDayOnly: false, minimum: 5, zone: zone)].compactMap { $0 }
        case .dailyLoop:
            out = [loopStartSuggestion(routine, logs, zone: zone), intervalSuggestion(routine, logs, sameDayOnly: true, minimum: 15, zone: zone)].compactMap { $0 }
        case .afterDependency:
            out = [delaySuggestion(routine, logs, parents: parentLogMillis, from: from)].compactMap { $0 }
        case .manualOnly:
            out = []
        }
        return out.filter { (dismissed[$0.key] ?? 0) <= nowMillis }
    }

    /// The At Set Times schedule with a setTime suggestion applied.
    static func apply(_ schedule: SetTimesSchedule, _ s: TimeSuggestion) -> SetTimesSchedule {
        var next = schedule
        next.timesMinutes = Array(Set(schedule.timesMinutes.map { $0 == s.fromMinutes ? s.toMinutes : $0 })).sorted()
        return next
    }
}
