import Foundation

/// A suggestion to move one At Set Times time to when it's actually done.
struct TimeSuggestion: Equatable, Identifiable {
    /// Stable key for "Not now": routine + the time it would move.
    let key: String
    let fromMinutes: Int
    let toMinutes: Int
    /// Logs that completed this time's slots in the lookback.
    let matched: Int
    /// Of those, logged within 15 min of the suggested time.
    let around: Int
    /// Days between the first and last matched log.
    let spanDays: Int

    var id: String { key }
}

/// Smart schedule suggestions (docs/insights.md, step 2). A port of
/// web/src/engine/scheduleSuggestions.ts and ScheduleSuggestions.kt; keep the three in step.
enum ScheduleSuggestions {
    static let lookbackDays = 60
    static let minMatchedLogs = 10
    static let minSpanDays = 14
    static let minShiftMinutes = 15
    static let maxSpreadMinutes = 45
    static let editCooldownDays = 14
    static let dismissDays = 30
    private static let aroundMinutes = 15
    private static let minute: Int64 = 60_000
    private static let day: Int64 = 86_400_000

    static func suggestSetTimes(
        routineKey: String,
        schedule: SetTimesSchedule,
        createdAtMillis: Int64,
        logMillis: [Int64],
        nowMillis: Int64,
        dismissed: [String: Int64] = [:],
        zone: TimeZone = .current
    ) -> [TimeSuggestion] {
        if nowMillis - schedule.editedAtMillis < Int64(editCooldownDays) * day { return [] }
        let anchor = max(createdAtMillis, schedule.editedAtMillis, nowMillis - Int64(lookbackDays) * day)
        let status = SetTimesEngine.evaluate(schedule, logMillis: logMillis, anchorMillis: anchor, nowMillis: nowMillis, zone: zone)

        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = zone
        // Each completed slot: how far its log was from the slot's time, by the slot's time of day.
        var byTime: [Int: [(offset: Int64, at: Int64)]] = [:]
        for slot in status.slots where slot.state == .done {
            guard let logged = slot.loggedAtMillis else { continue }
            let c = cal.dateComponents([.hour, .minute], from: Date(timeIntervalSince1970: Double(slot.atMillis) / 1000))
            let t = (c.hour ?? 0) * 60 + (c.minute ?? 0)
            let offset = Int64((Double(logged - slot.atMillis) / Double(minute)).rounded())
            byTime[t, default: []].append((offset, logged))
        }

        let times = Array(Set(schedule.timesMinutes)).sorted()
        var out: [TimeSuggestion] = []
        for from in times {
            let entries = byTime[from] ?? []
            guard entries.count >= minMatchedLogs else { continue }
            let ats = entries.map(\.at)
            let spanDays = Int(((ats.max() ?? 0) - (ats.min() ?? 0)) / day)
            guard spanDays >= minSpanDays else { continue }
            let sorted = entries.map(\.offset).sorted()
            guard RoutineStatsEngine.percentile(sorted, 0.75) - RoutineStatsEngine.percentile(sorted, 0.25) <= Double(maxSpreadMinutes) else { continue }
            let shift = Int((RoutineStatsEngine.percentile(sorted, 0.5) / 5).rounded()) * 5
            guard abs(shift) >= minShiftMinutes else { continue }
            let to = ((from + shift) % 1440 + 1440) % 1440
            // Don't land on or cross another of the routine's times.
            if times.contains(where: { $0 != from && ($0 == to || (from < $0) != (to < $0)) }) { continue }
            let key = "\(routineKey):\(from)"
            if (dismissed[key] ?? 0) > nowMillis { continue }
            out.append(TimeSuggestion(
                key: key,
                fromMinutes: from,
                toMinutes: to,
                matched: entries.count,
                around: sorted.filter { abs($0 - Int64(shift)) <= Int64(aroundMinutes) }.count,
                spanDays: spanDays
            ))
        }
        return out
    }

    /// The schedule with a suggestion applied.
    static func apply(_ schedule: SetTimesSchedule, _ s: TimeSuggestion) -> SetTimesSchedule {
        var next = schedule
        next.timesMinutes = Array(Set(schedule.timesMinutes.map { $0 == s.fromMinutes ? s.toMinutes : $0 })).sorted()
        return next
    }
}
