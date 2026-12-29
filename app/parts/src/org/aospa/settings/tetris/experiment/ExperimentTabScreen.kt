/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.aospa.settings.tetris.experiment

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.aospa.settings.tetris.prefs.NoVolumeStyle
import org.aospa.settings.tetris.prefs.OverlayTheme
import org.aospa.settings.tetris.prefs.PartsPreferences
import org.aospa.settings.tetris.ui.PartsGroupDivider
import org.aospa.settings.tetris.ui.PartsInfoCard
import org.aospa.settings.tetris.ui.PartsPreferenceGroup
import org.aospa.settings.tetris.ui.PartsSwitchPreference
import kotlin.math.roundToInt

@Composable
fun ExperimentTabScreen(contentPadding: PaddingValues) {
    val context = LocalContext.current
    val state by PartsPreferences.observe(context).collectAsState()
    val hasOverlayPerm = Settings.canDrawOverlays(context)

    fun requestOverlayPermission() {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure {
            Toast.makeText(context, "Grant 'Display over other apps' in Settings", Toast.LENGTH_LONG).show()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
    ) {
        // Mandatory warning banner
        item("exp_warning_banner") {
            PartsInfoCard(
                title = "Experimental Lab Active",
                body = "These overlay features run outside standard Settings windows. " +
                    "NoVolume is pinned to the left edge only, and window blur is best-effort " +
                    "and should be verified directly on the phone.",
                icon = Icons.Rounded.Warning,
                accent = true,
            )
        }

        if (!hasOverlayPerm) {
            item("overlay_perm_card") {
                PartsPreferenceGroup(title = "Permission Required") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Overlay permission is needed for NoVolume and Dynamic Island.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = ::requestOverlayPermission,
                            shape = RoundedCornerShape(50),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null)
                            Text("  Grant Overlay Permission")
                        }
                    }
                }
            }
        }

        // NoVolume Panel (Left Side Only)
        item("novolume_section") {
            PartsPreferenceGroup(title = "NoVolume Panel (Left Side Only)") {
                PartsSwitchPreference(
                    title = "Enable NoVolume Overlay",
                    summary = "Floating left-edge trigger opening Media, Call, Ring, Notification, and Alarm sliders",
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    checked = state.noVolumeEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled && !Settings.canDrawOverlays(context)) {
                            requestOverlayPermission()
                            return@PartsSwitchPreference
                        }
                        PartsPreferences.update(context) { it.copy(noVolumeEnabled = enabled) }
                        NoVolumeOverlayService.sync(context)
                    },
                )
                PartsGroupDivider()

                // Wheel or Slim style
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Handle Style",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                    ) {
                        val styles = NoVolumeStyle.entries
                        styles.forEachIndexed { idx, style ->
                            ToggleButton(
                                checked = state.noVolumeStyle == style,
                                onCheckedChange = {
                                    PartsPreferences.update(context) { it.copy(noVolumeStyle = style) }
                                    NoVolumeOverlayService.sync(context)
                                },
                                shapes = if (idx == 0) ButtonGroupDefaults.connectedLeadingButtonShapes()
                                else ButtonGroupDefaults.connectedTrailingButtonShapes(),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(style.label, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    // Theme: Auto / Light / Dark
                    Text(
                        text = "Panel Theme",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                    ) {
                        val themes = OverlayTheme.entries
                        themes.forEachIndexed { idx, theme ->
                            ToggleButton(
                                checked = state.noVolumeTheme == theme,
                                onCheckedChange = {
                                    PartsPreferences.update(context) { it.copy(noVolumeTheme = theme) }
                                    NoVolumeOverlayService.sync(context)
                                },
                                shapes = when (idx) {
                                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                    themes.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(theme.label, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    // Position slider
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Left-Edge Vertical Position", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${state.noVolumePositionPercent}%",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Slider(
                        value = state.noVolumePositionPercent.toFloat(),
                        onValueChange = { v ->
                            PartsPreferences.update(context) { it.copy(noVolumePositionPercent = v.roundToInt()) }
                        },
                        onValueChangeFinished = { NoVolumeOverlayService.sync(context) },
                        valueRange = 10f..85f,
                        enabled = !state.noVolumePositionLocked,
                    )

                    // Transparency slider
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Transparency", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${state.noVolumeTransparencyPercent}%",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Slider(
                        value = state.noVolumeTransparencyPercent.toFloat(),
                        onValueChange = { v ->
                            PartsPreferences.update(context) { it.copy(noVolumeTransparencyPercent = v.roundToInt()) }
                        },
                        onValueChangeFinished = { NoVolumeOverlayService.sync(context) },
                        valueRange = 0f..85f,
                    )
                }

                PartsGroupDivider()
                PartsSwitchPreference(
                    title = "Lock Position",
                    summary = if (state.noVolumePositionLocked) {
                        "Position locked · vertical drag on handle scrubs media volume"
                    } else {
                        "Drag handle up/down along left edge to reposition"
                    },
                    icon = Icons.Rounded.Lock,
                    checked = state.noVolumePositionLocked,
                    onCheckedChange = { locked ->
                        PartsPreferences.update(context) { it.copy(noVolumePositionLocked = locked) }
                        NoVolumeOverlayService.sync(context)
                    },
                )
                PartsGroupDivider()
                PartsSwitchPreference(
                    title = "Background Blur (Best Effort)",
                    summary = "Uses Android window blur behind; visual effect depends on compositor support",
                    icon = Icons.Rounded.BlurOn,
                    checked = state.noVolumeBlurEnabled,
                    onCheckedChange = { blur ->
                        PartsPreferences.update(context) { it.copy(noVolumeBlurEnabled = blur) }
                        NoVolumeOverlayService.sync(context)
                    },
                )

                if (state.noVolumeEnabled && hasOverlayPerm) {
                    PartsGroupDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        FilledTonalButton(
                            onClick = {
                                NoVolumeOverlayService.sync(context, NoVolumeOverlayService.ACTION_EXPAND)
                            },
                            shape = RoundedCornerShape(50),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Text("  Expand 5-Stream Panel")
                        }
                    }
                }
            }
        }

        // Dynamic Island Charging Activity
        item("dynamic_island_section") {
            PartsPreferenceGroup(title = "Dynamic Island") {
                PartsSwitchPreference(
                    title = "Charging Activity Pill",
                    summary = "Shows a top-center charging pill when plugged in; tap pill to expand live wattage, voltage & temp",
                    icon = Icons.Rounded.BatteryChargingFull,
                    checked = state.dynamicIslandEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled && !Settings.canDrawOverlays(context)) {
                            requestOverlayPermission()
                            return@PartsSwitchPreference
                        }
                        PartsPreferences.update(context) { it.copy(dynamicIslandEnabled = enabled) }
                        DynamicIslandService.sync(context)
                    },
                )
                if (state.dynamicIslandEnabled && hasOverlayPerm) {
                    PartsGroupDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalButton(
                            onClick = {
                                DynamicIslandService.sync(context, DynamicIslandService.ACTION_PREVIEW)
                            },
                            shape = RoundedCornerShape(50),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Text("  Preview Charging Pill")
                        }
                    }
                }
            }
        }
    }
}
