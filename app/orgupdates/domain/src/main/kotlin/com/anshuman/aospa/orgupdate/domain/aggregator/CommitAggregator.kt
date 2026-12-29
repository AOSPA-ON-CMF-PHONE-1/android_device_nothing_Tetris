/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate.domain.aggregator

import com.anshuman.aospa.orgupdate.domain.model.CommitSummary

/**
 * Aggregates commits from all repositories in an organization into one deduplicated,
 * strictly timestamp-ordered timeline with deterministic pagination.
 */
object CommitAggregator {

    const val DEFAULT_FEED_SIZE: Int = 10

    fun mergeAndSort(commits: Collection<CommitSummary>): List<CommitSummary> {
        if (commits.isEmpty()) return emptyList()
        val deduped = LinkedHashMap<Pair<String, String>, CommitSummary>(commits.size)
        for (commit in commits) {
            val key = commit.repoName to commit.sha
            val existing = deduped[key]
            if (existing == null || commit.timestampMillis > existing.timestampMillis) {
                deduped[key] = commit
            }
        }
        return deduped.values.sortedWith(
            compareByDescending<CommitSummary> { it.timestampMillis }
                .thenBy { it.repoName }
                .thenBy { it.sha },
        )
    }

    fun sliceFeed(
        allCommits: List<CommitSummary>,
        visibleCount: Int = DEFAULT_FEED_SIZE,
    ): FeedSlice {
        val sorted = mergeAndSort(allCommits)
        val safeCount = visibleCount.coerceAtLeast(DEFAULT_FEED_SIZE)
        val items = sorted.take(safeCount)
        return FeedSlice(
            items = items,
            totalAvailable = sorted.size,
            hasMore = sorted.size > items.size,
        )
    }

    fun countNewCommits(
        previous: Collection<CommitSummary>,
        fresh: Collection<CommitSummary>,
    ): Int {
        if (fresh.isEmpty()) return 0
        val existingKeys = previous.mapTo(HashSet(previous.size)) { it.repoName to it.sha }
        return fresh.count { (it.repoName to it.sha) !in existingKeys }
    }

    data class FeedSlice(
        val items: List<CommitSummary>,
        val totalAvailable: Int,
        val hasMore: Boolean,
    )
}
