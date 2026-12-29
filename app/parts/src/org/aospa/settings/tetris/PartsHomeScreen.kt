/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.aospa.settings.tetris

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.DeviceThermostat
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.aospa.settings.tetris.battery.BatteryMonitorService
import org.aospa.settings.tetris.consent.TermsActivity
import org.aospa.settings.tetris.experiment.DynamicIslandService
import org.aospa.settings.tetris.experiment.ExperimentTabScreen
import org.aospa.settings.tetris.experiment.NoVolumeOverlayService
import org.aospa.settings.tetris.prefs.PartsPreferences
import org.aospa.settings.tetris.settings.PasswordLockOverlay
import org.aospa.settings.tetris.settings.SettingsTabScreen
import org.aospa.settings.tetris.smart.AskTetrisAction
import org.aospa.settings.tetris.smart.ProfilesManager
import org.aospa.settings.tetris.tools.ActiveToolDialog
import org.aospa.settings.tetris.tools.AskTetrisDialog
import org.aospa.settings.tetris.tools.ButtonActionsDialog
import org.aospa.settings.tetris.tools.PrivateDnsController
import org.aospa.settings.tetris.tools.PrivateDnsDialog
import org.aospa.settings.tetris.tools.PrivateDnsMode
import org.aospa.settings.tetris.tools.ProfilesDialog
import org.aospa.settings.tetris.tools.RefreshRateDialog
import org.aospa.settings.tetris.tools.RefreshRateManager
import org.aospa.settings.tetris.tools.SpeakerCleanerDialog
import org.aospa.settings.tetris.tools.SpeedTestDialog
import org.aospa.settings.tetris.tools.SystemEngineDialog
import org.aospa.settings.tetris.ui.FloatingGlassNavPill
import org.aospa.settings.tetris.ui.GlassNavItem
import org.aospa.settings.tetris.ui.PartsGroupDivider
import org.aospa.settings.tetris.ui.PartsPreference
import org.aospa.settings.tetris.ui.PartsPreferenceGroup
import org.aospa.settings.tetris.ui.PartsScaffold

private const val TAB_HOME = "home"
private const val TAB_SETTINGS = "settings"
private const val TAB_EXPERIMENT = "experiment"

