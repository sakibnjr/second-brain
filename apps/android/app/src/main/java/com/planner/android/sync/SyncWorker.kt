package com.planner.android.sync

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
import java.util.concurrent.TimeUnit

class SyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val client = SupabaseClient.getInstance(applicationContext)
        val syncResult = client.syncNow()
        return if (syncResult.isSuccess) {
            Result.success()
        } else {
            val err = syncResult.exceptionOrNull()?.message ?: ""
            if (runAttemptCount >= 3 ||
                err.contains("expired", ignoreCase = true) ||
                err.contains("Offline", ignoreCase = true) ||
                err.contains("Not authenticated", ignoreCase = true)
            ) {
                Result.failure()
            } else {
                Result.retry()
            }
        }
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "second_brain_periodic_sync"
        private const val IMMEDIATE_WORK_NAME = "second_brain_immediate_sync"

        fun schedulePeriodicSync(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            // 30 minutes periodic background sync
            val periodicRequest = PeriodicWorkRequestBuilder<SyncWorker>(30, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                periodicRequest
            )
        }

        fun enqueueImmediateSync(context: Context) {
            if (!SupabaseClient.getInstance(context).userProfile.value.isLoggedIn) return

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val oneTimeRequest = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                oneTimeRequest
            )
        }
    }
}
