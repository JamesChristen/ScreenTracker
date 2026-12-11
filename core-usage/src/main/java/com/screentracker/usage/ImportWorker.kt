package com.screentracker.usage

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Periodic import of usage events. 15 minutes is the shortest interval WorkManager allows. */
class ImportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = ScreenTracker.get(applicationContext)
        graph.importer.importNow()
        graph.catalog.syncKnownApps()
        graph.notifyImported()
        return Result.success()
    }

    companion object {
        private const val PERIODIC = "usage-import"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<ImportWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun runOnce(context: Context) {
            WorkManager.getInstance(context).enqueue(OneTimeWorkRequestBuilder<ImportWorker>().build())
        }
    }
}
