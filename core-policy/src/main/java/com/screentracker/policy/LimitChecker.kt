package com.screentracker.policy

import com.screentracker.data.PolicyEntity
import com.screentracker.data.PolicySource
import com.screentracker.data.PolicyTarget
import com.screentracker.data.ScreenTrackerDatabase
import com.screentracker.data.Settings
import com.screentracker.data.DayBoundary
import kotlinx.coroutines.flow.first

/** How much of a daily limit is left for one app right now. */
data class LimitStatus(
    val packageName: String,
    val policy: PolicyEntity,
    val usedMs: Long,
    val limitMs: Long,
) {
    val remainingMs: Long get() = (limitMs - usedMs).coerceAtLeast(0)
    val isBlocked: Boolean get() = usedMs >= limitMs
}

/**
 * Works out which apps are over their daily limit. Used by the enforcement service.
 * Includes the session that is open right now (not yet written to the database).
 */
class LimitChecker(private val db: ScreenTrackerDatabase, private val settings: Settings) {

    /** The tightest limit affecting [packageName] today, or null if it has none. */
    suspend fun statusFor(packageName: String, nowMs: Long = System.currentTimeMillis()): LimitStatus? {
        val boundary = DayBoundary(settings.dayStartHour.first())
        val day = boundary.today(nowMs)
        val from = boundary.startOf(day)
        val policies = db.policies().activeOn(day.toString()).filter { it.dailyLimitMinutes != null }
        if (policies.isEmpty()) return null

        val app = db.apps().get(packageName)
        val relevant = policies.filter {
            (it.targetType == PolicyTarget.APP && it.targetId == packageName) ||
                (it.targetType == PolicyTarget.GROUP && app?.groupId != null && it.targetId == app.groupId.toString())
        }
        if (relevant.isEmpty()) return null

        val open = db.ingestState().get()
        fun ongoing(pkg: String): Long =
            if (open?.openPackage == pkg && open.openSinceMs != null) nowMs - maxOf(open.openSinceMs!!, from) else 0

        return relevant.map { policy ->
            val packages = when (policy.targetType) {
                PolicyTarget.APP -> listOf(packageName)
                PolicyTarget.GROUP -> db.apps().all().first().filter { it.groupId.toString() == policy.targetId }.map { it.packageName }
            }
            val used = packages.sumOf { db.sessions().totalForApp(from, nowMs, it) + ongoing(it) }
            LimitStatus(packageName, policy, used, policy.dailyLimitMinutes!! * 60_000L)
        }.minBy { it.remainingMs }
    }
}

/** Writes limits. Lowering or adding a limit applies today; raising or removing waits until tomorrow. */
class PolicyRepository(private val db: ScreenTrackerDatabase, private val settings: Settings) {

    val all = db.policies().all()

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
