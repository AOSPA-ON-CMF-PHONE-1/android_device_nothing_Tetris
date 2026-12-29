/*
 * Copyright (C) 2019 The Android Open Source Project
 * Copyright (C) 2024 The LineageOS Project
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

#include "MtkSensorsSubHal.h"

#include <android-base/logging.h>
#include <android/hardware/sensors/2.0/types.h>
#include <unistd.h>

#include <cstdio>
#include <cstring>
#include <memory>
#include <sstream>

using ::android::hardware::sensors::V1_0::SensorFlagBits;
using ::android::hardware::sensors::V1_0::implementation::convertFromRateLevel;
using ::android::hardware::sensors::V1_0::implementation::convertFromSensor;
using ::android::hardware::sensors::V1_0::implementation::convertFromSensorEvent;
using ::android::hardware::sensors::V1_0::implementation::convertFromSharedMemInfo;
using ::android::hardware::sensors::V1_0::implementation::convertToSensorEvent;
using ::android::hardware::sensors::V2_0::implementation::ISensorsSubHal;
using ::android::hardware::sensors::V2_0::subhal::implementation::MtkSensorsSubHal;

namespace android {
namespace hardware {
namespace sensors {
namespace V2_0 {
namespace subhal {
namespace implementation {

using ::android::hardware::Void;
using ::android::hardware::sensors::V2_0::implementation::ScopedWakelock;

namespace {

Result ResultFromStatus(status_t err) {
    switch (err) {
        case OK:
            return Result::OK;
        case PERMISSION_DENIED:
            return Result::PERMISSION_DENIED;
        case NO_MEMORY:
            return Result::NO_MEMORY;
        case BAD_VALUE:
            return Result::BAD_VALUE;
        default:
            return Result::INVALID_OPERATION;
    }
}

}  // namespace

MtkSensorsSubHal::MtkSensorsSubHal() : mCallback(nullptr) {
    const hw_module_t* rawModule = nullptr;
    status_t err = hw_get_module(SENSORS_HARDWARE_MODULE_ID, &rawModule);
    mSensorModule = reinterpret_cast<sensors_module_t*>(const_cast<hw_module_t*>(rawModule));
    if (mSensorModule == nullptr) {
        err = UNKNOWN_ERROR;
    }
    if (err != OK) {
        LOG(ERROR) << "Couldn't load " << SENSORS_HARDWARE_MODULE_ID << " module ("
                   << strerror(-err) << ")";
        mSensorModule = nullptr;
        return;
    }

    err = sensors_open_1(&mSensorModule->common, &mSensorDevice);
    if (err != OK || mSensorDevice == nullptr) {
        LOG(ERROR) << "Couldn't open device for module " << SENSORS_HARDWARE_MODULE_ID << " ("
                   << strerror(-err) << ")";
        mSensorDevice = nullptr;
        return;
    }

    CHECK_GE(getHalDeviceVersion(), SENSORS_DEVICE_API_VERSION_1_3);

    if (getHalDeviceVersion() == SENSORS_DEVICE_API_VERSION_1_4) {
        if (mSensorDevice->inject_sensor_data == nullptr) {
            LOG(ERROR) << "HAL specifies version 1.4, but does not implement inject_sensor_data()";
        }
        if (mSensorModule->set_operation_mode == nullptr) {
            LOG(ERROR) << "HAL specifies version 1.4, but does not implement set_operation_mode()";
        }
    }

    enumerateSensors();
    LOG(INFO) << "Loaded " << mSensors.size() << " sensors from legacy sensors HAL";
    mPollThread = std::thread(&MtkSensorsSubHal::pollForEvents, this);
}

int MtkSensorsSubHal::getHalDeviceVersion() const {
    if (!mSensorDevice) {
        return -1;
    }
    return mSensorDevice->common.version;
}

bool MtkSensorsSubHal::isWakeUpSensor(int32_t handle) const {
    auto sensor = mSensors.find(handle);
    return sensor != mSensors.end() &&
           (sensor->second.flags & static_cast<uint32_t>(SensorFlagBits::WAKE_UP));
}

void MtkSensorsSubHal::convertFromSensorEvents(size_t count, const sensors_event_t* srcArray,
                                               std::vector<Event>* dstVec, bool* wakeup) const {
    for (size_t i = 0; i < count; ++i) {
        const sensors_event_t& src = srcArray[i];
        Event* dst = &(*dstVec)[i];

        convertFromSensorEvent(src, dst);
        *wakeup |= isWakeUpSensor(dst->sensorHandle);
    }
}

void MtkSensorsSubHal::enumerateSensors() {
    if (mSensorModule == nullptr || mSensorModule->get_sensors_list == nullptr) {
        return;
    }

    sensor_t const* list = nullptr;
    int count = mSensorModule->get_sensors_list(mSensorModule, &list);
    if (count <= 0 || list == nullptr) {
        return;
    }

    for (int i = 0; i < count; ++i) {
        SensorInfo info;
        convertFromSensor(list[i], &info);
        mSensors.emplace(info.sensorHandle, std::move(info));
    }
}

void MtkSensorsSubHal::pollForEvents() {
    std::vector<Event> out;
    std::unique_ptr<sensors_event_t[]> data(new sensors_event_t[kPollMaxBufferSize]);

    while (mSensorDevice != nullptr) {
        std::memset(data.get(), 0, sizeof(sensors_event_t) * kPollMaxBufferSize);
        bool wakeup = false;

        int err = mSensorDevice->poll(reinterpret_cast<sensors_poll_device_t*>(mSensorDevice),
                                      data.get(), kPollMaxBufferSize);
        if (err <= 0) {
            continue;
        }

        const size_t count = static_cast<size_t>(err);
        out.resize(count);
        convertFromSensorEvents(count, data.get(), &out, &wakeup);
        postEvents(out, wakeup);
    }
}

Return<void> MtkSensorsSubHal::getSensorsList(ISensors::getSensorsList_cb _hidl_cb) {
    std::vector<SensorInfo> sensors;
    sensors.reserve(mSensors.size());
    for (const auto& sensor : mSensors) {
        sensors.push_back(sensor.second);
    }
    _hidl_cb(sensors);
    return Void();
}

Return<Result> MtkSensorsSubHal::setOperationMode(OperationMode mode) {
    if (mSensorModule == nullptr || getHalDeviceVersion() < SENSORS_DEVICE_API_VERSION_1_4 ||
        mSensorModule->set_operation_mode == nullptr) {
        return Result::INVALID_OPERATION;
    }

    status_t err = mSensorModule->set_operation_mode(static_cast<uint32_t>(mode));
    if (err == OK) {
        mCurrentOperationMode = mode;
    }
    return ResultFromStatus(err);
}

Return<Result> MtkSensorsSubHal::activate(int32_t sensorHandle, bool enabled) {
    if (mSensorDevice == nullptr) {
        return Result::INVALID_OPERATION;
    }
    return ResultFromStatus(mSensorDevice->activate(
            reinterpret_cast<sensors_poll_device_t*>(mSensorDevice), sensorHandle, enabled));
}

Return<Result> MtkSensorsSubHal::batch(int32_t sensorHandle, int64_t samplingPeriodNs,
                                       int64_t maxReportLatencyNs) {
    if (mSensorDevice == nullptr) {
        return Result::INVALID_OPERATION;
    }
    return ResultFromStatus(mSensorDevice->batch(mSensorDevice, sensorHandle, 0 /* flags */,
                                                 samplingPeriodNs, maxReportLatencyNs));
}

