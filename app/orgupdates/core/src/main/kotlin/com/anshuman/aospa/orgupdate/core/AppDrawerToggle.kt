/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate.core

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Toggles the launcher activity-alias (`LauncherAlias`) so users can hide Org Updates from
 * the app drawer while keeping it always accessible under Settings -> System -> Org Updates.
 */
object AppDrawerToggle {

    private const val LAUNCHER_ALIAS_SUFFIX = ".LauncherAlias"

    private fun aliasComponent(context: Context): ComponentName =
        ComponentName(context.packageName, "${context.packageName}$LAUNCHER_ALIAS_SUFFIX")

    fun isHiddenFromLauncher(context: Context): Boolean {
        val state = context.packageManager.getComponentEnabledSetting(aliasComponent(context))
        return state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    }

    fun setHiddenFromLauncher(context: Context, hidden: Boolean) {
        val newState = if (hidden) {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }
        context.packageManager.setComponentEnabledSetting(
            aliasComponent(context),
            newState,
            PackageManager.DONT_KILL_APP,
        )
    }
}
