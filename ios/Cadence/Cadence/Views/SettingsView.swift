import SwiftUI

struct SettingsView: View {
    @Environment(\.colorScheme) private var colorScheme
    let store: CadenceStore
    let coordinator: SyncCoordinator
    let onOpenProfileSheet: () -> Void

    var body: some View {
        let palette = CadencePalette(colorScheme: colorScheme)
        NavigationStack {
            Form {
                Section("Cloud Sync & Backups") {
                    NavigationLink {
                        SyncAndBackupView(store: store, coordinator: coordinator)
                    } label: {
                        HStack(spacing: 12) {
                            Image(systemName: coordinator.settings.syncProvider.sfSymbol)
                                .foregroundStyle(palette.primary)
                            VStack(alignment: .leading, spacing: 2) {
                                Text("Sync & Backup")
                                Text(coordinator.settings.syncProvider.label)
                                    .font(.caption)
                                    .foregroundStyle(palette.onSurfaceVariant)
                            }
                        }
                    }

                    Button(action: onOpenProfileSheet) {
                        HStack {
                            Label("Profiles & Shared Workspaces", systemImage: "person.2.fill")
                            Spacer()
                            Text(store.activeProfile?.name ?? "Profile")
                                .font(.caption)
                                .foregroundStyle(palette.onSurfaceVariant)
                        }
                    }
                }

                Section("Appearance & Theme") {
                    Picker("Theme", selection: Binding(
                        get: { store.settings.themePreference },
                        set: { store.settings.themePreference = $0 }
                    )) {
                        ForEach(ThemePreference.allCases) { theme in
                            Text(theme.label).tag(theme)
                        }
                    }

                    Toggle("24-Hour Clock", isOn: Binding(
                        get: { store.settings.use24HourFormat },
                        set: { store.settings.use24HourFormat = $0 }
                    ))
                    Toggle("Show Seconds in Timers", isOn: Binding(
                        get: { store.settings.showSecondsInTimers },
                        set: { store.settings.showSecondsInTimers = $0 }
                    ))
                    Picker("Animations", selection: Binding(
                        get: { store.settings.animationStyle },
                        set: { store.settings.animationStyle = $0 }
                    )) {
                        ForEach(AnimationStyle.allCases) { style in
                            Text(style.label).tag(style)
                        }
                    }
                    .pickerStyle(.segmented)
                    Text(store.settings.animationStyle.detail)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }

                Section("Notifications & Quiet Hours") {
                    Toggle("Enable Routine Reminders", isOn: Binding(
                        get: { store.settings.notificationsEnabled },
                        set: { enabled in
                            store.settings.notificationsEnabled = enabled
                            if enabled {
                                Task {
                                    _ = await store.notificationManager.requestPermissionIfNeeded()
                                    store.notificationManager.rescheduleAll(routines: store.allRoutines, settings: store.settings)
                                }
                            } else {
                                store.notificationManager.rescheduleAll(routines: store.allRoutines, settings: store.settings)
                            }
                        }
                    ))
                    Stepper(
                        "Default Snooze: \(store.settings.defaultSnoozeMinutes)m",
                        value: Binding(
                            get: { store.settings.defaultSnoozeMinutes },
                            set: {
                                store.settings.defaultSnoozeMinutes = $0
                                // Refreshes the notification Snooze button's label too.
                                store.notificationManager.rescheduleAll(routines: store.allRoutines, settings: store.settings)
                            }
                        ),
                        in: 5...120,
                        step: 5
                    )
                    Stepper(
                        "Lead Time for New Routines: \(store.settings.defaultLeadMinutes)m",
                        value: Binding(
                            get: { store.settings.defaultLeadMinutes },
                            set: {
                                store.settings.defaultLeadMinutes = $0
                                store.notificationManager.rescheduleAll(routines: store.allRoutines, settings: store.settings)
                            }
                        ),
                        in: 0...60,
                        step: 5
                    )
                    Toggle(isOn: Binding(
                        get: { store.settings.quietHoursEnabled },
                        set: {
                            store.settings.quietHoursEnabled = $0
                            store.notificationManager.rescheduleAll(routines: store.allRoutines, settings: store.settings)
                        }
                    )) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Quiet Hours")
                            Text("Holds reminders until the quiet window ends. Alarms still ring.")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }
                }
            }
            .navigationTitle("Settings")
        }
    }
}
