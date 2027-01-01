/*
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <aidl/android/hardware/biometrics/fingerprint/BnFingerprint.h>

#include "LockoutTracker.h"
#include "Session.h"

namespace aidl::android::hardware::biometrics::fingerprint {

class Fingerprint : public BnFingerprint {
  public:
    Fingerprint();
    ~Fingerprint() override;

    ndk::ScopedAStatus getSensorProps(std::vector<SensorProps>* _aidl_return) override;
    ndk::ScopedAStatus createSession(int32_t sensorId, int32_t userId,
                                     const std::shared_ptr<ISessionCallback>& cb,
                                     std::shared_ptr<ISession>* out) override;

  private:
    fingerprint_device_t* openHal();
    std::vector<SensorLocation> getSensorLocations() const;
    static void notify(const fingerprint_msg_t* msg);

    std::shared_ptr<Session> mSession;
    LockoutTracker mLockoutTracker;
    FingerprintSensorType mSensorType = FingerprintSensorType::POWER_BUTTON;
    int32_t mSensorId = 0;
    int32_t mSensorStrength = 2;
    bool mNavigationGesture = false;
    bool mDetectInteraction = true;

    fingerprint_device_t* mDevice = nullptr;
};

}  // namespace aidl::android::hardware::biometrics::fingerprint
