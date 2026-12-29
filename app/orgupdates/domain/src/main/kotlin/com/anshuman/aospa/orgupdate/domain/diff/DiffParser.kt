/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate.domain.diff

import com.anshuman.aospa.orgupdate.domain.model.DiffHunk
import com.anshuman.aospa.orgupdate.domain.model.DiffLine
import com.anshuman.aospa.orgupdate.domain.model.DiffLineType

/**
 * Parses GitHub unified diff patch strings into structured hunks with accurate old/new line numbers.
 * Caps per-file parsed line count so massive generated patches never freeze or OOM the UI.
 */
object DiffParser {

    const val DEFAULT_MAX_LINES_PER_FILE: Int = 1_500

    private val HUNK_REGEX = Regex("""^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@(.*)$""")

    private val BINARY_EXTENSIONS = setOf(
        "png", "jpg", "jpeg", "webp", "gif", "bmp", "ico", "heic", "avif",
        "apk", "jar", "aar", "dex", "odex", "vdex", "art", "so", "ko", "o", "a",
        "elf", "bin", "img", "zip", "gz", "tar", "xz", "7z", "zst", "bz2",
        "ttf", "otf", "woff", "woff2", "pdf", "mp3", "mp4", "ogg", "wav", "flac",
    )

    data class ParseResult(
        val hunks: List<DiffHunk>,
        val isBinary: Boolean,
        val isTruncated: Boolean,
    )

    fun isLikelyBinaryFilename(filename: String): Boolean {
        val dot = filename.lastIndexOf('.')
        if (dot < 0 || dot == filename.lastIndex) return false
        return filename.substring(dot + 1).lowercase() in BINARY_EXTENSIONS
    }

    fun parse(
        filename: String,
        patch: String?,
        changes: Int = 0,
        maxLines: Int = DEFAULT_MAX_LINES_PER_FILE,
    ): ParseResult {
        if (patch.isNullOrBlank()) {
            val binary = isLikelyBinaryFilename(filename) || changes == 0
            return ParseResult(
                hunks = emptyList(),
                isBinary = binary,
                isTruncated = !binary && changes > 0,
            )
        }

        if (patch.contains('\u0000') || patch.startsWith("Binary files ")) {
            return ParseResult(hunks = emptyList(), isBinary = true, isTruncated = false)
        }

        val rawLines = patch.split('\n')
        val hunks = mutableListOf<DiffHunk>()
        var currentHeader: String? = null
        var currentOldStart = 1
        var currentNewStart = 1
        var oldLine = 1
        var newLine = 1
        var currentLines = mutableListOf<DiffLine>()
        var emittedLines = 0
        var truncated = false

        fun flushHunk() {
            val header = currentHeader ?: return
            hunks += DiffHunk(
                header = header,
                oldStart = currentOldStart,
                newStart = currentNewStart,
                lines = currentLines,
            )
            currentLines = mutableListOf()
        }

        for (rawLine in rawLines) {
            if (emittedLines >= maxLines) {
                truncated = true
                break
            }

            val line = rawLine.trimEnd('\r')
            val hunkMatch = HUNK_REGEX.matchEntire(line)
            if (hunkMatch != null) {
                flushHunk()
                currentHeader = line
                currentOldStart = hunkMatch.groupValues[1].toIntOrNull() ?: 1
                currentNewStart = hunkMatch.groupValues[2].toIntOrNull() ?: 1
                oldLine = currentOldStart
                newLine = currentNewStart
                continue
            }

            if (currentHeader == null) {
                currentHeader = "@@ -1 +1 @@"
                currentOldStart = 1
                currentNewStart = 1
                oldLine = 1
                newLine = 1
            }

            when {
                line.startsWith('+') -> {
                    currentLines += DiffLine(
                        type = DiffLineType.ADDED,
                        oldLineNumber = null,
                        newLineNumber = newLine++,
                        content = line.substring(1),
                    )
                    emittedLines++
                }

                line.startsWith('-') -> {
                    currentLines += DiffLine(
                        type = DiffLineType.REMOVED,
                        oldLineNumber = oldLine++,
                        newLineNumber = null,
                        content = line.substring(1),
                    )
                    emittedLines++
                }

                line.startsWith("\\ No newline") -> {
                    currentLines += DiffLine(
                        type = DiffLineType.META,
                        oldLineNumber = null,
                        newLineNumber = null,
                        content = line,
                    )
                    emittedLines++
                }

                else -> {
                    val content = if (line.startsWith(' ')) line.substring(1) else line
                    currentLines += DiffLine(
                        type = DiffLineType.CONTEXT,
                        oldLineNumber = oldLine++,
                        newLineNumber = newLine++,
                        content = content,
                    )
                    emittedLines++
                }
            }
        }

        flushHunk()
        return ParseResult(hunks = hunks, isBinary = false, isTruncated = truncated)
    }
}
