package com.screentracker.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.screentracker.data.DayBoundary
import com.screentracker.data.HourUsageRow
import com.screentracker.usage.DayUsage
import com.screentracker.usage.ScreenTracker
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsageScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val tracker = remember { ScreenTracker.get(context) }
    val scope = rememberCoroutineScope()
    val today by tracker.usage.today().collectAsStateWithLifecycle(initialValue = LocalDate.now())
    var offset by rememberSaveable { mutableStateOf(0L) }
    val day = today.minusDays(offset)
    val usage by remember(day) { tracker.usage.dayUsage(day) }.collectAsStateWithLifecycle(initialValue = null)
    val sessions by remember(day) { tracker.usage.sessions(day) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val week by remember(day) { tracker.usage.week(day) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val boundary by tracker.usage.boundary.collectAsStateWithLifecycle(initialValue = DayBoundary(4))
    var refreshing by remember { mutableStateOf(false) }

    suspend fun refresh() {
        refreshing = true
        tracker.refresh()
        tracker.catalog.syncKnownApps()
        refreshing = false
    }
    LaunchedEffect(Unit) { refresh() }

    PullToRefreshBox(isRefreshing = refreshing, onRefresh = { scope.launch { refresh() } }, modifier = modifier) {
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { offset++ }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous day") }
                    Text(formatDay(day, today), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { if (offset > 0) offset-- }, enabled = offset > 0) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next day")
                    }
                }
                Text(formatDuration(usage?.totalMs ?: 0), style = MaterialTheme.typography.displayMedium)
                Text("${usage?.unlocks ?: 0} unlocks", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(16.dp))
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("By hour", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(8.dp))
                        HourlyChart(sessions, boundary.startOf(day))
                    }
                }
                Spacer(Modifier.height(12.dp))
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        val avg = if (week.isEmpty()) 0 else week.sumOf { it.totalMs } / week.size
                        Text("Last 7 days · average ${formatDuration(avg)}", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(8.dp))
                        WeekChart(week)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
            items(usage?.apps.orEmpty(), key = { it.packageName }) { row ->
                AppRow(tracker, row.packageName, row.totalMs, row.opens, usage?.totalMs ?: 1)
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun AppRow(tracker: ScreenTracker, pkg: String, totalMs: Long, opens: Int, dayTotal: Long) {
    val icon = remember(pkg) { tracker.catalog.icon(pkg)?.toBitmap(96, 96)?.asImageBitmap() }
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Image(icon, null, Modifier.size(36.dp)) else Spacer(Modifier.size(36.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(tracker.catalog.label(pkg), style = MaterialTheme.typography.bodyLarge)
            Text("$opens opens", style = MaterialTheme.typography.bodySmall)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(formatDuration(totalMs), style = MaterialTheme.typography.bodyLarge)
            Text("${(totalMs * 100 / dayTotal.coerceAtLeast(1))}%", style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Minutes of use in each of the 24 hours of the usage day (starting at the day start hour). */
@Composable
private fun HourlyChart(sessions: List<HourUsageRow>, dayStartMs: Long) {
    val minutes = FloatArray(24)
    sessions.forEach { s ->
        // Sessions are stored split at clock hours, so each one falls in a single bin.
        val bin = ((s.startMs - dayStartMs) / 3_600_000L).toInt()
        if (bin in 0..23) minutes[bin] += (s.endMs - s.startMs) / 60_000f
    }
    val colour = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(Modifier.fillMaxWidth().height(96.dp)) {
        val slot = size.width / 24f
        val barW = slot * 0.7f
        minutes.forEachIndexed { i, m ->
            val h = size.height * (m / 60f).coerceIn(0f, 1f)
            val x = i * slot + (slot - barW) / 2
            drawRoundRect(track, Offset(x, 0f), Size(barW, size.height), CornerRadius(3f))
            if (h > 0) drawRoundRect(colour, Offset(x, size.height - h), Size(barW, h), CornerRadius(3f))
        }
    }
}

@Composable
private fun WeekChart(week: List<DayUsage>) {
    val max = (week.maxOfOrNull { it.totalMs } ?: 0L).coerceAtLeast(60_000L).toFloat()
    val colour = MaterialTheme.colorScheme.tertiary
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        week.forEach { d ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.width(24.dp).height(64.dp)) {
                    val h = size.height * d.totalMs / max
                    drawRoundRect(colour, Offset(0f, size.height - h), Size(size.width, h), CornerRadius(4f))
                }
                Text(d.day.dayOfWeek.name.take(1), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
