/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

#define LOG_TAG "libpowerfeature_ext_tetris"

#include <aidl/vendor/aospa/power/Feature.h>
#include <android-base/file.h>
#include <android-base/properties.h>
#include <log/log.h>

#include <mutex>
#include <string>

namespace aidl {
namespace vendor {
namespace aospa {
namespace power {

namespace {

constexpr const char* kGestureModeNode = "/proc/touchpanel/gesture_mode";
constexpr const char* kDoubleTapProp = "vendor.touch.double_tap_to_wake";
constexpr const char* kSingleTapProp = "persist.sys.tap_gesture";

std::mutex gStateMutex;
bool gGesturesEnabled = true;
bool gDoubleTapEnabled = false;
bool gSingleTapFeatureEnabled = false;

bool isDozeSingleTapEnabled() {
    // Unset on first boot follows config_dozeTapGestureEnabled (false).
    const std::string val = android::base::GetProperty(kSingleTapProp, "0");
    return val == "1" || val == "true";
}

void syncGestureNodeLocked() {
    // Keep FT3519 gesture mode enabled while screen-off gestures are enabled (covers both
    // double-tap and Penguin Laboratory single-tap, which disables DOUBLE_TAP without setting
    // persist.sys.tap_gesture) or when persist.sys.tap_gesture is explicitly set.
    const bool enable = gGesturesEnabled || gDoubleTapEnabled || gSingleTapFeatureEnabled ||
                        isDozeSingleTapEnabled();

    android::base::SetProperty(kDoubleTapProp, enable ? "1" : "0");

    if (!android::base::WriteStringToFile(enable ? "1" : "0", kGestureModeNode)) {
        ALOGW("Failed to write %s to %s", enable ? "1" : "0", kGestureModeNode);
    }
}

}  // namespace

bool setDeviceSpecificFeature(Feature feature, bool enabled) {
    std::lock_guard<std::mutex> lock(gStateMutex);
    switch (feature) {
        case Feature::GESTURES:
            gGesturesEnabled = enabled;
            syncGestureNodeLocked();
            return true;
        case Feature::DOUBLE_TAP:
            gDoubleTapEnabled = enabled;
            syncGestureNodeLocked();
            return true;
        case Feature::SINGLE_TAP:
            gSingleTapFeatureEnabled = enabled;
            syncGestureNodeLocked();
            return true;
        default:
            return false;
    }
}

}  // namespace power
}  // namespace aospa
}  // namespace vendor
}  // namespace aidl
