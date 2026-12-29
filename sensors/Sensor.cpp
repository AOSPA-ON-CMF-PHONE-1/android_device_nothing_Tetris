/*
 * Copyright (C) 2019 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

#include "Sensor.h"

#include <hardware/sensors.h>
#include <log/log.h>
#include <utils/SystemClock.h>

#include <algorithm>
#include <cerrno>
#include <cmath>
#include <cstring>
#include <sys/ioctl.h>

namespace {

static bool readBool(int fd) {
    char c;
    int rc;

    rc = lseek(fd, 0, SEEK_SET);
    if (rc) {
        ALOGE("failed to seek fd, err: %d", rc);
        return false;
    }

    rc = read(fd, &c, sizeof(char));
    if (rc != 1) {
        ALOGE("failed to read bool from fd, err: %d", rc);
        return false;
    }

    return c != '0';
}

static bool readFpState(int fd, int& screenX, int& screenY) {
    char buffer[512];
    int state = 0;
    int rc;

    rc = lseek(fd, 0, SEEK_SET);
    if (rc) {
        ALOGE("failed to seek: %d", rc);
        return false;
    }

    rc = read(fd, buffer, sizeof(buffer) - 1);
    if (rc < 0) {
        ALOGE("failed to read state: %d", rc);
        return false;
    }
    buffer[rc] = '\0';

    rc = sscanf(buffer, "%d,%d,%d", &screenX, &screenY, &state);
    if (rc < 0) {
        ALOGE("failed to parse fp state: %d", rc);
        return false;
    }

    return state > 0;
}

static const std::vector<const char*> kFodPaths = {
    "/sys/devices/platform/soc/11c22000.i2c/i2c-2/2-0038/fts_gesture_fod_pressed",
    "/sys/bus/i2c/devices/2-0038/fts_gesture_fod_pressed",
};

static const std::vector<const char*> kSingleTapPaths = {
    "/sys/devices/platform/soc/11c22000.i2c/i2c-2/2-0038/fts_gesture_single_tap_pressed",
    "/sys/bus/i2c/devices/2-0038/fts_gesture_single_tap_pressed",
};

static int openSysfsNode(const std::vector<const char*>& paths) {
    for (const char* path : paths) {
        int fd = open(path, O_RDONLY | O_CLOEXEC);
        if (fd >= 0) {
            ALOGI("Opened sysfs node %s (fd=%d)", path, fd);
            return fd;
        }
    }
    return -1;
}

// A full nonblocking pipe is already readable, so another byte is unnecessary.
// Never block activate()/stop() while holding the mutex needed by the poll thread.
static void wakePoll(int fd) {
    if (fd < 0) return;
    const char byte = '1';
    ssize_t rc;
    do {
        rc = write(fd, &byte, sizeof(byte));
    } while (rc < 0 && errno == EINTR);
    if (rc < 0 && errno != EAGAIN && errno != EWOULDBLOCK) {
        ALOGE("failed to interrupt sensor poll, errno: %d", errno);
    }
}

static void drainPollWake(int fd) {
    char bytes[64];
    ssize_t rc;
    do {
        rc = read(fd, bytes, sizeof(bytes));
    } while (rc > 0 || (rc < 0 && errno == EINTR));
}

// MediaTek hf_manager kernel ABI (drivers/misc/mediatek/sensor/2.0/core/hf_sensor_{io,type}.h).
static constexpr const char* kHfManagerPath = "/dev/hf_manager";
static constexpr uint8_t kHfSensorDisable = 0;
static constexpr uint8_t kHfSensorEnable = 1;
static constexpr uint8_t kHfDataAction = 0;

static constexpr uint8_t kHfTypeWakeGesture = 23;     // SCP tilt_gesture
static constexpr uint8_t kHfTypePickUpGesture = 25;   // Standard MTK pick_up_gesture
static constexpr uint8_t kHfTypeScreenUpward = 85;    // Nothing SCP screen_upward

struct HfManagerBatch {
    int64_t delay;
    int64_t latency;
} __attribute__((packed, aligned(4)));

struct HfManagerCmd {
    uint8_t sensor_type;
    uint8_t action : 4;
    uint8_t down_sample : 1;
    uint8_t length;
    uint8_t padding[1];
    int8_t data[48] __attribute__((aligned(4)));
} __attribute__((packed, aligned(4)));

struct HfManagerEvent {
    int64_t timestamp;
    uint8_t sensor_type;
    uint8_t accuracy;
    uint8_t action;
    uint8_t padding[1];
    int32_t word[16];
} __attribute__((packed, aligned(4)));

struct HfIoctlPacket {
    uint8_t sensor_type;
    uint8_t padding[3];
    union {
        bool status;
        int8_t byte[64];
    };
} __attribute__((packed, aligned(4)));

static_assert(sizeof(HfManagerBatch) == 16, "HfManagerBatch ABI mismatch");
static_assert(sizeof(HfManagerCmd) == 52, "HfManagerCmd ABI mismatch");
static_assert(sizeof(HfManagerEvent) == 76, "HfManagerEvent ABI mismatch");
static_assert(sizeof(HfIoctlPacket) == 68, "HfIoctlPacket ABI mismatch");

#define HF_MANAGER_REQUEST_REGISTER_STATUS _IOWR('a', 1, HfIoctlPacket)

static bool hfIsSensorRegistered(int fd, uint8_t sensorType) {
    HfIoctlPacket pkt{};
    pkt.sensor_type = sensorType;
    if (ioctl(fd, HF_MANAGER_REQUEST_REGISTER_STATUS, &pkt) < 0) {
        return false;
    }
    return pkt.status;
}

static bool hfControlSensor(int fd, uint8_t sensorType, bool enable) {
    HfManagerCmd cmd{};
    cmd.sensor_type = sensorType;
    cmd.action = enable ? kHfSensorEnable : kHfSensorDisable;
    if (enable) {
        HfManagerBatch batch{};
        batch.delay = 200LL * 1000LL * 1000LL;  // 200ms nominal; wakeup SCP triggers immediately
        batch.latency = 0;
        cmd.length = sizeof(batch);
        std::memcpy(cmd.data, &batch, sizeof(batch));
    }
    ssize_t rc;
    do {
        rc = write(fd, &cmd, sizeof(cmd));
    } while (rc < 0 && errno == EINTR);
    return rc >= 0;
}

}  // anonymous namespace

namespace android {
namespace hardware {
namespace sensors {
namespace V2_1 {
namespace subhal {
namespace implementation {

using ::android::hardware::sensors::V1_0::MetaDataEventType;
using ::android::hardware::sensors::V1_0::OperationMode;
using ::android::hardware::sensors::V1_0::Result;
using ::android::hardware::sensors::V1_0::SensorFlagBits;
using ::android::hardware::sensors::V1_0::SensorStatus;
using ::android::hardware::sensors::V2_1::Event;
using ::android::hardware::sensors::V2_1::SensorInfo;
using ::android::hardware::sensors::V2_1::SensorType;

Sensor::Sensor(int32_t sensorHandle, ISensorsEventCallback* callback)
    : mIsEnabled(false),
      mSamplingPeriodNs(0),
      mLastSampleTimeNs(0),
      mCallback(callback),
      mMode(OperationMode::NORMAL) {
    mSensorInfo.sensorHandle = sensorHandle;
    mSensorInfo.vendor = "The LineageOS Project";
    mSensorInfo.version = 1;
    constexpr float kDefaultMaxDelayUs = 1000 * 1000;
    mSensorInfo.maxDelay = kDefaultMaxDelayUs;
    mSensorInfo.fifoReservedEventCount = 0;
    mSensorInfo.fifoMaxEventCount = 0;
    mSensorInfo.requiredPermission = "";
    mSensorInfo.flags = 0;
}

void Sensor::start() {
    std::lock_guard<std::mutex> lock(mRunMutex);
    if (!mStopThread && !mRunThread.joinable()) {
        mRunThread = std::thread(startThread, this);
    }
}

Sensor::~Sensor() {
    stop();
}

void Sensor::stop() {
    // Ensure that lock is unlocked before calling mRunThread.join() or a
    // deadlock will occur.
    {
        std::unique_lock<std::mutex> lock(mRunMutex);
        mStopThread = true;
        mIsEnabled = false;
        mWaitCV.notify_all();
    }
    interruptPoll();
    if (mRunThread.joinable()) mRunThread.join();
}

const SensorInfo& Sensor::getSensorInfo() const {
    return mSensorInfo;
}

void Sensor::batch(int32_t samplingPeriodNs) {
    samplingPeriodNs =
            std::clamp(samplingPeriodNs, mSensorInfo.minDelay * 1000, mSensorInfo.maxDelay * 1000);

    if (mSamplingPeriodNs != samplingPeriodNs) {
        mSamplingPeriodNs = samplingPeriodNs;
        // Wake up the 'run' thread to check if a new event should be generated now
        mWaitCV.notify_all();
    }
}

void Sensor::activate(bool enable) {
    std::lock_guard<std::mutex> lock(mRunMutex);
    if (mIsEnabled != enable) {
        mIsEnabled = enable;
        mWaitCV.notify_all();
    }
}

Result Sensor::flush() {
    // Only generate a flush complete event if the sensor is enabled and if the sensor is not a
    // one-shot sensor.
    if (!mIsEnabled) {
        return Result::BAD_VALUE;
    }

    // Note: If a sensor supports batching, write all of the currently batched events for the sensor
    // to the Event FMQ prior to writing the flush complete event.
    Event ev{};
    ev.sensorHandle = mSensorInfo.sensorHandle;
    ev.sensorType = SensorType::META_DATA;
    ev.u.meta.what = MetaDataEventType::META_DATA_FLUSH_COMPLETE;
    std::vector<Event> evs{ev};
    mCallback->postEvents(evs, isWakeUpSensor());

    return Result::OK;
}

void Sensor::startThread(Sensor* sensor) {
    sensor->run();
}

void Sensor::run() {
    std::unique_lock<std::mutex> runLock(mRunMutex);
    constexpr int64_t kNanosecondsInSeconds = 1000 * 1000 * 1000;

    while (!mStopThread) {
        if (!mIsEnabled || mMode == OperationMode::DATA_INJECTION) {
            mWaitCV.wait(runLock, [&] {
                return ((mIsEnabled && mMode == OperationMode::NORMAL) || mStopThread);
            });
        } else {
            timespec curTime;
            clock_gettime(CLOCK_REALTIME, &curTime);
            int64_t now = (curTime.tv_sec * kNanosecondsInSeconds) + curTime.tv_nsec;
            int64_t nextSampleTime = mLastSampleTimeNs + mSamplingPeriodNs;

            if (now >= nextSampleTime) {
                mLastSampleTimeNs = now;
                nextSampleTime = mLastSampleTimeNs + mSamplingPeriodNs;
                mCallback->postEvents(readEvents(), isWakeUpSensor());
            }

            mWaitCV.wait_for(runLock, std::chrono::nanoseconds(nextSampleTime - now));
        }
    }
}

bool Sensor::isWakeUpSensor() {
    return mSensorInfo.flags & static_cast<uint32_t>(SensorFlagBits::WAKE_UP);
}

std::vector<Event> Sensor::readEvents() {
    std::vector<Event> events;
    Event event{};
    event.sensorHandle = mSensorInfo.sensorHandle;
    event.sensorType = mSensorInfo.type;
    event.timestamp = ::android::elapsedRealtimeNano();
    event.u.vec3.x = 0;
    event.u.vec3.y = 0;
    event.u.vec3.z = 0;
    event.u.vec3.status = SensorStatus::ACCURACY_HIGH;
    events.push_back(event);
    return events;
}

void Sensor::setOperationMode(OperationMode mode) {
    std::lock_guard<std::mutex> lock(mRunMutex);
    if (mMode != mode) {
        mMode = mode;
        mWaitCV.notify_all();
    }
}

bool Sensor::supportsDataInjection() const {
    return mSensorInfo.flags & static_cast<uint32_t>(SensorFlagBits::DATA_INJECTION);
}

Result Sensor::injectEvent(const Event& event) {
    Result result = Result::OK;
    if (event.sensorType == SensorType::ADDITIONAL_INFO) {
        // When in OperationMode::NORMAL, SensorType::ADDITIONAL_INFO is used to push operation
        // environment data into the device.
    } else if (!supportsDataInjection()) {
        result = Result::INVALID_OPERATION;
    } else if (mMode == OperationMode::DATA_INJECTION) {
        mCallback->postEvents(std::vector<Event>{event}, isWakeUpSensor());
    } else {
        result = Result::BAD_VALUE;
    }
    return result;
}

OneShotSensor::OneShotSensor(int32_t sensorHandle, ISensorsEventCallback* callback)
    : Sensor(sensorHandle, callback) {
    mSensorInfo.minDelay = -1;
    mSensorInfo.maxDelay = 0;
    mSensorInfo.flags |= SensorFlagBits::ONE_SHOT_MODE;
}

UdfpsSensor::UdfpsSensor(int32_t sensorHandle, ISensorsEventCallback* callback)
    : OneShotSensor(sensorHandle, callback), mPollFd(-1), mScreenX(0), mScreenY(0) {
    mSensorInfo.name = "UDFPS Sensor";
    mSensorInfo.type =
            static_cast<SensorType>(static_cast<int32_t>(SensorType::DEVICE_PRIVATE_BASE) + 1);
    mSensorInfo.typeAsString = "org.lineageos.sensor.udfps";
    mSensorInfo.maxRange = 2048.0f;
    mSensorInfo.resolution = 1.0f;
    mSensorInfo.power = 0;
    mSensorInfo.flags |= SensorFlagBits::WAKE_UP;

    int rc = pipe2(mWaitPipeFd, O_CLOEXEC | O_NONBLOCK);
    if (rc < 0) {
        mWaitPipeFd[0] = -1;
        mWaitPipeFd[1] = -1;
        ALOGE("failed to open wait pipe: %d", rc);
        mStopThread = true;
        return;
    }

    mPollFd = openSysfsNode(kFodPaths);
    if (mPollFd < 0) {
        ALOGW("UdfpsSensor: poll fd not yet available at init, will retry when activated");
    }

    mPolls[0] = {
            .fd = mWaitPipeFd[0],
            .events = POLLIN,
    };

    mPolls[1] = {
            .fd = mPollFd,
            .events = POLLERR | POLLPRI,
    };
}

UdfpsSensor::~UdfpsSensor() {
    stop();
    if (mPollFd >= 0) close(mPollFd);
    if (mWaitPipeFd[0] >= 0) close(mWaitPipeFd[0]);
    if (mWaitPipeFd[1] >= 0) close(mWaitPipeFd[1]);
}

void UdfpsSensor::activate(bool enable) {
    std::lock_guard<std::mutex> lock(mRunMutex);

    if (mIsEnabled != enable) {
        mIsEnabled = enable;

        if (mIsEnabled && mPollFd < 0) {
            mPollFd = openSysfsNode(kFodPaths);
            if (mPollFd >= 0) {
                mPolls[1].fd = mPollFd;
                mPolls[1].events = POLLERR | POLLPRI;
            }
        }

        interruptPoll();
        mWaitCV.notify_all();
    }
}

void UdfpsSensor::setOperationMode(OperationMode mode) {
    Sensor::setOperationMode(mode);
    interruptPoll();
}

void UdfpsSensor::run() {
    std::unique_lock<std::mutex> runLock(mRunMutex);

    while (!mStopThread) {
        if (!mIsEnabled || mMode == OperationMode::DATA_INJECTION) {
            mWaitCV.wait(runLock, [&] {
                return ((mIsEnabled && mMode == OperationMode::NORMAL) || mStopThread);
            });
        } else {
            if (mPollFd < 0) {
                mPollFd = openSysfsNode(kFodPaths);
                if (mPollFd >= 0) {
                    mPolls[1].fd = mPollFd;
                    mPolls[1].events = POLLERR | POLLPRI;
                } else {
                    ALOGE("UdfpsSensor: poll fd not available, waiting before retry...");
                    mWaitCV.wait_for(runLock, std::chrono::milliseconds(500), [&] {
                        return mStopThread || !mIsEnabled;
                    });
                    continue;
                }
            }

            // Cannot hold lock while polling.
            runLock.unlock();
            int rc = poll(mPolls, 2, -1);
            runLock.lock();

            if (rc < 0) {
                if (errno == EINTR) {
                    continue;
                }
                ALOGE("failed to poll: %d, errno: %d", rc, errno);
                std::this_thread::sleep_for(std::chrono::milliseconds(100));
                continue;
            }

            if (mPolls[0].revents & POLLIN) drainPollWake(mWaitPipeFd[0]);
            if (mStopThread || !mIsEnabled || mMode != OperationMode::NORMAL) continue;

            if ((mPolls[1].revents & (POLLERR | POLLPRI)) && readFpState(mPollFd, mScreenX, mScreenY)) {
                mIsEnabled = false;
                mCallback->postEvents(readEvents(), isWakeUpSensor());
            }
        }
    }
}

std::vector<Event> UdfpsSensor::readEvents() {
    std::vector<Event> events;
    Event event{};
    event.sensorHandle = mSensorInfo.sensorHandle;
    event.sensorType = mSensorInfo.type;
    event.timestamp = ::android::elapsedRealtimeNano();
    event.u.data[0] = mScreenX;
    event.u.data[1] = mScreenY;
    events.push_back(event);
    return events;
}

void UdfpsSensor::interruptPoll() {
    wakePoll(mWaitPipeFd[1]);
}

SingleTapSensor::SingleTapSensor(int32_t sensorHandle, ISensorsEventCallback* callback)
    : OneShotSensor(sensorHandle, callback), mPollFd(-1) {
    mSensorInfo.name = "Single Tap Sensor";
    mSensorInfo.type =
            static_cast<SensorType>(static_cast<int32_t>(SensorType::DEVICE_PRIVATE_BASE) + 2);
    mSensorInfo.typeAsString = "org.penguin.sensor.single_tap";
    mSensorInfo.maxRange = 2048.0f;
    mSensorInfo.resolution = 1.0f;
    mSensorInfo.power = 0;
    mSensorInfo.flags |= SensorFlagBits::WAKE_UP;

    int rc = pipe2(mWaitPipeFd, O_CLOEXEC | O_NONBLOCK);
    if (rc < 0) {
        mWaitPipeFd[0] = -1;
        mWaitPipeFd[1] = -1;
        ALOGE("failed to open wait pipe: %d", rc);
        mStopThread = true;
        return;
    }

    mPollFd = openSysfsNode(kSingleTapPaths);
    if (mPollFd < 0) {
        ALOGW("SingleTapSensor: poll fd not yet available at init, will retry when activated");
    }

    mPolls[0] = {
            .fd = mWaitPipeFd[0],
            .events = POLLIN,
    };

    mPolls[1] = {
            .fd = mPollFd,
            .events = POLLERR | POLLPRI,
    };
}

SingleTapSensor::~SingleTapSensor() {
    stop();
    if (mPollFd >= 0) close(mPollFd);
    if (mWaitPipeFd[0] >= 0) close(mWaitPipeFd[0]);
    if (mWaitPipeFd[1] >= 0) close(mWaitPipeFd[1]);
}

void SingleTapSensor::activate(bool enable) {
    std::lock_guard<std::mutex> lock(mRunMutex);

    if (mIsEnabled != enable) {
        mIsEnabled = enable;

        if (mIsEnabled) {
            if (mPollFd < 0) {
                mPollFd = openSysfsNode(kSingleTapPaths);
                if (mPollFd >= 0) {
                    mPolls[1].fd = mPollFd;
                    mPolls[1].events = POLLERR | POLLPRI;
                }
            }

            // Drain any stale POLLPRI left by a prior tap while disabled (focaltech_tp.ko
            // never clears single_tap_pressed back to 0 after the first tap).
            if (mPollFd >= 0) {
                struct pollfd drainFd = {
                        .fd = mPollFd,
                        .events = POLLERR | POLLPRI,
                        .revents = 0,
                };
                if (poll(&drainFd, 1, 0) > 0 && (drainFd.revents & (POLLERR | POLLPRI))) {
                    (void)readBool(mPollFd);
                }
            }

            // Best-effort enable FT3519 gesture mode if still awake.
            int modeFd = open("/proc/touchpanel/gesture_mode", O_WRONLY | O_CLOEXEC);
            if (modeFd >= 0) {
                (void)write(modeFd, "1", 1);
                close(modeFd);
            }
        }

        interruptPoll();
        mWaitCV.notify_all();
    }
}

void SingleTapSensor::setOperationMode(OperationMode mode) {
    Sensor::setOperationMode(mode);
    interruptPoll();
}

void SingleTapSensor::run() {
    std::unique_lock<std::mutex> runLock(mRunMutex);

    while (!mStopThread) {
        if (!mIsEnabled || mMode == OperationMode::DATA_INJECTION) {
            mWaitCV.wait(runLock, [&] {
                return ((mIsEnabled && mMode == OperationMode::NORMAL) || mStopThread);
            });
        } else {
            if (mPollFd < 0) {
                mPollFd = openSysfsNode(kSingleTapPaths);
                if (mPollFd >= 0) {
                    (void)readBool(mPollFd);
                    mPolls[1].fd = mPollFd;
                    mPolls[1].events = POLLERR | POLLPRI;
                } else {
                    ALOGE("SingleTapSensor: poll fd not available, waiting before retry...");
                    mWaitCV.wait_for(runLock, std::chrono::milliseconds(500), [&] {
                        return mStopThread || !mIsEnabled;
                    });
                    continue;
                }
            }

            // Cannot hold lock while polling.
            runLock.unlock();
            int rc = poll(mPolls, 2, -1);
            runLock.lock();

            if (rc < 0) {
                if (errno == EINTR) {
                    continue;
                }
                ALOGE("failed to poll: %d, errno: %d", rc, errno);
                std::this_thread::sleep_for(std::chrono::milliseconds(100));
                continue;
            }

            if (mPolls[0].revents & POLLIN) drainPollWake(mWaitPipeFd[0]);
            if (mStopThread || !mIsEnabled || mMode != OperationMode::NORMAL) continue;

            if ((mPolls[1].revents & (POLLERR | POLLPRI)) && readBool(mPollFd)) {
                mIsEnabled = false;
                mCallback->postEvents(readEvents(), isWakeUpSensor());
            }
        }
    }
}

std::vector<Event> SingleTapSensor::readEvents() {
    std::vector<Event> events;
    Event event{};
    event.sensorHandle = mSensorInfo.sensorHandle;
    event.sensorType = mSensorInfo.type;
    event.timestamp = ::android::elapsedRealtimeNano();
    events.push_back(event);
    return events;
}

void SingleTapSensor::interruptPoll() {
    wakePoll(mWaitPipeFd[1]);
}

PickupSensor::PickupSensor(int32_t sensorHandle, ISensorsEventCallback* callback)
    : OneShotSensor(sensorHandle, callback) {
    mSensorInfo.name = "Pick Up Gesture Sensor";
    mSensorInfo.vendor = "Paranoid Android";
    mSensorInfo.type = SensorType::PICK_UP_GESTURE;
    mSensorInfo.typeAsString = SENSOR_STRING_TYPE_PICK_UP_GESTURE;
    mSensorInfo.maxRange = 1.0f;
    mSensorInfo.resolution = 1.0f;
    mSensorInfo.power = 0.1f;
    mSensorInfo.maxDelay = 0;
    mSensorInfo.flags |= SensorFlagBits::WAKE_UP;

    int rc = pipe2(mWaitPipeFd, O_CLOEXEC | O_NONBLOCK);
    if (rc < 0) {
        mWaitPipeFd[0] = -1;
        mWaitPipeFd[1] = -1;
        ALOGE("PickupSensor: failed to open wait pipe: %d", rc);
        mStopThread = true;
        return;
    }

    mPolls[0] = {
            .fd = mWaitPipeFd[0],
            .events = POLLIN,
    };

    mPolls[1] = {
            .fd = -1,
            .events = POLLIN,
    };
}

PickupSensor::~PickupSensor() {
    stop();
    if (mHfFd >= 0) close(mHfFd);
    if (mWaitPipeFd[0] >= 0) close(mWaitPipeFd[0]);
    if (mWaitPipeFd[1] >= 0) close(mWaitPipeFd[1]);
}

void PickupSensor::activate(bool enable) {
    std::lock_guard<std::mutex> lock(mRunMutex);

    if (mIsEnabled != enable) {
        mIsEnabled = enable;
        interruptPoll();
        mWaitCV.notify_all();
    }
}

void PickupSensor::setOperationMode(OperationMode mode) {
    Sensor::setOperationMode(mode);
    interruptPoll();
}

void PickupSensor::drainHfEventsLocked() {
    if (mHfFd < 0) return;
    HfManagerEvent scratch[8];
    ssize_t rc;
    do {
        rc = read(mHfFd, scratch, sizeof(scratch));
    } while (rc > 0 || (rc < 0 && errno == EINTR));
}

bool PickupSensor::openAndEnableHfLocked() {
    if (mHfFd < 0) {
        mHfFd = open(kHfManagerPath, O_RDWR | O_CLOEXEC | O_NONBLOCK);
        if (mHfFd < 0) {
            return false;
        }
        mPolls[1].fd = mHfFd;
        mPolls[1].events = POLLIN;
    }

    if (!mEnabledHfTypes.empty()) {
        return true;
    }

    drainHfEventsLocked();
    mWasUpward = false;

    static constexpr uint8_t kCandidates[] = {
            kHfTypeScreenUpward,
            kHfTypeWakeGesture,
            kHfTypePickUpGesture,
    };
    for (uint8_t type : kCandidates) {
        if (!hfIsSensorRegistered(mHfFd, type)) {
            continue;
        }
        if (hfControlSensor(mHfFd, type, true)) {
            mEnabledHfTypes.push_back(type);
            ALOGI("PickupSensor: enabled SCP hf_manager sensor type %u", type);
        } else {
            ALOGW("PickupSensor: failed to enable SCP hf_manager sensor type %u (errno=%d)",
                  type, errno);
        }
    }

    return !mEnabledHfTypes.empty();
}

void PickupSensor::disableHfLocked() {
    if (mHfFd >= 0 && !mEnabledHfTypes.empty()) {
        for (uint8_t type : mEnabledHfTypes) {
            hfControlSensor(mHfFd, type, false);
        }
    }
    mEnabledHfTypes.clear();
    mWasUpward = false;
    drainHfEventsLocked();
}

void PickupSensor::run() {
    std::unique_lock<std::mutex> runLock(mRunMutex);

    while (!mStopThread) {
        if (!mIsEnabled || mMode == OperationMode::DATA_INJECTION) {
            disableHfLocked();
            mWaitCV.wait(runLock, [&] {
                return ((mIsEnabled && mMode == OperationMode::NORMAL) || mStopThread);
            });
            continue;
        }

        if (!openAndEnableHfLocked()) {
            ALOGW("PickupSensor: /dev/hf_manager pickup sensor not ready yet, retrying...");
            mWaitCV.wait_for(runLock, std::chrono::milliseconds(500), [&] {
                return mStopThread || !mIsEnabled || mMode != OperationMode::NORMAL;
            });
            continue;
        }

        // Cannot hold lock while polling.
        runLock.unlock();
        int rc = poll(mPolls, 2, -1);
        runLock.lock();

        if (rc < 0) {
            if (errno == EINTR) {
                continue;
            }
            ALOGE("PickupSensor: poll failed: %d, errno: %d", rc, errno);
            std::this_thread::sleep_for(std::chrono::milliseconds(100));
            continue;
        }

        if (mPolls[0].revents & POLLIN) drainPollWake(mWaitPipeFd[0]);
        if (mStopThread || !mIsEnabled || mMode != OperationMode::NORMAL) {
            disableHfLocked();
            continue;
        }

        if (mPolls[1].revents & (POLLERR | POLLHUP | POLLNVAL)) {
            ALOGW("PickupSensor: /dev/hf_manager poll error (revents=0x%x), reopening",
                  mPolls[1].revents);
            disableHfLocked();
            close(mHfFd);
            mHfFd = -1;
            mPolls[1].fd = -1;
            continue;
        }

        if (mPolls[1].revents & POLLIN) {
            bool triggered = false;
            HfManagerEvent events[8];
            while (true) {
                ssize_t n = read(mHfFd, events, sizeof(events));
                if (n < 0) {
                    if (errno == EINTR) continue;
                    break;
                }
                if (n == 0) break;

                size_t count = static_cast<size_t>(n) / sizeof(HfManagerEvent);
                for (size_t i = 0; i < count; ++i) {
                    const HfManagerEvent& ev = events[i];
                    if (ev.action != kHfDataAction) continue;

                    if (ev.sensor_type == kHfTypeScreenUpward) {
                        if (ev.word[0] == 1) {
                            mWasUpward = true;
                        } else if (ev.word[0] == 0 && mWasUpward) {
                            mWasUpward = false;
                            triggered = true;
                        }
                    } else if (ev.sensor_type == kHfTypeWakeGesture ||
                               ev.sensor_type == kHfTypePickUpGesture) {
                        if (ev.word[0] != 0) {
                            triggered = true;
                        }
                    }
                }
                if (triggered) break;
            }

            if (triggered) {
                mIsEnabled = false;
                disableHfLocked();
                mCallback->postEvents(readEvents(), isWakeUpSensor());
            }
        }
    }

    disableHfLocked();
}

std::vector<Event> PickupSensor::readEvents() {
    std::vector<Event> events;
    Event event{};
    event.sensorHandle = mSensorInfo.sensorHandle;
    event.sensorType = mSensorInfo.type;
    event.timestamp = ::android::elapsedRealtimeNano();
    event.u.scalar = 1.0f;
    events.push_back(event);
    return events;
}

void PickupSensor::interruptPoll() {
    wakePoll(mWaitPipeFd[1]);
}

}  // namespace implementation
}  // namespace subhal
}  // namespace V2_1
}  // namespace sensors
}  // namespace hardware
}  // namespace android
