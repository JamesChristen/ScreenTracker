package com.screentracker.usage

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import com.screentracker.data.AppEntity
import com.screentracker.data.ScreenTrackerDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Names, icons and default exclusions for installed apps. Needs QUERY_ALL_PACKAGES to see every app. */
class AppCatalog(private val context: Context, private val db: ScreenTrackerDatabase) {
    private val pm: PackageManager = context.packageManager
    private val labelCache = HashMap<String, String>()

    fun label(packageName: String): String = labelCache.getOrPut(packageName) {
        runCatching { pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString() }
            .getOrDefault(packageName)
    }

    fun icon(packageName: String): Drawable? = runCatching { pm.getApplicationIcon(packageName) }.getOrNull()

    /** Apps the user can launch, for the exclusions and groups screens. */
    suspend fun launchableApps(): List<AppEntity> = withContext(Dispatchers.IO) {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .map { info ->
                // Preinstalled apps like Chrome or YouTube carry FLAG_SYSTEM, but anything with a
                // launcher icon is something the user opens, so it is never hidden as "system".
                AppEntity(
                    packageName = info.packageName,
                    label = info.loadLabel(pm).toString(),
                    isSystem = false,
                )
            }
            .sortedBy { it.label.lowercase() }
    }

    /** Packages excluded on first run: this app, home screen launchers and the system UI. */
    fun defaultExclusions(): Set<String> {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        // Settings registers a fallback HOME activity (priority -1000) used only during boot;
        // it is not a launcher and must not be excluded.
        val launchers = pm.queryIntentActivities(home, 0)
            .filter { it.priority >= 0 }
            .map { it.activityInfo.packageName }
            .filterNot { it == SETTINGS_PACKAGE }
        return launchers.toSet() + context.packageName + "com.android.systemui"
    }

    /** Makes sure every app seen in usage data has a row, with defaults applied once. */
    suspend fun syncKnownApps() = withContext(Dispatchers.IO) {
        val defaults = defaultExclusions()
        val launchable = launchableApps().map { it.packageName }.toSet()
        val seen = db.sessions().knownPackages() + launchable
        val rows = seen.distinct().map { pkg ->
            val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
            AppEntity(
                packageName = pkg,
                label = label(pkg),
                isSystem = pkg !in launchable && info != null && info.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                excluded = pkg in defaults,
            )
        }
        // IGNORE on conflict: existing rows (and the user's choices) are kept.
        db.apps().insertIfMissing(rows)
        // Installed state can change (and older rows used a different rule), so refresh the flag.
        rows.forEach { db.apps().setSystem(it.packageName, it.isSystem) }
    }

    /** True if the app has an icon in the app drawer. */
    fun isLaunchable(packageName: String): Boolean = pm.getLaunchIntentForPackage(packageName) != null

    private companion object {
        const val SETTINGS_PACKAGE = "com.android.settings"
    }
}
