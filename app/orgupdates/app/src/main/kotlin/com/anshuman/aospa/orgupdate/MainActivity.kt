/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import com.anshuman.aospa.orgupdate.domain.model.SyncSettings
import com.anshuman.aospa.orgupdate.ui.navigation.OrgUpdatesApp
import com.anshuman.aospa.orgupdate.ui.theme.OrgUpdatesTheme
import com.anshuman.aospa.orgupdate.ui.theme.isThemeDark

/**
 * Edge-to-edge main activity hosting the Material 3 Expressive Organization Updates app.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        val container = (application as OrgUpdatesApplication).appContainer

        setContent {
            val settings by container.preferencesStore.settings.collectAsState(
                initial = SyncSettings(),
            )
            val dark = isThemeDark(settings.themeMode)

            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }

            OrgUpdatesTheme(
                themeMode = settings.themeMode,
                dynamicColors = settings.dynamicColors,
            ) {
                OrgUpdatesApp(
                    repository = container.repository,
                    prefs = container.preferencesStore,
                    imageLoader = container.imageLoader,
                )
            }
        }
    }
}
