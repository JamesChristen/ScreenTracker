package com.screentracker.enforcement.winddown

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.screentracker.enforcement.AccessibilityEnforcer
import com.screentracker.usage.ScreenTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/**
 * Quick Settings tile. During the wind-down window a tap pauses it until the end of the window
 * (or resumes it if paused); outside the window a tap switches the schedule on or off.
 */
class WindDownTileService : TileService() {
    private var scope: CoroutineScope? = null

    override fun onStartListening() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        refresh()
    }

    override fun onStopListening() {
        scope?.cancel()
        scope = null
    }

    override fun onClick() {
        val settings = ScreenTracker.get(this).settings
        scope?.launch {
            val config = settings.windDown.first()
            when (WindDown.state(config)) {
                is WindDownState.Active -> WindDown.offUntilEnd(settings)
                is WindDownState.Paused -> WindDown.resume(settings)
                is WindDownState.Waiting -> settings.updateWindDown { it.copy(enabled = false) }
                WindDownState.Off -> settings.updateWindDown { it.copy(enabled = true, pausedUntilMs = 0L) }
            }
            refresh()
        }
    }

    private fun refresh() {
        val settings = ScreenTracker.get(this).settings
        scope?.launch {
            val tile = qsTile ?: return@launch
            val state = WindDown.state(settings.windDown.first())
            val ready = AccessibilityEnforcer.isActive(this@WindDownTileService)
            tile.label = "Wind-down"
            tile.state = when (state) {
                is WindDownState.Active -> Tile.STATE_ACTIVE
                is WindDownState.Waiting -> if (ready) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                is WindDownState.Paused, WindDownState.Off -> Tile.STATE_INACTIVE
            }
            if (Build.VERSION.SDK_INT >= 29) {
                tile.subtitle = when {
                    !ready && state != WindDownState.Off -> "Needs setup"
                    state is WindDownState.Active -> "On until ${time(state.untilMs)}"
                    state is WindDownState.Paused -> "Paused until ${time(state.untilMs)}"
                    state is WindDownState.Waiting -> "From ${time(state.startsAtMs)}"
                    else -> "Off"
                }
            }
            tile.updateTile()
        }
    }

    private fun time(ms: Long) = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms))
}
