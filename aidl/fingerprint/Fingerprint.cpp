/*
 * SPDX-License-Identifier: Apache-2.0
 */

#define LOG_TAG "android.hardware.biometrics.fingerprint-service.sony"

#include "Fingerprint.h"

#include <android-base/logging.h>
#include <android-base/parseint.h>
#include <android-base/properties.h>
#include <android-base/strings.h>
#include <log/log.h>

#include <algorithm>
#include <iterator>

namespace aidl::android::hardware::biometrics::fingerprint {

namespace {
constexpr int MAX_ENROLLMENTS_PER_USER = 5;
constexpr char HW_COMPONENT_ID[] = "fingerprintSensor";
constexpr char HW_VERSION[] = "vendor/sony/egis";
constexpr char FW_VERSION[] = "1.01";
constexpr char SERIAL_NUMBER[] = "00000001";
constexpr char SW_COMPONENT_ID[] = "matchingAlgorithm";
constexpr char SW_VERSION[] = "vendor/sony/rbs";

const uint16_t kVersion = HARDWARE_MODULE_API_VERSION(2, 1);
Fingerprint* sInstance = nullptr;
}  // namespace

Fingerprint::Fingerprint() : mDevice(openHal()) {
    sInstance = this;

    std::string sensorTypeProp =
            ::android::base::GetProperty("persist.vendor.fingerprint.type", "side");
    if (sensorTypeProp == "side") {
        mSensorType = FingerprintSensorType::POWER_BUTTON;
    } else if (sensorTypeProp == "home") {
        mSensorType = FingerprintSensorType::HOME_BUTTON;
    } else if (sensorTypeProp == "rear") {
        mSensorType = FingerprintSensorType::REAR;
    } else if (sensorTypeProp == "udfps") {
        mSensorType = FingerprintSensorType::UNDER_DISPLAY_ULTRASONIC;
    } else if (sensorTypeProp == "udfps_optical") {
        mSensorType = FingerprintSensorType::UNDER_DISPLAY_OPTICAL;
    } else {
        mSensorType = FingerprintSensorType::POWER_BUTTON;
        ALOGW("Unknown persist.vendor.fingerprint.type=%s, fallback to side",
              sensorTypeProp.c_str());
    }

    mSensorId = ::android::base::GetIntProperty<int32_t>("persist.vendor.fingerprint.sensor_id", 0);
    mSensorStrength = ::android::base::GetIntProperty<int32_t>(
            "persist.vendor.fingerprint.sensor_strength", 2);
    mNavigationGesture = ::android::base::GetBoolProperty(
            "persist.vendor.fingerprint.navigation_gesture", false);
    mDetectInteraction =
            ::android::base::GetBoolProperty("persist.vendor.fingerprint.detect_interaction", true);

    ALOGI("Initialized Sony Fingerprint HAL: type=%s, detectInteraction=%d", sensorTypeProp.c_str(),
          mDetectInteraction);
}

Fingerprint::~Fingerprint() {
    if (sInstance == this) {
        sInstance = nullptr;
    }
    if (mDevice == nullptr) {
        return;
    }
    int err = mDevice->common.close(reinterpret_cast<hw_device_t*>(mDevice));
    if (err != 0) {
        ALOGE("Can't close fingerprint module, error: %d", err);
    }
    mDevice = nullptr;
}

fingerprint_device_t* Fingerprint::openHal() {
    const hw_module_t* hwMdl = nullptr;
    ALOGD("Opening fingerprint HAL library...");
    int err = hw_get_module(FINGERPRINT_HARDWARE_MODULE_ID, &hwMdl);
    if (err != 0 || hwMdl == nullptr) {
        ALOGE("Can't open fingerprint HW Module, error: %d", err);
        return nullptr;
    }

    const fingerprint_module_t* module = reinterpret_cast<const fingerprint_module_t*>(hwMdl);
    if (module->common.methods == nullptr || module->common.methods->open == nullptr) {
        ALOGE("No valid open method in fingerprint module");
        return nullptr;
    }

    hw_device_t* device = nullptr;
    err = module->common.methods->open(hwMdl, nullptr, &device);
    if (err != 0 || device == nullptr) {
        ALOGE("Can't open fingerprint device, error: %d", err);
        return nullptr;
    }

    if (kVersion != device->version) {
        ALOGE("Wrong fp version. Expected 0x%x, got 0x%x", kVersion, device->version);
        return nullptr;
    }

    fingerprint_device_t* fpDevice = reinterpret_cast<fingerprint_device_t*>(device);
    err = fpDevice->set_notify(fpDevice, Fingerprint::notify);
    if (err != 0) {
        ALOGE("Can't register fingerprint module callback, error: %d", err);
        return nullptr;
    }

    return fpDevice;
}

std::vector<SensorLocation> Fingerprint::getSensorLocations() const {
    std::vector<SensorLocation> locations;
    std::string loc =
            ::android::base::GetProperty("persist.vendor.fingerprint.sensor_location", "");
    auto entries = ::android::base::Split(loc, ",");

    for (const auto& entry : entries) {
        auto dim = ::android::base::Split(entry, "|");
        if (dim.size() != 3 && dim.size() != 4) {
            if (!loc.empty()) {
                ALOGE("Invalid sensor location input: %s", loc.c_str());
            }
            continue;
        }

        int32_t x = 0;
        int32_t y = 0;
        int32_t r = 0;
        bool valid = ::android::base::ParseInt(dim[0], &x) &&
                     ::android::base::ParseInt(dim[1], &y) && ::android::base::ParseInt(dim[2], &r);
        std::string d;
        if (dim.size() == 4) {
            d = dim[3];
            valid = valid && !d.empty();
        }
        if (valid) {
            locations.push_back(
                    {.sensorLocationX = x, .sensorLocationY = y, .sensorRadius = r, .display = d});
        }
    }

    return locations;
}

void Fingerprint::notify(const fingerprint_msg_t* msg) {
    Fingerprint* thisPtr = sInstance;
    if (thisPtr == nullptr || thisPtr->mSession == nullptr || thisPtr->mSession->isClosed()) {
        ALOGE("Receiving callbacks before a session is opened.");
        return;
    }
    thisPtr->mSession->notify(msg);
}

ndk::ScopedAStatus Fingerprint::getSensorProps(std::vector<SensorProps>* out) {
    std::vector<common::ComponentInfo> componentInfo = {
            {HW_COMPONENT_ID, HW_VERSION, FW_VERSION, SERIAL_NUMBER, "" /* softwareVersion */},
            {SW_COMPONENT_ID, "" /* hardwareVersion */, "" /* firmwareVersion */,
             "" /* serialNumber */, SW_VERSION}};

    common::CommonProps commonProps = {mSensorId,
                                       static_cast<common::SensorStrength>(mSensorStrength),
                                       MAX_ENROLLMENTS_PER_USER, componentInfo};

    std::vector<SensorLocation> sensorLocations = getSensorLocations();

    *out = {{commonProps, mSensorType, sensorLocations, mNavigationGesture, mDetectInteraction,
             false /* halHandlesDisplayTouches */, false /* halControlsPreview */, std::nullopt}};
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Fingerprint::createSession(int32_t /*sensorId*/, int32_t userId,
                                              const std::shared_ptr<ISessionCallback>& cb,
                                              std::shared_ptr<ISession>* out) {
    CHECK(mSession == nullptr || mSession->isClosed()) << "Open session already exists!";

    mSession = ndk::SharedRefBase::make<Session>(mDevice, userId, cb, mLockoutTracker,
                                                 mDetectInteraction);
    *out = mSession;

    mSession->linkToDeath(cb->asBinder().get());
    return ndk::ScopedAStatus::ok();
}

}  // namespace aidl::android::hardware::biometrics::fingerprint
