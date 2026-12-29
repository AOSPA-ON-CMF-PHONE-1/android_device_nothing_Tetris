/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package org.lineageos.settings.tetris.tools

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.media.AudioManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.lineageos.settings.tetris.battery.ToneSynthesizer
import org.lineageos.settings.tetris.memory.MemoryRepository
import org.lineageos.settings.tetris.prefs.PartsPreferences
import org.lineageos.settings.tetris.prefs.PerAppProfile
import org.lineageos.settings.tetris.prefs.ProfilePreset
import org.lineageos.settings.tetris.prefs.RefreshRateMode
import org.lineageos.settings.tetris.prefs.VolumeDoubleAction
import org.lineageos.settings.tetris.smart.AskTetrisAction
import org.lineageos.settings.tetris.smart.AskTetrisEngine
import org.lineageos.settings.tetris.smart.AskTetrisReply
import org.lineageos.settings.tetris.smart.AskTetrisTelemetry
import org.lineageos.settings.tetris.smart.ButtonActionService
import org.lineageos.settings.tetris.smart.ProfilesManager
import kotlin.math.roundToInt

enum class ActiveToolDialog {
    SPEAKER_CLEANER,
    SPEED_TEST,
    SYSTEM_ENGINE,
    REFRESH_RATE,
    PRIVATE_DNS,
    BUTTON_ACTIONS,
    PROFILES,
    ASK_TETRIS,
}

@Composable
fun SpeakerCleanerDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(ToneSynthesizer.CleanerMode.WATER) }
    var running by remember { mutableStateOf(false) }
    var remainingSec by remember { mutableIntStateOf(30) }
    var progress by remember { mutableFloatStateOf(0f) }
    var cleanerJob by remember { mutableStateOf<Job?>(null) }

    DisposableEffect(Unit) {
        onDispose { cleanerJob?.cancel() }
    }

    fun startCleaning() {
        if (running) return
        val am = context.getSystemService(AudioManager::class.java)
        val prevVol = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: -1
        val maxVol = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: -1
        if (am != null && maxVol > 0) {
            runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, (maxVol * 0.85f).roundToInt(), 0) }
        }
        running = true
        remainingSec = 30
        progress = 0f
        cleanerJob = scope.launch {
            try {
                ToneSynthesizer.runSpeakerCleaner(mode = mode, durationSeconds = 30) { rem, p ->
                    remainingSec = rem
                    progress = p
                }
            } finally {
                running = false
                if (am != null && prevVol >= 0) {
                    runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, prevVol, 0) }
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = {
            cleanerJob?.cancel()
            onDismiss()
        },
        icon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
        title = { Text("Speaker Cleaner (30s)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                ) {
                    val modes = ToneSynthesizer.CleanerMode.entries
                    modes.forEachIndexed { idx, m ->
                        ToggleButton(
                            checked = mode == m,
                            onCheckedChange = { if (!running) mode = m },
                            shapes = if (idx == 0) ButtonGroupDefaults.connectedLeadingButtonShapes()
                            else ButtonGroupDefaults.connectedTrailingButtonShapes(),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(m.label)
                        }
                    }
                }
                Text(
                    text = mode.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (running) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "Playing acoustic pulse · ${remainingSec}s remaining",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                cleanerJob?.cancel()
                onDismiss()
            }) { Text(if (running) "Stop" else "Close") }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (running) cleanerJob?.cancel() else startCleaning()
                },
                shape = RoundedCornerShape(50),
            ) {
                Text(if (running) "Cancel" else "Start 30s Clean")
            }
        },
    )
}

