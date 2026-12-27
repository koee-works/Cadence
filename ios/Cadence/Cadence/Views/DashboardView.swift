import SwiftUI

enum DashboardFilter: String, CaseIterable, Identifiable {
    case all = "All"
    case dueNow = "Due / Soon"
    case waiting = "Chained"
    case onDemand = "On-Demand"

    var id: String { rawValue }
}

struct DashboardView: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.cadenceMotion) private var motion
    let store: CadenceStore
    let coordinator: SyncCoordinator
    let onOpenProfileSheet: () -> Void
    let onOpenNewRoutine: () -> Void

    @State private var selectedFilter: DashboardFilter = .all
    @State private var selectedTagFilterUuid: String? = nil
    @State private var quickLogRoutine: RoutineModel? = nil
    @State private var toastMessage: String? = nil

    private var sortedRoutines: [RoutineModel] {
        let now = store.nowMillis
        let filteredByTag = store.activeRoutines.filter { routine in
            guard let tagUuid = selectedTagFilterUuid else { return true }
            return routine.tagSyncUuids.contains(tagUuid)
        }
        let filtered = filteredByTag.filter { routine in
            let urgency = RoutineScheduleEngine.evaluateUrgency(routine: routine, nowMillis: now)
            switch selectedFilter {
            case .all: return true
            case .dueNow: return urgency == .overdue || urgency == .dueSoon
            case .waiting: return urgency == .waitingDependency
            case .onDemand: return urgency == .onDemand || urgency == .paused
            }
        }
        return filtered.sorted { a, b in
            let ua = RoutineScheduleEngine.evaluateUrgency(routine: a, nowMillis: now)
            let ub = RoutineScheduleEngine.evaluateUrgency(routine: b, nowMillis: now)
            if ua != ub { return ua < ub }
            return (a.effectiveDueMillis ?? Int64.max) < (b.effectiveDueMillis ?? Int64.max)
        }
    }

    private var heroRoutine: RoutineModel? {
        let now = store.nowMillis
        return store.activeRoutines
            .filter { $0.isActive && $0.effectiveDueMillis != nil }
            .sorted { a, b in
                let ua = RoutineScheduleEngine.evaluateUrgency(routine: a, nowMillis: now)
                let ub = RoutineScheduleEngine.evaluateUrgency(routine: b, nowMillis: now)
                if ua != ub { return ua < ub }
                return (a.effectiveDueMillis ?? Int64.max) < (b.effectiveDueMillis ?? Int64.max)
            }
            .first
    }

    var body: some View {
        let palette = CadencePalette(colorScheme: colorScheme)
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    // Profile switcher header
                    profileHeader(palette: palette)

                    if let hero = heroRoutine {
                        heroCard(routine: hero, palette: palette)
                    }

                    // Filter strip
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(DashboardFilter.allCases) { filter in
                                let active = selectedFilter == filter
                                Button {
                                    selectedFilter = filter
                                } label: {
                                    Text(filter.rawValue)
                                        .font(.caption.weight(.semibold))
                                        .padding(.horizontal, 12)
                                        .padding(.vertical, 7)
                                        .background(active ? palette.primary : palette.cardSurface, in: Capsule())
                                        .foregroundStyle(active ? palette.onPrimary : palette.onSurface)
                                        .overlay(
                                            Capsule().stroke(active ? palette.primary : palette.cardBorder, lineWidth: 1)
                                        )
                                }
                                .buttonStyle(.plain)
                            }

                            ForEach(store.activeTags) { tag in
                                let active = selectedTagFilterUuid == tag.syncUuid
                                Button {
                                    selectedTagFilterUuid = active ? nil : tag.syncUuid
                                } label: {
                                    HStack(spacing: 4) {
                                        Circle()
                                            .fill(Color(cadenceArgb: tag.colorArgb))
                                            .frame(width: 8, height: 8)
                                        Text(tag.name)
                                            .font(.caption.weight(.medium))
                                    }
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 7)
                                    .background(active ? palette.primaryContainer : palette.cardSurface, in: Capsule())
                                    .foregroundStyle(palette.onSurface)
                                    .overlay(Capsule().stroke(palette.cardBorder, lineWidth: 1))
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }

                    if sortedRoutines.isEmpty {
                        emptyState(palette: palette)
                    } else {
                        VStack(spacing: 12) {
                            ForEach(sortedRoutines) { routine in
                                NavigationLink {
                                    RoutineDetailView(routine: routine, store: store)
                                } label: {
                                    routineCard(routine: routine, palette: palette)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        // Cards slide into their new order as routines become due.
                        .animation(motion, value: sortedRoutines.map(\.syncUuid))
                    }

                    // Recent logs
                    if !store.activeLogs.isEmpty {
                        recentActivitySection(palette: palette)
                    }
                }
                .padding(16)
            }
            .background(palette.background.ignoresSafeArea())
            .navigationTitle("Today")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button(action: onOpenNewRoutine) {
                        Image(systemName: "plus.circle.fill")
                            .font(.title3)
                            .foregroundStyle(palette.primary)
                    }
                    .accessibilityLabel("Add routine")
                }
            }
            .sheet(item: $quickLogRoutine) { routine in
                QuickLogSheet(routine: routine, use24Hour: store.settings.use24HourFormat) { millis, note in
                    let triggered = store.logRoutine(routineSyncUuid: routine.syncUuid, note: note, loggedAtMillis: millis)
                    if triggered.isEmpty {
                        toastMessage = "Logged \(routine.name)"
                    } else {
                        toastMessage = "Logged \(routine.name) -> \(triggered.joined(separator: ", "))"
                    }
                }
            }
            .overlay(alignment: .bottom) {
                if let toastMessage {
                    Text(toastMessage)
                        .font(.caption.weight(.semibold))
                        .padding(.horizontal, 14)
                        .padding(.vertical, 10)
                        .background(palette.onSurface, in: Capsule())
                        .foregroundStyle(palette.background)
                        .padding(.bottom, 16)
                        .task {
                            try? await Task.sleep(for: .seconds(2.4))
                            self.toastMessage = nil
                        }
                }
            }
        }
    }

    @ViewBuilder
    private func profileHeader(palette: CadencePalette) -> some View {
        HStack {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(store.profiles) { profile in
                        let selected = profile.syncUuid == store.activeProfileSyncUuid
                        Button {
                            store.selectProfile(profile.syncUuid)
                        } label: {
                            HStack(spacing: 6) {
                                Image(systemName: RoutineIcons.symbol(for: profile.iconKey))
                                    .font(.caption)
                                Text(profile.name)
                                    .font(.subheadline.weight(selected ? .semibold : .medium))
                                if profile.isShared {
                                    Image(systemName: "person.2.fill")
                                        .font(.caption2)
                                }
                            }
                            .padding(.horizontal, 12)
                            .padding(.vertical, 7)
                            .background(selected ? palette.primaryContainer : palette.cardSurface, in: Capsule())
                            .foregroundStyle(selected ? palette.onPrimaryContainer : palette.onSurface)
                            .overlay(
                                Capsule().stroke(selected ? palette.primary : palette.cardBorder, lineWidth: 1)
                            )
                        }
                        .buttonStyle(.plain)
                    }
                }
            }

            Button(action: onOpenProfileSheet) {
                Image(systemName: "person.2.circle")
                    .font(.title3)
                    .foregroundStyle(palette.primary)
            }
            .accessibilityLabel("Manage or share profiles")
        }
    }

    @ViewBuilder
    private func heroCard(routine: RoutineModel, palette: CadencePalette) -> some View {
        let due = routine.effectiveDueMillis ?? store.nowMillis
        let countdown = TimeFormatters.formatCountdown(
            dueAtMillis: due,
            nowMillis: store.nowMillis,
            showSeconds: store.settings.showSecondsInTimers
        )
        let progress = RoutineScheduleEngine.computeProgressFraction(routine: routine, nowMillis: store.nowMillis)

        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("NEXT UP", systemImage: "timer")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(palette.heroRingAccent)
                Spacer()
                if due <= store.nowMillis {
                    Text("OVERDUE")
                        .font(.caption2.weight(.bold))
                        .padding(.horizontal, 8)
                        .padding(.vertical, 3)
                        .background(Color.red.opacity(0.25), in: Capsule())
                        .foregroundStyle(.white)
                }
            }

            HStack(spacing: 12) {
                RoutineIconCircle(iconKey: routine.iconKey, colorArgb: routine.colorArgb, size: 48)
                VStack(alignment: .leading, spacing: 2) {
                    Text(routine.name)
                        .font(.title3.bold())
                        .foregroundStyle(.white)
                    Text(countdown)
                        .font(.system(.title2, design: .monospaced).bold())
                        .foregroundStyle(palette.heroRingAccent)
                }
                Spacer()
            }

            ProgressView(value: progress)
                .tint(palette.heroRingAccent)

            HStack(spacing: 10) {
                Button {
                    let triggered = store.logRoutine(routineSyncUuid: routine.syncUuid)
                    toastMessage = triggered.isEmpty ? "Logged \(routine.name)" : "Logged & triggered \(triggered.joined(separator: ", "))"
                } label: {
                    Label("Log Now", systemImage: "checkmark.circle.fill")
                        .font(.subheadline.weight(.semibold))
                        .padding(.horizontal, 14)
                        .padding(.vertical, 9)
                        .background(palette.heroRingAccent, in: Capsule())
                        .foregroundStyle(Color(hex: 0x072B22))
                }

                Button {
                    quickLogRoutine = routine
                } label: {
                    Label("Custom Time", systemImage: "clock.arrow.circlepath")
                        .font(.caption.weight(.semibold))
                        .padding(.horizontal, 12)
                        .padding(.vertical, 9)
                        .background(Color.white.opacity(0.14), in: Capsule())
                        .foregroundStyle(.white)
                }

                Spacer()

                Button {
                    store.snoozeRoutine(routine.syncUuid)
                    toastMessage = "Snoozed \(store.settings.defaultSnoozeMinutes)m"
                } label: {
                    Text("Snooze")
                        .font(.caption.weight(.semibold))
                        .padding(.horizontal, 10)
                        .padding(.vertical, 9)
                        .background(Color.white.opacity(0.14), in: Capsule())
                        .foregroundStyle(.white)
                }
            }
        }
        .padding(16)
        .background(palette.heroCardGradient, in: RoundedRectangle(cornerRadius: 20))
    }

    @ViewBuilder
    private func routineCard(routine: RoutineModel, palette: CadencePalette) -> some View {
        let urgency = RoutineScheduleEngine.evaluateUrgency(routine: routine, nowMillis: store.nowMillis)
        let countdownText: String = {
            if !routine.isActive { return "Paused" }
            if let due = routine.effectiveDueMillis {
                return TimeFormatters.formatCountdown(
                    dueAtMillis: due,
                    nowMillis: store.nowMillis,
                    showSeconds: store.settings.showSecondsInTimers
                )
            }
            if routine.ruleType == .afterDependency {
                let parentName = routine.dependsOnSyncUuid.flatMap { store.routinesByUuid[$0]?.name } ?? "parent routine"
                return "Triggers after \(parentName)"
            }
            return "Log anytime"
        }()

        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 12) {
                RoutineIconCircle(iconKey: routine.iconKey, colorArgb: routine.colorArgb, size: 42)
                VStack(alignment: .leading, spacing: 3) {
                    HStack {
                        Text(routine.name)
                            .font(.headline)
                            .foregroundStyle(palette.onSurface)
                        // Same check as the Suggested Timing section in the routine's details.
                        if !store.suggestions(for: routine).isEmpty {
                            Image(systemName: "sparkles")
                                .font(.subheadline)
                                .foregroundStyle(Color(cadenceArgb: routine.colorArgb))
                                .accessibilityLabel("Suggested timing ready")
                        }
                        Spacer()
                        UrgencyBadge(urgency: urgency, palette: palette)
                    }
                    Text(countdownText)
                        .font(.system(.subheadline, design: .monospaced).weight(.semibold))
                        .foregroundStyle(urgency == .overdue ? palette.overdueContent : palette.onSurfaceVariant)
                }
            }

            HStack(spacing: 8) {
                if let lastLogged = routine.lastLoggedAtMillis {
                    Text("Last: \(TimeFormatters.formatRelativeAgo(pastMillis: lastLogged, nowMillis: store.nowMillis))")
                        .font(.caption)
                        .foregroundStyle(palette.onSurfaceVariant)
                }
                if let missed = store.setTimesStatus(for: routine)?.missedCount, missed > 0 {
                    Text("\(missed) missed")
                        .font(.caption.weight(.semibold))
                        .padding(.horizontal, 8)
                        .padding(.vertical, 2)
                        .background(palette.overdueContainer, in: Capsule())
                        .foregroundStyle(palette.overdueContent)
                }
                Spacer()
                Button {
                    quickLogRoutine = routine
                } label: {
                    Image(systemName: "clock.arrow.circlepath")
                        .font(.subheadline)
                        .padding(8)
                        .background(palette.sectionSurface, in: Circle())
                        .foregroundStyle(palette.onSurfaceVariant)
                }
                .buttonStyle(.plain)

                Button {
                    let triggered = store.logRoutine(routineSyncUuid: routine.syncUuid)
                    toastMessage = triggered.isEmpty ? "Logged \(routine.name)" : "Logged & triggered \(triggered.joined(separator: ", "))"
                } label: {
                    Label("Log", systemImage: "checkmark")
                        .font(.caption.weight(.semibold))
                        .padding(.horizontal, 12)
                        .padding(.vertical, 7)
                        .background(palette.primaryContainer, in: Capsule())
                        .foregroundStyle(palette.onPrimaryContainer)
                }
                .buttonStyle(.plain)
            }
        }
        .padding(14)
        .background(palette.cardSurface, in: RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.cardBorder, lineWidth: 1))
    }

    @ViewBuilder
    private func recentActivitySection(palette: CadencePalette) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Recent Activity")
                .font(.headline)
                .foregroundStyle(palette.onSurface)
                .padding(.top, 4)

            ForEach(store.activeLogs.prefix(6)) { log in
                HStack(spacing: 10) {
                    RoutineIconCircle(iconKey: log.routineIconSnapshot, colorArgb: log.routineColorArgb, size: 32)
                    VStack(alignment: .leading, spacing: 2) {
                        HStack(spacing: 6) {
                            Text(log.routineNameSnapshot)
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(palette.onSurface)
                            if let author = log.loggedByName, !author.isEmpty {
                                Text("by \(author)")
                                    .font(.caption2.weight(.semibold))
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 2)
                                    .background(palette.primaryContainer.opacity(0.65), in: Capsule())
                                    .foregroundStyle(palette.onPrimaryContainer)
                            }
                        }
                        if !log.note.isEmpty {
                            Text(log.note)
                                .font(.caption)
                                .foregroundStyle(palette.onSurfaceVariant)
                                .lineLimit(1)
                        }
                    }
                    Spacer()
                    Text(TimeFormatters.formatClockTime(log.loggedAtMillis, use24Hour: store.settings.use24HourFormat))
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(palette.onSurfaceVariant)
                }
                .padding(10)
                .background(palette.cardSurface, in: RoundedRectangle(cornerRadius: 12))
                .overlay(RoundedRectangle(cornerRadius: 12).stroke(palette.cardBorder, lineWidth: 1))
            }
        }
    }

    @ViewBuilder
    private func emptyState(palette: CadencePalette) -> some View {
        VStack(spacing: 10) {
            Image(systemName: "sparkles")
                .font(.largeTitle)
                .foregroundStyle(palette.primary)
            Text("No routines match this filter")
                .font(.headline)
            Text("Tap + to add a routine or clear filters.")
                .font(.caption)
                .foregroundStyle(palette.onSurfaceVariant)
        }
        .frame(maxWidth: .infinity)
        .padding(32)
        .background(palette.cardSurface, in: RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.cardBorder, lineWidth: 1))
    }
}
