/*
 * Copyright (C) 2026 XperiaLabs Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log

/**
 * Nhan ket qua cai dat tu PackageInstaller va danh dau da xu ly khi thanh cong.
 */
class DeletableAppInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE,
        )
        val packageName = intent.getStringExtra(EXTRA_PACKAGE_NAME)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)

        if (status == PackageInstaller.STATUS_SUCCESS) {
            if (!packageName.isNullOrEmpty()) {
                DeletableAppInstaller.markHandled(context.applicationContext, packageName)
                Log.i(TAG, "Cai dat thanh cong $packageName")
            }
        } else {
            Log.w(TAG, "Cai dat that bai $packageName: status=$status, msg=$message")
        }
    }

    companion object {
        private const val TAG = "DeletableAppInstallRcv"
        const val EXTRA_PACKAGE_NAME = "com.xperia.settings.EXTRA_DELETABLE_PACKAGE_NAME"
    }
}
