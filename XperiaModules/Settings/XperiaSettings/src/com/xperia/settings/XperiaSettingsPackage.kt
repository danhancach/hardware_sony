/*
 * Copyright (C) 2024 XperiaLabs Project
 * Copyright (C) 2022 Paranoid Android
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings

import android.os.Bundle
import android.content.Intent
import android.content.pm.PackageManager
import androidx.preference.*
import androidx.core.content.pm.PackageInfoCompat
 
import com.xperia.settings.R
 
class XperiaSettingsPackage(private val fragment: PreferenceFragmentCompat) {
    private val pm = fragment.activity?.packageManager
    private val displayPackageName = "com.xperia.settings.display"
    private val displayClassName = "com.xperia.settings.display.DisplaySettingsActivity"
    private val audioPackageName = "com.sonyericsson.soundenhancement"
    private val audioClassName = "com.sonyericsson.soundenhancement.AudioEffectMenuActivity"
    private val cameraPackageName = "com.xperia.settings.camera"
    private val cameraClassName = "com.xperia.settings.camera.CameraSettingsActivity"
    private val batteryPackageName = "com.xperia.settings.charger"
    private val batteryClassName = "com.xperia.settings.charger.ChargerSettingsActivity"
    private val cpuPackageName = "com.xperia.settings.cpu"
    private val cpuClassName = "com.xperia.settings.cpu.CpuSettingsActivity"
    private val storagePackageName = "com.xperia.settings.storage"
    private val storageClassName = "com.xperia.settings.storage.StorageSettingsActivity"
    private val extmonPackageName = "com.sonymobile.extmonitorapp"
    private val extmonClassName = "com.sonymobile.extmonitorapp.settings.SettingsAppLauncherActivity"
    private val usbaPackageName = "jp.co.sony.mc.usbextoutaudio"
    private val usbaClassName = "jp.co.sony.mc.usbextoutaudio.AudioSettingsActivity"
    private val dsmPackageName = "com.sonymobile.dualshockmanager"
    private val dsmClassName = "com.sonymobile.dualshockmanager.Ds4SetUpActivity"
    private val accuiPackageName = "jp.co.sony.mc.gameaccui"
    private val accuiClassName = "jp.co.sony.mc.gameaccui.MainActivity"

    fun setupDisplaySettings() {
        try {
            val packageInfo = pm?.getPackageInfo(displayPackageName, PackageManager.GET_ACTIVITIES)
            if (packageInfo != null && PackageInfoCompat.getLongVersionCode(packageInfo) >= 1) {
                fragment.findPreference<Preference>("display_settings")?.isVisible = true
                val intent = Intent().apply {
                    setClassName(displayPackageName, displayClassName)
                }
                fragment.findPreference<Preference>("display_settings")?.intent = intent
            } else {
                val category = fragment.findPreference<PreferenceCategory>("display")
                fragment.findPreference<Preference>("display_settings")?.isVisible = false
                category?.isVisible = false
            }
        } catch (e: PackageManager.NameNotFoundException) {
            val category = fragment.findPreference<PreferenceCategory>("display")
            fragment.findPreference<Preference>("display_settings")?.isVisible = false
            category?.isVisible = false
        }
    }

    fun setupAudioSettings() {
        val soundPref = fragment.findPreference<Preference>("audio_settings")
        val category = fragment.findPreference<PreferenceCategory>("sound")

        // 1. Thu mo SoundEnhancement (uu tien direct SoundSettingsActivity hoac AudioEffectMenuActivity)
        try {
            val packageInfo = pm?.getPackageInfo(audioPackageName, PackageManager.GET_ACTIVITIES)
            if (packageInfo != null && PackageInfoCompat.getLongVersionCode(packageInfo) >= 1) {
                val directIntent = Intent().setClassName(audioPackageName, "com.sonyericsson.soundenhancement.ui.SoundSettingsActivity")
                val legacyIntent = Intent().setClassName(audioPackageName, audioClassName)
                val targetIntent = if (directIntent.resolveActivity(pm) != null) {
                    directIntent
                } else if (legacyIntent.resolveActivity(pm) != null) {
                    legacyIntent
                } else {
                    directIntent
                }
                soundPref?.isVisible = true
                soundPref?.intent = targetIntent
                return
            }
        } catch (_: PackageManager.NameNotFoundException) {
        }

        // 2. Fallback sang com.xperia.settings.audio neu may khong co SoundEnhancement
        val fallbackPackage = "com.xperia.settings.audio"
        val fallbackClass = "com.xperia.settings.audio.AudioSettingsActivity"
        try {
            val packageInfo = pm?.getPackageInfo(fallbackPackage, PackageManager.GET_ACTIVITIES)
            if (packageInfo != null && PackageInfoCompat.getLongVersionCode(packageInfo) >= 1) {
                soundPref?.isVisible = true
                soundPref?.intent = Intent().setClassName(fallbackPackage, fallbackClass)
                return
            }
        } catch (_: PackageManager.NameNotFoundException) {
        }

        soundPref?.isVisible = false
        category?.isVisible = false
    }

    fun setupCameraSettings() {
        try {
            val packageInfo = pm?.getPackageInfo(cameraPackageName, PackageManager.GET_ACTIVITIES)
            if (packageInfo != null && PackageInfoCompat.getLongVersionCode(packageInfo) >= 1) {
                fragment.findPreference<Preference>("camera_settings")?.isVisible = true
                fragment.findPreference<Preference>("camera_settings")?.intent = Intent().apply {
                    setClassName(cameraPackageName, cameraClassName)
                }
            } else {
                fragment.findPreference<Preference>("camera_settings")?.isVisible = false
                fragment.findPreference<PreferenceCategory>("camera")?.isVisible = false
            }
        } catch (e: PackageManager.NameNotFoundException) {
            fragment.findPreference<Preference>("camera_settings")?.isVisible = false
            fragment.findPreference<PreferenceCategory>("camera")?.isVisible = false
        }
    }

    fun setupBatterySettings() {
        try {
            val packageInfo = pm?.getPackageInfo(batteryPackageName, PackageManager.GET_ACTIVITIES)
            if (packageInfo != null && PackageInfoCompat.getLongVersionCode(packageInfo) >= 1) {
                fragment.findPreference<Preference>("charging_settings")?.isVisible = true
                val intent = Intent().apply {
                    setClassName(batteryPackageName, batteryClassName)
                }
                fragment.findPreference<Preference>("charging_settings")?.intent = intent
            } else {
                val category = fragment.findPreference<PreferenceCategory>("charger")
                fragment.findPreference<Preference>("charging_settings")?.isVisible = false
                category?.isVisible = false
            }
        } catch (e: PackageManager.NameNotFoundException) {
            val category = fragment.findPreference<PreferenceCategory>("charger")
            fragment.findPreference<Preference>("charging_settings")?.isVisible = false
            category?.isVisible = false
        }
    }

    fun setupCpuSettings() {
        try {
            val packageInfo = pm?.getPackageInfo(cpuPackageName, PackageManager.GET_ACTIVITIES)
            if (packageInfo != null && PackageInfoCompat.getLongVersionCode(packageInfo) >= 1) {
                fragment.findPreference<Preference>("cpu_settings")?.isVisible = true
                fragment.findPreference<Preference>("cpu_settings")?.intent = Intent().apply {
                    setClassName(cpuPackageName, cpuClassName)
                }
            } else {
                fragment.findPreference<Preference>("cpu_settings")?.isVisible = false
                fragment.findPreference<PreferenceCategory>("cpu")?.isVisible = false
            }
        } catch (e: PackageManager.NameNotFoundException) {
            fragment.findPreference<Preference>("cpu_settings")?.isVisible = false
            fragment.findPreference<PreferenceCategory>("cpu")?.isVisible = false
        }
    }

    fun setupStorageSettings() {
        try {
            val packageInfo = pm?.getPackageInfo(storagePackageName, PackageManager.GET_ACTIVITIES)
            if (packageInfo != null && PackageInfoCompat.getLongVersionCode(packageInfo) >= 1) {
                fragment.findPreference<Preference>("storage_settings")?.isVisible = true
                fragment.findPreference<Preference>("storage_settings")?.intent = Intent().apply {
                    setClassName(storagePackageName, storageClassName)
                }
            } else {
                fragment.findPreference<Preference>("storage_settings")?.isVisible = false
                fragment.findPreference<PreferenceCategory>("storage")?.isVisible = false
            }
        } catch (e: PackageManager.NameNotFoundException) {
            fragment.findPreference<Preference>("storage_settings")?.isVisible = false
            fragment.findPreference<PreferenceCategory>("storage")?.isVisible = false
        }
    }

    fun setupExtMonSettings() {
        try {
            val packageInfo = pm?.getPackageInfo(extmonPackageName, PackageManager.GET_ACTIVITIES)
            if (packageInfo != null && PackageInfoCompat.getLongVersionCode(packageInfo) >= 1) {
                fragment.findPreference<Preference>("usb_extmon_settings")?.isVisible = true
                val intent = Intent().apply {
                    setClassName(extmonPackageName, extmonClassName)
                }
                fragment.findPreference<Preference>("usb_extmon_settings")?.intent = intent
            } else {
                val category = fragment.findPreference<PreferenceCategory>("usb")
                fragment.findPreference<Preference>("usb_extmon_settings")?.isVisible = false
                category?.isVisible = false
            }
        } catch (e: PackageManager.NameNotFoundException) {
            val category = fragment.findPreference<PreferenceCategory>("usb")
            fragment.findPreference<Preference>("usb_extmon_settings")?.isVisible = false
            category?.isVisible = false
        }
    }
    fun setupUSBASettings() {
        try {
            val packageInfo = pm?.getPackageInfo(usbaPackageName, PackageManager.GET_ACTIVITIES)
            if (packageInfo != null && PackageInfoCompat.getLongVersionCode(packageInfo) >= 1) {
                fragment.findPreference<Preference>("usb_audio_settings")?.isVisible = true
                val intent = Intent().apply {
                    setClassName(usbaPackageName, usbaClassName)
                }
                fragment.findPreference<Preference>("usb_audio_settings")?.intent = intent
            } else {
                val category = fragment.findPreference<PreferenceCategory>("usb")
                fragment.findPreference<Preference>("usb_audio_settings")?.isVisible = false
                category?.isVisible = false
            }
        } catch (e: PackageManager.NameNotFoundException) {
            val category = fragment.findPreference<PreferenceCategory>("usb")
            fragment.findPreference<Preference>("usb_audio_settings")?.isVisible = false
            category?.isVisible = false
        }
    }
    fun setupDSMSettings() {
        try {
            val packageInfo = pm?.getPackageInfo(dsmPackageName, PackageManager.GET_ACTIVITIES)
            if (packageInfo != null && PackageInfoCompat.getLongVersionCode(packageInfo) >= 1) {
                fragment.findPreference<Preference>("dsm_settings")?.isVisible = true
                val intent = Intent().apply {
                    setClassName(dsmPackageName, dsmClassName)
                }
                fragment.findPreference<Preference>("dsm_settings")?.intent = intent
            } else {
                val category = fragment.findPreference<PreferenceCategory>("gaming")
                fragment.findPreference<Preference>("dsm_settings")?.isVisible = false
                category?.isVisible = false
            }
        } catch (e: PackageManager.NameNotFoundException) {
            val category = fragment.findPreference<PreferenceCategory>("gaming")
            fragment.findPreference<Preference>("dsm_settings")?.isVisible = false
            category?.isVisible = false
        }
    }
    fun setupACCUISettings() {
        try {
            val packageInfo = pm?.getPackageInfo(accuiPackageName, PackageManager.GET_ACTIVITIES)
            if (packageInfo != null && PackageInfoCompat.getLongVersionCode(packageInfo) >= 1) {
                fragment.findPreference<Preference>("accui_settings")?.isVisible = true
                val intent = Intent().apply {
                    setClassName(accuiPackageName, accuiClassName)
                }
                fragment.findPreference<Preference>("accui_settings")?.intent = intent
            } else {

                val category = fragment.findPreference<PreferenceCategory>("gaming")
                fragment.findPreference<Preference>("accui_settings")?.isVisible = false
                category?.isVisible = false
            }
        } catch (e: PackageManager.NameNotFoundException) {
            val category = fragment.findPreference<PreferenceCategory>("gaming")
            fragment.findPreference<Preference>("accui_settings")?.isVisible = false
            category?.isVisible = false
        }
    }

    // Kiem tra va hien thi empty state khi khong con module con nao kha dung
    fun updateEmptyState() {
        var hasVisiblePref = false
        val screen = fragment.preferenceScreen ?: return
        for (i in 0 until screen.preferenceCount) {
            val pref = screen.getPreference(i)
            if (pref.key != "xperia_empty_state" && pref.isVisible) {
                if (pref is PreferenceCategory) {
                    var categoryHasVisibleChild = false
                    for (j in 0 until pref.preferenceCount) {
                        if (pref.getPreference(j).isVisible) {
                            categoryHasVisibleChild = true
                            break
                        }
                    }
                    if (categoryHasVisibleChild) {
                        hasVisiblePref = true
                        break
                    }
                } else {
                    hasVisiblePref = true
                    break
                }
            }
        }
        val emptyPref = fragment.findPreference<Preference>("xperia_empty_state")
        emptyPref?.isVisible = !hasVisiblePref
    }
}
