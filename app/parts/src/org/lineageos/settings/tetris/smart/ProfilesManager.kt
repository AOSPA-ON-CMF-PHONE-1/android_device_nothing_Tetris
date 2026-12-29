/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.tetris.smart

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.lineageos.settings.tetris.battery.BatteryMonitorService
import org.lineageos.settings.tetris.prefs.PartsPreferences
import org.lineageos.settings.tetris.prefs.ScheduledProfile
import org.lineageos.settings.tetris.tools.RefreshRateManager
import java.util.Calendar

object ProfilesManager {

    private var lastAppliedPackage: String? = null

    fun applyForForegroundPackage(context: Context, packageName: String) {
        if (packageName == lastAppliedPackage) return
        lastAppliedPackage = packageName
        val state = PartsPreferences.current(context)
        val match = state.perAppProfiles.firstOrNull { it.packageName == packageName }
        if (match != null) {
            RefreshRateManager.apply(context, match.preset.refreshRate)
        } else {
            // Fall back to active scheduled profile or user's default refresh rate.
            val cal = Calendar.getInstance()
            val activeSchedule = ProfileScheduleEvaluator.findActiveSchedule(
                state.scheduledProfiles,
                cal.get(Calendar.HOUR_OF_DAY),
                cal.get(Calendar.MINUTE),
            )
            val fallback = activeSchedule?.refreshRate ?: state.refreshRateMode
            RefreshRateManager.apply(context, fallback)
        }
    }

    fun evaluateSchedulesNow(context: Context) {
        val state = PartsPreferences.current(context)
        val cal = Calendar.getInstance()
        val active = ProfileScheduleEvaluator.findActiveSchedule(
            state.scheduledProfiles,
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE),
        )
        if (active != null) {
            RefreshRateManager.apply(context, active.refreshRate)
            if (active.enableChargeLimit && !state.chargeLimitEnabled) {
                PartsPreferences.update(context) {
                    it.copy(
                        chargeLimitEnabled = true,
                        chargeLimitPercent = active.chargeLimitPercent,
                    )
                }
                BatteryMonitorService.sync(context)
            }
        }
    }

    fun schedulePeriodicEvaluation(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context,
            4201,
            Intent(context, ProfileScheduleReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val hasEnabled = PartsPreferences.current(context).scheduledProfiles.any { it.enabled }
        if (hasEnabled) {
            val triggerAt = System.currentTimeMillis() + 15 * 60_000L
            runCatching {
                am.setInexactRepeating(
                    AlarmManager.RTC,
                    triggerAt,
                    AlarmManager.INTERVAL_FIFTEEN_MINUTES,
                    pi,
                )
            }
            evaluateSchedulesNow(context)
        } else {
            runCatching { am.cancel(pi) }
        }
    }
}

class ProfileScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        ProfilesManager.evaluateSchedulesNow(context)
    }
}
