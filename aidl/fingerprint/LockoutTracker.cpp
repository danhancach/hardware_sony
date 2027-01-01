/*
 * SPDX-License-Identifier: Apache-2.0
 */

#include "LockoutTracker.h"

#include <chrono>

namespace aidl::android::hardware::biometrics::fingerprint {

int64_t LockoutTracker::nowMs() {
    auto now = std::chrono::steady_clock::now().time_since_epoch();
    return std::chrono::duration_cast<std::chrono::milliseconds>(now).count();
}

void LockoutTracker::reset(bool clearAttemptCounter) {
    std::lock_guard<std::mutex> lock(mMutex);
    if (clearAttemptCounter) {
        mFailedCount = 0;
    }
    mLockoutTimedStartMs = 0;
    mCurrentMode = LockoutMode::kNone;
}

void LockoutTracker::addFailedAttempt() {
    std::lock_guard<std::mutex> lock(mMutex);
    mFailedCount++;
    if (mFailedCount >= LOCKOUT_PERMANENT_THRESHOLD) {
        mCurrentMode = LockoutMode::kPermanent;
    } else if (mFailedCount >= LOCKOUT_TIMED_THRESHOLD) {
        if (mCurrentMode == LockoutMode::kNone) {
            mCurrentMode = LockoutMode::kTimed;
            mLockoutTimedStartMs = nowMs();
        }
    }
}

LockoutTracker::LockoutMode LockoutTracker::getMode() {
    std::lock_guard<std::mutex> lock(mMutex);
    if (mCurrentMode == LockoutMode::kTimed) {
        if (nowMs() - mLockoutTimedStartMs >= LOCKOUT_TIMED_DURATION_MS) {
            mCurrentMode = LockoutMode::kNone;
            mLockoutTimedStartMs = 0;
        }
    }
    return mCurrentMode;
}

int64_t LockoutTracker::getLockoutTimeLeft() {
    std::lock_guard<std::mutex> lock(mMutex);
    if (mCurrentMode != LockoutMode::kTimed || mLockoutTimedStartMs <= 0) {
        return 0;
    }
    int64_t elapsed = nowMs() - mLockoutTimedStartMs;
    int64_t remaining = LOCKOUT_TIMED_DURATION_MS - elapsed;
    return remaining > 0 ? remaining : 0;
}

}  // namespace aidl::android::hardware::biometrics::fingerprint
