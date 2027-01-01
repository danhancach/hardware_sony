/*
 * SPDX-License-Identifier: Apache-2.0
 */

#include "CancellationSignal.h"
#include "Session.h"

namespace aidl::android::hardware::biometrics::fingerprint {

CancellationSignal::CancellationSignal(std::weak_ptr<Session> session)
    : mSession(std::move(session)) {}

ndk::ScopedAStatus CancellationSignal::cancel() {
    if (auto session = mSession.lock(); session && !session->isClosed()) {
        return session->cancel();
    }
    return ndk::ScopedAStatus::ok();
}

}  // namespace aidl::android::hardware::biometrics::fingerprint
