/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.aospa.settings.tetris.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.aospa.settings.tetris.experiment.DynamicIslandService
import org.aospa.settings.tetris.experiment.NoVolumeOverlayService
import org.aospa.settings.tetris.prefs.AppIconColor
import org.aospa.settings.tetris.prefs.GlassStyle
import org.aospa.settings.tetris.prefs.PartsPreferences
import org.aospa.settings.tetris.prefs.PasswordHasher
import org.aospa.settings.tetris.ui.GlassCard
import org.aospa.settings.tetris.ui.PartsGroupDivider
import org.aospa.settings.tetris.ui.PartsPageGutter
import org.aospa.settings.tetris.ui.PartsPreference
import org.aospa.settings.tetris.ui.PartsPreferenceGroup
import org.aospa.settings.tetris.ui.PartsSwitchPreference

/** Permanent fixed maintainer attribution for Tetris Parts About card. */
const val FIXED_MAINTAINER_NAME = "Anshuman X"

private val TETRIS_PARTS_CHANGELOG = listOf(
    "v3.0 — Expressive Glass UI & Device Suite" to listOf(
        "Redesigned interface using Material 3 Expressive components with Off, Frosted, and Liquid glass modes",
        "Introduced floating glass navigation pill across Home, Settings, and opt-in Experiment Lab",
        "Added optional launch password protection, 6 precision launcher icon themes, and JSON settings backup/restore",
        "Added Experimental Lab featuring the left-edge NoVolume mixer and flicker-free Dynamic Island charging capsule",
        "Expanded Battery tools with hardware Charge Limit, live Charging Stats, custom Charge Alarm tones, and Health History",
        "Added Speaker Cleaner (Water/Dust), Wi-Fi & Mobile Speed Test, System Engine with Heat Guard, Refresh Rate control (Auto/60/90/120 Hz), Private DNS toggle, Volume Double-Press actions, Per-App & Scheduled Profiles, and Ask Tetris",
    ),
    "v2.6 — Hardware Control Foundation" to listOf(
        "CPU frequency locking, GPU scaling, Display legacy brightness curve, Memory manager, TCP congestion control, and live Thermal sensors",
        "Charge Bypass, Charge Power Quick Settings tile, Thermal profiles, Hero backdrop picker, and Terms consent flow",
    ),
)

