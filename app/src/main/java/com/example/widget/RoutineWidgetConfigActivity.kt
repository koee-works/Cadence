package com.example.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import com.example.CadenceApplication
import com.example.ui.theme.CadenceTheme
import com.example.ui.util.RoutineIcons
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Picks the routine a one-routine widget shows. Opens when the widget is added, and again when
 * you long-press it and choose to reconfigure (or tap a widget whose routine was removed).
 */
class RoutineWidgetConfigActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appWidgetId = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // Backing out leaves the widget unplaced, as Android expects.
        setResult(Activity.RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val app = application as CadenceApplication

        setContent {
            val settings by app.settingsDataStore.settingsFlow.collectAsState(initial = null)
            // Active profile first, then the others, each group in name order.
            val groups by remember {
                combine(app.repository.observeAllProfiles(), app.repository.observeAllRoutinesWithTags(), app.settingsDataStore.settingsFlow) { profiles, routines, s ->
                    profiles.sortedBy { if (it.id == s.activeProfileId) 0 else 1 }.mapNotNull { p ->
                        val list = routines.map { it.routine }.filter { it.profileId == p.id }.sortedBy { it.name.lowercase() }
                        if (list.isEmpty()) null else p.name to list
                    }
                }
            }.collectAsState(initial = emptyList())
            val scope = rememberCoroutineScope()

            CadenceTheme(
                themePreference = settings?.themePreference ?: com.example.ui.theme.ThemePreference.SYSTEM,
                dynamicColor = settings?.useDynamicColor ?: false,
            ) {
                Scaffold(topBar = { TopAppBar(title = { Text("Choose a Routine") }) }) { padding ->
                    if (groups.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) {
                            Text("No routines yet. Add one in Cadence first.", style = MaterialTheme.typography.bodyLarge)
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            groups.forEach { (profileName, routines) ->
                                item(key = "h_$profileName") {
                                    Text(
                                        profileName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 8.dp),
                                    )
                                }
                                items(routines, key = { it.id }) { r ->
                                    val accent = Color(r.colorArgb.toULong())
                                    Surface(
                                        onClick = {
                                            scope.launch {
                                                val glanceId = GlanceAppWidgetManager(this@RoutineWidgetConfigActivity).getGlanceIdBy(appWidgetId)
                                                updateAppWidgetState(this@RoutineWidgetConfigActivity, PreferencesGlanceStateDefinition, glanceId) { prefs ->
                                                    prefs.toMutablePreferences().apply { this[WidgetRoutineIdKey] = r.id }
                                                }
                                                RoutineWidget().update(this@RoutineWidgetConfigActivity, glanceId)
                                                CadenceWidgets.requestUpdate(this@RoutineWidgetConfigActivity)
                                                setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
                                                finish()
                                            }
                                        },
                                        shape = MaterialTheme.shapes.large,
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        modifier = Modifier.fillMaxWidth().semantics { role = Role.Button },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Surface(shape = CircleShape, color = accent.copy(alpha = 0.18f), modifier = Modifier.size(36.dp)) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(RoutineIcons.resolve(r.iconKey), contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                                                }
                                            }
                                            Text(
                                                r.name,
                                                style = MaterialTheme.typography.titleMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
