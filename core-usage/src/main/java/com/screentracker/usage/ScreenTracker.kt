package com.screentracker.usage

import android.content.Context
import com.screentracker.data.ScreenTrackerDatabase
import com.screentracker.data.Settings
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Manual dependency wiring shared by the app, the worker, the widget and the enforcement service.
 * Small enough that a DI framework isn't worth it.
 */
class ScreenTracker private constructor(context: Context) {
    val db = ScreenTrackerDatabase.get(context)
    val settings = Settings(context)
    val importer = EventImporter(context, db, settings)
    val catalog = AppCatalog(context, db)
    val usage = UsageRepository(db, settings)

    private val importListeners = CopyOnWriteArrayList<suspend () -> Unit>()

    /** Called after each import, e.g. to refresh widgets. */
    fun addImportListener(listener: suspend () -> Unit) { importListeners += listener }

    suspend fun notifyImported() = importListeners.forEach { runCatching { it() } }

    /** Import now, then tell listeners. */
    suspend fun refresh() {
        importer.importNow()
        notifyImported()
    }

    companion object {
        @Volatile private var instance: ScreenTracker? = null
        fun get(context: Context): ScreenTracker =
            instance ?: synchronized(this) {
                instance ?: ScreenTracker(context.applicationContext).also { instance = it }
            }
    }
}
