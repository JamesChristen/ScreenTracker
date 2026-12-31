package com.screentracker.enforcement.winddown

import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import com.screentracker.data.Settings
import com.screentracker.data.WindDownConfig
import com.screentracker.enforcement.R
import com.screentracker.enforcement.broadcasts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/**
 * Runs inside the accessibility service: shows or hides the overlay as the schedule, settings
 * and pauses change, and keeps an ongoing notification with pause actions while it applies.
 */
class WindDownController(
    private val service: AccessibilityService,
    private val settings: Settings,
    private val scope: CoroutineScope,
) {
    private val overlay = ScreenFilterOverlay(service)
    private val notifications = service.getSystemService(NotificationManager::class.java)
    private var job: Job? = null
    private var lastState: WindDownState? = null

    fun start() {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "Wind-down screen", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
        )
        job = scope.launch {
            // delay() stands still while the phone sleeps and doesn't follow clock changes, so start
            // again when the screen comes on or the time is set.
            val clock = service.broadcasts(Intent.ACTION_SCREEN_ON, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)
                .onStart { emit(Unit) }
            combine(settings.windDown, clock) { config, _ -> config }.collectLatest { config ->
                while (true) {
                    val now = System.currentTimeMillis()
                    val state = WindDown.state(config, now)
                    withContext(Dispatchers.Main) { apply(config, state) }
                    delay(untilNextChange(state, now) ?: break)
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        overlay.hide()
        notifications.cancel(NOTIFICATION_ID)
        requestTileUpdate(service)
    }

    private fun apply(config: WindDownConfig, state: WindDownState) {
        if (state is WindDownState.Active) overlay.show(config) else if (overlay.isShowing) overlay.hide()
        if (state != lastState) {
            when (state) {
                is WindDownState.Active, is WindDownState.Paused -> notify(state)
                else -> notifications.cancel(NOTIFICATION_ID)
            }
            lastState = state
            requestTileUpdate(service)
        }
    }

    /** Time to the next boundary (start, end or pause ending), or null if only a new setting changes it. */
    private fun untilNextChange(state: WindDownState, now: Long): Long? {
        val next = when (state) {
            is WindDownState.Active -> state.untilMs
            is WindDownState.Paused -> state.untilMs
            is WindDownState.Waiting -> state.startsAtMs
            WindDownState.Off -> return null
        }
        return (next - now + 500).coerceAtLeast(1_000)
    }

    private fun notify(state: WindDownState) {
        val ctx = service
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_wind_down)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openAppIntent(ctx))
        when (state) {
            is WindDownState.Active -> b
                .setContentTitle("Wind-down screen is on")
                .setContentText("Dimmed until ${time(state.untilMs)}")
                .addAction(0, "Pause 15 min", action(ctx, WindDownActionReceiver.PAUSE_15))
                .addAction(0, "Pause 1 hour", action(ctx, WindDownActionReceiver.PAUSE_60))
                .addAction(0, "Off tonight", action(ctx, WindDownActionReceiver.OFF_TONIGHT))
            is WindDownState.Paused -> b
                .setContentTitle("Wind-down screen paused")
                .setContentText("Back on at ${time(state.untilMs)}")
                .addAction(0, "Resume now", action(ctx, WindDownActionReceiver.RESUME))
            else -> return
        }
        runCatching { notifications.notify(NOTIFICATION_ID, b.build()) }
    }

    private fun time(ms: Long) = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms))

    companion object {
        private const val CHANNEL = "wind_down"
        private const val NOTIFICATION_ID = 4001

        private fun action(ctx: Context, what: String): PendingIntent =
            PendingIntent.getBroadcast(
                ctx, what.hashCode(),
                Intent(ctx, WindDownActionReceiver::class.java).setAction(what),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        private fun openAppIntent(ctx: Context): PendingIntent? =
            ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.let {
                PendingIntent.getActivity(ctx, 0, it, PendingIntent.FLAG_IMMUTABLE)
            }

        fun requestTileUpdate(ctx: Context) {
            runCatching { TileService.requestListeningState(ctx, ComponentName(ctx, WindDownTileService::class.java)) }
        }
    }
}
