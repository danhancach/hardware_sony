/*
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <aidl/android/hardware/biometrics/common/BnCancellationSignal.h>

#include <memory>

namespace aidl::android::hardware::biometrics::fingerprint {

class Session;

class CancellationSignal
    : public ::aidl::android::hardware::biometrics::common::BnCancellationSignal {
  public:
    explicit CancellationSignal(std::weak_ptr<Session> session);
    ndk::ScopedAStatus cancel() override;

  private:
    std::weak_ptr<Session> mSession;
};

}  // namespace aidl::android::hardware::biometrics::fingerprint
