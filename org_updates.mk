#
# Copyright (C) 2026 Paranoid Android
#
# SPDX-License-Identifier: Apache-2.0
#

# Organization & ROM Live Updates device-tree configuration (com.anshuman.aospa.orgupdate)
# OrgUpdates is auto-built via PRODUCT_PACKAGES in device.mk alongside TetrisParts.
_org_updates_empty :=
_org_updates_space := $(_org_updates_empty) $(_org_updates_empty)
_org_updates_enc = $(subst $(_org_updates_space),%20,$(strip $(1)))

# Permanent Organization Owner & GitHub Org metadata (independent of device maintainer).
# Never derived from or overridden by DOLBY_DEVICE_MAINTAINER.
DOLBY_GITHUB_ORG ?= AOSPA-ON-CMF-PHONE-1
DOLBY_OWNER_NAME ?= Anshuman Ahirwar
DOLBY_OWNER_GITHUB ?= https://github.com/AOSPA-ON-CMF-PHONE-1

PRODUCT_SYSTEM_EXT_PROPERTIES += \
    ro.aospa.dolby.github_org=$(call _org_updates_enc,$(DOLBY_GITHUB_ORG)) \
    ro.aospa.dolby.owner_name=$(call _org_updates_enc,$(DOLBY_OWNER_NAME)) \
    ro.aospa.dolby.owner_github=$(call _org_updates_enc,$(DOLBY_OWNER_GITHUB))

ifdef AOSPA_DISPLAY_VERSION
PRODUCT_SYSTEM_EXT_PROPERTIES += \
    ro.aospa.dolby.rom_version=$(call _org_updates_enc,$(AOSPA_DISPLAY_VERSION))
endif

ifdef DOLBY_OWNER_BIO
PRODUCT_SYSTEM_EXT_PROPERTIES += \
    ro.aospa.dolby.owner_bio=$(call _org_updates_enc,$(DOLBY_OWNER_BIO))
endif

# Device-tree configurable maintainer & device name (never modifies owner identity).
ifdef DOLBY_DEVICE_MAINTAINER
PRODUCT_SYSTEM_EXT_PROPERTIES += \
    ro.aospa.dolby.device_maintainer=$(call _org_updates_enc,$(DOLBY_DEVICE_MAINTAINER))
endif

ifdef DOLBY_DEVICE_NAME
PRODUCT_SYSTEM_EXT_PROPERTIES += \
    ro.aospa.dolby.device_name=$(call _org_updates_enc,$(DOLBY_DEVICE_NAME))
endif
