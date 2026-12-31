package com.screentracker.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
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
 * widget_config). As many of the chosen top apps are listed as fit its size (see [WidgetFit]).
 */
class TodayWidget : GlanceAppWidget() {

    // The real size, so the number of apps can be worked out from it.
    override val sizeMode = SizeMode.Exact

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
                val data by produceState(initial) { updates.collect { value = load(tracker, it) } }
                val fit = WidgetFit.of(
                    heightDp = LocalSize.current.height.value,
                    fontScale = LocalContext.current.resources.configuration.fontScale,
                    wanted = if (data.config.layout.listsApps) data.top.size else 0,
                    unlocks = data.config.showUnlocks,
                    chart = data.config.layout == WidgetLayout.TOP_APPS_WITH_CHART,
                )
                Column(
                    modifier = GlanceModifier.fillMaxSize()
                        .background(GlanceTheme.colors.widgetBackground)
                        .cornerRadius(16.dp)
                        .padding(if (fit.compact) WidgetFit.COMPACT_PADDING.dp else WidgetFit.PADDING.dp)
                        .let { m -> if (launch != null) m.clickable(actionStartActivity(launch)) else m },
                ) {
                    WidgetContent(data, fit)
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
        suspend fun refreshAll(context: Context) = TodayWidget().updateAll(context)
    }
}

@Composable
private fun WidgetContent(d: WidgetData, fit: WidgetFit) {
    val c = d.config
    val muted = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp)

    if (c.layout == WidgetLayout.PINNED_APP && d.pinnedLabel != null) {
        val size = LocalSize.current
        val small = size.width < 170.dp || size.height < 100.dp
        Text(d.pinnedLabel, maxLines = 1, style = muted)
        Text(formatDuration(d.pinnedMs), style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 24.sp, fontWeight = FontWeight.Bold))
        if (c.showTotal && !small) Text("of ${formatDuration(d.totalMs)} today", style = muted)
        if (c.showUnlocks) Text("${d.unlocks} unlocks", style = muted)
        return
    }

    if (!fit.compact) Text("Today", style = muted)
    Text(
        formatDuration(d.totalMs),
        maxLines = 1,
        style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = if (fit.compact) 20.sp else 24.sp, fontWeight = FontWeight.Bold),
    )
    if (c.showUnlocks) Text("${d.unlocks} unlocks", maxLines = 1, style = muted)

    if (fit.showChart) {
        Spacer(GlanceModifier.height(WidgetFit.GAP.dp))
        HourlyBars(d.hourlyMinutes)
    }
    if (fit.rows == 0) return
    Spacer(GlanceModifier.height(if (fit.compact) WidgetFit.COMPACT_GAP.dp else WidgetFit.GAP.dp))
    val rowSize = if (fit.compact) 12.sp else 13.sp
    // In their own column: a Glance Column holds at most 10 children.
    Column(GlanceModifier.fillMaxWidth()) {
        d.top.take(fit.rows).forEach { (label, ms) ->
            Row(GlanceModifier.fillMaxWidth()) {
                Text(label, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = rowSize), modifier = GlanceModifier.defaultWeight().padding(end = 4.dp))
                Text(formatDuration(ms), maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = rowSize))
            }
        }
    }
}

private val WidgetLayout.listsApps: Boolean
    get() = this == WidgetLayout.TOP_APPS || this == WidgetLayout.TOP_APPS_WITH_CHART

/** 24 thin bars, scaled to the busiest hour. */
@Composable
private fun HourlyBars(minutes: FloatArray) {
    val max = (minutes.maxOrNull() ?: 0f).coerceAtLeast(1f)
    val chartHeight = WidgetFit.CHART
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
