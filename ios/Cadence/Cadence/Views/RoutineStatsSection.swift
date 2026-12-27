import Charts
import SwiftUI

/// The Stats section of routine detail (docs/insights.md).
struct RoutineStatsSection: View {
    let routine: RoutineModel
    let store: CadenceStore

    @State private var range: StatsRange = .month
    @State private var selectedBucket: Int64?

    private static let weekdays = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"]

    private func shortDate(_ millis: Int64) -> String {
        Date(timeIntervalSince1970: Double(millis) / 1000).formatted(.dateTime.month(.abbreviated).day())
    }

    private func elapsed(_ millis: Int64) -> String { TimeFormatters.formatElapsedMillis(millis) }

    private var stats: RoutineStats {
        let logs = store.allLogs
            .filter { $0.routineSyncUuid == routine.syncUuid }
            .map { StatsLog(loggedAtMillis: $0.loggedAtMillis, loggedByName: $0.loggedByName) }
        let parentLogs = routine.dependsOnSyncUuid.map { parent in
            store.allLogs.filter { $0.routineSyncUuid == parent }.map(\.loggedAtMillis)
        } ?? []
        let profile = store.profiles.first { $0.syncUuid == routine.profileSyncUuid }
        // Once a minute is enough; the clock ticks every second.
        let minute = store.nowMillis / 60_000 * 60_000
        return RoutineStatsEngine.compute(
            routine: routine,
            logs: logs,
            range: range,
            nowMillis: minute,
            parentLogMillis: parentLogs,
            shared: (profile?.memberUidsList.count ?? 0) > 1
        )
    }

