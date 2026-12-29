/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.tetris

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.lineageos.settings.tetris.battery.ChargeLimitDecisionEngine
import org.lineageos.settings.tetris.prefs.AppIconColor
import org.lineageos.settings.tetris.prefs.ChargeTone
import org.lineageos.settings.tetris.prefs.GlassStyle
import org.lineageos.settings.tetris.prefs.NoVolumeStyle
import org.lineageos.settings.tetris.prefs.OverlayTheme
import org.lineageos.settings.tetris.prefs.PartsBackupCodec
import org.lineageos.settings.tetris.prefs.PartsSettingsState
import org.lineageos.settings.tetris.prefs.PasswordHasher
import org.lineageos.settings.tetris.prefs.PerAppProfile
import org.lineageos.settings.tetris.prefs.ProfilePreset
import org.lineageos.settings.tetris.prefs.RefreshRateMode
import org.lineageos.settings.tetris.prefs.ScheduledProfile
import org.lineageos.settings.tetris.prefs.VolumeDoubleAction
import org.lineageos.settings.tetris.smart.AskTetrisAction
import org.lineageos.settings.tetris.smart.AskTetrisEngine
import org.lineageos.settings.tetris.smart.AskTetrisTelemetry
import org.lineageos.settings.tetris.smart.ProfileScheduleEvaluator

class TetrisPartsFeaturesTest {

    @Test
    fun backupCodec_roundTripsFullSettingsAndExcludesPasswordHash() {
        val original = PartsSettingsState(
            glassStyle = GlassStyle.LIQUID,
            showInAppDrawer = true,
            appIconColor = AppIconColor.PURPLE,
            passwordEnabled = true,
            passwordHash = "secret:hash",
            experimentalEnabled = true,
            noVolumeEnabled = true,
            noVolumeStyle = NoVolumeStyle.SLIM,
            noVolumePositionPercent = 62,
            noVolumePositionLocked = true,
            noVolumeTheme = OverlayTheme.DARK,
            noVolumeTransparencyPercent = 40,
            noVolumeBlurEnabled = false,
            dynamicIslandEnabled = true,
            batteryStatsNotification = true,
            chargeAlarmEnabled = true,
            chargeAlarmPercent = 85,
            chargeAlarmTone = ChargeTone.ZEN_GONG,
            chargeLimitEnabled = true,
            chargeLimitPercent = 80,
            heatGuardCelsius = 44,
            refreshRateMode = RefreshRateMode.HZ_90,
            volumeUpDoubleAction = VolumeDoubleAction.TOGGLE_TORCH,
            volumeDownDoubleAction = VolumeDoubleAction.MEDIA_NEXT,
            perAppProfiles = listOf(PerAppProfile("com.example.game", "Game", ProfilePreset.GAMING)),
        )

        val json = PartsBackupCodec.encode(original)
        assertFalse("Password hash must never leak into backup JSON", json.contains("secret:hash"))

        val target = PartsSettingsState(passwordEnabled = false, passwordHash = "")
        val decoded = PartsBackupCodec.decode(json, target).getOrThrow()

        assertEquals(GlassStyle.LIQUID, decoded.glassStyle)
        assertEquals(AppIconColor.PURPLE, decoded.appIconColor)
        assertTrue(decoded.showInAppDrawer)
        assertEquals(NoVolumeStyle.SLIM, decoded.noVolumeStyle)
        assertEquals(62, decoded.noVolumePositionPercent)
        assertEquals(ChargeTone.ZEN_GONG, decoded.chargeAlarmTone)
        assertEquals(80, decoded.chargeLimitPercent)
        assertEquals(RefreshRateMode.HZ_90, decoded.refreshRateMode)
        assertEquals(VolumeDoubleAction.TOGGLE_TORCH, decoded.volumeUpDoubleAction)
        assertEquals(1, decoded.perAppProfiles.size)
        assertFalse("Import must keep existing local password lock state", decoded.passwordEnabled)
    }

    @Test
    fun passwordHasher_verifiesCorrectAndRejectsWrongPassword() {
        val hash = PasswordHasher.hashNew("tetris1234")
        assertTrue(PasswordHasher.verify("tetris1234", hash))
        assertFalse(PasswordHasher.verify("wrongpass", hash))
    }

