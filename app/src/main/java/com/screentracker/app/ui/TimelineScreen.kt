package com.screentracker.app.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.screentracker.data.Settings
import com.screentracker.usage.ScreenTracker
import java.time.LocalDate

private const val TOP_ROWS = 8
private const val DAY_MS = 24 * 3_600_000L

private data class TimelineRow(val packageName: String?, val label: String, val totalMs: Long, val ranges: List<Pair<Long, Long>>)

/** When each app was open through the day: one row per top app, plus "Other". */
@Composable
fun TimelineScreen(
    dayOffset: Long,
    onDayOffset: (Long) -> Unit,
    onOpenApp: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val tracker = remember { ScreenTracker.get(context) }
    val today by tracker.usage.today().collectAsStateWithLifecycle(initialValue = LocalDate.now())
    val day = today.minusDays(dayOffset)
    val usage by remember(day) { tracker.usage.dayUsage(day) }.collectAsStateWithLifecycle(initialValue = null)
    val sessions by remember(day) { tracker.usage.sessions(day) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val dayStartHour by tracker.settings.dayStartHour.collectAsStateWithLifecycle(initialValue = Settings.DEFAULT_DAY_START_HOUR)
    val boundary by tracker.usage.boundary.collectAsStateWithLifecycle(initialValue = null)
    val dayStart = boundary?.startOf(day) ?: return

    val apps = usage?.apps.orEmpty()
    val top = apps.take(TOP_ROWS).map { it.packageName }.toSet()
    val byPackage = sessions.groupBy { it.packageName }
    val rows = buildList {
        apps.take(TOP_ROWS).forEach { a ->
            add(TimelineRow(a.packageName, tracker.catalog.label(a.packageName), a.totalMs, byPackage[a.packageName].orEmpty().toRanges()))
        }
        val rest = sessions.filter { it.packageName !in top }
        if (rest.isNotEmpty()) add(TimelineRow(null, "Other apps", rest.sumOf { it.endMs - it.startMs }, rest.toRanges()))
    }

    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
        item {
            Text("Timeline", style = MaterialTheme.typography.headlineSmall)
            DayHeader(day, today, onPrevious = { onDayOffset(dayOffset + 1) }, onNext = { onDayOffset(dayOffset - 1) })
            Text("All apps", style = MaterialTheme.typography.titleSmall)
            TimelineBar(sessions.toRanges(), dayStart, MaterialTheme.colorScheme.primary)
            HourAxis(dayStartHour, step = 3)
            Spacer(Modifier.height(16.dp))
            if (rows.isEmpty()) Text("No app use recorded for this day.", style = MaterialTheme.typography.bodyMedium)
        }
        items(rows.withIndex().toList(), key = { it.value.packageName ?: "other" }) { (i, row) ->
            val colour = if (row.packageName == null) timelinePalette.last() else timelinePalette[i % (timelinePalette.size - 1)]
            Column(
                Modifier.fillMaxWidth()
                    .then(if (row.packageName != null) Modifier.clickable { onOpenApp(row.packageName) } else Modifier)
                    .padding(vertical = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val icon = row.packageName?.let { rememberAppIcon(tracker, it) }
                    if (icon != null) Image(icon, null, Modifier.size(20.dp)) else Spacer(Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(row.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(formatDuration(row.totalMs), style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(4.dp))
                TimelineBar(row.ranges, dayStart, colour)
            }
        }
        item { HourAxis(dayStartHour, step = 3) }
    }
}

/** A 24-hour strip with a mark for every period of use. */
@Composable
fun TimelineBar(ranges: List<Pair<Long, Long>>, dayStartMs: Long, colour: Color) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.fillMaxWidth().height(18.dp)) {
        drawRoundRect(track, Offset.Zero, size, CornerRadius(4f))
        for (h in 3 until 24 step 3) {
            val x = size.width * h / 24f
            drawLine(grid, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
        }
        ranges.forEach { (s, e) ->
            val x0 = size.width * ((s - dayStartMs).toFloat() / DAY_MS).coerceIn(0f, 1f)
            val x1 = size.width * ((e - dayStartMs).toFloat() / DAY_MS).coerceIn(0f, 1f)
            // At least 2 px so very short opens are still visible.
            drawRect(colour, Offset(x0, 0f), Size((x1 - x0).coerceAtLeast(2f), size.height))
        }
    }
}
