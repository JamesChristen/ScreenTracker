package com.screentracker.enforcement.total

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.provider.Settings
import android.telecom.TelecomManager
import com.screentracker.usage.AppCatalog

/**
 * Apps the total limit never pauses, although their time still counts. A total limit reaches apps
 * nobody picked one by one, so it must not get in the way of calls, alarms or finding the way
 * back out: the phone app, the clock, Settings, the home screen, and anything without an app
 * icon (permission pop-ups, the incoming call screen). An app's own limit still pauses these.
 */
internal class NeverPaused(private val context: Context, private val catalog: AppCatalog) {

    operator fun contains(packageName: String): Boolean =
        !catalog.isLaunchable(packageName) || packageName in essentials()

    private fun essentials(): Set<String> {
        val telecom = context.getSystemService(TelecomManager::class.java)
        val handlers = listOf(AlarmClock.ACTION_SHOW_ALARMS, Settings.ACTION_SETTINGS)
            .flatMap { context.packageManager.queryIntentActivities(Intent(it), 0) }
            .map { it.activityInfo.packageName }
        return catalog.defaultExclusions() + handlers +
            listOfNotNull(telecom?.defaultDialerPackage, telecom?.systemDialerPackage)
    }
}
