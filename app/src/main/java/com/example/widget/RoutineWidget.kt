package com.example.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.example.CadenceApplication
import com.example.domain.engine.RoutineUrgency
import com.example.ui.util.RoutineIcons
import kotlinx.coroutines.flow.first

/** Which routine a one-routine widget shows (set by [RoutineWidgetConfigActivity]). */
val WidgetRoutineIdKey = longPreferencesKey("routine_id")

/**
 * Small widget: one routine you pick, with its status, a live countdown, and two icon buttons:
 * Log (logs it now) and Open (its details).
 */
class RoutineWidget : GlanceAppWidget() {
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, WIDE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = loadWidgetSnapshot(context)
        val settings = (context.applicationContext as CadenceApplication).settingsDataStore.settingsFlow.first()
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        provideContent {
            CadenceWidgetTheme(settings.themePreference, settings.useDynamicColor) {
                val routineId = currentState<Preferences>()[WidgetRoutineIdKey]
                val routine = routineId?.let { snapshot.routinesById[it] }
                val choose = actionStartActivity(chooseRoutineIntent(context, appWidgetId))
                when {
                    routineId == null -> EmptyWidget("Choose a routine", choose)
                    routine == null -> EmptyWidget("That routine was removed. Tap to choose another.", choose)
                    else -> RoutineContent(routine, snapshot)
                }
            }
        }
    }

    companion object {
        private val SMALL = DpSize(110.dp, 110.dp)
        private val WIDE = DpSize(200.dp, 110.dp)
    }
}

class RoutineWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RoutineWidget()
}

private fun chooseRoutineIntent(context: Context, appWidgetId: Int) =
    Intent(context, RoutineWidgetConfigActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
        putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        data = android.net.Uri.parse("cadence://widget/choose/$appWidgetId")
    }

@Composable
internal fun EmptyWidget(message: String, onTap: Action) {
    Box(
        modifier = GlanceModifier.fillMaxSize().appWidgetBackground()
            .background(GlanceTheme.colors.widgetBackground).cornerRadius(24.dp)
            .padding(16.dp).clickable(onTap),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            message,
            style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
        )
    }
}

@Composable
internal fun RoutineContent(r: WidgetRoutine, s: WidgetSnapshot) {
    val context = LocalContext.current
    val wide = LocalSize.current.width >= 200.dp
    val accent = routineColor(r.colorArgb)
    val open = actionStartActivity(openRoutineIntent(context, r.id))
    Column(
        modifier = GlanceModifier.fillMaxSize().appWidgetBackground()
            .background(GlanceTheme.colors.widgetBackground).cornerRadius(24.dp)
            .padding(12.dp).clickable(open),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = GlanceModifier.fillMaxWidth()) {
            RoutineIconCircle(r, sizeDp = 32)
            Spacer(GlanceModifier.width(8.dp))
            Text(
                r.name,
                maxLines = 1,
                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium),
            )
        }
        Spacer(GlanceModifier.defaultWeight())
        Text(
            WidgetData.statusLine(r, s.use24Hour),
            maxLines = 1,
            style = TextStyle(
                color = if (r.urgency == RoutineUrgency.OVERDUE) GlanceTheme.colors.error else GlanceTheme.colors.onSurfaceVariant,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            ),
        )
        r.dueMillis?.let { due ->
            AndroidRemoteViews(countdownViews(context, due, s.nowMillis, if (wide) 24f else 20f))
        }
        Spacer(GlanceModifier.height(8.dp))
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            if (r.urgency != RoutineUrgency.PAUSED) {
                IconButton(
                    icon = Icons.Rounded.Check,
                    description = "Log ${r.name}",
                    background = ColorProvider(accent),
                    tint = ColorProvider(readableOn(accent)),
                    onClick = actionRunCallback<LogRoutineAction>(logParams(r.id)),
                    modifier = GlanceModifier.defaultWeight(),
                )
                Spacer(GlanceModifier.width(8.dp))
            }
            IconButton(
                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                description = "Open ${r.name}",
                background = GlanceTheme.colors.secondaryContainer,
                tint = GlanceTheme.colors.onSecondaryContainer,
                onClick = open,
                modifier = GlanceModifier.defaultWeight(),
            )
        }
    }
}

/** The routine's icon in a circle of its colour. */
@Composable
fun RoutineIconCircle(r: WidgetRoutine, sizeDp: Int) {
    val context = LocalContext.current
    val accent = routineColor(r.colorArgb)
    Box(
        modifier = GlanceModifier.size(sizeDp.dp).background(ColorProvider(accent.copy(alpha = 0.18f)))
            .cornerRadius((sizeDp / 2).dp),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(WidgetIcons.bitmap(context, RoutineIcons.resolve(r.iconKey), sizeDp / 2, Color.White)),
            contentDescription = null,
            colorFilter = ColorFilter.tint(ColorProvider(accent)),
            modifier = GlanceModifier.size((sizeDp / 2).dp),
        )
    }
}

/** A 40dp-tall icon button (a 48dp target with the widget's padding). */
@Composable
fun IconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    background: ColorProvider,
    tint: ColorProvider,
    onClick: Action,
    modifier: GlanceModifier = GlanceModifier,
    heightDp: Int = 40,
) {
    val context = LocalContext.current
    Box(
        modifier = modifier.height(heightDp.dp).background(background).cornerRadius((heightDp / 2).dp).clickable(onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(WidgetIcons.bitmap(context, icon, 20, Color.White)),
            contentDescription = description,
            colorFilter = ColorFilter.tint(tint),
            modifier = GlanceModifier.size(20.dp),
        )
    }
}
