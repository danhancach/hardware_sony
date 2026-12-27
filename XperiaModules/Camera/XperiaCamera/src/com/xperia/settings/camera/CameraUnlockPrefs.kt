/*
 * Copyright (C) 2026 XperiaLabs Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.camera

import android.os.SystemProperties

object CameraUnlockPrefs {
    private const val PREFIX = "persist.somc.cam."

    private val OVERRIDE_KEYS = listOf(
        "compat", "debug", "hybrid_zoom", "super_res", "still_hdr", "mfnr",
        "low_light", "hq_snap", "video_stab", "video_hdr", "video_iso_smooth",
        "eye_af", "color_tone", "cinema", "product_review", "af_drive",
        "skin_smooth", "power_save", "logical_mode", "bokeh"
    )

    private val GCAM_SAFE_DEFAULTS = mapOf(
        "compat" to 1,
        "hybrid_zoom" to 1,
        "super_res" to 2,
        "mfnr" to 1,
        "hq_snap" to 1,
        "eye_af" to 2
    )

    private val SONY_FULL_DEFAULTS = mapOf(
        "compat" to 1,
        "hybrid_zoom" to 1,
        "super_res" to 2,
        "still_hdr" to 2,
        "mfnr" to 1,
        "low_light" to 1,
        "hq_snap" to 1,
        "video_stab" to 2,
        "video_hdr" to 1,
        "video_iso_smooth" to 1,
        "eye_af" to 1
    )

    fun isEnabled(): Boolean = SystemProperties.getBoolean("${PREFIX}enable", true)

    fun setEnabled(enabled: Boolean) {
        SystemProperties.set("${PREFIX}enable", if (enabled) "1" else "0")
    }

    fun getPreset(): String {
        val v = SystemProperties.get("${PREFIX}preset", "gcam_safe")
        return if (v.isNullOrEmpty()) "gcam_safe" else v
    }

    fun applyPreset(preset: String) {
        SystemProperties.set("${PREFIX}preset", preset)
        // Xoa override rieng le khi chuyen ve preset chuan de ap dung dung cau hinh
        if (preset != "custom") {
            for (k in OVERRIDE_KEYS) {
                SystemProperties.set("${PREFIX}$k", "")
            }
        }
    }

    fun getEffectiveInt(key: String, fallback: Int = 0): Int {
        val raw = SystemProperties.get("${PREFIX}$key", "")
        if (!raw.isNullOrEmpty()) {
            raw.toIntOrNull()?.let { return it }
        }
        return when (getPreset()) {
            "gcam_safe" -> GCAM_SAFE_DEFAULTS[key] ?: fallback
            "sony_full" -> SONY_FULL_DEFAULTS[key] ?: fallback
            "off" -> if (key == "compat") 1 else fallback
            else -> fallback
        }
    }

    fun setInt(key: String, value: Int) {
        SystemProperties.set("${PREFIX}$key", value.toString())
    }

    fun resetAll() {
        for (k in OVERRIDE_KEYS) {
            SystemProperties.set("${PREFIX}$k", "")
        }
        SystemProperties.set("${PREFIX}enable", "1")
        SystemProperties.set("${PREFIX}preset", "gcam_safe")
    }
}
