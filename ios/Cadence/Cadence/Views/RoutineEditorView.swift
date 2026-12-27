import SwiftUI

struct RoutineEditorView: View {
    @Environment(\.dismiss) private var dismiss
    let existing: RoutineModel?
    let store: CadenceStore

    @State private var name: String
    @State private var notes: String
    @State private var iconKey: String
    @State private var swatchIndex: Int
    @State private var ruleType: ScheduleRuleType
    @State private var intervalMinutes: Int
    @State private var loopStartMinutes: Int
    @State private var loopEndMinutes: Int
    @State private var dependsOnSyncUuid: String?
    @State private var dependencyDelayMinutes: Int
    @State private var reminderEnabled: Bool
    @State private var alertQuality: AlertQuality
    @State private var reminderOffsetMinutes: Int
    @State private var customReminderText: String
    @State private var isActive: Bool
    @State private var selectedTagUuids: Set<String>
    @State private var setTimes: SetTimesSchedule

    init(existing: RoutineModel?, store: CadenceStore) {
        self.existing = existing
        self.store = store
        _name = State(initialValue: existing?.name ?? "")
        _notes = State(initialValue: existing?.notes ?? "")
        _iconKey = State(initialValue: existing?.iconKey ?? "schedule")
        let idx = CadenceTagPalette.swatches.firstIndex { $0.composeColorArgb == existing?.colorArgb } ?? 0
        _swatchIndex = State(initialValue: idx)
        _ruleType = State(initialValue: existing?.ruleType ?? .afterCompletion)
        _intervalMinutes = State(initialValue: existing?.intervalMinutes ?? 180)
        _loopStartMinutes = State(initialValue: existing?.loopWindowStartMinutes ?? 7 * 60)
        _loopEndMinutes = State(initialValue: existing?.loopWindowEndMinutes ?? 21 * 60)
        _dependsOnSyncUuid = State(initialValue: existing?.dependsOnSyncUuid)
        _dependencyDelayMinutes = State(initialValue: existing?.dependencyDelayMinutes ?? 15)
        _reminderEnabled = State(initialValue: existing?.reminderEnabled ?? true)
        _alertQuality = State(initialValue: existing?.alertQuality ?? .standardNotification)
        // New routines start from the Settings default; after that the routine's own lead is used as-is.
        _reminderOffsetMinutes = State(initialValue: existing?.reminderOffsetMinutes ?? store.settings.defaultLeadMinutes)
        _customReminderText = State(initialValue: existing?.customReminderText ?? "")
        _isActive = State(initialValue: existing?.isActive ?? true)
        _selectedTagUuids = State(initialValue: Set(existing?.tagSyncUuids ?? []))
        _setTimes = State(initialValue: existing?.setTimesSchedule ?? SetTimesSchedule())
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Basics") {
                    TextField("Routine name", text: $name)
                    TextField("Notes (optional)", text: $notes, axis: .vertical)
                        .lineLimit(2...4)
                    Toggle("Active", isOn: $isActive)
                }

