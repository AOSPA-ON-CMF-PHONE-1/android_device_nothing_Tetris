/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.tetris.battery

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.lineageos.settings.tetris.prefs.ChargeTone
import org.lineageos.settings.tetris.prefs.PartsPreferences
import org.lineageos.settings.tetris.ui.PartsGroupDivider
import org.lineageos.settings.tetris.ui.PartsPreferenceGroup
import org.lineageos.settings.tetris.ui.PartsSwitchPreference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Phase 2 + Battery Health History cards integrated directly into BatteryScreen:
 *  - Charge Limit (built strictly on existing charge_bypass node)
 *  - Battery Stats & Charge Alarm notifications with 5 custom synthesized tones
 *  - Battery Health History sparkline & recent log
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BatteryEnhancementsSection() {
    val context = LocalContext.current
    val state by PartsPreferences.observe(context).collectAsState()
    val scope = rememberCoroutineScope()
    val history = remember(state.batteryStatsNotification, state.chargeLimitEnabled) {
        PartsPreferences.loadBatteryHealthHistory(context)
    }

    // 1. Charge Limit (built ONLY on existing bypass node)
    PartsPreferenceGroup(title = "Charge Limit (Via Bypass Node)") {
        PartsSwitchPreference(
            title = "Auto Charge Limit",
            summary = "Engages existing charge_bypass at ${state.chargeLimitPercent}% and resumes at ${state.chargeLimitPercent - 3}%",
            icon = Icons.Rounded.BatterySaver,
            checked = state.chargeLimitEnabled,
            onCheckedChange = { enabled ->
                PartsPreferences.update(context) { it.copy(chargeLimitEnabled = enabled) }
                BatteryMonitorService.sync(context)
            },
        )
        PartsGroupDivider()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Target Limit", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${state.chargeLimitPercent}%",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = state.chargeLimitPercent.toFloat(),
                onValueChange = { v ->
                    val stepped = ((v / 5f).roundToInt() * 5).coerceIn(50, 95)
                    PartsPreferences.update(context) { it.copy(chargeLimitPercent = stepped) }
                },
                onValueChangeFinished = { BatteryMonitorService.sync(context) },
                valueRange = 50f..95f,
                steps = 8,
            )
        }
    }

    // 2. Battery Stats & Charge Alarm Notifications + 5 Custom Tones
    PartsPreferenceGroup(title = "Notifications & Charge Alarm") {
        PartsSwitchPreference(
            title = "Live Battery Stats Notification",
            summary = "Ongoing status bar card showing %, temperature, mA, and voltage",
            icon = Icons.Rounded.NotificationsActive,
            checked = state.batteryStatsNotification,
            onCheckedChange = { enabled ->
                PartsPreferences.update(context) { it.copy(batteryStatsNotification = enabled) }
                BatteryMonitorService.sync(context)
            },
        )
        PartsGroupDivider()
        PartsSwitchPreference(
            title = "Charge Alarm Notification",
            summary = "Alert with custom tone when battery reaches ${state.chargeAlarmPercent}%",
            icon = Icons.Rounded.BatteryAlert,
            checked = state.chargeAlarmEnabled,
            onCheckedChange = { enabled ->
                PartsPreferences.update(context) { it.copy(chargeAlarmEnabled = enabled) }
                BatteryMonitorService.sync(context)
            },
        )
        PartsGroupDivider()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Alarm Threshold", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${state.chargeAlarmPercent}%",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = state.chargeAlarmPercent.toFloat(),
                onValueChange = { v ->
                    val stepped = ((v / 5f).roundToInt() * 5).coerceIn(50, 100)
                    PartsPreferences.update(context) { it.copy(chargeAlarmPercent = stepped) }
                },
                onValueChangeFinished = { BatteryMonitorService.sync(context) },
                valueRange = 50f..100f,
                steps = 9,
            )

            Text(
                text = "Custom Charge Alarm Tone (tap chip to select & preview)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ChargeTone.entries.forEach { tone ->
                    val selected = state.chargeAlarmTone == tone
                    FilterChip(
                        selected = selected,
                        onClick = {
                            PartsPreferences.update(context) { it.copy(chargeAlarmTone = tone) }
                            scope.launch { runCatching { ToneSynthesizer.playChargeTone(tone) } }
                        },
                        label = { Text(tone.label) },
                        trailingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Preview",
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }
            }
        }
    }

    // 3. Battery Health History
    PartsPreferenceGroup(title = "Battery Health History") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = if (history.isEmpty()) "No history samples yet" else "${history.size} recorded samples",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (history.isEmpty()) {
                Text(
                    text = "Enable Live Battery Stats or Charge Limit to log periodic temperature, voltage, and capacity snapshots.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val peakTempC = history.maxOf { it.tempTenthsC } / 10.0
                val avgVoltV = history.map { it.voltageMv }.average() / 1000.0
                val estCap = history.map { it.estimatedMah }.filter { it > 0 }.takeLast(10)
                    .takeIf { it.isNotEmpty() }?.average()?.roundToInt()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "Peak: ${String.format("%.1f°C", peakTempC)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Avg: ${String.format("%.2fV", avgVoltV)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (estCap != null) {
                        Text(
                            "Est: ${estCap}mAh",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                // Mini bar sparkline of last 16 samples
                val bars = history.takeLast(16)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    bars.forEach { sample ->
                        val fraction = (sample.levelPercent / 100f).coerceIn(0.08f, 1f)
                        val barColor = if (sample.tempTenthsC >= 420) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height((48 * fraction).dp)
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                .background(barColor.copy(alpha = 0.85f)),
                        )
                    }
                }

                val fmt = remember { SimpleDateFormat("MMM d HH:mm", Locale.US) }
                history.takeLast(4).reversed().forEach { s ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = fmt.format(Date(s.timestampMillis)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${s.levelPercent}% · ${String.format("%.1f°C", s.tempTenthsC / 10.0)} · ${String.format("%.2fV", s.voltageMv / 1000.0)}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}
