/*
 * Copyright (C) 2026 XperiaLabs Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.UserHandle
import android.util.Log
import java.io.File
import java.io.FileInputStream

/**
 * Tu dong cai dat cac APK trong /product/etc/deletable-app
 * vao /data/app mot lan duy nhat sau clean flash hoac factory reset.
 */
object DeletableAppInstaller {
    private const val TAG = "DeletableAppInstaller"
    private const val PREFS_NAME = "deletable_apps"
    private const val KEY_PREFIX = "handled_"
    private const val DELETABLE_DIR = "/product/etc/deletable-app"

    fun installPendingApps(context: Context) {
        if (UserHandle.myUserId() != 0) {
            return
        }

        val apkFiles = collectApks()
        if (apkFiles.isEmpty()) {
            return
        }

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val pm = context.packageManager
        val flags = PackageManager.PackageInfoFlags.of(0)
        val seenPackages = mutableSetOf<String>()

        for (apk in apkFiles) {
            val pkgName = pm.getPackageArchiveInfo(apk.absolutePath, flags)?.packageName
            if (pkgName.isNullOrEmpty()) {
                Log.w(TAG, "Khong doc duoc packageName tu ${apk.absolutePath}")
                continue
            }

            if (!seenPackages.add(pkgName)) {
                continue
            }

            if (prefs.getBoolean(KEY_PREFIX + pkgName, false)) {
                continue
            }

            if (isPackageInstalled(pm, pkgName, flags)) {
                markHandled(context, pkgName)
                continue
            }

            installApk(context, pkgName, apk)
        }
    }

    fun markHandled(context: Context, packageName: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PREFIX + packageName, true)
            .apply()
    }

    private fun collectApks(): List<File> {
        val root = File(DELETABLE_DIR)
        if (!root.isDirectory) {
            return emptyList()
        }
        return root.walkTopDown()
            .maxDepth(2)
            .filter { it.isFile && it.name.endsWith(".apk", ignoreCase = true) }
            .sortedBy { it.absolutePath }
            .toList()
    }

    private fun isPackageInstalled(
        pm: PackageManager,
        packageName: String,
        flags: PackageManager.PackageInfoFlags,
    ): Boolean {
        return try {
            pm.getPackageInfo(packageName, flags)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun installApk(context: Context, packageName: String, apk: File) {
        val installer = context.packageManager.packageInstaller
        var sessionId = -1
        var session: PackageInstaller.Session? = null
        try {
            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL
            ).apply {
                setAppPackageName(packageName)
                setSize(apk.length())
            }
            sessionId = installer.createSession(params)
            session = installer.openSession(sessionId)

            session.openWrite("base.apk", 0, apk.length()).use { out ->
                FileInputStream(apk).use { input ->
                    input.copyTo(out)
                }
                session.fsync(out)
            }

            val callbackIntent = Intent(context, DeletableAppInstallReceiver::class.java).apply {
                putExtra(DeletableAppInstallReceiver.EXTRA_PACKAGE_NAME, packageName)
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                packageName.hashCode(),
                callbackIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )

            session.commit(pendingIntent.intentSender)
            Log.i(TAG, "Da gui yeu cau cai dat $packageName tu ${apk.absolutePath}")
        } catch (e: Exception) {
            Log.w(TAG, "Loi khi cai dat $packageName tu ${apk.absolutePath}", e)
            try {
                if (session != null) {
                    session.abandon()
                } else if (sessionId >= 0) {
                    installer.abandonSession(sessionId)
                }
            } catch (_: Exception) {
            }
        } finally {
            try {
                session?.close()
            } catch (_: Exception) {
            }
        }
    }
}
