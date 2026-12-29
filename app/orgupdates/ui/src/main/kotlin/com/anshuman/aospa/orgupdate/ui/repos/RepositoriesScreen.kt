/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)

package com.anshuman.aospa.orgupdate.ui.repos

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anshuman.aospa.orgupdate.core.TimeFormatter
import com.anshuman.aospa.orgupdate.domain.model.RepoSummary
import com.anshuman.aospa.orgupdate.domain.model.SyncStatus
import com.anshuman.aospa.orgupdate.repository.OrgUpdatesRepository
import com.anshuman.aospa.orgupdate.ui.components.ExpressiveEmptyState
import com.anshuman.aospa.orgupdate.ui.components.ExpressiveLoadingView
import com.anshuman.aospa.orgupdate.ui.components.OrgTopAppBar
import com.anshuman.aospa.orgupdate.ui.components.StatusBanner
import com.anshuman.aospa.orgupdate.ui.components.repoIconForName
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class RepoSortOrder(val label: String) {
    RECENT("Recent"),
    NAME("Name"),
    STARS("Stars"),
}

data class RepositoriesUiState(
    val organizationName: String = "",
    val query: String = "",
    val sortOrder: RepoSortOrder = RepoSortOrder.RECENT,
    val repos: List<RepoSummary> = emptyList(),
    val totalCount: Int = 0,
    val syncStatus: SyncStatus = SyncStatus(),
)

class RepositoriesViewModel(
    private val repository: OrgUpdatesRepository,
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val sortOrder = MutableStateFlow(RepoSortOrder.RECENT)

    val uiState: StateFlow<RepositoriesUiState> = combine(
        repository.repositories,
        repository.syncStatus,
        searchQuery,
        sortOrder,
    ) { allRepos, status, query, sort ->
        val trimmed = query.trim().lowercase()
        val filtered = if (trimmed.isEmpty()) {
            allRepos
        } else {
            allRepos.filter { repo ->
                repo.name.lowercase().contains(trimmed) ||
                    repo.description.lowercase().contains(trimmed) ||
                    (repo.language?.lowercase()?.contains(trimmed) == true) ||
                    repo.topics.any { it.lowercase().contains(trimmed) }
            }
        }
        val sorted = when (sort) {
            RepoSortOrder.RECENT -> filtered.sortedByDescending { it.pushedAtMillis }
            RepoSortOrder.NAME -> filtered.sortedBy { it.name.lowercase() }
            RepoSortOrder.STARS -> filtered.sortedByDescending { it.stargazersCount }
        }
        RepositoriesUiState(
            organizationName = repository.appConfig.owner.organizationName,
            query = query,
            sortOrder = sort,
            repos = sorted,
            totalCount = allRepos.size,
            syncStatus = status,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RepositoriesUiState(
            organizationName = repository.appConfig.owner.organizationName,
        ),
    )

    fun onQueryChange(newQuery: String) {
        searchQuery.value = newQuery
    }

    fun onSortChange(order: RepoSortOrder) {
        sortOrder.value = order
    }

    fun refresh() {
        viewModelScope.launch {
            repository.syncOrganization(forceIgnoreEtag = false)
        }
    }
}

@Composable
fun RepositoriesScreen(
    viewModel: RepositoriesViewModel,
    onRepoClick: (repoName: String) -> Unit,
    listState: LazyListState = rememberLazyListState(),
) {
    val state by viewModel.uiState.collectAsState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val view = LocalView.current

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            OrgTopAppBar(
                title = "Repositories",
                subtitle = "${state.totalCount} public repositories in ${state.organizationName}",
                scrollBehavior = scrollBehavior,
                actions = {
                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            viewModel.refresh()
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh repositories",
                        )
                    }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { paddingValues ->
        PullToRefreshBox(
            isRefreshing = state.syncStatus.isRefreshing,
            onRefresh = { viewModel.refresh() },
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
                        item(key = "repo_status_banner") {
                            StatusBanner(
                                message = errorMsg,
                                isOffline = state.syncStatus.isOffline,
                                onRetry = { viewModel.refresh() },
                            )
                        }
                    }

                    item(key = "search_and_sort") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = state.query,
                                onValueChange = viewModel::onQueryChange,
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                shape = RoundedCornerShape(24.dp),
                                placeholder = { Text("Search repositories, languages, topics…") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = null,
                                    )
                                },
                                trailingIcon = {
                                    if (state.query.isNotEmpty()) {
                                        IconButton(onClick = { viewModel.onQueryChange("") }) {
                                            Icon(
                                                imageVector = Icons.Rounded.Clear,
                                                contentDescription = "Clear search",
                                            )
                                        }
                                    }
                                },
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(
                                    ButtonGroupDefaults.ConnectedSpaceBetween,
                                ),
                            ) {
                                val options = RepoSortOrder.entries
                                options.forEachIndexed { idx, order ->
                                    ToggleButton(
                                        checked = state.sortOrder == order,
                                        onCheckedChange = {
                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                            viewModel.onSortChange(order)
                                        },
                                        modifier = Modifier.weight(1f),
                                        shapes = when (idx) {
                                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                            options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                        },
                                    ) {
                                        Text(order.label, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }

                    when {
                        state.repos.isEmpty() && state.syncStatus.isRefreshing -> {
                            item(key = "repos_loading") {
                                ExpressiveLoadingView(label = "Discovering organization repositories…")
                            }
                        }

                        state.repos.isEmpty() -> {
                            item(key = "repos_empty") {
                                ExpressiveEmptyState(
                                    icon = Icons.Rounded.FolderOff,
                                    title = if (state.query.isNotBlank()) "No matching repositories" else "No repositories found",
                                    message = if (state.query.isNotBlank()) {
                                        "Try clearing your search filter."
                                    } else {
                                        "Pull down to sync public repositories from ${state.organizationName}."
                                    },
                                    actionLabel = if (state.query.isNotBlank()) "Clear search" else "Refresh",
                                    onAction = {
                                        if (state.query.isNotBlank()) {
                                            viewModel.onQueryChange("")
                                        } else {
                                            viewModel.refresh()
                                        }
                                    },
                                )
                            }
                        }

                        else -> {
                            items(
                                items = state.repos,
                                key = { it.id },
                            ) { repo ->
                                RepoListCard(
                                    repo = repo,
                                    onClick = { onRepoClick(repo.name) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RepoListCard(
    repo: RepoSummary,
    onClick: () -> Unit,
) {
    val view = LocalView.current

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onClick()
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
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = repoIconForName(repo.name, repo.language),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = repo.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Branch: ${repo.defaultBranch} · Updated ${TimeFormatter.formatRelative(repo.pushedAtMillis)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (repo.isArchived) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) {
                        Text(
                            text = "Archived",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            if (repo.description.isNotBlank()) {
                Text(
                    text = repo.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repo.language?.let { lang ->
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = lang,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = repo.stargazersCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AccountTree,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = repo.forksCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
