package com.screentracker.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.screentracker.app.ui.MainScreen
import com.screentracker.app.ui.PermissionScreen
import com.screentracker.app.ui.ScreenTrackerTheme
import com.screentracker.data.ThemeMode
import com.screentracker.usage.ScreenTracker
import com.screentracker.usage.UsageAccess

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val settings = ScreenTracker.get(this).settings
        setContent {
            val context = LocalContext.current
            val mode by settings.themeMode.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
            val dark = when (mode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            // Keep status and navigation bar icons readable when the theme differs from the system's.
            DisposableEffect(dark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            ScreenTrackerTheme(mode) {
                var granted by remember { mutableStateOf(UsageAccess.isGranted(context)) }
                // Re-check when coming back from the Settings screen.
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = UsageAccess.isGranted(context) }
                if (granted) MainScreen() else PermissionScreen()
            }
        }
    }
}
