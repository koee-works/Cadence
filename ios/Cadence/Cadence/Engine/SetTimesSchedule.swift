import Foundation

/// "At Set Times" schedules (docs/scheduled-times.md). A port of
/// web/src/engine/setTimesSchedule.ts and SetTimesSchedule.kt; keep the three in step.
///
/// A schedule turns into **slots**: each chosen time on each scheduled day, in local
/// wall-clock time. Logs complete slots in time order: late (before the slot's deadline) or
/// early, but early only reaches one slot ahead. A slot not done by its deadline is
/// **missed**. The missed tally is worked out from logs, not stored, so every device agrees.
enum SchedulePattern: String, Codable, CaseIterable, Identifiable, Sendable {
    case daily = "DAILY"
    case daysOfWeek = "DAYS_OF_WEEK"
    case daysOfMonth = "DAYS_OF_MONTH"
    case everyNDays = "EVERY_N_DAYS"

    var id: String { rawValue }

    var label: String {
        switch self {
        case .daily: return "Every day"
        case .daysOfWeek: return "Days of the week"
        case .daysOfMonth: return "Days of the month"
        case .everyNDays: return "Every few days"
        }
    }
}

struct SetTimesSchedule: Equatable, Sendable {
    static let graceOptionsMinutes = [0, 15, 30, 60, 120, 240]
    static let maxTimesPerDay = 12

    /// Minutes after midnight, 0–1439.
    var timesMinutes: [Int] = [8 * 60, 20 * 60]
    /// Off: runs only on `dates`.
    var repeats = true
    var pattern: SchedulePattern = .daily
    /// Bitmask: Monday = 1, Tuesday = 2, … Sunday = 64.
    var daysOfWeek = 0b1111111
    /// 1–31; 0 means the last day of the month.
    var daysOfMonth: [Int] = [1]
    /// 2–365, counted from `startDate`.
    var everyNDays = 2
    /// yyyy-MM-dd. Anchor for every-N-days.
    var startDate: String?
    /// yyyy-MM-dd. Used when `repeats` is off.
    var dates: [String] = []
    /// Minutes after a slot's time it can still be logged; 0 = until the next slot.
    var graceMinutes = 0
    /// When the schedule was last changed; slots before this aren't evaluated.
    var editedAtMillis: Int64 = 0
    /// "Reset tally": missed slots before this aren't counted.
    var tallyResetAtMillis: Int64?

    /// True if `other` would produce different slots (ignores the tally fields).
    func scheduleDiffers(from other: SetTimesSchedule?) -> Bool {
        guard let other else { return true }
        func key(_ s: SetTimesSchedule) -> SetTimesSchedule {
            var k = s
            k.editedAtMillis = 0
            k.tallyResetAtMillis = nil
            k.timesMinutes = s.timesMinutes.sorted()
            k.daysOfMonth = s.daysOfMonth.sorted()
            k.dates = s.dates.sorted()
            return k
        }
        return key(self) != key(other)
    }

    /// What's still missing before the schedule can be saved, or nil when it's complete.
    var problem: String? {
        if timesMinutes.isEmpty { return "Add at least one time." }
        if !repeats { return dates.isEmpty ? "Add at least one date." : nil }
        if pattern == .daysOfWeek && daysOfWeek == 0 { return "Pick at least one day." }
        if pattern == .daysOfMonth && daysOfMonth.isEmpty { return "Pick at least one day." }
        return nil
    }

    /// For JSON and Firestore. Nulls are NSNull so the keys stay present.
    func toDictionary() -> [String: Any] {
        [
            "timesMinutes": timesMinutes.sorted(),
            "repeats": repeats,
            "pattern": pattern.rawValue,
            "daysOfWeek": daysOfWeek,
            "daysOfMonth": daysOfMonth.sorted(),
            "everyNDays": everyNDays,
            "startDate": startDate.map { $0 as Any } ?? NSNull(),
            "dates": dates.sorted(),
            "graceMinutes": graceMinutes,
            "editedAtMillis": editedAtMillis,
            "tallyResetAtMillis": tallyResetAtMillis.map { $0 as Any } ?? NSNull(),
        ]
    }

