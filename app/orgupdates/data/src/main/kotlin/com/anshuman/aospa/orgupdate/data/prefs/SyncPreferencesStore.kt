/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.anshuman.aospa.orgupdate.domain.model.SyncSettings
import com.anshuman.aospa.orgupdate.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.orgPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "org_updates_settings",
)

/**
 * Stores user-configurable sync interval, theme preferences (System/Light/Dark/AMOLED Black),
 * dynamic color toggle, last sync timestamp, and optional user-entered GitHub PAT (never hardcoded).
 */
class SyncPreferencesStore(private val context: Context) {

    private val tokenPrefs = context.getSharedPreferences("github_auth_token", Context.MODE_PRIVATE)

    val settings: Flow<SyncSettings> = context.orgPrefsDataStore.data.map { prefs ->
        val interval = (prefs[KEY_REFRESH_INTERVAL_MIN] ?: DEFAULT_INTERVAL_MIN)
            .coerceIn(15, 720)
        val themeName = prefs[KEY_THEME_MODE] ?: ThemeMode.SYSTEM.name
        val theme = runCatching { ThemeMode.valueOf(themeName) }.getOrDefault(ThemeMode.SYSTEM)
        val dynamic = prefs[KEY_DYNAMIC_COLORS] ?: true
        val hasToken = !getAuthToken().isNullOrBlank()
        SyncSettings(
            refreshIntervalMinutes = interval,
            themeMode = theme,
            dynamicColors = dynamic,
            hasAuthToken = hasToken,
        )
    }

    val lastSyncedAtMillis: Flow<Long?> = context.orgPrefsDataStore.data.map { prefs ->
        prefs[KEY_LAST_SYNCED_MILLIS]
    }

    fun getAuthToken(): String? = tokenPrefs.getString(KEY_PAT, null)?.trim()?.takeIf { it.isNotEmpty() }

    suspend fun setAuthToken(token: String?) {
        val cleaned = token?.trim().orEmpty()
        tokenPrefs.edit().apply {
            if (cleaned.isEmpty()) remove(KEY_PAT) else putString(KEY_PAT, cleaned)
        }.apply()
        context.orgPrefsDataStore.edit { prefs ->
            prefs[KEY_TOKEN_PRESENT_MARKER] = cleaned.isNotEmpty()
        }
    }

    suspend fun setRefreshIntervalMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(15, 720)
        context.orgPrefsDataStore.edit { prefs ->
            prefs[KEY_REFRESH_INTERVAL_MIN] = clamped
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.orgPrefsDataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode.name
        }
    }

    suspend fun setDynamicColors(enabled: Boolean) {
        context.orgPrefsDataStore.edit { prefs ->
            prefs[KEY_DYNAMIC_COLORS] = enabled
        }
    }

    suspend fun recordSyncTimestamp(millis: Long) {
        context.orgPrefsDataStore.edit { prefs ->
            prefs[KEY_LAST_SYNCED_MILLIS] = millis
        }
    }

    companion object {
        const val DEFAULT_INTERVAL_MIN = 30
        val SUPPORTED_INTERVALS_MIN = listOf(15, 30, 60, 180, 360)

        private val KEY_REFRESH_INTERVAL_MIN = intPreferencesKey("refresh_interval_minutes")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_DYNAMIC_COLORS = booleanPreferencesKey("dynamic_colors")
        private val KEY_LAST_SYNCED_MILLIS = longPreferencesKey("last_synced_millis")
        private val KEY_TOKEN_PRESENT_MARKER = booleanPreferencesKey("token_present")
        private const val KEY_PAT = "github_personal_access_token"
    }
}
