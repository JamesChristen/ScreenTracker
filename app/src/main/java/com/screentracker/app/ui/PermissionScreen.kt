package com.screentracker.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.screentracker.usage.UsageAccess

@Composable
fun PermissionScreen() {
    val context = LocalContext.current
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.padding(32.dp), verticalArrangement = Arrangement.Center) {
            Text("Allow usage access", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(16.dp))
            Text(
                "Screen Tracker reads Android's record of which app was open and when. " +
                    "Nothing leaves your phone. Find Screen Tracker in the list and switch it on."
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = {
                runCatching { context.startActivity(UsageAccess.settingsIntent(context)) }
                    .onFailure { context.startActivity(UsageAccess.genericSettingsIntent()) }
            }) { Text("Open usage access settings") }
        }
    }
}