    func toJsonString() -> String {
        guard let data = try? JSONSerialization.data(withJSONObject: toDictionary(), options: [.sortedKeys]) else { return "{}" }
        return String(data: data, encoding: .utf8) ?? "{}"
    }

    /// Reads a stored or synced schedule, dropping anything invalid. Nil if unusable.
    static func sanitize(_ raw: Any?) -> SetTimesSchedule? {
        var object: [String: Any]?
        if let dict = raw as? [String: Any] {
            object = dict
        } else if let text = raw as? String, let data = text.data(using: .utf8) {
            object = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
        }
        guard let o = object else { return nil }

        func int(_ value: Any?) -> Int? {
            if let i = value as? Int { return i }
            if let i = value as? Int64 { return Int(clamping: i) }
            if let n = value as? NSNumber {
                let d = n.doubleValue
                return d == d.rounded() && d.isFinite && abs(d) < 1e15 ? Int(d) : nil
            }
            return nil
        }
        func ints(_ key: String, _ range: ClosedRange<Int>, limit: Int) -> [Int] {
            guard let list = o[key] as? [Any] else { return [] }
            return Array(Set(list.compactMap(int).filter { range.contains($0) })).sorted().prefix(limit).map { $0 }
        }
        let isoDate = try? NSRegularExpression(pattern: "^\\d{4}-\\d{2}-\\d{2}$")
        func isIso(_ s: String) -> Bool {
            isoDate?.firstMatch(in: s, range: NSRange(s.startIndex..., in: s)) != nil
        }

        let times = ints("timesMinutes", 0...1439, limit: maxTimesPerDay)
        guard !times.isEmpty else { return nil }
        var s = SetTimesSchedule()
        s.timesMinutes = times
        s.repeats = (o["repeats"] as? Bool) ?? true
        s.pattern = (o["pattern"] as? String).flatMap(SchedulePattern.init(rawValue:)) ?? .daily
        s.daysOfWeek = min(127, max(0, int(o["daysOfWeek"]) ?? 127))
        s.daysOfMonth = ints("daysOfMonth", 0...31, limit: 32)
        s.everyNDays = min(365, max(2, int(o["everyNDays"]) ?? 2))
        s.startDate = (o["startDate"] as? String).flatMap { isIso($0) ? $0 : nil }
        s.dates = Array(Set(((o["dates"] as? [Any]) ?? []).compactMap { $0 as? String }.filter(isIso))).sorted().prefix(31).map { $0 }
        let grace = int(o["graceMinutes"]) ?? 0
        s.graceMinutes = graceOptionsMinutes.contains(grace) ? grace : 0
        s.editedAtMillis = Int64(max(0, int(o["editedAtMillis"]) ?? 0))
        s.tallyResetAtMillis = int(o["tallyResetAtMillis"]).map(Int64.init)
        return s
    }
}

enum SlotState { case done, missed, due, upcoming }

struct SlotResult: Equatable {
    let atMillis: Int64
    let deadlineMillis: Int64
    let state: SlotState
    /// The log that completed it, if done.
    let loggedAtMillis: Int64?
}

struct SetTimesStatus: Equatable {
    /// The slot to do next (due or upcoming), or nil if the schedule has ended.
    let current: SlotResult?
    let missedCount: Int
    let doneCount: Int
    /// Logs that completed no slot.
    let extraLogCount: Int
    /// Every slot from the anchor through the current one, oldest first.
    let slots: [SlotResult]
}

enum SetTimesEngine {
    private static let minute: Int64 = 60_000
    /// How far ahead to look for the next slot (covers every-365-days and monthly patterns).
    private static let lookaheadDays = 800

    private static func calendar(_ zone: TimeZone) -> Calendar {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = zone
        return cal
    }

    private static func date(_ millis: Int64) -> Date { Date(timeIntervalSince1970: Double(millis) / 1000) }
    private static func millis(_ date: Date) -> Int64 { Int64((date.timeIntervalSince1970 * 1000).rounded()) }

    /// A calendar day as year, month and day.
    private static func day(_ millis: Int64, _ cal: Calendar) -> DateComponents {
        cal.dateComponents([.year, .month, .day], from: date(millis))
    }

    private static func noon(_ d: DateComponents, _ cal: Calendar) -> Date? {
        var c = d
        c.hour = 12
        c.minute = 0
        return cal.date(from: c)
    }

