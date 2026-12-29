/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate.deviceconfig

import com.anshuman.aospa.orgupdate.domain.model.AppConfig
import com.anshuman.aospa.orgupdate.domain.model.DeviceMaintainerConfig
import com.anshuman.aospa.orgupdate.domain.model.OwnerProfileConfig

/**
 * Pure configuration resolver enforcing strict architectural separation between:
 *  - Organization Owner profile (permanent ROM/organization identity; NEVER replaced by maintainer)
 *  - Device Maintainer metadata (configured per-device in the device tree)
 */
object OrgConfigResolver {

    const val PROP_GITHUB_ORG = "ro.aospa.dolby.github_org"
    const val PROP_OWNER_NAME = "ro.aospa.dolby.owner_name"
    const val PROP_OWNER_GITHUB = "ro.aospa.dolby.owner_github"
    const val PROP_OWNER_BIO = "ro.aospa.dolby.owner_bio"
    const val PROP_DEVICE_MAINTAINER = "ro.aospa.dolby.device_maintainer"
    const val PROP_DEVICE_NAME = "ro.aospa.dolby.device_name"
    const val PROP_ROM_VERSION = "ro.aospa.dolby.rom_version"

    data class RawConfigInputs(
        val propGithubOrg: String?,
        val propOwnerName: String?,
        val propOwnerGithub: String?,
        val propOwnerBio: String?,
        val propDeviceMaintainer: String?,
        val propDeviceName: String?,
        val propRomVersion: String?,
        val resGithubOrg: String,
        val resOwnerName: String,
        val resOwnerGithub: String,
        val resOwnerBio: String,
        val resProjectDescription: String,
        val resDeviceMaintainer: String,
        val resDeviceName: String,
        val buildModel: String,
        val buildDevice: String,
        val appVersionName: String,
        val appVersionCode: Long,
    )

    fun resolve(inputs: RawConfigInputs): AppConfig {
        val org = firstNonBlank(inputs.propGithubOrg, inputs.resGithubOrg, "AOSPA-ON-CMF-PHONE-1")

        // Owner profile reads ONLY owner-scoped properties/resources and NEVER falls back to
        // device maintainer values.
        val ownerName = firstNonBlank(inputs.propOwnerName, inputs.resOwnerName, "Anshuman Ahirwar")
        val rawOwnerGithub = firstNonBlank(inputs.propOwnerGithub, inputs.resOwnerGithub, org)
        val ownerHandle = normalizeGithubHandle(rawOwnerGithub)
        val ownerUrl = normalizeGithubUrl(rawOwnerGithub)
        val ownerBio = firstNonBlank(
            inputs.propOwnerBio,
            inputs.resOwnerBio,
            "Organization Owner maintaining AOSPA ROM builds, kernels, and open-source device trees.",
        )

        val ownerProfile = OwnerProfileConfig(
            organizationName = org,
            ownerName = ownerName,
            ownerGithubHandle = ownerHandle,
            ownerGithubUrl = ownerUrl,
            ownerBio = ownerBio,
            projectDescription = inputs.resProjectDescription.ifBlank {
                "Live GitHub organization, ROM, and repository commit tracker built for AOSPA."
            },
            organizationUrl = "https://github.com/$org",
        )

        // Device maintainer metadata is independently configured by each device tree.
        val deviceName = firstNonBlank(
            inputs.propDeviceName,
            inputs.resDeviceName,
            inputs.buildModel,
            inputs.buildDevice,
            "Android Device",
        )
        val maintainerName = firstNonBlank(
            inputs.propDeviceMaintainer,
            inputs.resDeviceMaintainer,
            "Community Maintainer",
        )
        val romVersion = firstNonBlank(inputs.propRomVersion, "AOSPA")

        val deviceConfig = DeviceMaintainerConfig(
            deviceName = deviceName,
            deviceCodename = inputs.buildDevice.ifBlank { "unknown" },
            maintainerName = maintainerName,
            romVersion = romVersion,
            appVersionName = inputs.appVersionName.ifBlank { "1.0.0" },
            appVersionCode = inputs.appVersionCode,
        )

        return AppConfig(owner = ownerProfile, device = deviceConfig)
    }

    fun normalizeGithubHandle(raw: String): String {
        val trimmed = raw.trim().removeSuffix("/")
        val withoutScheme = trimmed
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removePrefix("github.com/")
            .removePrefix("@")
        return withoutScheme.substringBefore('/').ifBlank { trimmed }
    }

    fun normalizeGithubUrl(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("https://") || trimmed.startsWith("http://")) {
            trimmed
        } else {
            "https://github.com/${normalizeGithubHandle(trimmed)}"
        }
    }

    private fun firstNonBlank(vararg values: String?): String =
        values.firstOrNull { !it.isNullOrBlank() }
            ?.replace("%20", " ")
            ?.trim()
            .orEmpty()
}
