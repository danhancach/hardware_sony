/*
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <aidl/android/hardware/keymaster/HardwareAuthToken.h>
#include <endian.h>
#include <hardware/hw_auth_token.h>

#include <algorithm>
#include <iterator>

namespace aidl::android::hardware::biometrics::fingerprint {

// Chuyen doi HAT tu AIDL (host order) sang legacy HAL (network byte order)
inline void translate(const ::aidl::android::hardware::keymaster::HardwareAuthToken& authToken,
                      hw_auth_token_t& hat) {
    hat.version = HW_AUTH_TOKEN_VERSION;
    hat.challenge = authToken.challenge;
    hat.user_id = authToken.userId;
    hat.authenticator_id = authToken.authenticatorId;
    hat.authenticator_type = htobe32(static_cast<uint32_t>(authToken.authenticatorType));
    hat.timestamp = htobe64(authToken.timestamp.milliSeconds);
    std::copy(authToken.mac.begin(), authToken.mac.end(), hat.hmac);
}

// Chuyen doi HAT tu legacy HAL (network byte order) sang AIDL (host order)
inline void translate(const hw_auth_token_t& hat,
                      ::aidl::android::hardware::keymaster::HardwareAuthToken& authToken) {
    authToken.challenge = hat.challenge;
    authToken.userId = hat.user_id;
    authToken.authenticatorId = hat.authenticator_id;
    authToken.authenticatorType =
            static_cast<::aidl::android::hardware::keymaster::HardwareAuthenticatorType>(
                    be32toh(hat.authenticator_type));
    authToken.timestamp.milliSeconds = be64toh(hat.timestamp);
    authToken.mac.assign(std::begin(hat.hmac), std::end(hat.hmac));
}

}  // namespace aidl::android::hardware::biometrics::fingerprint
