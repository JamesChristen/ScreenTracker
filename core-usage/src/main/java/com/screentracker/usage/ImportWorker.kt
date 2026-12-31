package com.screentracker.usage

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Periodic import of usage events. */
class ImportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = ScreenTracker.get(applicationContext)
        graph.importer.importNow()
        graph.catalog.syncKnownApps()
        graph.notifyIfChanged()
        return Result.success()
    }

    companion object {
        private const val PERIODIC = "usage-import"

        /** The shortest interval WorkManager allows: used when nothing else refreshes the widget. */
        private const val ALONE_MINUTES = 15L
        private const val FALLBACK_MINUTES = 60L

        /**
         * With [serviceOn] the accessibility service refreshes on returning home and on unlocking, so
         * this is only a fallback. Android keeps its own log for days, so a longer gap loses nothing.
         */
        fun schedule(context: Context, serviceOn: Boolean) {
            val minutes = if (serviceOn) FALLBACK_MINUTES else ALONE_MINUTES
            val request = PeriodicWorkRequestBuilder<ImportWorker>(minutes, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        fun runOnce(context: Context) {
            WorkManager.getInstance(context).enqueue(OneTimeWorkRequestBuilder<ImportWorker>().build())
        }
    }
}
