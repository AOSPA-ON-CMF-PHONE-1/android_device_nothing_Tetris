/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.tetris.prefs

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

object PartsPreferences {
    private const val PREFS_NAME = "tetris_parts_v3_prefs"
    private const val KEY_STATE_JSON = "state_json"
    private const val KEY_PW_ENABLED = "pw_enabled"
    private const val KEY_PW_HASH = "pw_hash"
    private const val KEY_BATTERY_HISTORY = "battery_health_history"

    @Volatile
    private var stateFlow: MutableStateFlow<PartsSettingsState>? = null

    fun observe(context: Context): StateFlow<PartsSettingsState> =
        getFlow(context).asStateFlow()

    fun current(context: Context): PartsSettingsState = getFlow(context).value

    fun update(context: Context, transform: (PartsSettingsState) -> PartsSettingsState): PartsSettingsState {
        val flow = getFlow(context)
        val updated = transform(flow.value)
        flow.value = updated
        persist(context.applicationContext, updated)
        return updated
    }

    fun exportBackupJson(context: Context): String = PartsBackupCodec.encode(current(context))

    fun importBackupJson(context: Context, rawJson: String): Result<PartsSettingsState> {
        val result = PartsBackupCodec.decode(rawJson, current(context))
        result.onSuccess { restored ->
            val flow = getFlow(context)
            flow.value = restored
            persist(context.applicationContext, restored)
        }
        return result
    }

    fun recordBatteryHealthSample(context: Context, sample: BatteryHealthSample) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = loadBatteryHealthHistory(context).toMutableList()
        val last = existing.lastOrNull()
        if (last != null && (sample.timestampMillis - last.timestampMillis) < 30 * 60_000L &&
            kotlin.math.abs(sample.levelPercent - last.levelPercent) < 5
        ) {
            return
        }
        existing += sample
        val trimmed = existing.takeLast(96)
        val arr = JSONArray()
        trimmed.forEach { s ->
            arr.put(JSONObject().apply {
                put("t", s.timestampMillis)
                put("lvl", s.levelPercent)
                put("tmp", s.tempTenthsC)
                put("v", s.voltageMv)
                put("mah", s.estimatedMah)
                put("h", s.healthStatus)
            })
        }
        prefs.edit().putString(KEY_BATTERY_HISTORY, arr.toString()).apply()
    }

    fun loadBatteryHealthHistory(context: Context): List<BatteryHealthSample> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_BATTERY_HISTORY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        BatteryHealthSample(
                            timestampMillis = o.optLong("t", 0L),
                            levelPercent = o.optInt("lvl", 0),
                            tempTenthsC = o.optInt("tmp", 0),
                            voltageMv = o.optInt("v", 0),
                            estimatedMah = o.optInt("mah", 0),
                            healthStatus = o.optInt("h", 0),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun getFlow(context: Context): MutableStateFlow<PartsSettingsState> =
        stateFlow ?: synchronized(this) {
            stateFlow ?: MutableStateFlow(load(context.applicationContext)).also { stateFlow = it }
        }

    private fun load(context: Context): PartsSettingsState {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val pwEnabled = prefs.getBoolean(KEY_PW_ENABLED, false)
        val pwHash = prefs.getString(KEY_PW_HASH, "") ?: ""
        val base = PartsSettingsState(passwordEnabled = pwEnabled && pwHash.isNotEmpty(), passwordHash = pwHash)
        val raw = prefs.getString(KEY_STATE_JSON, null) ?: return base
        return PartsBackupCodec.decode(raw, base).getOrDefault(base)
    }

    private fun persist(context: Context, state: PartsSettingsState) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_STATE_JSON, PartsBackupCodec.encode(state))
            .putBoolean(KEY_PW_ENABLED, state.passwordEnabled && state.passwordHash.isNotEmpty())
            .putString(KEY_PW_HASH, state.passwordHash)
            .apply()
    }
}
