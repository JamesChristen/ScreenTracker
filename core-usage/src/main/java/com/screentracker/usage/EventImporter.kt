package com.screentracker.usage

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import androidx.room.withTransaction
import com.screentracker.data.DayBoundary
import com.screentracker.data.IngestStateEntity
import com.screentracker.data.ScreenTrackerDatabase
import com.screentracker.data.SessionEntity
import com.screentracker.data.Settings
import com.screentracker.data.UnlockEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Copies Android's usage event log into our database as sessions and unlocks.
 *
 * Android keeps raw events for a limited, device-dependent time, so this runs often
 * (on returning home or unlocking, on app open, before limit checks, and in [ImportWorker] as a
 * fallback) and remembers where it stopped.
 */
class EventImporter(
    private val context: Context,
    private val db: ScreenTrackerDatabase,
    private val settings: Settings,
) {
    private val mutex = Mutex()

    /** Imports everything since the last run. Returns the number of sessions written. */
    suspend fun importNow(nowMs: Long = System.currentTimeMillis()): Int = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!UsageAccess.isGranted(context)) return@withContext 0
            val usm = context.getSystemService(UsageStatsManager::class.java)
            val deviceId = settings.deviceId()
            val state = db.ingestState().get()
                ?: IngestStateEntity(lastEventMs = nowMs - FIRST_RUN_LOOKBACK_MS, openPackage = null, openSinceMs = null)

            val result = SessionBuilder(state.openPackage, state.openSinceMs).apply {
                val events = usm.queryEvents(state.lastEventMs + 1, nowMs)
                val e = UsageEvents.Event()
                while (events.hasNextEvent()) {
                    events.getNextEvent(e)
                    accept(e.eventType, e.packageName, e.timeStamp)
                }
            }.finish()

            val sessions = result.sessions.flatMap { (pkg, start, end) ->
                DayBoundary.splitAtHours(start, end).mapIndexed { i, (s, en) ->
                    SessionEntity(deviceId = deviceId, packageName = pkg, startMs = s, endMs = en, isContinuation = i > 0)
                }
            }
            val unlocks = result.unlocks.map { UnlockEntity(deviceId = deviceId, atMs = it) }

            db.withTransaction {
                db.sessions().insertAll(sessions)
                db.unlocks().insertAll(unlocks)
                db.ingestState().set(
                    IngestStateEntity(
                        lastEventMs = result.lastEventMs ?: state.lastEventMs,
                        openPackage = result.openPackage,
                        openSinceMs = result.openSinceMs,
                    )
                )
            }
            sessions.size
        }
    }

    companion object {
        /** On first run, import as far back as Android is likely to still have events. */
        val FIRST_RUN_LOOKBACK_MS = TimeUnit.DAYS.toMillis(10)
    }
}

/**
 * Turns a stream of usage events into sessions. Pure logic, no Android calls, so it can be unit tested.
 *
 * Rules:
 * - A session opens on ACTIVITY_RESUMED and closes on ACTIVITY_PAUSED, screen off, lock, or shutdown.
 * - A pause followed by a resume of the same app within [MERGE_GAP_MS] is one session
 *   (moving between screens inside an app is not a new open).
 * - Sessions shorter than [MIN_SESSION_MS] are dropped.
 */
class SessionBuilder(openPackage: String?, openSinceMs: Long?) {
    data class Result(
        val sessions: List<Triple<String, Long, Long>>,
        val unlocks: List<Long>,
        val openPackage: String?,
        val openSinceMs: Long?,
        val lastEventMs: Long?,
    )

    private var current: String? = openPackage
    private var since: Long? = openSinceMs
    private var pausedAt: Long? = null
    private var lastEventMs: Long? = null
    private val sessions = mutableListOf<Triple<String, Long, Long>>()
    private val unlocks = mutableListOf<Long>()

    fun accept(type: Int, pkg: String?, t: Long) {
        lastEventMs = t
        when (type) {
            UsageEvents.Event.ACTIVITY_RESUMED -> {
                if (pkg == null) return
                val cur = current
                val paused = pausedAt
                when {
                    cur == pkg && (paused == null || t - paused <= MERGE_GAP_MS) -> pausedAt = null
                    else -> {
                        if (cur != null) close(paused ?: t)
                        current = pkg; since = t; pausedAt = null
                    }
                }
            }
            UsageEvents.Event.ACTIVITY_PAUSED -> if (pkg != null && pkg == current) pausedAt = t
            UsageEvents.Event.SCREEN_NON_INTERACTIVE,
            UsageEvents.Event.KEYGUARD_SHOWN,
            UsageEvents.Event.DEVICE_SHUTDOWN -> if (current != null) close(pausedAt ?: t)
            UsageEvents.Event.KEYGUARD_HIDDEN -> unlocks += t
        }
    }

    private fun close(end: Long) {
        val pkg = current ?: return
        val start = since ?: return
        if (end - start >= MIN_SESSION_MS) sessions += Triple(pkg, start, end)
        current = null; since = null; pausedAt = null
    }

    fun finish(): Result {
        // An app that was paused and never resumed has ended.
        pausedAt?.let { close(it) }
        return Result(sessions.toList(), unlocks.toList(), current, since, lastEventMs)
    }

    companion object {
        const val MERGE_GAP_MS = 2_000L
        const val MIN_SESSION_MS = 1_000L
    }
}
