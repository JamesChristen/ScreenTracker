package com.screentracker.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.screentracker.data.HourUsageRow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val hhmm = DateTimeFormatter.ofPattern("HH:mm")

fun formatTime(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(hhmm)

fun formatOpens(opens: Int): String = if (opens == 1) "1 open" else "$opens opens"

/** Minutes of use in each of the 24 hours of the usage day (bin 0 starts at the day start hour). */
fun hourlyMinutes(rows: List<Pair<Long, Long>>, dayStartMs: Long): FloatArray {
    val minutes = FloatArray(24)
    rows.forEach { (start, end) ->
        // Stored sessions are split at clock hours, so each piece falls in a single bin.
        val bin = ((start - dayStartMs) / 3_600_000L).toInt()
        if (bin in 0..23) minutes[bin] += (end - start) / 60_000f
    }
    return minutes
}

fun List<HourUsageRow>.toRanges(): List<Pair<Long, Long>> = map { it.startMs to it.endMs }

/**
 * 24 bars, one per hour from the day start hour. Bars are scaled to the busiest hour so short days
 * are still readable; the busiest hour is named above the chart.
 */
@Composable
fun HourlyChart(minutes: FloatArray, dayStartHour: Int, colour: Color = MaterialTheme.colorScheme.primary) {
    val peakIndex = minutes.indices.maxByOrNull { minutes[it] } ?: 0
    val peak = minutes.getOrElse(peakIndex) { 0f }
    val scale = peak.coerceAtLeast(1f)
    val track = MaterialTheme.colorScheme.surfaceVariant
    Column {
        Text(
            if (peak > 0f) "Busiest hour ${"%02d:00".format((dayStartHour + peakIndex) % 24)} · ${formatDuration((peak * 60_000).toLong())}"
            else "No use yet",
            style = MaterialTheme.typography.bodySmall,
        )
        Canvas(Modifier.fillMaxWidth().height(96.dp)) {
            val slot = size.width / 24f
            val barW = slot * 0.7f
            minutes.forEachIndexed { i, m ->
                val h = size.height * (m / scale).coerceIn(0f, 1f)
                val x = i * slot + (slot - barW) / 2
                drawRoundRect(track, Offset(x, 0f), Size(barW, size.height), CornerRadius(3f))
                if (h > 0) drawRoundRect(colour, Offset(x, size.height - h), Size(barW, h.coerceAtLeast(2f)), CornerRadius(3f))
            }
        }
        HourAxis(dayStartHour, step = 6)
    }
}

/** Hour labels under a 24-hour chart that starts at [dayStartHour]. */
@Composable
fun HourAxis(dayStartHour: Int, step: Int) {
    Row(Modifier.fillMaxWidth()) {
        for (i in 0 until 24 step step) {
            Text(
                "%02d".format((dayStartHour + i) % 24),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * Seven daily totals as bars, oldest first, labelled with the weekday initial. Tapping a bar shows
 * that day's exact time underneath; tapping it again clears it.
 */
@Composable
fun WeekBars(days: List<Pair<LocalDate, Long>>, colour: Color = MaterialTheme.colorScheme.tertiary) {
    val max = (days.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(60_000L).toFloat()
    val track = MaterialTheme.colorScheme.surfaceVariant
    var selected by remember { mutableStateOf<LocalDate?>(null) }
    // Null as well when the chart has moved on to a week without the selected day.
    val shown = days.firstOrNull { it.first == selected }
    Column {
        Row(Modifier.fillMaxWidth()) {
            days.forEach { (day, ms) ->
                val isShown = day == shown?.first
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .selectable(selected = isShown) { selected = if (isShown) null else day }
                        .semantics { contentDescription = dayTotal(day, ms) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val barColour = if (shown == null || isShown) colour else colour.copy(alpha = 0.4f)
                    Canvas(Modifier.width(24.dp).height(64.dp)) {
                        drawRoundRect(track, Offset.Zero, size, CornerRadius(4f))
                        val h = size.height * ms / max
                        if (h > 0) drawRoundRect(barColour, Offset(0f, size.height - h), Size(size.width, h.coerceAtLeast(2f)), CornerRadius(4f))
                    }
                    Text(
                        day.dayOfWeek.name.take(1),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isShown) FontWeight.Bold else null,
                    )
                }
            }
        }
        Text(
            shown?.let { (day, ms) -> dayTotal(day, ms) } ?: "Tap a bar to see that day's time",
            style = if (shown != null) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
            color = if (shown != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 20.dp),
        )
    }
}

private val weekdayAndDate = DateTimeFormatter.ofPattern("EEE d MMM")

private fun dayTotal(day: LocalDate, ms: Long): String =
    "${day.format(weekdayAndDate)} · ${if (ms > 0) formatDuration(ms) else "no use"}"

/** Distinct colours for the timeline rows. */
val timelinePalette = listOf(
    Color(0xFF4F6BED), Color(0xFFE0663D), Color(0xFF2E9E6A), Color(0xFFB04FC4),
    Color(0xFFD4A21F), Color(0xFF2B9BB5), Color(0xFFD24C7A), Color(0xFF7A8A3A), Color(0xFF8A8A8A),
)
