/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate.repository

import com.anshuman.aospa.orgupdate.core.AppResult
import com.anshuman.aospa.orgupdate.data.local.CommitDetailCacheEntity
import com.anshuman.aospa.orgupdate.data.local.CommitEntity
import com.anshuman.aospa.orgupdate.data.local.EtagCacheEntity
import com.anshuman.aospa.orgupdate.data.local.OrgDatabase
import com.anshuman.aospa.orgupdate.data.local.OrganizationEntity
import com.anshuman.aospa.orgupdate.data.local.RepoEntity
import com.anshuman.aospa.orgupdate.data.prefs.SyncPreferencesStore
import com.anshuman.aospa.orgupdate.domain.aggregator.CommitAggregator
import com.anshuman.aospa.orgupdate.domain.diff.DiffParser
import com.anshuman.aospa.orgupdate.domain.model.AppConfig
import com.anshuman.aospa.orgupdate.domain.model.BranchInfo
import com.anshuman.aospa.orgupdate.domain.model.CommitComment
import com.anshuman.aospa.orgupdate.domain.model.CommitDetail
import com.anshuman.aospa.orgupdate.domain.model.CommitFileChange
import com.anshuman.aospa.orgupdate.domain.model.CommitParent
import com.anshuman.aospa.orgupdate.domain.model.CommitSummary
import com.anshuman.aospa.orgupdate.domain.model.Contributor
import com.anshuman.aospa.orgupdate.domain.model.FileChangeStatus
import com.anshuman.aospa.orgupdate.domain.model.OrganizationProfile
import com.anshuman.aospa.orgupdate.domain.model.RepoSummary
import com.anshuman.aospa.orgupdate.domain.model.SyncStatus
import com.anshuman.aospa.orgupdate.domain.network.LinkHeaderParser
import com.anshuman.aospa.orgupdate.network.ApiResponse
import com.anshuman.aospa.orgupdate.network.CachedCommitDetailBlob
import com.anshuman.aospa.orgupdate.network.GitHubApiClient
import com.anshuman.aospa.orgupdate.network.GitHubCommitCommentDto
import com.anshuman.aospa.orgupdate.network.GitHubCommitDetailDto
import com.anshuman.aospa.orgupdate.network.GitHubCommitListItemDto
import com.anshuman.aospa.orgupdate.network.GitHubOrgDto
import com.anshuman.aospa.orgupdate.network.GitHubRepoDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Offline-first repository coordinating GitHub organization discovery, commit aggregation across
 * all public repositories, commit detail & diff caching, ETag reuse, and rate-limit safety.
 */