    private static func addDays(_ d: DateComponents, _ n: Int, _ cal: Calendar) -> DateComponents {
        guard let base = noon(d, cal), let next = cal.date(byAdding: .day, value: n, to: base) else { return d }
        return cal.dateComponents([.year, .month, .day], from: next)
    }

    private static func iso(_ d: DateComponents) -> String {
        String(format: "%04d-%02d-%02d", d.year ?? 0, d.month ?? 0, d.day ?? 0)
    }

    private static func parseIso(_ s: String?) -> DateComponents? {
        guard let s else { return nil }
        let parts = s.split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3 else { return nil }
        return DateComponents(year: parts[0], month: parts[1], day: parts[2])
    }

    /// Days since 1970-01-01 for a calendar date, independent of time zone.
    private static func dayNumber(_ d: DateComponents) -> Int {
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = TimeZone(identifier: "UTC")!
        guard let date = utc.date(from: DateComponents(year: d.year, month: d.month, day: d.day)) else { return 0 }
        return Int((date.timeIntervalSince1970 / 86_400).rounded())
    }

    private static func localMillis(_ d: DateComponents, _ minuteOfDay: Int, _ cal: Calendar) -> Int64 {
        var c = DateComponents(year: d.year, month: d.month, day: d.day)
        c.hour = minuteOfDay / 60
        c.minute = minuteOfDay % 60
        // Calendar moves times in a daylight-saving gap forward, as the web and Android do.
        return millis(cal.date(from: c) ?? Date(timeIntervalSince1970: 0))
    }

    static func isScheduledDay(_ s: SetTimesSchedule, year: Int, month: Int, day: Int, zone: TimeZone = .current) -> Bool {
        isScheduledDay(s, DateComponents(year: year, month: month, day: day), calendar(zone))
    }

    private static func isScheduledDay(_ s: SetTimesSchedule, _ d: DateComponents, _ cal: Calendar) -> Bool {
        if !s.repeats { return s.dates.contains(iso(d)) }
        switch s.pattern {
        case .daily:
            return true
        case .daysOfWeek:
            guard let n = noon(d, cal) else { return false }
            let weekday = cal.component(.weekday, from: n) // 1 = Sunday
            let bit = 1 << ((weekday + 5) % 7) // Monday = bit 0
            return s.daysOfWeek & bit != 0
        case .daysOfMonth:
            guard let n = noon(d, cal), let range = cal.range(of: .day, in: .month, for: n), let dom = d.day else { return false }
            let last = range.count
            let wantsLast = s.daysOfMonth.contains(0)
            if dom == last && wantsLast { return true }
            if s.daysOfMonth.contains(dom) { return true }
            // Days that don't exist this month (31st in April) fall on the last day,
            // unless "last day" is already chosen.
            return dom == last && !wantsLast && s.daysOfMonth.contains { $0 > last }
        case .everyNDays:
            guard let start = parseIso(s.startDate) else { return false }
            let diff = dayNumber(d) - dayNumber(start)
            return diff >= 0 && diff % max(1, s.everyNDays) == 0
        }
    }

    private static func sortedTimes(_ s: SetTimesSchedule) -> [Int] {
        Array(Set(s.timesMinutes.filter { (0...1439).contains($0) })).sorted()
    }

    /// Slot times from the day containing `fromMillis` up to `toMillis`, in order.
    static func slotsBetween(_ s: SetTimesSchedule, from fromMillis: Int64, to toMillis: Int64, zone: TimeZone = .current) -> [Int64] {
        let times = sortedTimes(s)
        guard !times.isEmpty, toMillis >= fromMillis else { return [] }
        let cal = calendar(zone)
        var out: [Int64] = []
        var d = day(fromMillis, cal)
        let lastDay = dayNumber(day(toMillis, cal))
        while dayNumber(d) <= lastDay {
            if isScheduledDay(s, d, cal) {
                for t in times {
                    let at = localMillis(d, t, cal)
                    if at >= fromMillis && at <= toMillis { out.append(at) }
                }
            }
            d = addDays(d, 1, cal)
        }
        return out
    }

