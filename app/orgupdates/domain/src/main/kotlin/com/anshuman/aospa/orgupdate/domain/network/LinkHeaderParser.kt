/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate.domain.network

import java.time.Instant

/** Parses GitHub REST API RFC 5988 `Link` pagination headers and ISO-8601 timestamps. */
object LinkHeaderParser {

    private val LINK_ENTRY_REGEX = Regex("""<([^>]+)>;\s*rel="([^"]+)"""")

    data class PaginationLinks(
        val nextUrl: String? = null,
        val prevUrl: String? = null,
        val lastUrl: String? = null,
        val firstUrl: String? = null,
    ) {
        val hasNext: Boolean
            get() = !nextUrl.isNullOrBlank()
    }

    fun parse(headerValue: String?): PaginationLinks {
        if (headerValue.isNullOrBlank()) return PaginationLinks()
        var next: String? = null
        var prev: String? = null
        var last: String? = null
        var first: String? = null
        for (match in LINK_ENTRY_REGEX.findAll(headerValue)) {
            val url = match.groupValues[1]
            when (match.groupValues[2].lowercase()) {
                "next" -> next = url
                "prev" -> prev = url
                "last" -> last = url
                "first" -> first = url
            }
        }
        return PaginationLinks(
            nextUrl = next,
            prevUrl = prev,
            lastUrl = last,
            firstUrl = first,
        )
    }

    fun parseIso8601Millis(isoString: String?): Long {
        if (isoString.isNullOrBlank()) return 0L
        return try {
            Instant.parse(isoString).toEpochMilli()
        } catch (_: Exception) {
            0L
        }
    }
}