@Composable
fun SettingsTabScreen(
    contentPadding: PaddingValues,
    onOpenTerms: () -> Unit,
) {
    val context = LocalContext.current
    val state by PartsPreferences.observe(context).collectAsState()

    var showPasswordDialog by remember { mutableStateOf(false) }
    var showExperimentalWarning by remember { mutableStateOf(false) }
    var showChangelogDialog by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val payload = PartsPreferences.exportBackupJson(context)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(payload.toByteArray(Charsets.UTF_8))
            }
        }.onSuccess {
            Toast.makeText(context, "Settings exported to JSON", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(context, "Export failed: ${it.message}", Toast.LENGTH_LONG).show()
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: error("Could not read selected file")
            PartsPreferences.importBackupJson(context, text).getOrThrow()
        }.onSuccess { restored ->
            AppIconManager.apply(context, restored.showInAppDrawer, restored.appIconColor)
            Toast.makeText(context, "Settings imported from JSON", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(context, "Import failed: ${it.message}", Toast.LENGTH_LONG).show()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
    ) {
        // Glass Style selector
        item("glass_style") {
            PartsPreferenceGroup(title = "Appearance & Glass") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column {
                            Text(
                                text = "Glass Style",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Applies across cards, top bar, and floating pill",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                    ) {
                        val styles = GlassStyle.entries
                        styles.forEachIndexed { idx, style ->
                            ToggleButton(
                                checked = state.glassStyle == style,
                                onCheckedChange = {
                                    PartsPreferences.update(context) { it.copy(glassStyle = style) }
                                },
                                shapes = when (idx) {
                                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                    styles.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(style.label, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }

        // App Drawer & 6 Colored Icons
        item("app_drawer_icons") {
            PartsPreferenceGroup(title = "App Drawer & Icon") {
                PartsSwitchPreference(
                    title = "Show in App Drawer",
                    summary = if (state.showInAppDrawer) {
                        "Visible in launcher with ${state.appIconColor.label} icon"
                    } else {
                        "Hidden from launcher · always accessible in Settings → System"
                    },
                    icon = Icons.Rounded.Apps,
                    checked = state.showInAppDrawer,
                    onCheckedChange = { enabled ->
                        val updated = PartsPreferences.update(context) { it.copy(showInAppDrawer = enabled) }
                        AppIconManager.apply(context, updated.showInAppDrawer, updated.appIconColor)
                    },
                )
                PartsGroupDivider()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Launcher Icon Color (6 themes)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        AppIconColor.entries.forEach { colorOption ->
                            val selected = state.appIconColor == colorOption
                            val swatch = Color(colorOption.accentHex)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        val updated = PartsPreferences.update(context) {
                                            it.copy(appIconColor = colorOption, showInAppDrawer = true)
                                        }
                                        AppIconManager.apply(context, updated.showInAppDrawer, updated.appIconColor)
                                        Toast.makeText(
                                            context,
                                            "Icon set to ${colorOption.label}",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                    .padding(4.dp),
                            ) {
                                Surface(
                                    modifier = Modifier.size(40.dp),
                                    shape = CircleShape,
                                    color = swatch,
                                    border = if (selected) {
                                        BorderStroke(3.dp, MaterialTheme.colorScheme.onSurface)
                                    } else {
                                        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    },
                                ) {
                                    if (selected) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = colorOption.label,
                                                tint = Color.White,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = colorOption.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Security & Backup
        item("security_backup") {
            PartsPreferenceGroup(title = "Security & Backup") {
                PartsPreference(
                    title = "Password Lock",
                    summary = if (state.passwordEnabled) "Enabled · required on launch" else "Off · tap to set a password",
                    icon = Icons.Rounded.Lock,
                    onClick = { showPasswordDialog = true },
                )
                PartsGroupDivider()
                PartsPreference(
                    title = "Export Settings (JSON)",
                    summary = "Save all Tetris Parts preferences and profiles as a JSON file",
                    icon = Icons.Rounded.Upload,
                    onClick = { exportLauncher.launch("tetris-parts-backup.json") },
                )
                PartsGroupDivider()
                PartsPreference(
                    title = "Import Settings (JSON)",
                    summary = "Restore preferences and profiles from a JSON backup",
                    icon = Icons.Rounded.Download,
                    onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                )
            }
        }

        // Experimental Lab Toggle
        item("experimental_toggle") {
            PartsPreferenceGroup(title = "Experimental") {
                PartsSwitchPreference(
                    title = "Experimental Features",
                    summary = if (state.experimentalEnabled) {
                        "Experiment tab unlocked in navigation pill (NoVolume & Dynamic Island)"
                    } else {
                        "Unlock experimental overlays after acknowledging the warning"
                    },
                    icon = Icons.Rounded.Science,
                    checked = state.experimentalEnabled,
                    onCheckedChange = { wantEnable ->
                        if (wantEnable) {
                            showExperimentalWarning = true
                        } else {
                            PartsPreferences.update(context) {
                                it.copy(
                                    experimentalEnabled = false,
                                    noVolumeEnabled = false,
                                    dynamicIslandEnabled = false,
                                )
                            }
                            NoVolumeOverlayService.stop(context)
                            DynamicIslandService.stop(context)
                        }
                    },
                )
            }
        }

        // Changelog, Terms, and Fixed About
        item("info_about") {
            PartsPreferenceGroup(title = "Info & About") {
                PartsPreference(
                    title = "Changelog",
                    summary = "View what's new in Tetris Parts v3.0",
                    icon = Icons.Rounded.History,
                    onClick = { showChangelogDialog = true },
                )
                PartsGroupDivider()
                PartsPreference(
                    title = "Terms & Consent",
                    summary = "Review hardware control terms and reset options",
                    icon = Icons.Rounded.VerifiedUser,
                    onClick = onOpenTerms,
                )
            }
        }

        item("about_maintainer_card") {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PartsPageGutter, vertical = 6.dp),
                shape = RoundedCornerShape(28.dp),
                elevated = true,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Tetris Parts",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "CMF Phone 1 (Tetris) · Paranoid Android",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = "v3.0",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                    PartsGroupDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Maintainer",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                        ) {
                            Text(
                                text = FIXED_MAINTAINER_NAME,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Edition",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "3.0 · Expressive Glass",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Package",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "org.aospa.settings.tetris",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    if (showPasswordDialog) {
        PasswordSetupDialog(
            currentlyEnabled = state.passwordEnabled,
            storedHash = state.passwordHash,
            onDismiss = { showPasswordDialog = false },
            onSaveNewPassword = { raw ->
                val hashed = PasswordHasher.hashNew(raw)
                PartsPreferences.update(context) {
                    it.copy(passwordEnabled = true, passwordHash = hashed)
                }
                showPasswordDialog = false
                Toast.makeText(context, "Password lock enabled", Toast.LENGTH_SHORT).show()
            },
            onDisablePassword = {
                PartsPreferences.update(context) {
                    it.copy(passwordEnabled = false, passwordHash = "")
                }
                showPasswordDialog = false
                Toast.makeText(context, "Password lock removed", Toast.LENGTH_SHORT).show()
            },
        )
    }

    if (showExperimentalWarning) {
        AlertDialog(
            onDismissRequest = { showExperimentalWarning = false },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text("Enable Experimental Features?") },
            text = {
                Text(
                    "Experimental features include system overlays (NoVolume left-edge panel and " +
                        "Dynamic Island charging pill). Window blur is best-effort and depends on " +
                        "device compositor support. You can disable them anytime from Settings.",
                )
            },
            dismissButton = {
                TextButton(onClick = { showExperimentalWarning = false }) {
                    Text("Cancel")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        PartsPreferences.update(context) { it.copy(experimentalEnabled = true) }
                        showExperimentalWarning = false
                    },
                    shape = RoundedCornerShape(50),
                ) {
                    Text("I Understand, Enable")
                }
            },
        )
    }

    if (showChangelogDialog) {
        AlertDialog(
            onDismissRequest = { showChangelogDialog = false },
            icon = { Icon(Icons.Rounded.History, contentDescription = null) },
            title = { Text("Tetris Parts Changelog") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    TETRIS_PARTS_CHANGELOG.forEach { (version, items) ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = version,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            items.forEach { line ->
                                Text(
                                    text = "• $line",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showChangelogDialog = false }) {
                    Text("Close")
                }
            },
        )
    }
}
