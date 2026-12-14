package com.example

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CadenceDatabase
import com.example.data.local.CadenceTypeConverters
import com.example.data.local.entity.AlertQuality
import com.example.data.local.entity.RoutineEntity
import com.example.data.local.entity.ScheduleRuleType
import com.example.data.preferences.SettingsDataStore
import com.example.data.repository.CadenceRepository
import com.example.domain.engine.RoutineUrgency
import com.example.domain.model.FocusPack
import com.example.notifications.NotificationHelper
import com.example.notifications.ReminderScheduler
import com.example.ui.screens.RoutineEditorScreen
import com.example.ui.theme.CadenceTheme
import com.example.ui.viewmodel.CadenceUiState
import com.example.ui.viewmodel.RoutineItemUi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AlertQualityTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: CadenceDatabase
    private lateinit var repository: CadenceRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CadenceDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val settingsDataStore = SettingsDataStore(context)
        repository = CadenceRepository(
            profileDao = db.profileDao(),
            routineDao = db.routineDao(),
            tagDao = db.tagDao(),
            eventLogDao = db.eventLogDao(),
            settingsDataStore = settingsDataStore,
            reminderScheduler = ReminderScheduler(context),
        )
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun typeConverters_roundTripAndFallbackForAlertQuality() {
        val converters = CadenceTypeConverters()
        AlertQuality.entries.forEach { quality ->
            assertEquals(quality, converters.toAlertQuality(converters.fromAlertQuality(quality)))
        }
        assertEquals(AlertQuality.STANDARD_NOTIFICATION, converters.toAlertQuality("UNKNOWN_VALUE"))
    }

    @Test
    fun saveRoutine_persistsSelectedAlertQuality() = runTest {
        repository.completeOnboardingWithPacks(setOf(FocusPack.BABY_PARENTING))
        val activeProfileId = repository.observeAllProfiles().first().first().id

        val silentId = repository.saveRoutine(
            routine = RoutineEntity(
                profileId = activeProfileId,
                name = "Night Diaper Check",
                colorArgb = 0xFF2B5B4EL,
                ruleType = ScheduleRuleType.AFTER_COMPLETION,
                intervalMinutes = 180,
                alertQuality = AlertQuality.SILENT_NOTIFICATION,
            ),
            tagIds = emptyList(),
        )
        val alarmId = repository.saveRoutine(
            routine = RoutineEntity(
                profileId = activeProfileId,
                name = "Critical Meds",
                colorArgb = 0xFFD96B43L,
                ruleType = ScheduleRuleType.AFTER_COMPLETION,
                intervalMinutes = 240,
                alertQuality = AlertQuality.ALARM,
            ),
            tagIds = emptyList(),
        )

        assertEquals(AlertQuality.SILENT_NOTIFICATION, repository.getRoutineById(silentId)?.alertQuality)
        assertEquals(AlertQuality.ALARM, repository.getRoutineById(alarmId)?.alertQuality)
    }

    @Test
    fun notificationHelper_createsDistinctChannelsForAllAlertQualities() {
        NotificationHelper.ensureChannels(context)
        assertEquals(NotificationHelper.CHANNEL_SILENT, NotificationHelper.channelIdForQuality(AlertQuality.SILENT_NOTIFICATION))
        assertEquals(NotificationHelper.CHANNEL_REMINDERS, NotificationHelper.channelIdForQuality(AlertQuality.STANDARD_NOTIFICATION))
        assertEquals(NotificationHelper.CHANNEL_ALARMS, NotificationHelper.channelIdForQuality(AlertQuality.ALARM))

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java)
            val silent = manager.getNotificationChannel(NotificationHelper.CHANNEL_SILENT)
            val standard = manager.getNotificationChannel(NotificationHelper.CHANNEL_REMINDERS)
            val alarm = manager.getNotificationChannel(NotificationHelper.CHANNEL_ALARMS)

            assertNotNull(silent)
            assertNotNull(standard)
            assertNotNull(alarm)
            assertEquals(NotificationManager.IMPORTANCE_LOW, silent?.importance)
            assertEquals(NotificationManager.IMPORTANCE_HIGH, standard?.importance)
            assertEquals(NotificationManager.IMPORTANCE_HIGH, alarm?.importance)
        }
    }

    @Test
    fun manifest_declaresRequiredNotificationAndAlarmPermissions() {
        val packageInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS,
        )
        val requested = packageInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(requested.contains(Manifest.permission.POST_NOTIFICATIONS))
        assertTrue(requested.contains(Manifest.permission.RECEIVE_BOOT_COMPLETED))
        assertTrue(requested.contains(Manifest.permission.SCHEDULE_EXACT_ALARM))
        assertTrue(requested.contains(Manifest.permission.USE_FULL_SCREEN_INTENT))

        // Permission check helpers should execute cleanly across API levels
        NotificationHelper.hasNotificationPermission(context)
        NotificationHelper.canScheduleExactAlarms(context)
        NotificationHelper.canUseFullScreenIntent(context)
    }

    @Test
    fun routineEditor_alarmSelectionPersistsAcrossTickerProgressUpdates() {
        val routine = RoutineEntity(
            id = 42L,
            profileId = 1L,
            name = "Feeding",
            colorArgb = 0xFF2B5B4EL,
            ruleType = ScheduleRuleType.AFTER_COMPLETION,
            intervalMinutes = 180,
            reminderEnabled = true,
            alertQuality = AlertQuality.STANDARD_NOTIFICATION,
            nextDueAtMillis = 1_700_010_800_000L,
        )
        fun stateWithProgress(progress: Float, now: Long) = CadenceUiState(
            isLoading = false,
            nowMillis = now,
            routines = listOf(
                RoutineItemUi(
                    routine = routine,
                    tags = emptyList(),
                    dependsOnRoutine = null,
                    downstreamRoutines = emptyList(),
                    urgency = RoutineUrgency.ON_TRACK,
                    progressFraction = progress,
                    effectiveDueMillis = routine.nextDueAtMillis,
                    todayCount = 0,
                ),
            ),
        )

        var uiState by mutableStateOf(stateWithProgress(0.20f, 1_700_000_000_000L))
        var savedQuality: AlertQuality? = null

        composeTestRule.setContent {
            CadenceTheme {
                RoutineEditorScreen(
                    routineId = 42L,
                    uiState = uiState,
                    onBack = {},
                    onSaveRoutine = { _, _, _, _, _, _, _, _, _, _, _, _, alertQuality, _, _, _, _, _ ->
                        savedQuality = alertQuality
                    },
                    onCreateTag = { _, _, _ -> },
                )
            }
        }

        composeTestRule.onNodeWithTag("routine_editor_list")
            .performScrollToNode(hasTestTag("alert_quality_ALARM"))
        composeTestRule.onNodeWithTag("alert_quality_ALARM").performClick()
        composeTestRule.waitForIdle()

        // Simulate 1-second tickerFlow emission changing progressFraction & nowMillis
        uiState = stateWithProgress(0.21f, 1_700_000_001_000L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("save_routine_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals(AlertQuality.ALARM, savedQuality)
    }
}
