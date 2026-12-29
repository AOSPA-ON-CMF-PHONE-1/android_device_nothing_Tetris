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
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import org.aospa.settings.tetris.prefs.NoVolumeStyle
import org.aospa.settings.tetris.prefs.OverlayTheme
import org.aospa.settings.tetris.prefs.PartsPreferences
import org.aospa.settings.tetris.prefs.PartsSettingsState
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Left-side-only floating NoVolume overlay supporting Wheel & Slim styles, expandable 5-stream
 * full volume list (Media, Call, Ring, Notification, Alarm), draggable Y position with lock,
 * Light/Dark/Auto theme, transparency, and best-effort window blur behind.
 */
class NoVolumeOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var audioManager: AudioManager
    private var rootView: LinearLayout? = null
    private var panelView: LinearLayout? = null
    private var handleView: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var expanded = false
    private val seekBars = LinkedHashMap<Int, SeekBar>()
    private val valueLabels = LinkedHashMap<Int, TextView>()

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            syncStreamSliders()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WindowManager::class.java)
        audioManager = getSystemService(AudioManager::class.java)
        runCatching {
            registerReceiver(
                volumeReceiver,
                IntentFilter("android.media.VOLUME_CHANGED_ACTION"),
                Context.RECEIVER_EXPORTED,
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        val state = PartsPreferences.current(this)
        if (!state.experimentalEnabled || !state.noVolumeEnabled) {
            removeOverlay()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_TOGGLE_EXPAND) {
            expanded = !expanded
        } else if (intent?.action == ACTION_EXPAND) {
            expanded = true
        }
        rebuildOverlay(state)
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(volumeReceiver) }
        removeOverlay()
        super.onDestroy()
    }

    private fun rebuildOverlay(state: PartsSettingsState) {
        removeOverlay()

        val displayHeight = resources.displayMetrics.heightPixels.coerceAtLeast(1200)
        val yPx = ((displayHeight * state.noVolumePositionPercent) / 100f).roundToInt()

        val dark = when (state.noVolumeTheme) {
            OverlayTheme.DARK -> true
            OverlayTheme.LIGHT -> false
            OverlayTheme.AUTO ->
                (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
        }

        val opacity = ((100 - state.noVolumeTransparencyPercent.coerceIn(0, 85)) * 255 / 100)
            .coerceIn(45, 255)
        val bgRgb = if (dark) Color.rgb(22, 24, 30) else Color.rgb(245, 247, 252)
        val bgColor = Color.argb(opacity, Color.red(bgRgb), Color.green(bgRgb), Color.blue(bgRgb))
        val accentColor = if (dark) Color.rgb(168, 199, 250) else Color.rgb(27, 110, 243)
        val textColor = if (dark) Color.WHITE else Color.rgb(22, 24, 30)
        val subTextColor = if (dark) Color.rgb(185, 193, 208) else Color.rgb(92, 100, 116)
        val strokeColor = if (dark) Color.argb(90, 255, 255, 255) else Color.argb(70, 0, 0, 0)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val handle = buildHandleView(state, bgColor, accentColor, textColor, strokeColor)
        handleView = handle
        container.addView(handle)

        val panel = buildVolumeListPanel(bgColor, accentColor, textColor, subTextColor, strokeColor)
        panel.visibility = if (expanded) View.VISIBLE else View.GONE
        panelView = panel
        container.addView(panel)

        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            (if (state.noVolumeBlurEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            } else 0)

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            // Left side ONLY as required.
            gravity = Gravity.TOP or Gravity.START
            x = dp(6)
            y = yPx
            if (state.noVolumeBlurEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { blurBehindRadius = 36 }
            }
        }

        rootView = container
        layoutParams = lp
        runCatching { windowManager.addView(container, lp) }
        syncStreamSliders()
    }

    private fun buildHandleView(
        state: PartsSettingsState,
        bgColor: Int,
        accentColor: Int,
        textColor: Int,
        strokeColor: Int,
    ): LinearLayout {
        val isWheel = state.noVolumeStyle == NoVolumeStyle.WHEEL
        val widthPx = dp(if (isWheel) 54 else 24)
        val heightPx = dp(if (isWheel) 136 else 124)

        val shape = GradientDrawable().apply {
            setColor(bgColor)
            cornerRadius = dp(if (isWheel) 27 else 12).toFloat()
            setStroke(dp(1), strokeColor)
        }

        val mediumTypeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val handle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = shape
            elevation = dp(8).toFloat()
            layoutParams = LinearLayout.LayoutParams(widthPx, heightPx)
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }

        if (isWheel) {
            val plus = TextView(this).apply {
                text = "+"
                typeface = mediumTypeface
                setTextColor(accentColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                gravity = Gravity.CENTER
                setOnClickListener { v ->
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0)
                    syncStreamSliders()
                }
            }
            val pct = TextView(this).apply {
                text = "${mediaPercent()}%"
                typeface = mediumTypeface
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                gravity = Gravity.CENTER
                tag = "wheel_pct"
            }
            val minus = TextView(this).apply {
                text = "−"
                typeface = mediumTypeface
                setTextColor(accentColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                gravity = Gravity.CENTER
                setOnClickListener { v ->
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0)
                    syncStreamSliders()
                }
            }
            handle.addView(plus)
            handle.addView(pct)
            handle.addView(minus)
        } else {
            val indicator = View(this).apply {
                background = GradientDrawable().apply {
                    setColor(accentColor)
                    cornerRadius = dp(4).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(dp(5), dp(52))
            }
            handle.addView(indicator)
        }

        // Tap to expand full 5-stream volume list beside left handle; drag vertically if unlocked
        // (or vertical wheel-scrub when locked!).
        var downY = 0f
        var startY = 0
        var dragged = false
        handle.setOnTouchListener { _, event ->
            val lp = layoutParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = event.rawY
                    startY = lp.y
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = event.rawY - downY
                    if (abs(dy) > dp(10)) {
                        dragged = true
                        if (!state.noVolumePositionLocked) {
                            val screenH = resources.displayMetrics.heightPixels.coerceAtLeast(1200)
                            val newY = (startY + dy.roundToInt()).coerceIn(dp(48), screenH - dp(180))
                            lp.y = newY
                            runCatching { windowManager.updateViewLayout(rootView, lp) }
                        } else if (abs(dy) > dp(24)) {
                            val dir = if (dy < 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
                            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0)
                            downY = event.rawY
                            syncStreamSliders()
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragged) {
                        handle.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        this@NoVolumeOverlayService.rootView?.let { r ->
                            runCatching { TransitionManager.beginDelayedTransition(r, AutoTransition().apply { duration = 160L }) }
                        }
                        expanded = !expanded
                        panelView?.visibility = if (expanded) View.VISIBLE else View.GONE
                        syncStreamSliders()
                    } else if (!state.noVolumePositionLocked) {
                        val screenH = resources.displayMetrics.heightPixels.coerceAtLeast(1200)
                        val pct = ((lp.y.toFloat() / screenH) * 100f).roundToInt().coerceIn(10, 85)
                        PartsPreferences.update(this) { it.copy(noVolumePositionPercent = pct) }
                    }
                    true
                }
                else -> false
            }
        }
        return handle
    }

    private fun buildVolumeListPanel(
        bgColor: Int,
        accentColor: Int,
        textColor: Int,
        subTextColor: Int,
        strokeColor: Int,
    ): LinearLayout {
        seekBars.clear()
        valueLabels.clear()

        val shape = GradientDrawable().apply {
            setColor(bgColor)
            cornerRadius = dp(24).toFloat()
            setStroke(dp(1), strokeColor)
        }

        val mediumTypeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape
            elevation = dp(10).toFloat()
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(dp(248), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(8)
            }
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(4))
        }
        val title = TextView(this).apply {
            text = "Volume Mixer"
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val close = TextView(this).apply {
            text = "Done"
            typeface = mediumTypeface
            setTextColor(accentColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(10), dp(4), dp(4), dp(4))
            setOnClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                this@NoVolumeOverlayService.rootView?.let { r ->
                    runCatching { TransitionManager.beginDelayedTransition(r, AutoTransition().apply { duration = 150L }) }
                }
                expanded = false
                panelView?.visibility = View.GONE
            }
        }
        headerRow.addView(title)
        headerRow.addView(close)
        panel.addView(headerRow)

        val streams = listOf(
            AudioManager.STREAM_MUSIC to "Media",
            AudioManager.STREAM_VOICE_CALL to "Call",
            AudioManager.STREAM_RING to "Ring",
            AudioManager.STREAM_NOTIFICATION to "Notification",
            AudioManager.STREAM_ALARM to "Alarm",
        )

        streams.forEach { (stream, label) ->
            val maxVol = audioManager.getStreamMaxVolume(stream).coerceAtLeast(1)
            val curVol = audioManager.getStreamVolume(stream)

            val labelRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(6), 0, 0)
            }
            val nameTv = TextView(this).apply {
                text = label
                typeface = mediumTypeface
                setTextColor(subTextColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { v ->
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    val cur = audioManager.getStreamVolume(stream)
                    val next = if (cur > 0) 0 else (maxVol / 2).coerceAtLeast(1)
                    runCatching { audioManager.setStreamVolume(stream, next, 0) }
                    syncStreamSliders()
                }
            }
            val valTv = TextView(this).apply {
                text = "${(curVol * 100) / maxVol}%"
                typeface = mediumTypeface
                setTextColor(accentColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            }
            labelRow.addView(nameTv)
            labelRow.addView(valTv)
            panel.addView(labelRow)

            val seek = SeekBar(this).apply {
                max = maxVol
                progress = curVol
                progressTintList = ColorStateList.valueOf(accentColor)
                thumbTintList = ColorStateList.valueOf(accentColor)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                        if (fromUser) {
                            sb?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            runCatching { audioManager.setStreamVolume(stream, progress, 0) }
                            valTv.text = "${(progress * 100) / maxVol}%"
                            updateWheelPercent()
                        }
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                    override fun onStopTrackingTouch(sb: SeekBar?) = Unit
                })
            }
            seekBars[stream] = seek
            valueLabels[stream] = valTv
            panel.addView(seek)
        }
        return panel
    }

    private fun syncStreamSliders() {
        seekBars.forEach { (stream, bar) ->
            val maxVol = audioManager.getStreamMaxVolume(stream).coerceAtLeast(1)
            val curVol = audioManager.getStreamVolume(stream)
            if (bar.progress != curVol) bar.progress = curVol
            valueLabels[stream]?.text = "${(curVol * 100) / maxVol}%"
        }
        updateWheelPercent()
    }

    private fun updateWheelPercent() {
        handleView?.findViewWithTag<TextView>("wheel_pct")?.text = "${mediaPercent()}%"
    }

    private fun mediaPercent(): Int {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return (cur * 100) / max
    }

    private fun removeOverlay() {
        rootView?.let { v ->
            runCatching { windowManager.removeView(v) }
        }
        rootView = null
        panelView = null
        handleView = null
        layoutParams = null
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).roundToInt()

    companion object {
        const val ACTION_REFRESH = "org.aospa.settings.tetris.NOVOLUME_REFRESH"
        const val ACTION_TOGGLE_EXPAND = "org.aospa.settings.tetris.NOVOLUME_TOGGLE"
        const val ACTION_EXPAND = "org.aospa.settings.tetris.NOVOLUME_EXPAND"

        fun sync(context: Context, action: String = ACTION_REFRESH) {
            val state = PartsPreferences.current(context)
            if (state.experimentalEnabled && state.noVolumeEnabled && Settings.canDrawOverlays(context)) {
                runCatching {
                    context.startService(Intent(context, NoVolumeOverlayService::class.java).setAction(action))
                }
            } else {
                stop(context)
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, NoVolumeOverlayService::class.java)) }
        }
    }
}
