package com.screentracker.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.screentracker.data.PolicyEntity
import com.screentracker.data.PolicyTarget
import com.screentracker.data.inForce
import com.screentracker.data.pending
import com.screentracker.enforcement.total.TotalLimit
import com.screentracker.policy.PolicyRepository
import com.screentracker.policy.formatLimit
import com.screentracker.usage.ScreenTracker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

/** The daily limit on all counted apps together, and pausing it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TotalLimitCard(tracker: ScreenTracker, serviceOn: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val policies = remember { PolicyRepository(tracker.db, tracker.settings) }
    val all by policies.all.collectAsStateWithLifecycle(initialValue = emptyList())
    val today by tracker.usage.today().collectAsStateWithLifecycle(initialValue = LocalDate.now())
    val pausedUntil by tracker.settings.totalLimitPausedUntilMs.collectAsStateWithLifecycle(initialValue = 0L)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(pausedUntil) {
        while (true) {
            now = System.currentTimeMillis()
            delay(15_000)
        }
    }
    var editing by remember { mutableStateOf(false) }

    val limit = all.inForce(PolicyTarget.TOTAL, PolicyEntity.TOTAL_ID, today.toString())?.dailyLimitMinutes
    val pending = all.pending(PolicyTarget.TOTAL, PolicyEntity.TOTAL_ID, today.toString())
    val paused = limit != null && now < pausedUntil

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Total screen time limit", style = MaterialTheme.typography.titleSmall)
            Text(
                "Pauses every counted app once you reach it. Excluded apps, calls, the clock and Settings keep working.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (limit != null) "${formatLimit(limit)} a day" else "No limit", style = MaterialTheme.typography.bodyLarge)
                    if (pending != null) {
                        Text(
                            pending.dailyLimitMinutes?.let { "${formatLimit(it)} from tomorrow" } ?: "Off from tomorrow",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                OutlinedButton(onClick = { editing = true }) { Text(if (limit != null) "Change" else "Set limit") }
            }
            if (limit != null && !serviceOn) {
                Text(
                    "Needs the accessibility service: see App limits below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (paused) {
                Text("Paused until ${formatTime(pausedUntil)}.", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { scope.launch { TotalLimit.resume(context) } }) { Text("Resume now") }
            } else if (limit != null) {
                FlowRow {
                    val gap = Modifier.padding(end = 8.dp)
                    OutlinedButton(onClick = { scope.launch { TotalLimit.pauseFor(context, 15) } }, modifier = gap) { Text("Pause 15 min") }
                    OutlinedButton(onClick = { scope.launch { TotalLimit.pauseFor(context, 60) } }, modifier = gap) { Text("Pause 1 hour") }
                    OutlinedButton(onClick = { scope.launch { TotalLimit.offForToday(context) } }) { Text("Off today") }
                }
            }
        }
    }

    if (editing) {
        TotalLimitDialog(
            current = limit,
            onDismiss = { editing = false },
            onSave = { minutes ->
                scope.launch { policies.setTotalLimit(minutes) }
                editing = false
            },
        )
    }
}

@Composable
private fun TotalLimitDialog(current: Int?, onDismiss: () -> Unit, onSave: (Int?) -> Unit) {
    var hours by remember { mutableStateOf(current?.let { "${it / 60}" }.orEmpty()) }
    var minutes by remember { mutableStateOf(current?.let { "${it % 60}" }.orEmpty()) }
    val total = (hours.toIntOrNull() ?: 0) * 60 + (minutes.toIntOrNull() ?: 0)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Total screen time limit") },
        text = {
            Column {
                Row {
                    NumberField("Hours", hours, Modifier.weight(1f).padding(end = 8.dp)) { hours = it }
                    NumberField("Minutes", minutes, Modifier.weight(1f)) { minutes = it }
                }
                Text(
                    "A lower limit applies now. Raising or removing it applies from tomorrow.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = total in 1..(24 * 60), onClick = { onSave(total) }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (current != null) TextButton(onClick = { onSave(null) }) { Text("Remove") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun NumberField(label: String, value: String, modifier: Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, { onChange(it.filter(Char::isDigit).take(4)) }, modifier, singleLine = true, label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}
