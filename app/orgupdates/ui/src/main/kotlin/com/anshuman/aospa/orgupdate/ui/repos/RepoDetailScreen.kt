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

import android.content.Intent
import android.net.Uri
import android.view.HapticFeedbackConstants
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Commit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anshuman.aospa.orgupdate.core.AppResult
import com.anshuman.aospa.orgupdate.core.AvatarImageLoader
import com.anshuman.aospa.orgupdate.core.TimeFormatter
import com.anshuman.aospa.orgupdate.domain.model.BranchInfo
import com.anshuman.aospa.orgupdate.domain.model.CommitSummary
import com.anshuman.aospa.orgupdate.domain.model.Contributor
import com.anshuman.aospa.orgupdate.domain.model.RepoSummary
import com.anshuman.aospa.orgupdate.repository.OrgUpdatesRepository
import com.anshuman.aospa.orgupdate.ui.components.AvatarImage
import com.anshuman.aospa.orgupdate.ui.components.ExpressiveEmptyState
import com.anshuman.aospa.orgupdate.ui.components.ExpressiveLoadingView
import com.anshuman.aospa.orgupdate.ui.components.OrgTopAppBar
import com.anshuman.aospa.orgupdate.ui.components.StatusBanner
import com.anshuman.aospa.orgupdate.ui.home.CommitFeedCard
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RepoDetailUiState(
    val repoName: String,
    val orgName: String,
    val repo: RepoSummary? = null,
    val selectedBranch: String? = null,
    val branches: List<BranchInfo> = emptyList(),
    val contributors: List<Contributor> = emptyList(),
    val commits: List<CommitSummary> = emptyList(),
    val isLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val hasMoreCommits: Boolean = false,
    val errorMessage: String? = null,
    val isOffline: Boolean = false,
)