    /// The first slot strictly after `afterMillis`, or nil if the schedule has no more.
    static func nextSlot(_ s: SetTimesSchedule, after afterMillis: Int64, zone: TimeZone = .current) -> Int64? {
        let times = sortedTimes(s)
        guard !times.isEmpty else { return nil }
        let cal = calendar(zone)
        var d = day(afterMillis, cal)
        for _ in 0...lookaheadDays {
            if isScheduledDay(s, d, cal) {
                for t in times {
                    let at = localMillis(d, t, cal)
                    if at > afterMillis { return at }
                }
            }
            d = addDays(d, 1, cal)
        }
        return nil
    }

    /// When a slot stops accepting logs and, if not done, counts as missed.
    static func slotDeadline(_ s: SetTimesSchedule, slotMillis: Int64, zone: TimeZone = .current) -> Int64 {
        let cal = calendar(zone)
        let untilNext = nextSlot(s, after: slotMillis, zone: zone)
            ?? localMillis(addDays(day(slotMillis, cal), 1, cal), 0, cal)
        if s.graceMinutes <= 0 { return untilNext }
        return min(slotMillis + Int64(s.graceMinutes) * minute, untilNext)
    }

    /// Works out every slot's state from `anchorMillis` to `nowMillis`, given the log times.
    static func evaluate(
        _ s: SetTimesSchedule,
        logMillis: [Int64],
        anchorMillis: Int64,
        nowMillis: Int64,
        zone: TimeZone = .current
    ) -> SetTimesStatus {
        let logs = logMillis.filter { $0 >= anchorMillis }.sorted()
        var slots: [SlotResult] = []
        var missed = 0
        var done = 0
        var extra = 0
        var logIndex = 0
        var previousSlotAt = anchorMillis
        var cursor = nextSlot(s, after: anchorMillis - 1, zone: zone)
        var guardCount = 0
        while let at = cursor, guardCount < 50_000 {
            guardCount += 1
            let deadline = slotDeadline(s, slotMillis: at, zone: zone)
            // Logs at or before the previous slot's time complete nothing.
            while logIndex < logs.count && logs[logIndex] <= previousSlotAt && !slots.isEmpty {
                extra += 1
                logIndex += 1
            }
            if logIndex < logs.count && logs[logIndex] <= deadline {
                slots.append(SlotResult(atMillis: at, deadlineMillis: deadline, state: .done, loggedAtMillis: logs[logIndex]))
                logIndex += 1
                done += 1
            } else if deadline <= nowMillis {
                missed += 1
                slots.append(SlotResult(atMillis: at, deadlineMillis: deadline, state: .missed, loggedAtMillis: nil))
            } else {
                let current = SlotResult(atMillis: at, deadlineMillis: deadline, state: at <= nowMillis ? .due : .upcoming, loggedAtMillis: nil)
                slots.append(current)
                extra += logs.count - logIndex
                return SetTimesStatus(current: current, missedCount: missed, doneCount: done, extraLogCount: extra, slots: slots)
            }
            previousSlotAt = at
            cursor = nextSlot(s, after: at, zone: zone)
        }
        extra += logs.count - logIndex
        return SetTimesStatus(current: nil, missedCount: missed, doneCount: done, extraLogCount: extra, slots: slots)
    }

    /// Where a routine's slots start counting: creation, last schedule change, or tally reset.
    static func anchor(_ s: SetTimesSchedule, createdAtMillis: Int64) -> Int64 {
        max(createdAtMillis, s.editedAtMillis, s.tallyResetAtMillis ?? 0)
    }

