/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.tetris.smart

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.lineageos.settings.tetris.experiment.NoVolumeOverlayService
import org.lineageos.settings.tetris.prefs.PartsPreferences
import org.lineageos.settings.tetris.prefs.VolumeDoubleAction
import org.lineageos.settings.tetris.tools.OptimizeLevel
import org.lineageos.settings.tetris.tools.SystemEngine

/**
 * AccessibilityService powering two non-kernel features cleanly:
 *  1. Button Actions: Volume Up / Volume Down double-press detection (320ms window)
 *  2. Per-App Profiles: reacts to foreground window package changes
 */
class ButtonActionService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastVolUpDownAt = 0L
    private var lastVolDownDownAt = 0L
    private var torchEnabled = false

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return
            ProfilesManager.applyForForegroundPackage(this, pkg)
        }
    }

    override fun onInterrupt() = Unit

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) return false
        val state = PartsPreferences.current(this)
        val now = SystemClock.uptimeMillis()

        return when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> {
                val action = state.volumeUpDoubleAction
                if (action == VolumeDoubleAction.NONE) {
                    false
                } else if (now - lastVolUpDownAt <= DOUBLE_PRESS_WINDOW_MS) {
                    lastVolUpDownAt = 0L
                    dispatchAction(action)
                    true
                } else {
                    lastVolUpDownAt = now
                    false
                }
            }
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                val action = state.volumeDownDoubleAction
                if (action == VolumeDoubleAction.NONE) {
                    false
                } else if (now - lastVolDownDownAt <= DOUBLE_PRESS_WINDOW_MS) {
                    lastVolDownDownAt = 0L
                    dispatchAction(action)
                    true
                } else {
                    lastVolDownDownAt = now
                    false
                }
            }
            else -> false
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun dispatchAction(action: VolumeDoubleAction) {
        when (action) {
            VolumeDoubleAction.NONE -> Unit
            VolumeDoubleAction.TOGGLE_TORCH -> toggleTorch()
            VolumeDoubleAction.MEDIA_PLAY_PAUSE -> sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            VolumeDoubleAction.MEDIA_NEXT -> sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
            VolumeDoubleAction.OPEN_NOVOLUME ->
                NoVolumeOverlayService.sync(this, NoVolumeOverlayService.ACTION_TOGGLE_EXPAND)
            VolumeDoubleAction.QUICK_OPTIMIZE -> {
                scope.launch { runCatching { SystemEngine.runOptimize(this@ButtonActionService, OptimizeLevel.QUICK) } }
            }
        }
    }

    private fun toggleTorch() {
        runCatching {
            val cm = getSystemService(CameraManager::class.java) ?: return
            val backFlashId = cm.cameraIdList.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                    chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: return
            torchEnabled = !torchEnabled
            cm.setTorchMode(backFlashId, torchEnabled)
        }
    }

    private fun sendMediaKey(keyCode: Int) {
        runCatching {
            val am = getSystemService(AudioManager::class.java) ?: return
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }

    companion object {
        private const val DOUBLE_PRESS_WINDOW_MS = 320L

        fun isEnabled(context: Context): Boolean {
            val enabled = android.provider.Settings.Secure.getString(
                context.contentResolver,
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ).orEmpty()
            return enabled.contains(ButtonActionService::class.java.name)
        }
    }
}
