/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate.core

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

sealed interface AppResult<out T> {
    data class Success<T>(val data: T) : AppResult<T>
    data class Error(
        val message: String,
        val isOffline: Boolean = false,
        val isRateLimited: Boolean = false,
        val cause: Throwable? = null,
    ) : AppResult<Nothing>
}

object TimeFormatter {

    private val ABSOLUTE_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MMM d, yyyy · HH:mm", Locale.US)

    private val SHORT_DATE_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

    fun formatRelative(timestampMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        if (timestampMillis <= 0L) return "Unknown time"
        val deltaSec = ((nowMillis - timestampMillis) / 1000L).coerceAtLeast(0L)
        return when {
            deltaSec < 45 -> "Just now"
            deltaSec < 3_600 -> "${deltaSec / 60}m ago"
            deltaSec < 86_400 -> "${deltaSec / 3_600}h ago"
            deltaSec < 604_800 -> "${deltaSec / 86_400}d ago"
            deltaSec < 2_592_000 -> "${deltaSec / 604_800}w ago"
            else -> Instant.ofEpochMilli(timestampMillis)
                .atZone(ZoneId.systemDefault())
                .format(SHORT_DATE_FORMATTER)
        }
    }

    fun formatAbsolute(timestampMillis: Long): String {
        if (timestampMillis <= 0L) return "Unknown date"
        return Instant.ofEpochMilli(timestampMillis)
            .atZone(ZoneId.systemDefault())
            .format(ABSOLUTE_FORMATTER)
    }

    fun formatResetCountdown(resetEpochSeconds: Long, nowMillis: Long = System.currentTimeMillis()): String {
        val remainingSec = (resetEpochSeconds - (nowMillis / 1000L)).coerceAtLeast(0L)
        val minutes = (remainingSec / 60L).coerceAtLeast(1L)
        return if (minutes < 60) "${minutes}m" else "${minutes / 60}h ${minutes % 60}m"
    }
}
