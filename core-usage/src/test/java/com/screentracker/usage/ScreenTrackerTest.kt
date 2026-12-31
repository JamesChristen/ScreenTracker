package com.screentracker.usage

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import com.screentracker.data.AppEntity
import com.screentracker.data.DayBoundary
import com.screentracker.data.SessionEntity
import com.screentracker.data.Settings
import com.screentracker.data.UnlockEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScreenTrackerTest {
    private val context = RuntimeEnvironment.getApplication()
    private val tracker = ScreenTracker.get(context)
    private val db = tracker.db
    private val start = DayBoundary(Settings.DEFAULT_DAY_START_HOUR).run { startOf(today()) }

    private suspend fun use(pkg: String, atMs: Long) =
        db.sessions().insertAll(listOf(SessionEntity(deviceId = "d", packageName = pkg, startMs = atMs, endMs = atMs + 60_000)))

    private fun install(pkg: String, system: Boolean, launchable: Boolean) {
        val pm = shadowOf(context.packageManager)
        pm.installPackage(PackageInfo().apply {
            packageName = pkg
            applicationInfo = ApplicationInfo().apply {
                packageName = pkg
                name = pkg
                flags = if (system) ApplicationInfo.FLAG_SYSTEM else 0
            }
        })
        if (launchable) {
            val activity = ComponentName(pkg, "$pkg.Main")
            pm.addActivityIfNotPresent(activity)
            pm.addIntentFilterForActivity(activity, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        }
    }

    @Test fun listenersHearOnlyAboutChangedFigures() = runBlocking {
        var calls = 0
        tracker.addImportListener { calls++ }
        suspend fun callsAfter(change: suspend () -> Unit): Int { calls = 0; change(); tracker.notifyIfChanged(); return calls }

        assertEquals("first time", 1, callsAfter { use("a", start) })
        assertEquals("nothing new", 0, callsAfter { })
        assertEquals("yesterday only", 0, callsAfter { use("a", start - 3_600_000) })
        assertEquals("unlock", 1, callsAfter { db.unlocks().insertAll(listOf(UnlockEntity(deviceId = "d", atMs = start + 1))) })
        assertEquals("newly excluded", 1, callsAfter { db.apps().upsert(AppEntity("a", "A", excluded = true)) })
        assertEquals("excluded app used", 1, callsAfter { use("a", start + 120_000) })
    }

    @Test fun syncAddsNewAppsAndKeepsChoices() = runBlocking {
        install("launchable", system = true, launchable = true)
        install("popup", system = true, launchable = false)
        install("kept", system = true, launchable = false)
        db.apps().upsert(AppEntity("kept", "My name", isSystem = false, excluded = true))
        listOf("popup", "kept", "uninstalled").forEach { use(it, start) }

        repeat(2) {
            tracker.catalog.syncKnownApps()
            val apps = db.apps().all().first().associateBy { it.packageName }
            assertEquals(false, apps.getValue("launchable").isSystem)
            assertEquals(true, apps.getValue("popup").isSystem)
            assertEquals(false, apps.getValue("uninstalled").isSystem)
            assertEquals(AppEntity("kept", "My name", isSystem = true, excluded = true), apps["kept"])
        }
    }
}
