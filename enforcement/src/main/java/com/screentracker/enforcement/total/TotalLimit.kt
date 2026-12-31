package com.screentracker.enforcement.total

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.screentracker.data.DayBoundary
import com.screentracker.enforcement.LimitAccessibilityService
import com.screentracker.policy.LimitStatus
import com.screentracker.policy.formatLimit
import com.screentracker.usage.ScreenTracker
import java.text.DateFormat
import java.util.Date

/**
 * Pausing the total screen time limit, and its one notification: a warning near the limit, then
 * "reached", then "paused". Each version offers the actions that make sense at that point.
 */
object TotalLimit {
    private const val NOTIFICATION_ID = 4101

    suspend fun pauseFor(context: Context, minutes: Int) =
        pauseUntil(context, System.currentTimeMillis() + minutes * 60_000L)

    /** Off until the usage day ends at the day start hour; the limit then applies to the new day. */
    suspend fun offForToday(context: Context) = pauseUntil(context, dayEndMs(context))

    suspend fun resume(context: Context) {
        ScreenTracker.get(context).settings.setTotalLimitPausedUntil(0L)
        notifications(context).cancel(NOTIFICATION_ID)
    }

    suspend fun dayEndMs(context: Context): Long {
        val boundary = DayBoundary(ScreenTracker.get(context).settings.dayStartHourNow())
        return boundary.endOf(boundary.today())
    }

    private suspend fun pauseUntil(context: Context, untilMs: Long) {
        ScreenTracker.get(context).settings.setTotalLimitPausedUntil(untilMs)
        show(
            context, "Screen time limit paused", "Back on at ${time(untilMs)}", untilMs,
            listOf("Resume now" to TotalLimitActionReceiver.RESUME),
        )
    }

    internal suspend fun warn(context: Context, status: LimitStatus) {
        val minutes = (status.remainingMs / 60_000).coerceAtLeast(1)
        show(
            context, "$minutes min of screen time left today",
            "Apps will be paused at your ${formatLimit(status.policy.dailyLimitMinutes!!)} limit.",
            dayEndMs(context), pauseActions,
        )
    }

    internal suspend fun reached(context: Context, status: LimitStatus) = show(
        context, "Screen time limit reached",
        "You've reached today's ${formatLimit(status.policy.dailyLimitMinutes!!)} limit.",
        dayEndMs(context), pauseActions,
    )

    private val pauseActions = listOf(
        "Pause 15 min" to TotalLimitActionReceiver.PAUSE_15,
        "Pause 1 hour" to TotalLimitActionReceiver.PAUSE_60,
        "Off today" to TotalLimitActionReceiver.OFF_TODAY,
    )

    /** Shows the notification until [untilMs], when what it says stops being true. */
    private fun show(context: Context, title: String, text: String, untilMs: Long, actions: List<Pair<String, String>>) {
        LimitAccessibilityService.createChannel(context)
        val b = NotificationCompat.Builder(context, LimitAccessibilityService.CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter((untilMs - System.currentTimeMillis()).coerceAtLeast(1_000))
        actions.forEach { (label, action) ->
            val intent = Intent(context, TotalLimitActionReceiver::class.java).setAction(action)
            b.addAction(
                0, label,
                PendingIntent.getBroadcast(
                    context, action.hashCode(), intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        }
        runCatching { notifications(context).notify(NOTIFICATION_ID, b.build()) }
    }

    fun time(ms: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms))

    private fun notifications(context: Context) = context.getSystemService(NotificationManager::class.java)
}
