import Foundation

enum TimeFormatters {
    static var nowMillis: Int64 {
        Int64(Date().timeIntervalSince1970 * 1000)
    }

    static func formatCountdown(
        dueAtMillis: Int64,
        nowMillis: Int64,
        showSeconds: Bool
    ) -> String {
        let diff = dueAtMillis - nowMillis
        let absSeconds = abs(diff) / 1000
        let hours = absSeconds / 3600
        let minutes = (absSeconds % 3600) / 60
        let seconds = absSeconds % 60

        let span: String
        if hours > 0 && showSeconds {
            span = String(format: "%dh %02dm %02ds", hours, minutes, seconds)
        } else if hours > 0 {
            span = String(format: "%dh %02dm", hours, minutes)
        } else if minutes > 0 && showSeconds {
            span = String(format: "%dm %02ds", minutes, seconds)
        } else if minutes > 0 {
            span = "\(minutes)m"
        } else if showSeconds {
            span = "\(seconds)s"
        } else {
            span = "<1m"
        }

        return diff < 0 ? "Overdue \(span)" : span
    }

    static func formatCompactMonoTimer(
        dueAtMillis: Int64,
        nowMillis: Int64,
        showSeconds: Bool
    ) -> String {
        let diff = dueAtMillis - nowMillis
        let absSeconds = abs(diff) / 1000
        let hours = absSeconds / 3600
        let minutes = (absSeconds % 3600) / 60
        let seconds = absSeconds % 60
        let prefix = diff < 0 ? "+" : ""
        if showSeconds {
            return String(format: "%@%02d:%02d:%02d", prefix, hours, minutes, seconds)
        } else {
            return String(format: "%@%02d:%02d", prefix, hours, minutes)
        }
    }

    static func formatDurationMinutes(_ totalMinutes: Int) -> String {
        let safe = max(0, totalMinutes)
        let h = safe / 60
        let m = safe % 60
        if h > 0 && m > 0 {
            return "\(h)h \(m)m"
        } else if h > 0 {
            return "\(h)h"
        } else {
            return "\(m)m"
        }
    }

    static func formatElapsedMillis(_ elapsedMillis: Int64) -> String {
        let mins = max(0, Int(elapsedMillis / 60_000))
        return formatDurationMinutes(mins)
    }

    static func formatRelativeAgo(pastMillis: Int64, nowMillis: Int64) -> String {
        let diffMins = Int((nowMillis - pastMillis) / 60_000)
        if diffMins < 1 {
            return "Just now"
        } else if diffMins < 60 {
            return "\(diffMins)m ago"
        } else {
            return "\(formatDurationMinutes(diffMins)) ago"
        }
    }

    static func formatClockTime(_ millis: Int64, use24Hour: Bool) -> String {
        let date = Date(timeIntervalSince1970: Double(millis) / 1000.0)
        let formatter = DateFormatter()
        formatter.dateFormat = use24Hour ? "HH:mm" : "h:mm a"
        return formatter.string(from: date)
    }

    static func formatDateTime(_ millis: Int64, use24Hour: Bool) -> String {
        let date = Date(timeIntervalSince1970: Double(millis) / 1000.0)
        let dateFmt = DateFormatter()
        dateFmt.dateFormat = "MMM d"
        return "\(dateFmt.string(from: date)), \(formatClockTime(millis, use24Hour: use24Hour))"
    }

    static func formatMinuteOfDay(_ minuteOfDay: Int, use24Hour: Bool) -> String {
        let cal = Calendar.current
        var comps = cal.dateComponents([.year, .month, .day], from: Date())
        comps.hour = min(max(0, minuteOfDay / 60), 23)
        comps.minute = min(max(0, minuteOfDay % 60), 59)
        let date = cal.date(from: comps) ?? Date()
        return formatClockTime(Int64(date.timeIntervalSince1970 * 1000), use24Hour: use24Hour)
    }

    static func dayRangeMillis(dayOffset: Int) -> (start: Int64, end: Int64) {
        let cal = Calendar.current
        let todayStart = cal.startOfDay(for: Date())
        let start = cal.date(byAdding: .day, value: dayOffset, to: todayStart) ?? todayStart
        let end = cal.date(byAdding: .day, value: 1, to: start) ?? start
        return (
            Int64(start.timeIntervalSince1970 * 1000),
            Int64(end.timeIntervalSince1970 * 1000)
        )
    }

    static func formatDayLabel(dayOffset: Int) -> String {
        switch dayOffset {
        case 0: return "Today"
        case -1: return "Yesterday"
        default:
            let (start, _) = dayRangeMillis(dayOffset: dayOffset)
            let fmt = DateFormatter()
            fmt.dateFormat = "EEE, MMM d"
            return fmt.string(from: Date(timeIntervalSince1970: Double(start) / 1000.0))
        }
    }

    static func formatDayRibbonParts(dayOffset: Int) -> (top: String, bottom: String) {
        let (start, _) = dayRangeMillis(dayOffset: dayOffset)
        let date = Date(timeIntervalSince1970: Double(start) / 1000.0)
        let top: String
        switch dayOffset {
        case 0: top = "Today"
        case -1: top = "Yest"
        default:
            let fmt = DateFormatter()
            fmt.dateFormat = "EEE"
            top = fmt.string(from: date)
        }
        let dayFmt = DateFormatter()
        dayFmt.dateFormat = "d"
        return (top, dayFmt.string(from: date))
    }

    static func buildShareSummaryText(
        dayLabel: String,
        logs: [EventLogModel],
        tagsByUuid: [String: TagModel],
        use24Hour: Bool
    ) -> String {
        guard !logs.isEmpty else {
            return "Cadence Daily Summary (\(dayLabel)): No events logged."
        }
        var lines: [String] = [
            "Cadence Daily Summary — \(dayLabel)",
            "Total events logged: \(logs.count)",
            ""
        ]

        let byRoutine = Dictionary(grouping: logs, by: \.routineNameSnapshot)
        lines.append("By Routine:")
        for (name, items) in byRoutine.sorted(by: { $0.value.count > $1.value.count }) {
            lines.append("• \(name): \(items.count)x")
        }

        var tagCounts: [String: Int] = [:]
        for log in logs {
            for raw in log.tagSyncUuidsCsv.split(separator: ",") {
                let key = raw.trimmingCharacters(in: .whitespacesAndNewlines)
                if let tagName = tagsByUuid[key]?.name {
                    tagCounts[tagName, default: 0] += 1
                }
            }
        }
        if !tagCounts.isEmpty {
            lines.append("")
            lines.append("By Tag:")
            for (tagName, count) in tagCounts.sorted(by: { $0.value > $1.value }) {
                lines.append("• #\(tagName): \(count)")
            }
        }

        lines.append("")
        lines.append("Timeline:")
        for log in logs.sorted(by: { $0.loggedAtMillis < $1.loggedAtMillis }) {
            let time = formatClockTime(log.loggedAtMillis, use24Hour: use24Hour)
            let gap = log.elapsedSincePreviousMillis.map { " (+\(formatElapsedMillis($0)))" } ?? ""
            let authorPart = log.loggedByName.flatMap { $0.isEmpty ? nil : " by \($0)" } ?? ""
            let notePart = log.note.isEmpty ? "" : " — \(log.note)"
            lines.append("[\(time)] \(log.routineNameSnapshot)\(gap)\(authorPart)\(notePart)")
        }
        return lines.joined(separator: "\n")
    }
}
