package com.screentracker.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One foreground period of an app, split at every local clock hour.
 *
 * Splitting at hours means any day start hour (and the hourly chart) can be answered with a
 * simple time-range query, and changing the day start hour never needs a data rewrite.
 * Pieces after the first have [isContinuation] = true so "opens" can still be counted.
 */
@Entity(
    tableName = "session",
    indices = [Index("startMs"), Index("packageName"), Index(value = ["deviceId", "packageName", "startMs"], unique = true)],
)
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val deviceId: String,
    val packageName: String,
    val startMs: Long,
    val endMs: Long,
    val isContinuation: Boolean = false,
) {
    val durationMs: Long get() = endMs - startMs
}

/** One phone unlock (keyguard dismissed). */
@Entity(tableName = "unlock", indices = [Index(value = ["deviceId", "atMs"], unique = true)])
data class UnlockEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val deviceId: String,
    val atMs: Long,
)

/** Per-app settings. Rows are created lazily the first time an app is seen or configured. */
@Entity(tableName = "app", indices = [Index("groupId")])
data class AppEntity(
    @PrimaryKey val packageName: String,
    val label: String,
    val isSystem: Boolean = false,
    val excluded: Boolean = false,
    val groupId: Long? = null,
    /** ARGB colour used in charts; null means pick one automatically. */
    val colour: Int? = null,
)

/** A user-defined category such as Social or Work. Excluding a group excludes all its apps. */
@Entity(tableName = "app_group")
data class AppGroupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colour: Int? = null,
    val excluded: Boolean = false,
)

/** TOTAL is the limit on all counted (non-excluded) apps together. Stored by name. */
enum class PolicyTarget { APP, GROUP, TOTAL }
enum class PolicySource { LOCAL, REMOTE }

/**
 * A rule applied to an app, a group or total screen time. v1 only uses daily limits from LOCAL.
 * REMOTE and deviceId exist so parental policies pushed from another phone can be added later.
 */
@Entity(tableName = "policy", indices = [Index(value = ["targetType", "targetId"])])
data class PolicyEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val targetType: PolicyTarget,
    /** Package name for APP, group id (as text) for GROUP, [TOTAL_ID] for TOTAL. */
    val targetId: String,
    val dailyLimitMinutes: Int?,
    val source: PolicySource = PolicySource.LOCAL,
    /** Device the policy applies to; null means this device. */
    val deviceId: String? = null,
    val enabled: Boolean = true,
    /** Usage day from which this version of the policy applies (limit changes apply from tomorrow). */
    val effectiveFromDay: String,
) {
    companion object {
        const val TOTAL_ID = "total"
    }
}

/** The version of a target's policy in force on [day]: the last one saved that has come into effect. */
fun List<PolicyEntity>.inForce(type: PolicyTarget, id: String, day: String): PolicyEntity? =
    filter { it.targetType == type && it.targetId == id && it.effectiveFromDay <= day }.maxByOrNull { it.id }

/** A saved change that takes over after [day], or null. Changes since replaced by a newer one don't count. */
fun List<PolicyEntity>.pending(type: PolicyTarget, id: String, day: String): PolicyEntity? =
    filter { it.targetType == type && it.targetId == id }.maxByOrNull { it.id }?.takeIf { it.effectiveFromDay > day }

/** Bookkeeping for the event importer. Single row with id = 0. */
@Entity(tableName = "ingest_state")
data class IngestStateEntity(
    @PrimaryKey val id: Int = 0,
    /** Timestamp of the last event fully processed. */
    val lastEventMs: Long,
    /** Package that was in the foreground when the last import stopped, if any. */
    val openPackage: String?,
    val openSinceMs: Long?,
)

enum class WidgetLayout { TOTAL_ONLY, TOP_APPS, TOP_APPS_WITH_CHART, PINNED_APP }

@Entity(tableName = "widget_config")
data class WidgetConfigEntity(
    @PrimaryKey val widgetId: Int,
    val layout: WidgetLayout = WidgetLayout.TOP_APPS,
    val showTotal: Boolean = true,
    val topN: Int = 3,
    val showChart: Boolean = false,
    val showUnlocks: Boolean = false,
    val pinnedPackage: String? = null,
)