    var body: some View {
        let stats = self.stats
        let use24 = store.settings.use24HourFormat
        Section("Stats") {
            Picker("Period", selection: $range) {
                ForEach(StatsRange.allCases) { Text($0.label).tag($0) }
            }
            .pickerStyle(.segmented)

            LabeledContent("Logs") {
                VStack(alignment: .trailing) {
                    Text("\(stats.totalLogs)").fontWeight(.bold)
                    if let trend = stats.trendPercent {
                        Text("\(trend >= 0 ? "↑" : "↓") \(abs(trend))% vs previous")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }
            }

            VStack(alignment: .leading, spacing: 4) {
                Chart(stats.buckets) { b in
                    BarMark(
                        x: .value(stats.bucketDays == 1 ? "Day" : "Week", Date(timeIntervalSince1970: Double(b.startMillis) / 1000), unit: stats.bucketDays == 1 ? .day : .weekOfYear),
                        y: .value("Logs", b.count)
                    )
                    .cornerRadius(4)
                    .foregroundStyle(Color.accentColor.opacity(selectedBucket == nil || selectedBucket == b.startMillis ? 1 : 0.55))
                }
                .chartXAxis(.hidden)
                .chartYAxis(.hidden)
                .frame(height: 72)
                .chartOverlay { proxy in
                    GeometryReader { geo in
                        Rectangle().fill(.clear).contentShape(Rectangle())
                            .onTapGesture { location in
                                guard let plot = proxy.plotFrame else { return }
                                let x = location.x - geo[plot].origin.x
                                guard let date: Date = proxy.value(atX: x) else { return }
                                let millis = Int64(date.timeIntervalSince1970 * 1000)
                                let hit = stats.buckets.last { $0.startMillis <= millis }?.startMillis
                                selectedBucket = selectedBucket == hit ? nil : hit
                            }
                    }
                }
                .accessibilityLabel("Logs per \(stats.bucketDays == 1 ? "day" : "week")")
                .accessibilityValue(stats.buckets.map { "\(shortDate($0.startMillis)) \($0.count)" }.joined(separator: ", "))
                HStack {
                    if let sel = selectedBucket, let b = stats.buckets.first(where: { $0.startMillis == sel }) {
                        Text("\(stats.bucketDays == 1 ? shortDate(b.startMillis) : "Week of \(shortDate(b.startMillis))"): \(b.count) \(b.count == 1 ? "log" : "logs")")
                    } else {
                        Text(shortDate(stats.rangeStartMillis))
                        Spacer()
                        Text("Today")
                    }
                }
                .font(.caption)
                .foregroundStyle(.secondary)
            }

            LabeledContent("Streak") {
                Text("\(stats.streak.current) \(stats.streak.current == 1 ? "day" : "days") · best \(stats.streak.best)")
            }

            if let g = stats.gaps {
                LabeledContent("Time between logs") {
                    VStack(alignment: .trailing) {
                        Text("Typically \(elapsed(g.medianMillis))").fontWeight(.bold)
                        Text("Middle half \(elapsed(g.p25Millis))–\(elapsed(g.p75Millis)) · range \(elapsed(g.minMillis))–\(elapsed(g.maxMillis))")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .multilineTextAlignment(.trailing)
                    }
                }
            }

            if let o = stats.onTime {
                LabeledContent("On time") {
                    VStack(alignment: .trailing) {
                        Text("\(o.percent)%").fontWeight(.bold)
                        Text("\(o.onTime) of \(o.eligible) within \(RoutineStatsEngine.onTimeToleranceMinutes)m of due" + (o.medianLateMinutes.map { " · typically \($0)m late otherwise" } ?? ""))
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .multilineTextAlignment(.trailing)
                    }
                }
            }

            if let m = stats.missed {
                LabeledContent("Missed slots") {
                    VStack(alignment: .trailing) {
                        Text("\(m.missed) of \(m.slots) (\(m.percent)%)").fontWeight(.bold)
                        if !m.worst.isEmpty {
                            Text("Most missed: " + m.worst.map { "\(TimeFormatters.formatMinuteOfDay($0.minuteOfDay, use24Hour: use24)) \($0.weekend ? "weekends" : "weekdays")" }.joined(separator: ", "))
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .multilineTextAlignment(.trailing)
                        }
                    }
                }
            }

            if let members = stats.byMember, !members.isEmpty {
                LabeledContent("Who logged", value: members.map { "\($0.name) \($0.count)" }.joined(separator: " · "))
            }

            VStack(alignment: .leading, spacing: 6) {
                Text("Time of day").font(.subheadline.weight(.semibold))
                heatMap(stats.heatmap, use24: use24)
            }
        }
    }

    @ViewBuilder
    private func heatMap(_ heatmap: [[Int]], use24: Bool) -> some View {
        let maxCount = max(1, heatmap.flatMap { $0 }.max() ?? 0)
        let cells: [HeatCell] = heatmap.enumerated().flatMap { d, row in
            row.enumerated().map { HeatCell(day: d, hour: $0.offset, count: $0.element) }
        }
        let busiest = cells.max { $0.count < $1.count }.map { ($0.day, $0.hour, $0.count) }
        Chart(cells) { cell in
            RectangleMark(
                xStart: .value("Hour", cell.hour),
                xEnd: .value("Hour end", cell.hour + 1),
                yStart: .value("Day", cell.day),
                yEnd: .value("Day end", cell.day + 1)
            )
            .cornerRadius(2)
            .foregroundStyle(cell.count == 0 ? Color.secondary.opacity(0.1) : Color.accentColor.opacity(0.25 + 0.75 * Double(cell.count) / Double(maxCount)))
        }
        .chartYScale(domain: .automatic(includesZero: true, reversed: true))
        .chartYAxis {
            AxisMarks(values: Array(0..<7)) { v in
                AxisValueLabel(centered: true) {
                    if let i = v.as(Int.self), i < 7 { Text(Self.weekdays[i]).font(.caption2) }
                }
            }
        }
        .chartXAxis {
            AxisMarks(values: [0, 6, 12, 18]) { v in
                AxisValueLabel {
                    if let h = v.as(Int.self) { Text(TimeFormatters.formatMinuteOfDay(h * 60, use24Hour: use24)).font(.caption2) }
                }
            }
        }
        .frame(height: 140)
        .accessibilityLabel("Time of day")
        .accessibilityValue(busiest.map { $0.2 > 0 ? "Busiest: \(Self.weekdays[$0.0]) around \(TimeFormatters.formatMinuteOfDay($0.1 * 60, use24Hour: use24))" : "No logs in this period" } ?? "")
        Text(busiest.map { $0.2 > 0 ? "Busiest: \(Self.weekdays[$0.0]) around \(TimeFormatters.formatMinuteOfDay($0.1 * 60, use24Hour: use24))" : "No logs in this period" } ?? "No logs in this period")
            .font(.caption)
            .foregroundStyle(.secondary)
    }
}

private struct HeatCell: Identifiable {
    let day: Int
    let hour: Int
    let count: Int
    var id: Int { day * 24 + hour }
}

/// The new value, formatted: a time of day or a duration.
func suggestionTarget(_ s: TimeSuggestion, use24Hour: Bool) -> String {
    switch s.kind {
    case .setTime, .loopStart: return TimeFormatters.formatMinuteOfDay(s.toMinutes, use24Hour: use24Hour)
    case .interval, .delay: return TimeFormatters.formatDurationMinutes(s.toMinutes)
    }
}

/// A smart schedule suggestion with its evidence, Apply and Not now.
/// What a suggestion says and its button: the evidence first, then the change.
func suggestionMessage(_ s: TimeSuggestion, use24Hour: Bool, parentName: String?) -> (message: String, button: String) {
    let to = suggestionTarget(s, use24Hour: use24Hour)
    func time(_ m: Int) -> String { TimeFormatters.formatMinuteOfDay(m, use24Hour: use24Hour) }
    func dur(_ m: Int) -> String { m == 0 ? "no delay" : TimeFormatters.formatDurationMinutes(m) }
    switch s.kind {
    case .setTime:
        return ("You've logged this around **\(to)** on \(s.around) of the last \(s.matched) times. Move the \(time(s.fromMinutes)) time to \(to)?", "Move to \(to)")
    case .interval:
        return ("Your logs are typically **\(to) apart** (\(s.around) of the last \(s.matched)). Change the interval from \(dur(s.fromMinutes)) to \(to)?", "Set to \(to)")
    case .loopStart:
        return ("Your first log of the day is usually around **\(to)** (\(s.around) of the last \(s.matched) days). Start the loop at \(to) instead of \(time(s.fromMinutes))?", "Start at \(to)")
    case .delay:
        return ("You've usually logged this **\(to) after \(parentName ?? "its prerequisite")** (\(s.around) of the last \(s.matched)). Change the delay from \(dur(s.fromMinutes)) to \(to)?", "Set to \(to)")
    }
}

/// What a suggestion changes, as a short label. Mirrors the web and Android.
func suggestionSubject(_ s: TimeSuggestion, use24Hour: Bool, parentName: String?) -> String {
    switch s.kind {
    case .setTime: return "\(TimeFormatters.formatMinuteOfDay(s.fromMinutes, use24Hour: use24Hour)) time"
    case .interval: return "Interval"
    case .loopStart: return "Loop start"
    case .delay: return "Delay after \(parentName ?? "its prerequisite")"
    }
}

private func suggestionCurrent(_ s: TimeSuggestion, use24Hour: Bool) -> String {
    switch s.kind {
    case .setTime, .loopStart: return TimeFormatters.formatMinuteOfDay(s.fromMinutes, use24Hour: use24Hour)
    case .delay where s.fromMinutes == 0: return "No delay"
    default: return TimeFormatters.formatDurationMinutes(s.fromMinutes)
    }
}

extension TimeSuggestion {
    /// The same change, reversed: what Undo applies.
    var reversed: TimeSuggestion {
        TimeSuggestion(key: key, kind: kind, fromMinutes: toMinutes, toMinutes: fromMinutes, matched: matched, around: around, spanDays: spanDays)
    }
}

/// Suggested Timing in a routine's details: one section, tinted with the routine's colour.
/// Shows each suggestion (before → after, evidence, Apply / Hide), or why there's none, and an
/// Undo row for anything applied while you're here. Mirrors the web and Android sections.
struct SuggestedTimingSection: View {
    let timing: TimingStatus
    let accent: Color
    let parentName: String?
    let use24Hour: Bool
    let onApply: (TimeSuggestion) -> Void
    let onDismiss: (TimeSuggestion) -> Void
    let onShowAgain: ([String]) -> Void
    /// Changes applied on this visit, newest first, so each can be undone.
    @State private var applied: [TimeSuggestion] = []

