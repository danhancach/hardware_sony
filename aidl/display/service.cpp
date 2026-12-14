// Copyright (C) 2026 The LineageOS Project
// SPDX-License-Identifier: Apache-2.0

#define LOG_TAG "vendor.semc.hardware.aidldisplay"

#include "Display.h"
#include "FramerateController.h"

#include <android/binder_manager.h>
#include <android/binder_process.h>
#include <log/log.h>

#include <string>

using aidl::vendor::semc::hardware::aidldisplay::Display;
using aidl::vendor::semc::hardware::aidldisplay::FramerateController;

int main() {
    ABinderProcess_setThreadPoolMaxThreadCount(2);
    ABinderProcess_startThreadPool();

    auto display = ndk::SharedRefBase::make<Display>();
    const std::string displayInstance = std::string(Display::descriptor) + "/default";
    binder_status_t status = AServiceManager_addService(display->asBinder().get(),
                                                        displayInstance.c_str());
    if (status != STATUS_OK) {
        ALOGE("Khong dang ky duoc %s (status=%d)", displayInstance.c_str(), status);
        return 1;
    }

    auto framerate = ndk::SharedRefBase::make<FramerateController>();
    const std::string framerateInstance = std::string(FramerateController::descriptor) + "/default";
    status = AServiceManager_addService(framerate->asBinder().get(), framerateInstance.c_str());
    if (status != STATUS_OK) {
        ALOGE("Khong dang ky duoc %s (status=%d)", framerateInstance.c_str(), status);
        return 1;
    }

    ALOGI("vendor.semc.hardware.aidldisplay-service da san sang");
    ABinderProcess_joinThreadPool();
    return 0;
}