Return<Result> MtkSensorsSubHal::flush(int32_t sensorHandle) {
    if (mSensorDevice == nullptr) {
        return Result::INVALID_OPERATION;
    }
    return ResultFromStatus(mSensorDevice->flush(mSensorDevice, sensorHandle));
}

Return<Result> MtkSensorsSubHal::injectSensorData(const Event& event) {
    if (mSensorDevice == nullptr || getHalDeviceVersion() < SENSORS_DEVICE_API_VERSION_1_4 ||
        mSensorDevice->inject_sensor_data == nullptr) {
        return Result::INVALID_OPERATION;
    }

    sensors_event_t out;
    convertToSensorEvent(event, &out);
    return ResultFromStatus(mSensorDevice->inject_sensor_data(mSensorDevice, &out));
}

Return<void> MtkSensorsSubHal::registerDirectChannel(const SharedMemInfo& mem,
                                                     ISensors::registerDirectChannel_cb _hidl_cb) {
    if (mSensorDevice == nullptr || mSensorDevice->register_direct_channel == nullptr ||
        mSensorDevice->config_direct_report == nullptr) {
        _hidl_cb(Result::INVALID_OPERATION, -1);
        return Void();
    }

    sensors_direct_mem_t m;
    if (!convertFromSharedMemInfo(mem, &m)) {
        _hidl_cb(Result::BAD_VALUE, -1);
        return Void();
    }

    int err = mSensorDevice->register_direct_channel(mSensorDevice, &m, -1);
    if (err < 0) {
        _hidl_cb(ResultFromStatus(err), -1);
    } else {
        _hidl_cb(Result::OK, static_cast<int32_t>(err));
    }
    return Void();
}