                Section("Icon & Color") {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 10) {
                            ForEach(CadenceTagPalette.swatches) { swatch in
                                Button {
                                    swatchIndex = swatch.index
                                } label: {
                                    Circle()
                                        .fill(swatch.color)
                                        .frame(width: 30, height: 30)
                                        .overlay(Circle().stroke(Color.primary, lineWidth: swatchIndex == swatch.index ? 3 : 0))
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .padding(.vertical, 4)
                    }

                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 10) {
                            ForEach(RoutineIcons.allChoices) { choice in
                                Button {
                                    iconKey = choice.key
                                } label: {
                                    Image(systemName: choice.sfSymbol)
                                        .font(.body)
                                        .frame(width: 36, height: 36)
                                        .background(
                                            iconKey == choice.key ? Color.accentColor.opacity(0.2) : Color.secondary.opacity(0.08),
                                            in: Circle()
                                        )
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .padding(.vertical, 4)
                    }
                }

                Section("Schedule Rule") {
                    Picker("Rule Type", selection: $ruleType) {
                        ForEach(ScheduleRuleType.allCases) { type in
                            Text(type.title).tag(type)
                        }
                    }

                    if ruleType == .afterCompletion || ruleType == .dailyLoop {
                        Stepper(
                            "Interval: \(TimeFormatters.formatDurationMinutes(intervalMinutes))",
                            value: $intervalMinutes,
                            in: 15...43200,
                            step: 15
                        )
                    }

                    if ruleType == .dailyLoop {
                        Stepper(
                            "Start: \(TimeFormatters.formatMinuteOfDay(loopStartMinutes, use24Hour: store.settings.use24HourFormat))",
                            value: $loopStartMinutes,
                            in: 0...1425,
                            step: 30
                        )
                        Stepper(
                            "End: \(TimeFormatters.formatMinuteOfDay(loopEndMinutes, use24Hour: store.settings.use24HourFormat))",
                            value: $loopEndMinutes,
                            in: 0...1439,
                            step: 30
                        )
                    }

                    if ruleType == .setTimes {
                        SetTimesEditorRows(schedule: $setTimes, use24Hour: store.settings.use24HourFormat)
                    }

                    if ruleType == .afterDependency {
                        let parentCandidates = store.activeRoutines.filter { $0.syncUuid != existing?.syncUuid }
                        Picker("Triggers After", selection: $dependsOnSyncUuid) {
                            Text("Select routine").tag(String?.none)
                            ForEach(parentCandidates) { candidate in
                                Text(candidate.name).tag(String?.some(candidate.syncUuid))
                            }
                        }
                        Stepper(
                            "Delay: \(TimeFormatters.formatDurationMinutes(dependencyDelayMinutes))",
                            value: $dependencyDelayMinutes,
                            in: 0...1440,
                            step: 5
                        )
                    }
                }

                Section("Reminders") {
                    Toggle("Enable Reminders", isOn: $reminderEnabled)
                    if reminderEnabled {
                        Picker("Alert Style", selection: $alertQuality) {
                            ForEach(AlertQuality.allCases) { quality in
                                Text(quality.label).tag(quality)
                            }
                        }
                        Stepper(reminderOffsetMinutes == 0 ? "Lead Time: At due" : "Lead Time: \(reminderOffsetMinutes)m before", value: $reminderOffsetMinutes, in: 0...120, step: 5)
                        TextField("Custom reminder message (optional)", text: $customReminderText)
                    }
                }

                if !store.activeTags.isEmpty {
                    Section("Tags") {
                        ForEach(store.activeTags) { tag in
                            Button {
                                if selectedTagUuids.contains(tag.syncUuid) {
                                    selectedTagUuids.remove(tag.syncUuid)
                                } else {
                                    selectedTagUuids.insert(tag.syncUuid)
                                }
                            } label: {
                                HStack {
                                    Circle().fill(Color(cadenceArgb: tag.colorArgb)).frame(width: 10, height: 10)
                                    Text(tag.name).foregroundStyle(.primary)
                                    Spacer()
                                    if selectedTagUuids.contains(tag.syncUuid) {
                                        Image(systemName: "checkmark").foregroundStyle(.tint)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle(existing == nil ? "New Routine" : "Edit Routine")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        store.saveRoutine(
                            existingUuid: existing?.syncUuid,
                            name: name,
                            notes: notes,
                            iconKey: iconKey,
                            colorArgb: CadenceTagPalette.colorArgb(at: swatchIndex),
                            ruleType: ruleType,
                            intervalMinutes: intervalMinutes,
                            loopWindowStartMinutes: loopStartMinutes,
                            loopWindowEndMinutes: loopEndMinutes,
                            dependsOnSyncUuid: dependsOnSyncUuid,
                            dependencyDelayMinutes: dependencyDelayMinutes,
                            reminderEnabled: reminderEnabled,
                            alertQuality: alertQuality,
                            reminderOffsetMinutes: reminderOffsetMinutes,
                            customReminderText: customReminderText,
                            isActive: isActive,
                            tagSyncUuids: Array(selectedTagUuids),
                            setTimes: ruleType == .setTimes ? setTimes : nil
                        )
                        dismiss()
                    }
                    .disabled(
                        name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ||
                            (ruleType == .setTimes && setTimes.problem != nil)
                    )
                    .fontWeight(.semibold)
                }
            }
        }
    }
}
