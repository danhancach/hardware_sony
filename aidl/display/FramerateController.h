// Copyright (C) 2026 The LineageOS Project
// SPDX-License-Identifier: Apache-2.0

#pragma once

#include <aidl/vendor/semc/hardware/aidldisplay/BnFramerateController.h>

namespace aidl::vendor::semc::hardware::aidldisplay {

class FramerateController : public BnFramerateController {
  public:
    ndk::ScopedAStatus set_displayport_mode(int32_t in_index, int32_t* _aidl_return) override;
    ndk::ScopedAStatus set_hmd_mode(int32_t in_mode, int32_t* _aidl_return) override;
};

}  // namespace aidl::vendor::semc::hardware::aidldisplay
