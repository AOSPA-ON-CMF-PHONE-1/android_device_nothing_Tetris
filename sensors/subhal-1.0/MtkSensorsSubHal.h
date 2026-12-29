/*
 * Copyright (C) 2019 The Android Open Source Project
 * Copyright (C) 2024 The LineageOS Project
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <hardware/sensors.h>
#include <sensors/convert.h>

#include <map>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include "V2_0/SubHal.h"

namespace android {
namespace hardware {
namespace sensors {
namespace V2_0 {
namespace subhal {
namespace implementation {

using ::android::hardware::sensors::V1_0::Event;
using ::android::hardware::sensors::V1_0::OperationMode;
using ::android::hardware::sensors::V1_0::RateLevel;
using ::android::hardware::sensors::V1_0::Result;
using ::android::hardware::sensors::V1_0::SensorInfo;
using ::android::hardware::sensors::V1_0::SharedMemInfo;
using ::android::hardware::sensors::V2_0::implementation::IHalProxyCallback;
using ::android::hardware::sensors::V2_0::implementation::ISensorsSubHal;

class MtkSensorsSubHal : public ISensorsSubHal {
  public:
    MtkSensorsSubHal();

    Return<void> getSensorsList(ISensors::getSensorsList_cb _hidl_cb) override;
    Return<Result> injectSensorData(const Event& event) override;
    Return<Result> initialize(const sp<IHalProxyCallback>& halProxyCallback) override;

    Return<Result> setOperationMode(OperationMode mode) override;
    Return<Result> activate(int32_t sensorHandle, bool enabled) override;
    Return<Result> batch(int32_t sensorHandle, int64_t samplingPeriodNs,
                         int64_t maxReportLatencyNs) override;
    Return<Result> flush(int32_t sensorHandle) override;
    Return<void> registerDirectChannel(const SharedMemInfo& mem,
                                       ISensors::registerDirectChannel_cb _hidl_cb) override;
    Return<Result> unregisterDirectChannel(int32_t channelHandle) override;
    Return<void> configDirectReport(int32_t sensorHandle, int32_t channelHandle, RateLevel rate,
                                    ISensors::configDirectReport_cb _hidl_cb) override;
    Return<void> debug(const hidl_handle& fd, const hidl_vec<hidl_string>& args) override;

    const std::string getName() override { return "MtkSensors1SubHal"; }

  private:
    static constexpr int32_t kPollMaxBufferSize = 128;

    std::map<int32_t, SensorInfo> mSensors;
    std::mutex mCallbackMutex;
    sp<IHalProxyCallback> mCallback;

    OperationMode mCurrentOperationMode = OperationMode::NORMAL;
    std::thread mPollThread;
    sensors_poll_device_1_t* mSensorDevice = nullptr;
    struct sensors_module_t* mSensorModule = nullptr;

    bool isWakeUpSensor(int32_t handle) const;
    int getHalDeviceVersion() const;
    void convertFromSensorEvents(size_t count, const sensors_event_t* srcArray,
                                 std::vector<Event>* dstVec, bool* wakeup) const;
    void enumerateSensors();
    void pollForEvents();
    void postEvents(const std::vector<Event>& events, bool wakeup);
};

}  // namespace implementation
}  // namespace subhal
}  // namespace V2_0
}  // namespace sensors
}  // namespace hardware
}  // namespace android
