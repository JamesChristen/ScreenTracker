package com.screentracker.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.screentracker.data.Settings
import com.screentracker.data.ThemeMode
import com.screentracker.enforcement.AccessibilityEnforcer
import com.screentracker.usage.ScreenTracker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val tracker = remember { ScreenTracker.get(context) }
    val scope = rememberCoroutineScope()
    val dayStart by tracker.settings.dayStartHour.collectAsStateWithLifecycle(initialValue = Settings.DEFAULT_DAY_START_HOUR)
    var hourMenu by remember { mutableStateOf(false) }
    val theme by tracker.settings.themeMode.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
    val hideSystem by tracker.settings.hideSystemComponents.collectAsStateWithLifecycle(initialValue = true)

    var blockingOn by remember { mutableStateOf(AccessibilityEnforcer.isActive(context)) }
    val power = remember { context.getSystemService(PowerManager::class.java) }
    var batteryOk by remember { mutableStateOf(power.isIgnoringBatteryOptimizations(context.packageName)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        blockingOn = AccessibilityEnforcer.isActive(context)
        batteryOk = power.isIgnoringBatteryOptimizations(context.packageName)
    }
    // The service can also be switched on or off from Quick Settings shortcuts or adb while this
    // screen is open, so check again every couple of seconds.
    LaunchedEffect(Unit) {
        while (true) {
            delay(2_000)
            blockingOn = AccessibilityEnforcer.isActive(context)
        }
    }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(16.dp))

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Appearance", style = MaterialTheme.typography.titleSmall)
                Row {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = theme == mode,
                            onClick = { scope.launch { tracker.settings.setThemeMode(mode) } },
                            label = { Text(mode.label()) },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Counting", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text("Day starts at", style = MaterialTheme.typography.titleSmall)
                Text("Use after midnight counts towards the previous day until this hour.", style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { hourMenu = true }) { Text("%02d:00".format(dayStart)) }
                    DropdownMenu(expanded = hourMenu, onDismissRequest = { hourMenu = false }) {
                        (0..23).forEach { h ->
                            DropdownMenuItem(text = { Text("%02d:00".format(h)) }, onClick = {
                                scope.launch { tracker.settings.setDayStartHour(h) }
                                hourMenu = false
                            })
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Hide background system components", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Leaves out things with no app icon, like permission pop-ups and Google Play services sign-in sheets.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Switch(checked = hideSystem, onCheckedChange = { scope.launch { tracker.settings.setHideSystemComponents(it) } })
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        TotalLimitCard(tracker, serviceOn = blockingOn)
        Spacer(Modifier.height(12.dp))

        WindDownCard(tracker, serviceOn = blockingOn)
        Spacer(Modifier.height(12.dp))

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("App limits", style = MaterialTheme.typography.titleSmall)
                Text(
                    if (blockingOn) "Blocking is on." else "Blocking is off. Limits won't pause apps, and the wind-down screen can't dim, until you turn it on.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (!blockingOn) {
                    Text(
                        "1. Open App info, tap ⋮ and choose \"Allow restricted settings\".\n" +
                            "2. Open Accessibility, find Screen Tracker limits and wind-down and switch it on.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(onClick = { context.startActivity(AccessibilityEnforcer.appInfoIntent(context)) }) { Text("1. App info") }
                    OutlinedButton(onClick = { context.startActivity(AccessibilityEnforcer.accessibilitySettingsIntent()) }) { Text("2. Accessibility settings") }
                }
                if (Build.VERSION.SDK_INT >= 33) {
                    OutlinedButton(onClick = { notifications.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Allow limit warnings") }
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Background running", style = MaterialTheme.typography.titleSmall)
                Text(
                    if (batteryOk) "Battery optimisation is off for this app."
                    else "OnePlus and other phones may stop the app in the background. Set battery use to Unrestricted, " +
                        "and lock the app in the recent apps screen.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (!batteryOk) {
                    OutlinedButton(onClick = {
                        context.startActivity(
                            Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
                        )
                    }) { Text("Turn off battery optimisation") }
                }
            }
        }
    }
}
