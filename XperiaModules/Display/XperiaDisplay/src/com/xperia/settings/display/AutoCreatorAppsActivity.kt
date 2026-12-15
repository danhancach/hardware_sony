/*
 * Copyright (C) 2026 XperiaLabs Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.display

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.SwitchPreferenceCompat
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import com.xperia.settings.ui.XperiaCollapsingToolbarBaseActivity

/**
 * Man hinh chon danh sach ung dung tu dong chuyen sang Creator Mode khi bat Auto.
 */
class AutoCreatorAppsActivity : XperiaCollapsingToolbarBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.display_auto_apps_title)
        val contentFrame = com.android.settingslib.collapsingtoolbar.R.id.content_frame
        if (supportFragmentManager.findFragmentById(contentFrame) == null) {
            supportFragmentManager.beginTransaction()
                .replace(contentFrame, AutoCreatorAppsFragment())
                .commitNow()
        }
    }
}

class AutoCreatorAppsFragment : SettingsBasePreferenceFragment() {

    private val selectedPackages = mutableSetOf<String>()

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        val ctx = requireContext()
        preferenceScreen = preferenceManager.createPreferenceScreen(ctx)
        rebuildPreferences()
    }

    private fun rebuildPreferences() {
        val ctx = requireContext()
        val screen = preferenceScreen ?: return
        screen.removeAll()

        selectedPackages.clear()
        selectedPackages.addAll(DisplayModeSettings.getAutoCreatorApps(ctx))

        val resetPref = Preference(ctx).apply {
            key = KEY_RESET_DEFAULTS
            isIconSpaceReserved = false
            title = getString(R.string.display_auto_apps_reset)
            summary = getString(R.string.display_auto_apps_reset_summary)
            setOnPreferenceClickListener {
                DisplayModeSettings.resetAutoCreatorApps(ctx)
                AutoDisplayModeController.get(ctx).reloadCreatorApps()
                rebuildPreferences()
                true
            }
        }
        screen.addPreference(resetPref)

        val appsCategory = PreferenceCategory(ctx).apply {
            isIconSpaceReserved = false
            title = getString(R.string.display_auto_apps_title)
        }
        screen.addPreference(appsCategory)

        val pm = ctx.packageManager
        val launchIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(launchIntent, PackageManager.ResolveInfoFlags.of(0))

        val uniqueApps = linkedMapOf<String, CharSequence>()
        val icons = hashMapOf<String, android.graphics.drawable.Drawable>()
        for (info in resolved) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == ctx.packageName || pkg in uniqueApps) continue
            uniqueApps[pkg] = info.loadLabel(pm)
            icons[pkg] = info.loadIcon(pm)
        }

        val sorted = uniqueApps.entries.sortedWith(
            compareByDescending<Map.Entry<String, CharSequence>> { it.key in selectedPackages }
                .thenBy { it.value.toString().lowercase() }
        )

        for ((pkg, label) in sorted) {
            val switchPref = SwitchPreferenceCompat(ctx).apply {
                key = pkg
                isPersistent = false
                title = label
                summary = pkg
                icon = icons[pkg]
                isChecked = pkg in selectedPackages
                setOnPreferenceChangeListener { _, newValue ->
                    val enabled = newValue as Boolean
                    if (enabled) {
                        selectedPackages.add(pkg)
                    } else {
                        selectedPackages.remove(pkg)
                    }
                    DisplayModeSettings.setAutoCreatorApps(ctx, selectedPackages)
                    AutoDisplayModeController.get(ctx).reloadCreatorApps()
                    true
                }
            }
            appsCategory.addPreference(switchPref)
        }
    }

    companion object {
        private const val KEY_RESET_DEFAULTS = "auto_creator_apps_reset"
    }
}
