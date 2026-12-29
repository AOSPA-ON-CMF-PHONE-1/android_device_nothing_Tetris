/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.tetris.smart

import org.lineageos.settings.tetris.prefs.PartsSettingsState

enum class AskTetrisAction {
    NONE,
    OPEN_BATTERY,
    OPEN_DISPLAY,
    OPEN_NETWORK,
    OPEN_SPEAKER_CLEANER,
    OPEN_SPEED_TEST,
    OPEN_SYSTEM_ENGINE,
    OPEN_PROFILES,
    OPEN_SETTINGS,
    OPEN_PRIVATE_DNS,
}

data class AskTetrisTelemetry(
    val batteryPercent: Int,
    val temperatureC: Double,
    val freeRamMb: Long,
    val refreshRateLabel: String,
    val privateDnsLabel: String,
)

data class AskTetrisReply(
    val title: String,
    val body: String,
    val actionLabel: String? = null,
    val action: AskTetrisAction = AskTetrisAction.NONE,
)

/**
 * 100% offline, deterministic, local rule-based helper ("Ask Tetris") combining live device
 * telemetry with Tetris Parts capabilities to guide users to the right control in one tap.
 */
object AskTetrisEngine {

    val SUGGESTED_PROMPTS = listOf(
        "My phone feels hot",
        "Extend battery lifespan",
        "Best gaming setup",
        "Water or dust in speaker",
        "Check Wi-Fi / Mobile speed",
        "How do I enable Private DNS?",
        "Backup my settings",
    )

    fun answer(
        query: String,
        telemetry: AskTetrisTelemetry,
        settings: PartsSettingsState,
    ): AskTetrisReply {
        val q = query.trim().lowercase()
        return when {
            q.isEmpty() -> AskTetrisReply(
                title = "Live Device Check",
                body = "Battery ${telemetry.batteryPercent}% at ${String.format("%.1f°C", telemetry.temperatureC)}, " +
                    "~${telemetry.freeRamMb} MB free RAM, display ${telemetry.refreshRateLabel}, " +
                    "Private DNS: ${telemetry.privateDnsLabel}. Ask about heat, battery, gaming, speaker, DNS, or backup.",
            )

            anyOf(q, "hot", "heat", "warm", "overheat", "temp", "thermal", "cool") -> {
                val hotNow = telemetry.temperatureC >= settings.heatGuardCelsius
                val status = if (hotNow) {
                    "Current battery temp is ${String.format("%.1f°C", telemetry.temperatureC)}, which is at or above your ${settings.heatGuardCelsius}°C Heat Guard."
                } else {
                    "Current battery temp is ${String.format("%.1f°C", telemetry.temperatureC)} (within your ${settings.heatGuardCelsius}°C Heat Guard)."
                }
                AskTetrisReply(
                    title = "Thermal Advice",
                    body = "$status Switch to 60 Hz or Auto refresh rate, enable Charge Bypass while gaming plugged in, and let System Engine pause trims when hot.",
                    actionLabel = "Open System Engine",
                    action = AskTetrisAction.OPEN_SYSTEM_ENGINE,
                )
            }

            anyOf(q, "battery", "charge", "limit", "bypass", "drain", "lifespan", "health", "alarm") -> {
                val limitInfo = if (settings.chargeLimitEnabled) {
                    "Auto Charge Limit is already ON at ${settings.chargeLimitPercent}%."
                } else {
                    "Auto Charge Limit is OFF — enabling it at 80% uses the kernel charge_bypass node to cut battery wear."
                }
                AskTetrisReply(
                    title = "Battery Longevity",
                    body = "Battery is at ${telemetry.batteryPercent}% (${String.format("%.1f°C", telemetry.temperatureC)}). " +
                        "$limitInfo You can also enable Charge Alarm with 5 custom tones and track Battery Health History.",
                    actionLabel = "Open Battery",
                    action = AskTetrisAction.OPEN_BATTERY,
                )
            }

            anyOf(q, "game", "gaming", "fps", "120", "90", "60", "hz", "refresh", "smooth", "lag") -> AskTetrisReply(
                title = "Gaming & Refresh Rate",
                body = "Current refresh rate: ${telemetry.refreshRateLabel}. Lock 120 Hz or assign a Per-App Gaming Profile so only your games force 120 Hz while everything else stays on Auto.",
                actionLabel = "Open Per-App Profiles",
                action = AskTetrisAction.OPEN_PROFILES,
            )

            anyOf(q, "speaker", "water", "dust", "muffled", "wet", "clean", "sound") -> AskTetrisReply(
                title = "Speaker Cleaner",
                body = "Run the 30-second Speaker Cleaner in Water Eject (165 Hz pulse) or Dust Shake (320–1200 Hz sweep) mode with the phone speaker facing downward.",
                actionLabel = "Open Speaker Cleaner",
                action = AskTetrisAction.OPEN_SPEAKER_CLEANER,
            )

            anyOf(q, "speed", "wifi", "wi-fi", "mobile", "5g", "lte", "slow", "ping", "latency") -> AskTetrisReply(
                title = "Wi-Fi & Mobile Speed Test",
                body = "Run separate Wi-Fi and Mobile Data speed tests to compare latency, download, and upload throughput independently on each transport.",
                actionLabel = "Open Speed Test",
                action = AskTetrisAction.OPEN_SPEED_TEST,
            )

            anyOf(q, "dns", "adblock", "private", "cloudflare", "quad9", "adguard") -> AskTetrisReply(
                title = "Private DNS Quick Toggle",
                body = "Current Private DNS: ${telemetry.privateDnsLabel}. Switch instantly between Off, Automatic, Cloudflare, Quad9, AdGuard, or any custom DoT host.",
                actionLabel = "Open Private DNS",
                action = AskTetrisAction.OPEN_PRIVATE_DNS,
            )

            anyOf(q, "ram", "memory", "optimize", "boost", "clean", "slow", "free") -> AskTetrisReply(
                title = "System Engine",
                body = "Free RAM is currently ~${telemetry.freeRamMb} MB at ${String.format("%.1f°C", telemetry.temperatureC)}. " +
                    "Use Quick Optimize for light background trim or Deep Optimize for a full pass (protected by Heat Guard).",
                actionLabel = "Open System Engine",
                action = AskTetrisAction.OPEN_SYSTEM_ENGINE,
            )

            anyOf(q, "backup", "export", "import", "json", "restore", "glass", "icon", "password", "lock") -> AskTetrisReply(
                title = "Settings, Glass & Backup",
                body = "Glass style is ${settings.glassStyle.label}, Password Lock is ${if (settings.passwordEnabled) "ON" else "OFF"}. " +
                    "Export or import your full configuration as JSON anytime in Settings.",
                actionLabel = "Open Settings Tab",
                action = AskTetrisAction.OPEN_SETTINGS,
            )

            else -> AskTetrisReply(
                title = "Ask Tetris",
                body = "Live status: ${telemetry.batteryPercent}% battery · ${String.format("%.1f°C", telemetry.temperatureC)} · " +
                    "${telemetry.freeRamMb} MB free RAM · ${telemetry.refreshRateLabel}. Try asking about heat, battery limit, gaming 120 Hz, speaker cleaner, speed test, Private DNS, or backup.",
            )
        }
    }

    private fun anyOf(text: String, vararg keywords: String): Boolean =
        keywords.any { it in text }
}
