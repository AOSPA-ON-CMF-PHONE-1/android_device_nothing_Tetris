/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class GitHubOrgDto(
    val login: String = "",
    val name: String? = null,
    val description: String? = null,
    val bio: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("html_url") val htmlUrl: String = "",
    @SerialName("public_repos") val publicRepos: Int = 0,
    val blog: String? = null,
)

@Serializable
data class GitHubRepoDto(
    val id: Long = 0L,
    val name: String = "",
    @SerialName("full_name") val fullName: String = "",
    val description: String? = null,
    @SerialName("default_branch") val defaultBranch: String? = "main",
    @SerialName("html_url") val htmlUrl: String = "",
    val language: String? = null,
    @SerialName("stargazers_count") val stargazersCount: Int = 0,
    @SerialName("forks_count") val forksCount: Int = 0,
    @SerialName("open_issues_count") val openIssuesCount: Int = 0,
    @SerialName("pushed_at") val pushedAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    val archived: Boolean = false,
    val fork: Boolean = false,
    val topics: List<String> = emptyList(),
)

@Serializable
data class GitHubBranchDto(
    val name: String = "",
    val commit: GitHubBranchCommitRefDto = GitHubBranchCommitRefDto(),
    val protected: Boolean = false,
)

@Serializable
data class GitHubBranchCommitRefDto(
    val sha: String = "",
)

@Serializable
data class GitHubContributorDto(
    val login: String = "",
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("html_url") val htmlUrl: String = "",
    val contributions: Int = 0,
)

@Serializable
data class GitHubCommitListItemDto(
    val sha: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val commit: GitHubCommitCoreDto = GitHubCommitCoreDto(),
    val author: GitHubUserMiniDto? = null,
    val committer: GitHubUserMiniDto? = null,
    val parents: List<GitHubParentDto> = emptyList(),
)

@Serializable
data class GitHubCommitDetailDto(
    val sha: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val commit: GitHubCommitCoreDto = GitHubCommitCoreDto(),
    val author: GitHubUserMiniDto? = null,
    val committer: GitHubUserMiniDto? = null,
    val parents: List<GitHubParentDto> = emptyList(),
    val stats: GitHubCommitStatsDto? = null,
    val files: List<GitHubCommitFileDto> = emptyList(),
)

@Serializable
data class GitHubCommitCoreDto(
    val message: String = "",
    val author: GitHubCommitSignatureDto? = null,
    val committer: GitHubCommitSignatureDto? = null,
)

@Serializable
data class GitHubCommitSignatureDto(
    val name: String? = null,
    val email: String? = null,
    val date: String? = null,
)

@Serializable
data class GitHubUserMiniDto(
    val login: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("html_url") val htmlUrl: String? = null,
)

@Serializable
data class GitHubParentDto(
    val sha: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
)

@Serializable
data class GitHubCommitStatsDto(
    val total: Int = 0,
    val additions: Int = 0,
    val deletions: Int = 0,
)

@Serializable
data class GitHubCommitFileDto(
    val filename: String = "",
    @SerialName("previous_filename") val previousFilename: String? = null,
    val status: String? = null,
    val additions: Int = 0,
    val deletions: Int = 0,
    val changes: Int = 0,
    val patch: String? = null,
    @SerialName("blob_url") val blobUrl: String? = null,
)

@Serializable
data class GitHubCommitCommentDto(
    val id: Long = 0L,
    val user: GitHubUserMiniDto? = null,
    val body: String = "",
    val path: String? = null,
    val line: Int? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("html_url") val htmlUrl: String = "",
)

@Serializable
data class CachedCommitDetailBlob(
    val detail: GitHubCommitDetailDto,
    val comments: List<GitHubCommitCommentDto>,
    val repoName: String,
    val repoFullName: String,
    val fetchedAtMillis: Long,
)
