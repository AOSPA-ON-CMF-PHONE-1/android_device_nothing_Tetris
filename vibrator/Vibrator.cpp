/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

#include "Vibrator.h"

#include <cutils/properties.h>
#include <inttypes.h>
#include <log/log.h>

#include <algorithm>
#include <chrono>
#include <cmath>
#include <thread>

#include "aac_vibra_function.h"

namespace {

// libaacvibrator maps strength < 70 to level 0, 70..89 to level 1, and >= 90 to level 2 (max).
constexpr int32_t kRichtapStrengthLight = 75;
constexpr int32_t kRichtapStrengthMedium = 95;
constexpr int32_t kRichtapStrengthStrong = 100;

constexpr uint8_t kMinActuatorGain = 96;
constexpr uint8_t kMaxActuatorGain = 0xFF;
constexpr float kAmplitudeBoostGamma = 0.55f;

constexpr int32_t kDoubleClickGapMs = 35;
constexpr int32_t kCompositionDelayMaxMs = 1000;
constexpr int32_t kCompositionSizeMax = 16;

// Verified RichTap JND waveform IDs (0x3001..0x300B) from libaacvibrator.so
constexpr uint32_t kEffectIdThud = 12289;        // deepest bass thud
constexpr uint32_t kEffectIdSlowRise = 12290;    // deep resonant rise
constexpr uint32_t kEffectIdHeavyClick = 12291;  // heavy punchy click
constexpr uint32_t kEffectIdQuickRise = 12292;   // crisp rising impulse
constexpr uint32_t kEffectIdPop = 12293;         // snappy elastic pop
constexpr uint32_t kEffectIdSpin = 12294;        // textured spin pulse
constexpr uint32_t kEffectIdClick = 12295;       // sharp tactile click
constexpr uint32_t kEffectIdTick = 12296;        // crisp high tick
constexpr uint32_t kEffectIdTextureTick = 12297; // ultra-fine scroll/detent tick

enum vibrationMode {
    MODE_NONE,
    MODE_TIMEOUT,
    MODE_PREBAKED,
    MODE_STREAM,
};

vibrationMode sLastMode = MODE_NONE;

}  // namespace

