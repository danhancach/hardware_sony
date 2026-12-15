/*
 * Copyright (C) 2024 XperiaLabs Project
 * Copyright (C) 2022 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.display

import android.content.Context
import android.content.Intent
import android.os.SystemProperties
import android.os.UserHandle
import android.util.Log

/**
 * Dieu khien X1 for mobile (Video Image Enhancement) chuan stock 5 V:
 *   - Khong doi color mode man hinh (giu nguyen Standard 1_enhanced_p3)
 *   - Cap nhat persist.service.xrfm.mode (1/0) + broadcast toi SwiqiSystemService
 */
class XRealityModeUtils(private val context: Context) {
    private var initialized = false

    val isEnabled: Boolean
        get() = isEnabledInSettings(context)

    fun applyRuntimeMode(enabled: Boolean): Boolean {
        return try {
            applyXrfmMode(enabled)
            Log.i(TAG, "X1 for mobile runtime enabled=$enabled")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to set X1 for mobile runtime enabled=$enabled", e)
            false
        }
    }

    fun setMode(enabled: Boolean): Boolean {
        if (!applyRuntimeMode(enabled)) return false
        DisplayModeSettings.setXRealityEnabled(context, enabled)
        Log.i(TAG, "X-Reality / Video Image Enhancement enabled=$enabled")
        return true
    }

    private fun applyXrfmMode(enabled: Boolean) {
        SystemProperties.set(PROP_XRFM_MODE, if (enabled) "1" else "0")
        val intent = Intent(ACTION_XRFM_MODE_CHANGED).apply {
            setPackage(PACKAGE_SWIQI_SYSTEM_SERVICE)
        }
        context.applicationContext.sendBroadcastAsUser(
            intent,
            UserHandle.SYSTEM,
            PERMISSION_XRFM_MODE_CHANGED,
        )
    }

    fun ensureInitialized() {
        synchronized(this) {
            if (initialized) return
            initialized = true
        }
        initialize()
    }

    fun initialize() {
        Log.i(TAG, "XReality Mode controller setup")
        try {
            // Luon dong bo trang thai xrfm sau boot de SwiqiSystemService khop cai dat
            applyXrfmMode(isEnabled)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize X-Reality Mode", e)
        }
    }

    companion object {
        private const val TAG = "XRealityUtils"
        const val XREALITY_MODE_ENABLE = "xr_enable"
        const val SWITCH_XREALITY_MODE = "switchXRealityMode"

        private const val PROP_XRFM_MODE = "persist.service.xrfm.mode"
        private const val ACTION_XRFM_MODE_CHANGED = "com.sonymobile.XRFM_MODE_CHANGED"
        private const val PERMISSION_XRFM_MODE_CHANGED = "com.sonymobile.permission.XRFM_MODE_CHANGED"
        private const val PACKAGE_SWIQI_SYSTEM_SERVICE = "com.sonymobile.swiqisystemservice"

        fun isEnabledInSettings(context: Context): Boolean {
            return DisplayModeSettings.isXRealityEnabled(context)
        }

        fun resetInitialization() {
            // No singleton; DisplayModeInitializer creates a fresh instance after APK update.
        }
    }
}
