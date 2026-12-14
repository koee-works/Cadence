import Foundation

/// Routine stats for the routine detail Stats section (docs/insights.md). A port of
/// web/src/engine/routineStats.ts and RoutineStats.kt; keep the three in step. Medians and
/// percentiles rather than averages, so one forgotten log doesn't skew the numbers.
enum StatsRange: String, CaseIterable, Identifiable {
    case week, month, quarter, all

    var id: String { rawValue }
    var days: Int? {
        switch self {
        case .week: return 7
        case .month: return 30
        case .quarter: return 90
        case .all: return nil
        }
    }
    var label: String {
        switch self {
        case .week: return "7 days"
        case .month: return "30 days"
        case .quarter: return "90 days"
        case .all: return "All"
        }
    }
}

struct StatsLog {
    let loggedAtMillis: Int64
    var loggedByName: String? = nil
}

struct CountBucket: Identifiable, Equatable {
    let startMillis: Int64
    let count: Int
    var id: Int64 { startMillis }
}

struct GapStats: Equatable {
    let count: Int
    let medianMillis: Int64
    let p25Millis: Int64
    let p75Millis: Int64
    let minMillis: Int64
    let maxMillis: Int64
}

struct OnTimeStats: Equatable {
    let eligible: Int
    let onTime: Int
    let percent: Int
    let medianLateMinutes: Int?
}

struct MissedSlotGroup: Equatable {
    let minuteOfDay: Int
    let weekend: Bool
    let missed: Int
}

struct MissedStats: Equatable {
    let slots: Int
    let missed: Int
    let percent: Int
    let worst: [MissedSlotGroup]
}

struct StatsStreak: Equatable {
    let current: Int
    let best: Int
}

struct RoutineStats {
    let rangeStartMillis: Int64
    let rangeEndMillis: Int64
    let totalLogs: Int
    /// Logs per day (per week when the range is longer than 90 days).
    let buckets: [CountBucket]
    let bucketDays: Int
    /// % change vs the previous period of the same length; nil when it can't be compared.
    let trendPercent: Int?
    let gaps: GapStats?
    /// [weekday Mon=0..Sun=6][hour 0..23] log counts.
    let heatmap: [[Int]]
    let onTime: OnTimeStats?
    let missed: MissedStats?
    let streak: StatsStreak
    let byMember: [(name: String, count: Int)]?
}

enum RoutineStatsEngine {
    /// A log this close after its due time still counts as on time.
    static let onTimeToleranceMinutes = 5
    private static let minute: Int64 = 60_000

    /// Linear-interpolated percentile of sorted values (p in 0...1).
    static func percentile(_ sorted: [Int64], _ p: Double) -> Double {
        guard !sorted.isEmpty else { return 0 }
        let idx = Double(sorted.count - 1) * p
        let lo = Int(idx.rounded(.down))
        let hi = Int(idx.rounded(.up))
        return Double(sorted[lo]) + Double(sorted[hi] - sorted[lo]) * (idx - Double(lo))
    }

    private static func calendar(_ zone: TimeZone) -> Calendar {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = zone
        return cal
    }

    private static func date(_ millis: Int64) -> Date { Date(timeIntervalSince1970: Double(millis) / 1000) }
    private static func millis(_ date: Date) -> Int64 { Int64((date.timeIntervalSince1970 * 1000).rounded()) }

    private static func startOfDay(_ millis: Int64, _ cal: Calendar) -> Int64 {
        Self.millis(cal.startOfDay(for: date(millis)))
    }

    private static func addDays(_ dayStart: Int64, _ n: Int, _ cal: Calendar) -> Int64 {
        let noon = date(dayStart).addingTimeInterval(12 * 3600)
        let shifted = cal.date(byAdding: .day, value: n, to: noon) ?? noon
        return millis(cal.startOfDay(for: shifted))
    }

    /// Days with at least one log: the run ending today (or yesterday) and the best run.
    static func computeStreak(_ logMillis: [Int64], nowMillis: Int64, zone: TimeZone = .current) -> StatsStreak {
        let cal = calendar(zone)
        let days = Array(Set(logMillis.filter { $0 <= nowMillis }.map { startOfDay($0, cal) })).sorted()
        guard !days.isEmpty else { return StatsStreak(current: 0, best: 0) }
        var best = 1
        var run = 1
        for i in 1..<days.count {
            run = addDays(days[i - 1], 1, cal) == days[i] ? run + 1 : 1
            best = max(best, run)
        }
        let today = startOfDay(nowMillis, cal)
        let last = days[days.count - 1]
        let current = (last == today || last == addDays(today, -1, cal)) ? run : 0
        return StatsStreak(current: current, best: best)
    }