namespace aidl {
namespace android {
namespace hardware {
namespace vibrator {

Vibrator::Vibrator() {
    uint32_t deviceType = 0;

    int32_t ret = aac_vibra_init(&deviceType);
    if (ret) {
        ALOGE("AAC init failed: %d\n", ret);
        return;
    }

    aac_vibra_looper_start();

    // Drive hardware gain and dynamic scale to 100% from boot.
    aac_vibra_setAmplitude(kMaxActuatorGain);
    aac_vibra_dynamic_scale(kMaxActuatorGain);
    mFullGainSet.store(true, std::memory_order_relaxed);

    int f0 = aac_vibra_getF0(0);
    if (f0 >= 100 && f0 <= 300) {
        mResonantFreqHz = static_cast<float>(f0);
    }

    ALOGI("AAC init success: deviceType=%u, f0=%.1fHz\n", deviceType, mResonantFreqHz);
}

uint64_t Vibrator::nextOpGen() {
    uint64_t gen;
    {
        std::lock_guard<std::mutex> lock(mCancelMutex);
        gen = mOpGen.fetch_add(1, std::memory_order_acq_rel) + 1;
    }
    mCancelCv.notify_all();
    return gen;
}

bool Vibrator::sleepOrCancel(uint64_t gen, int32_t durationMs) {
    if (durationMs <= 0) {
        return mOpGen.load(std::memory_order_acquire) == gen;
    }
    std::unique_lock<std::mutex> lock(mCancelMutex);
    return !mCancelCv.wait_for(lock, std::chrono::milliseconds(durationMs),
                               [this, gen]() {
                                   return mOpGen.load(std::memory_order_acquire) != gen;
                               });
}

void Vibrator::ensureFullGain() {
    if (!mFullGainSet.load(std::memory_order_relaxed)) {
        aac_vibra_setAmplitude(kMaxActuatorGain);
        mFullGainSet.store(true, std::memory_order_relaxed);
    }
}

uint8_t Vibrator::amplitudeToGain(float amplitude) {
    float clamped = std::clamp(amplitude, 0.0f, 1.0f);
    if (clamped <= 0.0f) {
        return 0;
    }
    float boosted = std::pow(clamped, kAmplitudeBoostGamma);
    long gain = std::lround(boosted * static_cast<float>(kMaxActuatorGain));
    gain = std::clamp<long>(gain, kMinActuatorGain, kMaxActuatorGain);
    return static_cast<uint8_t>(gain);
}

int32_t Vibrator::getPrimitiveEffectId(CompositePrimitive primitive) {
    switch (primitive) {
        case CompositePrimitive::CLICK:
            return kEffectIdClick;
        case CompositePrimitive::THUD:
            return kEffectIdThud;
        case CompositePrimitive::SPIN:
            return kEffectIdSpin;
        case CompositePrimitive::QUICK_RISE:
            return kEffectIdQuickRise;
        case CompositePrimitive::SLOW_RISE:
            return kEffectIdSlowRise;
        case CompositePrimitive::QUICK_FALL:
            return kEffectIdHeavyClick;
        case CompositePrimitive::LIGHT_TICK:
            return kEffectIdTextureTick;
        case CompositePrimitive::LOW_TICK:
            return kEffectIdPop;
        default:
            return -1;
    }
}

ndk::ScopedAStatus Vibrator::getCapabilities(int32_t* _aidl_return) {
    *_aidl_return = IVibrator::CAP_ON_CALLBACK | IVibrator::CAP_PERFORM_CALLBACK |
                    IVibrator::CAP_AMPLITUDE_CONTROL | IVibrator::CAP_COMPOSE_EFFECTS |
                    IVibrator::CAP_GET_RESONANT_FREQUENCY;

    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Vibrator::off() {
    nextOpGen();

    bool ret = aac_vibra_looper_stopPerformHe();
    if (ret) {
        ALOGV("No HE effects to stop");
    }

    int offRet = aac_vibra_off();
    if (offRet) {
        ALOGE("AAC off failed: %d\n", offRet);
        return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_SERVICE_SPECIFIC));
    }

    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Vibrator::on(int32_t timeoutMs,
                                const std::shared_ptr<IVibratorCallback>& callback) {
    if (timeoutMs <= 0) {
        return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_ILLEGAL_ARGUMENT));
    }

    uint64_t gen = nextOpGen();

    if (sLastMode != MODE_STREAM) {
        ensureFullGain();
    }

    int32_t ret = aac_vibra_looper_on(static_cast<uint32_t>(timeoutMs));
    if (ret < 0) {
        ALOGE("AAC on failed: %d\n", ret);
        return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_SERVICE_SPECIFIC));
    }

    if (callback != nullptr) {
        std::thread([this, gen, ret, callback]() {
            if (sleepOrCancel(gen, ret)) {
                callback->onComplete();
            }
        }).detach();
    }

