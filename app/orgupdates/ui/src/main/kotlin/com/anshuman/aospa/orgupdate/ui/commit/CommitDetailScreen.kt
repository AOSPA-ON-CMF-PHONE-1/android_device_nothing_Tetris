/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)

package com.anshuman.aospa.orgupdate.ui.commit

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Comment
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.anshuman.aospa.orgupdate.core.AppResult
import com.anshuman.aospa.orgupdate.core.AvatarImageLoader
import com.anshuman.aospa.orgupdate.core.TimeFormatter
import com.anshuman.aospa.orgupdate.domain.diff.SyntaxTokenizer
import com.anshuman.aospa.orgupdate.domain.model.CommitComment
import com.anshuman.aospa.orgupdate.domain.model.CommitDetail
import com.anshuman.aospa.orgupdate.domain.model.CommitFileChange
import com.anshuman.aospa.orgupdate.domain.model.DiffLine
import com.anshuman.aospa.orgupdate.domain.model.DiffLineType
import com.anshuman.aospa.orgupdate.domain.model.FileChangeStatus
import com.anshuman.aospa.orgupdate.repository.OrgUpdatesRepository
import com.anshuman.aospa.orgupdate.ui.components.AvatarImage
import com.anshuman.aospa.orgupdate.ui.components.ExpressiveEmptyState
import com.anshuman.aospa.orgupdate.ui.components.ExpressiveLoadingView
import com.anshuman.aospa.orgupdate.ui.components.OrgTopAppBar
import com.anshuman.aospa.orgupdate.ui.components.StatusBanner
import com.anshuman.aospa.orgupdate.ui.components.repoIconForName
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CommitDetailUiState(
    val repoName: String,
    val sha: String,
    val detail: CommitDetail? = null,
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val isOffline: Boolean = false,
)

class CommitDetailViewModel(
    private val repoName: String,
    private val sha: String,
    private val repository: OrgUpdatesRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CommitDetailUiState(repoName = repoName, sha = sha))
    val uiState: StateFlow<CommitDetailUiState> = _uiState.asStateFlow()

    init {
        load(forceRefresh = false)
    }

    fun load(forceRefresh: Boolean) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.loadCommitDetail(repoName, sha, forceRefresh)) {
                is AppResult.Success -> _uiState.update {
                    it.copy(
                        detail = res.data,
                        isLoading = false,
                        errorMessage = null,
                        isOffline = false,
                    )
                }

                is AppResult.Error -> _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = res.message,
                        isOffline = res.isOffline,
                    )
                }
            }
        }
    }
}

/**
 * Full in-app GitHub-style Commit Details & Syntax-Aware Code Diff Viewer.
 * Keeps all commit inspection, parent navigation, comments, and diffs strictly in-app.
 */
