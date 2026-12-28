package com.example.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.example.CadenceApplication
import com.example.ui.util.TimeFormatters
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 24h Summary widget: today's log count, a 24-hour strip with each hour coloured by what was
 * logged in it (the current hour marked), and the latest logs. Opens the Summary tab.
 */
class DaySummaryWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = loadWidgetSnapshot(context)
        val settings = (context.applicationContext as CadenceApplication).settingsDataStore.settingsFlow.first()
        provideContent {
            CadenceWidgetTheme(settings.themePreference, settings.useDynamicColor) { SummaryContent(snapshot) }
        }
    }
}

class DaySummaryWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DaySummaryWidget()
}

@Composable
internal fun SummaryContent(s: WidgetSnapshot) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val nowHour = Instant.ofEpochMilli(s.nowMillis).atZone(zone).hour
    val hours = WidgetData.hourColors(s.todayLogs, zone)
    val date = Instant.ofEpochMilli(s.nowMillis).atZone(zone).format(DateTimeFormatter.ofPattern("EEE, MMM d"))
    // Room for the header and strip, then as many recent logs as fit (about 24dp each).
    val listRows = ((LocalSize.current.height.value - 112f) / 24f).toInt().coerceIn(0, 6)

    Column(
        modifier = GlanceModifier.fillMaxSize().appWidgetBackground()
            .background(GlanceTheme.colors.widgetBackground).cornerRadius(24.dp).padding(16.dp)
            .clickable(actionStartActivity(openSummaryIntent(context))),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = GlanceModifier.fillMaxWidth()) {
            Text(
                "Today",
                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium),
            )
            Text(
                "  ·  ${s.todayLogs.size} ${if (s.todayLogs.size == 1) "log" else "logs"}",
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 14.sp),
                modifier = GlanceModifier.defaultWeight(),
            )
            Text(date, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp))
        }
        Spacer(GlanceModifier.height(12.dp))

        // 24 hour cells; logged hours take the colour of their latest routine, the current
        // hour is taller, later hours are faint.
        Row(modifier = GlanceModifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.Bottom) {
            for (h in 0 until 24) {
                val color = hours[h]
                val fill = when {
                    color != null -> ColorProvider(routineColor(color))
                    h == nowHour -> GlanceTheme.colors.primary
                    h > nowHour -> GlanceTheme.colors.surfaceVariant
                    else -> GlanceTheme.colors.outline
                }
                Box(modifier = GlanceModifier.defaultWeight().fillMaxHeight().padding(horizontal = 1.dp), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        modifier = GlanceModifier.fillMaxWidth().height(if (h == nowHour) 28.dp else if (color != null) 20.dp else 8.dp)
                            .background(fill).cornerRadius(3.dp),
                    ) {}
                }
            }
        }
        Spacer(GlanceModifier.height(4.dp))
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            listOf(0, 6, 12, 18).forEach { h ->
                Text(
                    TimeFormatters.formatHourLabel(h, s.use24Hour),
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                    modifier = GlanceModifier.defaultWeight(),
                )
            }
        }

        if (listRows > 0) {
            Spacer(GlanceModifier.height(8.dp))
            if (s.todayLogs.isEmpty()) {
                Text(
                    "Nothing logged yet today.",
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 14.sp),
                )
            }
            s.todayLogs.take(listRows).forEach { log ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = GlanceModifier.fillMaxWidth().height(24.dp)) {
                    Box(modifier = GlanceModifier.size(8.dp).background(ColorProvider(routineColor(log.colorArgb))).cornerRadius(4.dp)) {}
                    Spacer(GlanceModifier.width(8.dp))
                    Text(
                        TimeFormatters.formatClockTime(log.atMillis, s.use24Hour),
                        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp, fontFamily = FontFamily.Monospace, textAlign = TextAlign.Start),
                        modifier = GlanceModifier.width(72.dp),
                    )
                    Text(
                        log.name,
                        maxLines = 1,
                        style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp),
                        modifier = GlanceModifier.defaultWeight(),
                    )
                }
            }
        }
    }
}
