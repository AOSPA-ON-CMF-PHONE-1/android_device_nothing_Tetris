/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.tetris.experiment

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import org.lineageos.settings.tetris.prefs.PartsPreferences
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Experimental Dynamic Island overlay for charging activity.
 * Displays a compact top-center charging pill when plugged in (or during user preview)
 * and expands smoothly on tap to show live current, voltage, temperature, and charge limit.
 */
class DynamicIslandService : Service() {

    private lateinit var windowManager: WindowManager
    private var pillView: LinearLayout? = null
    private var expanded = false
    private var previewMode = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val autoCollapseRunnable = Runnable {
        expanded = false
        previewMode = false
        refreshFromBatteryIntent(registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshFromBatteryIntent(intent)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WindowManager::class.java)
        runCatching {
            registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        val state = PartsPreferences.current(this)
        if (!state.experimentalEnabled || !state.dynamicIslandEnabled) {
            removePill()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_PREVIEW) {
            previewMode = true
            expanded = true
            mainHandler.removeCallbacks(autoCollapseRunnable)
            mainHandler.postDelayed(autoCollapseRunnable, 8_000L)
        }
        refreshFromBatteryIntent(registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
        return START_STICKY
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(batteryReceiver) }
        removePill()
        super.onDestroy()
    }

    private fun refreshFromBatteryIntent(intent: Intent?) {
        val state = PartsPreferences.current(this)
        if (!state.experimentalEnabled || !state.dynamicIslandEnabled) {
            removePill()
            return
        }
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val isCharging = plugged != 0 || status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        if (!isCharging && !previewMode) {
            expanded = false
            removePill()
            return
        }

        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0
        val scale = (intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1)
        val pct = (level * 100) / scale
        val tempC = (intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
        val voltageV = (intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0) / 1000.0
        val bm = getSystemService(BatteryManager::class.java)
        val currentMa = abs(bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: 0) / 1000
        val watts = (voltageV * (currentMa / 1000.0))

        showPill(
            pct = pct,
            chargingLabel = if (status == BatteryManager.BATTERY_STATUS_FULL) "Full" else if (isCharging) "Charging" else "Preview",
            tempC = tempC,
            voltageV = voltageV,
            currentMa = currentMa,
            watts = watts,
            limitText = if (state.chargeLimitEnabled) "Limit ${state.chargeLimitPercent}%" else "Limit off",
        )
    }

    private fun showPill(
        pct: Int,
        chargingLabel: String,
        tempC: Double,
        voltageV: Double,
        currentMa: Int,
        watts: Double,
        limitText: String,
    ) {
        removePill()

        val pillShape = GradientDrawable().apply {
            setColor(Color.argb(242, 12, 14, 18))
            cornerRadius = dp(if (expanded) 26 else 22).toFloat()
            setStroke(dp(1), Color.argb(75, 255, 255, 255))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = pillShape
            setPadding(dp(16), dp(8), dp(16), dp(if (expanded) 12 else 8))
            setOnClickListener {
                expanded = !expanded
                mainHandler.removeCallbacks(autoCollapseRunnable)
                if (expanded) {
                    mainHandler.postDelayed(autoCollapseRunnable, 8_000L)
                }
                refreshFromBatteryIntent(registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
            }
        }

        val compactRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val bolt = TextView(this).apply {
            text = "⚡ $chargingLabel"
            setTextColor(Color.rgb(118, 255, 163))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(0, 0, dp(12), 0)
        }
        val pctTv = TextView(this).apply {
            text = "$pct%"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        }
        compactRow.addView(bolt)
        compactRow.addView(pctTv)
        root.addView(compactRow)

        if (expanded) {
            val detail = TextView(this).apply {
                text = String.format(
                    "%.1fW · %dmA · %.2fV · %.1f°C · %s",
                    watts,
                    currentMa,
                    voltageV,
                    tempC,
                    limitText,
                )
                setTextColor(Color.rgb(200, 210, 224))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setPadding(0, dp(6), 0, 0)
            }
            val hint = TextView(this).apply {
                text = "Tap pill to collapse"
                setTextColor(Color.rgb(132, 144, 162))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setPadding(0, dp(4), 0, 0)
                gravity = Gravity.CENTER_HORIZONTAL
            }
            root.addView(detail)
            root.addView(hint)
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(10)
        }

        pillView = root
        runCatching { windowManager.addView(root, lp) }
    }

    private fun removePill() {
        pillView?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        pillView = null
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).roundToInt()

    companion object {
        const val ACTION_SYNC = "org.lineageos.settings.tetris.ISLAND_SYNC"
        const val ACTION_PREVIEW = "org.lineageos.settings.tetris.ISLAND_PREVIEW"

        fun sync(context: Context, action: String = ACTION_SYNC) {
            val state = PartsPreferences.current(context)
            if (state.experimentalEnabled && state.dynamicIslandEnabled && Settings.canDrawOverlays(context)) {
                runCatching {
                    context.startService(Intent(context, DynamicIslandService::class.java).setAction(action))
                }
            } else {
                stop(context)
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, DynamicIslandService::class.java)) }
        }
    }
}
