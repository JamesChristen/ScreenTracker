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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.screentracker.data.PolicyEntity
import com.screentracker.data.PolicyTarget
import com.screentracker.data.Settings
import com.screentracker.data.inForce
import com.screentracker.policy.PolicyRepository
import com.screentracker.policy.formatLimit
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
    // Which apps to show: the ones that count, or the excluded ones on their own.
    var excluded by rememberSaveable { mutableStateOf(false) }
    val usage by remember(day, excluded) { tracker.usage.dayUsage(day, excluded) }.collectAsStateWithLifecycle(initialValue = null)
    val sessions by remember(day, excluded) { tracker.usage.sessions(day, excluded) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val week by remember(day, excluded) { tracker.usage.week(day, excluded) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val dayStartHour by tracker.settings.dayStartHour.collectAsStateWithLifecycle(initialValue = Settings.DEFAULT_DAY_START_HOUR)
    val boundary by tracker.usage.boundary.collectAsStateWithLifecycle(initialValue = null)
    val policies = remember { PolicyRepository(tracker.db, tracker.settings) }
    val allPolicies by policies.all.collectAsStateWithLifecycle(initialValue = emptyList())
    val totalLimit = allPolicies.inForce(PolicyTarget.TOTAL, PolicyEntity.TOTAL_ID, today.toString())?.dailyLimitMinutes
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
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    listOf("Screen time", "Excluded apps").forEachIndexed { i, label ->
                        SegmentedButton(
                            selected = excluded == (i == 1),
                            onClick = { excluded = i == 1 },
                            shape = SegmentedButtonDefaults.itemShape(i, 2),
                        ) { Text(label) }
                    }
                }
                val totalMs = usage?.totalMs ?: 0
                Text(formatDuration(totalMs), style = MaterialTheme.typography.displayMedium)
                if (excluded) {
                    Text("In apps left out of your screen time", style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text("${usage?.unlocks ?: 0} unlocks", style = MaterialTheme.typography.bodyMedium)
                    if (totalLimit != null && day == today) {
                        val left = totalLimit * 60_000L - totalMs
                        Text(
                            "Limit ${formatLimit(totalLimit)} · " + if (left > 0) "${formatDuration(left)} left" else "reached",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("By hour", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            // The timeline only covers counted apps.
                            if (!excluded) {
                                TextButton(onClick = onOpenTimeline) {
                                    Icon(Icons.Filled.Timeline, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Timeline")
                                }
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
                if (excluded && usage?.apps?.isEmpty() == true) {
                    Text("No excluded apps were used on this day. Choose which apps to exclude in the Apps tab.", style = MaterialTheme.typography.bodyMedium)
                }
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