@Composable
fun PartsHomeScreen(onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val context = LocalContext.current
    val state by PartsPreferences.observe(context).collectAsState()
    var unlocked by rememberSaveable { mutableStateOf(!state.passwordEnabled) }
    var selectedTab by rememberSaveable { mutableStateOf(TAB_HOME) }
    var activeDialog by remember { mutableStateOf<ActiveToolDialog?>(null) }

    // Ensure Experiment tab collapses cleanly if user disables experimental features.
    LaunchedEffect(state.experimentalEnabled) {
        if (!state.experimentalEnabled && selectedTab == TAB_EXPERIMENT) {
            selectedTab = TAB_HOME
        }
    }

    // Keep enabled background services synchronized cleanly on app open.
    LaunchedEffect(Unit) {
        BatteryMonitorService.sync(context)
        NoVolumeOverlayService.sync(context)
        DynamicIslandService.sync(context)
        ProfilesManager.schedulePeriodicEvaluation(context)
    }

    if (state.passwordEnabled && state.passwordHash.isNotEmpty() && !unlocked) {
        PasswordLockOverlay(
            storedHash = state.passwordHash,
            onUnlocked = { unlocked = true },
            onExit = onBack,
        )
        return
    }

    val navItems = remember(state.experimentalEnabled) {
        buildList {
            add(GlassNavItem(TAB_HOME, "Home", Icons.Outlined.Home, Icons.Rounded.Home))
            add(GlassNavItem(TAB_SETTINGS, "Settings", Icons.Outlined.Settings, Icons.Rounded.Settings))
            if (state.experimentalEnabled) {
                add(GlassNavItem(TAB_EXPERIMENT, "Experiment", Icons.Outlined.Science, Icons.Rounded.Science))
            }
        }
    }

    val repository = remember(context) { DeviceInfoRepository(context) }
    val capacity by produceState<DeviceCapacity?>(null, repository) {
        value = withContext(Dispatchers.IO) { repository.readCapacity() }
    }

    val topTitle = when (selectedTab) {
        TAB_SETTINGS -> "Settings"
        TAB_EXPERIMENT -> "Experiment Lab"
        else -> stringResource(R.string.parts_title)
    }
    val topSubtitle = when (selectedTab) {
        TAB_SETTINGS -> "Glass UI, backup, icons & security"
        TAB_EXPERIMENT -> "NoVolume & Dynamic Island overlays"
        else -> stringResource(R.string.parts_device_name)
    }

    PartsScaffold(
        title = topTitle,
        subtitle = topSubtitle,
        onBack = onBack,
        floatingOverlay = {
            androidx.compose.foundation.layout.Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.BottomCenter,
            ) {
                FloatingGlassNavPill(
                    items = navItems,
                    selectedId = selectedTab,
                    onSelect = { selectedTab = it },
                )
            }
        },
    ) { padding ->
        val tabPadding = PaddingValues(
            top = padding.calculateTopPadding() + 6.dp,
            bottom = padding.calculateBottomPadding() + 104.dp,
        )

        Crossfade(
            targetState = selectedTab,
            animationSpec = tween(durationMillis = 220),
            label = "partsTabCrossfade",
        ) { activeTab ->
        when (activeTab) {
            TAB_SETTINGS -> SettingsTabScreen(
                contentPadding = tabPadding,
                onOpenTerms = {
                    runCatching {
                        context.startActivity(TermsActivity.intent(context, mandatory = false))
                    }
                },
            )

            TAB_EXPERIMENT -> ExperimentTabScreen(contentPadding = tabPadding)

            else -> {
                val currentHz = remember(activeDialog) { RefreshRateManager.readCurrent(context).label }
                val currentDns = remember(activeDialog) {
                    val d = PrivateDnsController.read(context)
                    if (d.mode == PrivateDnsMode.HOSTNAME) d.hostname else d.mode.label
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = tabPadding,
                ) {
                    item("device") {
                        DeviceHero(stringResource(R.string.parts_device_name))
                    }
                    item("specifications") {
                        DeviceSpecifications(capacity)
                    }
                    item("performance") {
                        PartsPreferenceGroup(title = stringResource(R.string.parts_performance)) {
                            PartsPreference(
                                title = stringResource(R.string.parts_cpu_title),
                                summary = stringResource(R.string.parts_cpu_summary),
                                icon = Icons.Filled.Speed,
                                onClick = { onNavigate("cpu") },
                            )
                            PartsGroupDivider()
                            PartsPreference(
                                title = stringResource(R.string.gpu_settings_title),
                                summary = stringResource(R.string.gpu_home_summary),
                                icon = Icons.Filled.DeveloperBoard,
                                onClick = { onNavigate("gpu") },
                            )
                            PartsGroupDivider()
                            PartsPreference(
                                title = stringResource(R.string.parts_display_title),
                                summary = stringResource(R.string.parts_display_summary),
                                icon = Icons.Filled.Brightness6,
                                onClick = { onNavigate("display") },
                            )
                            PartsGroupDivider()
                            PartsPreference(
                                title = stringResource(R.string.parts_memory_title),
                                summary = stringResource(R.string.parts_memory_summary),
                                icon = Icons.Filled.Memory,
                                onClick = { onNavigate("memory") },
                            )
                        }
                    }
                    item("status") {
                        PartsPreferenceGroup(title = stringResource(R.string.parts_device_status)) {
                            PartsPreference(
                                title = stringResource(R.string.network_title),
                                summary = stringResource(R.string.network_home_summary),
                                icon = Icons.Filled.Wifi,
                                onClick = { onNavigate("network") },
                            )
                            PartsGroupDivider()
                            PartsPreference(
                                title = stringResource(R.string.parts_temperature_title),
                                summary = stringResource(R.string.parts_temperature_summary),
                                icon = Icons.Filled.DeviceThermostat,
                                onClick = { onNavigate("temperature") },
                            )
                            PartsGroupDivider()
                            PartsPreference(
                                title = stringResource(R.string.parts_battery_title),
                                summary = stringResource(R.string.parts_battery_summary),
                                icon = Icons.Filled.BatteryChargingFull,
                                onClick = { onNavigate("battery") },
                            )
                        }
                    }
                    item("tools_optimization") {
                        PartsPreferenceGroup(title = "Tools & Optimization") {
                            PartsPreference(
                                title = "Refresh Rate",
                                summary = "Current: $currentHz · Auto, 60, 90, or 120 Hz",
                                icon = Icons.Rounded.Refresh,
                                onClick = { activeDialog = ActiveToolDialog.REFRESH_RATE },
                            )
                            PartsGroupDivider()
                            PartsPreference(
                                title = "System Engine",
                                summary = "Quick & Deep Optimize · Heat Guard at ${state.heatGuardCelsius}°C",
                                icon = Icons.Rounded.CleaningServices,
                                onClick = { activeDialog = ActiveToolDialog.SYSTEM_ENGINE },
                            )
                            PartsGroupDivider()
                            PartsPreference(
                                title = "Speaker Cleaner",
                                summary = "30s acoustic ejection · Water or Dust mode",
                                icon = Icons.Rounded.GraphicEq,
                                onClick = { activeDialog = ActiveToolDialog.SPEAKER_CLEANER },
                            )
                            PartsGroupDivider()
                            PartsPreference(
                                title = "Speed Test",
                                summary = "Separate Wi-Fi and Mobile Data latency & throughput test",
                                icon = Icons.Rounded.NetworkCheck,
                                onClick = { activeDialog = ActiveToolDialog.SPEED_TEST },
                            )
                            PartsGroupDivider()
                            PartsPreference(
                                title = "Private DNS Quick Toggle",
                                summary = "Active: $currentDns",
                                icon = Icons.Rounded.Dns,
                                onClick = { activeDialog = ActiveToolDialog.PRIVATE_DNS },
                            )
                        }
                    }
                    item("smart_features") {
                        PartsPreferenceGroup(title = "Smart & Automation") {
                            PartsPreference(
                                title = "Ask Tetris",
                                summary = "On-device diagnostics & configuration assistant",
                                icon = Icons.Rounded.AutoAwesome,
                                onClick = { activeDialog = ActiveToolDialog.ASK_TETRIS },
                            )
                            PartsGroupDivider()
                            PartsPreference(
                                title = "Per-App & Scheduled Profiles",
                                summary = "${state.perAppProfiles.size} app rules · ${state.scheduledProfiles.count { it.enabled }} active schedules",
                                icon = Icons.Rounded.Schedule,
                                onClick = { activeDialog = ActiveToolDialog.PROFILES },
                            )
                            PartsGroupDivider()
                            PartsPreference(
                                title = "Button Actions",
                                summary = "Vol Up: ${state.volumeUpDoubleAction.label} · Vol Down: ${state.volumeDownDoubleAction.label}",
                                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                                onClick = { activeDialog = ActiveToolDialog.BUTTON_ACTIONS },
                            )
                        }
                    }
                }
            }
        }
        }
    }

    when (activeDialog) {
        ActiveToolDialog.SPEAKER_CLEANER -> SpeakerCleanerDialog(onDismiss = { activeDialog = null })
        ActiveToolDialog.SPEED_TEST -> SpeedTestDialog(onDismiss = { activeDialog = null })
        ActiveToolDialog.SYSTEM_ENGINE -> SystemEngineDialog(onDismiss = { activeDialog = null })
        ActiveToolDialog.REFRESH_RATE -> RefreshRateDialog(onDismiss = { activeDialog = null })
        ActiveToolDialog.PRIVATE_DNS -> PrivateDnsDialog(onDismiss = { activeDialog = null })
        ActiveToolDialog.BUTTON_ACTIONS -> ButtonActionsDialog(onDismiss = { activeDialog = null })
        ActiveToolDialog.PROFILES -> ProfilesDialog(onDismiss = { activeDialog = null })
        ActiveToolDialog.ASK_TETRIS -> AskTetrisDialog(
            onDismiss = { activeDialog = null },
            onAction = { action ->
                when (action) {
                    AskTetrisAction.NONE -> Unit
                    AskTetrisAction.OPEN_BATTERY -> onNavigate("battery")
                    AskTetrisAction.OPEN_DISPLAY -> onNavigate("display")
                    AskTetrisAction.OPEN_NETWORK -> onNavigate("network")
                    AskTetrisAction.OPEN_SPEAKER_CLEANER -> activeDialog = ActiveToolDialog.SPEAKER_CLEANER
                    AskTetrisAction.OPEN_SPEED_TEST -> activeDialog = ActiveToolDialog.SPEED_TEST
                    AskTetrisAction.OPEN_SYSTEM_ENGINE -> activeDialog = ActiveToolDialog.SYSTEM_ENGINE
                    AskTetrisAction.OPEN_PROFILES -> activeDialog = ActiveToolDialog.PROFILES
                    AskTetrisAction.OPEN_SETTINGS -> selectedTab = TAB_SETTINGS
                    AskTetrisAction.OPEN_PRIVATE_DNS -> activeDialog = ActiveToolDialog.PRIVATE_DNS
                }
            },
        )
        null -> Unit
    }
}
