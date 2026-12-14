import SwiftUI

/// Form rows for editing an At Set Times schedule (docs/scheduled-times.md).
struct SetTimesEditorRows: View {
    @Binding var schedule: SetTimesSchedule
    let use24Hour: Bool

    @State private var newDate = Date()

    private static let weekdays = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"]

    private func dateFor(minutes: Int) -> Date {
        Calendar.current.date(bySettingHour: minutes / 60, minute: minutes % 60, second: 0, of: Date()) ?? Date()
    }

    private func minutes(of date: Date) -> Int {
        let c = Calendar.current.dateComponents([.hour, .minute], from: date)
        return (c.hour ?? 0) * 60 + (c.minute ?? 0)
    }

    private static func iso(_ date: Date) -> String {
        let c = Calendar.current.dateComponents([.year, .month, .day], from: date)
        return String(format: "%04d-%02d-%02d", c.year ?? 0, c.month ?? 0, c.day ?? 0)
    }

    private static func display(_ iso: String) -> String {
        let parts = iso.split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3,
              let date = Calendar.current.date(from: DateComponents(year: parts[0], month: parts[1], day: parts[2]))
        else { return iso }
        return date.formatted(date: .abbreviated, time: .omitted)
    }

    var body: some View {
        let times = schedule.timesMinutes.sorted()
        ForEach(Array(times.enumerated()), id: \.offset) { index, t in
            HStack {
                DatePicker(
                    "Time \(index + 1)",
                    selection: Binding(
                        get: { dateFor(minutes: t) },
                        set: { newValue in
                            var list = times
                            list[index] = minutes(of: newValue)
                            schedule.timesMinutes = Array(Set(list)).sorted()
                        }
                    ),
                    displayedComponents: .hourAndMinute
                )
                Button(role: .destructive) {
                    schedule.timesMinutes = times.enumerated().filter { $0.offset != index }.map(\.element)
                } label: {
                    Image(systemName: "minus.circle.fill")
                }
                .buttonStyle(.borderless)
                .accessibilityLabel("Remove time \(index + 1)")
            }
        }
        if times.count < SetTimesSchedule.maxTimesPerDay {
            Button {
                var t = times.last.map { ($0 + 60) % 1440 } ?? 8 * 60
                while times.contains(t) { t = (t + 15) % 1440 }
                schedule.timesMinutes = (times + [t]).sorted()
            } label: {
                Label("Add Time", systemImage: "plus.circle")
            }
        }

        Toggle(isOn: $schedule.repeats) {
            VStack(alignment: .leading) {
                Text("Repeat")
                Text(schedule.repeats ? "Runs on a pattern of days" : "Runs only on the dates you pick")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }

        if schedule.repeats {
            Picker("Days", selection: Binding(
                get: { schedule.pattern },
                set: { p in
                    schedule.pattern = p
                    if p == .everyNDays && schedule.startDate == nil { schedule.startDate = Self.iso(Date()) }
                }
            )) {
                ForEach(SchedulePattern.allCases) { Text($0.label).tag($0) }
            }

            switch schedule.pattern {
            case .daily:
                EmptyView()
            case .daysOfWeek:
                HStack(spacing: 6) {
                    ForEach(0..<7, id: \.self) { i in
                        let bit = 1 << i
                        let on = schedule.daysOfWeek & bit != 0
                        Button(Self.weekdays[i]) { schedule.daysOfWeek ^= bit }
                            .buttonStyle(.borderless)
                            .font(.caption.weight(.semibold))
                            .frame(maxWidth: .infinity, minHeight: 34)
                            .background(on ? Color.accentColor.opacity(0.2) : Color.secondary.opacity(0.08), in: Capsule())
                            .foregroundStyle(on ? Color.accentColor : Color.primary)
                            .accessibilityAddTraits(on ? .isSelected : [])
                    }
                }
            case .daysOfMonth:
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 6), count: 7), spacing: 6) {
                    ForEach(1...31, id: \.self) { day in
                        monthDayButton(day, label: "\(day)")
                    }
                }
                monthDayButton(0, label: "Last day")
                if schedule.daysOfMonth.contains(where: { $0 > 28 }) {
                    Text("In shorter months, days that don't exist fall on the last day.")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            case .everyNDays:
                Stepper("Every \(schedule.everyNDays) days", value: $schedule.everyNDays, in: 2...365)
                DatePicker(
                    "Starting",
                    selection: Binding(
                        get: {
                            let parts = (schedule.startDate ?? "").split(separator: "-").compactMap { Int($0) }
                            if parts.count == 3, let d = Calendar.current.date(from: DateComponents(year: parts[0], month: parts[1], day: parts[2])) {
                                return d
                            }
                            return Date()
                        },
                        set: { schedule.startDate = Self.iso($0) }
                    ),
                    displayedComponents: .date
                )
            }
        } else {
            ForEach(schedule.dates.sorted(), id: \.self) { d in
                HStack {
                    Text(Self.display(d))
                    Spacer()
                    Button(role: .destructive) {
                        schedule.dates.removeAll { $0 == d }
                    } label: {
                        Image(systemName: "minus.circle.fill")
                    }
                    .buttonStyle(.borderless)
                    .accessibilityLabel("Remove \(Self.display(d))")
                }
            }
            if schedule.dates.count < 31 {
                HStack {
                    DatePicker("Add a date", selection: $newDate, in: Calendar.current.startOfDay(for: Date())..., displayedComponents: .date)
                    Button("Add") {
                        let iso = Self.iso(newDate)
                        if !schedule.dates.contains(iso) { schedule.dates = (schedule.dates + [iso]).sorted() }
                    }
                    .buttonStyle(.borderless)
                }
            }
        }

