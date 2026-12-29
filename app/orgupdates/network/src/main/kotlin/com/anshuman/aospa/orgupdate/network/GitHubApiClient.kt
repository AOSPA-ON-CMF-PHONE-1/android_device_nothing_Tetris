/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate.network

import com.anshuman.aospa.orgupdate.domain.model.RateLimitInfo
import com.anshuman.aospa.orgupdate.domain.network.LinkHeaderParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

sealed interface ApiResponse<out T> {
    data class Success<T>(
        val data: T,
        val etag: String?,
        val pagination: LinkHeaderParser.PaginationLinks = LinkHeaderParser.PaginationLinks(),
    ) : ApiResponse<T>

    data object NotModified : ApiResponse<Nothing>

    data class Failure(
        val message: String,
        val statusCode: Int? = null,
        val isOffline: Boolean = false,
        val isRateLimited: Boolean = false,
    ) : ApiResponse<Nothing>
}

/**
 * Production GitHub REST API v3 client backed by OkHttp3 + Kotlinx Serialization.
 */
class GitHubApiClient(
    private val httpClient: OkHttpClient,
    private val tokenProvider: () -> String?,
    val json: Json = defaultJson,
) {
    private val _rateLimit = MutableStateFlow<RateLimitInfo?>(null)
    val rateLimit: StateFlow<RateLimitInfo?> = _rateLimit.asStateFlow()

    suspend fun fetchOrganization(org: String, etag: String? = null): ApiResponse<GitHubOrgDto> {
        val res = executeGet("$BASE_URL/orgs/$org", GitHubOrgDto.serializer(), etag)
        if (res is ApiResponse.Failure && res.statusCode == 404) {
            return executeGet("$BASE_URL/users/$org", GitHubOrgDto.serializer(), etag)
        }
        return res
    }

    suspend fun fetchOrganizationRepos(
        org: String,
        firstPageEtag: String? = null,
        maxPages: Int = 5,
    ): ApiResponse<List<GitHubRepoDto>> {
        var firstResp = executeGet(
            buildOrgReposUrl(org, page = 1, useUserEndpoint = false),
            ListSerializer(GitHubRepoDto.serializer()),
            firstPageEtag,
        )
        if (firstResp is ApiResponse.Failure && firstResp.statusCode == 404) {
            firstResp = executeGet(
                buildOrgReposUrl(org, page = 1, useUserEndpoint = true),
                ListSerializer(GitHubRepoDto.serializer()),
                firstPageEtag,
            )
        }

        return when (firstResp) {
            is ApiResponse.NotModified -> ApiResponse.NotModified
            is ApiResponse.Failure -> firstResp
            is ApiResponse.Success -> {
                val allRepos = ArrayList<GitHubRepoDto>(firstResp.data.size)
                allRepos.addAll(firstResp.data)
                var nextUrl = firstResp.pagination.nextUrl
                var pageCount = 1
                while (!nextUrl.isNullOrBlank() && pageCount < maxPages) {
                    val pageResp = executeGet(
                        nextUrl,
                        ListSerializer(GitHubRepoDto.serializer()),
                        etag = null,
                    )
                    if (pageResp is ApiResponse.Success) {
                        allRepos.addAll(pageResp.data)
                        nextUrl = pageResp.pagination.nextUrl
                        pageCount++
                    } else {
                        break
                    }
                }
                ApiResponse.Success(
                    data = allRepos,
                    etag = firstResp.etag,
                    pagination = firstResp.pagination,
                )
            }
        }
    }

    suspend fun fetchRepoCommits(
        owner: String,
        repo: String,
        branch: String? = null,
        perPage: Int = 15,
        page: Int = 1,
        etag: String? = null,
    ): ApiResponse<List<GitHubCommitListItemDto>> {
        val urlBuilder = "$BASE_URL/repos/$owner/$repo/commits".toHttpUrl().newBuilder()
            .addQueryParameter("per_page", perPage.coerceIn(1, 100).toString())
            .addQueryParameter("page", page.coerceAtLeast(1).toString())
        if (!branch.isNullOrBlank()) {
            urlBuilder.addQueryParameter("sha", branch)
        }
        return executeGet(
            url = urlBuilder.build().toString(),
            deserializer = ListSerializer(GitHubCommitListItemDto.serializer()),
            etag = etag,
        )
    }

    suspend fun fetchCommitDetail(
        owner: String,
        repo: String,
        sha: String,
        etag: String? = null,
    ): ApiResponse<GitHubCommitDetailDto> = executeGet(
        url = "$BASE_URL/repos/$owner/$repo/commits/$sha",
        deserializer = GitHubCommitDetailDto.serializer(),
        etag = etag,
    )

    suspend fun fetchCommitComments(
        owner: String,
        repo: String,
        sha: String,
        perPage: Int = 50,
    ): ApiResponse<List<GitHubCommitCommentDto>> {
        val url = "$BASE_URL/repos/$owner/$repo/commits/$sha/comments".toHttpUrl().newBuilder()
            .addQueryParameter("per_page", perPage.toString())
            .build()
            .toString()
        return executeGet(url, ListSerializer(GitHubCommitCommentDto.serializer()), etag = null)
    }

    suspend fun fetchBranches(
        owner: String,
        repo: String,
        perPage: Int = 30,
    ): ApiResponse<List<GitHubBranchDto>> {
        val url = "$BASE_URL/repos/$owner/$repo/branches".toHttpUrl().newBuilder()
            .addQueryParameter("per_page", perPage.toString())
            .build()
            .toString()
        return executeGet(url, ListSerializer(GitHubBranchDto.serializer()), etag = null)
    }

    suspend fun fetchContributors(
        owner: String,
        repo: String,
        perPage: Int = 20,
    ): ApiResponse<List<GitHubContributorDto>> {
        val url = "$BASE_URL/repos/$owner/$repo/contributors".toHttpUrl().newBuilder()
            .addQueryParameter("per_page", perPage.toString())
            .build()
            .toString()
        return executeGet(url, ListSerializer(GitHubContributorDto.serializer()), etag = null)
    }

    private fun buildOrgReposUrl(org: String, page: Int, useUserEndpoint: Boolean): String {
        val segment = if (useUserEndpoint) "users" else "orgs"
        return "$BASE_URL/$segment/$org/repos".toHttpUrl().newBuilder()
            .addQueryParameter("type", "public")
            .addQueryParameter("sort", "pushed")
            .addQueryParameter("direction", "desc")
            .addQueryParameter("per_page", "100")
            .addQueryParameter("page", page.toString())
            .build()
            .toString()
    }

    private suspend fun <T> executeGet(
        url: String,
        deserializer: DeserializationStrategy<T>,
        etag: String?,
        maxAttempts: Int = 2,
    ): ApiResponse<T> = withContext<ApiResponse<T>>(Dispatchers.IO) {
        var attempt = 0
        var backoffMs = 400L

        while (attempt < maxAttempts) {
            attempt++
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "AOSPA-OrgUpdates/1.0")

            val token = tokenProvider()?.trim()
            if (!token.isNullOrEmpty()) {
                reqBuilder.header("Authorization", "Bearer $token")
            }
            if (!etag.isNullOrBlank()) {
                reqBuilder.header("If-None-Match", etag)
            }

            try {
                httpClient.newCall(reqBuilder.build()).execute().use { response ->
                    updateRateLimit(response.headers)

                    when (response.code) {
                        304 -> return@withContext ApiResponse.NotModified

                        in 200..299 -> {
                            val bodyStr = response.body?.string().orEmpty()
                            if (bodyStr.isBlank()) {
                                return@withContext ApiResponse.Failure(
                                    message = "Empty response from GitHub API",
                                    statusCode = response.code,
                                )
                            }
                            val parsed = json.decodeFromString(deserializer, bodyStr)
                            val links = LinkHeaderParser.parse(response.header("Link"))
                            return@withContext ApiResponse.Success(
                                data = parsed,
                                etag = response.header("ETag"),
                                pagination = links,
                            )
                        }

                        403, 429 -> {
                            val remaining = response.header("X-RateLimit-Remaining")?.toIntOrNull()
                            val isRateLimited = response.code == 429 || remaining == 0
                            val msg = if (isRateLimited) {
                                "GitHub API rate limit reached. Add an optional token or wait for reset."
                            } else {
                                "GitHub API access denied (HTTP ${response.code})."
                            }
                            return@withContext ApiResponse.Failure(
                                message = msg,
                                statusCode = response.code,
                                isRateLimited = isRateLimited,
                            )
                        }

                        401 -> return@withContext ApiResponse.Failure(
                            message = "GitHub token is invalid or expired (HTTP 401).",
                            statusCode = 401,
                        )

                        404 -> return@withContext ApiResponse.Failure(
                            message = "GitHub resource not found (HTTP 404).",
                            statusCode = 404,
                        )

                        409 -> return@withContext ApiResponse.Failure(
                            message = "Repository has no commits yet.",
                            statusCode = 409,
                        )

                        in 500..599 -> {
                            if (attempt < maxAttempts) {
                                delay(backoffMs)
                                backoffMs *= 2
                                continue
                            }
                            return@withContext ApiResponse.Failure(
                                message = "GitHub server error (HTTP ${response.code}).",
                                statusCode = response.code,
                            )
                        }

                        else -> return@withContext ApiResponse.Failure(
                            message = "GitHub API error (HTTP ${response.code}).",
                            statusCode = response.code,
                        )
                    }
                }
            } catch (_: UnknownHostException) {
                return@withContext ApiResponse.Failure(
                    message = "No internet connection. Showing cached updates.",
                    isOffline = true,
                )
            } catch (_: SocketTimeoutException) {
                if (attempt < maxAttempts) {
                    delay(backoffMs)
                    backoffMs *= 2
                    continue
                }
                return@withContext ApiResponse.Failure(
                    message = "Connection timed out contacting GitHub.",
                    isOffline = true,
                )
            } catch (e: IOException) {
                if (attempt < maxAttempts) {
                    delay(backoffMs)
                    backoffMs *= 2
                    continue
                }
                return@withContext ApiResponse.Failure(
                    message = e.message ?: "Network error contacting GitHub.",
                    isOffline = true,
                )
            } catch (e: Exception) {
                return@withContext ApiResponse.Failure(
                    message = e.message ?: "Failed to parse GitHub API response.",
                )
            }
        }
        ApiResponse.Failure(message = "GitHub API request failed after retries.")
    }

    private fun updateRateLimit(headers: okhttp3.Headers) {
        val limit = headers["X-RateLimit-Limit"]?.toIntOrNull() ?: return
        val remaining = headers["X-RateLimit-Remaining"]?.toIntOrNull() ?: return
        val reset = headers["X-RateLimit-Reset"]?.toLongOrNull() ?: 0L
        _rateLimit.value = RateLimitInfo(
            limit = limit,
            remaining = remaining,
            resetEpochSeconds = reset,
        )
    }

    companion object {
        const val BASE_URL = "https://api.github.com"

        val defaultJson: Json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }
    }
}
