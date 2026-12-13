package com.freedpi.proxy.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Schedules the background subscription refresh.
 *
 * The work runs every [INTERVAL_HOURS] hours, only with a working network, and
 * is enqueued as unique work with [ExistingPeriodicWorkPolicy.KEEP], so calling
 * this at every app start does not reset the schedule or add duplicates.
 *
 * Android may delay periodic work (Doze, battery saver). That is expected and is
 * why the tunnel itself never depends on this worker.
 */
object RefreshScheduler {

    private const val INTERVAL_HOURS = 6L
    private const val INITIAL_DELAY_MINUTES = 10L
    private const val BACKOFF_MINUTES = 30L

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<SubscriptionRefreshWorker>(
            INTERVAL_HOURS,
            TimeUnit.HOURS,
        )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build()
            )
            .setInitialDelay(INITIAL_DELAY_MINUTES, TimeUnit.MINUTES)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                BACKOFF_MINUTES,
                TimeUnit.MINUTES,
            )
            .build()

        runCatching {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                SubscriptionRefreshWorker.UNIQUE_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