    private static func gapStats(_ sortedLogs: [Int64]) -> GapStats? {
        guard sortedLogs.count >= 2 else { return nil }
        let sorted = (1..<sortedLogs.count).map { sortedLogs[$0] - sortedLogs[$0 - 1] }.sorted()
        return GapStats(
            count: sorted.count,
            medianMillis: Int64(percentile(sorted, 0.5).rounded()),
            p25Millis: Int64(percentile(sorted, 0.25).rounded()),
            p75Millis: Int64(percentile(sorted, 0.75).rounded()),
            minMillis: sorted[0],
            maxMillis: sorted[sorted.count - 1]
        )
    }

    private static func onTime(fromLateness lateness: [Int64]) -> OnTimeStats? {
        guard !lateness.isEmpty else { return nil }
        let tolerance = Int64(onTimeToleranceMinutes) * minute
        let late = lateness.filter { $0 > tolerance }.sorted()
        let onTime = lateness.count - late.count
        return OnTimeStats(
            eligible: lateness.count,
            onTime: onTime,
            percent: Int((Double(onTime) * 100 / Double(lateness.count)).rounded()),
            medianLateMinutes: late.isEmpty ? nil : Int((percentile(late, 0.5) / Double(minute)).rounded())
        )
    }

    /// Lateness of each log in range against the due time it had, using current settings.
    private static func lateness(
        _ routine: RoutineModel,
        _ allSorted: [Int64],
        _ parentLogMillis: [Int64],
        from: Int64,
        to: Int64
    ) -> [Int64]? {
        var out: [Int64] = []
        switch routine.ruleType {
        case .afterCompletion:
            for i in allSorted.indices.dropFirst() where (from...to).contains(allSorted[i]) {
                out.append(allSorted[i] - (allSorted[i - 1] + Int64(max(1, routine.intervalMinutes)) * minute))
            }
        case .dailyLoop:
            for i in allSorted.indices.dropFirst() where (from...to).contains(allSorted[i]) {
                let due = RoutineScheduleEngine.computeNextDailyLoopOccurrence(
                    referenceMillis: allSorted[i - 1],
                    intervalMinutes: max(15, routine.intervalMinutes),
                    windowStartMinutes: min(max(0, routine.loopWindowStartMinutes), 1439),
                    windowEndMinutes: min(max(0, routine.loopWindowEndMinutes), 1439)
                )
                out.append(allSorted[i] - due)
            }
        case .afterDependency:
            let parents = parentLogMillis.sorted()
            var p = -1
            var lastUsedParent = -1
            for t in allSorted {
                while p + 1 < parents.count && parents[p + 1] <= t { p += 1 }
                // Each prerequisite log starts one due time; later logs before the next one have none.
                if p < 0 || p == lastUsedParent { continue }
                lastUsedParent = p
                if !(from...to).contains(t) { continue }
                out.append(t - (parents[p] + Int64(max(0, routine.dependencyDelayMinutes)) * minute))
            }
        case .manualOnly, .setTimes:
            return nil
        }
        return out
    }

