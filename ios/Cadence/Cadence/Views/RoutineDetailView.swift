import SwiftUI

struct RoutineDetailView: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss
    let routine: RoutineModel
    let store: CadenceStore

    @State private var showEditor = false
    @State private var showQuickLog = false
    @State private var editingLog: EventLogModel? = nil

    private var logsForRoutine: [EventLogModel] {
        store.allLogs
            .filter { $0.routineSyncUuid == routine.syncUuid }
            .sorted { $0.loggedAtMillis > $1.loggedAtMillis }
    }

    var body: some View {
        let palette = CadencePalette(colorScheme: colorScheme)
        let urgency = RoutineScheduleEngine.evaluateUrgency(routine: routine, nowMillis: store.nowMillis)

        List {
            Section {
                VStack(alignment: .leading, spacing: 12) {
                    HStack(spacing: 12) {
                        RoutineIconCircle(iconKey: routine.iconKey, colorArgb: routine.colorArgb, size: 52)
                        VStack(alignment: .leading, spacing: 4) {
                            Text(routine.name).font(.title3.bold())
                            UrgencyBadge(urgency: urgency, palette: palette)
                        }
                    }

                    if !routine.notes.isEmpty {
                        Text(routine.notes)
                            .font(.subheadline)
                            .foregroundStyle(palette.onSurfaceVariant)
                    }

                    HStack(spacing: 10) {
                        Button {
                            _ = store.logRoutine(routineSyncUuid: routine.syncUuid)
                        } label: {
                            Label("Log Now", systemImage: "checkmark.circle.fill")
                                .font(.subheadline.weight(.semibold))
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 10)
                                .background(palette.primary, in: RoundedRectangle(cornerRadius: 12))
                                .foregroundStyle(palette.onPrimary)
                        }
                        .buttonStyle(.plain)

                        Button {
                            showQuickLog = true
                        } label: {
                            Label("Retro Log", systemImage: "clock.arrow.circlepath")
                                .font(.subheadline.weight(.medium))
                                .padding(.horizontal, 12)
                                .padding(.vertical, 10)
                                .background(palette.sectionSurface, in: RoundedRectangle(cornerRadius: 12))
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.vertical, 4)
            }

            Section("Schedule") {
                LabeledContent("Rule", value: routine.ruleType.title)
                if routine.ruleType == .afterCompletion || routine.ruleType == .dailyLoop {
                    LabeledContent("Interval", value: TimeFormatters.formatDurationMinutes(routine.intervalMinutes))
                }
                if let due = routine.effectiveDueMillis {
                    LabeledContent("Next Due", value: TimeFormatters.formatDateTime(due, use24Hour: store.settings.use24HourFormat))
                }
                if let last = routine.lastLoggedAtMillis {
                    LabeledContent("Last Logged", value: TimeFormatters.formatDateTime(last, use24Hour: store.settings.use24HourFormat))
                }
                if let parentUuid = routine.dependsOnSyncUuid, let parent = store.routinesByUuid[parentUuid] {
                    LabeledContent("Depends On", value: parent.name)
                }
            }

            if routine.ruleType == .setTimes,
               let schedule = routine.setTimesSchedule,
               let status = store.setTimesStatus(for: routine) {
                Section("At Set Times") {
                    Text(SetTimesEngine.describe(schedule, use24Hour: store.settings.use24HourFormat))
                        .foregroundStyle(.secondary)
                    SetTimesPanel(
                        schedule: schedule,
                        status: status,
                        nowMillis: store.nowMillis,
                        use24Hour: store.settings.use24HourFormat,
                        onResetTally: { store.resetSetTimesTally(routine.syncUuid) }
                    )
                }
            }

            let timing = store.timingStatus(for: routine)
            if let text = SuggestedTimingSection.text(for: timing) {
                SuggestedTimingSection(text: text, timing: timing) { keys in
                    store.settings.showSuggestionsAgain(keys)
                }
            }

            ForEach(store.suggestions(for: routine)) { suggestion in
                Section {
                    ScheduleSuggestionRow(
                        suggestion: suggestion,
                        parentName: routine.dependsOnSyncUuid.flatMap { store.routinesByUuid[$0]?.name },
                        use24Hour: store.settings.use24HourFormat,
                        onApply: { store.applySuggestion(suggestion, to: routine.syncUuid) },
                        onDismiss: {
                            store.settings.dismissSuggestion(
                                suggestion.key,
                                untilMillis: TimeFormatters.nowMillis + Int64(ScheduleSuggestions.dismissDays) * 86_400_000
                            )
                        }
                    )
                }
            }

            RoutineStatsSection(routine: routine, store: store)

            Section("Completion History (\(logsForRoutine.count))") {
                if logsForRoutine.isEmpty {
                    Text("No completions recorded yet").foregroundStyle(.secondary)
                } else {
                    ForEach(logsForRoutine) { log in
                        Button {
                            editingLog = log
                        } label: {
                            HStack {
                                VStack(alignment: .leading, spacing: 3) {
                                    Text(TimeFormatters.formatDateTime(log.loggedAtMillis, use24Hour: store.settings.use24HourFormat))
                                        .font(.subheadline.weight(.medium))
                                        .foregroundStyle(palette.onSurface)
                                    HStack(spacing: 6) {
                                        if let gap = log.elapsedSincePreviousMillis {
                                            Text("+\(TimeFormatters.formatElapsedMillis(gap)) gap")
                                                .font(.caption)
                                                .foregroundStyle(palette.onSurfaceVariant)
                                        }
                                        if let author = log.loggedByName, !author.isEmpty {
                                            Text("by \(author)")
                                                .font(.caption.weight(.semibold))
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
                        }
                    }
                }
            }

            Section {
                Button(routine.isActive ? "Pause Routine" : "Resume Routine") {
                    store.toggleRoutineActive(routine.syncUuid)
                }
                Button("Delete Routine", role: .destructive) {
                    store.deleteRoutine(routine.syncUuid)
                    dismiss()
                }
            }
        }
        .navigationTitle("Routine Details")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button("Edit") { showEditor = true }
            }
        }
        .sheet(isPresented: $showEditor) {
            RoutineEditorView(existing: routine, store: store)
        }
        .sheet(isPresented: $showQuickLog) {
            QuickLogSheet(routine: routine, use24Hour: store.settings.use24HourFormat) { millis, note in
                _ = store.logRoutine(routineSyncUuid: routine.syncUuid, note: note, loggedAtMillis: millis)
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