class OrgUpdatesRepository(
    val appConfig: AppConfig,
    private val api: GitHubApiClient,
    private val database: OrgDatabase,
    private val prefs: SyncPreferencesStore,
) {
    private val orgLogin: String = appConfig.owner.organizationName
    private val syncMutex = Mutex()

    private val _syncStatus = MutableStateFlow(SyncStatus())
    val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    val organization: Flow<OrganizationProfile?> =
        database.organizationDao().observe(orgLogin).map { it?.toDomain() }

    val repositories: Flow<List<RepoSummary>> =
        database.repoDao().observeAll().map { list -> list.map { it.toDomain() } }

    val allCommits: Flow<List<CommitSummary>> =
        database.commitDao().observeAll().map { list ->
            CommitAggregator.mergeAndSort(list.map { it.toDomain() })
        }

    fun observeRepo(repoName: String): Flow<RepoSummary?> =
        database.repoDao().observeByName(repoName).map { it?.toDomain() }

    fun observeRepoCommits(repoName: String): Flow<List<CommitSummary>> =
        database.commitDao().observeByRepo(repoName).map { list -> list.map { it.toDomain() } }

    /**
     * Synchronizes organization profile, discovers all public repositories (including newly
     * created ones), and fetches the latest commits from every repository into Room.
     */
    suspend fun syncOrganization(forceIgnoreEtag: Boolean = false): AppResult<Int> {
        if (syncMutex.isLocked) {
            return AppResult.Success(0)
        }
        return syncMutex.withLock {
            _syncStatus.update {
                it.copy(isRefreshing = true, errorMessage = null, newCommitsDetected = 0)
            }
            val now = System.currentTimeMillis()
            val previousCommits = withContext(Dispatchers.IO) {
                database.commitDao().getAll().map { it.toDomain() }
            }

            try {
                // 1. Refresh organization profile (cached with ETag)
                val orgKey = "org:$orgLogin"
                val orgEtag = if (forceIgnoreEtag) null else getEtag(orgKey)
                when (val orgResp = api.fetchOrganization(orgLogin, orgEtag)) {
                    is ApiResponse.Success -> {
                        saveOrg(orgResp.data, now)
                        saveEtag(orgKey, orgResp.etag, now)
                    }
                    is ApiResponse.NotModified -> Unit
                    is ApiResponse.Failure -> {
                        // Continue — cached org profile or config defaults stay valid.
                        if (orgResp.isOffline) {
                            _syncStatus.update {
                                it.copy(
                                    isRefreshing = false,
                                    isOffline = true,
                                    errorMessage = orgResp.message,
                                    rateLimit = api.rateLimit.value,
                                )
                            }
                            return AppResult.Error(orgResp.message, isOffline = true)
                        }
                    }
                }

                // 2. Discover all public repositories in the organization
                val reposKey = "org_repos:$orgLogin"
                val reposEtag = if (forceIgnoreEtag) null else getEtag(reposKey)
                val activeRepos: List<RepoSummary> = when (
                    val reposResp = api.fetchOrganizationRepos(orgLogin, reposEtag)
                ) {
                    is ApiResponse.Success -> {
                        val entities = reposResp.data.map { it.toEntity(orgLogin) }
                        withContext(Dispatchers.IO) {
                            if (entities.isNotEmpty()) {
                                database.repoDao().upsertAll(entities)
                                database.repoDao().deleteRemovedRepos(
                                    orgLogin = orgLogin,
                                    activeNames = entities.map { it.name },
                                )
                            }
                        }
                        saveEtag(reposKey, reposResp.etag, now)
                        entities.map { it.toDomain() }
                    }

                    is ApiResponse.NotModified -> {
                        withContext(Dispatchers.IO) {
                            database.repoDao().getAll().map { it.toDomain() }
                        }
                    }

                    is ApiResponse.Failure -> {
                        val cached = withContext(Dispatchers.IO) {
                            database.repoDao().getAll().map { it.toDomain() }
                        }
                        _syncStatus.update {
                            it.copy(
                                isRefreshing = false,
                                isOffline = reposResp.isOffline,
                                errorMessage = reposResp.message,
                                rateLimit = api.rateLimit.value,
                                discoveredRepoCount = cached.size,
                            )
                        }
                        return AppResult.Error(
                            message = reposResp.message,
                            isOffline = reposResp.isOffline,
                            isRateLimited = reposResp.isRateLimited,
                        )
                    }
                }

                // 3. Fetch latest commits from every discovered repository (bounded parallelism + ETag)
                val semaphore = Semaphore(permits = 4)
                val fetchedEntities = mutableListOf<CommitEntity>()
                var rateLimitError: String? = null
                var offlineError: String? = null

                // Cap unauthenticated first-sync fan-out smoothly by relying on ETag 304 and
                // checking rate-limit remaining before each request.
                val sortedRepos = activeRepos.sortedByDescending { it.pushedAtMillis }
                val commitBatches = coroutineScope {
                    sortedRepos.map { repo ->
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                val rl = api.rateLimit.value
                                if (rl != null && rl.isExhausted) {
                                    rateLimitError =
                                        "GitHub API rate limit reached; remaining repos served from cache."
                                    return@withPermit emptyList<CommitEntity>()
                                }
                                val commitKey = "commits:$orgLogin/${repo.name}:${repo.defaultBranch}"
                                val etag = if (forceIgnoreEtag) null else getEtag(commitKey)
                                when (
                                    val resp = api.fetchRepoCommits(
                                        owner = orgLogin,
                                        repo = repo.name,
                                        branch = repo.defaultBranch,
                                        perPage = COMMITS_PER_REPO_SYNC,
                                        page = 1,
                                        etag = etag,
                                    )
                                ) {
                                    is ApiResponse.Success -> {
                                        saveEtag(commitKey, resp.etag, now)
                                        resp.data.map {
                                            it.toEntity(
                                                repoName = repo.name,
                                                repoFullName = repo.fullName,
                                                branch = repo.defaultBranch,
                                            )
                                        }
                                    }
                                    is ApiResponse.NotModified -> emptyList()
                                    is ApiResponse.Failure -> {
                                        if (resp.isRateLimited) rateLimitError = resp.message
                                        if (resp.isOffline) offlineError = resp.message
                                        emptyList()
                                    }
                                }
                            }
                        }
                    }.awaitAll()
                }

                for (batch in commitBatches) {
                    fetchedEntities.addAll(batch)
                }

                if (fetchedEntities.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        database.commitDao().upsertAll(fetchedEntities)
                    }
                }

                // Prune stale cached commit details older than 14 days
                withContext(Dispatchers.IO) {
                    database.commitDetailDao().pruneOlderThan(now - DETAIL_CACHE_TTL_MS)
                }

                prefs.recordSyncTimestamp(now)

                val allAfter = withContext(Dispatchers.IO) {
                    database.commitDao().getAll().map { it.toDomain() }
                }
                val newCount = CommitAggregator.countNewCommits(previousCommits, allAfter)
                val softWarning = rateLimitError ?: offlineError

                _syncStatus.update {
                    it.copy(
                        isRefreshing = false,
                        lastSyncedAtMillis = now,
                        isOffline = offlineError != null,
                        errorMessage = softWarning,
                        rateLimit = api.rateLimit.value,
                        discoveredRepoCount = activeRepos.size,
                        newCommitsDetected = newCount,
                    )
                }
                AppResult.Success(newCount)
            } catch (e: Exception) {
                val msg = e.message ?: "Unexpected error syncing organization updates."
                _syncStatus.update {
                    it.copy(
                        isRefreshing = false,
                        errorMessage = msg,
                        rateLimit = api.rateLimit.value,
                    )
                }
                AppResult.Error(msg, cause = e)
            }
        }
    }

    /** Loads a page of commits for a specific repository & branch (with cache upsert on page 1). */
    suspend fun loadRepoCommitsPage(
        repoName: String,
        branch: String?,
        page: Int,
        perPage: Int = 20,
    ): AppResult<RepoCommitsPage> {
        val repoFullName = "$orgLogin/$repoName"
        return when (
            val resp = api.fetchRepoCommits(
                owner = orgLogin,
                repo = repoName,
                branch = branch,
                perPage = perPage,
                page = page,
                etag = null,
            )
        ) {
            is ApiResponse.Success -> {
                val entities = resp.data.map {
                    it.toEntity(
                        repoName = repoName,
                        repoFullName = repoFullName,
                        branch = branch.orEmpty(),
                    )
                }
                if (page == 1 && entities.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        database.commitDao().upsertAll(entities)
                    }
                }
                AppResult.Success(
                    RepoCommitsPage(
                        commits = entities.map { it.toDomain() },
                        hasNextPage = resp.pagination.hasNext || resp.data.size >= perPage,
                    ),
                )
            }

            is ApiResponse.NotModified -> {
                val cached = withContext(Dispatchers.IO) {
                    database.commitDao().getAll()
                        .filter { it.repoName == repoName }
                        .map { it.toDomain() }
                }
                AppResult.Success(RepoCommitsPage(commits = cached, hasNextPage = false))
            }

            is ApiResponse.Failure -> AppResult.Error(
                message = resp.message,
                isOffline = resp.isOffline,
                isRateLimited = resp.isRateLimited,
            )
        }
    }

    suspend fun fetchRepoBranches(repoName: String): AppResult<List<BranchInfo>> =
        when (val resp = api.fetchBranches(orgLogin, repoName)) {
            is ApiResponse.Success -> AppResult.Success(
                resp.data.map {
                    BranchInfo(
                        name = it.name,
                        commitSha = it.commit.sha,
                        isProtected = it.protected,
                    )
                },
            )
            is ApiResponse.NotModified -> AppResult.Success(emptyList())
            is ApiResponse.Failure -> AppResult.Error(
                message = resp.message,
                isOffline = resp.isOffline,
                isRateLimited = resp.isRateLimited,
            )
        }

    suspend fun fetchRepoContributors(repoName: String): AppResult<List<Contributor>> =
        when (val resp = api.fetchContributors(orgLogin, repoName)) {
            is ApiResponse.Success -> AppResult.Success(
                resp.data.map {
                    Contributor(
                        login = it.login,
                        avatarUrl = it.avatarUrl,
                        htmlUrl = it.htmlUrl,
                        contributions = it.contributions,
                    )
                },
            )
            is ApiResponse.NotModified -> AppResult.Success(emptyList())
            is ApiResponse.Failure -> AppResult.Error(
                message = resp.message,
                isOffline = resp.isOffline,
                isRateLimited = resp.isRateLimited,
            )
        }

    /**
     * Loads full commit details (parents, stats, per-file diffs, and commit comments).
     * Serves cached details offline if the network is unavailable.
     */
    suspend fun loadCommitDetail(
        repoName: String,
        sha: String,
        forceRefresh: Boolean = false,
    ): AppResult<CommitDetail> {
        val repoFullName = "$orgLogin/$repoName"
        val cachedEntity = withContext(Dispatchers.IO) {
            database.commitDetailDao().get(repoName, sha)
        }

        if (!forceRefresh && cachedEntity != null) {
            decodeCachedCommitDetail(cachedEntity.payloadJson)?.let { return AppResult.Success(it) }
        }

        val (detailResp, commentsResp) = coroutineScope {
            val d = async { api.fetchCommitDetail(orgLogin, repoName, sha) }
            val c = async { api.fetchCommitComments(orgLogin, repoName, sha) }
            d.await() to c.await()
        }

        return when (detailResp) {
            is ApiResponse.Success -> {
                val comments = (commentsResp as? ApiResponse.Success)?.data.orEmpty()
                val now = System.currentTimeMillis()
                val blob = CachedCommitDetailBlob(
                    detail = detailResp.data,
                    comments = comments,
                    repoName = repoName,
                    repoFullName = repoFullName,
                    fetchedAtMillis = now,
                )
                withContext(Dispatchers.IO) {
                    val encoded = api.json.encodeToString(CachedCommitDetailBlob.serializer(), blob)
                    database.commitDetailDao().upsert(
                        CommitDetailCacheEntity(
                            repoName = repoName,
                            sha = sha,
                            payloadJson = encoded,
                            fetchedAtMillis = now,
                        ),
                    )
                }
                val parsed = withContext(Dispatchers.Default) {
                    mapCommitDetail(blob)
                }
                AppResult.Success(parsed)
            }

            is ApiResponse.NotModified -> {
                val cached = cachedEntity?.let { decodeCachedCommitDetail(it.payloadJson) }
                if (cached != null) {
                    AppResult.Success(cached)
                } else {
                    AppResult.Error("Commit detail cache miss.")
                }
            }

            is ApiResponse.Failure -> {
                val fallback = cachedEntity?.let { decodeCachedCommitDetail(it.payloadJson) }
                if (fallback != null) {
                    AppResult.Success(fallback)
                } else {
                    AppResult.Error(
                        message = detailResp.message,
                        isOffline = detailResp.isOffline,
                        isRateLimited = detailResp.isRateLimited,
                    )
                }
            }
        }
    }

    suspend fun clearEtagCache() {
        withContext(Dispatchers.IO) {
            database.etagDao().clearAll()
        }
    }

    private suspend fun decodeCachedCommitDetail(payloadJson: String): CommitDetail? =
        withContext(Dispatchers.Default) {
            runCatching {
                val blob = api.json.decodeFromString(CachedCommitDetailBlob.serializer(), payloadJson)
                mapCommitDetail(blob)
            }.getOrNull()
        }

    private fun mapCommitDetail(blob: CachedCommitDetailBlob): CommitDetail {
        val dto = blob.detail
        val (subject, body) = splitCommitMessage(dto.commit.message)
        val authorDate = LinkHeaderParser.parseIso8601Millis(
            dto.commit.author?.date ?: dto.commit.committer?.date,
        )
        val committerDate = LinkHeaderParser.parseIso8601Millis(dto.commit.committer?.date)

        val summary = CommitSummary(
            sha = dto.sha,
            repoName = blob.repoName,
            repoFullName = blob.repoFullName,
            messageSubject = subject,
            messageBody = body,
            authorName = dto.commit.author?.name?.takeIf { it.isNotBlank() }
                ?: dto.author?.login
                ?: "Unknown Author",
            authorLogin = dto.author?.login,
            authorAvatarUrl = dto.author?.avatarUrl,
            committerName = dto.commit.committer?.name?.takeIf { it.isNotBlank() }
                ?: dto.committer?.login
                ?: "Unknown Committer",
            timestampMillis = authorDate,
            htmlUrl = dto.htmlUrl,
        )

        val files = dto.files.map { f ->
            val parsed = DiffParser.parse(
                filename = f.filename,
                patch = f.patch,
                changes = f.changes,
            )
            CommitFileChange(
                filename = f.filename,
                previousFilename = f.previousFilename,
                status = FileChangeStatus.fromApi(f.status),
                additions = f.additions,
                deletions = f.deletions,
                changes = f.changes,
                rawPatch = f.patch,
                isBinary = parsed.isBinary,
                isTruncated = parsed.isTruncated,
                hunks = parsed.hunks,
                blobUrl = f.blobUrl,
            )
        }

        val comments = blob.comments.map { it.toDomain() }
        val totalAdditions = dto.stats?.additions ?: files.sumOf { it.additions }
        val totalDeletions = dto.stats?.deletions ?: files.sumOf { it.deletions }

        return CommitDetail(
            summary = summary,
            authorEmail = dto.commit.author?.email,
            committerEmail = dto.commit.committer?.email,
            committerTimestampMillis = committerDate,
            parents = dto.parents.map { CommitParent(sha = it.sha, htmlUrl = it.htmlUrl) },
            totalAdditions = totalAdditions,
            totalDeletions = totalDeletions,
            files = files,
            comments = comments,
            fetchedAtMillis = blob.fetchedAtMillis,
        )
    }

    private suspend fun getEtag(key: String): String? =
        withContext(Dispatchers.IO) { database.etagDao().getEtag(key) }

    private suspend fun saveEtag(key: String, etag: String?, now: Long) {
        if (etag.isNullOrBlank()) return
        withContext(Dispatchers.IO) {
            database.etagDao().putEtag(EtagCacheEntity(key, etag, now))
        }
    }

    private suspend fun saveOrg(dto: GitHubOrgDto, now: Long) {
        val entity = OrganizationEntity(
            login = orgLogin,
            displayName = dto.name?.takeIf { it.isNotBlank() } ?: dto.login.ifBlank { orgLogin },
            description = dto.description?.takeIf { it.isNotBlank() }
                ?: dto.bio?.takeIf { it.isNotBlank() }
                ?: appConfig.owner.projectDescription,
            avatarUrl = dto.avatarUrl,
            htmlUrl = dto.htmlUrl.ifBlank { appConfig.owner.organizationUrl },
            publicReposCount = dto.publicRepos,
            blogUrl = dto.blog?.takeIf { it.isNotBlank() },
            fetchedAtMillis = now,
        )
        withContext(Dispatchers.IO) {
            database.organizationDao().upsert(entity)
        }
    }

    data class RepoCommitsPage(
        val commits: List<CommitSummary>,
        val hasNextPage: Boolean,
    )

    companion object {
        private const val COMMITS_PER_REPO_SYNC = 10
        private const val DETAIL_CACHE_TTL_MS = 14L * 24L * 60L * 60L * 1000L

        internal fun splitCommitMessage(fullMessage: String): Pair<String, String> {
            val normalized = fullMessage.replace("\r\n", "\n").trim()
            val firstBreak = normalized.indexOf('\n')
            if (firstBreak < 0) return normalized to ""
            val subject = normalized.substring(0, firstBreak).trim()
            val body = normalized.substring(firstBreak + 1).trim()
            return subject to body
        }
    }
}

