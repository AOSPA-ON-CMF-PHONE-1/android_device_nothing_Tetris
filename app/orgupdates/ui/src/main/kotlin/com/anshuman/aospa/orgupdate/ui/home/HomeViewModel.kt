/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anshuman.aospa.orgupdate.data.prefs.SyncPreferencesStore
import com.anshuman.aospa.orgupdate.domain.aggregator.CommitAggregator
import com.anshuman.aospa.orgupdate.domain.model.CommitSummary
import com.anshuman.aospa.orgupdate.domain.model.SyncSettings
import com.anshuman.aospa.orgupdate.domain.model.SyncStatus
import com.anshuman.aospa.orgupdate.repository.OrgUpdatesRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val organizationName: String = "",
    val commits: List<CommitSummary> = emptyList(),
    val totalCachedCommits: Int = 0,
    val hasMore: Boolean = false,
    val visibleCount: Int = CommitAggregator.DEFAULT_FEED_SIZE,
    val syncStatus: SyncStatus = SyncStatus(),
    val lastSyncedAtMillis: Long? = null,
    val isInitialLoad: Boolean = true,
)

class HomeViewModel(
    private val repository: OrgUpdatesRepository,
    private val prefs: SyncPreferencesStore,
) : ViewModel() {

    private val visibleCount = MutableStateFlow(CommitAggregator.DEFAULT_FEED_SIZE)
    private val hasAttemptedSync = MutableStateFlow(false)

    val uiState: StateFlow<HomeUiState> = combine(
        repository.allCommits,
        repository.syncStatus,
        prefs.lastSyncedAtMillis,
        visibleCount,
        hasAttemptedSync,
    ) { allCommits, status, lastSynced, count, attempted ->
        val slice = CommitAggregator.sliceFeed(allCommits, count)
        HomeUiState(
            organizationName = repository.appConfig.owner.organizationName,
            commits = slice.items,
            totalCachedCommits = slice.totalAvailable,
            hasMore = slice.hasMore,
            visibleCount = count,
            syncStatus = status,
            lastSyncedAtMillis = status.lastSyncedAtMillis ?: lastSynced,
            isInitialLoad = !attempted && allCommits.isEmpty() && status.isRefreshing,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HomeUiState(
            organizationName = repository.appConfig.owner.organizationName,
        ),
    )

    val settings: StateFlow<SyncSettings> = prefs.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SyncSettings(),
    )

    init {
        refresh(forceIgnoreEtag = false)
        startForegroundPolling()
    }

    fun refresh(forceIgnoreEtag: Boolean = false) {
        viewModelScope.launch {
            repository.syncOrganization(forceIgnoreEtag = forceIgnoreEtag)
            hasAttemptedSync.value = true
        }
    }

    fun loadMore() {
        visibleCount.value += CommitAggregator.DEFAULT_FEED_SIZE
    }

    /**
     * Foreground auto-refresh loop using ETag conditional polling while the app is open,
     * respecting the user's configured refresh interval (clamped >= 2 minutes in foreground
     * to avoid wasting GitHub API quota).
     */
    private fun startForegroundPolling() {
        viewModelScope.launch {
            while (true) {
                val intervalMin = prefs.settings.first().refreshIntervalMinutes
                val pollDelayMs = (intervalMin.coerceAtLeast(2) * 60_000L).coerceAtMost(30 * 60_000L)
                delay(pollDelayMs)
                repository.syncOrganization(forceIgnoreEtag = false)
            }
        }
    }
}
