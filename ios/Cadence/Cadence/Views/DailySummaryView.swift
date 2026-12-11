import SwiftUI

struct DailySummaryView: View {
    @Environment(\.colorScheme) private var colorScheme
    let store: CadenceStore

    @State private var dayOffset: Int = 0
    @State private var editingLog: EventLogModel? = nil

    private var dayBounds: (start: Int64, end: Int64) {
        TimeFormatters.dayRangeMillis(dayOffset: dayOffset)
    }

    private var logsForDay: [EventLogModel] {
        let bounds = dayBounds
        return store.activeLogs
            .filter { $0.loggedAtMillis >= bounds.start && $0.loggedAtMillis < bounds.end }
            .sorted { $0.loggedAtMillis > $1.loggedAtMillis }
    }

    var body: some View {
        let palette = CadencePalette(colorScheme: colorScheme)
        let dayLabel = TimeFormatters.formatDayLabel(dayOffset: dayOffset)
        let shareText = TimeFormatters.buildShareSummaryText(
            dayLabel: dayLabel,
            logs: logsForDay,
            tagsByUuid: store.tagsByUuid,
            use24Hour: store.settings.use24HourFormat
        )

        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    // 14-day ribbon
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(-13...0, id: \.self) { offset in
                                let selected = dayOffset == offset
                                let parts = TimeFormatters.formatDayRibbonParts(dayOffset: offset)
                                Button {
                                    dayOffset = offset
                                } label: {
                                    VStack(spacing: 2) {
                                        Text(parts.top).font(.caption2)
                                        Text(parts.bottom).font(.subheadline.bold())
                                    }
                                    .frame(width: 48, height: 50)
                                    .background(selected ? palette.primary : palette.cardSurface, in: RoundedRectangle(cornerRadius: 12))
                                    .foregroundStyle(selected ? palette.onPrimary : palette.onSurface)
                                    .overlay(
                                        RoundedRectangle(cornerRadius: 12)
                                            .stroke(selected ? palette.primary : palette.cardBorder, lineWidth: 1)
                                    )
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }

                    // 24-hour visual timeline card
                    timelineCard(palette: palette)

                    // Logs list
                    VStack(alignment: .leading, spacing: 10) {
                        Text("\(dayLabel) Timeline (\(logsForDay.count))")
                            .font(.headline)
                            .foregroundStyle(palette.onSurface)

                        if logsForDay.isEmpty {
                            Text("No events logged on \(dayLabel.lowercased()).")
                                .font(.subheadline)
                                .foregroundStyle(palette.onSurfaceVariant)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(16)
                                .background(palette.cardSurface, in: RoundedRectangle(cornerRadius: 14))
                        } else {
                            ForEach(logsForDay) { log in
                                Button {
                                    editingLog = log
                                } label: {
                                    HStack(spacing: 12) {
                                        RoutineIconCircle(iconKey: log.routineIconSnapshot, colorArgb: log.routineColorArgb, size: 36)
                                        VStack(alignment: .leading, spacing: 3) {
                                            HStack(spacing: 6) {
                                                Text(log.routineNameSnapshot)
                                                    .font(.subheadline.weight(.semibold))
                                                    .foregroundStyle(palette.onSurface)
                                                if let author = log.loggedByName, !author.isEmpty {
                                                    Text("Logged by \(author)")
                                                        .font(.caption2.weight(.semibold))
                                                        .padding(.horizontal, 6)
                                                        .padding(.vertical, 2)
                                                        .background(palette.primaryContainer.opacity(0.75), in: Capsule())
                                                        .foregroundStyle(palette.onPrimaryContainer)
                                                }
                                            }
                                            HStack(spacing: 8) {
                                                Text(TimeFormatters.formatClockTime(log.loggedAtMillis, use24Hour: store.settings.use24HourFormat))
                                                    .font(.caption.monospacedDigit())
                                                    .foregroundStyle(palette.onSurfaceVariant)
                                                if let gap = log.elapsedSincePreviousMillis {
                                                    Text("+\(TimeFormatters.formatElapsedMillis(gap))")
                                                        .font(.caption)
                                                        .foregroundStyle(palette.primary)
                                                }
                                            }
                                            if !log.note.isEmpty {
                                                Text(log.note)
                                                    .font(.caption)
                                                    .foregroundStyle(palette.onSurfaceVariant)
                                            }
                                        }
                                        Spacer()
                                        Image(systemName: "pencil")
                                            .font(.caption)
                                            .foregroundStyle(.secondary)
                                    }
                                    .padding(12)
                                    .background(palette.cardSurface, in: RoundedRectangle(cornerRadius: 14))
                                    .overlay(RoundedRectangle(cornerRadius: 14).stroke(palette.cardBorder, lineWidth: 1))
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                }
                .padding(16)
            }
            .background(palette.background.ignoresSafeArea())
            .navigationTitle("Daily Summary")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    ShareLink(item: shareText) {
                        Image(systemName: "square.and.arrow.up")
                    }
                    .disabled(logsForDay.isEmpty)
                }
            }
            .sheet(item: $editingLog) { log in
                EditLogSheet(
                    log: log,
                    onSave: { newMillis, newNote in
                        store.updateLogEntry(logSyncUuid: log.syncUuid, newLoggedAtMillis: newMillis, newNote: newNote)
                    },
                    onDelete: {
                        store.deleteLogEntry(log.syncUuid)
                    }
                )
            }
        }
    }

    @ViewBuilder
    private func timelineCard(palette: CadencePalette) -> some View {
        let dayStart = dayBounds.start
        let daySpan: Double = 86_400_000.0
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("24-Hour Distribution")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(palette.onSurface)
                Spacer()
                Text("\(logsForDay.count) events")
                    .font(.caption)
                    .foregroundStyle(palette.onSurfaceVariant)
            }

            GeometryReader { geo in
                ZStack(alignment: .leading) {
                    RoundedRectangle(cornerRadius: 8)
                        .fill(palette.sectionSurface)
                        .frame(height: 36)

                    ForEach(logsForDay) { log in
                        let fraction = min(max(Double(log.loggedAtMillis - dayStart) / daySpan, 0), 1)
                        Circle()
                            .fill(Color(cadenceArgb: log.routineColorArgb))
                            .frame(width: 12, height: 12)
                            .overlay(Circle().stroke(.white, lineWidth: 1.5))
                            .offset(x: CGFloat(fraction) * max(1, geo.size.width - 12))
                    }
                }
            }
            .frame(height: 36)

            HStack {
                Text("12 AM")
                Spacer()
                Text("6 AM")
                Spacer()
                Text("12 PM")
                Spacer()
                Text("6 PM")
                Spacer()
                Text("12 AM")
            }
            .font(.caption2.monospacedDigit())
            .foregroundStyle(palette.onSurfaceVariant)
        }
        .padding(14)
        .background(palette.cardSurface, in: RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.cardBorder, lineWidth: 1))
    }
}