        Picker("Counts as missed", selection: $schedule.graceMinutes) {
            ForEach(SetTimesSchedule.graceOptionsMinutes, id: \.self) { m in
                Text(m == 0 ? "At next slot" : "\(TimeFormatters.formatDurationMinutes(m)) late").tag(m)
            }
        }

        VStack(alignment: .leading, spacing: 4) {
            if let problem = schedule.problem {
                Text(problem).foregroundStyle(.red)
            } else if let next = SetTimesEngine.nextSlot(schedule, after: TimeFormatters.nowMillis) {
                Text("Next: \(TimeFormatters.formatDateTime(next, use24Hour: use24Hour))").fontWeight(.semibold)
            } else {
                Text("No upcoming slots.")
            }
            Text("Missed slots go on a tally and the routine moves on. Logging early completes the next slot only.")
                .font(.caption)
                .foregroundStyle(.secondary)
        }
    }

    @ViewBuilder
    private func monthDayButton(_ day: Int, label: String) -> some View {
        let on = schedule.daysOfMonth.contains(day)
        Button(label) {
            if on {
                schedule.daysOfMonth.removeAll { $0 == day }
            } else {
                schedule.daysOfMonth = (schedule.daysOfMonth + [day]).sorted()
            }
        }
        .buttonStyle(.borderless)
        .font(.caption.weight(.semibold))
        .frame(maxWidth: .infinity, minHeight: 34)
        .background(on ? Color.accentColor.opacity(0.2) : Color.secondary.opacity(0.08), in: Capsule())
        .foregroundStyle(on ? Color.accentColor : Color.primary)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

/// Today's slots, the next slot, and the missed tally, for routine detail.
struct SetTimesPanel: View {
    let schedule: SetTimesSchedule
    let status: SetTimesStatus
    let nowMillis: Int64
    let use24Hour: Bool
    let onResetTally: () -> Void

    @State private var confirmReset = false

    private var todaySlots: [(Int64, SlotState)] {
        let cal = Calendar.current
        let now = Date(timeIntervalSince1970: Double(nowMillis) / 1000)
        let start = cal.startOfDay(for: now)
        let end = cal.date(byAdding: .day, value: 1, to: start) ?? now
        let startMillis = Int64(start.timeIntervalSince1970 * 1000)
        let endMillis = Int64(end.timeIntervalSince1970 * 1000)
        let evaluated = status.slots.filter { $0.atMillis >= startMillis && $0.atMillis < endMillis }
        let lastEvaluated = status.slots.last?.atMillis ?? Int64.min
        let later = SetTimesEngine.slotsBetween(schedule, from: nowMillis, to: endMillis - 1).filter { $0 > lastEvaluated }
        return evaluated.map { ($0.atMillis, $0.state) } + later.map { ($0, .upcoming) }
    }

    private func style(_ state: SlotState) -> (String, Color) {
        switch state {
        case .done: return ("Done", .green)
        case .missed: return ("Missed", .red)
        case .due: return ("Due", .orange)
        case .upcoming: return ("Upcoming", .secondary)
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Today").font(.subheadline.weight(.semibold))
            if todaySlots.isEmpty {
                Text("No slots today.").foregroundStyle(.secondary)
            } else {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(todaySlots, id: \.0) { at, state in
                            let (label, color) = style(state)
                            HStack(spacing: 4) {
                                if state == .done { Image(systemName: "checkmark") }
                                Text(TimeFormatters.formatClockTime(at, use24Hour: use24Hour)).monospacedDigit().fontWeight(.bold)
                                Text(label)
                            }
                            .font(.caption)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 6)
                            .background(color.opacity(0.15), in: Capsule())
                            .foregroundStyle(color == .secondary ? Color.primary : color)
                            .accessibilityElement(children: .combine)
                        }
                    }
                }
            }
        }
        LabeledContent(
            "Next slot",
            value: status.current.map { TimeFormatters.formatDateTime($0.atMillis, use24Hour: use24Hour) } ?? "None. All dates are past"
        )
        HStack {
            VStack(alignment: .leading) {
                Text("Missed")
                Text(schedule.tallyResetAtMillis.map { "Since reset \(TimeFormatters.formatDateTime($0, use24Hour: use24Hour))" } ?? "Since the schedule was set")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            Spacer()
            Text("\(status.missedCount)")
                .font(.title3.weight(.bold))
                .foregroundStyle(status.missedCount > 0 ? Color.red : Color.primary)
        }
        if status.missedCount > 0 {
            Button {
                confirmReset = true
            } label: {
                Label("Reset Tally", systemImage: "arrow.counterclockwise")
            }
            .confirmationDialog("Reset missed tally?", isPresented: $confirmReset, titleVisibility: .visible) {
                Button("Reset to 0", role: .destructive) { onResetTally() }
            } message: {
                Text("The count goes back to 0. Slots missed from now on are counted again.")
            }
        }
        Text(
            "\(status.doneCount) \(status.doneCount == 1 ? "slot" : "slots") done in the same period"
                + (status.extraLogCount > 0 ? ", plus \(status.extraLogCount) extra \(status.extraLogCount == 1 ? "log" : "logs")" : "")
                + "."
        )
        .font(.caption)
        .foregroundStyle(.secondary)
    }
}
