/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate.deviceconfig

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.anshuman.aospa.orgupdate.R
import com.anshuman.aospa.orgupdate.domain.model.AppConfig

/**
 * Resolves [AppConfig] on Android from read-only AOSPA build properties (`ro.aospa.dolby.*`)
 * and overlay/build resources while maintaining strict separation between permanent organization
 * owner identity and device-tree maintainer metadata.
 */
class AndroidDeviceConfigProvider(private val context: Context) {

    fun loadConfig(): AppConfig {
        val (versionName, versionCode) = readPackageVersion()
        val resources = context.resources

        val inputs = OrgConfigResolver.RawConfigInputs(
            propGithubOrg = getSystemProperty(OrgConfigResolver.PROP_GITHUB_ORG),
            propOwnerName = getSystemProperty(OrgConfigResolver.PROP_OWNER_NAME),
            propOwnerGithub = getSystemProperty(OrgConfigResolver.PROP_OWNER_GITHUB),
            propOwnerBio = getSystemProperty(OrgConfigResolver.PROP_OWNER_BIO),
            propDeviceMaintainer = getSystemProperty(OrgConfigResolver.PROP_DEVICE_MAINTAINER),
            propDeviceName = getSystemProperty(OrgConfigResolver.PROP_DEVICE_NAME),
            propRomVersion = getSystemProperty(OrgConfigResolver.PROP_ROM_VERSION)
                ?.takeIf { it.isNotBlank() }
                ?: getSystemProperty("ro.build.display.id"),
            resGithubOrg = resources.getString(R.string.dolby_github_org),
            resOwnerName = resources.getString(R.string.dolby_owner_name),
            resOwnerGithub = resources.getString(R.string.dolby_owner_github),
            resOwnerBio = resources.getString(R.string.dolby_owner_bio),
            resProjectDescription = resources.getString(R.string.dolby_project_description),
            resDeviceMaintainer = resources.getString(R.string.dolby_device_maintainer),
            resDeviceName = resources.getString(R.string.dolby_device_name),
            buildModel = Build.MODEL.orEmpty(),
            buildDevice = Build.DEVICE.orEmpty(),
            appVersionName = versionName,
            appVersionCode = versionCode,
        )
        return OrgConfigResolver.resolve(inputs)
    }

    private fun readPackageVersion(): Pair<String, Long> = try {
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.PackageInfoFlags.of(0L),
        )
        (info.versionName ?: "1.0.0") to info.longVersionCode
    } catch (_: Exception) {
        "1.0.0" to 1L
    }

    private fun getSystemProperty(key: String): String? = try {
        val clazz = Class.forName("android.os.SystemProperties")
        val method = clazz.getMethod("get", String::class.java, String::class.java)
        (method.invoke(null, key, "") as? String)?.trim()?.takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
    }
}