    static func text(for status: TimingStatus) -> String? {
        let date: (Int64) -> String = { millis in
            Date(timeIntervalSince1970: Double(millis) / 1000).formatted(.dateTime.month(.abbreviated).day())
        }
        switch status {
        case .suggestions, .noSchedule:
            return nil
        case .paused:
            return "Resume this routine to get suggested timing."
        case .ownerOnly:
            return "On a shared profile, suggested timing shows to the profile's owner only."
        case let .cooldown(until):
            return "You changed the schedule recently. Cadence will look at your logs again from \(date(until))."
        case let .hidden(until, _):
            return "You hid the suggestion until \(date(until))."
        case let .collecting(samples, spanDays, unit):
            let what: String
            switch unit {
            case .logs: what = "logs"
            case .gaps: what = "gaps between logs"
            case .days: what = "days logged"
            case .chains: what = "logs after its prerequisite"
            }
            let gapNote = unit == .gaps ? " Gaps much longer than usual, like overnight, don’t count." : ""
            return "Cadence needs \(ScheduleSuggestions.minMatchedLogs) \(what) over \(ScheduleSuggestions.minSpanDays) days to suggest a better time. "
                + "So far: \(samples), over \(spanDays) \(spanDays == 1 ? "day" : "days").\(gapNote)"
        case .varies:
            return "Your timing varies too much to suggest one time yet. Cadence keeps checking as you log."
        case .matches:
            return "Your schedule already matches when you log this. Nothing to change."
        }
    }

