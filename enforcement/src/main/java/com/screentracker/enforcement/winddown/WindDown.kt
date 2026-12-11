package com.screentracker.enforcement.winddown

import com.screentracker.data.Settings
import com.screentracker.data.WindDownConfig

/** What the wind-down screen is doing right now, for the notification, tile and Settings card. */
sealed interface WindDownState {
    data object Off : WindDownState
    data class Waiting(val startsAtMs: Long) : WindDownState
    data class Active(val untilMs: Long) : WindDownState
    data class Paused(val untilMs: Long) : WindDownState
}

object WindDown {
    fun state(c: WindDownConfig, nowMs: Long = System.currentTimeMillis()): WindDownState = when {
        !c.enabled || c.startMinute == c.endMinute -> WindDownState.Off
        !c.inWindow(nowMs) -> WindDownState.Waiting(c.nextStartMs(nowMs))
        c.isPaused(nowMs) -> {
            // A pause that runs past the end of tonight's window just means "off until tomorrow".
            val end = c.windowEndMs(nowMs)
            WindDownState.Paused(minOf(c.pausedUntilMs, end))
        }
        else -> WindDownState.Active(c.windowEndMs(nowMs))
    }

    suspend fun pauseFor(settings: Settings, minutes: Int) {
        val until = System.currentTimeMillis() + minutes * 60_000L
        settings.updateWindDown { it.copy(pausedUntilMs = until) }
    }

    /** Off until the end of the current window; it comes back on at the next start time. */
    suspend fun offUntilEnd(settings: Settings) {
        settings.updateWindDown { it.copy(pausedUntilMs = it.windowEndMs(System.currentTimeMillis())) }
    }

    suspend fun resume(settings: Settings) {
        settings.updateWindDown { it.copy(pausedUntilMs = 0L) }
    }

    /** Overlay colours. Dimming is capped at 80% so the screen stays readable. */
    fun dimAlpha(c: WindDownConfig): Float = c.dimPercent.coerceIn(0, 80) / 100f
    fun warmAlpha(c: WindDownConfig): Float = c.warmthPercent.coerceIn(0, 100) / 100f * 0.45f
    const val WARM_RGB = 0xFF8A00
}
