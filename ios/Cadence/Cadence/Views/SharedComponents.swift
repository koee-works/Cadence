import SwiftUI
import UniformTypeIdentifiers

struct RoutineIconCircle: View {
    let iconKey: String
    let colorArgb: Int64
    var size: CGFloat = 40

    var body: some View {
        let tint = Color(cadenceArgb: colorArgb)
        ZStack {
            Circle()
                .fill(tint.opacity(0.16))
                .frame(width: size, height: size)
            Image(systemName: RoutineIcons.symbol(for: iconKey))
                .font(.system(size: size * 0.44, weight: .semibold))
                .foregroundStyle(tint)
        }
    }
}

struct UrgencyBadge: View {
    let urgency: RoutineUrgency
    let palette: CadencePalette

    private var colors: (bg: Color, fg: Color) {
        switch urgency {
        case .overdue: return (palette.overdueContainer, palette.overdueContent)
        case .dueSoon: return (palette.dueSoonContainer, palette.dueSoonContent)
        case .onTrack: return (palette.onTrackContainer, palette.onTrackContent)
        case .waitingDependency: return (palette.waitingContainer, palette.waitingContent)
        case .onDemand: return (palette.primaryContainer, palette.onPrimaryContainer)
        case .paused: return (palette.cardBorder, palette.onSurfaceVariant)
        }
    }

    var body: some View {
        Text(urgency.label)
            .font(.caption2.weight(.semibold))
            .padding(.horizontal, 8)
            .padding(.vertical, 3)
            .background(colors.bg, in: Capsule())
            .foregroundStyle(colors.fg)
            .animation(motion, value: urgency)
    }

    @Environment(\.cadenceMotion) private var motion
}

struct QuickLogSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme
    let routine: RoutineModel
    let use24Hour: Bool
    let onConfirm: (Int64, String) -> Void

    @State private var selectedOffsetMinutes: Int = 0
    @State private var customDate: Date = Date()
    @State private var useCustomTime: Bool = false
    @State private var note: String = ""

    private let presets: [(label: String, minsAgo: Int)] = [
        ("Just now", 0),
        ("15m ago", 15),
        ("30m ago", 30),
        ("1h ago", 60),
    ]

    var body: some View {
        let palette = CadencePalette(colorScheme: colorScheme)
        NavigationStack {
            Form {
                Section {
                    HStack(spacing: 12) {
                        RoutineIconCircle(iconKey: routine.iconKey, colorArgb: routine.colorArgb, size: 44)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(routine.name).font(.headline)
                            Text("Choose when this happened")
                                .font(.caption)
                                .foregroundStyle(palette.onSurfaceVariant)
                        }
                    }
                    .padding(.vertical, 4)
                }

                Section("Completion Time") {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(presets, id: \.minsAgo) { preset in
                                let selected = !useCustomTime && selectedOffsetMinutes == preset.minsAgo
                                Button {
                                    useCustomTime = false
                                    selectedOffsetMinutes = preset.minsAgo
                                    customDate = Date().addingTimeInterval(-Double(preset.minsAgo * 60))
                                } label: {
                                    Text(preset.label)
                                        .font(.subheadline.weight(.medium))
                                        .padding(.horizontal, 12)
                                        .padding(.vertical, 8)
                                        .background(
                                            selected ? palette.primary : palette.sectionSurface,
                                            in: Capsule()
                                        )
                                        .foregroundStyle(selected ? palette.onPrimary : palette.onSurface)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                    DatePicker(
                        "Exact time",
                        selection: $customDate,
                        in: ...Date(),
                        displayedComponents: [.date, .hourAndMinute]
                    )
                    .onChange(of: customDate) { _, _ in
                        useCustomTime = true
                    }
                }

                Section("Optional Note") {
                    TextField("e.g. 120ml, walked 20 min, felt energized", text: $note, axis: .vertical)
                        .lineLimit(2...4)
                }
            }
            .navigationTitle("Log Routine")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save Log") {
                        let millis: Int64
                        if useCustomTime {
                            millis = min(Int64(customDate.timeIntervalSince1970 * 1000), TimeFormatters.nowMillis)
                        } else {
                            millis = TimeFormatters.nowMillis - Int64(selectedOffsetMinutes) * 60_000
                        }
                        onConfirm(millis, note)
                        dismiss()
                    }
                    .fontWeight(.semibold)
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}

struct EditLogSheet: View {
    @Environment(\.dismiss) private var dismiss
    let log: EventLogModel
    let onSave: (Int64, String) -> Void
    let onDelete: () -> Void

    @State private var editedDate: Date
    @State private var editedNote: String

    init(log: EventLogModel, onSave: @escaping (Int64, String) -> Void, onDelete: @escaping () -> Void) {
        self.log = log
        self.onSave = onSave
        self.onDelete = onDelete
        _editedDate = State(initialValue: Date(timeIntervalSince1970: Double(log.loggedAtMillis) / 1000.0))
        _editedNote = State(initialValue: log.note)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Routine") {
                    HStack(spacing: 12) {
                        RoutineIconCircle(iconKey: log.routineIconSnapshot, colorArgb: log.routineColorArgb, size: 38)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(log.routineNameSnapshot).font(.headline)
                            if let author = log.loggedByName, !author.isEmpty {
                                Text("Logged by \(author)")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                        }
                    }
                }
                Section("Completion Time") {
                    DatePicker("Timestamp", selection: $editedDate, in: ...Date(), displayedComponents: [.date, .hourAndMinute])
                }
                Section("Note") {
                    TextField("Add details...", text: $editedNote, axis: .vertical)
                        .lineLimit(2...4)
                }
                Section {
                    Button("Delete Log Entry", role: .destructive) {
                        onDelete()
                        dismiss()
                    }
                }
            }
            .navigationTitle("Edit Log")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        let millis = min(Int64(editedDate.timeIntervalSince1970 * 1000), TimeFormatters.nowMillis)
                        onSave(millis, editedNote)
                        dismiss()
                    }
                    .fontWeight(.semibold)
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}

struct BackupFileDocument: FileDocument {
    static var readableContentTypes: [UTType] { [.json] }
    var data: Data

    init(data: Data) {
        self.data = data
    }

    init(configuration: ReadConfiguration) throws {
        self.data = configuration.file.regularFileContents ?? Data()
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: data)
    }
}
