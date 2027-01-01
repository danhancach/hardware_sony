/*
 * SPDX-License-Identifier: Apache-2.0
 */

#define LOG_TAG "android.hardware.biometrics.fingerprint-service.sony"

#include "Session.h"

#include <log/log.h>

#include <chrono>
#include <string>
#include <thread>
#include <vector>

#include "CancellationSignal.h"
#include "Legacy2Aidl.h"

namespace aidl::android::hardware::biometrics::fingerprint {

namespace {
void onClientDeath(void* cookie) {
    ALOGI("FingerprintService has died");
    Session* session = static_cast<Session*>(cookie);
    if (session != nullptr && !session->isClosed()) {
        session->close();
    }
}
}  // namespace

Session::Session(fingerprint_device_t* device, int32_t userId, std::shared_ptr<ISessionCallback> cb,
                 LockoutTracker& lockoutTracker, bool detectInteractionEnabled)
    : mDevice(device),
      mLockoutTracker(lockoutTracker),
      mDetectInteractionEnabled(detectInteractionEnabled),
      mUserId(userId),
      mCb(std::move(cb)) {
    mDeathRecipient = AIBinder_DeathRecipient_new(onClientDeath);
    if (mDevice != nullptr) {
        std::string path = "/data/vendor_de/" + std::to_string(userId) + "/fpdata/";
        mDevice->set_active_group(mDevice, mUserId, path.c_str());
    }
}

Session::~Session() {
    if (mClientBinder != nullptr && mDeathRecipient != nullptr) {
        AIBinder_unlinkToDeath(mClientBinder, mDeathRecipient, this);
        AIBinder_decStrong(mClientBinder);
        mClientBinder = nullptr;
    }
    if (mDeathRecipient != nullptr) {
        AIBinder_DeathRecipient_delete(mDeathRecipient);
        mDeathRecipient = nullptr;
    }
}

ndk::ScopedAStatus Session::generateChallenge() {
    if (mDevice == nullptr) {
        mCb->onError(Error::HW_UNAVAILABLE, 0);
        return ndk::ScopedAStatus::ok();
    }
    uint64_t challenge = mDevice->pre_enroll(mDevice);
    ALOGI("generateChallenge: %lu", static_cast<unsigned long>(challenge));
    mCb->onChallengeGenerated(static_cast<int64_t>(challenge));
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Session::revokeChallenge(int64_t challenge) {
    if (mDevice == nullptr) {
        mCb->onError(Error::HW_UNAVAILABLE, 0);
        return ndk::ScopedAStatus::ok();
    }
    ALOGI("revokeChallenge: %ld", static_cast<long>(challenge));
    mDevice->post_enroll(mDevice);
    mCb->onChallengeRevoked(challenge);
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Session::enroll(const HardwareAuthToken& hat,
                                   std::shared_ptr<ICancellationSignal>* out) {
    *out = ndk::SharedRefBase::make<CancellationSignal>(ref<Session>());
    if (mDevice == nullptr) {
        mCb->onError(Error::HW_UNAVAILABLE, 0);
        return ndk::ScopedAStatus::ok();
    }
    {
        std::lock_guard<std::mutex> lock(mStateMutex);
        mIsDetectingInteraction = false;
        mSuppressNextCancelError = false;
    }
    hw_auth_token_t authToken{};
    translate(hat, authToken);
    int error = mDevice->enroll(mDevice, &authToken, mUserId, 60);
    if (error != 0) {
        ALOGE("enroll failed: %d", error);
        mCb->onError(Error::UNABLE_TO_PROCESS, error);
    }
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Session::authenticate(int64_t operationId,
                                         std::shared_ptr<ICancellationSignal>* out) {
    *out = ndk::SharedRefBase::make<CancellationSignal>(ref<Session>());
    if (mDevice == nullptr) {
        mCb->onError(Error::HW_UNAVAILABLE, 0);
        return ndk::ScopedAStatus::ok();
    }
    {
        std::lock_guard<std::mutex> lock(mStateMutex);
        mIsDetectingInteraction = false;
        mSuppressNextCancelError = false;
    }
    if (checkSensorLockout()) {
        return ndk::ScopedAStatus::ok();
    }
    int error = mDevice->authenticate(mDevice, static_cast<uint64_t>(operationId), mUserId);
    if (error != 0) {
        ALOGE("authenticate failed: %d", error);
        mCb->onError(Error::UNABLE_TO_PROCESS, error);
    }
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Session::detectInteraction(std::shared_ptr<ICancellationSignal>* out) {
    *out = ndk::SharedRefBase::make<CancellationSignal>(ref<Session>());
    if (!mDetectInteractionEnabled) {
        ALOGD("detectInteraction disabled by property");
        mCb->onError(Error::UNABLE_TO_PROCESS, 0);
        return ndk::ScopedAStatus::ok();
    }
    if (mDevice == nullptr) {
        mCb->onError(Error::HW_UNAVAILABLE, 0);
        return ndk::ScopedAStatus::ok();
    }
    // Tuong duong Xperia 1 VIII: tu choi detectInteraction khi dang bi lockout
    if (mLockoutTracker.getMode() != LockoutTracker::LockoutMode::kNone) {
        ALOGD("detectInteraction: not supported while locked out");
        mCb->onError(Error::UNABLE_TO_PROCESS, 0);
        return ndk::ScopedAStatus::ok();
    }
    {
        std::lock_guard<std::mutex> lock(mStateMutex);
        mIsDetectingInteraction = true;
        mSuppressNextCancelError = false;
    }
    // Legacy HAL 2.1 dung authenticate(0, userId) de bat cam bien nhan cham BFU
    int error = mDevice->authenticate(mDevice, 0, mUserId);
    if (error != 0) {
        ALOGE("detectInteraction authenticate(0) failed: %d", error);
        {
            std::lock_guard<std::mutex> lock(mStateMutex);
            mIsDetectingInteraction = false;
        }
        mCb->onError(Error::UNABLE_TO_PROCESS, error);
    }
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Session::enumerateEnrollments() {
    if (mDevice == nullptr) {
        mCb->onError(Error::HW_UNAVAILABLE, 0);
        return ndk::ScopedAStatus::ok();
    }
    int error = mDevice->enumerate(mDevice);
    if (error != 0) {
        ALOGE("enumerate failed: %d", error);
    }
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Session::removeEnrollments(const std::vector<int32_t>& enrollmentIds) {
    if (mDevice == nullptr) {
        mCb->onError(Error::HW_UNAVAILABLE, 0);
        return ndk::ScopedAStatus::ok();
    }
    ALOGI("removeEnrollments, size: %zu", enrollmentIds.size());
    for (int32_t fid : enrollmentIds) {
        int error = mDevice->remove(mDevice, mUserId, fid);
        if (error != 0) {
            ALOGE("remove failed: %d", error);
        }
    }
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Session::getAuthenticatorId() {
    if (mDevice == nullptr) {
        mCb->onError(Error::HW_UNAVAILABLE, 0);
        return ndk::ScopedAStatus::ok();
    }
    uint64_t authId = mDevice->get_authenticator_id(mDevice);
    ALOGI("getAuthenticatorId: %lu", static_cast<unsigned long>(authId));
    mCb->onAuthenticatorIdRetrieved(static_cast<int64_t>(authId));
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Session::invalidateAuthenticatorId() {
    if (mDevice == nullptr) {
        mCb->onError(Error::HW_UNAVAILABLE, 0);
        return ndk::ScopedAStatus::ok();
    }
    uint64_t authId = mDevice->get_authenticator_id(mDevice);
    ALOGI("invalidateAuthenticatorId: %lu", static_cast<unsigned long>(authId));
    mCb->onAuthenticatorIdInvalidated(static_cast<int64_t>(authId));
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Session::resetLockout(const HardwareAuthToken& /*hat*/) {
    clearLockout(true);
    std::lock_guard<std::mutex> lock(mStateMutex);
    if (mIsLockoutTimerStarted) {
        mIsLockoutTimerAborted = true;
    }
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Session::onPointerDown(int32_t /*pointerId*/, int32_t /*x*/, int32_t /*y*/,
                                          float /*minor*/, float /*major*/) {
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Session::onPointerUp(int32_t /*pointerId*/) {
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Session::onUiReady() {
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Session::authenticateWithContext(int64_t operationId,
                                                    const OperationContext& /*context*/,
                                                    std::shared_ptr<ICancellationSignal>* out) {
    return authenticate(operationId, out);
}

ndk::ScopedAStatus Session::enrollWithContext(const HardwareAuthToken& hat,
                                              const OperationContext& /*context*/,
                                              std::shared_ptr<ICancellationSignal>* out) {
    return enroll(hat, out);
}

ndk::ScopedAStatus Session::detectInteractionWithContext(
        const OperationContext& /*context*/, std::shared_ptr<ICancellationSignal>* out) {
    return detectInteraction(out);
}

ndk::ScopedAStatus Session::onPointerDownWithContext(const PointerContext& context) {
    return onPointerDown(context.pointerId, context.x, context.y, context.minor, context.major);
}

ndk::ScopedAStatus Session::onPointerUpWithContext(const PointerContext& context) {
    return onPointerUp(context.pointerId);
}

ndk::ScopedAStatus Session::onContextChanged(const OperationContext& /*context*/) {
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Session::onPointerCancelWithContext(const PointerContext& /*context*/) {
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Session::setIgnoreDisplayTouches(bool /*shouldIgnore*/) {
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus Session::cancel() {
    {
        std::lock_guard<std::mutex> lock(mStateMutex);
        mIsDetectingInteraction = false;
        mSuppressNextCancelError = false;
    }
    if (mDevice == nullptr) {
        return ndk::ScopedAStatus::ok();
    }
    int ret = mDevice->cancel(mDevice);
    if (ret == 0) {
        // EGIS/bix HAL tu gui FINGERPRINT_ERROR_CANCELED qua notify(); khong gui lap
        return ndk::ScopedAStatus::ok();
    }
    return ndk::ScopedAStatus::fromServiceSpecificError(ret);
}

ndk::ScopedAStatus Session::close() {
    if (mClosed.exchange(true)) {
        return ndk::ScopedAStatus::ok();
    }
    if (mClientBinder != nullptr && mDeathRecipient != nullptr) {
        AIBinder_unlinkToDeath(mClientBinder, mDeathRecipient, this);
        AIBinder_decStrong(mClientBinder);
        mClientBinder = nullptr;
    }
    if (mDeathRecipient != nullptr) {
        AIBinder_DeathRecipient_delete(mDeathRecipient);
        mDeathRecipient = nullptr;
    }
    mCb->onSessionClosed();
    return ndk::ScopedAStatus::ok();
}

binder_status_t Session::linkToDeath(AIBinder* binder) {
    if (binder == nullptr || mDeathRecipient == nullptr) {
        return STATUS_BAD_VALUE;
    }
    if (mClientBinder != nullptr) {
        AIBinder_unlinkToDeath(mClientBinder, mDeathRecipient, this);
        AIBinder_decStrong(mClientBinder);
        mClientBinder = nullptr;
    }
    mClientBinder = binder;
    AIBinder_incStrong(mClientBinder);
    return AIBinder_linkToDeath(mClientBinder, mDeathRecipient, this);
}

bool Session::isClosed() const {
    return mClosed;
}

Error Session::vendorErrorFilter(int32_t error, int32_t* vendorCode) {
    *vendorCode = 0;
    switch (error) {
        case FINGERPRINT_ERROR_HW_UNAVAILABLE:
            return Error::HW_UNAVAILABLE;
        case FINGERPRINT_ERROR_UNABLE_TO_PROCESS:
            return Error::UNABLE_TO_PROCESS;
        case FINGERPRINT_ERROR_TIMEOUT:
            return Error::TIMEOUT;
        case FINGERPRINT_ERROR_NO_SPACE:
            return Error::NO_SPACE;
        case FINGERPRINT_ERROR_CANCELED:
            return Error::CANCELED;
        case FINGERPRINT_ERROR_UNABLE_TO_REMOVE:
            return Error::UNABLE_TO_REMOVE;
        case FINGERPRINT_ERROR_LOCKOUT:
            *vendorCode = FINGERPRINT_ERROR_LOCKOUT;
            return Error::VENDOR;
        default:
            if (error >= FINGERPRINT_ERROR_VENDOR_BASE) {
                *vendorCode = error - FINGERPRINT_ERROR_VENDOR_BASE;
                return Error::VENDOR;
            }
    }
    ALOGE("Unknown error from fingerprint vendor library: %d", error);
    return Error::UNABLE_TO_PROCESS;
}

AcquiredInfo Session::vendorAcquiredFilter(int32_t info, int32_t* vendorCode) {
    *vendorCode = 0;
    switch (info) {
        case FINGERPRINT_ACQUIRED_GOOD:
            return AcquiredInfo::GOOD;
        case FINGERPRINT_ACQUIRED_PARTIAL:
            return AcquiredInfo::PARTIAL;
        case FINGERPRINT_ACQUIRED_INSUFFICIENT:
            return AcquiredInfo::INSUFFICIENT;
        case FINGERPRINT_ACQUIRED_IMAGER_DIRTY:
            return AcquiredInfo::SENSOR_DIRTY;
        case FINGERPRINT_ACQUIRED_TOO_SLOW:
            return AcquiredInfo::TOO_SLOW;
        case FINGERPRINT_ACQUIRED_TOO_FAST:
            return AcquiredInfo::TOO_FAST;
        default:
            if (info >= FINGERPRINT_ACQUIRED_VENDOR_BASE) {
                *vendorCode = info - FINGERPRINT_ACQUIRED_VENDOR_BASE;
                return AcquiredInfo::VENDOR;
            }
    }
    ALOGE("Unknown acquired message from fingerprint vendor library: %d", info);
    return AcquiredInfo::UNKNOWN;
}

bool Session::checkSensorLockout() {
    LockoutTracker::LockoutMode mode = mLockoutTracker.getMode();
    if (mode == LockoutTracker::LockoutMode::kPermanent) {
        ALOGE("Fail: lockout permanent");
        mCb->onLockoutPermanent();
        std::lock_guard<std::mutex> lock(mStateMutex);
        mIsLockoutTimerAborted = true;
        return true;
    }
    if (mode == LockoutTracker::LockoutMode::kTimed) {
        int64_t timeLeft = mLockoutTracker.getLockoutTimeLeft();
        if (timeLeft <= 0) {
            return false;
        }
        ALOGE("Fail: lockout timed: %ld", static_cast<long>(timeLeft));
        mCb->onLockoutTimed(timeLeft);
        std::lock_guard<std::mutex> lock(mStateMutex);
        if (!mIsLockoutTimerStarted) {
            startLockoutTimer(timeLeft);
        }
        return true;
    }
    return false;
}

void Session::clearLockout(bool clearAttemptCounter) {
    mLockoutTracker.reset(clearAttemptCounter);
    mCb->onLockoutCleared();
}

void Session::startLockoutTimer(int64_t timeout) {
    std::weak_ptr<Session> weakSelf = ref<Session>();
    std::thread([timeout, weakSelf]() {
        std::this_thread::sleep_for(std::chrono::milliseconds(timeout));
        if (auto self = weakSelf.lock(); self && !self->isClosed()) {
            self->lockoutTimerExpired();
        }
    }).detach();
    mIsLockoutTimerStarted = true;
}

void Session::lockoutTimerExpired() {
    bool shouldClear = false;
    {
        std::lock_guard<std::mutex> lock(mStateMutex);
        shouldClear = !mIsLockoutTimerAborted;
        mIsLockoutTimerStarted = false;
        mIsLockoutTimerAborted = false;
    }
    if (shouldClear) {
        clearLockout(false);
    }
}

void Session::cancelPendingDetectAuth() {
    {
        std::lock_guard<std::mutex> lock(mStateMutex);
        if (!mSuppressNextCancelError || mClosed || mDevice == nullptr) {
            return;
        }
    }
    int ret = mDevice->cancel(mDevice);
    if (ret != 0) {
        ALOGW("cancelPendingDetectAuth failed: %d", ret);
        std::lock_guard<std::mutex> lock(mStateMutex);
        mSuppressNextCancelError = false;
    }
}

void Session::notify(const fingerprint_msg_t* msg) {
    if (msg == nullptr) {
        return;
    }
    switch (msg->type) {
        case FINGERPRINT_ERROR: {
            if (msg->data.error == FINGERPRINT_ERROR_CANCELED) {
                std::lock_guard<std::mutex> lock(mStateMutex);
                if (mSuppressNextCancelError) {
                    mSuppressNextCancelError = false;
                    ALOGD("Suppressed internal cancel error after detectInteraction");
                    return;
                }
            }
            {
                std::lock_guard<std::mutex> lock(mStateMutex);
                mIsDetectingInteraction = false;
            }
            int32_t vendorCode = 0;
            Error result = vendorErrorFilter(msg->data.error, &vendorCode);
            ALOGD("onError(%hhd, %d)", static_cast<int8_t>(result), vendorCode);
            mCb->onError(result, vendorCode);
        } break;
        case FINGERPRINT_ACQUIRED: {
            int32_t vendorCode = 0;
            AcquiredInfo result =
                    vendorAcquiredFilter(msg->data.acquired.acquired_info, &vendorCode);
            ALOGD("onAcquired(%hhd, %d)", static_cast<int8_t>(result), vendorCode);
            mCb->onAcquired(result, vendorCode);
        } break;
        case FINGERPRINT_TEMPLATE_ENROLLING: {
            ALOGD("onEnrollResult(fid=%d, gid=%d, rem=%d)", msg->data.enroll.finger.fid,
                  msg->data.enroll.finger.gid, msg->data.enroll.samples_remaining);
            mCb->onEnrollmentProgress(msg->data.enroll.finger.fid,
                                      msg->data.enroll.samples_remaining);
        } break;
        case FINGERPRINT_TEMPLATE_REMOVED: {
            ALOGD("onRemove(fid=%d, gid=%d, rem=%d)", msg->data.removed.finger.fid,
                  msg->data.removed.finger.gid, msg->data.removed.remaining_templates);
            std::vector<int32_t> enrollments;
            enrollments.push_back(msg->data.removed.finger.fid);
            mCb->onEnrollmentsRemoved(enrollments);
        } break;
        case FINGERPRINT_AUTHENTICATED: {
            const uint32_t fid = msg->data.authenticated.finger.fid;
            bool isDetect = false;
            {
                std::lock_guard<std::mutex> lock(mStateMutex);
                isDetect = mIsDetectingInteraction;
                if (isDetect) {
                    mIsDetectingInteraction = false;
                    if (fid == 0) {
                        mSuppressNextCancelError = true;
                    }
                }
            }
            if (isDetect) {
                ALOGD("onInteractionDetected(fid=%u)", fid);
                mCb->onInteractionDetected();
                if (fid == 0) {
                    // Huy ngam phien authenticate tren legacy HAL ngoai luong callback
                    std::weak_ptr<Session> weakSelf = ref<Session>();
                    std::thread([weakSelf]() {
                        if (auto self = weakSelf.lock()) {
                            self->cancelPendingDetectAuth();
                        }
                    }).detach();
                }
                return;
            }
            ALOGD("onAuthenticated(fid=%u, gid=%u)", fid, msg->data.authenticated.finger.gid);
            if (fid != 0) {
                HardwareAuthToken authToken;
                translate(msg->data.authenticated.hat, authToken);
                mCb->onAuthenticationSucceeded(static_cast<int32_t>(fid), authToken);
                mLockoutTracker.reset(true);
            } else {
                mCb->onAuthenticationFailed();
                mLockoutTracker.addFailedAttempt();
                checkSensorLockout();
            }
        } break;
        case FINGERPRINT_TEMPLATE_ENUMERATING: {
            ALOGD("onEnumerate(fid=%d, gid=%d, rem=%d)", msg->data.enumerated.finger.fid,
                  msg->data.enumerated.finger.gid, msg->data.enumerated.remaining_templates);
            std::vector<int32_t> completed;
            bool done = false;
            {
                std::lock_guard<std::mutex> lock(mStateMutex);
                if (msg->data.enumerated.finger.fid != 0) {
                    mEnumeratedEnrollments.push_back(msg->data.enumerated.finger.fid);
                }
                if (msg->data.enumerated.remaining_templates == 0) {
                    completed = std::move(mEnumeratedEnrollments);
                    mEnumeratedEnrollments.clear();
                    done = true;
                }
            }
            if (done) {
                mCb->onEnrollmentsEnumerated(completed);
            }
        } break;
    }
}

}  // namespace aidl::android::hardware::biometrics::fingerprint
