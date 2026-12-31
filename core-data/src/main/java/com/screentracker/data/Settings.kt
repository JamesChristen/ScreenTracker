package com.screentracker.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.dataStore by preferencesDataStore(name = "settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Simple key-value settings. */
class Settings(private val context: Context) {

    val dayStartHour: Flow<Int> = context.dataStore.data.map { it[DAY_START_HOUR] ?: DEFAULT_DAY_START_HOUR }

    suspend fun dayStartHourNow(): Int = dayStartHour.first()

    suspend fun setDayStartHour(hour: Int) {
        require(hour in 0..23)
        context.dataStore.edit { it[DAY_START_HOUR] = hour }
    }

    /** Days of history to keep; 0 means keep everything. */
    val retentionDays: Flow<Int> = context.dataStore.data.map { it[RETENTION_DAYS] ?: 0 }

    suspend fun setRetentionDays(days: Int) {
        context.dataStore.edit { it[RETENTION_DAYS] = days }
    }

    val themeMode: Flow<ThemeMode> = context.dataStore.data.map { p ->
        p[THEME]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM
    }.distinctUntilChanged()

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[THEME] = mode.name }
    }

    /**
     * Hide background system components (apps with no launcher icon, such as the permission
     * dialog or Play services sign-in sheets) from lists and totals. On by default.
     */
    val hideSystemComponents: Flow<Boolean> =
        context.dataStore.data.map { it[HIDE_SYSTEM] ?: true }.distinctUntilChanged()

    suspend fun setHideSystemComponents(hide: Boolean) {
        context.dataStore.edit { it[HIDE_SYSTEM] = hide }
    }

    /** Scheduled screen dimming and warm tint. */
    val windDown: Flow<WindDownConfig> = context.dataStore.data.map { it.windDown() }.distinctUntilChanged()

    suspend fun updateWindDown(change: (WindDownConfig) -> WindDownConfig) {
        context.dataStore.edit { p ->
            val c = change(p.windDown())
            p[WD_ENABLED] = c.enabled
            p[WD_START] = c.startMinute
            p[WD_END] = c.endMinute
            p[WD_DIM] = c.dimPercent
            p[WD_WARMTH] = c.warmthPercent
            p[WD_PAUSED_UNTIL] = c.pausedUntilMs
        }
    }

    /** While now is before this, the total screen time limit is not enforced. 0 when not paused. */
    val totalLimitPausedUntilMs: Flow<Long> =
        context.dataStore.data.map { it[TOTAL_PAUSED_UNTIL] ?: 0L }.distinctUntilChanged()

    suspend fun setTotalLimitPausedUntil(untilMs: Long) {
        context.dataStore.edit { it[TOTAL_PAUSED_UNTIL] = untilMs }
    }

    private fun Preferences.windDown() = WindDownConfig(
        enabled = this[WD_ENABLED] ?: false,
        startMinute = this[WD_START] ?: (22 * 60),
        endMinute = this[WD_END] ?: (7 * 60),
        dimPercent = this[WD_DIM] ?: 40,
        warmthPercent = this[WD_WARMTH] ?: 50,
        pausedUntilMs = this[WD_PAUSED_UNTIL] ?: 0L,
    )

    /** Stable random id for this phone, so data from several devices can be kept apart later. */
    suspend fun deviceId(): String {
        context.dataStore.data.first()[DEVICE_ID]?.let { return it }
        val id = UUID.randomUUID().toString()
        context.dataStore.edit { if (it[DEVICE_ID] == null) it[DEVICE_ID] = id }
        return context.dataStore.data.first()[DEVICE_ID]!!
    }

    companion object {
        const val DEFAULT_DAY_START_HOUR = 4
        private val DAY_START_HOUR = intPreferencesKey("day_start_hour")
        private val RETENTION_DAYS = intPreferencesKey("retention_days")
        private val DEVICE_ID = stringPreferencesKey("device_id")
        private val THEME = stringPreferencesKey("theme")
        private val HIDE_SYSTEM = booleanPreferencesKey("hide_system_components")
        private val TOTAL_PAUSED_UNTIL = longPreferencesKey("total_limit_paused_until")
        private val WD_ENABLED = booleanPreferencesKey("wind_down_enabled")
        private val WD_START = intPreferencesKey("wind_down_start_minute")
        private val WD_END = intPreferencesKey("wind_down_end_minute")
        private val WD_DIM = intPreferencesKey("wind_down_dim")
        private val WD_WARMTH = intPreferencesKey("wind_down_warmth")
        private val WD_PAUSED_UNTIL = longPreferencesKey("wind_down_paused_until")
    }
}
