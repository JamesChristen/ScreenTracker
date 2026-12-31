package com.screentracker.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Total foreground time per app for a day. */
data class AppUsageRow(
    val packageName: String,
    val totalMs: Long,
    val opens: Int,
)

data class HourUsageRow(
    val packageName: String,
    val startMs: Long,
    val endMs: Long,
)

/**
 * Keeps the apps that count towards screen time, or with `:excluded` true, only the excluded ones.
 *
 * "Excluded" means: the app is excluded, or it is in an excluded group. Apps with no row in `app`
 * count as included. When `:hideSystem` is true, background system components (apps with no
 * launcher icon, `app.isSystem`) are left out either way.
 */
private const val IN_SCOPE = """
    (
        s.packageName IN (SELECT packageName FROM app WHERE excluded = 1)
        OR s.packageName IN (
            SELECT a.packageName FROM app a JOIN app_group g ON a.groupId = g.id WHERE g.excluded = 1
        )
    ) = :excluded
    AND (:hideSystem = 0 OR s.packageName NOT IN (SELECT packageName FROM app WHERE isSystem = 1))
"""

@Dao
interface SessionDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(sessions: List<SessionEntity>)

    @Query(
        """
        SELECT s.packageName AS packageName, SUM(s.endMs - s.startMs) AS totalMs, SUM(CASE WHEN s.isContinuation THEN 0 ELSE 1 END) AS opens
        FROM session s
        WHERE s.startMs >= :fromMs AND s.startMs < :toMs AND $IN_SCOPE
        GROUP BY s.packageName
        ORDER BY totalMs DESC
        """
    )
    fun usageForDay(fromMs: Long, toMs: Long, hideSystem: Boolean, excluded: Boolean = false): Flow<List<AppUsageRow>>

    @Query(
        """
        SELECT s.packageName AS packageName, SUM(s.endMs - s.startMs) AS totalMs, SUM(CASE WHEN s.isContinuation THEN 0 ELSE 1 END) AS opens
        FROM session s
        WHERE s.startMs >= :fromMs AND s.startMs < :toMs AND $IN_SCOPE
        GROUP BY s.packageName
        ORDER BY totalMs DESC
        """
    )
    suspend fun usageForDayOnce(fromMs: Long, toMs: Long, hideSystem: Boolean, excluded: Boolean = false): List<AppUsageRow>

    /** True if time in [packageName] counts towards screen time, by the same rules as [usageForDay]. */
    @Query("SELECT EXISTS(SELECT 1 FROM (SELECT :packageName AS packageName) s WHERE $IN_SCOPE)")
    suspend fun isInScope(packageName: String, hideSystem: Boolean, excluded: Boolean = false): Boolean

    /** Sessions for the time-of-day chart. */
    @Query("SELECT s.packageName, s.startMs, s.endMs FROM session s WHERE s.startMs >= :fromMs AND s.startMs < :toMs AND $IN_SCOPE ORDER BY s.startMs")
    fun sessionsForDay(fromMs: Long, toMs: Long, hideSystem: Boolean, excluded: Boolean = false): Flow<List<HourUsageRow>>

    /** One app's stored pieces for a day, for the app detail screen. */
    @Query("SELECT * FROM session WHERE packageName = :packageName AND startMs >= :fromMs AND startMs < :toMs ORDER BY startMs")
    fun sessionsForApp(fromMs: Long, toMs: Long, packageName: String): Flow<List<SessionEntity>>

    @Query("SELECT COALESCE(SUM(endMs - startMs), 0) FROM session WHERE startMs >= :fromMs AND startMs < :toMs AND packageName = :packageName")
    fun totalForAppFlow(fromMs: Long, toMs: Long, packageName: String): Flow<Long>

    @Query("SELECT COALESCE(SUM(endMs - startMs), 0) FROM session WHERE startMs >= :fromMs AND startMs < :toMs AND packageName = :packageName")
    suspend fun totalForApp(fromMs: Long, toMs: Long, packageName: String): Long

    @Query("SELECT DISTINCT packageName FROM session ORDER BY packageName")
    suspend fun knownPackages(): List<String>

    @Query("DELETE FROM session WHERE startMs < :beforeMs")
    suspend fun deleteBefore(beforeMs: Long)
}

@Dao
interface UnlockDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(unlocks: List<UnlockEntity>)

    @Query("SELECT COUNT(*) FROM unlock WHERE atMs >= :fromMs AND atMs < :toMs")
    fun countForDay(fromMs: Long, toMs: Long): Flow<Int>
}

@Dao
interface AppDao {
    @Query("SELECT * FROM app")
    fun all(): Flow<List<AppEntity>>

    @Query("SELECT * FROM app WHERE packageName = :packageName")
    suspend fun get(packageName: String): AppEntity?

    @Query("SELECT * FROM app WHERE packageName = :packageName")
    fun observe(packageName: String): Flow<AppEntity?>

    /** Keeps the system flag in step with what is installed, without touching the user's choices. */
    @Query("UPDATE app SET isSystem = :isSystem WHERE packageName = :packageName")
    suspend fun setSystem(packageName: String, isSystem: Boolean)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfMissing(apps: List<AppEntity>)

    @Upsert
    suspend fun upsert(app: AppEntity)

    @Query("UPDATE app SET excluded = :excluded WHERE packageName = :packageName")
    suspend fun setExcluded(packageName: String, excluded: Boolean)

    @Query("UPDATE app SET groupId = :groupId WHERE packageName = :packageName")
    suspend fun setGroup(packageName: String, groupId: Long?)
}

@Dao
interface AppGroupDao {
    @Query("SELECT * FROM app_group ORDER BY name")
    fun all(): Flow<List<AppGroupEntity>>

    @Upsert
    suspend fun upsert(group: AppGroupEntity): Long

    @Query("DELETE FROM app_group WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface PolicyDao {
    /**
     * Policies in force on [day]: for each target, the most recently saved version that has come
     * into effect by then. [inForce] is the same rule for lists already in memory.
     */
    @Query(
        """
        SELECT * FROM policy p
        WHERE p.enabled = 1 AND p.id = (
            SELECT MAX(q.id) FROM policy q
            WHERE q.targetType = p.targetType AND q.targetId = p.targetId AND q.effectiveFromDay <= :day
        )
        """
    )
    suspend fun activeOn(day: String): List<PolicyEntity>

    @Query("SELECT * FROM policy ORDER BY targetType, targetId, effectiveFromDay")
    fun all(): Flow<List<PolicyEntity>>

    @Insert
    suspend fun insert(policy: PolicyEntity): Long
}

@Dao
interface IngestStateDao {
    @Query("SELECT * FROM ingest_state WHERE id = 0")
    suspend fun get(): IngestStateEntity?

    @Upsert
    suspend fun set(state: IngestStateEntity)
}

@Dao
interface WidgetConfigDao {
    @Query("SELECT * FROM widget_config WHERE widgetId = :widgetId")
    suspend fun get(widgetId: Int): WidgetConfigEntity?

    @Upsert
    suspend fun upsert(config: WidgetConfigEntity)

    @Query("SELECT * FROM widget_config WHERE widgetId = :widgetId")
    fun observe(widgetId: Int): Flow<WidgetConfigEntity?>

    @Query("DELETE FROM widget_config WHERE widgetId = :widgetId")
    suspend fun delete(widgetId: Int)
}
