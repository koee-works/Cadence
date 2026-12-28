package com.example

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasContentDescription
import androidx.glance.testing.unit.hasText
import androidx.test.core.app.ApplicationProvider
import com.example.domain.engine.RoutineUrgency
import com.example.widget.ListContent
import com.example.widget.RoutineContent
import com.example.widget.SummaryContent
import com.example.widget.WidgetLog
import com.example.widget.WidgetRoutine
import com.example.widget.WidgetSnapshot
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Renders each widget's layout off-device and checks what it shows (no launcher needed). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WidgetRenderTest {
    private val now = System.currentTimeMillis()
    private val feeding = WidgetRoutine(1, "Feeding", "restaurant", 0xffc8643cL shl 32, RoutineUrgency.OVERDUE, now - 600_000, 3, null)
    private val vitamins = WidgetRoutine(2, "Vitamins", "medication", 0xff5b8c6eL shl 32, RoutineUrgency.ON_TRACK, now + 3_600_000, 0, null)
    private val paused = WidgetRoutine(3, "Bath", "bathtub", 0xff6a5acdL shl 32, RoutineUrgency.PAUSED, null, 0, null)
    private val snapshot = WidgetSnapshot(
        nowMillis = now,
        use24Hour = false,
        profileName = "Baby & Parenting",
        routines = listOf(feeding, vitamins, paused),
        routinesById = mapOf(1L to feeding, 2L to vitamins, 3L to paused),
        todayLogs = listOf(WidgetLog(now - 3_600_000, "Feeding", feeding.colorArgb), WidgetLog(now - 7_200_000, "Vitamins", vitamins.colorArgb)),
    )

    @Test fun oneRoutineShowsStatusAndBothButtons() = runGlanceAppWidgetUnitTest {
        setContext(ApplicationProvider.getApplicationContext())
        setAppWidgetSize(DpSize(110.dp, 110.dp))
        provideComposable { RoutineContent(feeding, snapshot) }
        onNode(hasText("Feeding")).assertExists()
        onNode(hasText("Overdue", substring = true)).assertExists()
        onNode(hasContentDescription("Log Feeding")).assertExists()
        onNode(hasContentDescription("Open Feeding")).assertExists()
    }

    @Test fun pausedRoutineHasNoLogButton() = runGlanceAppWidgetUnitTest {
        setContext(ApplicationProvider.getApplicationContext())
        setAppWidgetSize(DpSize(110.dp, 110.dp))
        provideComposable { RoutineContent(paused, snapshot) }
        onNode(hasText("Paused")).assertExists()
        onNode(hasContentDescription("Log Bath")).assertDoesNotExist()
        onNode(hasContentDescription("Open Bath")).assertExists()
    }

    @Test fun listShowsRoutinesInOrderWithLogButtons() = runGlanceAppWidgetUnitTest {
        setContext(ApplicationProvider.getApplicationContext())
        setAppWidgetSize(DpSize(250.dp, 180.dp))
        provideComposable { ListContent(snapshot) }
        onNode(hasText("Today")).assertExists()
        onNode(hasText("1 due")).assertExists()
        onNode(hasText("Vitamins")).assertExists()
        onNode(hasContentDescription("Log Feeding")).assertExists()
        onNode(hasContentDescription("Log Bath")).assertDoesNotExist()
    }

    @Test fun summaryShowsCountAndLatestLogs() = runGlanceAppWidgetUnitTest {
        setContext(ApplicationProvider.getApplicationContext())
        setAppWidgetSize(DpSize(250.dp, 180.dp))
        provideComposable { SummaryContent(snapshot) }
        onNode(hasText("  ·  2 logs")).assertExists()
        onNode(hasText("Vitamins")).assertExists()
    }
}
