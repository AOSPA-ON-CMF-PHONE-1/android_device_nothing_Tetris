/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.tetris.battery

/**
 * Pure state machine deciding when Charge Limit should engage or release the existing
 * `charge_bypass` node, with 3% hysteresis and ownership tracking so manual Charge Bypass
 * sessions are never clobbered.
 */
object ChargeLimitDecisionEngine {

    const val HYSTERESIS_PERCENT = 3

    enum class Action {
        NONE,
        ENABLE_BYPASS,
        RELEASE_BYPASS,
    }

    data class Decision(
        val action: Action,
        val limitOwnsBypass: Boolean,
    )

    fun evaluate(
        limitEnabled: Boolean,
        limitPercent: Int,
        batteryPercent: Int,
        pluggedIn: Boolean,
        limitCurrentlyOwnsBypass: Boolean,
    ): Decision {
        val safeLimit = limitPercent.coerceIn(50, 95)
        if (!limitEnabled || !pluggedIn) {
            return if (limitCurrentlyOwnsBypass) {
                Decision(Action.RELEASE_BYPASS, limitOwnsBypass = false)
            } else {
                Decision(Action.NONE, limitOwnsBypass = false)
            }
        }
        if (batteryPercent >= safeLimit) {
            return if (!limitCurrentlyOwnsBypass) {
                Decision(Action.ENABLE_BYPASS, limitOwnsBypass = true)
            } else {
                Decision(Action.NONE, limitOwnsBypass = true)
            }
        }
        if (limitCurrentlyOwnsBypass && batteryPercent <= (safeLimit - HYSTERESIS_PERCENT)) {
            return Decision(Action.RELEASE_BYPASS, limitOwnsBypass = false)
        }
        return Decision(Action.NONE, limitOwnsBypass = limitCurrentlyOwnsBypass)
    }
}
