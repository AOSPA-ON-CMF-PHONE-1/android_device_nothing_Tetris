#
# Copyright (C) 2026 Paranoid Android
#
# SPDX-License-Identifier: Apache-2.0
#

# Organization & ROM Live Updates system app (com.anshuman.aospa.orgupdate)
# Self-contained inside the device tree; integrates into Settings -> System alongside Tetris Parts.
PRODUCT_PACKAGES += \
    OrgUpdates

# Permanent Organization Owner & GitHub Org metadata (independent of device maintainer).
# Never derived from or overridden by DOLBY_DEVICE_MAINTAINER.
DOLBY_GITHUB_ORG ?= AOSPA-ON-CMF-PHONE-1
DOLBY_OWNER_NAME ?= Anshuman Ahirwar
DOLBY_OWNER_GITHUB ?= https://github.com/AOSPA-ON-CMF-PHONE-1

PRODUCT_SYSTEM_EXT_PROPERTIES += \
    ro.aospa.dolby.github_org=$(DOLBY_GITHUB_ORG) \
    ro.aospa.dolby.owner_name=$(DOLBY_OWNER_NAME) \
    ro.aospa.dolby.owner_github=$(DOLBY_OWNER_GITHUB) \
    ro.aospa.dolby.rom_version=$(AOSPA_DISPLAY_VERSION)

ifdef DOLBY_OWNER_BIO
PRODUCT_SYSTEM_EXT_PROPERTIES += \
    ro.aospa.dolby.owner_bio=$(DOLBY_OWNER_BIO)
endif

# Device-tree configurable maintainer & device name (never modifies owner identity).
ifdef DOLBY_DEVICE_MAINTAINER
PRODUCT_SYSTEM_EXT_PROPERTIES += \
    ro.aospa.dolby.device_maintainer=$(DOLBY_DEVICE_MAINTAINER)
endif

ifdef DOLBY_DEVICE_NAME
PRODUCT_SYSTEM_EXT_PROPERTIES += \
    ro.aospa.dolby.device_name=$(DOLBY_DEVICE_NAME)
endif
