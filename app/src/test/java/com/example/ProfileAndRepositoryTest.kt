package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CadenceDatabase
import com.example.data.preferences.SettingsDataStore
import com.example.data.repository.CadenceRepository
import com.example.domain.model.FocusPack
import com.example.notifications.ReminderScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProfileAndRepositoryTest {

    private lateinit var context: Context
    private lateinit var db: CadenceDatabase
    private lateinit var settingsDataStore: SettingsDataStore
    private lateinit var repository: CadenceRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CadenceDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsDataStore = SettingsDataStore(context)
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
    fun onboardingWithMultiplePacks_createsSeparateProfileForEachPack() = runTest {
        repository.completeOnboardingWithPacks(
            setOf(FocusPack.BABY_PARENTING, FocusPack.WORK_FOCUS),
        )

        val profiles = repository.observeAllProfiles().first()
        assertEquals(2, profiles.size)
        assertEquals(FocusPack.BABY_PARENTING.title, profiles[0].name)
        assertEquals(FocusPack.WORK_FOCUS.title, profiles[1].name)

        val routinesProfile1 = db.routineDao().getRoutinesByProfileId(profiles[0].id)
        val routinesProfile2 = db.routineDao().getRoutinesByProfileId(profiles[1].id)
        assertTrue(routinesProfile1.isNotEmpty())
        assertTrue(routinesProfile2.isNotEmpty())
        assertNotEquals(routinesProfile1.first().name, routinesProfile2.first().name)

        // Templates must start fresh with no historic logs, lastLoggedAtMillis, or active timers
        val allLogs = repository.observeAllLogs().first()
        assertEquals(0, allLogs.size)
        assertTrue(routinesProfile1.all { it.lastLoggedAtMillis == null && it.nextDueAtMillis == null })
        assertTrue(routinesProfile2.all { it.lastLoggedAtMillis == null && it.nextDueAtMillis == null })

        // Logging a routine starts its timer and triggers any dependent tasks
        val diaper = routinesProfile1.first { it.name == "Diaper Change" }
        val triggered = repository.logRoutine(diaper.id)
        assertTrue(triggered.contains("Gentle Wipe & Rash Check"))
        assertTrue(db.routineDao().getRoutineById(diaper.id)?.nextDueAtMillis != null)

        val settings = settingsDataStore.settingsFlow.first()
        assertTrue(settings.hasCompletedOnboarding)
        assertEquals(profiles[0].id, settings.activeProfileId)
    }

    @Test
    fun deleteProfile_switchesFallbackAndPreservesOtherProfiles() = runTest {
        repository.completeOnboardingWithPacks(
            setOf(FocusPack.BABY_PARENTING, FocusPack.FITNESS_HEALTH),
        )

        val profiles = repository.observeAllProfiles().first()
        assertEquals(2, profiles.size)
        val firstId = profiles[0].id
        val secondId = profiles[1].id

        repository.deleteProfile(firstId)

        val remaining = repository.observeAllProfiles().first()
        assertEquals(1, remaining.size)
        assertEquals(secondId, remaining.first().id)

        val settings = settingsDataStore.settingsFlow.first()
        assertEquals(secondId, settings.activeProfileId)
    }

    @Test
    fun updateLogEntry_latestLog_adjustsActiveAndDownstreamTimersAndGaps() = runTest {
        repository.completeOnboardingWithPacks(setOf(FocusPack.BABY_PARENTING))
        val profile = repository.observeAllProfiles().first().first()
        val routines = db.routineDao().getRoutinesByProfileId(profile.id)
        val diaper = routines.first { it.name == "Diaper Change" }
        val wipe = routines.first { it.name == "Gentle Wipe & Rash Check" }

        val t1 = 1_700_000_000_000L
        val t2 = t1 + 120 * 60_000L // 2 hours after t1
        repository.logRoutine(diaper.id, note = "first", loggedAtMillis = t1)
        repository.logRoutine(diaper.id, note = "second", loggedAtMillis = t2)

        val logsBefore = db.eventLogDao().getLogsForRoutineAsc(diaper.id)
        assertEquals(2, logsBefore.size)
        val latestLog = logsBefore.last()
        assertEquals(120 * 60_000L, latestLog.elapsedSincePreviousMillis)

        // Move latest completion back by 45 minutes
        val newT2 = t2 - 45 * 60_000L
        val adjusted = repository.updateLogEntry(latestLog.id, newT2, "updated note")
        assertTrue(adjusted.contains(diaper.name))
        assertTrue(adjusted.contains(wipe.name))

        val updatedDiaper = db.routineDao().getRoutineById(diaper.id)!!
        assertEquals(newT2, updatedDiaper.lastLoggedAtMillis)
        assertEquals(newT2 + diaper.intervalMinutes * 60_000L, updatedDiaper.nextDueAtMillis)

        val updatedWipe = db.routineDao().getRoutineById(wipe.id)!!
        assertEquals(newT2 + wipe.dependencyDelayMinutes * 60_000L, updatedWipe.nextDueAtMillis)

        val logsAfter = db.eventLogDao().getLogsForRoutineAsc(diaper.id)
        assertEquals(75 * 60_000L, logsAfter.last().elapsedSincePreviousMillis)
        assertEquals("updated note", logsAfter.last().note)
    }

    @Test
    fun updateLogEntry_olderLog_recalculatesAdjacentGapsWithoutChangingActiveTimer() = runTest {
        repository.completeOnboardingWithPacks(setOf(FocusPack.BABY_PARENTING))
        val profile = repository.observeAllProfiles().first().first()
        val diaper = db.routineDao().getRoutinesByProfileId(profile.id).first { it.name == "Diaper Change" }

        val t1 = 1_700_000_000_000L
        val t2 = t1 + 90 * 60_000L
        repository.logRoutine(diaper.id, loggedAtMillis = t1)
        repository.logRoutine(diaper.id, loggedAtMillis = t2)

        val originalDue = db.routineDao().getRoutineById(diaper.id)!!.nextDueAtMillis
        val firstLog = db.eventLogDao().getLogsForRoutineAsc(diaper.id).first()

        // Move first log 15 minutes earlier; latest log stays at t2
        val adjusted = repository.updateLogEntry(firstLog.id, t1 - 15 * 60_000L, "earlier")
        assertTrue(adjusted.isEmpty())
        assertEquals(originalDue, db.routineDao().getRoutineById(diaper.id)!!.nextDueAtMillis)

        val logsAfter = db.eventLogDao().getLogsForRoutineAsc(diaper.id)
        assertEquals(null, logsAfter[0].elapsedSincePreviousMillis)
        assertEquals(105 * 60_000L, logsAfter[1].elapsedSincePreviousMillis)
    }
}
