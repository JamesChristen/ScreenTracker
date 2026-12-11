package com.screentracker.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector

private enum class Tab(val label: String, val icon: ImageVector) {
    TODAY("Usage", Icons.Filled.BarChart),
    APPS("Apps", Icons.Filled.Apps),
    SETTINGS("Settings", Icons.Filled.Settings),
}

@Composable
fun MainScreen() {
    var tab by rememberSaveable { mutableStateOf(Tab.TODAY) }
    // Shared by the Usage and Timeline screens so both show the same day.
    var dayOffset by rememberSaveable { mutableStateOf(0L) }
    var timeline by rememberSaveable { mutableStateOf(false) }
    var detailPackage by rememberSaveable { mutableStateOf<String?>(null) }

    BackHandler(enabled = detailPackage != null || timeline || tab != Tab.TODAY) {
        when {
            detailPackage != null -> detailPackage = null
            timeline -> timeline = false
            else -> tab = Tab.TODAY
        }
    }

    Scaffold(
        bottomBar = {
            if (detailPackage == null) {
                NavigationBar {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = tab == t,
                            onClick = { tab = t; timeline = false },
                            icon = { Icon(t.icon, contentDescription = null) },
                            label = { Text(t.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        val m = Modifier.padding(padding)
        val openApp: (String) -> Unit = { detailPackage = it }
        when {
            detailPackage != null -> AppDetailScreen(detailPackage!!, dayOffset, onBack = { detailPackage = null }, modifier = m)
            tab == Tab.TODAY && timeline -> TimelineScreen(dayOffset, { dayOffset = it.coerceAtLeast(0) }, openApp, m)
            tab == Tab.TODAY -> UsageScreen(dayOffset, { dayOffset = it.coerceAtLeast(0) }, openApp, { timeline = true }, m)
            tab == Tab.APPS -> AppsScreen(onOpenApp = openApp, modifier = m)
            else -> SettingsScreen(m)
        }
    }
}
