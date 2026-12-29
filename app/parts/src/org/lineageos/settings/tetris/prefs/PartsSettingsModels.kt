/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.tetris.prefs

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

enum class GlassStyle(val label: String) {
    OFF("Off"),
    FROSTED("Frosted"),
    LIQUID("Liquid"),
}

enum class AppIconColor(val label: String, val accentHex: Long) {
    ORANGE("Nothing Orange", 0xFFFF6D00),
    BLUE("Electric Blue", 0xFF2979FF),
    EMERALD("Emerald", 0xFF00C853),
    PURPLE("Amethyst", 0xFFAA00FF),
    CRIMSON("Crimson", 0xFFD50000),
    MONOCHROME("Monochrome", 0xFF78909C),
}

enum class NoVolumeStyle(val label: String) {
    WHEEL("Wheel"),
    SLIM("Slim"),
}

enum class OverlayTheme(val label: String) {
    AUTO("Auto"),
    LIGHT("Light"),
    DARK("Dark"),
}

enum class ChargeTone(val id: String, val label: String) {
    CRYSTAL_CHIME("crystal_chime", "Crystal Chime"),
    PULSE_ARPEGGIO("pulse_arpeggio", "Pulse Arpeggio"),
    HARMONIC_BELL("harmonic_bell", "Harmonic Bell"),
    ZEN_GONG("zen_gong", "Zen Gong"),
    CYBER_PING("cyber_ping", "Cyber Ping"),
}

enum class RefreshRateMode(val label: String, val minHz: Float, val peakHz: Float) {
    AUTO("Auto", 60f, 120f),
    HZ_60("60 Hz", 60f, 60f),
    HZ_90("90 Hz", 90f, 90f),
    HZ_120("120 Hz", 120f, 120f),
}

enum class VolumeDoubleAction(val label: String) {
    NONE("None"),
    TOGGLE_TORCH("Toggle Flashlight"),
    MEDIA_PLAY_PAUSE("Play / Pause Media"),
    MEDIA_NEXT("Next Track"),
    OPEN_NOVOLUME("Open NoVolume Panel"),
    QUICK_OPTIMIZE("Quick Optimize RAM"),
}

enum class ProfilePreset(val label: String, val refreshRate: RefreshRateMode) {
    BALANCED("Balanced", RefreshRateMode.AUTO),
    GAMING("Gaming 120 Hz", RefreshRateMode.HZ_120),
    BATTERY_SAVER("Battery 60 Hz", RefreshRateMode.HZ_60),
    SMOOTH_90("Smooth 90 Hz", RefreshRateMode.HZ_90),
}

data class PerAppProfile(
    val packageName: String,
    val appLabel: String,
    val preset: ProfilePreset,
)

data class ScheduledProfile(
    val id: String,
    val name: String,
    val startHour: Int,
    val startMinute: Int,
    val endHour: Int,
    val endMinute: Int,
    val refreshRate: RefreshRateMode,
    val enableChargeLimit: Boolean,
    val chargeLimitPercent: Int,
    val enabled: Boolean,
)

data class BatteryHealthSample(
    val timestampMillis: Long,
    val levelPercent: Int,
    val tempTenthsC: Int,
    val voltageMv: Int,
    val estimatedMah: Int,
    val healthStatus: Int,
)

data class PartsSettingsState(
    val glassStyle: GlassStyle = GlassStyle.FROSTED,
    val showInAppDrawer: Boolean = false,
    val appIconColor: AppIconColor = AppIconColor.ORANGE,
    val passwordEnabled: Boolean = false,
    val passwordHash: String = "",
    val experimentalEnabled: Boolean = false,
    val noVolumeEnabled: Boolean = false,
    val noVolumeStyle: NoVolumeStyle = NoVolumeStyle.WHEEL,
    val noVolumePositionPercent: Int = 45,
    val noVolumePositionLocked: Boolean = false,
    val noVolumeTheme: OverlayTheme = OverlayTheme.AUTO,
    val noVolumeTransparencyPercent: Int = 25,
    val noVolumeBlurEnabled: Boolean = true,
    val dynamicIslandEnabled: Boolean = false,
    val batteryStatsNotification: Boolean = false,
    val chargeAlarmEnabled: Boolean = false,
    val chargeAlarmPercent: Int = 90,
    val chargeAlarmTone: ChargeTone = ChargeTone.CRYSTAL_CHIME,
    val chargeLimitEnabled: Boolean = false,
    val chargeLimitPercent: Int = 80,
    val heatGuardCelsius: Int = 42,
    val refreshRateMode: RefreshRateMode = RefreshRateMode.AUTO,
    val volumeUpDoubleAction: VolumeDoubleAction = VolumeDoubleAction.NONE,
    val volumeDownDoubleAction: VolumeDoubleAction = VolumeDoubleAction.NONE,
    val perAppProfiles: List<PerAppProfile> = emptyList(),
    val scheduledProfiles: List<ScheduledProfile> = defaultSchedules(),
) {
    companion object {
        fun defaultSchedules(): List<ScheduledProfile> = listOf(
            ScheduledProfile(
                id = "night_saver",
                name = "Night Saver",
                startHour = 23,
                startMinute = 0,
                endHour = 7,
                endMinute = 0,
                refreshRate = RefreshRateMode.HZ_60,
                enableChargeLimit = true,
                chargeLimitPercent = 80,
                enabled = false,
            ),
        )
    }
}

