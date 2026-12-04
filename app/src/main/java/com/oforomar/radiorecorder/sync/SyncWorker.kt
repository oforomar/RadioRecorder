package com.oforomar.radiorecorder.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.oforomar.radiorecorder.data.EpisodeSync
import com.oforomar.radiorecorder.data.Repo
import java.util.concurrent.TimeUnit

class SyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        Repo.init(applicationContext)
        if (Repo.apiToken.isBlank()) return Result.success()
        if (Repo.programs.value.none { it.enabled }) return Result.success()
        val res = EpisodeSync.syncAll(applicationContext)
        return if (res.isSuccess) Result.success() else Result.retry()
    }
}

object SyncScheduler {
    private const val PERIODIC_WORK = "radiorecorder_periodic_sync"
    private const val IMMEDIATE_WORK = "radiorecorder_immediate_sync"

    fun schedulePeriodic(ctx: Context) {
        val wm = WorkManager.getInstance(ctx.applicationContext)
        val hasEnabled = Repo.programs.value.any { it.enabled }
        if (!hasEnabled) {
            wm.cancelUniqueWork(PERIODIC_WORK)
            return
        }
        val netType = if (Repo.wifiOnlySync) NetworkType.UNMETERED else NetworkType.CONNECTED
        val req = PeriodicWorkRequestBuilder<SyncWorker>(2, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(netType).build())
            .build()
        wm.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun enqueueNow(ctx: Context) {
        val wm = WorkManager.getInstance(ctx.applicationContext)
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniqueWork(IMMEDIATE_WORK, ExistingWorkPolicy.KEEP, req)
    }
}
