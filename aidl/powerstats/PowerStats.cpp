// SPDX-License-Identifier: Apache-2.0

#include "PowerStats.h"

#include <android-base/file.h>
#include <android-base/logging.h>

#include <algorithm>
#include <cctype>
#include <numeric>
#include <sstream>

namespace aidl {
namespace android {
namespace hardware {
namespace power {
namespace stats {

namespace {

constexpr const char* kSocSleepStatsPath =
        "/sys/devices/platform/soc/c3f0000.soc-sleep-stats/soc_sleep_stats";
constexpr const char* kSubsystemSleepStatsPath =
        "/sys/devices/platform/soc/c3f0000.soc-sleep-stats/subsystem_sleep_stats";

}  // namespace

std::string PowerStats::toUpper(std::string s) {
    std::transform(s.begin(), s.end(), s.begin(),
                   [](unsigned char c) { return static_cast<char>(std::toupper(c)); });
    return s;
}

bool PowerStats::readStatRecords(const std::string& path, std::vector<StatRecord>* out) {
    std::string content;
    if (!::android::base::ReadFileToString(path, &content)) {
        return false;
    }

    out->clear();
    std::istringstream iss(content);
    std::string line;
    while (std::getline(iss, line)) {
        if (line.empty()) {
            continue;
        }
        std::istringstream lineStream(line);
        StatRecord rec;
        int64_t lastExitedMs = 0;
        if (!(lineStream >> rec.name >> rec.count >> rec.lastEnteredMs >> lastExitedMs >>
              rec.accumulatedMs)) {
            continue;
        }
        rec.name = toUpper(std::move(rec.name));
        out->emplace_back(std::move(rec));
    }
    return !out->empty();
}

PowerStats::PowerStats() {
    std::vector<StatRecord> socRecords;
    if (readStatRecords(kSocSleepStatsPath, &socRecords)) {
        std::vector<State> socStates;
        int32_t stateId = 0;
        for (const auto& rec : socRecords) {
            mSocStateIds[rec.name] = stateId;
            socStates.push_back(State{.id = stateId++, .name = rec.name});
        }
        mSocEntityId = static_cast<int32_t>(mPowerEntityInfos.size());
        mPowerEntityInfos.push_back(PowerEntity{
                .id = mSocEntityId,
                .name = "SoC",
                .states = std::move(socStates),
        });
    } else {
        LOG(WARNING) << "Khong doc duoc sysfs SoC sleep stats luc khoi tao: " << kSocSleepStatsPath;
    }

    std::vector<StatRecord> ssRecords;
    if (readStatRecords(kSubsystemSleepStatsPath, &ssRecords)) {
        for (const auto& rec : ssRecords) {
            const int32_t id = static_cast<int32_t>(mPowerEntityInfos.size());
            mPowerEntityInfos.push_back(PowerEntity{
                    .id = id,
                    .name = rec.name,
                    .states = {State{.id = 0, .name = "SLEEP"}},
            });
        }
    } else {
        LOG(WARNING) << "Khong doc duoc sysfs subsystem sleep stats luc khoi tao: "
                     << kSubsystemSleepStatsPath;
    }
}

ndk::ScopedAStatus PowerStats::getPowerEntityInfo(std::vector<PowerEntity>* _aidl_return) {
    *_aidl_return = mPowerEntityInfos;
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus PowerStats::getStateResidency(const std::vector<int32_t>& in_powerEntityIds,
                                                 std::vector<StateResidencyResult>* _aidl_return) {
    if (mPowerEntityInfos.empty()) {
        return ndk::ScopedAStatus::ok();
    }

    std::vector<int32_t> targetIds;
    if (in_powerEntityIds.empty()) {
        targetIds.resize(mPowerEntityInfos.size());
        std::iota(targetIds.begin(), targetIds.end(), 0);
    } else {
        for (const int32_t id : in_powerEntityIds) {
            if (id < 0 || id >= static_cast<int32_t>(mPowerEntityInfos.size())) {
                return ndk::ScopedAStatus(AStatus_fromExceptionCode(EX_ILLEGAL_ARGUMENT));
            }
        }
        targetIds = in_powerEntityIds;
    }

    bool needSoc = false;
    bool needSubsystems = false;
    for (const int32_t id : targetIds) {
        if (id == mSocEntityId) {
            needSoc = true;
        } else {
            needSubsystems = true;
        }
    }

    std::vector<StateResidency> socResidencies;
    if (needSoc) {
        std::vector<StatRecord> socRecords;
        if (readStatRecords(kSocSleepStatsPath, &socRecords)) {
            for (const auto& rec : socRecords) {
                auto it = mSocStateIds.find(rec.name);
                if (it != mSocStateIds.end()) {
                    socResidencies.push_back(StateResidency{
                            .id = it->second,
                            .totalTimeInStateMs = rec.accumulatedMs,
                            .totalStateEntryCount = rec.count,
                            .lastEntryTimestampMs = rec.lastEnteredMs,
                    });
                }
            }
        }
    }

    std::unordered_map<std::string, StateResidency> ssResidencies;
    if (needSubsystems) {
        std::vector<StatRecord> ssRecords;
        if (readStatRecords(kSubsystemSleepStatsPath, &ssRecords)) {
            for (const auto& rec : ssRecords) {
                ssResidencies[rec.name] = StateResidency{
                        .id = 0,
                        .totalTimeInStateMs = rec.accumulatedMs,
                        .totalStateEntryCount = rec.count,
                        .lastEntryTimestampMs = rec.lastEnteredMs,
                };
            }
        }
    }

    for (const int32_t id : targetIds) {
        if (id == mSocEntityId) {
            if (!socResidencies.empty()) {
                _aidl_return->push_back(StateResidencyResult{
                        .id = id,
                        .stateResidencyData = socResidencies,
                });
            }
        } else {
            auto it = ssResidencies.find(mPowerEntityInfos[id].name);
            if (it != ssResidencies.end()) {
                _aidl_return->push_back(StateResidencyResult{
                        .id = id,
                        .stateResidencyData = {it->second},
                });
            }
        }
    }

    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus PowerStats::getEnergyConsumerInfo(std::vector<EnergyConsumer>* _aidl_return) {
    _aidl_return->clear();
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus PowerStats::getEnergyConsumed(const std::vector<int32_t>& /*in_energyConsumerIds*/,
                                                 std::vector<EnergyConsumerResult>* _aidl_return) {
    _aidl_return->clear();
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus PowerStats::getEnergyMeterInfo(std::vector<Channel>* _aidl_return) {
    _aidl_return->clear();
    return ndk::ScopedAStatus::ok();
}

ndk::ScopedAStatus PowerStats::readEnergyMeter(const std::vector<int32_t>& /*in_channelIds*/,
                                               std::vector<EnergyMeasurement>* _aidl_return) {
    _aidl_return->clear();
    return ndk::ScopedAStatus::ok();
}

}  // namespace stats
}  // namespace power
}  // namespace hardware
}  // namespace android
}  // namespace aidl