@Composable
fun CommitDetailScreen(
    viewModel: CommitDetailViewModel,
    imageLoader: AvatarImageLoader,
    onBack: () -> Unit,
    onRepoClick: (repoName: String) -> Unit,
    onParentCommitClick: (repoName: String, parentSha: String) -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val context = LocalContext.current
    val view = LocalView.current

    // Track per-file expansion state; auto-expand first 5 small files so large commits stay snappy.
    val expandedFiles = remember(state.detail?.summary?.sha) {
        mutableStateMapOf<String, Boolean>().apply {
            state.detail?.files?.forEachIndexed { idx, file ->
                put(file.filename, idx < 5 && !file.isBinary && file.changes <= 250)
            }
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            OrgTopAppBar(
                title = "Commit ${state.sha.take(7)}",
                subtitle = state.repoName,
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
                            copyToClipboard(context, "Commit SHA", state.sha)
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy commit SHA",
                        )
                    }
                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            viewModel.load(forceRefresh = true)
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Reload commit",
                        )
                    }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentAlignment = Alignment.TopCenter,
        ) {
            val detail = state.detail
            when {
                detail == null && state.isLoading -> {
                    ExpressiveLoadingView(label = "Loading commit details & diffs…")
                }

                detail == null -> {
                    Box(modifier = Modifier.padding(16.dp)) {
                        ExpressiveEmptyState(
                            icon = Icons.Rounded.Code,
                            title = "Could not load commit",
                            message = state.errorMessage ?: "Commit details are unavailable offline.",
                            actionLabel = "Retry",
                            onAction = { viewModel.load(forceRefresh = true) },
                        )
                    }
                }

                else -> {
                    val allExpanded = detail.files.isNotEmpty() &&
                        detail.files.all { expandedFiles[it.filename] == true }

                    LazyColumn(
                        modifier = Modifier
                            .widthIn(max = 860.dp)
                            .fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = 56.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val errorMsg = state.errorMessage
                        if (!errorMsg.isNullOrBlank()) {
                            item(key = "commit_error_banner") {
                                StatusBanner(
                                    message = errorMsg,
                                    isOffline = state.isOffline,
                                    onRetry = { viewModel.load(forceRefresh = true) },
                                )
                            }
                        }

                        // Commit metadata & full message card
                        item(key = "commit_header_card") {
                            CommitMetadataCard(
                                detail = detail,
                                imageLoader = imageLoader,
                                onRepoClick = { onRepoClick(detail.summary.repoName) },
                                onCopySha = { copyToClipboard(context, "Commit SHA", detail.summary.sha) },
                                onParentClick = { parentSha ->
                                    onParentCommitClick(detail.summary.repoName, parentSha)
                                },
                            )
                        }

                        // Diff summary & expand/collapse all bar
                        item(key = "files_summary_bar") {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                ),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${detail.files.size} changed file(s)",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = "${detail.addedFilesCount} added · ${detail.modifiedFilesCount} modified · ${detail.deletedFilesCount} deleted",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        DiffDeltaChip(
                                            additions = detail.totalAdditions,
                                            deletions = detail.totalDeletions,
                                        )
                                        if (detail.files.isNotEmpty()) {
                                            IconButton(
                                                onClick = {
                                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                    val target = !allExpanded
                                                    detail.files.forEach { expandedFiles[it.filename] = target }
                                                },
                                            ) {
                                                Icon(
                                                    imageVector = if (allExpanded) {
                                                        Icons.Rounded.UnfoldLess
                                                    } else {
                                                        Icons.Rounded.UnfoldMore
                                                    },
                                                    contentDescription = if (allExpanded) "Collapse all files" else "Expand all files",
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // File-by-file diffs (lazy flattened so large diffs never freeze UI)
                        detail.files.forEach { file ->
                            val isExpanded = expandedFiles[file.filename] ?: false
                            item(key = "file_header:${file.filename}") {
                                DiffFileHeaderCard(
                                    file = file,
                                    expanded = isExpanded,
                                    onToggle = {
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        expandedFiles[file.filename] = !isExpanded
                                    },
                                    onCopyDiff = {
                                        val payload = file.rawPatch ?: file.filename
                                        copyToClipboard(context, file.filename, payload)
                                    },
                                )
                            }

                            if (isExpanded) {
                                item(key = "file_diff_body:${file.filename}") {
                                    DiffFileContentBlock(file = file)
                                }
                            }
                        }

                        // Commit comments section
                        if (detail.comments.isNotEmpty()) {
                            item(key = "comments_header") {
                                Row(
                                    modifier = Modifier.padding(top = 8.dp, start = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Comment,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = "Commit Comments (${detail.comments.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }

                            items(
                                items = detail.comments,
                                key = { "comment:${it.id}" },
                            ) { comment ->
                                CommitCommentCard(
                                    comment = comment,
                                    imageLoader = imageLoader,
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
private fun CommitMetadataCard(
    detail: CommitDetail,
    imageLoader: AvatarImageLoader,
    onRepoClick: () -> Unit,
    onCopySha: () -> Unit,
    onParentClick: (String) -> Unit,
) {
    val summary = detail.summary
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
            // Repo badge + SHA pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onRepoClick),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = repoIconForName(summary.repoName),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = summary.repoName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onCopySha),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = summary.shortSha,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy SHA",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }

            // Full commit subject + body
            Text(
                text = summary.messageSubject,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )

            if (summary.messageBody.isNotBlank()) {
                Text(
                    text = summary.messageBody,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // Author & committer info
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AvatarImage(
                    url = summary.authorAvatarUrl,
                    fallbackLabel = summary.authorName,
                    imageLoader = imageLoader,
                    size = 40.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = buildString {
                            append(summary.authorName)
                            summary.authorLogin?.takeIf { it != summary.authorName }?.let {
                                append(" (@$it)")
                            }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${TimeFormatter.formatAbsolute(summary.timestampMillis)} (${TimeFormatter.formatRelative(summary.timestampMillis)})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (summary.committerName != summary.authorName) {
                        Text(
                            text = "Committed by ${summary.committerName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Full SHA & parent commits
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "SHA: ${summary.sha}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (detail.parents.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = if (detail.parents.size == 1) "Parent:" else "Parents:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        detail.parents.forEach { parent ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onParentClick(parent.sha) },
                            ) {
                                Text(
                                    text = parent.shortSha,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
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
private fun DiffFileHeaderCard(
    file: CommitFileChange,
    expanded: Boolean,
    onToggle: () -> Unit,
    onCopyDiff: () -> Unit,
) {
    val (statusLabel, statusContainer, statusText) = when (file.status) {
        FileChangeStatus.ADDED -> Triple("A", Color(0xFF1B5E20).copy(alpha = 0.22f), Color(0xFF2E7D32))
        FileChangeStatus.REMOVED -> Triple("D", Color(0xFFB71C1C).copy(alpha = 0.22f), Color(0xFFC62828))
        FileChangeStatus.RENAMED -> Triple("R", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
        else -> Triple("M", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onToggle),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(statusContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = statusText,
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.filename,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!file.previousFilename.isNullOrBlank()) {
                    Text(
                        text = "from ${file.previousFilename}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            DiffDeltaChip(additions = file.additions, deletions = file.deletions)

            if (!file.rawPatch.isNullOrBlank()) {
                IconButton(
                    onClick = onCopyDiff,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Copy file diff",
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "Collapse" else "Expand",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DiffFileContentBlock(file: CommitFileChange) {
    val isDark = isSystemInDarkTheme() || MaterialTheme.colorScheme.background.red < 0.2f
    val hScroll = rememberScrollState()

    val addedBg = if (isDark) Color(0xFF122E1A) else Color(0xFFE6FFEC)
    val removedBg = if (isDark) Color(0xFF331419) else Color(0xFFFFEBE9)
    val hunkBg = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    val gutterColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ),
    ) {
        when {
            file.isBinary -> {
                Text(
                    text = "Binary file changed — inline text diff is not available.",
                    style = MaterialTheme.typography.bodySmall,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp),
                )
            }

            file.hunks.isEmpty() -> {
                Text(
                    text = if (file.isTruncated) {
                        "Diff omitted by GitHub API because this file change is very large (${file.changes} lines)."
                    } else {
                        "File metadata or mode changed without text line hunks."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp),
                )
            }

            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(hScroll)
                        .padding(vertical = 6.dp),
                ) {
                    file.hunks.forEach { hunk ->
                        Text(
                            text = hunk.header,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                            ),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(hunkBg)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )

                        hunk.lines.forEach { line ->
                            DiffCodeRow(
                                line = line,
                                filename = file.filename,
                                isDark = isDark,
                                addedBg = addedBg,
                                removedBg = removedBg,
                                gutterColor = gutterColor,
                            )
                        }
                    }

                    if (file.isTruncated) {
                        Text(
                            text = "Large diff truncated to preserve smooth scrolling.",
                            style = MaterialTheme.typography.labelSmall,
                            fontStyle = FontStyle.Italic,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiffCodeRow(
    line: DiffLine,
    filename: String,
    isDark: Boolean,
    addedBg: Color,
    removedBg: Color,
    gutterColor: Color,
) {
    val bg = when (line.type) {
        DiffLineType.ADDED -> addedBg
        DiffLineType.REMOVED -> removedBg
        else -> Color.Transparent
    }
    val prefix = when (line.type) {
        DiffLineType.ADDED -> "+"
        DiffLineType.REMOVED -> "-"
        DiffLineType.CONTEXT -> " "
        DiffLineType.META -> " "
        DiffLineType.HUNK_HEADER -> "@"
    }
    val prefixColor = when (line.type) {
        DiffLineType.ADDED -> if (isDark) Color(0xFF56D364) else Color(0xFF1A7F37)
        DiffLineType.REMOVED -> if (isDark) Color(0xFFFF7B72) else Color(0xFFCF222E)
        else -> gutterColor
    }
    val baseTextColor = MaterialTheme.colorScheme.onSurface
    val highlighted = remember(line.content, filename, isDark) {
        highlightCodeLine(line.content, filename, baseTextColor, isDark)
    }

    Row(
        modifier = Modifier
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 1.5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = line.oldLineNumber?.toString()?.padStart(4) ?: "    ",
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
            ),
            color = gutterColor,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = line.newLineNumber?.toString()?.padStart(4) ?: "    ",
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
            ),
            color = gutterColor,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = prefix,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            ),
            color = prefixColor,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = highlighted,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
            ),
            softWrap = false,
            maxLines = 1,
        )
    }
}

private fun highlightCodeLine(
    line: String,
    filename: String,
    baseColor: Color,
    isDark: Boolean,
): AnnotatedString {
    val tokens = SyntaxTokenizer.tokenize(line, filename)
    if (tokens.isEmpty()) return AnnotatedString(line)

    val keywordColor = if (isDark) Color(0xFFFF7B72) else Color(0xFFCF222E)
    val typeColor = if (isDark) Color(0xFF79C0FF) else Color(0xFF0550AE)
    val stringColor = if (isDark) Color(0xFFA5D6FF) else Color(0xFF0A3069)
    val commentColor = if (isDark) Color(0xFF8B949E) else Color(0xFF6E7781)
    val numberColor = if (isDark) Color(0xFFD2A8FF) else Color(0xFF8250DF)
    val annotationColor = if (isDark) Color(0xFFFFA657) else Color(0xFF953800)

    return buildAnnotatedString {
        append(line)
        for (token in tokens) {
            val style = when (token.kind) {
                SyntaxTokenizer.TokenKind.KEYWORD -> SpanStyle(color = keywordColor, fontWeight = FontWeight.Medium)
                SyntaxTokenizer.TokenKind.TYPE -> SpanStyle(color = typeColor)
                SyntaxTokenizer.TokenKind.STRING -> SpanStyle(color = stringColor)
                SyntaxTokenizer.TokenKind.COMMENT -> SpanStyle(color = commentColor, fontStyle = FontStyle.Italic)
                SyntaxTokenizer.TokenKind.NUMBER -> SpanStyle(color = numberColor)
                SyntaxTokenizer.TokenKind.ANNOTATION -> SpanStyle(color = annotationColor)
                SyntaxTokenizer.TokenKind.PLAIN -> SpanStyle(color = baseColor)
            }
            addStyle(style, token.start, token.end)
        }
    }
}

@Composable
private fun DiffDeltaChip(additions: Int, deletions: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (additions > 0) {
            Text(
                text = "+$additions",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFF2E7D32),
            )
        }
        if (deletions > 0) {
            Text(
                text = "-$deletions",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFFC62828),
            )
        }
    }
}

@Composable
private fun CommitCommentCard(
    comment: CommitComment,
    imageLoader: AvatarImageLoader,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AvatarImage(
                    url = comment.authorAvatarUrl,
                    fallbackLabel = comment.authorLogin,
                    imageLoader = imageLoader,
                    size = 24.dp,
                )
                Text(
                    text = comment.authorLogin,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = TimeFormatter.formatRelative(comment.createdAtMillis),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!comment.path.isNullOrBlank()) {
                val loc = if (comment.line != null) "${comment.path}:${comment.line}" else comment.path
                Text(
                    text = loc,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = comment.body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
}
