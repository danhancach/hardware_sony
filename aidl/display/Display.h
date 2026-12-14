// Copyright (C) 2026 The LineageOS Project
// SPDX-License-Identifier: Apache-2.0

#pragma once

#include <aidl/vendor/semc/hardware/aidldisplay/BnDisplay.h>
#include <aidl/vendor/semc/hardware/aidldisplay/IDisplayCallback.h>
#include <aidl/vendor/semc/hardware/aidldisplay/PccLimits.h>
#include <aidl/vendor/semc/hardware/aidldisplay/PccMatrix.h>

#include <memory>
#include <mutex>

namespace aidl::vendor::semc::hardware::aidldisplay {

class Display : public BnDisplay {
  public:
    Display();

    ndk::ScopedAStatus get_primary_pcc_matrix(PccMatrix* _aidl_return) override;
    ndk::ScopedAStatus get_wp_limits_pcc(PccLimits* _aidl_return) override;
    ndk::ScopedAStatus notify_ambientlight_value(double in_value, int32_t* _aidl_return) override;
    ndk::ScopedAStatus notify_hbm_status(int32_t in_index, int32_t* _aidl_return) override;
    ndk::ScopedAStatus notify_sbm_status(int32_t in_index, int32_t* _aidl_return) override;
    ndk::ScopedAStatus registerCallback(
            const std::shared_ptr<IDisplayCallback>& in_iDisplayCallback) override;
    ndk::ScopedAStatus save_primary_pcc_matrix(const PccMatrix& in_pccMatrix,
                                               int32_t* _aidl_return) override;
    ndk::ScopedAStatus set_color_mode(int32_t in_index, int32_t* _aidl_return) override;
    ndk::ScopedAStatus set_hdr_tm_mode(bool in_enable, int32_t* _aidl_return) override;
    ndk::ScopedAStatus set_primary_pcc_matrix(const PccMatrix& in_pccMatrix,
                                              int32_t* _aidl_return) override;
    ndk::ScopedAStatus set_sspp_color_mode(int32_t in_index, int32_t* _aidl_return) override;
    ndk::ScopedAStatus setup(int32_t* _aidl_return) override;

  private:
    bool readFactoryPccFromTa();
    void calcPccCoef();
    bool loadPccPrimary();
    bool savePccPrimaryToProp();
    bool setPrimaryPccToProp();
    void calcPccOutput();
    void applyPccMatrix();
    void loadInitialStateLocked();

    std::mutex mLock;
    int32_t mMode = 0;
    std::shared_ptr<IDisplayCallback> mCallback;
    PccMatrix mPccPrimary[2]{};
    PccMatrix mPccFactory{1.0f, 1.0f, 1.0f};
    PccMatrix mPccCoef{0.0f, 0.0f, 0.0f};
    PccMatrix mPccOutput{1.0f, 1.0f, 1.0f};
};

}  // namespace aidl::vendor::semc::hardware::aidldisplay
