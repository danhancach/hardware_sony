/*
 * Copyright (C) 2024 XperiaLabs Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.display

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat

import com.xperia.settings.preferences.SecureSettingSwitchPreference

class DisplaySettingsController(context: Context) {
    private val appContext = context.applicationContext

    init {
        DisplayModeInitializer.ensureInitialized(appContext)
    }

    val creatorModeUtils: CreatorModeUtils = CreatorModeUtils.get(appContext)
    val xrealityModeUtils: XRealityModeUtils = XRealityModeUtils(appContext)

    private var suppressPreferenceChange = false

    fun bind(fragment: PreferenceFragmentCompat) {
        val autoEnabled = DisplayModeSettings.isAutoEnabled(appContext)
        val listener = fragment as Preference.OnPreferenceChangeListener

        fragment.findPreference<SecureSettingSwitchPreference>(AUTO_MODE_KEY)?.let {
            it.isChecked = autoEnabled
            it.onPreferenceChangeListener = listener
        }

        fragment.findPreference<Preference>(AUTO_CREATOR_APPS_KEY)?.let {
            it.isEnabled = autoEnabled
            it.setOnPreferenceClickListener {
                val ctx = fragment.requireContext()
                ctx.startActivity(Intent(ctx, AutoCreatorAppsActivity::class.java))
                true
            }
        }
        refreshAutoCreatorAppsSummary(fragment)

        fragment.findPreference<SecureSettingSwitchPreference>(CREATOR_MODE_KEY)?.let {
            it.isChecked = autoEnabled || creatorModeUtils.isEnabled
            it.isEnabled = !autoEnabled
            it.onPreferenceChangeListener = listener
        }

        fragment.findPreference<SecureSettingSwitchPreference>(XREALITY_MODE_KEY)?.let {
            it.isChecked = autoEnabled || xrealityModeUtils.isEnabled
            it.isEnabled = !autoEnabled
            it.onPreferenceChangeListener = listener
        }
    }

    fun onPreferenceChange(
        fragment: PreferenceFragmentCompat,
        preference: Preference,
        newValue: Any?,
    ): Boolean {
        if (suppressPreferenceChange) return true
        val enabled = newValue as Boolean
        when (preference.key) {
            AUTO_MODE_KEY -> {
                if (enabled) {
                    DisplayModeSettings.setAutoEnabled(appContext, true)
                    DisplayModeSettings.setCreatorEnabled(appContext, true)
                    DisplayModeSettings.setXRealityEnabled(appContext, true)
                    setSwitchState(fragment, CREATOR_MODE_KEY, checked = true, enabled = false)
                    setSwitchState(fragment, XREALITY_MODE_KEY, checked = true, enabled = false)
                    fragment.findPreference<Preference>(AUTO_CREATOR_APPS_KEY)?.isEnabled = true
                    AutoDisplayModeController.get(appContext).start()
                } else {
                    AutoDisplayModeController.get(appContext).stop()
                    DisplayModeSettings.setAutoEnabled(appContext, false)
                    creatorModeUtils.setMode(false)
                    xrealityModeUtils.setMode(false)
                    setSwitchState(fragment, CREATOR_MODE_KEY, checked = false, enabled = true)
                    setSwitchState(fragment, XREALITY_MODE_KEY, checked = false, enabled = true)
                    fragment.findPreference<Preference>(AUTO_CREATOR_APPS_KEY)?.isEnabled = false
                }
            }
            CREATOR_MODE_KEY -> {
                if (DisplayModeSettings.isAutoEnabled(appContext)) return false
                if (enabled) {
                    val hadXrEnabled = xrealityModeUtils.isEnabled
                    if (!xrealityModeUtils.setMode(false)) return false
                    if (hadXrEnabled) {
                        setSwitchState(fragment, XREALITY_MODE_KEY, checked = false)
                    }
                }
                if (!creatorModeUtils.setMode(enabled)) return false
            }
            XREALITY_MODE_KEY -> {
                if (DisplayModeSettings.isAutoEnabled(appContext)) return false
                if (enabled && creatorModeUtils.isEnabled) {
                    if (!creatorModeUtils.setMode(false)) return false
                    setSwitchState(fragment, CREATOR_MODE_KEY, checked = false)
                }
                if (!xrealityModeUtils.setMode(enabled)) return false
            }
        }
        return true
    }

    fun refreshAutoCreatorAppsSummary(fragment: PreferenceFragmentCompat) {
        val pref = fragment.findPreference<Preference>(AUTO_CREATOR_APPS_KEY) ?: return
        val selected = DisplayModeSettings.getAutoCreatorApps(appContext)
        val launchIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val installedPkgs = appContext.packageManager
            .queryIntentActivities(launchIntent, PackageManager.ResolveInfoFlags.of(0))
            .mapNotNull { it.activityInfo?.packageName }
            .toSet()
        val activeCount = selected.count { it in installedPkgs && it != appContext.packageName }
        pref.summary = if (activeCount > 0) {
            appContext.getString(R.string.display_auto_apps_summary_count, activeCount)
        } else {
            appContext.getString(R.string.display_auto_apps_summary_empty)
        }
    }

    private fun setSwitchState(
        fragment: PreferenceFragmentCompat,
        key: String,
        checked: Boolean,
        enabled: Boolean? = null,
    ) {
        suppressPreferenceChange = true
        try {
            fragment.findPreference<SecureSettingSwitchPreference>(key)?.let {
                it.isChecked = checked
                if (enabled != null) {
                    it.isEnabled = enabled
                }
            }
        } finally {
            suppressPreferenceChange = false
        }
    }
}
