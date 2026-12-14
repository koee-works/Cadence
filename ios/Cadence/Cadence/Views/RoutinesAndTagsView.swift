import SwiftUI

struct RoutinesAndTagsView: View {
    @Environment(\.colorScheme) private var colorScheme
    let store: CadenceStore
    let onOpenProfileSheet: () -> Void

    @State private var segment: Int = 0
    @State private var showNewRoutine = false
    @State private var editingTag: TagModel? = nil
    @State private var showNewTag = false

    var body: some View {
        let palette = CadencePalette(colorScheme: colorScheme)
        NavigationStack {
            VStack(spacing: 12) {
                Picker("Section", selection: $segment) {
                    Text("Routines").tag(0)
                    Text("Tags").tag(1)
                }
                .pickerStyle(.segmented)
                .padding(.horizontal, 16)

                if segment == 0 {
                    List {
                        ForEach(store.activeRoutines) { routine in
                            NavigationLink {
                                RoutineDetailView(routine: routine, store: store)
                            } label: {
                                HStack(spacing: 12) {
                                    RoutineIconCircle(iconKey: routine.iconKey, colorArgb: routine.colorArgb, size: 38)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(routine.name).font(.headline)
                                        Text(
                                            routine.ruleType == .setTimes
                                                ? routine.setTimesSchedule.map { SetTimesEngine.describe($0, use24Hour: store.settings.use24HourFormat) } ?? routine.ruleType.title
                                                : "\(routine.ruleType.title) • \(TimeFormatters.formatDurationMinutes(routine.intervalMinutes))"
                                        )
                                            .font(.caption)
                                            .foregroundStyle(palette.onSurfaceVariant)
                                    }
                                    Spacer()
                                    Toggle("", isOn: Binding(
                                        get: { routine.isActive },
                                        set: { _ in store.toggleRoutineActive(routine.syncUuid) }
                                    ))
                                    .labelsHidden()
                                }
                            }
                        }
                        .onDelete { offsets in
                            for index in offsets {
                                store.deleteRoutine(store.activeRoutines[index].syncUuid)
                            }
                        }
                    }
                    .listStyle(.insetGrouped)
                    .scrollContentBackground(.hidden)
                } else {
                    List {
                        ForEach(store.activeTags) { tag in
                            NavigationLink {
                                TagDetailView(tag: tag, store: store)
                            } label: {
                                HStack(spacing: 12) {
                                    RoutineIconCircle(iconKey: tag.iconKey, colorArgb: tag.colorArgb, size: 36)
                                    Text(tag.name).font(.headline)
                                    Spacer()
                                    let count = store.activeRoutines.filter { $0.tagSyncUuids.contains(tag.syncUuid) }.count
                                    Text("\(count) routines")
                                        .font(.caption)
                                        .foregroundStyle(palette.onSurfaceVariant)
                                }
                            }
                            .swipeActions(edge: .trailing) {
                                Button("Delete", role: .destructive) {
                                    store.deleteTag(tag.syncUuid)
                                }
                                Button("Edit") {
                                    editingTag = tag
                                }
                                .tint(.orange)
                            }
                        }
                    }
                    .listStyle(.insetGrouped)
                    .scrollContentBackground(.hidden)
                }
            }
            .background(palette.background.ignoresSafeArea())
            .navigationTitle("Routines & Tags")
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button(action: onOpenProfileSheet) {
                        HStack(spacing: 4) {
                            Text(store.activeProfile?.name ?? "Profile")
                                .font(.subheadline.weight(.medium))
                            if store.activeProfile?.isShared == true {
                                Image(systemName: "person.2.fill").font(.caption2)
                            }
                        }
                    }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        if segment == 0 {
                            showNewRoutine = true
                        } else {
                            showNewTag = true
                        }
                    } label: {
                        Image(systemName: "plus.circle.fill")
                            .font(.title3)
                            .foregroundStyle(palette.primary)
                    }
                }
            }
            .sheet(isPresented: $showNewRoutine) {
                RoutineEditorView(existing: nil, store: store)
            }
            .sheet(isPresented: $showNewTag) {
                TagEditorSheet(existing: nil, store: store)
            }
            .sheet(item: $editingTag) { tag in
                TagEditorSheet(existing: tag, store: store)
            }
        }
    }
}

