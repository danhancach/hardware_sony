// Copyright (C) 2026 The LineageOS Project
// SPDX-License-Identifier: Apache-2.0

#define LOG_TAG "vendor.semc.hardware.aidldisplay"

#include "Display.h"

#include <cutils/properties.h>
#include <dlfcn.h>
#include <log/log.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>

namespace aidl::vendor::semc::hardware::aidldisplay {

namespace {

using MisctaReadUnitFn = int (*)(uint32_t id, void* buf, uint32_t* size);

// Tai dong libmiscta.so de doc TA ma khong phu thuoc Soong namespace cua vendor
int readMiscTaUnit(uint32_t id, void* buf, uint32_t* size) {
    static MisctaReadUnitFn fn = []() -> MisctaReadUnitFn {
        void* handle = dlopen("libmiscta.so", RTLD_NOW);
        if (!handle) {
            ALOGE("Khong mo duoc libmiscta.so: %s", dlerror());
            return nullptr;
        }
        return reinterpret_cast<MisctaReadUnitFn>(dlsym(handle, "miscta_read_unit"));
    }();
    if (!fn) {
        return -1;
    }
    return fn(id, buf, size);
}

constexpr uint32_t kTaUnitFactoryPcc = 4850;  // 0x12f2
constexpr uint32_t kTaFactoryPccSize = 7;

constexpr char kPropColorGamutMode[] = "persist.vendor.display.colorgamut.mode";
constexpr char kPropPccMatrix[] = "persist.vendor.display.pcc_matrix";
constexpr char kPropPrimaryPccMatrix[] = "vendor.display.primary_pcc_matrix";
constexpr char kPropSsppColorMode[] = "persist.vendor.display.sspp_color_mode";
constexpr char kPropHdrDynTm[] = "persist.vendor.display.libhdr.enable_dyn_tm";
constexpr char kPropIlluminance[] = "vendor.display.libhdr.illuminance";

constexpr float kInvGamma = 1.0f / 2.2f;
constexpr float kGamma = 2.2f;

// Giai ma 1 kenh Q1.15 little-endian tu MiscTA sang float
float decodeTaChannel(uint8_t lo, uint8_t hi) {
    uint32_t frac = static_cast<uint32_t>(lo) | (static_cast<uint32_t>(hi & 0x7f) << 8);
    uint32_t integer = static_cast<uint32_t>(hi >> 7);
    return (static_cast<float>(frac) * (1.0f / 32768.0f)) + static_cast<float>(integer);
}

}  // namespace

Display::Display() {
    std::lock_guard<std::mutex> lock(mLock);
    char val[PROPERTY_VALUE_MAX] = {};
    property_get(kPropColorGamutMode, val, "-1");
    int mode = std::atoi(val);
    if (mode == 0 || mode == 1) {
        mMode = mode;
    } else {
        mMode = 0;
    }
    loadInitialStateLocked();
}

void Display::loadInitialStateLocked() {
    if (!readFactoryPccFromTa()) {
        ALOGW("loadPccFactory: khong doc duoc TA, giu mac dinh (1,1,1)");
    }
    calcPccCoef();
    if (!loadPccPrimary()) {
        ALOGW("loadPccPrimary: khong co/doc duoc persist.vendor.display.pcc_matrix");
    }
    calcPccOutput();
}

bool Display::readFactoryPccFromTa() {
    uint8_t taBuf[kTaFactoryPccSize] = {};
    uint32_t size = kTaFactoryPccSize;
    int rc = readMiscTaUnit(kTaUnitFactoryPcc, taBuf, &size);
    if (rc != 0) {
        ALOGI("read_factory_pcc_matrix_from_ta: can't read miscta (rc=%d)", rc);
        return false;
    }
    if (taBuf[0] != 1) {
        ALOGE("Skip White Tuning with MiscTA. flag = 0x%02x", taBuf[0]);
        return false;
    }

    mPccFactory.red = decodeTaChannel(taBuf[1], taBuf[2]);
    mPccFactory.green = decodeTaChannel(taBuf[3], taBuf[4]);
    mPccFactory.blue = decodeTaChannel(taBuf[5], taBuf[6]);
    ALOGI("loadPccFactory r=%f g=%f b=%f", mPccFactory.red, mPccFactory.green, mPccFactory.blue);
    return true;
}

void Display::calcPccCoef() {
    mPccCoef.red = std::max(0.0f, (mPccFactory.red / 5.0f) - (1.0f / 128.0f));
    mPccCoef.green = std::max(0.0f, (mPccFactory.green / 5.0f) - (1.0f / 128.0f));
    mPccCoef.blue = std::max(0.0f, (mPccFactory.blue / 5.0f) - (1.0f / 128.0f));
    ALOGI("calc_pcc_coefficient r=%f g=%f b=%f", mPccCoef.red, mPccCoef.green, mPccCoef.blue);
}

bool Display::loadPccPrimary() {
    char propBuf[PROPERTY_VALUE_MAX] = {};
    if (property_get(kPropPccMatrix, propBuf, "") <= 0) {
        return false;
    }

    float parsed[6] = {};
    int count = std::sscanf(propBuf, "%f,%f,%f,%f,%f,%f",
                            &parsed[0], &parsed[1], &parsed[2],
                            &parsed[3], &parsed[4], &parsed[5]);
    if (count < 6) {
        ALOGW("loadPccPrimary: fewer than 6 values (%d): %s", count, propBuf);
        return false;
    }

    mPccPrimary[0].red = parsed[0];
    mPccPrimary[0].green = parsed[1];
    mPccPrimary[0].blue = parsed[2];
    mPccPrimary[1].red = parsed[3];
    mPccPrimary[1].green = parsed[4];
    mPccPrimary[1].blue = parsed[5];
    return true;
}

bool Display::savePccPrimaryToProp() {
    char buf[PROPERTY_VALUE_MAX] = {};
    std::snprintf(buf, sizeof(buf), "%.6f,%.6f,%.6f,%.6f,%.6f,%.6f",
                  mPccPrimary[0].red, mPccPrimary[0].green, mPccPrimary[0].blue,
                  mPccPrimary[1].red, mPccPrimary[1].green, mPccPrimary[1].blue);
    if (property_set(kPropPccMatrix, buf) != 0) {
        ALOGE("save_primary_pcc_matrix: property_set error");
        return false;
    }
    ALOGI("savePccPrimary: %s", buf);
    return true;
}

bool Display::setPrimaryPccToProp() {
    char buf[PROPERTY_VALUE_MAX] = {};
    const PccMatrix& cur = mPccPrimary[mMode];
    std::snprintf(buf, sizeof(buf), "%.6f,%.6f,%.6f", cur.red, cur.green, cur.blue);
    if (property_set(kPropPrimaryPccMatrix, buf) != 0) {
        ALOGE("set_primary_pcc_matrix_to_property: property_set error");
        return false;
    }
    return true;
}

void Display::calcPccOutput() {
    const PccMatrix& cur = mPccPrimary[mMode];
    float sr = cur.red * mPccCoef.red;
    float sg = cur.green * mPccCoef.green;
    float sb = cur.blue * mPccCoef.blue;

    float baseR = std::max(0.0f, std::powf(std::max(0.0f, mPccFactory.red), kInvGamma) - sg - sb);
    float baseG = std::max(0.0f, std::powf(std::max(0.0f, mPccFactory.green), kInvGamma) - sr - sb);
    float baseB = std::max(0.0f, std::powf(std::max(0.0f, mPccFactory.blue), kInvGamma) - sr - sg);

    mPccOutput.red = std::max(0.0f, std::powf(baseR, kGamma));
    mPccOutput.green = std::max(0.0f, std::powf(baseG, kGamma));
    mPccOutput.blue = std::max(0.0f, std::powf(baseB, kGamma));

    ALOGI("calcPccOutput mode=%d primary=(%f,%f,%f) output=(%f,%f,%f)",
          mMode, cur.red, cur.green, cur.blue,
          mPccOutput.red, mPccOutput.green, mPccOutput.blue);
}

void Display::applyPccMatrix() {
    std::shared_ptr<IDisplayCallback> cb;
    PccMatrix out;
    {
        std::lock_guard<std::mutex> lock(mLock);
        cb = mCallback;
        out = mPccOutput;
        setPrimaryPccToProp();
    }

    if (!cb) {
        ALOGW("applyPccMatrix: chua co callback");
        return;
    }

    // Goi binder ngoai lock de tranh deadlock hoac giu mutex khi peer chet
    ndk::ScopedAStatus status = cb->onWhiteBalanceMatrixChanged(out);
    if (!status.isOk()) {
        ALOGW("applyPccMatrix: callback failed (%s), xoa callback cu", status.getDescription().c_str());
        std::lock_guard<std::mutex> lock(mLock);
        if (mCallback == cb) {
            mCallback.reset();
        }
    }
}

ndk::ScopedAStatus Display::setup(int32_t* _aidl_return) {
    {
        std::lock_guard<std::mutex> lock(mLock);
        loadInitialStateLocked();
    }
    applyPccMatrix();
    *_aidl_return = 0;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Display::registerCallback(
        const std::shared_ptr<IDisplayCallback>& in_iDisplayCallback) {
    std::lock_guard<std::mutex> lock(mLock);
    mCallback = in_iDisplayCallback;
    if (mCallback) {
        ALOGI("Display::registerCallback success");
    } else {
        ALOGE("Display::registerCallback failed: null");
    }
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Display::set_color_mode(int32_t in_index, int32_t* _aidl_return) {
    ALOGI("set_color_mode: mode=%d", in_index);
    if (in_index != 0 && in_index != 1) {
        ALOGE("setColorMode: wrong mode %d", in_index);
        *_aidl_return = 1;
        return ndk::ScopedAStatus::ok();
    }

    {
        std::lock_guard<std::mutex> lock(mLock);
        mMode = in_index;
        char val[4] = {};
        std::snprintf(val, sizeof(val), "%d", mMode);
        property_set(kPropColorGamutMode, val);
        loadPccPrimary();
        calcPccOutput();
    }
    applyPccMatrix();
    *_aidl_return = 0;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Display::set_sspp_color_mode(int32_t in_index, int32_t* _aidl_return) {
    ALOGI("set_sspp_color_mode: mode=%d", in_index);
    if (in_index < 0 || in_index >= 4) {
        ALOGE("set_sspp_color_mode: wrong mode %d", in_index);
        *_aidl_return = 1;
        return ndk::ScopedAStatus::ok();
    }

    char val[4] = {};
    std::snprintf(val, sizeof(val), "%d", in_index);
    property_set(kPropSsppColorMode, val);
    *_aidl_return = 0;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Display::get_primary_pcc_matrix(PccMatrix* _aidl_return) {
    std::lock_guard<std::mutex> lock(mLock);
    *_aidl_return = mPccPrimary[mMode];
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Display::get_wp_limits_pcc(PccLimits* _aidl_return) {
    _aidl_return->red_low = 0.0f;
    _aidl_return->red_high = 1.0f;
    _aidl_return->green_low = 0.0f;
    _aidl_return->green_high = 1.0f;
    _aidl_return->blue_low = 0.0f;
    _aidl_return->blue_high = 1.0f;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Display::set_primary_pcc_matrix(const PccMatrix& in_pccMatrix,
                                                   int32_t* _aidl_return) {
    {
        std::lock_guard<std::mutex> lock(mLock);
        mPccPrimary[mMode] = in_pccMatrix;
        calcPccOutput();
    }
    applyPccMatrix();
    *_aidl_return = 0;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Display::save_primary_pcc_matrix(const PccMatrix& in_pccMatrix,
                                                    int32_t* _aidl_return) {
    std::lock_guard<std::mutex> lock(mLock);
    mPccPrimary[mMode] = in_pccMatrix;
    *_aidl_return = savePccPrimaryToProp() ? 0 : 1;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Display::set_hdr_tm_mode(bool in_enable, int32_t* _aidl_return) {
    ALOGI("set_hdr_tm_mode: mode=%d", in_enable ? 1 : 0);
    property_set(kPropHdrDynTm, in_enable ? "1" : "0");
    *_aidl_return = 0;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Display::notify_ambientlight_value(double in_value, int32_t* _aidl_return) {
    char buf[PROPERTY_VALUE_MAX] = {};
    std::snprintf(buf, sizeof(buf), "%f", in_value);
    if (property_set(kPropIlluminance, buf) == 0) {
        *_aidl_return = 0;
    } else {
        ALOGE("notify_ambientlight_value: property_set error");
        *_aidl_return = 1;
    }
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Display::notify_hbm_status(int32_t in_index, int32_t* _aidl_return) {
    ALOGD("notify_hbm_status: index=%d", in_index);
    *_aidl_return = 0;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Display::notify_sbm_status(int32_t in_index, int32_t* _aidl_return) {
    ALOGD("notify_sbm_status: index=%d", in_index);
    *_aidl_return = 0;
    return ndk::ScopedAStatus::ok();
}

}  // namespace aidl::vendor::semc::hardware::aidldisplay
