package com.example.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.glance.GlanceId
import androidx.glance.GlanceTheme
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.updateAll
import androidx.glance.material3.ColorProviders
import com.example.CadenceApplication
import com.example.MainActivity
import com.example.R
import com.example.data.local.entity.RoutineEntity
import com.example.notifications.NotificationHelper
import com.example.ui.theme.DarkColorScheme
import com.example.ui.theme.LightColorScheme
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Loads what the widgets draw, from the database and settings. */
suspend fun loadWidgetSnapshot(context: Context): WidgetSnapshot {
    val app = context.applicationContext as CadenceApplication
    val settings = app.settingsDataStore.settingsFlow.first()
    val routines: List<RoutineEntity> = app.repository.observeAllRoutinesWithTags().first().map { it.routine }
    val now = System.currentTimeMillis()
    val logs = app.repository.observeLogsInRange(now - 26 * 3_600_000L, now + 60_000L).first()
    val profileName = app.repository.observeAllProfiles().first()
        .firstOrNull { it.id == settings.activeProfileId }?.name.orEmpty()
    return WidgetData.build(routines, logs, settings.activeProfileId, profileName, settings.use24HourFormat, now)
}

/** Widget colours: Cadence's light and dark schemes, following the app's theme setting. */
@Composable
fun CadenceWidgetTheme(theme: ThemePreference, dynamic: Boolean, content: @Composable () -> Unit) {
    if (dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        // Wallpaper colours, like the app with Dynamic Color on.
        GlanceTheme(content = content)
        return
    }
    val colors = when (theme) {
        ThemePreference.LIGHT -> ColorProviders(light = LightColorScheme, dark = LightColorScheme)
        ThemePreference.DARK -> ColorProviders(light = DarkColorScheme, dark = DarkColorScheme)
        ThemePreference.SYSTEM -> ColorProviders(light = LightColorScheme, dark = DarkColorScheme)
    }
    GlanceTheme(colors = colors, content = content)
}

fun routineColor(argb: Long): Color = Color(argb.toULong())

/** Black or white, whichever reads better on [c]. */
fun readableOn(c: Color): Color {
    val l = c.luminance()
    return if (1.05f / (l + 0.05f) >= (l + 0.05f) / 0.05f) Color.White else Color.Black
}

/**
 * Draws a Compose [ImageVector] (the app's Material icons) into a bitmap a widget can show,
 * in one colour. Widgets can't render Compose vectors, and this keeps them identical to the app.
 */
object WidgetIcons {
    private val cache = HashMap<String, Bitmap>()

    fun bitmap(context: Context, vector: ImageVector, sizeDp: Int, color: Color): Bitmap {
        val px = (sizeDp * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        val key = "${vector.name}|$px|${color.toArgb()}"
        cache[key]?.let { return it }
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.scale(px / vector.viewportWidth, px / vector.viewportHeight)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.toArgb()
            style = Paint.Style.FILL
        }
        drawGroup(vector.root, canvas, paint)
        if (cache.size > 64) cache.clear()
        cache[key] = bmp
        return bmp
    }

    private fun drawGroup(group: VectorGroup, canvas: Canvas, paint: Paint) {
        canvas.save()
        canvas.translate(group.translationX + group.pivotX, group.translationY + group.pivotY)
        canvas.rotate(group.rotation)
        canvas.scale(group.scaleX, group.scaleY)
        canvas.translate(-group.pivotX, -group.pivotY)
        for (node in group) {
            when (node) {
                is VectorPath -> {
                    val path = PathParser().addPathNodes(node.pathData).toPath().asAndroidPath()
                    path.fillType = if (node.pathFillType == PathFillType.EvenOdd) {
                        android.graphics.Path.FillType.EVEN_ODD
                    } else {
                        android.graphics.Path.FillType.WINDING
                    }
                    canvas.drawPath(path, paint)
                }
                is VectorGroup -> drawGroup(node, canvas, paint)
            }
        }
        canvas.restore()
    }
}

/**
 * A live countdown (or, once overdue, a count up) that ticks on the home screen without the
 * app running: a RemoteViews Chronometer.
 */
fun countdownViews(context: Context, dueMillis: Long, nowMillis: Long, sizeSp: Float): RemoteViews {
    val views = RemoteViews(context.packageName, R.layout.widget_countdown)
    val base = SystemClock.elapsedRealtime() + (dueMillis - nowMillis)
    val overdue = dueMillis <= nowMillis
    views.setChronometer(R.id.widget_countdown, base, if (overdue) "+%s" else "%s", true)
    views.setChronometerCountDown(R.id.widget_countdown, !overdue)
    views.setTextViewTextSize(R.id.widget_countdown, android.util.TypedValue.COMPLEX_UNIT_SP, sizeSp)
    return views
}

/** Opens Cadence on a routine's details (or Today when [routineId] is null). */
fun openRoutineIntent(context: Context, routineId: Long?): Intent =
    Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        if (routineId != null) putExtra(NotificationHelper.EXTRA_ROUTINE_ID, routineId)
        // Distinct data so each widget's PendingIntent isn't merged with another's.
        data = android.net.Uri.parse("cadence://widget/routine/${routineId ?: "today"}")
    }

/** Opens Cadence on the Summary tab. */
fun openSummaryIntent(context: Context): Intent =
    Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        putExtra(MainActivity.EXTRA_OPEN_SUMMARY, true)
        data = android.net.Uri.parse("cadence://widget/summary")
    }

val RoutineIdKey = ActionParameters.Key<Long>("routineId")

fun logParams(routineId: Long) = actionParametersOf(RoutineIdKey to routineId)

/** The Log button: logs the routine now, like Log Now on a notification, then refreshes widgets. */
class LogRoutineAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[RoutineIdKey] ?: return
        val app = context.applicationContext as CadenceApplication
        app.repository.logRoutine(id)
        NotificationHelper.dismissNotification(context, id)
        CadenceWidgets.updateAll(context)
    }
}

object CadenceWidgets {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** True when at least one Cadence widget is on the home screen. */
    suspend fun anyPlaced(context: Context): Boolean {
        val m = GlanceAppWidgetManager(context)
        return m.getGlanceIds(RoutineWidget::class.java).isNotEmpty() ||
            m.getGlanceIds(RoutinesListWidget::class.java).isNotEmpty() ||
            m.getGlanceIds(DaySummaryWidget::class.java).isNotEmpty()
    }

    /** Redraws every Cadence widget, then sets the next timed refresh. */
    suspend fun updateAll(context: Context) {
        if (!anyPlaced(context)) return
        RoutineWidget().updateAll(context)
        RoutinesListWidget().updateAll(context)
        DaySummaryWidget().updateAll(context)
        scheduleNextRefresh(context, WidgetData.nextRefreshMillis(loadWidgetSnapshot(context)))
    }

    fun requestUpdate(context: Context) {
        val appContext = context.applicationContext
        scope.launch { updateAll(appContext) }
    }

    /**
     * Wakes the widgets when their text would change on its own: a routine falling due,
     * "due soon" starting, or midnight. Inexact is fine: the countdown itself ticks live.
     */
    private fun scheduleNextRefresh(context: Context, atMillis: Long) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context,
            REFRESH_REQUEST_CODE,
            Intent(context, WidgetRefreshReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        am.setAndAllowWhileIdle(AlarmManager.RTC, atMillis, pi)
    }

    private const val REFRESH_REQUEST_CODE = 7301
}

/** Timed refresh (see [CadenceWidgets.updateAll]). */
class WidgetRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                CadenceWidgets.updateAll(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }
}