Return<Result> MtkSensorsSubHal::unregisterDirectChannel(int32_t channelHandle) {
    if (mSensorDevice == nullptr || mSensorDevice->register_direct_channel == nullptr ||
        mSensorDevice->config_direct_report == nullptr) {
        return Result::INVALID_OPERATION;
    }

    mSensorDevice->register_direct_channel(mSensorDevice, nullptr, channelHandle);
    return Result::OK;
}

Return<void> MtkSensorsSubHal::configDirectReport(int32_t sensorHandle, int32_t channelHandle,
                                                  RateLevel rate,
                                                  ISensors::configDirectReport_cb _hidl_cb) {
    if (mSensorDevice == nullptr || mSensorDevice->register_direct_channel == nullptr ||
        mSensorDevice->config_direct_report == nullptr) {
        _hidl_cb(Result::INVALID_OPERATION, -1);
        return Void();
    }

    sensors_direct_cfg_t cfg = {.rate_level = convertFromRateLevel(rate)};
    if (cfg.rate_level < 0) {
        _hidl_cb(Result::BAD_VALUE, -1);
        return Void();
    }

    int err = mSensorDevice->config_direct_report(mSensorDevice, sensorHandle, channelHandle, &cfg);
    if (rate == RateLevel::STOP) {
        _hidl_cb(ResultFromStatus(err), -1);
    } else {
        _hidl_cb(err > 0 ? Result::OK : ResultFromStatus(err), err);
    }
    return Void();
}

Return<void> MtkSensorsSubHal::debug(const hidl_handle& fd, const hidl_vec<hidl_string>& args) {
    if (fd.getNativeHandle() == nullptr || fd->numFds < 1) {
        LOG(ERROR) << "missing fd for writing";
        return Void();
    }

    FILE* out = fdopen(dup(fd->data[0]), "w");
    if (out == nullptr) {
        return Void();
    }

    if (args.size() != 0) {
        fprintf(out,
                "Note: sub-HAL %s currently does not support args. Input arguments are ignored.\n",
                getName().c_str());
    }

    std::ostringstream stream;
    stream << "Available sensors (" << mSensors.size() << "):" << std::endl;
    for (const auto& entry : mSensors) {
        const SensorInfo& info = entry.second;
        stream << "Name: " << info.name << " (" << info.typeAsString << ")" << std::endl;
        stream << "Min delay: " << info.minDelay << ", Flags: " << info.flags << std::endl;
    }
    stream << std::endl;

    fprintf(out, "%s", stream.str().c_str());
    fclose(out);
    return Void();
}

Return<Result> MtkSensorsSubHal::initialize(const sp<IHalProxyCallback>& halProxyCallback) {
    {
        std::lock_guard<std::mutex> lock(mCallbackMutex);
        mCallback = halProxyCallback;
    }
    setOperationMode(OperationMode::NORMAL);
    return Result::OK;
}

void MtkSensorsSubHal::postEvents(const std::vector<Event>& events, bool wakeup) {
    sp<IHalProxyCallback> callback;
    {
        std::lock_guard<std::mutex> lock(mCallbackMutex);
        callback = mCallback;
    }
    if (callback == nullptr) {
        return;
    }
    ScopedWakelock wakelock = callback->createScopedWakelock(wakeup);
    callback->postEvents(events, std::move(wakelock));
}

}  // namespace implementation
}  // namespace subhal
}  // namespace V2_0
}  // namespace sensors
}  // namespace hardware
}  // namespace android

ISensorsSubHal* sensorsHalGetSubHal(uint32_t* version) {
    static MtkSensorsSubHal subHal;
    *version = SUB_HAL_2_0_VERSION;
    return &subHal;
}
