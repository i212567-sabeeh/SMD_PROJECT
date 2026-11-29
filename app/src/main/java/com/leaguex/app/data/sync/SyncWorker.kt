package com.leaguex.app.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.leaguex.app.graph
import java.util.concurrent.TimeUnit

/** Uploads what's waiting on the phone, in the background, whenever there's a connection. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = when (applicationContext.graph.sync.runOnce()) {
        SyncRun.DONE -> Result.success()
        SyncRun.RETRY_LATER -> Result.retry()
    }
}

/**
 * Asks for an upload run: one at a time ("sync"), only with a connection, and backing off from 30 seconds when it has
 * to try again. Android runs it when the connection comes back, even if the app has been closed.
 */
object SyncScheduler {
    private const val WORK = "sync"

    fun request(context: Context) {
        val work = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, work)
    }
}
