/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.aospa.settings.tetris.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import org.aospa.settings.tetris.prefs.AppIconColor

/**
 * Controls Tetris Parts visibility in the app drawer and switches among 6 colored launcher
 * activity-aliases while keeping Settings -> System -> Tetris Parts permanently accessible.
 */
object AppIconManager {

    private fun aliasNameFor(color: AppIconColor): String = when (color) {
        AppIconColor.ORANGE -> "org.aospa.settings.tetris.LauncherAliasOrange"
        AppIconColor.BLUE -> "org.aospa.settings.tetris.LauncherAliasBlue"
        AppIconColor.EMERALD -> "org.aospa.settings.tetris.LauncherAliasEmerald"
        AppIconColor.PURPLE -> "org.aospa.settings.tetris.LauncherAliasPurple"
        AppIconColor.CRIMSON -> "org.aospa.settings.tetris.LauncherAliasCrimson"
        AppIconColor.MONOCHROME -> "org.aospa.settings.tetris.LauncherAliasMono"
    }

    fun apply(context: Context, showInDrawer: Boolean, selectedColor: AppIconColor) {
        val pm = context.packageManager
        for (color in AppIconColor.entries) {
            val cn = ComponentName(context.packageName, aliasNameFor(color))
            val targetState = if (showInDrawer && color == selectedColor) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            runCatching {
                val current = pm.getComponentEnabledSetting(cn)
                if (current != targetState) {
                    pm.setComponentEnabledSetting(cn, targetState, PackageManager.DONT_KILL_APP)
                }
            }
        }
    }
}
