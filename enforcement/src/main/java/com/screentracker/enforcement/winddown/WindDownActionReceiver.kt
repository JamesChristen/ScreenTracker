package com.screentracker.enforcement.winddown

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.screentracker.usage.ScreenTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Handles the notification's Pause / Off tonight / Resume buttons. */
class WindDownActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val settings = ScreenTracker.get(context).settings
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    PAUSE_15 -> WindDown.pauseFor(settings, 15)
                    PAUSE_60 -> WindDown.pauseFor(settings, 60)
                    OFF_TONIGHT -> WindDown.offUntilEnd(settings)
                    RESUME -> WindDown.resume(settings)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val PAUSE_15 = "com.screentracker.winddown.PAUSE_15"
        const val PAUSE_60 = "com.screentracker.winddown.PAUSE_60"
        const val OFF_TONIGHT = "com.screentracker.winddown.OFF_TONIGHT"
        const val RESUME = "com.screentracker.winddown.RESUME"
    }
}
