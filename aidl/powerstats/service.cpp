// SPDX-License-Identifier: Apache-2.0

#include "PowerStats.h"

#include <android-base/logging.h>
#include <android/binder_manager.h>
#include <android/binder_process.h>

using aidl::android::hardware::power::stats::PowerStats;

int main() {
    ABinderProcess_setThreadPoolMaxThreadCount(0);

    std::shared_ptr<PowerStats> powerStats = ndk::SharedRefBase::make<PowerStats>();
    const std::string instance = std::string(PowerStats::descriptor) + "/default";
    binder_status_t status =
            AServiceManager_addService(powerStats->asBinder().get(), instance.c_str());
    CHECK_EQ(status, STATUS_OK);

    ABinderProcess_joinThreadPool();
    return EXIT_FAILURE;  // Khong bao gio chay toi day
}
