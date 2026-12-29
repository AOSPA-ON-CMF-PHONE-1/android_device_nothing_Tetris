/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate.repository

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.anshuman.aospa.orgupdate.core.AppResult
import java.util.concurrent.TimeUnit

/**
 * Periodic WorkManager synchronization worker respecting Android battery optimization and
 * GitHub API rate limits (via ETag conditional requests).
 */
class OrgSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val provider = applicationContext as? OrgUpdatesContainerProvider ?: return Result.failure()
        return when (val res = provider.appContainer.repository.syncOrganization(forceIgnoreEtag = false)) {
            is AppResult.Success -> Result.success()
            is AppResult.Error -> {
                if (res.isRateLimited || runAttemptCount >= 2) {
                    Result.success()
                } else if (res.isOffline) {
                    Result.retry()
                } else {
                    Result.retry()
                }
            }
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "aospa_org_updates_periodic_sync"

        fun schedule(context: Context, intervalMinutes: Int) {
            val safeMinutes = intervalMinutes.coerceIn(15, 720).toLong()
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()

            val request = PeriodicWorkRequestBuilder<OrgSyncWorker>(
                repeatInterval = safeMinutes,
                repeatIntervalTimeUnit = TimeUnit.MINUTES,
                flexTimeInterval = (safeMinutes / 3L).coerceAtLeast(5L),
                flexTimeIntervalUnit = TimeUnit.MINUTES,
            )
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }
    }
}

/** Implemented by the Application class so workers can access the singleton container cleanly. */
interface OrgUpdatesContainerProvider {
    val appContainer: AppContainerContract
}

interface AppContainerContract {
    val repository: OrgUpdatesRepository
}
