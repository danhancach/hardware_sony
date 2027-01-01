/*
 * Copyright (C) 2024 XperiaLabs Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.display

import android.content.Context
import android.os.UserHandle
import android.provider.Settings

/** Centralized persistence for the mutually exclusive display modes. */
object DisplayModeSettings {
    const val AUTO_ENABLE = "auto_display_enable"
    const val AUTO_SWITCH = "switchAutoMode"
    const val AUTO_CREATOR_APPS = "auto_creator_apps"
    const val CREATOR_ENABLE = "cm_enable"
    const val CREATOR_SWITCH = "switchCreatorMode"
    const val XREALITY_ENABLE = "xr_enable"
    const val XREALITY_SWITCH = "switchXRealityMode"
    const val PRE_CREATOR_COLOR_MODE = "pre_creator_color_mode"
    const val PRE_CREATOR_COLOR_MODE_UNSET = -1

    val DEFAULT_AUTO_CREATOR_APPS: Set<String> = setOf(
        "com.sonymobile.photopro",
        "com.sonymobile.cinemapro",
        "jp.co.sony.mc.videopro",
        "jp.co.sony.mc.cameraapp",
        "com.sonyericsson.android.camera3d",
        "com.google.android.apps.photos",
        "com.google.android.apps.photos.offline",
        "com.sonyericsson.album",
        "com.fm.media.gallery.sony",
        "com.netflix.mediaclient",
        "com.sonypicturescore.xperia",
        "com.amazon.avod.thirdpartyclient",
        "jp.co.sony.mc.videoeditor",
        "com.adobe.lrmobile",
        "com.niksoftware.snapseed",
    )

    fun isAutoEnabled(context: Context): Boolean {
        val resolver = context.contentResolver
        val switchVal = getNullableBoolean(resolver, AUTO_SWITCH)
        val enableVal = getNullableBoolean(resolver, AUTO_ENABLE)
        // Mac dinh bat Auto khi chua co gia tri trong Settings.Secure
        if (switchVal == null && enableVal == null) return true
        return (switchVal == true) || (enableVal == true)
    }

    fun isAutoConfigured(context: Context): Boolean {
        val resolver = context.contentResolver
        return getNullableBoolean(resolver, AUTO_SWITCH) != null ||
            getNullableBoolean(resolver, AUTO_ENABLE) != null
    }

    fun isCreatorEnabled(context: Context): Boolean {
        val resolver = context.contentResolver
        return getBoolean(resolver, CREATOR_SWITCH) || getBoolean(resolver, CREATOR_ENABLE)
    }

    fun isXRealityEnabled(context: Context): Boolean {
        val resolver = context.contentResolver
        return getBoolean(resolver, XREALITY_SWITCH) || getBoolean(resolver, XREALITY_ENABLE)
    }

    fun setAutoEnabled(context: Context, enabled: Boolean) {
        val resolver = context.contentResolver
        putBoolean(resolver, AUTO_ENABLE, enabled)
        putBoolean(resolver, AUTO_SWITCH, enabled)
    }

    fun setCreatorEnabled(context: Context, enabled: Boolean) {
        val resolver = context.contentResolver
        putBoolean(resolver, CREATOR_ENABLE, enabled)
        putBoolean(resolver, CREATOR_SWITCH, enabled)
    }

    fun setXRealityEnabled(context: Context, enabled: Boolean) {
        val resolver = context.contentResolver
        putBoolean(resolver, XREALITY_ENABLE, enabled)
        putBoolean(resolver, XREALITY_SWITCH, enabled)
    }

    fun getAutoCreatorApps(context: Context): Set<String> {
        val raw = Settings.Secure.getStringForUser(
            context.contentResolver,
            AUTO_CREATOR_APPS,
            UserHandle.USER_CURRENT,
        ) ?: return DEFAULT_AUTO_CREATOR_APPS
        if (raw.isEmpty()) return emptySet()
        return raw.split(',').mapNotNull { it.trim().takeIf(String::isNotEmpty) }.toSet()
    }

    fun setAutoCreatorApps(context: Context, packages: Set<String>) {
        val serialized = packages.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .sorted()
            .joinToString(",")
        Settings.Secure.putStringForUser(
            context.contentResolver,
            AUTO_CREATOR_APPS,
            serialized,
            UserHandle.USER_CURRENT,
        )
    }

    fun resetAutoCreatorApps(context: Context) {
        setAutoCreatorApps(context, DEFAULT_AUTO_CREATOR_APPS)
    }

    fun getPreCreatorColorMode(context: Context): Int {
        return Settings.Secure.getIntForUser(
            context.contentResolver,
            PRE_CREATOR_COLOR_MODE,
            PRE_CREATOR_COLOR_MODE_UNSET,
            UserHandle.USER_CURRENT,
        )
    }

    fun setPreCreatorColorMode(context: Context, colorMode: Int) {
        Settings.Secure.putIntForUser(
            context.contentResolver,
            PRE_CREATOR_COLOR_MODE,
            colorMode,
            UserHandle.USER_CURRENT,
        )
    }

    fun clearPreCreatorColorMode(context: Context) {
        setPreCreatorColorMode(context, PRE_CREATOR_COLOR_MODE_UNSET)
    }

    private fun getNullableBoolean(
        resolver: android.content.ContentResolver,
        key: String,
    ): Boolean? {
        val value = Settings.Secure.getIntForUser(resolver, key, -1, UserHandle.USER_CURRENT)
        return when (value) {
            -1 -> null
            0 -> false
            else -> true
        }
    }

    private fun getBoolean(resolver: android.content.ContentResolver, key: String): Boolean {
        return Settings.Secure.getIntForUser(resolver, key, 0, UserHandle.USER_CURRENT) != 0
    }

    private fun putBoolean(
        resolver: android.content.ContentResolver,
        key: String,
        enabled: Boolean,
    ) {
        Settings.Secure.putIntForUser(
            resolver,
            key,
            if (enabled) 1 else 0,
            UserHandle.USER_CURRENT,
        )
    }
}
