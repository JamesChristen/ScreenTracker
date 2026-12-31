package com.screentracker.usage

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import com.screentracker.data.AppEntity
import com.screentracker.data.ScreenTrackerDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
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
        launchableInfo()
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

    private fun launchableInfo(): List<ApplicationInfo> =
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }

    /** Home screen apps. */
    fun launchers(): Set<String> {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        // Settings registers a fallback HOME activity (priority -1000) used only during boot;
        // it is not a launcher and must not be excluded.
        return pm.queryIntentActivities(home, 0)
            .filter { it.priority >= 0 }
            .map { it.activityInfo.packageName }
            .filterNot { it == SETTINGS_PACKAGE }
            .toSet()
    }

    /** Packages excluded on first run: this app, home screen launchers and the system UI. */
    fun defaultExclusions(): Set<String> = launchers() + context.packageName + "com.android.systemui"

    /**
     * Makes sure every app seen in usage data has a row, with defaults applied once. Runs in the
     * background, so it only loads names for new apps and only writes what differs.
     */
    suspend fun syncKnownApps() = withContext(Dispatchers.IO) {
        val launchable = launchableInfo().map { it.packageName }.toSet()
        val known = db.apps().all().first().associateBy { it.packageName }
        val seen = db.sessions().knownPackages().toSet() + launchable

        fun isSystem(pkg: String): Boolean {
            if (pkg in launchable) return false
            val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return false
            return info.flags and ApplicationInfo.FLAG_SYSTEM != 0
        }

        val new = seen - known.keys
        if (new.isNotEmpty()) {
            val defaults = defaultExclusions()
            // IGNORE on conflict: existing rows (and the user's choices) are kept.
            db.apps().insertIfMissing(
                new.map { AppEntity(packageName = it, label = label(it), isSystem = isSystem(it), excluded = it in defaults) }
            )
        }
        // Installed state can change (and older rows used a different rule), so refresh the flag.
        (seen intersect known.keys).forEach { pkg ->
            val system = isSystem(pkg)
            if (known.getValue(pkg).isSystem != system) db.apps().setSystem(pkg, system)
        }
    }

    /** True if the app has an icon in the app drawer. */
    fun isLaunchable(packageName: String): Boolean = pm.getLaunchIntentForPackage(packageName) != null

    private companion object {
        const val SETTINGS_PACKAGE = "com.android.settings"
    }
}