@Composable
fun SpeedTestDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var runningTransport by remember { mutableStateOf<SpeedTestTransport?>(null) }
    var statusText by remember { mutableStateOf("Run Wi-Fi or Mobile Data independently") }
    var wifiResult by remember { mutableStateOf<SpeedTestResult?>(null) }
    var mobileResult by remember { mutableStateOf<SpeedTestResult?>(null) }

    fun launchTest(transport: SpeedTestTransport) {
        if (runningTransport != null) return
        runningTransport = transport
        scope.launch {
            val res = SpeedTestEngine.runTest(context, transport) { statusText = it }
            if (transport == SpeedTestTransport.WIFI) wifiResult = res else mobileResult = res
            statusText = if (res.success) "${transport.label} test complete" else (res.error ?: "Failed")
            runningTransport = null
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.NetworkCheck, contentDescription = null) },
        title = { Text("Wi-Fi & Mobile Speed Test") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (runningTransport != null) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { launchTest(SpeedTestTransport.WIFI) },
                        enabled = runningTransport == null,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f),
                    ) { Text("Test Wi-Fi") }
                    FilledTonalButton(
                        onClick = { launchTest(SpeedTestTransport.MOBILE) },
                        enabled = runningTransport == null,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f),
                    ) { Text("Test Mobile") }
                }

                listOfNotNull(wifiResult, mobileResult).forEach { r ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = r.transport.label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            if (r.success) {
                                Text(
                                    text = String.format(
                                        "Ping %d ms · Down %.1f Mbps · Up %.1f Mbps",
                                        r.latencyMs,
                                        r.downloadMbps,
                                        r.uploadMbps,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                Text(
                                    text = r.error ?: "Unavailable",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
fun SystemEngineDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val state by PartsPreferences.observe(context).collectAsState()
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<OptimizeReport?>(null) }
    val currentTemp = remember { SystemEngine.readBatteryTempC(context) }

    fun execute(level: OptimizeLevel) {
        if (running) return
        running = true
        scope.launch {
            report = SystemEngine.runOptimize(context, level)
            running = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.CleaningServices, contentDescription = null) },
        title = { Text("System Engine & Heat Guard") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Live Battery Temp: ${String.format("%.1f°C", currentTemp)} · Heat Guard: ${state.heatGuardCelsius}°C",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (currentTemp >= state.heatGuardCelsius) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary,
                )
                Slider(
                    value = state.heatGuardCelsius.toFloat(),
                    onValueChange = { v ->
                        PartsPreferences.update(context) { it.copy(heatGuardCelsius = v.roundToInt()) }
                    },
                    valueRange = 36f..50f,
                )
                Text(
                    text = "Pauses optimization automatically whenever temperature reaches the Heat Guard limit.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = { execute(OptimizeLevel.QUICK) },
                        enabled = !running,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f),
                    ) { Text("Quick") }
                    Button(
                        onClick = { execute(OptimizeLevel.DEEP) },
                        enabled = !running,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f),
                    ) { Text("Deep") }
                }
                if (running) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                report?.let { r ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (r.blockedByHeatGuard) MaterialTheme.colorScheme.errorContainer
                        else MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = r.summary,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
fun RefreshRateDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var current by remember { mutableStateOf(RefreshRateManager.readCurrent(context)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
        title = { Text("Refresh Rate") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Select Auto (60–120 Hz) or lock a fixed panel refresh rate.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RefreshRateMode.entries.forEach { mode ->
                        FilterChip(
                            selected = current == mode,
                            onClick = {
                                if (RefreshRateManager.apply(context, mode)) {
                                    current = mode
                                    Toast.makeText(context, "Refresh rate: ${mode.label}", Toast.LENGTH_SHORT).show()
                                }
                            },
                            label = { Text(mode.label, fontWeight = FontWeight.SemiBold) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

@Composable
fun PrivateDnsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var dnsState by remember { mutableStateOf(PrivateDnsController.read(context)) }
    var hostInput by remember { mutableStateOf(dnsState.hostname.ifBlank { "dns.quad9.net" }) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Dns, contentDescription = null) },
        title = { Text("Private DNS Quick Toggle") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                ) {
                    val modes = PrivateDnsMode.entries
                    modes.forEachIndexed { idx, mode ->
                        ToggleButton(
                            checked = dnsState.mode == mode,
                            onCheckedChange = {
                                val ok = PrivateDnsController.apply(
                                    context,
                                    mode,
                                    if (mode == PrivateDnsMode.HOSTNAME) hostInput else null,
                                )
                                if (ok) {
                                    dnsState = PrivateDnsController.read(context)
                                }
                            },
                            shapes = when (idx) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                modes.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (mode == PrivateDnsMode.HOSTNAME) "Custom" else mode.label)
                        }
                    }
                }
                OutlinedTextField(
                    value = hostInput,
                    onValueChange = { hostInput = it },
                    label = { Text("DoT Hostname") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PrivateDnsController.PRESET_PROVIDERS.forEach { (name, host) ->
                        AssistChip(
                            onClick = {
                                hostInput = host
                                if (PrivateDnsController.apply(context, PrivateDnsMode.HOSTNAME, host)) {
                                    dnsState = PrivateDnsController.read(context)
                                    Toast.makeText(context, "Private DNS: $name", Toast.LENGTH_SHORT).show()
                                }
                            },
                            label = { Text(name) },
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (PrivateDnsController.apply(context, PrivateDnsMode.HOSTNAME, hostInput)) {
                        dnsState = PrivateDnsController.read(context)
                        Toast.makeText(context, "Private DNS saved", Toast.LENGTH_SHORT).show()
                        onDismiss()
                    } else {
                        Toast.makeText(context, "Enter a valid hostname", Toast.LENGTH_SHORT).show()
                    }
                },
                shape = RoundedCornerShape(50),
            ) { Text("Apply Host") }
        },
    )
}

@Composable
fun ButtonActionsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val state by PartsPreferences.observe(context).collectAsState()
    val serviceEnabled = remember { ButtonActionService.isEnabled(context) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.VolumeUp, contentDescription = null) },
        title = { Text("Volume Double-Press Actions") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!serviceEnabled) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Enable Tetris Parts Accessibility Service")
                    }
                }
                Text("Volume Up Double-Press", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    VolumeDoubleAction.entries.forEach { act ->
                        FilterChip(
                            selected = state.volumeUpDoubleAction == act,
                            onClick = {
                                PartsPreferences.update(context) { it.copy(volumeUpDoubleAction = act) }
                            },
                            label = { Text(act.label) },
                        )
                    }
                }
                Text("Volume Down Double-Press", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    VolumeDoubleAction.entries.forEach { act ->
                        FilterChip(
                            selected = state.volumeDownDoubleAction == act,
                            onClick = {
                                PartsPreferences.update(context) { it.copy(volumeDownDoubleAction = act) }
                            },
                            label = { Text(act.label) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

@Composable
fun ProfilesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val state by PartsPreferences.observe(context).collectAsState()
    var showAppPicker by remember { mutableStateOf(false) }

    val userApps = remember(showAppPicker) {
        if (!showAppPicker) emptyList()
        else {
            val pm = context.packageManager
            pm.getInstalledApplications(0)
                .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
                .map { it.packageName to (pm.getApplicationLabel(it)?.toString() ?: it.packageName) }
                .sortedBy { it.second.lowercase() }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Schedule, contentDescription = null) },
        title = { Text("Per-App & Scheduled Profiles") },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item("schedules_hdr") {
                    Text(
                        "Scheduled Profiles",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                items(state.scheduledProfiles, key = { it.id }) { sched ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(sched.name, fontWeight = FontWeight.SemiBold)
                                Text(
                                    String.format(
                                        "%02d:%02d – %02d:%02d · %s · Limit %d%%",
                                        sched.startHour,
                                        sched.startMinute,
                                        sched.endHour,
                                        sched.endMinute,
                                        sched.refreshRate.label,
                                        sched.chargeLimitPercent,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = sched.enabled,
                                onCheckedChange = { en ->
                                    PartsPreferences.update(context) { cur ->
                                        cur.copy(
                                            scheduledProfiles = cur.scheduledProfiles.map {
                                                if (it.id == sched.id) it.copy(enabled = en) else it
                                            },
                                        )
                                    }
                                    ProfilesManager.schedulePeriodicEvaluation(context)
                                },
                            )
                        }
                    }
                }

                item("per_app_hdr") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Per-App Profiles (${state.perAppProfiles.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        TextButton(onClick = { showAppPicker = !showAppPicker }) {
                            Text(if (showAppPicker) "Hide Apps" else "+ Add App")
                        }
                    }
                }

                if (showAppPicker) {
                    items(userApps.take(25), key = { "pick_${it.first}" }) { (pkg, label) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                label,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                PartsPreferences.update(context) { cur ->
                                    val filtered = cur.perAppProfiles.filterNot { it.packageName == pkg }
                                    cur.copy(perAppProfiles = filtered + PerAppProfile(pkg, label, ProfilePreset.GAMING))
                                }
                                showAppPicker = false
                            }) { Text("120 Hz") }
                        }
                    }
                }

                items(state.perAppProfiles, key = { "prof_${it.packageName}" }) { prof ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(prof.appLabel, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(prof.preset.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                            TextButton(onClick = {
                                val nextIdx = (ProfilePreset.entries.indexOf(prof.preset) + 1) % ProfilePreset.entries.size
                                val nextPreset = ProfilePreset.entries[nextIdx]
                                PartsPreferences.update(context) { cur ->
                                    cur.copy(
                                        perAppProfiles = cur.perAppProfiles.map {
                                            if (it.packageName == prof.packageName) it.copy(preset = nextPreset) else it
                                        },
                                    )
                                }
                            }) { Text("Cycle") }
                            TextButton(onClick = {
                                PartsPreferences.update(context) { cur ->
                                    cur.copy(perAppProfiles = cur.perAppProfiles.filterNot { it.packageName == prof.packageName })
                                }
                            }) { Text("Remove") }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

@Composable
fun AskTetrisDialog(
    onDismiss: () -> Unit,
    onAction: (AskTetrisAction) -> Unit,
) {
    val context = LocalContext.current
    val state by PartsPreferences.observe(context).collectAsState()
    var query by remember { mutableStateOf("") }

    val telemetry = remember {
        val tempC = SystemEngine.readBatteryTempC(context)
        val bm = context.getSystemService(android.os.BatteryManager::class.java)
        val pct = bm?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 0
        val freeMb = runCatching { (MemoryRepository(context).snapshot().availableBytes ?: 0L) / (1024L * 1024L) }.getOrDefault(0L)
        val hz = RefreshRateManager.readCurrent(context).label
        val dns = PrivateDnsController.read(context)
        val dnsLabel = if (dns.mode == PrivateDnsMode.HOSTNAME) dns.hostname else dns.mode.label
        AskTetrisTelemetry(pct, tempC, freeMb, hz, dnsLabel)
    }

    var reply by remember {
        mutableStateOf<AskTetrisReply>(AskTetrisEngine.answer("", telemetry, state))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null) },
        title = { Text("Ask Tetris (Offline Helper)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Ask about heat, battery, 120Hz, DNS...") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = { reply = AskTetrisEngine.answer(query, telemetry, state) }) {
                            Icon(Icons.Rounded.Send, contentDescription = "Ask")
                        }
                    },
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AskTetrisEngine.SUGGESTED_PROMPTS.forEach { prompt ->
                        AssistChip(
                            onClick = {
                                query = prompt
                                reply = AskTetrisEngine.answer(prompt, telemetry, state)
                            },
                            label = { Text(prompt) },
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = reply.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            text = reply.body,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        if (reply.actionLabel != null && reply.action != AskTetrisAction.NONE) {
                            Spacer(Modifier.height(4.dp))
                            Button(
                                onClick = {
                                    onDismiss()
                                    onAction(reply.action)
                                },
                                shape = RoundedCornerShape(50),
                            ) {
                                Text(reply.actionLabel!!)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