    @Test
    fun chargeLimitEngine_engagesHoldsAndReleasesWithHysteresis() {
        // Below limit -> no action
        val below = ChargeLimitDecisionEngine.evaluate(
            limitEnabled = true,
            limitPercent = 80,
            batteryPercent = 75,
            pluggedIn = true,
            limitCurrentlyOwnsBypass = false,
        )
        assertEquals(ChargeLimitDecisionEngine.Action.NONE, below.action)
        assertFalse(below.limitOwnsBypass)

        // Reaches limit -> engage bypass
        val hit = ChargeLimitDecisionEngine.evaluate(
            limitEnabled = true,
            limitPercent = 80,
            batteryPercent = 80,
            pluggedIn = true,
            limitCurrentlyOwnsBypass = false,
        )
        assertEquals(ChargeLimitDecisionEngine.Action.ENABLE_BYPASS, hit.action)
        assertTrue(hit.limitOwnsBypass)

        // Drops by 2% (within 3% hysteresis) -> keep bypass active
        val hold = ChargeLimitDecisionEngine.evaluate(
            limitEnabled = true,
            limitPercent = 80,
            batteryPercent = 78,
            pluggedIn = true,
            limitCurrentlyOwnsBypass = true,
        )
        assertEquals(ChargeLimitDecisionEngine.Action.NONE, hold.action)
        assertTrue(hold.limitOwnsBypass)

        // Drops to 77% (limit - 3) -> release bypass
        val release = ChargeLimitDecisionEngine.evaluate(
            limitEnabled = true,
            limitPercent = 80,
            batteryPercent = 77,
            pluggedIn = true,
            limitCurrentlyOwnsBypass = true,
        )
        assertEquals(ChargeLimitDecisionEngine.Action.RELEASE_BYPASS, release.action)
        assertFalse(release.limitOwnsBypass)

        // Unplugged while not owning bypass -> never releases manual bypass!
        val manualProtected = ChargeLimitDecisionEngine.evaluate(
            limitEnabled = true,
            limitPercent = 80,
            batteryPercent = 90,
            pluggedIn = false,
            limitCurrentlyOwnsBypass = false,
        )
        assertEquals(ChargeLimitDecisionEngine.Action.NONE, manualProtected.action)
    }

    @Test
    fun scheduleEvaluator_handlesOvernightWindowCrossingMidnight() {
        val night = listOf(
            ScheduledProfile(
                id = "night",
                name = "Night",
                startHour = 23,
                startMinute = 0,
                endHour = 7,
                endMinute = 0,
                refreshRate = RefreshRateMode.HZ_60,
                enableChargeLimit = true,
                chargeLimitPercent = 80,
                enabled = true,
            ),
        )
        assertNotNull(ProfileScheduleEvaluator.findActiveSchedule(night, 23, 30))
        assertNotNull(ProfileScheduleEvaluator.findActiveSchedule(night, 3, 15))
        assertNull(ProfileScheduleEvaluator.findActiveSchedule(night, 12, 0))
    }

    @Test
    fun askTetris_routesHeatBatterySpeakerAndDnsQueriesDeterministically() {
        val telemetry = AskTetrisTelemetry(
            batteryPercent = 65,
            temperatureC = 43.5,
            freeRamMb = 2400L,
            refreshRateLabel = "120 Hz",
            privateDnsLabel = "Automatic",
        )
        val settings = PartsSettingsState(heatGuardCelsius = 42)

        assertEquals(
            AskTetrisAction.OPEN_SYSTEM_ENGINE,
            AskTetrisEngine.answer("phone is hot", telemetry, settings).action,
        )
        assertEquals(
            AskTetrisAction.OPEN_BATTERY,
            AskTetrisEngine.answer("battery charge limit", telemetry, settings).action,
        )
        assertEquals(
            AskTetrisAction.OPEN_SPEAKER_CLEANER,
            AskTetrisEngine.answer("water in speaker", telemetry, settings).action,
        )
        assertEquals(
            AskTetrisAction.OPEN_PRIVATE_DNS,
            AskTetrisEngine.answer("enable private dns", telemetry, settings).action,
        )
    }
}