    /// Plain-language summary, e.g. "8:00 AM, 8:00 PM · Weekdays".
    static func describe(_ s: SetTimesSchedule, use24Hour: Bool) -> String {
        func fmt(_ m: Int) -> String {
            let h = m / 60
            let mm = String(format: "%02d", m % 60)
            return use24Hour ? String(format: "%02d", h) + ":" + mm : "\((h + 11) % 12 + 1):\(mm) \(h < 12 ? "AM" : "PM")"
        }
        let timesText = sortedTimes(s).map(fmt).joined(separator: ", ")
        let times = timesText.isEmpty ? "No times" : timesText
        let days: String
        if !s.repeats {
            days = s.dates.count == 1 ? s.dates[0] : "\(s.dates.count) dates"
        } else {
            switch s.pattern {
            case .daily:
                days = "Every day"
            case .daysOfWeek:
                switch s.daysOfWeek {
                case 0b0011111: days = "Weekdays"
                case 0b1100000: days = "Weekends"
                case 0b1111111: days = "Every day"
                default:
                    let names = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"]
                    days = names.enumerated().filter { s.daysOfWeek & (1 << $0.offset) != 0 }.map(\.element).joined(separator: ", ")
                }
            case .daysOfMonth:
                let sorted = s.daysOfMonth.sorted { ($0 == 0 ? 32 : $0) < ($1 == 0 ? 32 : $1) }
                days = "Monthly on " + sorted.map { $0 == 0 ? "last day" : ordinal($0) }.joined(separator: ", ")
            case .everyNDays:
                days = "Every \(s.everyNDays) days"
            }
        }
        return "\(times) · \(days)"
    }

    private static func ordinal(_ n: Int) -> String {
        let v = n % 100
        if (11...13).contains(v) { return "\(n)th" }
        switch n % 10 {
        case 1: return "\(n)st"
        case 2: return "\(n)nd"
        case 3: return "\(n)rd"
        default: return "\(n)th"
        }
    }
}

extension RoutineModel {
    /// The routine's At Set Times schedule, or nil if it has none or it's unreadable.
    var setTimesSchedule: SetTimesSchedule? {
        SetTimesSchedule.sanitize(setTimesJson)
    }

    /// Evaluates an At Set Times routine against its log times; nil for other rules.
    func evaluateSetTimes(logMillis: [Int64], nowMillis: Int64) -> SetTimesStatus? {
        guard ruleType == .setTimes, let schedule = setTimesSchedule else { return nil }
        return SetTimesEngine.evaluate(
            schedule,
            logMillis: logMillis,
            anchorMillis: SetTimesEngine.anchor(schedule, createdAtMillis: createdAtMillis),
            nowMillis: nowMillis
        )
    }
}

extension SetTimesSchedule: Codable {
    private enum CodingKeys: String, CodingKey {
        case timesMinutes, repeats, pattern, daysOfWeek, daysOfMonth, everyNDays, startDate, dates
        case graceMinutes, editedAtMillis, tallyResetAtMillis
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(timesMinutes.sorted(), forKey: .timesMinutes)
        try c.encode(repeats, forKey: .repeats)
        try c.encode(pattern, forKey: .pattern)
        try c.encode(daysOfWeek, forKey: .daysOfWeek)
        try c.encode(daysOfMonth.sorted(), forKey: .daysOfMonth)
        try c.encode(everyNDays, forKey: .everyNDays)
        try c.encode(startDate, forKey: .startDate)
        try c.encode(dates.sorted(), forKey: .dates)
        try c.encode(graceMinutes, forKey: .graceMinutes)
        try c.encode(editedAtMillis, forKey: .editedAtMillis)
        try c.encode(tallyResetAtMillis, forKey: .tallyResetAtMillis)
    }

    /// Lenient: missing or wrong values fall back to defaults, as `sanitize` does.
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        var dict: [String: Any] = [:]
        dict["timesMinutes"] = (try? c.decode([Int].self, forKey: .timesMinutes)) ?? []
        dict["repeats"] = try? c.decode(Bool.self, forKey: .repeats)
        dict["pattern"] = try? c.decode(String.self, forKey: .pattern)
        dict["daysOfWeek"] = try? c.decode(Int.self, forKey: .daysOfWeek)
        dict["daysOfMonth"] = (try? c.decode([Int].self, forKey: .daysOfMonth)) ?? []
        dict["everyNDays"] = try? c.decode(Int.self, forKey: .everyNDays)
        dict["startDate"] = try? c.decode(String.self, forKey: .startDate)
        dict["dates"] = (try? c.decode([String].self, forKey: .dates)) ?? []
        dict["graceMinutes"] = try? c.decode(Int.self, forKey: .graceMinutes)
        dict["editedAtMillis"] = try? c.decode(Int64.self, forKey: .editedAtMillis)
        dict["tallyResetAtMillis"] = try? c.decode(Int64.self, forKey: .tallyResetAtMillis)
        self = SetTimesSchedule.sanitize(dict) ?? SetTimesSchedule(timesMinutes: [])
    }
}
