import SwiftUI

struct MainTabView: View {
    @Environment(\.colorScheme) private var colorScheme
    let store: CadenceStore
    let coordinator: SyncCoordinator

    @State private var selectedTab: Int = 0
    @State private var showProfileSheet = false
    @State private var showNewRoutine = false

    var body: some View {
        let palette = CadencePalette(colorScheme: colorScheme)
        TabView(selection: $selectedTab) {
            DashboardView(
                store: store,
                coordinator: coordinator,
                onOpenProfileSheet: { showProfileSheet = true },
                onOpenNewRoutine: { showNewRoutine = true }
            )
            .tabItem {
                Label("Today", systemImage: "house.fill")
            }
            .tag(0)

            RoutinesAndTagsView(
                store: store,
                onOpenProfileSheet: { showProfileSheet = true }
            )
            .tabItem {
                Label("Routines", systemImage: "checklist")
            }
            .tag(1)

            DailySummaryView(store: store)
                .tabItem {
                    Label("Summary", systemImage: "calendar.day.timeline.left")
                }
                .tag(2)

            SettingsView(
                store: store,
                coordinator: coordinator,
                onOpenProfileSheet: { showProfileSheet = true }
            )
            .tabItem {
                Label("Settings", systemImage: "gearshape.fill")
            }
            .tag(3)
        }
        .tint(palette.primary)
        .sheet(isPresented: $showProfileSheet) {
            ProfileManagerSheet(store: store, coordinator: coordinator)
        }
        .sheet(isPresented: $showNewRoutine) {
            RoutineEditorView(existing: nil, store: store)
        }
    }
}
