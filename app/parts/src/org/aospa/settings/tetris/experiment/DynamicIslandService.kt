/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.aospa.settings.tetris.experiment

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.BatteryManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import org.aospa.settings.tetris.prefs.PartsPreferences
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Experimental Dynamic Island charging capsule overlay.
 * Renders a top-center dark glass pill while charging (or during preview), updating in place
 * without flicker and animating smoothly when tapped to inspect live charging telemetry.
 */
class DynamicIslandService : Service() {

    private lateinit var windowManager: WindowManager
    private var pillRoot: LinearLayout? = null
    private var pillBg: GradientDrawable? = null
    private var statusDot: View? = null
    private var statusText: TextView? = null
    private var percentText: TextView? = null
    private var detailContainer: LinearLayout? = null
    private var metricText: TextView? = null
    private var limitBadge: TextView? = null
    private var levelBar: ProgressBar? = null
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

        val isFull = status == BatteryManager.BATTERY_STATUS_FULL
        val accent = when {
            isFull -> Color.rgb(102, 232, 168)
            isCharging -> Color.rgb(74, 222, 128)
            else -> Color.rgb(138, 180, 248)
        }
        val label = when {
            isFull -> "Charged"
            isCharging -> if (watts >= 18.0) "Fast Charging" else "Charging"
            else -> "Charging Preview"
        }

        ensurePillAttached()
        updatePillContent(
            pct = pct,
            chargingLabel = label,
            accentColor = accent,
            tempC = tempC,
            voltageV = voltageV,
            currentMa = currentMa,
            watts = watts,
            limitText = if (state.chargeLimitEnabled) "Limit ${state.chargeLimitPercent}%" else "No limit",
        )
    }

    private fun ensurePillAttached() {
        if (pillRoot != null) return

        val mediumTypeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val pillShape = GradientDrawable().apply {
            setColor(Color.argb(246, 10, 12, 16))
            cornerRadius = dp(24).toFloat()
            setStroke(dp(1), Color.argb(56, 255, 255, 255))
        }
        pillBg = pillShape

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = pillShape
            elevation = dp(10).toFloat()
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setOnClickListener { view ->
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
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

        val dot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                marginEnd = dp(8)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(74, 222, 128))
            }
        }
        statusDot = dot

        val statusTv = TextView(this).apply {
            typeface = mediumTypeface
            setTextColor(Color.rgb(228, 234, 244))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(0, 0, dp(14), 0)
        }
        statusText = statusTv

        val pctTv = TextView(this).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        }
        percentText = pctTv

        compactRow.addView(dot)
        compactRow.addView(statusTv)
        compactRow.addView(pctTv)
        root.addView(compactRow)

        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            setPadding(0, dp(8), 0, dp(2))
        }

        val barTrack = GradientDrawable().apply {
            setColor(Color.argb(46, 255, 255, 255))
            cornerRadius = dp(4).toFloat()
        }
        val barFill = GradientDrawable().apply {
            setColor(Color.rgb(74, 222, 128))
            cornerRadius = dp(4).toFloat()
        }
        val barLayers = LayerDrawable(
            arrayOf(
                barTrack,
                ClipDrawable(barFill, Gravity.START, ClipDrawable.HORIZONTAL),
            ),
        ).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }

        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressDrawable = barLayers
            layoutParams = LinearLayout.LayoutParams(dp(210), dp(5)).apply {
                bottomMargin = dp(8)
            }
        }
        levelBar = progress

        val metricsTv = TextView(this).apply {
            typeface = mediumTypeface
            setTextColor(Color.rgb(198, 208, 222))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            gravity = Gravity.CENTER
        }
        metricText = metricsTv

        val badgeTv = TextView(this).apply {
            typeface = mediumTypeface
            setTextColor(Color.rgb(142, 156, 178))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setPadding(0, dp(4), 0, 0)
            gravity = Gravity.CENTER
        }
        limitBadge = badgeTv

        details.addView(progress)
        details.addView(metricsTv)
        details.addView(badgeTv)
        detailContainer = details
        root.addView(details)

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

        pillRoot = root
        runCatching { windowManager.addView(root, lp) }
    }

    private fun updatePillContent(
        pct: Int,
        chargingLabel: String,
        accentColor: Int,
        tempC: Double,
        voltageV: Double,
        currentMa: Int,
        watts: Double,
        limitText: String,
    ) {
        val root = pillRoot ?: return
        val transition = AutoTransition().apply { duration = 180L }
        runCatching { TransitionManager.beginDelayedTransition(root, transition) }

        pillBg?.cornerRadius = dp(if (expanded) 26 else 22).toFloat()
        root.setPadding(dp(16), dp(if (expanded) 10 else 8), dp(16), dp(if (expanded) 12 else 8))
        (statusDot?.background as? GradientDrawable)?.setColor(accentColor)
        statusText?.text = chargingLabel
        percentText?.text = "$pct%"
        percentText?.setTextColor(accentColor)

        levelBar?.progress = pct.coerceIn(0, 100)
        metricText?.text = String.format("%.1f W  ·  %d mA  ·  %.2f V  ·  %.1f°C", watts, currentMa, voltageV, tempC)
        limitBadge?.text = "$limitText  ·  Tap to collapse"
        detailContainer?.visibility = if (expanded) View.VISIBLE else View.GONE
    }

    private fun removePill() {
        pillRoot?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        pillRoot = null
        pillBg = null
        statusDot = null
        statusText = null
        percentText = null
        detailContainer = null
        metricText = null
        limitBadge = null
        levelBar = null
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).roundToInt()

    companion object {
        const val ACTION_SYNC = "org.aospa.settings.tetris.ISLAND_SYNC"
        const val ACTION_PREVIEW = "org.aospa.settings.tetris.ISLAND_PREVIEW"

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
