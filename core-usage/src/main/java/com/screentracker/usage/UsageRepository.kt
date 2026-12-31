package com.screentracker.usage

import com.screentracker.data.AppUsageRow
import com.screentracker.data.DayBoundary
import com.screentracker.data.HourUsageRow
import com.screentracker.data.ScreenTrackerDatabase
import com.screentracker.data.SessionEntity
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

/** One continuous use of an app (stored pieces split at clock hours joined back together). */
data class AppSession(val startMs: Long, val endMs: Long) {
    val durationMs: Long get() = endMs - startMs
}

/** Read side: everything the screens and the widget show. Exclusions are applied in the queries. */
@OptIn(ExperimentalCoroutinesApi::class)
class UsageRepository(private val db: ScreenTrackerDatabase, private val settings: Settings) {

    val boundary: Flow<DayBoundary> = settings.dayStartHour.map { DayBoundary(it) }

    private val query: Flow<Pair<DayBoundary, Boolean>> =
        combine(boundary, settings.hideSystemComponents) { b, hide -> b to hide }

    fun today(): Flow<LocalDate> = boundary.map { it.today() }

    /** Counted apps on [day], or with [excluded] only the apps left out of screen time. */
    fun dayUsage(day: LocalDate, excluded: Boolean = false): Flow<DayUsage> =
        query.flatMapLatest { (b, hide) ->
            val from = b.startOf(day)
            val to = b.endOf(day)
            val apps = db.sessions().usageForDay(from, to, hide, excluded)
            combine(apps, db.unlocks().countForDay(from, to)) { rows, unlocks ->
                DayUsage(day, rows.sumOf { it.totalMs }, rows, unlocks)
            }
        }

    fun sessions(day: LocalDate, excluded: Boolean = false): Flow<List<HourUsageRow>> =
        query.flatMapLatest { (b, hide) -> db.sessions().sessionsForDay(b.startOf(day), b.endOf(day), hide, excluded) }

    /** Totals for the 7 days ending on [lastDay], oldest first, for the weekly trend. */
    fun week(lastDay: LocalDate, excluded: Boolean = false): Flow<List<DayUsage>> {
        val days = (6 downTo 0).map { lastDay.minusDays(it.toLong()) }
        return combine(days.map { dayUsage(it, excluded) }) { it.toList() }
    }

    /** One app's sessions on [day], with the hourly pieces joined. */
    fun appSessions(packageName: String, day: LocalDate): Flow<List<AppSession>> =
        boundary.flatMapLatest { b ->
            db.sessions().sessionsForApp(b.startOf(day), b.endOf(day), packageName).map(::joinPieces)
        }

    /** One app's daily totals for the 7 days ending on [lastDay], oldest first. */
    fun appWeek(packageName: String, lastDay: LocalDate): Flow<List<Pair<LocalDate, Long>>> =
        boundary.flatMapLatest { b ->
            val days = (6 downTo 0).map { lastDay.minusDays(it.toLong()) }
            combine(days.map { d -> db.sessions().totalForAppFlow(b.startOf(d), b.endOf(d), packageName).map { d to it } }) { it.toList() }
        }

    companion object {
        /** Joins pieces that continue each other (split at an hour boundary) into whole sessions. */
        fun joinPieces(pieces: List<SessionEntity>): List<AppSession> {
            val out = mutableListOf<AppSession>()
            for (p in pieces) {
                val last = out.lastOrNull()
                if (last != null && p.isContinuation && p.startMs <= last.endMs + 1_000) {
                    out[out.lastIndex] = last.copy(endMs = maxOf(last.endMs, p.endMs))
                } else {
                    out += AppSession(p.startMs, p.endMs)
                }
            }
            return out
        }
    }
}