object PasswordHasher {
    fun hashNew(password: String): String {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val saltHex = salt.toHex()
        val digest = sha256("$saltHex:$password")
        return "$saltHex:$digest"
    }

    fun verify(password: String, stored: String): Boolean {
        val parts = stored.split(':')
        if (parts.size != 2) return false
        val expected = sha256("${parts[0]}:$password")
        return MessageDigest.isEqual(expected.toByteArray(), parts[1].toByteArray())
    }

    private fun sha256(input: String): String =
        MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8)).toHex()

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}

/** Pure JSON backup codec (host-testable without Android Context). */
object PartsBackupCodec {
    private const val SCHEMA_VERSION = 1

    fun encode(state: PartsSettingsState): String {
        val root = JSONObject().apply {
            put("schema_version", SCHEMA_VERSION)
            put("glass_style", state.glassStyle.name)
            put("show_in_app_drawer", state.showInAppDrawer)
            put("app_icon_color", state.appIconColor.name)
            put("experimental_enabled", state.experimentalEnabled)
            put("novolume_enabled", state.noVolumeEnabled)
            put("novolume_style", state.noVolumeStyle.name)
            put("novolume_position_pct", state.noVolumePositionPercent)
            put("novolume_position_locked", state.noVolumePositionLocked)
            put("novolume_theme", state.noVolumeTheme.name)
            put("novolume_transparency_pct", state.noVolumeTransparencyPercent)
            put("novolume_blur", state.noVolumeBlurEnabled)
            put("dynamic_island_enabled", state.dynamicIslandEnabled)
            put("battery_stats_notif", state.batteryStatsNotification)
            put("charge_alarm_enabled", state.chargeAlarmEnabled)
            put("charge_alarm_pct", state.chargeAlarmPercent)
            put("charge_alarm_tone", state.chargeAlarmTone.name)
            put("charge_limit_enabled", state.chargeLimitEnabled)
            put("charge_limit_pct", state.chargeLimitPercent)
            put("heat_guard_c", state.heatGuardCelsius)
            put("refresh_rate_mode", state.refreshRateMode.name)
            put("vol_up_double", state.volumeUpDoubleAction.name)
            put("vol_down_double", state.volumeDownDoubleAction.name)

            put("per_app_profiles", JSONArray().apply {
                state.perAppProfiles.forEach { p ->
                    put(JSONObject().apply {
                        put("pkg", p.packageName)
                        put("label", p.appLabel)
                        put("preset", p.preset.name)
                    })
                }
            })

            put("scheduled_profiles", JSONArray().apply {
                state.scheduledProfiles.forEach { s ->
                    put(JSONObject().apply {
                        put("id", s.id)
                        put("name", s.name)
                        put("sh", s.startHour)
                        put("sm", s.startMinute)
                        put("eh", s.endHour)
                        put("em", s.endMinute)
                        put("hz", s.refreshRate.name)
                        put("cl_en", s.enableChargeLimit)
                        put("cl_pct", s.chargeLimitPercent)
                        put("en", s.enabled)
                    })
                }
            })
        }
        return root.toString(2)
    }

