package com.example

import android.os.Bundle
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.EventNote
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.sync.GoogleAuthHelper
import com.example.data.sync.SyncProvider
import com.example.notifications.NotificationHelper
import com.example.ui.components.ProfileManagerBottomSheet
import com.example.ui.screens.DailySummaryScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.RoutineDetailScreen
import com.example.ui.screens.RoutineEditorScreen
import com.example.ui.screens.RoutinesAndTagsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TagDetailScreen
import com.example.ui.theme.CadenceTheme
import com.example.ui.viewmodel.CadenceViewModel

object CadenceRoutes {
    const val ROUTE_DASHBOARD = "dashboard"
    const val ROUTE_ROUTINES = "routines"
    const val ROUTE_SUMMARY = "summary"
    const val ROUTE_SETTINGS = "settings"
    const val ROUTE_ROUTINE_DETAIL = "routine_detail/{routineId}"
    const val ROUTE_TAG_DETAIL = "tag_detail/{tagId}"
    const val ROUTE_ROUTINE_EDITOR = "routine_editor?routineId={routineId}"

    fun routineDetail(routineId: Long) = "routine_detail/$routineId"
    fun tagDetail(tagId: Long) = "tag_detail/$tagId"
    fun routineEditor(routineId: Long? = null): String =
        if (routineId != null) "routine_editor?routineId=$routineId" else "routine_editor"
}

private data class TopDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

private val TOP_DESTINATIONS = listOf(
    TopDestination(
        route = CadenceRoutes.ROUTE_DASHBOARD,
        labelRes = R.string.nav_dashboard,
        selectedIcon = Icons.Rounded.Home,
        unselectedIcon = Icons.Outlined.Home,
        testTag = "nav_dashboard",
    ),
    TopDestination(
        route = CadenceRoutes.ROUTE_ROUTINES,
        labelRes = R.string.nav_routines,
        selectedIcon = Icons.Rounded.Repeat,
        unselectedIcon = Icons.Outlined.Repeat,
        testTag = "nav_routines",
    ),
    TopDestination(
        route = CadenceRoutes.ROUTE_SUMMARY,
        labelRes = R.string.nav_summary,
        selectedIcon = Icons.Rounded.EventNote,
        unselectedIcon = Icons.Outlined.EventNote,
        testTag = "nav_summary",
    ),
    TopDestination(
        route = CadenceRoutes.ROUTE_SETTINGS,
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Rounded.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_settings",
    ),
)

/** Where a notification or widget tap asked to go. [seq] makes repeated taps distinct. */
data class LaunchRequest(val routineId: Long?, val openSummary: Boolean, val seq: Long = System.nanoTime())

class MainActivity : ComponentActivity() {
    // Set from the launching intent, and again from onNewIntent when Cadence is already open
    // (it's singleTop, so widget and notification taps arrive there instead of onCreate).
    private val launchRequest = mutableStateOf<LaunchRequest?>(null)

    private fun parseLaunch(intent: Intent?): LaunchRequest? {
        val routineId = intent?.getLongExtra(NotificationHelper.EXTRA_ROUTINE_ID, -1L)?.takeIf { it > 0L }
        val summary = intent?.getBooleanExtra(EXTRA_OPEN_SUMMARY, false) == true
        return if (routineId != null || summary) LaunchRequest(routineId, summary) else null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseLaunch(intent)?.let { launchRequest.value = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) launchRequest.value = parseLaunch(intent)

        setContent {
            val app = application as CadenceApplication
            val viewModel: CadenceViewModel = viewModel(
                factory = CadenceViewModel.Factory(
                    repository = app.repository,
                    settingsDataStore = app.settingsDataStore,
                    syncCoordinator = app.syncCoordinator,
                ),
            )
            CadenceApp(
                viewModel = viewModel,
                launchRequest = launchRequest.value,
                onLaunchHandled = { launchRequest.value = null },
            )
        }
    }

    companion object {
        /** Widget tap: open the Summary tab. */
        const val EXTRA_OPEN_SUMMARY = "extra_open_summary"
    }
}

