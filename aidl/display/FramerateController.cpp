// Copyright (C) 2026 The LineageOS Project
// SPDX-License-Identifier: Apache-2.0

#define LOG_TAG "vendor.semc.hardware.aidldisplay"

#include "FramerateController.h"

#include <android-base/file.h>
#include <cutils/properties.h>
#include <log/log.h>

#include <string>

namespace aidl::vendor::semc::hardware::aidldisplay {

namespace {

constexpr char kDpValidateModePath[] = "/sys/module/msm_drm/parameters/dp_validate_mode";
constexpr char kPropHmdMode[] = "vendor.display.hmd_mode";

}  // namespace

ndk::ScopedAStatus FramerateController::set_displayport_mode(int32_t in_index,
                                                             int32_t* _aidl_return) {
    ALOGI("set_displayport_mode: index=%d", in_index);
    bool ok = android::base::WriteStringToFile(std::to_string(in_index), kDpValidateModePath, false);
    if (!ok) {
        ALOGE("setDisplayportMode: unable to write %d to %s", in_index, kDpValidateModePath);
    }
    *_aidl_return = ok ? 0 : 1;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus FramerateController::set_hmd_mode(int32_t in_mode, int32_t* _aidl_return) {
    ALOGI("set_hmd_mode: mode=%d", in_mode);
    int rc = property_set(kPropHmdMode, std::to_string(in_mode).c_str());
    if (rc != 0) {
        ALOGE("setHmdMode: property_set error");
    }
    *_aidl_return = (rc == 0) ? 0 : 1;
    return ndk::ScopedAStatus::ok();
}

}  // namespace aidl::vendor::semc::hardware::aidldisplay
