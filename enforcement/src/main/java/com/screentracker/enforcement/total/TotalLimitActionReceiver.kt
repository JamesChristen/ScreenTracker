package com.screentracker.enforcement.total

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Handles the total limit notification's Pause / Off today / Resume buttons. */
class TotalLimitActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    PAUSE_15 -> TotalLimit.pauseFor(context, 15)
                    PAUSE_60 -> TotalLimit.pauseFor(context, 60)
                    OFF_TODAY -> TotalLimit.offForToday(context)
                    RESUME -> TotalLimit.resume(context)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val PAUSE_15 = "com.screentracker.total.PAUSE_15"
        const val PAUSE_60 = "com.screentracker.total.PAUSE_60"
        const val OFF_TODAY = "com.screentracker.total.OFF_TODAY"
        const val RESUME = "com.screentracker.total.RESUME"
    }
}