private fun OrganizationEntity.toDomain(): OrganizationProfile = OrganizationProfile(
    login = login,
    displayName = displayName,
    description = description,
    avatarUrl = avatarUrl,
    htmlUrl = htmlUrl,
    publicReposCount = publicReposCount,
    blogUrl = blogUrl,
    fetchedAtMillis = fetchedAtMillis,
)

private fun GitHubRepoDto.toEntity(orgLogin: String): RepoEntity = RepoEntity(
    id = id,
    orgLogin = orgLogin,
    name = name,
    fullName = fullName.ifBlank { "$orgLogin/$name" },
    description = description.orEmpty().trim(),
    defaultBranch = defaultBranch?.takeIf { it.isNotBlank() } ?: "main",
    htmlUrl = htmlUrl.ifBlank { "https://github.com/$orgLogin/$name" },
    language = language?.takeIf { it.isNotBlank() },
    stargazersCount = stargazersCount,
    forksCount = forksCount,
    openIssuesCount = openIssuesCount,
    pushedAtMillis = LinkHeaderParser.parseIso8601Millis(pushedAt),
    updatedAtMillis = LinkHeaderParser.parseIso8601Millis(updatedAt),
    isArchived = archived,
    isFork = fork,
    topicsCsv = topics.joinToString(","),
)

