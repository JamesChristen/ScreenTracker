package com.screentracker.usage

import com.screentracker.data.AppUsageRow
import com.screentracker.data.DayBoundary
import com.screentracker.data.HourUsageRow
import com.screentracker.data.ScreenTrackerDatabase
import com.screentracker.data.Settings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import java.time.LocalDate

data class DayUsage(
    val day: LocalDate,
    val totalMs: Long,
    val apps: List<AppUsageRow>,
    val unlocks: Int,
)

/** Read side: everything the screens and the widget show. Exclusions are applied in the queries. */
@OptIn(ExperimentalCoroutinesApi::class)
class UsageRepository(private val db: ScreenTrackerDatabase, private val settings: Settings) {

    val boundary: Flow<DayBoundary> = settings.dayStartHour.map { DayBoundary(it) }

    fun today(): Flow<LocalDate> = boundary.map { it.today() }

    fun dayUsage(day: LocalDate, includeExcluded: Boolean = false): Flow<DayUsage> =
        boundary.flatMapLatest { b ->
            val from = b.startOf(day)
            val to = b.endOf(day)
            val apps = if (includeExcluded) db.sessions().usageForDayAll(from, to) else db.sessions().usageForDay(from, to)
            combine(apps, db.unlocks().countForDay(from, to)) { rows, unlocks ->
                DayUsage(day, rows.sumOf { it.totalMs }, rows, unlocks)
            }
        }

    fun sessions(day: LocalDate): Flow<List<HourUsageRow>> =
        boundary.flatMapLatest { b -> db.sessions().sessionsForDay(b.startOf(day), b.endOf(day)) }

    /** Totals for the 7 days ending on [lastDay], oldest first, for the weekly trend. */
    fun week(lastDay: LocalDate): Flow<List<DayUsage>> {
        val days = (6 downTo 0).map { lastDay.minusDays(it.toLong()) }
        return combine(days.map { dayUsage(it) }) { it.toList() }
    }
}
