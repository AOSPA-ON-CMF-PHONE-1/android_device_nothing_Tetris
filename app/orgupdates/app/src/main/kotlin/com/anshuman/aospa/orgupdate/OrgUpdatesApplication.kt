/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate

import android.app.Application
import com.anshuman.aospa.orgupdate.core.AvatarImageLoader
import com.anshuman.aospa.orgupdate.data.local.OrgDatabase
import com.anshuman.aospa.orgupdate.data.prefs.SyncPreferencesStore
import com.anshuman.aospa.orgupdate.deviceconfig.AndroidDeviceConfigProvider
import com.anshuman.aospa.orgupdate.network.GitHubApiClient
import com.anshuman.aospa.orgupdate.repository.AppContainerContract
import com.anshuman.aospa.orgupdate.repository.OrgSyncWorker
import com.anshuman.aospa.orgupdate.repository.OrgUpdatesContainerProvider
import com.anshuman.aospa.orgupdate.repository.OrgUpdatesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

class OrgUpdatesAppContainer(app: Application) : AppContainerContract {

    val preferencesStore = SyncPreferencesStore(app)
    val configProvider = AndroidDeviceConfigProvider(app)
    val appConfig = configProvider.loadConfig()

    private val httpCache = Cache(
        directory = File(app.cacheDir, "github_http_cache"),
        maxSize = 32L * 1024L * 1024L,
    )

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .cache(httpCache)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val imageLoader = AvatarImageLoader(okHttpClient)

    val database = OrgDatabase.getInstance(app)

    val apiClient = GitHubApiClient(
        httpClient = okHttpClient,
        tokenProvider = { preferencesStore.getAuthToken() },
    )

    override val repository = OrgUpdatesRepository(
        appConfig = appConfig,
        api = apiClient,
        database = database,
        prefs = preferencesStore,
    )
}

class OrgUpdatesApplication : Application(), OrgUpdatesContainerProvider {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val appContainer: OrgUpdatesAppContainer by lazy {
        OrgUpdatesAppContainer(this)
    }

    override fun onCreate() {
        super.onCreate()
        // Schedule WorkManager background synchronization using the persisted interval.
        appScope.launch {
            val intervalMin = runCatching {
                appContainer.preferencesStore.settings.first().refreshIntervalMinutes
            }.getOrDefault(SyncPreferencesStore.DEFAULT_INTERVAL_MIN)
            OrgSyncWorker.schedule(this@OrgUpdatesApplication, intervalMin)
        }
    }
}
