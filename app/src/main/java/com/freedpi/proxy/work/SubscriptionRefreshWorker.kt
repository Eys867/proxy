package com.freedpi.proxy.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.freedpi.proxy.data.db.AppDatabase
import com.freedpi.proxy.data.subscriptions.SubscriptionManager

/**
 * Refreshes every subscription in the background.
 *
 * The manager already does mirror failover, validation, cache fallback and the
 * latency test, so the worker only orchestrates and reports a result:
 * success when at least one source answered, retry when every source failed.
 */
class SubscriptionRefreshWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val database = AppDatabase.get(applicationContext)
        val manager = SubscriptionManager(
            sourceDao = database.subscriptionSourceDao(),
            mirrorDao = database.mirrorMetricDao(),
            nodeDao = database.proxyNodeDao(),
        )

        return try {
            val results = manager.refreshAll()
            when {
                results.isEmpty() -> Result.success()
                results.any { it.errorSummary == null } -> Result.success()
                else -> Result.retry()
            }
        } catch (error: Throwable) {
            Result.retry()
        }
    }

    companion object {
        const val UNIQUE_NAME = "freedpi_subscription_refresh"
    }
}
