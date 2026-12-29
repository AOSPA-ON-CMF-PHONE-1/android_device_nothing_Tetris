/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)

package com.anshuman.aospa.orgupdate.ui.home

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Commit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anshuman.aospa.orgupdate.core.AvatarImageLoader
import com.anshuman.aospa.orgupdate.core.TimeFormatter
import com.anshuman.aospa.orgupdate.domain.model.CommitSummary
import com.anshuman.aospa.orgupdate.ui.components.AvatarImage
import com.anshuman.aospa.orgupdate.ui.components.ExpressiveEmptyState
import com.anshuman.aospa.orgupdate.ui.components.ExpressiveLoadingView
import com.anshuman.aospa.orgupdate.ui.components.OrgTopAppBar
import com.anshuman.aospa.orgupdate.ui.components.StatusBanner
import com.anshuman.aospa.orgupdate.ui.components.repoIconForName

/**
 * Clean, minimal Home screen focused exclusively on live organization-wide updates:
 * displays the latest 10 commits across all discovered repositories sorted by timestamp.
 */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    imageLoader: AvatarImageLoader,
    onCommitClick: (repoName: String, sha: String) -> Unit,
    onRepoClick: (repoName: String) -> Unit,
    onOpenSettings: () -> Unit,
    listState: LazyListState = rememberLazyListState(),
) {
    val state by viewModel.uiState.collectAsState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val view = LocalView.current

    val subtitle = buildString {
        append(state.organizationName)
        state.lastSyncedAtMillis?.let {
            append(" · Updated ")
            append(TimeFormatter.formatRelative(it))
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            OrgTopAppBar(
                title = "Live Updates",
                subtitle = subtitle,
                scrollBehavior = scrollBehavior,
                actions = {
                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            viewModel.refresh(forceIgnoreEtag = true)
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh updates",
                        )
                    }
                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onOpenSettings()
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Sync and appearance settings",
                        )
                    }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { paddingValues ->
        PullToRefreshBox(
            isRefreshing = state.syncStatus.isRefreshing,
            onRefresh = { viewModel.refresh(forceIgnoreEtag = false) },
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 4.dp,
                        bottom = 112.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val errorMsg = state.syncStatus.errorMessage
                    if (!errorMsg.isNullOrBlank()) {
                        item(key = "status_banner") {
                            StatusBanner(
                                message = errorMsg,
                                isOffline = state.syncStatus.isOffline,
                                onRetry = { viewModel.refresh(forceIgnoreEtag = false) },
                            )
                        }
                    }

                    if (state.syncStatus.newCommitsDetected > 0) {
                        item(key = "new_commits_badge") {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                            ) {
                                Text(
                                    text = "${state.syncStatus.newCommitsDetected} new update(s) synced",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }

                    when {
                        state.commits.isEmpty() && state.syncStatus.isRefreshing -> {
                            item(key = "loading") {
                                ExpressiveLoadingView(
                                    label = "Discovering repositories & latest commits…",
                                )
                            }
                        }

                        state.commits.isEmpty() -> {
                            item(key = "empty") {
                                ExpressiveEmptyState(
                                    icon = Icons.Rounded.Commit,
                                    title = "No updates loaded yet",
                                    message = "Pull down or tap Refresh to fetch the latest commits across ${state.organizationName}.",
                                    actionLabel = "Refresh",
                                    onAction = { viewModel.refresh(forceIgnoreEtag = true) },
                                )
                            }
                        }

                        else -> {
                            item(key = "feed_header") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Latest ${state.commits.size} organization commits",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    state.syncStatus.rateLimit?.let { rl ->
                                        Text(
                                            text = "API ${rl.remaining}/${rl.limit}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                        )
                                    }
                                }
                            }

                            items(
                                items = state.commits,
                                key = { "${it.repoName}:${it.sha}" },
                            ) { commit ->
                                CommitFeedCard(
                                    commit = commit,
                                    imageLoader = imageLoader,
                                    onCommitClick = { onCommitClick(commit.repoName, commit.sha) },
                                    onRepoClick = { onRepoClick(commit.repoName) },
                                )
                            }

                            if (state.hasMore) {
                                item(key = "load_more") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        FilledTonalButton(
                                            onClick = {
                                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                viewModel.loadMore()
                                            },
                                            shape = RoundedCornerShape(50),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ExpandMore,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = "Load more (${state.totalCachedCommits - state.commits.size} remaining)",
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CommitFeedCard(
    commit: CommitSummary,
    imageLoader: AvatarImageLoader,
    onCommitClick: () -> Unit,
    onRepoClick: (() -> Unit)? = null,
    showRepoBadge: Boolean = true,
) {
    val view = LocalView.current

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onCommitClick()
            },
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (showRepoBadge) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .let { mod ->
                                if (onRepoClick != null) {
                                    mod.clickable {
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        onRepoClick()
                                    }
                                } else {
                                    mod
                                }
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = repoIconForName(commit.repoName),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = commit.repoName,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Text(
                        text = commit.shortSha,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            Text(
                text = commit.messageSubject,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    AvatarImage(
                        url = commit.authorAvatarUrl,
                        fallbackLabel = commit.authorName,
                        imageLoader = imageLoader,
                        size = 24.dp,
                    )
                    Text(
                        text = commit.authorName,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.width(8.dp))

                Text(
                    text = TimeFormatter.formatRelative(commit.timestampMillis),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}