struct TagDetailView: View {
    @Environment(\.colorScheme) private var colorScheme
    let tag: TagModel
    let store: CadenceStore

    var body: some View {
        let palette = CadencePalette(colorScheme: colorScheme)
        let routines = store.activeRoutines.filter { $0.tagSyncUuids.contains(tag.syncUuid) }
        let logs = store.activeLogs.filter {
            $0.tagSyncUuidsCsv.split(separator: ",").map(String.init).contains(tag.syncUuid)
        }

        List {
            Section("Routines using #\(tag.name)") {
                if routines.isEmpty {
                    Text("No routines tagged yet").foregroundStyle(.secondary)
                } else {
                    ForEach(routines) { routine in
                        NavigationLink {
                            RoutineDetailView(routine: routine, store: store)
                        } label: {
                            HStack(spacing: 10) {
                                RoutineIconCircle(iconKey: routine.iconKey, colorArgb: routine.colorArgb, size: 32)
                                Text(routine.name)
                            }
                        }
                    }
                }
            }

            Section("Recent Tagged Logs") {
                if logs.isEmpty {
                    Text("No events logged with this tag yet").foregroundStyle(.secondary)
                } else {
                    ForEach(logs.prefix(30)) { log in
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                HStack(spacing: 6) {
                                    Text(log.routineNameSnapshot).font(.subheadline.weight(.medium))
                                    if let author = log.loggedByName, !author.isEmpty {
                                        Text("by \(author)")
                                            .font(.caption2)
                                            .foregroundStyle(palette.primary)
                                    }
                                }
                                if !log.note.isEmpty {
                                    Text(log.note).font(.caption).foregroundStyle(.secondary)
                                }
                            }
                            Spacer()
                            Text(TimeFormatters.formatDateTime(log.loggedAtMillis, use24Hour: store.settings.use24HourFormat))
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
        .navigationTitle("#\(tag.name)")
    }
}

struct TagEditorSheet: View {
    @Environment(\.dismiss) private var dismiss
    let existing: TagModel?
    let store: CadenceStore

    @State private var name: String
    @State private var selectedSwatchIndex: Int
    @State private var iconKey: String

    init(existing: TagModel?, store: CadenceStore) {
        self.existing = existing
        self.store = store
        _name = State(initialValue: existing?.name ?? "")
        let matchedIdx = CadenceTagPalette.swatches.firstIndex { $0.composeColorArgb == existing?.colorArgb } ?? 0
        _selectedSwatchIndex = State(initialValue: matchedIdx)
        _iconKey = State(initialValue: existing?.iconKey ?? "label")
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Tag Name") {
                    TextField("e.g. Hydration, Feeding, Meds", text: $name)
                }
                Section("Color") {
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible()), count: 4), spacing: 12) {
                        ForEach(CadenceTagPalette.swatches) { swatch in
                            Button {
                                selectedSwatchIndex = swatch.index
                            } label: {
                                Circle()
                                    .fill(swatch.color)
                                    .frame(width: 34, height: 34)
                                    .overlay(
                                        Circle().stroke(Color.primary, lineWidth: selectedSwatchIndex == swatch.index ? 3 : 0)
                                    )
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.vertical, 4)
                }
                Section("Icon") {
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible()), count: 5), spacing: 12) {
                        ForEach(RoutineIcons.allChoices.prefix(20)) { choice in
                            Button {
                                iconKey = choice.key
                            } label: {
                                Image(systemName: choice.sfSymbol)
                                    .font(.title3)
                                    .frame(width: 40, height: 40)
                                    .background(iconKey == choice.key ? Color.accentColor.opacity(0.2) : Color.clear, in: Circle())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
            .navigationTitle(existing == nil ? "New Tag" : "Edit Tag")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        store.saveTag(
                            existingUuid: existing?.syncUuid,
                            name: name,
                            colorArgb: CadenceTagPalette.colorArgb(at: selectedSwatchIndex),
                            iconKey: iconKey
                        )
                        dismiss()
                    }
                    .disabled(name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}