    fun decode(json: String, current: PartsSettingsState): Result<PartsSettingsState> = runCatching {
        val root = JSONObject(json)
        val version = root.optInt("schema_version", -1)
        require(version == SCHEMA_VERSION) { "Unsupported backup schema version: $version" }

        fun <E : Enum<E>> enumOr(key: String, default: E, parser: (String) -> E): E =
            runCatching { parser(root.getString(key)) }.getOrDefault(default)

        val perApp = buildList {
            val arr = root.optJSONArray("per_app_profiles") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val pkg = obj.optString("pkg").trim()
                if (pkg.isEmpty()) continue
                add(
                    PerAppProfile(
                        packageName = pkg,
                        appLabel = obj.optString("label").ifBlank { pkg },
                        preset = runCatching { ProfilePreset.valueOf(obj.optString("preset")) }
                            .getOrDefault(ProfilePreset.BALANCED),
                    ),
                )
            }
        }

        val schedules = buildList {
            val arr = root.optJSONArray("scheduled_profiles") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifBlank { "sched_$i" }
                add(
                    ScheduledProfile(
                        id = id,
                        name = obj.optString("name").ifBlank { "Schedule" },
                        startHour = obj.optInt("sh", 23).coerceIn(0, 23),
                        startMinute = obj.optInt("sm", 0).coerceIn(0, 59),
                        endHour = obj.optInt("eh", 7).coerceIn(0, 23),
                        endMinute = obj.optInt("em", 0).coerceIn(0, 59),
                        refreshRate = runCatching { RefreshRateMode.valueOf(obj.optString("hz")) }
                            .getOrDefault(RefreshRateMode.AUTO),
                        enableChargeLimit = obj.optBoolean("cl_en", false),
                        chargeLimitPercent = obj.optInt("cl_pct", 80).coerceIn(50, 95),
                        enabled = obj.optBoolean("en", false),
                    ),
                )
            }
        }

        current.copy(
            glassStyle = enumOr("glass_style", current.glassStyle, GlassStyle::valueOf),
            showInAppDrawer = root.optBoolean("show_in_app_drawer", current.showInAppDrawer),
            appIconColor = enumOr("app_icon_color", current.appIconColor, AppIconColor::valueOf),
            experimentalEnabled = root.optBoolean("experimental_enabled", current.experimentalEnabled),
            noVolumeEnabled = root.optBoolean("novolume_enabled", current.noVolumeEnabled),
            noVolumeStyle = enumOr("novolume_style", current.noVolumeStyle, NoVolumeStyle::valueOf),
            noVolumePositionPercent = root.optInt("novolume_position_pct", current.noVolumePositionPercent).coerceIn(10, 85),
            noVolumePositionLocked = root.optBoolean("novolume_position_locked", current.noVolumePositionLocked),
            noVolumeTheme = enumOr("novolume_theme", current.noVolumeTheme, OverlayTheme::valueOf),
            noVolumeTransparencyPercent = root.optInt("novolume_transparency_pct", current.noVolumeTransparencyPercent).coerceIn(0, 85),
            noVolumeBlurEnabled = root.optBoolean("novolume_blur", current.noVolumeBlurEnabled),
            dynamicIslandEnabled = root.optBoolean("dynamic_island_enabled", current.dynamicIslandEnabled),
            batteryStatsNotification = root.optBoolean("battery_stats_notif", current.batteryStatsNotification),
            chargeAlarmEnabled = root.optBoolean("charge_alarm_enabled", current.chargeAlarmEnabled),
            chargeAlarmPercent = root.optInt("charge_alarm_pct", current.chargeAlarmPercent).coerceIn(50, 100),
            chargeAlarmTone = enumOr("charge_alarm_tone", current.chargeAlarmTone, ChargeTone::valueOf),
            chargeLimitEnabled = root.optBoolean("charge_limit_enabled", current.chargeLimitEnabled),
            chargeLimitPercent = root.optInt("charge_limit_pct", current.chargeLimitPercent).coerceIn(50, 95),
            heatGuardCelsius = root.optInt("heat_guard_c", current.heatGuardCelsius).coerceIn(36, 50),
            refreshRateMode = enumOr("refresh_rate_mode", current.refreshRateMode, RefreshRateMode::valueOf),
            volumeUpDoubleAction = enumOr("vol_up_double", current.volumeUpDoubleAction, VolumeDoubleAction::valueOf),
            volumeDownDoubleAction = enumOr("vol_down_double", current.volumeDownDoubleAction, VolumeDoubleAction::valueOf),
            perAppProfiles = perApp,
            scheduledProfiles = schedules.ifEmpty { PartsSettingsState.defaultSchedules() },
        )
    }
}
