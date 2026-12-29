/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate.domain.model

/** Permanent organization owner profile (never overridden by device maintainer settings). */
data class OwnerProfileConfig(
    val organizationName: String,
    val ownerName: String,
    val ownerGithubHandle: String,
    val ownerGithubUrl: String,
    val ownerBio: String,
    val projectDescription: String,
    val organizationUrl: String,
)

/** Device-specific maintainer and hardware metadata configured by the device tree. */
data class DeviceMaintainerConfig(
    val deviceName: String,
    val deviceCodename: String,
    val maintainerName: String,
    val romVersion: String,
    val appVersionName: String,
    val appVersionCode: Long,
)

data class AppConfig(
    val owner: OwnerProfileConfig,
    val device: DeviceMaintainerConfig,
)

data class OrganizationProfile(
    val login: String,
    val displayName: String,
    val description: String,
    val avatarUrl: String?,
    val htmlUrl: String,
    val publicReposCount: Int,
    val blogUrl: String?,
    val fetchedAtMillis: Long,
)

data class RepoSummary(
    val id: Long,
    val name: String,
    val fullName: String,
    val description: String,
    val defaultBranch: String,
    val htmlUrl: String,
    val language: String?,
    val stargazersCount: Int,
    val forksCount: Int,
    val openIssuesCount: Int,
    val pushedAtMillis: Long,
    val updatedAtMillis: Long,
    val isArchived: Boolean,
    val isFork: Boolean,
    val topics: List<String> = emptyList(),
)

data class BranchInfo(
    val name: String,
    val commitSha: String,
    val isProtected: Boolean,
)

data class Contributor(
    val login: String,
    val avatarUrl: String?,
    val htmlUrl: String,
    val contributions: Int,
)

data class CommitSummary(
    val sha: String,
    val repoName: String,
    val repoFullName: String,
    val messageSubject: String,
    val messageBody: String,
    val authorName: String,
    val authorLogin: String?,
    val authorAvatarUrl: String?,
    val committerName: String,
    val timestampMillis: Long,
    val htmlUrl: String,
    val branch: String = "",
) {
    val shortSha: String
        get() = sha.take(7)
}

data class CommitParent(
    val sha: String,
    val htmlUrl: String,
) {
    val shortSha: String
        get() = sha.take(7)
}

enum class FileChangeStatus {
    ADDED,
    MODIFIED,
    REMOVED,
    RENAMED,
    COPIED,
    CHANGED,
    UNKNOWN;

    companion object {
        fun fromApi(raw: String?): FileChangeStatus = when (raw?.lowercase()) {
            "added" -> ADDED
            "modified" -> MODIFIED
            "removed", "deleted" -> REMOVED
            "renamed" -> RENAMED
            "copied" -> COPIED
            "changed" -> CHANGED
            else -> UNKNOWN
        }
    }
}

enum class DiffLineType {
    HUNK_HEADER,
    CONTEXT,
    ADDED,
    REMOVED,
    META,
}

data class DiffLine(
    val type: DiffLineType,
    val oldLineNumber: Int?,
    val newLineNumber: Int?,
    val content: String,
)

data class DiffHunk(
    val header: String,
    val oldStart: Int,
    val newStart: Int,
    val lines: List<DiffLine>,
)

data class CommitFileChange(
    val filename: String,
    val previousFilename: String?,
    val status: FileChangeStatus,
    val additions: Int,
    val deletions: Int,
    val changes: Int,
    val rawPatch: String?,
    val isBinary: Boolean,
    val isTruncated: Boolean,
    val hunks: List<DiffHunk>,
    val blobUrl: String?,
)

data class CommitComment(
    val id: Long,
    val authorLogin: String,
    val authorAvatarUrl: String?,
    val body: String,
    val path: String?,
    val line: Int?,
    val createdAtMillis: Long,
    val htmlUrl: String,
)

data class CommitDetail(
    val summary: CommitSummary,
    val authorEmail: String?,
    val committerEmail: String?,
    val committerTimestampMillis: Long,
    val parents: List<CommitParent>,
    val totalAdditions: Int,
    val totalDeletions: Int,
    val files: List<CommitFileChange>,
    val comments: List<CommitComment>,
    val fetchedAtMillis: Long,
) {
    val addedFilesCount: Int
        get() = files.count { it.status == FileChangeStatus.ADDED }
    val modifiedFilesCount: Int
        get() = files.count {
            it.status == FileChangeStatus.MODIFIED ||
                it.status == FileChangeStatus.RENAMED ||
                it.status == FileChangeStatus.COPIED ||
                it.status == FileChangeStatus.CHANGED
        }
    val deletedFilesCount: Int
        get() = files.count { it.status == FileChangeStatus.REMOVED }
}

data class RateLimitInfo(
    val limit: Int,
    val remaining: Int,
    val resetEpochSeconds: Long,
) {
    val isExhausted: Boolean
        get() = limit > 0 && remaining <= 0
}

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
    AMOLED_BLACK,
}

data class SyncSettings(
    val refreshIntervalMinutes: Int = 30,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColors: Boolean = true,
    val hasAuthToken: Boolean = false,
)

data class SyncStatus(
    val isRefreshing: Boolean = false,
    val lastSyncedAtMillis: Long? = null,
    val isOffline: Boolean = false,
    val errorMessage: String? = null,
    val rateLimit: RateLimitInfo? = null,
    val discoveredRepoCount: Int = 0,
    val newCommitsDetected: Int = 0,
)
