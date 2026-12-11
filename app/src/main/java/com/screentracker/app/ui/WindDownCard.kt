package com.screentracker.app.ui

import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.screentracker.data.WindDownConfig
import com.screentracker.enforcement.winddown.WindDown
import com.screentracker.enforcement.winddown.WindDownState
import com.screentracker.usage.ScreenTracker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Scheduled dimming and warm tint ("wind-down screen"). */
@Composable
fun WindDownCard(tracker: ScreenTracker, serviceOn: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val config by tracker.settings.windDown.collectAsStateWithLifecycle(initialValue = WindDownConfig())
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            now = System.currentTimeMillis()
        }
    }
    val state = WindDown.state(config, now)
    fun update(change: (WindDownConfig) -> WindDownConfig) = scope.launch {
        tracker.settings.updateWindDown(change)
        now = System.currentTimeMillis()
    }
    fun pickTime(initial: Int, onPicked: (Int) -> Unit) {
        TimePickerDialog(context, { _, h, m -> onPicked(h * 60 + m) }, initial / 60, initial % 60, DateFormat.is24HourFormat(context)).show()
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Wind-down screen", style = MaterialTheme.typography.titleSmall)
                    Text("Dims the screen and makes it warmer between set times.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = config.enabled, onCheckedChange = { on -> update { it.copy(enabled = on, pausedUntilMs = 0L) } })
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("From", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { pickTime(config.startMinute) { m -> update { it.copy(startMinute = m) } } }) {
                    Text(WindDownConfig.formatMinute(config.startMinute))
                }
                Spacer(Modifier.width(12.dp))
                Text("to", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { pickTime(config.endMinute) { m -> update { it.copy(endMinute = m) } } }) {
                    Text(WindDownConfig.formatMinute(config.endMinute))
                }
            }

            PercentSlider("Dim", config.dimPercent, max = 80) { v -> update { it.copy(dimPercent = v) } }
            PercentSlider("Warm tint", config.warmthPercent, max = 100) { v -> update { it.copy(warmthPercent = v) } }

            Spacer(Modifier.height(4.dp))
            Text(
                when {
                    !serviceOn && config.enabled -> "Needs the accessibility service: switch on Screen Tracker in Accessibility settings (see App limits below)."
                    state is WindDownState.Active -> "On now, until ${formatTime(state.untilMs)}."
                    state is WindDownState.Paused -> "Paused until ${formatTime(state.untilMs)}."
                    state is WindDownState.Waiting -> "Starts at ${formatTime(state.startsAtMs)}."
                    config.enabled -> "Choose different start and end times."
                    else -> "Off."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (!serviceOn && config.enabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (state) {
                is WindDownState.Active -> Row {
                    OutlinedButton(onClick = { scope.launch { WindDown.pauseFor(tracker.settings, 15) } }) { Text("Pause 15 min") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { scope.launch { WindDown.offUntilEnd(tracker.settings) } }) { Text("Off tonight") }
                }
                is WindDownState.Paused -> OutlinedButton(onClick = { scope.launch { WindDown.resume(tracker.settings) } }) { Text("Resume now") }
                else -> Unit
            }
            Text(
                "Tip: add the Wind-down tile to Quick Settings to pause or resume it from anywhere.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun PercentSlider(label: String, value: Int, max: Int, onDone: (Int) -> Unit) {
    // Local while dragging; saved when the finger lifts (the overlay then updates if it is on).
    var current by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$label ${current.toInt()}%", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(110.dp))
        Slider(
            value = current,
            onValueChange = { current = it },
            onValueChangeFinished = { onDone(current.toInt()) },
            valueRange = 0f..max.toFloat(),
            modifier = Modifier.weight(1f),
        )
    }
}
