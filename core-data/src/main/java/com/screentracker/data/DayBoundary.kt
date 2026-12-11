package com.screentracker.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * Maps timestamps to "usage days". With a day start hour of 4, anything between
 * 00:00 and 03:59 counts towards the previous calendar day.
 */
class DayBoundary(private val dayStartHour: Int, private val zone: ZoneId = ZoneId.systemDefault()) {

    fun dayOf(epochMs: Long): LocalDate {
        val t = Instant.ofEpochMilli(epochMs).atZone(zone)
        return if (t.hour < dayStartHour) t.toLocalDate().minusDays(1) else t.toLocalDate()
    }

    fun startOf(day: LocalDate): Long =
        ZonedDateTime.of(day.atTime(dayStartHour, 0), zone).toInstant().toEpochMilli()

    fun endOf(day: LocalDate): Long = startOf(day.plusDays(1))

    fun today(nowMs: Long = System.currentTimeMillis()): LocalDate = dayOf(nowMs)

    companion object {
        /** Splits [startMs, endMs) at every local top-of-hour. */
        fun splitAtHours(startMs: Long, endMs: Long, zone: ZoneId = ZoneId.systemDefault()): List<Pair<Long, Long>> {
            val out = mutableListOf<Pair<Long, Long>>()
            var s = startMs
            while (s < endMs) {
                val nextHour = Instant.ofEpochMilli(s).atZone(zone)
                    .truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant().toEpochMilli()
                val e = minOf(endMs, nextHour)
                out += s to e
                s = e
            }
            return out
        }
    }
}
