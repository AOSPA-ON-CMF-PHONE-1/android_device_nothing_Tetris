/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate.domain

import com.anshuman.aospa.orgupdate.deviceconfig.OrgConfigResolver
import com.anshuman.aospa.orgupdate.domain.aggregator.CommitAggregator
import com.anshuman.aospa.orgupdate.domain.diff.DiffParser
import com.anshuman.aospa.orgupdate.domain.diff.SyntaxTokenizer
import com.anshuman.aospa.orgupdate.domain.model.CommitSummary
import com.anshuman.aospa.orgupdate.domain.model.DiffLineType
import com.anshuman.aospa.orgupdate.domain.network.LinkHeaderParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrgUpdatesDomainTest {

    @Test
    fun diffParser_tracksLineNumbersAndTypesAccurately() {
        val patch = """
            @@ -10,4 +10,5 @@ fun demo() {
             val a = 1
            -val oldVal = 2
            +val newVal = 2
            +val added = 3
             return a
        """.trimIndent()

        val result = DiffParser.parse("Demo.kt", patch, changes = 3)
        assertFalse(result.isBinary)
        assertFalse(result.isTruncated)
        assertEquals(1, result.hunks.size)

        val lines = result.hunks.first().lines
        assertEquals(5, lines.size)

        assertEquals(DiffLineType.CONTEXT, lines[0].type)
        assertEquals(10, lines[0].oldLineNumber)
        assertEquals(10, lines[0].newLineNumber)

        assertEquals(DiffLineType.REMOVED, lines[1].type)
        assertEquals(11, lines[1].oldLineNumber)
        assertNull(lines[1].newLineNumber)

        assertEquals(DiffLineType.ADDED, lines[2].type)
        assertNull(lines[2].oldLineNumber)
        assertEquals(11, lines[2].newLineNumber)

        assertEquals(DiffLineType.ADDED, lines[3].type)
        assertEquals(12, lines[3].newLineNumber)

        assertEquals(DiffLineType.CONTEXT, lines[4].type)
        assertEquals(12, lines[4].oldLineNumber)
        assertEquals(13, lines[4].newLineNumber)
    }

    @Test
    fun diffParser_handlesBinaryAndLargeDiffTruncation() {
        val binRes = DiffParser.parse("assets/icon.png", patch = null, changes = 0)
        assertTrue(binRes.isBinary)
        assertTrue(binRes.hunks.isEmpty())

        val hugePatch = buildString {
            appendLine("@@ -1,1 +1,100 @@")
            repeat(80) { appendLine("+line $it") }
        }
        val capped = DiffParser.parse("Huge.kt", hugePatch, changes = 80, maxLines = 25)
        assertFalse(capped.isBinary)
        assertTrue(capped.isTruncated)
        assertEquals(25, capped.hunks.first().lines.size)
    }

    @Test
    fun commitAggregator_mergesDeduplicatesSortsAndSlicesLatestTen() {
        val commits = (1..15).map { idx ->
            CommitSummary(
                sha = "sha_$idx",
                repoName = if (idx % 2 == 0) "repo_a" else "repo_b",
                repoFullName = "org/repo",
                messageSubject = "Commit #$idx",
                messageBody = "",
                authorName = "Dev",
                authorLogin = "dev",
                authorAvatarUrl = null,
                committerName = "Dev",
                timestampMillis = idx * 1_000L,
                htmlUrl = "",
            )
        }
        // Inject duplicate of sha_15 with older timestamp
        val withDup = commits + commits.last().copy(timestampMillis = 500L)

        val slice = CommitAggregator.sliceFeed(withDup, visibleCount = 10)
        assertEquals(10, slice.items.size)
        assertEquals(15, slice.totalAvailable)
        assertTrue(slice.hasMore)
        assertEquals("sha_15", slice.items.first().sha)
        assertEquals("sha_6", slice.items.last().sha)

        val page2 = CommitAggregator.sliceFeed(withDup, visibleCount = 20)
        assertEquals(15, page2.items.size)
        assertFalse(page2.hasMore)
    }

    @Test
    fun linkHeaderParser_extractsPaginationAndIsoTimestamps() {
        val header =
            """<https://api.github.com/orgs/demo/repos?page=2>; rel="next", """ +
                """<https://api.github.com/orgs/demo/repos?page=5>; rel="last""""
        val links = LinkHeaderParser.parse(header)
        assertTrue(links.hasNext)
        assertEquals("https://api.github.com/orgs/demo/repos?page=2", links.nextUrl)
        assertEquals("https://api.github.com/orgs/demo/repos?page=5", links.lastUrl)

        assertTrue(LinkHeaderParser.parseIso8601Millis("2026-12-29T18:30:00Z") > 0L)
        assertEquals(0L, LinkHeaderParser.parseIso8601Millis("not-a-date"))
    }

    @Test
    fun syntaxTokenizer_coversCompleteLineWithoutOverlap() {
        val line = """    val count: Int = 42 // comment "ignored""""
        val tokens = SyntaxTokenizer.tokenize(line, "Main.kt")
        assertTrue(tokens.isNotEmpty())
        assertTrue(tokens.any { it.kind == SyntaxTokenizer.TokenKind.KEYWORD })
        assertTrue(tokens.any { it.kind == SyntaxTokenizer.TokenKind.TYPE })
        assertTrue(tokens.any { it.kind == SyntaxTokenizer.TokenKind.NUMBER })
        assertTrue(tokens.any { it.kind == SyntaxTokenizer.TokenKind.COMMENT })
        assertEquals(0, tokens.first().start)
        assertEquals(line.length, tokens.last().end)
    }

    @Test
    fun configResolver_keepsOrganizationOwnerStrictlyIndependentFromMaintainer() {
        val config = OrgConfigResolver.resolve(
            OrgConfigResolver.RawConfigInputs(
                propGithubOrg = "AOSPA-ON-CMF-PHONE-1",
                propOwnerName = "Permanent%20Org%20Owner",
                propOwnerGithub = "https://github.com/PermanentOwner",
                propOwnerBio = "Org%20founder%20bio",
                propDeviceMaintainer = "Different%20Device%20Maintainer",
                propDeviceName = "CMF%20Phone%201",
                propRomVersion = "17.1.1%20Unofficial",
                resGithubOrg = "FallbackOrg",
                resOwnerName = "Fallback Owner",
                resOwnerGithub = "FallbackOwner",
                resOwnerBio = "Fallback bio",
                resProjectDescription = "Live updates",
                resDeviceMaintainer = "",
                resDeviceName = "",
                buildModel = "A015",
                buildDevice = "Tetris",
                appVersionName = "1.0.0",
                appVersionCode = 1L,
            ),
        )

        assertEquals("Permanent Org Owner", config.owner.ownerName)
        assertEquals("PermanentOwner", config.owner.ownerGithubHandle)
        assertEquals("https://github.com/PermanentOwner", config.owner.ownerGithubUrl)
        assertEquals("Different Device Maintainer", config.device.maintainerName)
        assertEquals("CMF Phone 1", config.device.deviceName)
        assertFalse(config.owner.ownerName == config.device.maintainerName)
    }
}
