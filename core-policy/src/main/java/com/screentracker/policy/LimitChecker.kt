package com.screentracker.policy

import com.screentracker.data.PolicyEntity
import com.screentracker.data.PolicySource
import com.screentracker.data.PolicyTarget
import com.screentracker.data.ScreenTrackerDatabase
import com.screentracker.data.Settings
import com.screentracker.data.DayBoundary
import kotlinx.coroutines.flow.first

/** How much of a daily limit is left right now. */
data class LimitStatus(
    val packageName: String,
    val policy: PolicyEntity,
    val usedMs: Long,
    val limitMs: Long,
) {
    val remainingMs: Long get() = (limitMs - usedMs).coerceAtLeast(0)
    val isBlocked: Boolean get() = usedMs >= limitMs
    val isTotal: Boolean get() = policy.targetType == PolicyTarget.TOTAL
}

/** What applies to one app now. */
data class LimitCheck(
    /** The tightest limit in force, or null if none is. */
    val status: LimitStatus?,
    /** Set when the total limit would apply to this app but is paused: check again then. */
    val totalPausedUntilMs: Long? = null,
)

/**
 * Works out which apps are over their daily limit. Used by the enforcement service.
 * Includes the session that is open right now (not yet written to the database).
 */
class LimitChecker(private val db: ScreenTrackerDatabase, private val settings: Settings) {

    /**
     * True if any limit, paused or not, covers [packageName] today. Needs no usage figures, so it
     * can be asked before importing them.
     */
    suspend fun isLimited(packageName: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val day = DayBoundary(settings.dayStartHour.first()).today(nowMs)
        val policies = db.policies().activeOn(day.toString()).filter { it.dailyLimitMinutes != null }
        if (policies.isEmpty()) return false
        val group = db.apps().get(packageName)?.groupId?.toString()
        return policies.any {
            when (it.targetType) {
                PolicyTarget.APP -> it.targetId == packageName
                PolicyTarget.GROUP -> it.targetId == group
                PolicyTarget.TOTAL -> db.sessions().isInScope(packageName, settings.hideSystemComponents.first())
            }
        }
    }

    /**
     * The tightest limit affecting [packageName] today: its own, its group's or the total.
     * With [includeTotal] false the total limit is ignored, for apps it must never pause.
     */
    suspend fun check(
        packageName: String,
        includeTotal: Boolean = true,
        nowMs: Long = System.currentTimeMillis(),
    ): LimitCheck {
        val boundary = DayBoundary(settings.dayStartHour.first())
        val day = boundary.today(nowMs)
        val from = boundary.startOf(day)
        val policies = db.policies().activeOn(day.toString()).filter { it.dailyLimitMinutes != null }
        if (policies.isEmpty()) return LimitCheck(null)

        val app = db.apps().get(packageName)
        val relevant = policies.filter {
            (it.targetType == PolicyTarget.APP && it.targetId == packageName) ||
                (it.targetType == PolicyTarget.GROUP && app?.groupId != null && it.targetId == app.groupId.toString())
        }
        val hideSystem = settings.hideSystemComponents.first()
        val total = policies.firstOrNull { it.targetType == PolicyTarget.TOTAL }
            ?.takeIf { includeTotal && db.sessions().isInScope(packageName, hideSystem) }
        val pausedUntil = settings.totalLimitPausedUntilMs.first().takeIf { total != null && nowMs < it }

        val own = relevant.map { policy ->
            val packages = when (policy.targetType) {
                PolicyTarget.GROUP -> db.apps().all().first().filter { it.groupId.toString() == policy.targetId }.map { it.packageName }
                else -> listOf(packageName)
            }
            val used = packages.sumOf { db.sessions().totalForApp(from, nowMs, it) + ongoing(it, from, nowMs) }
            LimitStatus(packageName, policy, used, policy.dailyLimitMinutes!! * 60_000L)
        }
        val overall = if (total != null && pausedUntil == null) {
            LimitStatus(packageName, total, totalUsedMs(from, nowMs, hideSystem), total.dailyLimitMinutes!! * 60_000L)
        } else {
            null
        }
        // On a tie minBy keeps the first, so an app's own limit (which can't be paused) wins over the total.
        return LimitCheck((own + listOfNotNull(overall)).minByOrNull { it.remainingMs }, pausedUntil)
    }

    /** Time in all counted apps since [from]: the dashboard's total plus the open session. */
    private suspend fun totalUsedMs(from: Long, nowMs: Long, hideSystem: Boolean): Long {
        val stored = db.sessions().usageForDayOnce(from, nowMs, hideSystem).sumOf { it.totalMs }
        val open = db.ingestState().get()?.openPackage ?: return stored
        return if (db.sessions().isInScope(open, hideSystem)) stored + ongoing(open, from, nowMs) else stored
    }

    private suspend fun ongoing(pkg: String, from: Long, nowMs: Long): Long {
        val open = db.ingestState().get() ?: return 0
        val since = open.openSinceMs ?: return 0
        return if (open.openPackage == pkg) (nowMs - maxOf(since, from)).coerceAtLeast(0) else 0
    }
}

/** Writes limits. Lowering or adding a limit applies today; raising or removing waits until tomorrow. */
class PolicyRepository(private val db: ScreenTrackerDatabase, private val settings: Settings) {

    val all = db.policies().all()

    suspend fun setTotalLimit(minutes: Int?) = setDailyLimit(PolicyTarget.TOTAL, PolicyEntity.TOTAL_ID, minutes)

    suspend fun setDailyLimit(targetType: PolicyTarget, targetId: String, minutes: Int?) {
        val boundary = DayBoundary(settings.dayStartHour.first())
        val today = boundary.today()
        val current = db.policies().activeOn(today.toString())
            .firstOrNull { it.targetType == targetType && it.targetId == targetId }?.dailyLimitMinutes
        val stricter = minutes != null && (current == null || minutes < current)
        val effective = if (stricter) today else today.plusDays(1)
        db.policies().insert(
            PolicyEntity(
                targetType = targetType,
                targetId = targetId,
                dailyLimitMinutes = minutes,
                source = PolicySource.LOCAL,
                enabled = true,
                effectiveFromDay = effective.toString(),
            )
        )
    }
}

/** A limit as "3h", "2h 30m" or "45m". */
fun formatLimit(minutes: Int): String = when {
    minutes < 60 -> "${minutes}m"
    minutes % 60 == 0 -> "${minutes / 60}h"
    else -> "${minutes / 60}h ${minutes % 60}m"
}
