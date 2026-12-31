package com.screentracker.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.screentracker.data.AppEntity
import com.screentracker.data.ThemeMode
import com.screentracker.data.WidgetConfigEntity
import com.screentracker.data.WidgetLayout
import com.screentracker.usage.ScreenTracker
import kotlinx.coroutines.launch

/** Opens when the widget is added (and from "Reconfigure" on Android 12+). Saves to widget_config. */
class WidgetConfigActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // Backing out of the first configuration cancels adding the widget.
        setResult(RESULT_CANCELED, resultIntent(widgetId))
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        enableEdgeToEdge()
        val tracker = ScreenTracker.get(this)
        setContent {
            val mode by tracker.settings.themeMode.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
            ConfigTheme(mode) {
                Surface(Modifier.fillMaxSize()) {
                    ConfigScreen(tracker, widgetId, onSaved = {
                        setResult(RESULT_OK, resultIntent(widgetId))
                        finish()
                    })
                }
            }
        }
    }

    private fun resultIntent(widgetId: Int) = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
}

private fun WidgetLayout.title() = when (this) {
    WidgetLayout.TOTAL_ONLY -> "Total only"
    WidgetLayout.TOP_APPS -> "Total and top apps"
    WidgetLayout.TOP_APPS_WITH_CHART -> "Total, hourly chart and top apps"
    WidgetLayout.PINNED_APP -> "One app"
}

private fun WidgetLayout.hint() = when (this) {
    WidgetLayout.TOTAL_ONLY -> "Today's screen time in large text."
    WidgetLayout.TOP_APPS -> "Your most-used apps today under the total, as many as fit."
    WidgetLayout.TOP_APPS_WITH_CHART -> "Adds 24 hourly bars when there is room for them above the apps."
    WidgetLayout.PINNED_APP -> "Time in one app you choose."
}

@Composable
private fun ConfigScreen(tracker: ScreenTracker, widgetId: Int, onSaved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf(WidgetConfigEntity(widgetId)) }
    var apps by remember { mutableStateOf(emptyList<AppEntity>()) }
    var appMenu by remember { mutableStateOf(false) }
    LaunchedEffect(widgetId) {
        tracker.db.widgetConfigs().get(widgetId)?.let { config = it }
        apps = tracker.catalog.launchableApps().filter { it.packageName != context.packageName }
    }

    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Widget options", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(16.dp))
        Text("Show", style = MaterialTheme.typography.titleSmall)
        WidgetLayout.entries.forEach { layout ->
            Row(
                Modifier.fillMaxWidth().selectable(selected = config.layout == layout, onClick = {
                    config = config.copy(layout = layout, showChart = layout == WidgetLayout.TOP_APPS_WITH_CHART)
                }).padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = config.layout == layout, onClick = null)
                Column(Modifier.padding(start = 12.dp)) {
                    Text(layout.title(), style = MaterialTheme.typography.bodyLarge)
                    Text(layout.hint(), style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        if (config.layout == WidgetLayout.TOP_APPS || config.layout == WidgetLayout.TOP_APPS_WITH_CHART) {
            Spacer(Modifier.height(12.dp))
            Text("Number of apps", style = MaterialTheme.typography.titleSmall)
            Row {
                (1..5).forEach { n ->
                    FilterChip(
                        selected = config.topN == n,
                        onClick = { config = config.copy(topN = n) },
                        label = { Text("$n") },
                        modifier = Modifier.padding(end = 8.dp),
                    )
                }
            }
        }

        if (config.layout == WidgetLayout.PINNED_APP) {
            Spacer(Modifier.height(12.dp))
            Text("App", style = MaterialTheme.typography.titleSmall)
            OutlinedButton(onClick = { appMenu = true }) {
                Text(config.pinnedPackage?.let { tracker.catalog.label(it) } ?: "Choose an app")
            }
            DropdownMenu(expanded = appMenu, onDismissRequest = { appMenu = false }) {
                apps.forEach { a ->
                    DropdownMenuItem(text = { Text(a.label) }, onClick = {
                        config = config.copy(pinnedPackage = a.packageName)
                        appMenu = false
                    })
                }
            }
            SwitchRow("Also show today's total", config.showTotal) { config = config.copy(showTotal = it) }
        }

        SwitchRow("Show unlocks", config.showUnlocks) { config = config.copy(showUnlocks = it) }

        Spacer(Modifier.height(24.dp))
        val canSave = config.layout != WidgetLayout.PINNED_APP || config.pinnedPackage != null
        Button(enabled = canSave, onClick = {
            scope.launch {
                tracker.db.widgetConfigs().upsert(config)
                val glanceId = GlanceAppWidgetManager(context).getGlanceIdBy(widgetId)
                TodayWidget().update(context, glanceId)
                onSaved()
            }
        }) { Text("Save") }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ConfigTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
