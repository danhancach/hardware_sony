// SPDX-License-Identifier: Apache-2.0

#pragma once

#include <aidl/android/hardware/power/stats/BnPowerStats.h>

#include <cstdint>
#include <string>
#include <unordered_map>
#include <vector>

namespace aidl {
namespace android {
namespace hardware {
namespace power {
namespace stats {

/* PowerStats HAL doc state residency thuc te tu sysfs cua qcom_stats (RPMh/SMEM) */
class PowerStats : public BnPowerStats {
  public:
    PowerStats();

    ndk::ScopedAStatus getPowerEntityInfo(std::vector<PowerEntity>* _aidl_return) override;
    ndk::ScopedAStatus getStateResidency(const std::vector<int32_t>& in_powerEntityIds,
                                         std::vector<StateResidencyResult>* _aidl_return) override;
    ndk::ScopedAStatus getEnergyConsumerInfo(std::vector<EnergyConsumer>* _aidl_return) override;
    ndk::ScopedAStatus getEnergyConsumed(const std::vector<int32_t>& in_energyConsumerIds,
                                         std::vector<EnergyConsumerResult>* _aidl_return) override;
    ndk::ScopedAStatus getEnergyMeterInfo(std::vector<Channel>* _aidl_return) override;
    ndk::ScopedAStatus readEnergyMeter(const std::vector<int32_t>& in_channelIds,
                                       std::vector<EnergyMeasurement>* _aidl_return) override;

  private:
    struct StatRecord {
        std::string name;
        int64_t count = 0;
        int64_t lastEnteredMs = 0;
        int64_t accumulatedMs = 0;
    };

    static bool readStatRecords(const std::string& path, std::vector<StatRecord>* out);
    static std::string toUpper(std::string s);

    std::vector<PowerEntity> mPowerEntityInfos;
    int32_t mSocEntityId = -1;
    std::unordered_map<std::string, int32_t> mSocStateIds;
};

}  // namespace stats
}  // namespace power
}  // namespace hardware
}  // namespace android
}  // namespace aidl
