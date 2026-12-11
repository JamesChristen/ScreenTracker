package com.screentracker.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.dataStore by preferencesDataStore(name = "settings")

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
    }
}
