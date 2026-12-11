package com.screentracker.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.screentracker.data.WidgetConfigEntity
import com.screentracker.data.WidgetLayout
import com.screentracker.usage.ScreenTracker
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

/** Everything the widget shows. */
private data class WidgetData(
    val config: WidgetConfigEntity,
    val totalMs: Long,
    val unlocks: Int,
    val top: List<Pair<String, Long>>,
    val hourlyMinutes: FloatArray,
    val pinnedLabel: String?,
    val pinnedMs: Long,
)

/**
 * Home screen widget. What it shows is set per widget in [WidgetConfigActivity] (stored in
 * widget_config). Small sizes fall back to just the total.
 */
class TodayWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(setOf(SMALL, MEDIUM, TALL, LARGE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val tracker = ScreenTracker.get(context)
        val widgetId = runCatching { GlanceAppWidgetManager(context).getAppWidgetId(id) }.getOrDefault(0)
        val initial = load(tracker, tracker.db.widgetConfigs().get(widgetId) ?: WidgetConfigEntity(widgetId))
        // Glance keeps a widget's session alive for a while and update() only recomposes it, so the
        // content follows the stored config and today's usage instead of a snapshot taken here.
        val updates = combine(
            tracker.db.widgetConfigs().observe(widgetId),
            tracker.usage.dayUsage(tracker.usage.boundary.first().today()),
        ) { config, _ -> config ?: WidgetConfigEntity(widgetId) }
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)

        provideContent {
            GlanceTheme {
                Column(
                    modifier = GlanceModifier.fillMaxSize()
                        .background(GlanceTheme.colors.widgetBackground)
                        .cornerRadius(16.dp)
                        .padding(12.dp)
                        .let { m -> if (launch != null) m.clickable(actionStartActivity(launch)) else m },
                ) {
                    val data by produceState(initial) { updates.collect { value = load(tracker, it) } }
                    WidgetContent(data)
                }
            }
        }
    }

    private suspend fun load(tracker: ScreenTracker, config: WidgetConfigEntity): WidgetData {
        val boundary = tracker.usage.boundary.first()
        val today = boundary.today()
        val usage = tracker.usage.dayUsage(today).first()
        val sessions = tracker.usage.sessions(today).first()
        val from = boundary.startOf(today)
        val hourly = FloatArray(24).also { bins ->
            sessions.forEach { s ->
                val bin = ((s.startMs - from) / 3_600_000L).toInt()
                if (bin in 0..23) bins[bin] += (s.endMs - s.startMs) / 60_000f
            }
        }
        val pinned = config.pinnedPackage
        return WidgetData(
            config = config,
            totalMs = usage.totalMs,
            unlocks = usage.unlocks,
            top = usage.apps.take(config.topN.coerceIn(1, 5)).map { tracker.catalog.label(it.packageName) to it.totalMs },
            hourlyMinutes = hourly,
            pinnedLabel = pinned?.let { tracker.catalog.label(it) },
            pinnedMs = pinned?.let { tracker.db.sessions().totalForApp(from, boundary.endOf(today), it) } ?: 0L,
        )
    }

    companion object {
        private val SMALL = DpSize(110.dp, 110.dp)
        private val MEDIUM = DpSize(180.dp, 110.dp)
        private val TALL = DpSize(180.dp, 180.dp)
        private val LARGE = DpSize(250.dp, 200.dp)

        suspend fun refreshAll(context: Context) = TodayWidget().updateAll(context)
    }
}

@Composable
private fun WidgetContent(d: WidgetData) {
    val size = LocalSize.current
    val small = size.width < 170.dp || size.height < 100.dp
    val c = d.config
    val muted = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp)

    if (c.layout == WidgetLayout.PINNED_APP && d.pinnedLabel != null) {
        Text(d.pinnedLabel, maxLines = 1, style = muted)
        Text(formatDuration(d.pinnedMs), style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 24.sp, fontWeight = FontWeight.Bold))
        if (c.showTotal && !small) Text("of ${formatDuration(d.totalMs)} today", style = muted)
        if (c.showUnlocks) Text("${d.unlocks} unlocks", style = muted)
        return
    }

    Text("Today", style = muted)
    Text(formatDuration(d.totalMs), style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 24.sp, fontWeight = FontWeight.Bold))
    if (c.showUnlocks) Text("${d.unlocks} unlocks", style = muted)
    if (small || c.layout == WidgetLayout.TOTAL_ONLY) return

    if (c.layout == WidgetLayout.TOP_APPS_WITH_CHART && size.height >= 160.dp) {
        Spacer(GlanceModifier.height(6.dp))
        HourlyBars(d.hourlyMinutes)
    }
    Spacer(GlanceModifier.height(6.dp))
    d.top.forEach { (label, ms) ->
        Row(GlanceModifier.fillMaxWidth()) {
            Text(label, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp), modifier = GlanceModifier.defaultWeight())
            Text(formatDuration(ms), style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp))
        }
    }
}

/** 24 thin bars, scaled to the busiest hour. */
@Composable
private fun HourlyBars(minutes: FloatArray) {
    val max = (minutes.maxOrNull() ?: 0f).coerceAtLeast(1f)
    val chartHeight = 32
    // A Glance Row holds at most 10 children, so the 24 bars go in four groups of six.
    Row(GlanceModifier.fillMaxWidth().height(chartHeight.dp), verticalAlignment = Alignment.Bottom) {
        (0 until 4).forEach { group ->
            Row(GlanceModifier.defaultWeight().height(chartHeight.dp), verticalAlignment = Alignment.Bottom) {
                (group * 6 until group * 6 + 6).forEach { hour ->
                    val m = minutes[hour]
                    val h = (chartHeight * m / max).toInt().coerceAtLeast(2)
                    Box(GlanceModifier.defaultWeight().height(chartHeight.dp).padding(horizontal = 1.dp), contentAlignment = Alignment.BottomCenter) {
                        Box(
                            GlanceModifier.fillMaxWidth().height(h.dp).cornerRadius(2.dp)
                                .background(if (m > 0f) GlanceTheme.colors.primary else GlanceTheme.colors.surfaceVariant),
                        ) {}
                    }
                }
            }
        }
    }
}

class TodayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodayWidget()

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        val db = ScreenTracker.get(context).db
        // goAsync keeps the receiver alive while the rows are removed.
        val pending = goAsync()
        Thread {
            try {
                kotlinx.coroutines.runBlocking { appWidgetIds.forEach { db.widgetConfigs().delete(it) } }
            } finally {
                pending.finish()
            }
        }.start()
    }
}

fun formatDuration(ms: Long): String {
    val totalMin = ms / 60_000
    val h = totalMin / 60
    val m = totalMin % 60
    return when {
        h > 0 -> "${h}h ${m}m"
        totalMin > 0 -> "${m}m"
        else -> "<1m"
    }
}
