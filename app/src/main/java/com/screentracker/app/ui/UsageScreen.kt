package com.screentracker.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.screentracker.data.Settings
import com.screentracker.usage.ScreenTracker
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsageScreen(
    dayOffset: Long,
    onDayOffset: (Long) -> Unit,
    onOpenApp: (String) -> Unit,
    onOpenTimeline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val tracker = remember { ScreenTracker.get(context) }
    val scope = rememberCoroutineScope()
    val today by tracker.usage.today().collectAsStateWithLifecycle(initialValue = LocalDate.now())
    val day = today.minusDays(dayOffset)
    val usage by remember(day) { tracker.usage.dayUsage(day) }.collectAsStateWithLifecycle(initialValue = null)
    val sessions by remember(day) { tracker.usage.sessions(day) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val week by remember(day) { tracker.usage.week(day) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val dayStartHour by tracker.settings.dayStartHour.collectAsStateWithLifecycle(initialValue = Settings.DEFAULT_DAY_START_HOUR)
    val boundary by tracker.usage.boundary.collectAsStateWithLifecycle(initialValue = null)
    var refreshing by remember { mutableStateOf(false) }

    suspend fun refresh() {
        refreshing = true
        tracker.refresh()
        tracker.catalog.syncKnownApps()
        refreshing = false
    }
    LaunchedEffect(Unit) { refresh() }

    PullToRefreshBox(isRefreshing = refreshing, onRefresh = { scope.launch { refresh() } }, modifier = modifier) {
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
            item {
                DayHeader(day, today, onPrevious = { onDayOffset(dayOffset + 1) }, onNext = { onDayOffset(dayOffset - 1) })
                Text(formatDuration(usage?.totalMs ?: 0), style = MaterialTheme.typography.displayMedium)
                Text("${usage?.unlocks ?: 0} unlocks", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(16.dp))
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("By hour", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = onOpenTimeline) {
                                Icon(Icons.Filled.Timeline, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Timeline")
                            }
                        }
                        val start = boundary?.startOf(day) ?: 0L
                        HourlyChart(hourlyMinutes(sessions.toRanges(), start), dayStartHour)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        val avg = if (week.isEmpty()) 0 else week.sumOf { it.totalMs } / week.size
                        Text("Last 7 days · average ${formatDuration(avg)}", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(8.dp))
                        WeekBars(week.map { it.day to it.totalMs })
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
            items(usage?.apps.orEmpty(), key = { it.packageName }) { row ->
                AppRow(tracker, row.packageName, row.totalMs, row.opens, usage?.totalMs ?: 1, onClick = { onOpenApp(row.packageName) })
                HorizontalDivider()
            }
        }
    }
}

@Composable
fun DayHeader(day: LocalDate, today: LocalDate, onPrevious: () -> Unit, onNext: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrevious) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous day") }
        Text(formatDay(day, today), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        IconButton(onClick = onNext, enabled = day < today) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next day")
        }
    }
}

@Composable
fun rememberAppIcon(tracker: ScreenTracker, pkg: String): ImageBitmap? =
    remember(pkg) { tracker.catalog.icon(pkg)?.toBitmap(96, 96)?.asImageBitmap() }

@Composable
private fun AppRow(tracker: ScreenTracker, pkg: String, totalMs: Long, opens: Int, dayTotal: Long, onClick: () -> Unit) {
    val icon = rememberAppIcon(tracker, pkg)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Image(icon, null, Modifier.size(36.dp)) else Spacer(Modifier.size(36.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(tracker.catalog.label(pkg), style = MaterialTheme.typography.bodyLarge)
            Text(formatOpens(opens), style = MaterialTheme.typography.bodySmall)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(formatDuration(totalMs), style = MaterialTheme.typography.bodyLarge)
            Text("${(totalMs * 100 / dayTotal.coerceAtLeast(1))}%", style = MaterialTheme.typography.bodySmall)
        }
    }
}