private fun RepoEntity.toDomain(): RepoSummary = RepoSummary(
    id = id,
    name = name,
    fullName = fullName,
    description = description,
    defaultBranch = defaultBranch,
    htmlUrl = htmlUrl,
    language = language,
    stargazersCount = stargazersCount,
    forksCount = forksCount,
    openIssuesCount = openIssuesCount,
    pushedAtMillis = pushedAtMillis,
    updatedAtMillis = updatedAtMillis,
    isArchived = isArchived,
    isFork = isFork,
    topics = topicsCsv.split(',').filter { it.isNotBlank() },
)

private fun GitHubCommitListItemDto.toEntity(
    repoName: String,
    repoFullName: String,
    branch: String,
): CommitEntity {
    val (subject, body) = OrgUpdatesRepository.splitCommitMessage(commit.message)
    val timestamp = LinkHeaderParser.parseIso8601Millis(
        commit.author?.date ?: commit.committer?.date,
    )
    return CommitEntity(
        repoName = repoName,
        sha = sha,
        repoFullName = repoFullName,
        messageSubject = subject.ifBlank { "(no commit message)" },
        messageBody = body,
        authorName = commit.author?.name?.takeIf { it.isNotBlank() }
            ?: author?.login
            ?: "Unknown Author",
        authorLogin = author?.login,
        authorAvatarUrl = author?.avatarUrl,
        committerName = commit.committer?.name?.takeIf { it.isNotBlank() }
            ?: committer?.login
            ?: "Unknown Committer",
        timestampMillis = timestamp,
        htmlUrl = htmlUrl,
        branch = branch,
    )
}

private fun CommitEntity.toDomain(): CommitSummary = CommitSummary(
    sha = sha,
    repoName = repoName,
    repoFullName = repoFullName,
    messageSubject = messageSubject,
    messageBody = messageBody,
    authorName = authorName,
    authorLogin = authorLogin,
    authorAvatarUrl = authorAvatarUrl,
    committerName = committerName,
    timestampMillis = timestampMillis,
    htmlUrl = htmlUrl,
    branch = branch,
)

private fun GitHubCommitCommentDto.toDomain(): CommitComment = CommitComment(
    id = id,
    authorLogin = user?.login ?: "GitHub User",
    authorAvatarUrl = user?.avatarUrl,
    body = body.trim(),
    path = path,
    line = line,
    createdAtMillis = LinkHeaderParser.parseIso8601Millis(createdAt),
    htmlUrl = htmlUrl,
)
