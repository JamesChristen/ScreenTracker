package com.screentracker.enforcement

import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import androidx.core.app.NotificationCompat
import com.screentracker.enforcement.total.NeverPaused
import com.screentracker.enforcement.total.TotalLimit
import com.screentracker.enforcement.winddown.WindDownController
import com.screentracker.policy.LimitChecker
import com.screentracker.policy.LimitStatus
import com.screentracker.usage.ImportWorker
import com.screentracker.usage.ScreenTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Watches which app is in front. If it, its group or total screen time is over the daily limit,
 * covers it with [BlockActivity].
 * Also hosts the wind-down screen filter ([WindDownController]), since an accessibility
 * overlay is the one way to dim the whole screen without the "display over other apps" permission.
 * While an app with a limit is open, schedules a check for the moment its time runs out,
 * and a warning notification 5 minutes before.
 */
class LimitAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var watchJob: Job? = null
    private var refreshJob: Job? = null
    @Volatile private var launchers: Set<String> = emptySet()
    /** The app in front; null after the screen goes off, so that the next window starts a new watch. */
    @Volatile private var foreground: String? = null
    private lateinit var checker: LimitChecker
    private lateinit var tracker: ScreenTracker
    private lateinit var neverPaused: NeverPaused
    private lateinit var power: PowerManager
    private var windDown: WindDownController? = null

    override fun onServiceConnected() {
        tracker = ScreenTracker.get(this)
        checker = LimitChecker(tracker.db, tracker.settings)
        neverPaused = NeverPaused(this, tracker.catalog)
        power = getSystemService(PowerManager::class.java)
        createChannel(this)
        scope.launch(Dispatchers.Main) { limitChanges().drop(1).collect { recheck() } }
        launchers = tracker.catalog.launchers()
        scope.launch(Dispatchers.Main) { broadcasts(Intent.ACTION_USER_PRESENT).collect { onUnlocked() } }
        ImportWorker.schedule(this, serviceOn = true)
        windDown = WindDownController(this, tracker.settings, scope).also { it.start() }
    }

    /**
     * Emits when something that decides what is over its limit changes. [watch] relies on this:
     * otherwise time left only falls as fast as the clock, so it can sleep until the next deadline.
     */
    private fun limitChanges(): Flow<List<Any>> = combine(
        tracker.db.policies().all(),
        tracker.db.apps().all(),
        tracker.db.groups().all(),
        combine(tracker.settings.dayStartHour, tracker.settings.hideSystemComponents, ::Pair),
        tracker.settings.totalLimitPausedUntilMs,
    ) { values -> values.toList() }.distinctUntilChanged()

    /** Checks the app in front again after a limit, exclusion or pause changed. */
    private fun recheck() {
        totalWarned = null
        val pkg = foreground ?: return
        if (pkg != packageName) startWatch(pkg)
    }

    /** Unlocking may land straight on the home screen: update the unlock count, and the day if it has changed. */
    private fun onUnlocked() {
        launchers = tracker.catalog.launchers()
        refreshSoon()
    }

    /** Updates the widget as it comes into view. The short wait lets Android log the app just left. */
    private fun refreshSoon() {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            delay(REFRESH_DELAY_MS)
            withContext(NonCancellable) {
                tracker.importer.importNow()
                tracker.notifyIfChanged()
            }
        }
    }

    private fun startWatch(pkg: String) {
        watchJob?.cancel()
        watchJob = scope.launch { watch(pkg) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) {
            // The wind-down overlay is ours too, but only our screens replace the app in front.
            if (event.className?.startsWith("com.screentracker.") != true) return
            // Our block screen or app is in front: whatever comes next must be checked again,
            // even if it is the app that was just blocked (e.g. reopened from Recents).
            foreground = pkg
            watchJob?.cancel()
            return
        }
        // The notification shade and the keyboard open over an app without replacing it, and the
        // app sends no event when they close, so its watch has to carry on.
        if (pkg == SYSTEM_UI || isKeyboard(pkg)) return
        if (pkg == foreground) {
            // Same app, new window. A blocked app can open a second screen over the block page
            // (Chrome's first-run screen does), so blocked apps are checked again.
            if (pkg in blocked && watchJob?.isActive != true) startWatch(pkg)
            return
        }
        foreground = pkg
        startWatch(pkg)
        if (pkg in launchers) refreshSoon()
    }

    private fun isKeyboard(pkg: String): Boolean =
        getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.packageName == pkg }

    /** Apps found over their limit; cleared when a check finds them allowed again (e.g. a new day). */
    private val blocked = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** The total limit and day last warned about, so switching apps doesn't repeat the warning. */
    @Volatile private var totalWarned: Pair<Long, Long>? = null

    private suspend fun watch(pkg: String) {
        // Most apps have no limit, and then there is no need to import usage. A new limit restarts this.
        if (!checker.isLimited(pkg)) {
            blocked -= pkg
            return
        }
        val includeTotal = pkg !in neverPaused
        var warned = false
        while (true) {
            if (!power.isInteractive) {
                // Time stops with the screen off. Unlocking brings the app's window back, which starts a new watch.
                foreground = null
                return
            }
            tracker.importer.importNow()
            val now = System.currentTimeMillis()
            val (status, totalPausedUntil) = checker.check(pkg, includeTotal, now)
            if (status?.isBlocked == true) {
                blocked += pkg
                block(status)
                return
            }
            blocked -= pkg
            val untilResume = totalPausedUntil?.let { it - now }
            if (status == null) {
                if (untilResume == null) return
                delay(untilResume.coerceIn(1_000, MAX_SLEEP_MS))
                continue
            }
            val remaining = status.remainingMs
            if (remaining <= WARNING_MS) {
                if (status.isTotal) {
                    warnTotal(status)
                } else if (!warned) {
                    warn(pkg, remaining)
                    warned = true
                }
            }
            // Sleep until the warning point, the limit or the end of a pause, whichever is next.
            val untilWarning = remaining - WARNING_MS
            val next = if (untilWarning > 0) untilWarning else remaining
            delay(minOf(next, untilResume ?: next).coerceIn(1_000, MAX_SLEEP_MS))
        }
    }

    private suspend fun warnTotal(status: LimitStatus) {
        val key = status.policy.id to TotalLimit.dayEndMs(this)
        if (totalWarned == key) return
        totalWarned = key
        TotalLimit.warn(this, status)
    }

    private suspend fun block(status: LimitStatus) {
        if (status.isTotal) TotalLimit.reached(this, status)
        startActivity(BlockActivity.intent(this, status))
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
        ImportWorker.schedule(this, serviceOn = false)
        super.onDestroy()
    }

    companion object {
        internal const val CHANNEL = "limits"
        private const val WARNING_MS = 5 * 60_000L
        private const val REFRESH_DELAY_MS = 1_000L
        private const val SYSTEM_UI = "com.android.systemui"

        /** A safety net only: also how soon a watch notices that the screen went off. */
        private const val MAX_SLEEP_MS = 5 * 60_000L

        internal fun createChannel(context: Context) =
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Limit warnings", NotificationManager.IMPORTANCE_HIGH)
            )
    }
}