class RepoDetailViewModel(
    private val repoName: String,
    private val repository: OrgUpdatesRepository,
) : ViewModel() {

    private var currentPage = 1

    private val _uiState = MutableStateFlow(
        RepoDetailUiState(
            repoName = repoName,
            orgName = repository.appConfig.owner.organizationName,
        ),
    )
    val uiState: StateFlow<RepoDetailUiState> = _uiState.asStateFlow()

    init {
        observeCachedMetadata()
        loadAll()
    }

    private fun observeCachedMetadata() {
        viewModelScope.launch {
            repository.observeRepo(repoName).collect { cachedRepo ->
                if (cachedRepo != null) {
                    _uiState.update {
                        it.copy(
                            repo = cachedRepo,
                            selectedBranch = it.selectedBranch ?: cachedRepo.defaultBranch,
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            val cachedCommits = repository.observeRepoCommits(repoName).firstOrNull().orEmpty()
            if (cachedCommits.isNotEmpty()) {
                _uiState.update { state ->
                    if (state.commits.isEmpty()) state.copy(commits = cachedCommits) else state
                }
            }
        }
    }

    fun loadAll() {
        viewModelScope.launch {
            currentPage = 1
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val branch = _uiState.value.selectedBranch ?: _uiState.value.repo?.defaultBranch

            coroutineScope {
                val branchesDeferred = async { repository.fetchRepoBranches(repoName) }
                val contributorsDeferred = async { repository.fetchRepoContributors(repoName) }
                val commitsDeferred = async {
                    repository.loadRepoCommitsPage(
                        repoName = repoName,
                        branch = branch,
                        page = 1,
                    )
                }

                val branchesRes = branchesDeferred.await()
                val contributorsRes = contributorsDeferred.await()
                val commitsRes = commitsDeferred.await()

                _uiState.update { current ->
                    val branches = (branchesRes as? AppResult.Success)?.data ?: current.branches
                    val contributors = (contributorsRes as? AppResult.Success)?.data ?: current.contributors
                    when (commitsRes) {
                        is AppResult.Success -> current.copy(
                            branches = branches,
                            contributors = contributors,
                            commits = commitsRes.data.commits,
                            hasMoreCommits = commitsRes.data.hasNextPage,
                            selectedBranch = current.selectedBranch
                                ?: current.repo?.defaultBranch
                                ?: branches.firstOrNull()?.name,
                            isLoading = false,
                            errorMessage = null,
                            isOffline = false,
                        )

                        is AppResult.Error -> current.copy(
                            branches = branches,
                            contributors = contributors,
                            isLoading = false,
                            errorMessage = commitsRes.message,
                            isOffline = commitsRes.isOffline,
                        )
                    }
                }
            }
        }
    }

    fun selectBranch(branchName: String) {
        if (branchName == _uiState.value.selectedBranch) return
        _uiState.update { it.copy(selectedBranch = branchName, commits = emptyList()) }
        loadAll()
    }

    fun loadMoreCommits() {
        val current = _uiState.value
        if (current.isLoadingMore || !current.hasMoreCommits) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true) }
            val nextPage = currentPage + 1
            when (
                val res = repository.loadRepoCommitsPage(
                    repoName = repoName,
                    branch = current.selectedBranch,
                    page = nextPage,
                )
            ) {
                is AppResult.Success -> {
                    currentPage = nextPage
                    _uiState.update { state ->
                        val existingShas = state.commits.mapTo(HashSet()) { it.sha }
                        val appended = state.commits + res.data.commits.filter { it.sha !in existingShas }
                        state.copy(
                            commits = appended,
                            hasMoreCommits = res.data.hasNextPage,
                            isLoadingMore = false,
                        )
                    }
                }

                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoadingMore = false,
                            errorMessage = res.message,
                            isOffline = res.isOffline,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun RepoDetailScreen(
    viewModel: RepoDetailViewModel,
    imageLoader: AvatarImageLoader,
    onBack: () -> Unit,
    onCommitClick: (repoName: String, sha: String) -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val context = LocalContext.current
    val view = LocalView.current

    val repoHtmlUrl = state.repo?.htmlUrl ?: "https://github.com/${state.orgName}/${state.repoName}"

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            OrgTopAppBar(
                title = state.repoName,
                subtitle = state.selectedBranch?.let { "Branch · $it" } ?: state.orgName,
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(repoHtmlUrl)))
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInNew,
                            contentDescription = "Open repository on GitHub",
                        )
                    }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { paddingValues ->
        PullToRefreshBox(
            isRefreshing = state.isLoading,
            onRefresh = { viewModel.loadAll() },
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 4.dp,
                        bottom = 48.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val errorMsg = state.errorMessage
                    if (!errorMsg.isNullOrBlank()) {
                        item(key = "repo_detail_error") {
                            StatusBanner(
                                message = errorMsg,
                                isOffline = state.isOffline,
                                onRetry = { viewModel.loadAll() },
                            )
                        }
                    }

                    // Repository overview & stats card
                    item(key = "repo_overview") {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            ),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                val desc = state.repo?.description.orEmpty()
                                if (desc.isNotBlank()) {
                                    Text(
                                        text = desc,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }

                                state.repo?.let { repo ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        StatPill(
                                            icon = Icons.Rounded.Star,
                                            label = "${repo.stargazersCount} stars",
                                            modifier = Modifier.weight(1f),
                                        )
                                        StatPill(
                                            icon = Icons.Rounded.AccountTree,
                                            label = "${repo.forksCount} forks",
                                            modifier = Modifier.weight(1f),
                                        )
                                        StatPill(
                                            icon = Icons.Rounded.BugReport,
                                            label = "${repo.openIssuesCount} issues",
                                            modifier = Modifier.weight(1f),
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "Updated ${TimeFormatter.formatRelative(repo.pushedAtMillis)}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        repo.language?.let { lang ->
                                            Surface(
                                                shape = RoundedCornerShape(50),
                                                color = MaterialTheme.colorScheme.secondaryContainer,
                                            ) {
                                                Text(
                                                    text = lang,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                )
                                            }
                                        }
                                    }
                                }

                                FilledTonalButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse(repoHtmlUrl)),
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(50),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.OpenInNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Open Repository on GitHub")
                                }
                            }
                        }
                    }

                    // Branches selector
                    if (state.branches.isNotEmpty()) {
                        item(key = "branches") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Branches (${state.branches.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items(state.branches, key = { it.name }) { branch ->
                                        FilterChip(
                                            selected = branch.name == state.selectedBranch,
                                            onClick = {
                                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                viewModel.selectBranch(branch.name)
                                            },
                                            label = { Text(branch.name, maxLines = 1) },
                                            shape = RoundedCornerShape(50),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Contributors strip
                    if (state.contributors.isNotEmpty()) {
                        item(key = "contributors") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Contributors",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    items(state.contributors, key = { it.login }) { contributor ->
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = MaterialTheme.colorScheme.surfaceContainer,
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(
                                                    start = 6.dp,
                                                    end = 12.dp,
                                                    top = 6.dp,
                                                    bottom = 6.dp,
                                                ),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                AvatarImage(
                                                    url = contributor.avatarUrl,
                                                    fallbackLabel = contributor.login,
                                                    imageLoader = imageLoader,
                                                    size = 26.dp,
                                                )
                                                Text(
                                                    text = "${contributor.login} (${contributor.contributions})",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Commit history section
                    item(key = "commit_history_header") {
                        Text(
                            text = "Commit History",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }

                    when {
                        state.commits.isEmpty() && state.isLoading -> {
                            item(key = "commits_loading") {
                                ExpressiveLoadingView(label = "Loading commits…")
                            }
                        }

                        state.commits.isEmpty() -> {
                            item(key = "commits_empty") {
                                ExpressiveEmptyState(
                                    icon = Icons.Rounded.Commit,
                                    title = "No commits found",
                                    message = "This branch has no commits yet or could not be fetched.",
                                    actionLabel = "Reload",
                                    onAction = { viewModel.loadAll() },
                                )
                            }
                        }

                        else -> {
                            items(
                                items = state.commits,
                                key = { it.sha },
                            ) { commit ->
                                CommitFeedCard(
                                    commit = commit,
                                    imageLoader = imageLoader,
                                    onCommitClick = { onCommitClick(state.repoName, commit.sha) },
                                    showRepoBadge = false,
                                )
                            }

                            if (state.hasMoreCommits) {
                                item(key = "repo_load_more") {
                                    Box(
                                        modifier = Modifier.fillMaxWidth(),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        FilledTonalButton(
                                            onClick = { viewModel.loadMoreCommits() },
                                            enabled = !state.isLoadingMore,
                                            shape = RoundedCornerShape(50),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ExpandMore,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(if (state.isLoadingMore) "Loading…" else "Load older commits")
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
private fun StatPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
