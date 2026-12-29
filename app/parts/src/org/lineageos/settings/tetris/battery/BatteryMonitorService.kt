/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.tetris.battery

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.lineageos.settings.tetris.PartsActivity
import org.lineageos.settings.tetris.R
import org.lineageos.settings.tetris.prefs.BatteryHealthSample
import org.lineageos.settings.tetris.prefs.PartsPreferences
import kotlin.math.abs

/**
 * Background monitor coordinating:
 *  - Ongoing Battery Stats notification
 *  - Charge Alarm notification + 5 custom synthesized tones
 *  - Charge Limit enforced strictly via the existing ChargeBypassSession.manager (`charge_bypass`)
 *  - Periodic Battery Health History snapshots
 */
class BatteryMonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var limitOwnsBypass = false
    private var alarmFiredThisCharge = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent != null) handleBatteryIntent(intent)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
        runCatching {
            registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val state = PartsPreferences.current(this)
        val needed = state.batteryStatsNotification || state.chargeAlarmEnabled || state.chargeLimitEnabled
        if (!needed) {
            releaseOwnedBypassAsync()
            stopSelf()
            return START_NOT_STICKY
        }

        val sticky = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val notif = buildStatsNotification(sticky, state.chargeLimitEnabled, state.chargeLimitPercent)
        runCatching { startForeground(NOTIF_ID_STATS, notif) }
        if (sticky != null) handleBatteryIntent(sticky)
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(batteryReceiver) }
        releaseOwnedBypassAsync()
        scope.cancel()
        super.onDestroy()
    }

    private fun handleBatteryIntent(intent: Intent) {
        val state = PartsPreferences.current(this)
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        if (level < 0) return
        val pct = (level * 100) / scale
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        val voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
        val health = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)

        val bm = getSystemService(BatteryManager::class.java)
        val chargeCounterUah = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) ?: 0
        val estMah = if (pct > 15 && chargeCounterUah > 0) {
            ((chargeCounterUah / 1000.0) / (pct / 100.0)).toInt().coerceIn(1000, 7000)
        } else 0

        // 1. Record battery health history sample (throttled inside PartsPreferences)
        PartsPreferences.recordBatteryHealthSample(
            this,
            BatteryHealthSample(
                timestampMillis = System.currentTimeMillis(),
                levelPercent = pct,
                tempTenthsC = tempTenths,
                voltageMv = voltageMv,
                estimatedMah = estMah,
                healthStatus = health,
            ),
        )

        // 2. Enforce Charge Limit strictly via existing ChargeBypassSession.manager
        val decision = ChargeLimitDecisionEngine.evaluate(
            limitEnabled = state.chargeLimitEnabled,
            limitPercent = state.chargeLimitPercent,
            batteryPercent = pct,
            pluggedIn = plugged,
            limitCurrentlyOwnsBypass = limitOwnsBypass,
        )
        limitOwnsBypass = decision.limitOwnsBypass
        when (decision.action) {
            ChargeLimitDecisionEngine.Action.ENABLE_BYPASS -> {
                scope.launch { runCatching { ChargeBypassSession.manager.setRequested(true) } }
            }
            ChargeLimitDecisionEngine.Action.RELEASE_BYPASS -> {
                scope.launch { runCatching { ChargeBypassSession.manager.setRequested(false) } }
            }
            ChargeLimitDecisionEngine.Action.NONE -> Unit
        }

        // 3. Charge Alarm notification + custom tone
        if (!plugged || pct < (state.chargeAlarmPercent - 2)) {
            alarmFiredThisCharge = false
        } else if (state.chargeAlarmEnabled && pct >= state.chargeAlarmPercent && !alarmFiredThisCharge) {
            alarmFiredThisCharge = true
            postChargeAlarmNotification(pct, state.chargeAlarmTone.label)
            scope.launch { runCatching { ToneSynthesizer.playChargeTone(state.chargeAlarmTone) } }
        }

        // 4. Update Battery Stats ongoing notification
        val nm = getSystemService(NotificationManager::class.java)
        if (state.batteryStatsNotification || state.chargeLimitEnabled || state.chargeAlarmEnabled) {
            nm.notify(NOTIF_ID_STATS, buildStatsNotification(intent, state.chargeLimitEnabled, state.chargeLimitPercent))
        }
    }

    private fun releaseOwnedBypassAsync() {
        if (!limitOwnsBypass) return
        limitOwnsBypass = false
        scope.launch { runCatching { ChargeBypassSession.manager.setRequested(false) } }
    }

    private fun ensureChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_STATS,
                "Battery Stats & Charge Limit",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Live battery metrics and charge-limit monitor"
                setShowBadge(false)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ALARM,
                "Charge Alarm",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Alerts when battery reaches your target charge level"
            },
        )
    }

    private fun buildStatsNotification(
        intent: Intent?,
        limitEnabled: Boolean,
        limitPercent: Int,
    ): Notification {
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0
        val scale = (intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1)
        val pct = (level * 100) / scale
        val tempC = (intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
        val voltV = (intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0) / 1000.0
        val bm = getSystemService(BatteryManager::class.java)
        val ma = abs(bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: 0) / 1000

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, PartsActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val limitTag = if (limitEnabled) " · Limit ${limitPercent}%" else ""
        val bypassTag = if (limitOwnsBypass) " (Bypass Active)" else ""

        return Notification.Builder(this, CHANNEL_STATS)
            .setSmallIcon(R.drawable.ic_charge_power)
            .setContentTitle("Battery $pct% · ${String.format("%.1f°C", tempC)}$limitTag")
            .setContentText("${ma}mA · ${String.format("%.2fV", voltV)}$bypassTag")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .build()
    }

    private fun postChargeAlarmNotification(pct: Int, toneName: String) {
        val nm = getSystemService(NotificationManager::class.java)
        val notif = Notification.Builder(this, CHANNEL_ALARM)
            .setSmallIcon(R.drawable.ic_charge_power)
            .setContentTitle("Charge Target Reached ($pct%)")
            .setContentText("Played $toneName · unplug or let Charge Bypass hold level")
            .setAutoCancel(true)
            .build()
        nm.notify(NOTIF_ID_ALARM, notif)
    }

    companion object {
        private const val CHANNEL_STATS = "tetris_battery_stats"
        private const val CHANNEL_ALARM = "tetris_charge_alarm"
        private const val NOTIF_ID_STATS = 4101
        private const val NOTIF_ID_ALARM = 4102

        fun sync(context: Context) {
            val state = PartsPreferences.current(context)
            val needed = state.batteryStatsNotification || state.chargeAlarmEnabled || state.chargeLimitEnabled
            if (needed) {
                runCatching {
                    context.startForegroundService(Intent(context, BatteryMonitorService::class.java))
                }
            } else {
                runCatching { context.stopService(Intent(context, BatteryMonitorService::class.java)) }
            }
        }
    }
}
