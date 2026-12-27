/*
 * Copyright (C) 2026 XperiaLabs Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.camera

import android.app.Application
import com.google.android.material.color.DynamicColors

class XperiaCameraApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Ap dung Dynamic Color cho toan bo activity trong app
        DynamicColors.applyToActivitiesIfAvailable(this)
    }
}
