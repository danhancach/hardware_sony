/*
 * Copyright (C) 2026 XperiaLabs Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.storage

import android.os.Bundle
import com.xperia.settings.ui.XperiaCollapsingToolbarBaseActivity

class StorageSettingsActivity : XperiaCollapsingToolbarBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.storage_settings_title)
        val contentFrame = com.android.settingslib.collapsingtoolbar.R.id.content_frame
        if (supportFragmentManager.findFragmentById(contentFrame) == null) {
            supportFragmentManager.beginTransaction()
                .replace(contentFrame, StorageSettingsFragment())
                .commit()
        }
    }
}
