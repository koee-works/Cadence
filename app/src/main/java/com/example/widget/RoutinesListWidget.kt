package com.example.widget

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.example.CadenceApplication
import com.example.domain.engine.RoutineUrgency
import kotlinx.coroutines.flow.first

/**
 * Medium widget: the active profile's routines in Today order, each with its status and a Log
 * button. Tapping a row opens its details; the header opens Today. Scrolls when there are more.
 */
class RoutinesListWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = loadWidgetSnapshot(context)
        val settings = (context.applicationContext as CadenceApplication).settingsDataStore.settingsFlow.first()
        provideContent {
            CadenceWidgetTheme(settings.themePreference, settings.useDynamicColor) { ListContent(snapshot) }
        }
    }
}

class RoutinesListWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RoutinesListWidget()
}

@Composable
internal fun ListContent(s: WidgetSnapshot) {
    val context = LocalContext.current
    val due = s.routines.count { it.urgency == RoutineUrgency.OVERDUE || it.urgency == RoutineUrgency.DUE_SOON }
    Column(
        modifier = GlanceModifier.fillMaxSize().appWidgetBackground()
            .background(GlanceTheme.colors.widgetBackground).cornerRadius(24.dp).padding(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = GlanceModifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp)
                .clickable(actionStartActivity(openRoutineIntent(context, null))),
        ) {
            Text(
                "Today",
                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium),
            )
            if (s.profileName.isNotBlank()) {
                Text(
                    "  ·  ${s.profileName}",
                    maxLines = 1,
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 14.sp),
                    modifier = GlanceModifier.defaultWeight(),
                )
            } else {
                Spacer(GlanceModifier.defaultWeight())
            }
            if (due > 0) {
                Text(
                    "$due due",
                    style = TextStyle(color = GlanceTheme.colors.error, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                )
            }
        }
        if (s.routines.isEmpty()) {
            Box(
                modifier = GlanceModifier.fillMaxSize().clickable(actionStartActivity(openRoutineIntent(context, null))),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "No routines yet. Tap to add one in Cadence.",
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 14.sp),
                )
            }
        } else {
            LazyColumn {
                items(s.routines, itemId = { it.id }) { r -> RoutineRow(r, s) }
            }
        }
    }
}

@Composable
private fun RoutineRow(r: WidgetRoutine, s: WidgetSnapshot) {
    val context = LocalContext.current
    val accent = routineColor(r.colorArgb)
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = GlanceModifier.fillMaxWidth().background(GlanceTheme.colors.surface).cornerRadius(16.dp)
                .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                .clickable(actionStartActivity(openRoutineIntent(context, r.id))),
        ) {
            RoutineIconCircle(r, sizeDp = 32)
            Spacer(GlanceModifier.width(8.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    r.name,
                    maxLines = 1,
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                )
                Text(
                    WidgetData.statusLine(r, s.use24Hour),
                    maxLines = 1,
                    style = TextStyle(
                        color = if (r.urgency == RoutineUrgency.OVERDUE) GlanceTheme.colors.error else GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 12.sp,
                    ),
                )
            }
            if (r.urgency != RoutineUrgency.PAUSED) {
                Spacer(GlanceModifier.width(8.dp))
                IconButton(
                    icon = Icons.Rounded.Check,
                    description = "Log ${r.name}",
                    background = ColorProvider(accent),
                    tint = ColorProvider(readableOn(accent)),
                    onClick = actionRunCallback<LogRoutineAction>(logParams(r.id)),
                    modifier = GlanceModifier.width(48.dp),
                )
            }
        }
        Spacer(GlanceModifier.height(4.dp))
    }
}
