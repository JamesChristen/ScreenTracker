package com.screentracker.app

import android.app.Application
import com.screentracker.enforcement.AccessibilityEnforcer
import com.screentracker.usage.ImportWorker
import com.screentracker.usage.ScreenTracker
import com.screentracker.widget.TodayWidget

class ScreenTrackerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val tracker = ScreenTracker.get(this)
        tracker.addImportListener { TodayWidget.refreshAll(this) }
        ImportWorker.schedule(this, serviceOn = AccessibilityEnforcer.isActive(this))
    }
}
