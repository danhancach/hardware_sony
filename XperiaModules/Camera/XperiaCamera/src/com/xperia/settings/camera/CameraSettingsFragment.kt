/*
 * Copyright (C) 2026 XperiaLabs Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.camera

import android.os.Bundle
import android.widget.Toast
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.SwitchPreferenceCompat
import com.android.settingslib.widget.MainSwitchPreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment

class CameraSettingsFragment : SettingsBasePreferenceFragment(),
    Preference.OnPreferenceChangeListener {

    private val switchBindings = mapOf(
        "somc_cam_compat" to ("compat" to 1),
        "somc_cam_hybrid_zoom" to ("hybrid_zoom" to 0),
        "somc_cam_mfnr" to ("mfnr" to 0),
        "somc_cam_hq_snap" to ("hq_snap" to 0),
        "somc_cam_low_light" to ("low_light" to 0),
        "somc_cam_video_hdr" to ("video_hdr" to 0),
        "somc_cam_video_iso_smooth" to ("video_iso_smooth" to 0),
        "somc_cam_product_review" to ("product_review" to 0),
        "somc_cam_debug" to ("debug" to 0)
    )

    private val listBindings = mapOf(
        "somc_cam_super_res" to ("super_res" to 0),
        "somc_cam_still_hdr" to ("still_hdr" to 0),
        "somc_cam_video_stab" to ("video_stab" to 0),
        "somc_cam_eye_af" to ("eye_af" to 0),
        "somc_cam_color_tone" to ("color_tone" to 0),
        "somc_cam_cinema" to ("cinema" to 0),
        "somc_cam_bokeh_strength" to ("bokeh" to 50),
        "somc_cam_skin_smooth" to ("skin_smooth" to 0),
        "somc_cam_af_drive" to ("af_drive" to -1),
        "somc_cam_power_save" to ("power_save" to 0)
    )

    private val featureCategories = listOf(
        "cat_general", "cat_photo", "cat_video", "cat_af_effects", "cat_advanced"
    )

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.camera_settings, rootKey)

        findPreference<MainSwitchPreference>("somc_cam_enable")?.onPreferenceChangeListener = this
        findPreference<ListPreference>("somc_cam_preset")?.onPreferenceChangeListener = this
        findPreference<SwitchPreferenceCompat>("somc_cam_bokeh_mode")?.onPreferenceChangeListener = this

        for (key in switchBindings.keys) {
            findPreference<SwitchPreferenceCompat>(key)?.onPreferenceChangeListener = this
        }
        for (key in listBindings.keys) {
            findPreference<ListPreference>(key)?.onPreferenceChangeListener = this
        }

        findPreference<Preference>("somc_cam_reset")?.setOnPreferenceClickListener {
            CameraUnlockPrefs.resetAll()
            syncAllPreferences()
            Toast.makeText(requireContext(), R.string.camera_reset_done, Toast.LENGTH_SHORT).show()
            true
        }

        syncAllPreferences()
    }

    private fun syncAllPreferences() {
        val enabled = CameraUnlockPrefs.isEnabled()
        findPreference<MainSwitchPreference>("somc_cam_enable")?.isChecked = enabled
        findPreference<ListPreference>("somc_cam_preset")?.value = CameraUnlockPrefs.getPreset()

        for ((prefKey, spec) in switchBindings) {
            val (propKey, fallback) = spec
            findPreference<SwitchPreferenceCompat>(prefKey)?.isChecked =
                CameraUnlockPrefs.getEffectiveInt(propKey, fallback) != 0
        }

        for ((prefKey, spec) in listBindings) {
            val (propKey, fallback) = spec
            findPreference<ListPreference>(prefKey)?.value =
                CameraUnlockPrefs.getEffectiveInt(propKey, fallback).toString()
        }

        val bokehOn = CameraUnlockPrefs.getEffectiveInt("logical_mode", 0) == 2
        findPreference<SwitchPreferenceCompat>("somc_cam_bokeh_mode")?.isChecked = bokehOn

        for (catKey in featureCategories) {
            findPreference<PreferenceCategory>(catKey)?.isEnabled = enabled
        }
        findPreference<ListPreference>("somc_cam_bokeh_strength")?.isEnabled = enabled && bokehOn
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any?): Boolean {
        when (preference.key) {
            "somc_cam_enable" -> {
                val checked = newValue as? Boolean ?: return false
                CameraUnlockPrefs.setEnabled(checked)
                syncAllPreferences()
                return true
            }
            "somc_cam_preset" -> {
                val preset = newValue as? String ?: return false
                CameraUnlockPrefs.applyPreset(preset)
                syncAllPreferences()
                return true
            }
            "somc_cam_bokeh_mode" -> {
                val checked = newValue as? Boolean ?: return false
                CameraUnlockPrefs.setInt("logical_mode", if (checked) 2 else 0)
                findPreference<ListPreference>("somc_cam_bokeh_strength")?.isEnabled =
                    CameraUnlockPrefs.isEnabled() && checked
                return true
            }
        }

        switchBindings[preference.key]?.let { (propKey, _) ->
            val checked = newValue as? Boolean ?: return false
            CameraUnlockPrefs.setInt(propKey, if (checked) 1 else 0)
            return true
        }

        listBindings[preference.key]?.let { (propKey, _) ->
            val intVal = (newValue as? String)?.toIntOrNull() ?: return false
            CameraUnlockPrefs.setInt(propKey, intVal)
            return true
        }

        return false
    }
}