    static func compute(
        routine: RoutineModel,
        logs: [StatsLog],
        range: StatsRange,
        nowMillis: Int64,
        parentLogMillis: [Int64] = [],
        shared: Bool = false,
        zone: TimeZone = .current
    ) -> RoutineStats {
        let cal = calendar(zone)
        let allSorted = logs.map(\.loggedAtMillis).filter { $0 <= nowMillis }.sorted()
        let today = startOfDay(nowMillis, cal)
        let rangeEnd = addDays(today, 1, cal)
        let rangeStart: Int64
        if let days = range.days {
            rangeStart = addDays(today, -(days - 1), cal)
        } else {
            rangeStart = startOfDay(min(allSorted.first ?? nowMillis, nowMillis), cal)
        }
        let inRange = allSorted.filter { $0 >= rangeStart && $0 < rangeEnd }
        let inRangeLogs = logs.filter { $0.loggedAtMillis >= rangeStart && $0.loggedAtMillis < rangeEnd }

        // Counts per day, or per week past 90 days.
        let spanDays = Int((Double(rangeEnd - rangeStart) / 86_400_000).rounded())
        let bucketDays = spanDays > 90 ? 7 : 1
        var starts: [Int64] = []
        var s = rangeStart
        while s < rangeEnd {
            starts.append(s)
            s = addDays(s, bucketDays, cal)
        }
        var counts = Array(repeating: 0, count: starts.count)
        var bi = 0
        for t in inRange {
            while bi + 1 < starts.count && starts[bi + 1] <= t { bi += 1 }
            counts[bi] += 1
        }
        let buckets = zip(starts, counts).map { CountBucket(startMillis: $0, count: $1) }

        var trendPercent: Int?
        if let days = range.days {
            let prevStart = addDays(rangeStart, -days, cal)
            let previous = allSorted.filter { $0 >= prevStart && $0 < rangeStart }.count
            // Only compare when logging started by the previous period's first day.
            if previous > 0, let first = allSorted.first, first < addDays(prevStart, 1, cal) {
                trendPercent = Int((Double(inRange.count - previous) * 100 / Double(previous)).rounded())
            }
        }

        var heatmap = Array(repeating: Array(repeating: 0, count: 24), count: 7)
        for t in inRange {
            let c = cal.dateComponents([.weekday, .hour], from: date(t))
            heatmap[((c.weekday ?? 1) + 5) % 7][c.hour ?? 0] += 1
        }

        var onTime: OnTimeStats?
        var missed: MissedStats?
        if routine.ruleType == .setTimes, let schedule = routine.setTimesSchedule {
            // History, not the tally: count from the schedule's last change, not from a tally reset.
            let anchor = max(rangeStart, routine.createdAtMillis, schedule.editedAtMillis)
            let status = SetTimesEngine.evaluate(schedule, logMillis: allSorted, anchorMillis: anchor, nowMillis: nowMillis, zone: zone)
            let past = status.slots.filter { $0.state == .done || $0.state == .missed }
            let done = past.filter { $0.state == .done }
            onTime = Self.onTime(fromLateness: done.map { ($0.loggedAtMillis ?? $0.atMillis) - $0.atMillis })
            let missedSlots = past.filter { $0.state == .missed }
            var groups: [String: MissedSlotGroup] = [:]
            for slot in missedSlots {
                let c = cal.dateComponents([.weekday, .hour, .minute], from: date(slot.atMillis))
                let minuteOfDay = (c.hour ?? 0) * 60 + (c.minute ?? 0)
                let weekend = c.weekday == 1 || c.weekday == 7
                let key = "\(minuteOfDay):\(weekend)"
                let prev = groups[key]?.missed ?? 0
                groups[key] = MissedSlotGroup(minuteOfDay: minuteOfDay, weekend: weekend, missed: prev + 1)
            }
            if !past.isEmpty {
                missed = MissedStats(
                    slots: past.count,
                    missed: missedSlots.count,
                    percent: Int((Double(missedSlots.count) * 100 / Double(past.count)).rounded()),
                    worst: Array(groups.values
                        .filter { $0.missed >= 2 }
                        .sorted { $0.missed != $1.missed ? $0.missed > $1.missed : $0.minuteOfDay < $1.minuteOfDay }
                        .prefix(3))
                )
            }
        } else if let l = lateness(routine, allSorted, parentLogMillis, from: rangeStart, to: rangeEnd - 1) {
            onTime = Self.onTime(fromLateness: l)
        }

        var byMember: [(name: String, count: Int)]?
        if shared && !inRangeLogs.isEmpty {
            var counts: [String: Int] = [:]
            for log in inRangeLogs {
                let trimmed = log.loggedByName?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                counts[trimmed.isEmpty ? "Unknown" : trimmed, default: 0] += 1
            }
            byMember = counts.map { (name: $0.key, count: $0.value) }
                .sorted { $0.count != $1.count ? $0.count > $1.count : $0.name < $1.name }
        }

        return RoutineStats(
            rangeStartMillis: rangeStart,
            rangeEndMillis: rangeEnd,
            totalLogs: inRange.count,
            buckets: buckets,
            bucketDays: bucketDays,
            trendPercent: trendPercent,
            gaps: gapStats(inRange),
            heatmap: heatmap,
            onTime: onTime,
            missed: missed,
            streak: computeStreak(allSorted, nowMillis: nowMillis, zone: zone),
            byMember: byMember
        )
    }
}