    sLastMode = MODE_TIMEOUT;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Vibrator::perform(Effect effect, EffectStrength es,
                                     const std::shared_ptr<IVibratorCallback>& callback,
                                     int32_t* _aidl_return) {
    uint32_t effectId;
    int32_t strength;

    switch (es) {
        case EffectStrength::LIGHT:
            strength = kRichtapStrengthLight;
            break;
        case EffectStrength::MEDIUM:
            strength = kRichtapStrengthMedium;
            break;
        case EffectStrength::STRONG:
            strength = kRichtapStrengthStrong;
            break;
        default:
            return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_UNSUPPORTED_OPERATION));
    }

    switch (effect) {
        case Effect::CLICK:
        case Effect::DOUBLE_CLICK:
            effectId = kEffectIdClick;
            break;
        case Effect::TICK:
            effectId = kEffectIdTick;
            break;
        case Effect::THUD:
            effectId = kEffectIdThud;
            break;
        case Effect::POP:
            effectId = kEffectIdPop;
            break;
        case Effect::HEAVY_CLICK:
            effectId = kEffectIdHeavyClick;
            break;
        case Effect::TEXTURE_TICK:
            effectId = kEffectIdTextureTick;
            break;
        default:
            return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_UNSUPPORTED_OPERATION));
    }

    uint64_t gen = nextOpGen();
    ensureFullGain();

    int32_t ret = aac_vibra_looper_prebaked_effect(effectId, strength);
    if (ret < 0) {
        ALOGE("AAC perform failed: %d\n", ret);
        return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_SERVICE_SPECIFIC));
    }

    int32_t totalDurationMs = ret;
    if (effect == Effect::DOUBLE_CLICK) {
        totalDurationMs = ret + kDoubleClickGapMs + ret;
        std::thread([this, gen, ret, effectId, strength, callback]() {
            if (!sleepOrCancel(gen, ret + kDoubleClickGapMs)) {
                return;
            }
            int32_t secondRet = aac_vibra_looper_prebaked_effect(effectId, strength);
            if (callback != nullptr && sleepOrCancel(gen, secondRet > 0 ? secondRet : ret)) {
                callback->onComplete();
            }
        }).detach();
    } else if (callback != nullptr) {
        std::thread([this, gen, ret, callback]() {
            if (sleepOrCancel(gen, ret)) {
                callback->onComplete();
            }
        }).detach();
    }

    *_aidl_return = totalDurationMs;

    sLastMode = MODE_PREBAKED;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Vibrator::getSupportedEffects(std::vector<Effect>* _aidl_return) {
    *_aidl_return = {Effect::CLICK, Effect::DOUBLE_CLICK, Effect::TICK,
                     Effect::THUD,  Effect::POP,          Effect::HEAVY_CLICK,
                     Effect::TEXTURE_TICK};

    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Vibrator::setAmplitude(float amplitude) {
    if (amplitude <= 0.0f || amplitude > 1.0f || std::isnan(amplitude)) {
        return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_ILLEGAL_ARGUMENT));
    }

    uint8_t gain = amplitudeToGain(amplitude);
    int32_t ret = aac_vibra_setAmplitude(gain);
    if (ret) {
        ALOGE("AAC set amplitude failed: %d\n", ret);
        return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_SERVICE_SPECIFIC));
    }

    mFullGainSet.store(gain == kMaxActuatorGain, std::memory_order_relaxed);
    sLastMode = MODE_STREAM;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Vibrator::setExternalControl(bool enabled __unused) {
    return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_UNSUPPORTED_OPERATION));
}

