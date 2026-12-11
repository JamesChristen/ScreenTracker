package com.screentracker.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.screentracker.data.AppEntity
import com.screentracker.data.DayBoundary
import com.screentracker.data.PolicyTarget
import com.screentracker.data.Settings
import com.screentracker.policy.PolicyRepository
import com.screentracker.usage.ScreenTracker
import kotlinx.coroutines.launch
import java.time.LocalDate

/** One app: its sessions for a day, the hourly pattern, the last 7 days, and its settings. */
@Composable
fun AppDetailScreen(packageName: String, initialDayOffset: Long, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val tracker = remember { ScreenTracker.get(context) }
    val policies = remember { PolicyRepository(tracker.db, tracker.settings) }
    val scope = rememberCoroutineScope()
    var dayOffset by rememberSaveable { mutableStateOf(initialDayOffset) }
    val today by tracker.usage.today().collectAsStateWithLifecycle(initialValue = LocalDate.now())
    val day = today.minusDays(dayOffset)
    val sessions by remember(packageName, day) { tracker.usage.appSessions(packageName, day) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val week by remember(packageName, day) { tracker.usage.appWeek(packageName, day) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val app by remember(packageName) { tracker.db.apps().observe(packageName) }.collectAsStateWithLifecycle(initialValue = null)
    val allPolicies by policies.all.collectAsStateWithLifecycle(initialValue = emptyList())
    val dayStartHour by tracker.settings.dayStartHour.collectAsStateWithLifecycle(initialValue = Settings.DEFAULT_DAY_START_HOUR)
    val boundary by tracker.usage.boundary.collectAsStateWithLifecycle(initialValue = null)
    var editLimit by remember { mutableStateOf(false) }

    val todayKey = today.toString()
    val limit = allPolicies
        .filter { it.targetType == PolicyTarget.APP && it.targetId == packageName && it.effectiveFromDay <= todayKey }
        .maxByOrNull { it.effectiveFromDay }?.dailyLimitMinutes
    val label = tracker.catalog.label(packageName)
    val icon = rememberAppIcon(tracker, packageName)
    val total = sessions.sumOf { it.durationMs }

    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                if (icon != null) Image(icon, null, Modifier.size(32.dp))
                Spacer(Modifier.width(12.dp))
                Text(label, style = MaterialTheme.typography.headlineSmall)
            }
            DayHeader(day, today, onPrevious = { dayOffset++ }, onNext = { if (dayOffset > 0) dayOffset-- })
            Text(formatDuration(total), style = MaterialTheme.typography.displaySmall)
            Text(formatOpens(sessions.size), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Exclude from screen time", style = MaterialTheme.typography.bodyLarge)
                            Text("Hides it from totals, charts and the widget.", style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = app?.excluded == true, onCheckedChange = { excluded ->
                            scope.launch {
                                val current = tracker.db.apps().get(packageName)
                                if (current == null) tracker.db.apps().upsert(AppEntity(packageName, label, excluded = excluded))
                                else tracker.db.apps().setExcluded(packageName, excluded)
                            }
                        })
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (limit != null) "Daily limit: $limit min" else "No daily limit",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(onClick = { editLimit = true }) { Text(if (limit != null) "Change" else "Set limit") }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("By hour", style = MaterialTheme.typography.titleSmall)
                    val start = boundary?.startOf(day) ?: 0L
                    val pieces = sessions.flatMap { DayBoundary.splitAtHours(it.startMs, it.endMs) }
                    HourlyChart(hourlyMinutes(pieces, start), dayStartHour)
                }
            }
            Spacer(Modifier.height(12.dp))
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    val avg = if (week.isEmpty()) 0 else week.sumOf { it.second } / week.size
                    Text("Last 7 days · average ${formatDuration(avg)}", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    WeekBars(week)
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("Sessions", style = MaterialTheme.typography.titleMedium)
            if (sessions.isEmpty()) Text("Not opened on this day.", style = MaterialTheme.typography.bodyMedium)
        }
        items(sessions.reversed(), key = { it.startMs }) { s ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text("${formatTime(s.startMs)} – ${formatTime(s.endMs)}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(formatDurationPrecise(s.durationMs), style = MaterialTheme.typography.bodyMedium)
            }
            HorizontalDivider()
        }
    }

    if (editLimit) {
        LimitDialog(
            current = limit,
            onDismiss = { editLimit = false },
            onSave = { minutes ->
                scope.launch { policies.setDailyLimit(PolicyTarget.APP, packageName, minutes) }
                editLimit = false
            },
        )
    }
}

/** Like [formatDuration] but shows seconds for short periods. */
fun formatDurationPrecise(ms: Long): String {
    val s = ms / 1000
    return when {
        s < 60 -> "${s}s"
        s < 3600 -> "${s / 60}m ${s % 60}s"
        else -> formatDuration(ms)
    }
}
