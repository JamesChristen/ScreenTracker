package com.screentracker.enforcement

import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import androidx.core.app.NotificationCompat
import com.screentracker.enforcement.winddown.WindDownController
import com.screentracker.policy.LimitChecker
import com.screentracker.usage.ScreenTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Watches which app is in front. If it is over its daily limit, covers it with [BlockActivity].
 * Also hosts the wind-down screen filter ([WindDownController]), since an accessibility
 * overlay is the one way to dim the whole screen without the "display over other apps" permission.
 * While an app with a limit is open, schedules a check for the moment its time runs out,
 * and a warning notification 5 minutes before.
 */
class LimitAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var watchJob: Job? = null
    private var foreground: String? = null
    private lateinit var checker: LimitChecker
    private lateinit var tracker: ScreenTracker
    private var windDown: WindDownController? = null

    override fun onServiceConnected() {
        tracker = ScreenTracker.get(this)
        checker = LimitChecker(tracker.db, tracker.settings)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Limit warnings", NotificationManager.IMPORTANCE_HIGH)
        )
        windDown = WindDownController(this, tracker.settings, scope).also { it.start() }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) {
            // Our block screen or app is in front: whatever comes next must be checked again,
            // even if it is the app that was just blocked (e.g. reopened from Recents).
            foreground = pkg
            return
        }
        if (pkg == foreground) {
            // Same app, new window. A blocked app can open a second screen over the block page
            // (Chrome's first-run screen does), so blocked apps are checked again.
            if (pkg in blocked && watchJob?.isActive != true) watchJob = scope.launch { watch(pkg) }
            return
        }
        foreground = pkg
        watchJob?.cancel()
        watchJob = scope.launch { watch(pkg) }
    }

    /** Apps found over their limit; cleared when a check finds them allowed again (e.g. a new day). */
    private val blocked = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private suspend fun watch(pkg: String) {
        var warned = false
        while (true) {
            tracker.importer.importNow()
            val status = checker.statusFor(pkg)
            if (status == null) {
                blocked -= pkg
                return
            }
            if (status.isBlocked) {
                blocked += pkg
                block(pkg)
                return
            }
            blocked -= pkg
            val remaining = status.remainingMs
            if (!warned && remaining <= WARNING_MS) {
                warn(pkg, remaining)
                warned = true
            }
            // Sleep until the warning point or the limit, whichever is next, re-checking at least every minute.
            val untilWarning = remaining - WARNING_MS
            val next = if (!warned && untilWarning > 0) untilWarning else remaining
            delay(next.coerceIn(1_000, 60_000))
        }
    }

    private fun block(pkg: String) {
        startActivity(
            Intent(this, BlockActivity::class.java)
                .putExtra(BlockActivity.EXTRA_PACKAGE, pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        )
    }

    private fun warn(pkg: String, remainingMs: Long) {
        val minutes = (remainingMs / 60_000).coerceAtLeast(1)
        val label = tracker.catalog.label(pkg)
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("$label: $minutes min left today")
            .setContentText("It will be paused when your daily limit is reached.")
            .setAutoCancel(true)
            .build()
        runCatching { getSystemService(NotificationManager::class.java).notify(pkg.hashCode(), n) }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        windDown?.stop()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "limits"
        private const val WARNING_MS = 5 * 60_000L
    }
}