    var body: some View {
        if timing != .noSchedule {
            Section {
                ForEach(applied, id: \.self) { s in
                    HStack {
                        Text(.init("\(suggestionSubject(s, use24Hour: use24Hour, parentName: parentName)) changed to **\(suggestionTarget(s, use24Hour: use24Hour))**."))
                        Spacer()
                        Button("Undo") {
                            onApply(s.reversed)
                            applied.removeAll { $0 == s }
                        }
                        .buttonStyle(.borderless)
                        .foregroundStyle(.primary)
                    }
                }
                if case let .suggestions(list) = timing {
                    ForEach(list) { s in
                        let m = suggestionMessage(s, use24Hour: use24Hour, parentName: parentName)
                        VStack(alignment: .leading, spacing: 8) {
                            Text(suggestionSubject(s, use24Hour: use24Hour, parentName: parentName))
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(.secondary)
                            HStack(alignment: .firstTextBaseline, spacing: 8) {
                                Text(suggestionCurrent(s, use24Hour: use24Hour)).strikethrough().foregroundStyle(.secondary)
                                Text("→").foregroundStyle(.secondary)
                                Text(suggestionTarget(s, use24Hour: use24Hour)).font(.title2.weight(.semibold))
                            }
                            .accessibilityElement(children: .ignore)
                            .accessibilityLabel("From \(suggestionCurrent(s, use24Hour: use24Hour)) to \(suggestionTarget(s, use24Hour: use24Hour))")
                            Text(.init(m.message)).font(.subheadline)
                            ViewThatFits {
                                HStack(spacing: 8) { applyButton(s, m.button); hideButton(s) }
                                VStack(alignment: .leading, spacing: 8) { applyButton(s, m.button); hideButton(s) }
                            }
                            .padding(.top, 4)
                        }
                        .padding(.vertical, 4)
                    }
                } else if let text = Self.text(for: timing) {
                    Text(text)
                    if case let .hidden(_, keys) = timing {
                        Button("Show Again") { onShowAgain(keys) }
                    }
                }
            } header: {
                Label("Suggested Timing", systemImage: "sparkles").foregroundStyle(accent)
            } footer: {
                Text("Based on your logs from the last \(ScheduleSuggestions.lookbackDays) days. Recent weeks count most.")
            }
            .listRowBackground(accent.opacity(0.14))
        }
    }

    private func applyButton(_ s: TimeSuggestion, _ title: String) -> some View {
        Button(title) {
            onApply(s)
            applied.insert(s, at: 0)
        }
        .buttonStyle(.borderedProminent)
        .tint(accent)
    }

    private func hideButton(_ s: TimeSuggestion) -> some View {
        Button("Hide for 30 Days") { onDismiss(s) }
            .buttonStyle(.borderless)
            .foregroundStyle(.primary)
    }
}
}
