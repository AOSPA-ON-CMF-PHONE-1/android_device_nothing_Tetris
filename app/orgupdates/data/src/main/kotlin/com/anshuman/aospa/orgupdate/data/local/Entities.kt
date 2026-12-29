/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "organization_profile")
data class OrganizationEntity(
    @PrimaryKey
    @ColumnInfo(name = "login")
    val login: String,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    @ColumnInfo(name = "description")
    val description: String,
    @ColumnInfo(name = "avatar_url")
    val avatarUrl: String?,
    @ColumnInfo(name = "html_url")
    val htmlUrl: String,
    @ColumnInfo(name = "public_repos_count")
    val publicReposCount: Int,
    @ColumnInfo(name = "blog_url")
    val blogUrl: String?,
    @ColumnInfo(name = "fetched_at_millis")
    val fetchedAtMillis: Long,
)

@Entity(
    tableName = "repositories",
    indices = [Index(value = ["pushed_at_millis"])],
)
data class RepoEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: Long,
    @ColumnInfo(name = "org_login")
    val orgLogin: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "full_name")
    val fullName: String,
    @ColumnInfo(name = "description")
    val description: String,
    @ColumnInfo(name = "default_branch")
    val defaultBranch: String,
    @ColumnInfo(name = "html_url")
    val htmlUrl: String,
    @ColumnInfo(name = "language")
    val language: String?,
    @ColumnInfo(name = "stargazers_count")
    val stargazersCount: Int,
    @ColumnInfo(name = "forks_count")
    val forksCount: Int,
    @ColumnInfo(name = "open_issues_count")
    val openIssuesCount: Int,
    @ColumnInfo(name = "pushed_at_millis")
    val pushedAtMillis: Long,
    @ColumnInfo(name = "updated_at_millis")
    val updatedAtMillis: Long,
    @ColumnInfo(name = "is_archived")
    val isArchived: Boolean,
    @ColumnInfo(name = "is_fork")
    val isFork: Boolean,
    @ColumnInfo(name = "topics_csv")
    val topicsCsv: String,
)

@Entity(
    tableName = "commits",
    primaryKeys = ["repo_name", "sha"],
    indices = [
        Index(value = ["timestamp_millis"]),
        Index(value = ["repo_name", "timestamp_millis"]),
    ],
)
data class CommitEntity(
    @ColumnInfo(name = "repo_name")
    val repoName: String,
    @ColumnInfo(name = "sha")
    val sha: String,
    @ColumnInfo(name = "repo_full_name")
    val repoFullName: String,
    @ColumnInfo(name = "message_subject")
    val messageSubject: String,
    @ColumnInfo(name = "message_body")
    val messageBody: String,
    @ColumnInfo(name = "author_name")
    val authorName: String,
    @ColumnInfo(name = "author_login")
    val authorLogin: String?,
    @ColumnInfo(name = "author_avatar_url")
    val authorAvatarUrl: String?,
    @ColumnInfo(name = "committer_name")
    val committerName: String,
    @ColumnInfo(name = "timestamp_millis")
    val timestampMillis: Long,
    @ColumnInfo(name = "html_url")
    val htmlUrl: String,
    @ColumnInfo(name = "branch")
    val branch: String,
)

@Entity(
    tableName = "commit_details_cache",
    primaryKeys = ["repo_name", "sha"],
)
data class CommitDetailCacheEntity(
    @ColumnInfo(name = "repo_name")
    val repoName: String,
    @ColumnInfo(name = "sha")
    val sha: String,
    @ColumnInfo(name = "payload_json")
    val payloadJson: String,
    @ColumnInfo(name = "fetched_at_millis")
    val fetchedAtMillis: Long,
)

@Entity(tableName = "etag_cache")
data class EtagCacheEntity(
    @PrimaryKey
    @ColumnInfo(name = "cache_key")
    val cacheKey: String,
    @ColumnInfo(name = "etag")
    val etag: String,
    @ColumnInfo(name = "updated_at_millis")
    val updatedAtMillis: Long,
)