@Composable
fun CadenceApp(
    viewModel: CadenceViewModel,
    launchRequest: LaunchRequest? = null,
    onLaunchHandled: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    var showProfileSheet by remember { mutableStateOf(false) }
    var startupSyncAttempted by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.isLoading, uiState.settings.syncProvider) {
        if (!uiState.isLoading && !startupSyncAttempted) {
            startupSyncAttempted = true
            if (uiState.settings.syncProvider == SyncProvider.GOOGLE_CLOUD) {
                GoogleAuthHelper.attemptAutoSignIn(
                    context = context,
                    credentialManager = credentialManager,
                    onAuthSuccess = {
                        if (uiState.settings.autoSyncEnabled) {
                            viewModel.syncNow()
                        }
                    },
                    onUnauthenticated = {},
                    scope = this,
                )
            }
        }
    }

    // Folder sync has no change notifications, so check the folder whenever the app returns.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) viewModel.syncFolderOnForeground()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(uiState.bannerMessage) {
        val msg = uiState.bannerMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.dismissBanner()
    }

    // A notification or widget asked to open a routine, or the Summary tab.
    LaunchedEffect(launchRequest) {
        val request = launchRequest ?: return@LaunchedEffect
        val routineId = request.routineId
        if (routineId != null) {
            viewModel.ensureProfileForRoutine(routineId)
            navController.navigate(CadenceRoutes.routineDetail(routineId)) { launchSingleTop = true }
        } else if (request.openSummary) {
            navController.navigate(CadenceRoutes.ROUTE_SUMMARY) { launchSingleTop = true }
        }
        onLaunchHandled()
    }

    CadenceTheme(
        themePreference = uiState.settings.themePreference,
        dynamicColor = uiState.settings.useDynamicColor,
        animationStyle = uiState.settings.animationStyle,
    ) {
        if (uiState.isLoading) {
            Surface(modifier = Modifier.fillMaxSize()) {}
            return@CadenceTheme
        }

        if (!uiState.settings.hasCompletedOnboarding) {
            OnboardingScreen(
                onComplete = viewModel::completeOnboarding,
            )
            return@CadenceTheme
        }

        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentDestination = navBackStackEntry?.destination
        val currentRoute = currentDestination?.route
        val isTopLevel = TOP_DESTINATIONS.any { it.route == currentRoute }

        fun navigateTopLevel(route: String) {
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 640.dp

            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                floatingActionButton = {
                    if (currentRoute == CadenceRoutes.ROUTE_DASHBOARD ||
                        currentRoute == CadenceRoutes.ROUTE_ROUTINES
                    ) {
                        ExtendedFloatingActionButton(
                            onClick = { navController.navigate(CadenceRoutes.routineEditor(null)) },
                            icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                            text = { Text(stringResource(R.string.action_add_routine)) },
                            shape = CircleShape,
                            modifier = Modifier.testTag("fab_new_routine"),
                        )
                    }
                },
                bottomBar = {
                    if (isTopLevel && !useNavigationRail) {
                        NavigationBar {
                            TOP_DESTINATIONS.forEach { dest ->
                                val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                                val label = stringResource(dest.labelRes)
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTopLevel(dest.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = label,
                                        )
                                    },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag(dest.testTag),
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        // Mark the system-bar space as used, so screens with their own top
                        // bar (detail, editor) don't add the status-bar gap a second time.
                        .consumeWindowInsets(innerPadding),
                ) {
                    if (isTopLevel && useNavigationRail) {
                        NavigationRail(modifier = Modifier.fillMaxHeight()) {
                            TOP_DESTINATIONS.forEach { dest ->
                                val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                                val label = stringResource(dest.labelRes)
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTopLevel(dest.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = label,
                                        )
                                    },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag(dest.testTag),
                                )
                            }
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = CadenceRoutes.ROUTE_DASHBOARD,
                        modifier = Modifier.weight(1f),
                    ) {
                        composable(CadenceRoutes.ROUTE_DASHBOARD) {
                            DashboardScreen(
                                uiState = uiState,
                                onSelectProfile = viewModel::switchProfile,
                                onOpenProfileManager = { showProfileSheet = true },
                                onSelectTagFilter = viewModel::selectDashboardTag,
                                onOpenRoutineDetail = { id ->
                                    navController.navigate(CadenceRoutes.routineDetail(id))
                                },
                                onOpenTagDetail = { id ->
                                    navController.navigate(CadenceRoutes.tagDetail(id))
                                },
                                onOpenRoutineEditor = {
                                    navController.navigate(CadenceRoutes.routineEditor(null))
                                },
                                onOpenSummaryTab = { navigateTopLevel(CadenceRoutes.ROUTE_SUMMARY) },
                                onOpenSettingsTab = { navigateTopLevel(CadenceRoutes.ROUTE_SETTINGS) },
                                onLogRoutine = viewModel::logRoutine,
                                onUpdateLogEntry = viewModel::updateLogEntry,
                                onSnoozeRoutine = { id -> viewModel.snoozeRoutine(id) },
                                onNotificationPermissionGranted = viewModel::onNotificationPermissionGranted,
                            )
                        }

                        composable(CadenceRoutes.ROUTE_ROUTINES) {
                            RoutinesAndTagsScreen(
                                uiState = uiState,
                                onOpenProfileManager = { showProfileSheet = true },
                                onOpenRoutineDetail = { id ->
                                    navController.navigate(CadenceRoutes.routineDetail(id))
                                },
                                onOpenRoutineEditor = { id ->
                                    navController.navigate(CadenceRoutes.routineEditor(id))
                                },
                                onToggleRoutineActive = viewModel::toggleRoutineActive,
                                onOpenTagDetail = { id ->
                                    navController.navigate(CadenceRoutes.tagDetail(id))
                                },
                                onSaveTag = viewModel::saveTag,
                                onDeleteTag = viewModel::deleteTag,
                            )
                        }

                        composable(CadenceRoutes.ROUTE_SUMMARY) {
                            DailySummaryScreen(
                                uiState = uiState,
                                onOpenProfileManager = { showProfileSheet = true },
                                onChangeDayOffset = viewModel::setSelectedDayOffset,
                                onOpenRoutineDetail = { id ->
                                    navController.navigate(CadenceRoutes.routineDetail(id))
                                },
                                onOpenTagDetail = { id ->
                                    navController.navigate(CadenceRoutes.tagDetail(id))
                                },
                                onUpdateLogEntry = viewModel::updateLogEntry,
                                onDeleteLog = viewModel::deleteLog,
                            )
                        }

                        composable(CadenceRoutes.ROUTE_SETTINGS) {
                            SettingsScreen(
                                uiState = uiState,
                                onSetThemePreference = viewModel::setThemePreference,
                                onSetUseDynamicColor = viewModel::setUseDynamicColor,
                                onSetNotificationsEnabled = viewModel::setNotificationsEnabled,
                                onSetDefaultLeadMinutes = viewModel::setDefaultLeadMinutes,
                                onSetDefaultSnoozeMinutes = viewModel::setDefaultSnoozeMinutes,
                                onSetQuietHoursEnabled = viewModel::setQuietHoursEnabled,
                                onSetQuietStartMinutes = viewModel::setQuietStartMinutes,
                                onSetQuietEndMinutes = viewModel::setQuietEndMinutes,
                                onSetUse24HourFormat = viewModel::setUse24HourFormat,
                                onSetShowSecondsInTimers = viewModel::setShowSecondsInTimers,
                                onSetAnimationStyle = viewModel::setAnimationStyle,
                                onOpenProfileManager = { showProfileSheet = true },
                                onOpenOnboarding = viewModel::reopenOnboarding,
                                onAddFocusPack = viewModel::addFocusPackAsProfile,
                                onNotificationPermissionGranted = viewModel::onNotificationPermissionGranted,
                                onSelectSyncProvider = viewModel::selectSyncProvider,
                                onSetAutoSyncEnabled = viewModel::setAutoSyncEnabled,
                                onSyncNow = viewModel::syncNow,
                                onGoogleSignedIn = viewModel::onGoogleSignedIn,
                                onGoogleAuthError = viewModel::onGoogleAuthError,
                                onSignOutGoogle = viewModel::signOutGoogle,
                                onTestDavConnection = viewModel::testDavConnection,
                                onClearDavTestState = viewModel::clearDavTestState,
                                onSaveDavConfigAndEnable = viewModel::saveDavConfigAndEnable,
                                onExportBackupToUri = viewModel::exportBackupToUri,
                                onLoadBackupPreviewFromUri = viewModel::loadBackupPreviewFromUri,
                                onSyncFolderPicked = viewModel::onSyncFolderPicked,
                                onConfirmRestoreBackup = viewModel::confirmRestoreBackup,
                                onDismissBackupPreview = viewModel::dismissBackupPreview,
                            )
                        }

                        composable(
                            route = CadenceRoutes.ROUTE_ROUTINE_DETAIL,
                            arguments = listOf(navArgument("routineId") { type = NavType.LongType }),
                        ) { entry ->
                            val routineId = entry.arguments?.getLong("routineId") ?: -1L
                            RoutineDetailScreen(
                                routineId = routineId,
                                uiState = uiState,
                                onBack = { navController.popBackStack() },
                                onEditRoutine = { id ->
                                    navController.navigate(CadenceRoutes.routineEditor(id))
                                },
                                onOpenRoutineDetail = { id ->
                                    navController.navigate(CadenceRoutes.routineDetail(id))
                                },
                                onOpenTagDetail = { id ->
                                    navController.navigate(CadenceRoutes.tagDetail(id))
                                },
                                onLogRoutine = viewModel::logRoutine,
                                onUpdateLogEntry = viewModel::updateLogEntry,
                                onResetSetTimesTally = viewModel::resetSetTimesTally,
                                onApplySuggestion = viewModel::applySuggestion,
                                onDismissSuggestion = viewModel::dismissSuggestion,
                                onShowSuggestionsAgain = viewModel::showSuggestionsAgain,
                                onSnoozeRoutine = { id -> viewModel.snoozeRoutine(id) },
                                onToggleActive = viewModel::toggleRoutineActive,
                                onDeleteRoutine = viewModel::deleteRoutine,
                            )
                        }

                        composable(
                            route = CadenceRoutes.ROUTE_TAG_DETAIL,
                            arguments = listOf(navArgument("tagId") { type = NavType.LongType }),
                        ) { entry ->
                            val tagId = entry.arguments?.getLong("tagId") ?: -1L
                            TagDetailScreen(
                                tagId = tagId,
                                uiState = uiState,
                                onBack = { navController.popBackStack() },
                                onOpenRoutineDetail = { id ->
                                    navController.navigate(CadenceRoutes.routineDetail(id))
                                },
                                onLogRoutine = viewModel::logRoutine,
                                onUpdateLogEntry = viewModel::updateLogEntry,
                                onSnoozeRoutine = { id -> viewModel.snoozeRoutine(id) },
                            )
                        }

                        composable(
                            route = CadenceRoutes.ROUTE_ROUTINE_EDITOR,
                            arguments = listOf(
                                navArgument("routineId") {
                                    type = NavType.LongType
                                    defaultValue = -1L
                                },
                            ),
                        ) { entry ->
                            val rawId = entry.arguments?.getLong("routineId") ?: -1L
                            RoutineEditorScreen(
                                routineId = rawId.takeIf { it > 0L },
                                uiState = uiState,
                                onBack = { navController.popBackStack() },
                                onSaveRoutine = viewModel::saveRoutine,
                                onCreateTag = { name, colorArgb, iconKey ->
                                    viewModel.saveTag(null, name, colorArgb, iconKey)
                                },
                            )
                        }
                    }
                }
            }

            if (showProfileSheet) {
                ProfileManagerBottomSheet(
                    profiles = uiState.profiles,
                    activeProfileId = uiState.activeProfile?.id,
                    isGoogleSignedIn = uiState.isGoogleSignedIn,
                    currentUserUid = uiState.currentUserUid,
                    onDismiss = { showProfileSheet = false },
                    onSelectProfile = viewModel::switchProfile,
                    onCreateProfile = viewModel::createProfile,
                    onUpdateProfile = viewModel::updateProfile,
                    onDeleteProfile = viewModel::deleteProfile,
                    onEnableProfileSharing = viewModel::enableProfileSharing,
                    onJoinSharedProfile = viewModel::joinSharedProfile,
                    onLeaveSharedProfile = viewModel::leaveSharedProfile,
                )
            }
        }
    }
}
