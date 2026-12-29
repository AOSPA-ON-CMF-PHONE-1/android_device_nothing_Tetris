/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.tetris.tools

import android.content.Context
import android.provider.Settings

enum class PrivateDnsMode(val settingValue: String, val label: String) {
    OFF("off", "Off"),
    OPPORTUNISTIC("opportunistic", "Automatic"),
    HOSTNAME("hostname", "Private Provider"),
}

data class PrivateDnsState(
    val mode: PrivateDnsMode,
    val hostname: String,
)

/** Quick toggle for Android Private DNS via WRITE_SECURE_SETTINGS (no kernel changes). */
object PrivateDnsController {

    private const val KEY_PRIVATE_DNS_MODE = "private_dns_mode"
    private const val KEY_PRIVATE_DNS_SPECIFIER = "private_dns_specifier"

    val PRESET_PROVIDERS = listOf(
        "Cloudflare" to "1dot1dot1dot1.cloudflare-dns.com",
        "Quad9" to "dns.quad9.net",
        "AdGuard" to "dns.adguard-dns.com",
        "Google" to "dns.google",
    )

    fun read(context: Context): PrivateDnsState {
        val cr = context.contentResolver
        val rawMode = runCatching { Settings.Global.getString(cr, KEY_PRIVATE_DNS_MODE) }.getOrNull()
        val mode = PrivateDnsMode.entries.firstOrNull { it.settingValue == rawMode }
            ?: PrivateDnsMode.OPPORTUNISTIC
        val host = runCatching { Settings.Global.getString(cr, KEY_PRIVATE_DNS_SPECIFIER) }
            .getOrNull()
            .orEmpty()
        return PrivateDnsState(mode = mode, hostname = host)
    }

    fun apply(context: Context, mode: PrivateDnsMode, hostname: String? = null): Boolean = runCatching {
        val cr = context.contentResolver
        if (mode == PrivateDnsMode.HOSTNAME) {
            val cleanHost = hostname?.trim().orEmpty()
            require(cleanHost.isNotEmpty() && '.' in cleanHost && ' ' !in cleanHost) {
                "Invalid Private DNS hostname"
            }
            Settings.Global.putString(cr, KEY_PRIVATE_DNS_SPECIFIER, cleanHost)
        }
        Settings.Global.putString(cr, KEY_PRIVATE_DNS_MODE, mode.settingValue)
        true
    }.getOrDefault(false)
}
