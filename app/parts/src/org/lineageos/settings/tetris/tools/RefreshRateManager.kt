/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.tetris.tools

import android.content.Context
import android.provider.Settings
import org.lineageos.settings.tetris.prefs.PartsPreferences
import org.lineageos.settings.tetris.prefs.RefreshRateMode

/**
 * Applies Auto / 60 / 90 / 120 Hz display refresh rates via Android's standard
 * Settings.System `min_refresh_rate` and `peak_refresh_rate` keys (no kernel edits required).
 */
object RefreshRateManager {

    private const val KEY_MIN_REFRESH_RATE = "min_refresh_rate"
    private const val KEY_PEAK_REFRESH_RATE = "peak_refresh_rate"

    fun readCurrent(context: Context): RefreshRateMode {
        val resolver = context.contentResolver
        val minHz = runCatching { Settings.System.getFloat(resolver, KEY_MIN_REFRESH_RATE, 60f) }.getOrDefault(60f)
        val peakHz = runCatching { Settings.System.getFloat(resolver, KEY_PEAK_REFRESH_RATE, 120f) }.getOrDefault(120f)
        return when {
            peakHz <= 61f -> RefreshRateMode.HZ_60
            peakHz <= 91f && minHz >= 89f -> RefreshRateMode.HZ_90
            minHz >= 119f && peakHz >= 119f -> RefreshRateMode.HZ_120
            else -> RefreshRateMode.AUTO
        }
    }

    fun apply(context: Context, mode: RefreshRateMode): Boolean = runCatching {
        val resolver = context.contentResolver
        Settings.System.putFloat(resolver, KEY_MIN_REFRESH_RATE, mode.minHz)
        Settings.System.putFloat(resolver, KEY_PEAK_REFRESH_RATE, mode.peakHz)
        PartsPreferences.update(context) { it.copy(refreshRateMode = mode) }
        true
    }.getOrDefault(false)
}