ndk::ScopedAStatus Vibrator::getCompositionDelayMax(int32_t* maxDelayMs) {
    *maxDelayMs = kCompositionDelayMaxMs;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Vibrator::getCompositionSizeMax(int32_t* maxSize) {
    *maxSize = kCompositionSizeMax;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Vibrator::getSupportedPrimitives(std::vector<CompositePrimitive>* supported) {
    *supported = {
        CompositePrimitive::CLICK,
        CompositePrimitive::THUD,
        CompositePrimitive::SPIN,
        CompositePrimitive::QUICK_RISE,
        CompositePrimitive::SLOW_RISE,
        CompositePrimitive::QUICK_FALL,
        CompositePrimitive::LIGHT_TICK,
        CompositePrimitive::LOW_TICK,
    };
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Vibrator::getPrimitiveDuration(CompositePrimitive primitive,
                                                  int32_t* durationMs) {
    switch (primitive) {
        case CompositePrimitive::NOOP:
            *durationMs = 0;
            return ndk::ScopedAStatus::ok();
        case CompositePrimitive::LIGHT_TICK:
            *durationMs = 10;
            return ndk::ScopedAStatus::ok();
        case CompositePrimitive::CLICK:
        case CompositePrimitive::LOW_TICK:
            *durationMs = 15;
            return ndk::ScopedAStatus::ok();
        case CompositePrimitive::THUD:
        case CompositePrimitive::SPIN:
        case CompositePrimitive::QUICK_FALL:
            *durationMs = 25;
            return ndk::ScopedAStatus::ok();
        case CompositePrimitive::QUICK_RISE:
            *durationMs = 30;
            return ndk::ScopedAStatus::ok();
        case CompositePrimitive::SLOW_RISE:
            *durationMs = 45;
            return ndk::ScopedAStatus::ok();
        default:
            return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_UNSUPPORTED_OPERATION));
    }
}

ndk::ScopedAStatus Vibrator::compose(const std::vector<CompositeEffect>& composite,
                                     const std::shared_ptr<IVibratorCallback>& callback) {
    if (composite.size() > kCompositionSizeMax) {
        return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_ILLEGAL_ARGUMENT));
    }

    for (const auto& entry : composite) {
        if (entry.delayMs < 0 || entry.delayMs > kCompositionDelayMaxMs) {
            return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_ILLEGAL_ARGUMENT));
        }
        if (entry.scale < 0.0f || entry.scale > 1.0f || std::isnan(entry.scale)) {
            return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_ILLEGAL_ARGUMENT));
        }
        if (entry.primitive != CompositePrimitive::NOOP &&
            getPrimitiveEffectId(entry.primitive) < 0) {
            return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_UNSUPPORTED_OPERATION));
        }
    }

    uint64_t gen = nextOpGen();
    sLastMode = MODE_PREBAKED;

    std::thread([this, gen, composite, callback]() {
        for (const auto& entry : composite) {
            if (entry.delayMs > 0 && !sleepOrCancel(gen, entry.delayMs)) {
                return;
            }
            if (entry.primitive == CompositePrimitive::NOOP || entry.scale <= 0.0f) {
                continue;
            }

            int32_t effectId = getPrimitiveEffectId(entry.primitive);
            if (effectId < 0) {
                continue;
            }

            uint8_t gain = amplitudeToGain(entry.scale);
            aac_vibra_setAmplitude(gain);
            mFullGainSet.store(gain == kMaxActuatorGain, std::memory_order_relaxed);

            int32_t strength =
                entry.scale >= 0.35f ? kRichtapStrengthStrong : kRichtapStrengthLight;
            int32_t durMs = aac_vibra_looper_prebaked_effect(static_cast<uint32_t>(effectId),
                                                             strength);
            if (durMs > 0 && !sleepOrCancel(gen, durMs)) {
                return;
            }
        }

        ensureFullGain();
        if (callback != nullptr) {
            callback->onComplete();
        }
    }).detach();

    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Vibrator::getSupportedAlwaysOnEffects(std::vector<Effect>* _aidl_return __unused) {
    return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_UNSUPPORTED_OPERATION));
}

ndk::ScopedAStatus Vibrator::alwaysOnEnable(int32_t id __unused, Effect effect __unused,
                                            EffectStrength strength __unused) {
    return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_UNSUPPORTED_OPERATION));
}

ndk::ScopedAStatus Vibrator::alwaysOnDisable(int32_t id __unused) {
    return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_UNSUPPORTED_OPERATION));
}

ndk::ScopedAStatus Vibrator::getResonantFrequency(float* resonantFreqHz) {
    *resonantFreqHz = mResonantFreqHz;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Vibrator::getQFactor(float* qFactor __unused) {
    return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_UNSUPPORTED_OPERATION));
}

ndk::ScopedAStatus Vibrator::getFrequencyResolution(float* freqResolutionHz __unused) {
    return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_UNSUPPORTED_OPERATION));
}

ndk::ScopedAStatus Vibrator::getFrequencyMinimum(float* freqMinimumHz __unused) {
    return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_UNSUPPORTED_OPERATION));
}

ndk::ScopedAStatus Vibrator::getBandwidthAmplitudeMap(std::vector<float>* _aidl_return __unused) {
    return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_UNSUPPORTED_OPERATION));
}

ndk::ScopedAStatus Vibrator::getPwlePrimitiveDurationMax(int32_t* durationMs __unused) {
    return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_UNSUPPORTED_OPERATION));
}

ndk::ScopedAStatus Vibrator::getPwleCompositionSizeMax(int32_t* maxSize __unused) {
    return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_UNSUPPORTED_OPERATION));
}

ndk::ScopedAStatus Vibrator::getSupportedBraking(std::vector<Braking>* supported __unused) {
    return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_UNSUPPORTED_OPERATION));
}

ndk::ScopedAStatus Vibrator::composePwle(const std::vector<PrimitivePwle>& composite __unused,
                                         const std::shared_ptr<IVibratorCallback>& callback __unused) {
    return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_UNSUPPORTED_OPERATION));
}

}  // namespace vibrator
}  // namespace hardware
}  // namespace android
}  // namespace aidl
