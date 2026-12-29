/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.tetris.tools

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.lineageos.settings.tetris.memory.MemoryRepository
import org.lineageos.settings.tetris.prefs.PartsPreferences

enum class OptimizeLevel(val label: String) {
    QUICK("Quick Optimize"),
    DEEP("Deep Optimize"),
}

data class OptimizeReport(
    val level: OptimizeLevel,
    val blockedByHeatGuard: Boolean,
    val temperatureC: Double,
    val heatGuardLimitC: Int,
    val trimmedCount: Int,
    val reclaimedMb: Long,
    val summary: String,
)

/**
 * System Engine providing Quick & Deep background memory optimization protected by a live
 * Heat Guard that aborts heavy trims when battery/device temperature exceeds the user threshold.
 */
object SystemEngine {

    fun isBlockedByHeat(tempCelsius: Double, heatGuardLimitC: Int): Boolean =
        tempCelsius >= heatGuardLimitC.toDouble()

    suspend fun runOptimize(context: Context, level: OptimizeLevel): OptimizeReport =
        withContext(Dispatchers.IO) {
            val appCtx = context.applicationContext
            val state = PartsPreferences.current(appCtx)
            val tempC = readBatteryTempC(appCtx)
            val limitC = state.heatGuardCelsius

            if (isBlockedByHeat(tempC, limitC)) {
                return@withContext OptimizeReport(
                    level = level,
                    blockedByHeatGuard = true,
                    temperatureC = tempC,
                    heatGuardLimitC = limitC,
                    trimmedCount = 0,
                    reclaimedMb = 0L,
                    summary = "Heat Guard paused ${level.label}: battery is ${String.format("%.1f°C", tempC)} (limit ${limitC}°C).",
                )
            }

            val am = appCtx.getSystemService(ActivityManager::class.java)
            val beforeInfo = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val repo = MemoryRepository(appCtx)
            val snapshot = repo.snapshot()
            val candidates = snapshot.apps.orEmpty()
            val targets = when (level) {
                OptimizeLevel.QUICK -> candidates.take(6)
                OptimizeLevel.DEEP -> candidates
            }

            var trimmed = 0
            targets.forEach { app ->
                runCatching {
                    am.killBackgroundProcesses(app.packageName)
                    trimmed++
                }
            }
            if (level == OptimizeLevel.DEEP) {
                System.gc()
            }

            val afterInfo = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val reclaimedMb = ((afterInfo.availMem - beforeInfo.availMem) / (1024L * 1024L))
                .coerceAtLeast(0L)

            OptimizeReport(
                level = level,
                blockedByHeatGuard = false,
                temperatureC = tempC,
                heatGuardLimitC = limitC,
                trimmedCount = trimmed,
                reclaimedMb = reclaimedMb,
                summary = "${level.label} finished (${String.format("%.1f°C", tempC)}): trimmed $trimmed background app(s), freed ~${reclaimedMb} MB.",
            )
        }

    fun readBatteryTempC(context: Context): Double {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val tenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 300) ?: 300
        return tenths / 10.0
    }
}
