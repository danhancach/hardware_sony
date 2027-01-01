/*
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <cstdint>
#include <mutex>

namespace aidl::android::hardware::biometrics::fingerprint {

constexpr int32_t LOCKOUT_TIMED_THRESHOLD = 5;
constexpr int32_t LOCKOUT_PERMANENT_THRESHOLD = 20;
constexpr int64_t LOCKOUT_TIMED_DURATION_MS = 30000;

class LockoutTracker {
  public:
    enum class LockoutMode : int8_t { kNone = 0, kTimed, kPermanent };

    LockoutTracker() = default;
    ~LockoutTracker() = default;

    void reset(bool clearAttemptCounter);
    LockoutMode getMode();
    void addFailedAttempt();
    int64_t getLockoutTimeLeft();

  private:
    static int64_t nowMs();

    std::mutex mMutex;
    int32_t mFailedCount = 0;
    int64_t mLockoutTimedStartMs = 0;
    LockoutMode mCurrentMode = LockoutMode::kNone;
};

}  // namespace aidl::android::hardware::biometrics::fingerprint
