package com.screentracker.data

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Wind-down screen: between [startMinute] and [endMinute] (minutes after local midnight; the window
 * may cross midnight) the screen is dimmed by [dimPercent] and tinted warm by [warmthPercent].
 * [pausedUntilMs] lets the user switch it off for a while when it is active.
 */
data class WindDownConfig(
    val enabled: Boolean = false,
    val startMinute: Int = 22 * 60,
    val endMinute: Int = 7 * 60,
    val dimPercent: Int = 40,
    val warmthPercent: Int = 50,
    val pausedUntilMs: Long = 0L,
) {
    /** True if [minuteOfDay] falls inside the schedule. A zero-length window is never active. */
    fun inWindow(minuteOfDay: Int): Boolean = when {
        startMinute == endMinute -> false
        startMinute < endMinute -> minuteOfDay in startMinute until endMinute
        else -> minuteOfDay >= startMinute || minuteOfDay < endMinute
    }

    fun inWindow(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val t = Instant.ofEpochMilli(nowMs).atZone(zone)
        return inWindow(t.hour * 60 + t.minute)
    }

    fun isPaused(nowMs: Long): Boolean = nowMs < pausedUntilMs

    fun isActive(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean =
        enabled && inWindow(nowMs, zone) && !isPaused(nowMs)

    /** When the window that contains [nowMs] ends (or the next end time if outside the window). */
    fun windowEndMs(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        nextOccurrence(nowMs, endMinute, zone)

    /** When the schedule next starts, after [nowMs]. */
    fun nextStartMs(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        nextOccurrence(nowMs, startMinute, zone)

    companion object {
        fun nextOccurrence(nowMs: Long, minuteOfDay: Int, zone: ZoneId = ZoneId.systemDefault()): Long {
            val now = Instant.ofEpochMilli(nowMs).atZone(zone)
            var t: ZonedDateTime = now.toLocalDate().atTime(minuteOfDay / 60, minuteOfDay % 60).atZone(zone)
            if (!t.isAfter(now)) t = t.plusDays(1)
            return t.toInstant().toEpochMilli()
        }

        fun formatMinute(minuteOfDay: Int): String = "%02d:%02d".format(minuteOfDay / 60, minuteOfDay % 60)
    }
}
