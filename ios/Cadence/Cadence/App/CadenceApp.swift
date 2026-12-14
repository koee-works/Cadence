import SwiftData
import SwiftUI

#if canImport(FirebaseCore)
import FirebaseCore
#endif
#if canImport(GoogleSignIn)
import GoogleSignIn
#endif

@main
struct CadenceApp: App {
    private let modelContainer: ModelContainer
    @State private var settingsStore = SettingsStore()
    @State private var cadenceStore: CadenceStore
    @State private var syncCoordinator: SyncCoordinator

    init() {
#if canImport(FirebaseCore)
        if Bundle.main.path(forResource: "GoogleService-Info", ofType: "plist") != nil,
           FirebaseApp.app() == nil {
            FirebaseApp.configure()
        }
#endif

        let schema = Schema([
            ProfileModel.self,
            TagModel.self,
            RoutineModel.self,
            EventLogModel.self,
            SyncTombstoneModel.self,
        ])
        let config = ModelConfiguration(schema: schema, isStoredInMemoryOnly: false)
        let container: ModelContainer
        do {
            container = try ModelContainer(for: schema, configurations: [config])
        } catch {
            fatalError("Failed to initialize SwiftData ModelContainer: \(error)")
        }
        self.modelContainer = container

        let settings = SettingsStore()
        let notifications = NotificationManager.shared
        notifications.configure()

        let store = CadenceStore(
            modelContext: container.mainContext,
            settings: settings,
            notificationManager: notifications
        )
        let snapshotStore = SyncSnapshotStore(
            modelContext: container.mainContext,
            settings: settings,
            notificationManager: notifications
        )
        let coordinator = SyncCoordinator(
            store: store,
            settings: settings,
            snapshotStore: snapshotStore
        )

        notifications.onLogFromNotification = { uuid in
            Task { @MainActor in
                _ = store.logRoutine(routineSyncUuid: uuid)
            }
        }
        notifications.onSnoozeFromNotification = { uuid in
            Task { @MainActor in
                store.snoozeRoutine(uuid)
            }
        }

        _settingsStore = State(initialValue: settings)
        _cadenceStore = State(initialValue: store)
        _syncCoordinator = State(initialValue: coordinator)
    }

    var body: some Scene {
        WindowGroup {
            Group {
                if settingsStore.hasCompletedOnboarding && !cadenceStore.profiles.isEmpty {
                    MainTabView(store: cadenceStore, coordinator: syncCoordinator)
                } else {
                    OnboardingView(store: cadenceStore)
                }
            }
            .preferredColorScheme(preferredScheme)
            .modifier(CadenceMotionProvider(style: settingsStore.animationStyle))
            .onOpenURL { url in
#if canImport(GoogleSignIn)
                _ = GIDSignIn.sharedInstance.handle(url)
#endif
            }
        }
        .modelContainer(modelContainer)
    }

    private var preferredScheme: ColorScheme? {
        switch settingsStore.themePreference {
        case .system: return nil
        case .light: return .light
        case .dark: return .dark
        }
    }
}
