/*
 * Copyright (C) 2026 XperiaLabs Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.storage

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class SdCardEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        // Cap nhat danh sach UUID the microSD ngay khi boot hoac gan/thao the
        SdRedirectPrefs.syncKnownSdVolumes(context)
    }
}
