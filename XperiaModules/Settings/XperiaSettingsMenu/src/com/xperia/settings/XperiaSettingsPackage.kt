/*
 * Copyright (C) 2024 XperiaLabs Project
 * Copyright (C) 2022 Paranoid Android
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import androidx.preference.*
import androidx.core.content.pm.PackageInfoCompat
 
import com.xperia.settings.R
 
class XperiaSettingsPackage(private val fragment: PreferenceFragmentCompat) {
    private val pm = fragment.activity?.packageManager
    private val displayPackageName = "com.xperia.settings.display"
    private val displayClassName = "com.xperia.settings.display.DisplaySettingsActivity"
    private val audioPackageName = "com.sonyericsson.soundenhancement"
    private val audioClassName = "com.sonyericsson.soundenhancement.AudioEffectMenuActivity"
    private val usbDacPackageName = "com.xperia.settings.usbdac"
    private val usbDacClassName = "com.xperia.settings.usbdac.UsbDacSettingsActivity"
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
                updateSoundCategoryVisibility()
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
                updateSoundCategoryVisibility()
                return
            }
        } catch (_: PackageManager.NameNotFoundException) {
        }

        soundPref?.isVisible = false
        updateSoundCategoryVisibility()
    }

    fun setupUsbDacSettings() {
        val pref = fragment.findPreference<Preference>("usb_dac_settings")
        try {
            val packageInfo = pm?.getPackageInfo(usbDacPackageName, PackageManager.GET_ACTIVITIES)
            if (packageInfo != null && PackageInfoCompat.getLongVersionCode(packageInfo) >= 1) {
                pref?.isVisible = true
                pref?.intent = Intent().apply {
                    setClassName(usbDacPackageName, usbDacClassName)
                }
            } else {
                pref?.isVisible = false
            }
        } catch (_: PackageManager.NameNotFoundException) {
            pref?.isVisible = false
        }
        updateSoundCategoryVisibility()
        updateUsbDacSummary()
    }

    fun updateUsbDacSummary() {
        val pref = fragment.findPreference<Preference>("usb_dac_settings") ?: return
        val ctx = fragment.context ?: return
        if (!pref.isVisible) return

        val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val hasUsbDac = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { dev ->
            dev.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                dev.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                dev.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
        }
        if (!hasUsbDac) {
            pref.summary = ctx.getString(R.string.usb_dac_status_not_connected)
            return
        }

        val params = readHalInts(
            audioManager,
            "usb_dac_active_bit_width;usb_dac_active_sample_rate;usb_dac_bit_width;usb_dac_sample_rate",
        )
        val activeBit = params["usb_dac_active_bit_width"] ?: 0
        val activeRate = params["usb_dac_active_sample_rate"] ?: 0
        if (activeBit > 0 && activeRate > 0) {
            pref.summary = "${activeBit}-bit / ${formatUsbDacRate(activeRate)}"
            return
        }

        val autoText = ctx.getString(R.string.usb_dac_status_auto)
        val cfgBit = params["usb_dac_bit_width"] ?: 0
        val cfgRate = params["usb_dac_sample_rate"] ?: 0
        pref.summary = if (cfgBit > 0 || cfgRate > 0) {
            val bitText = if (cfgBit > 0) "${cfgBit}-bit" else autoText
            val rateText = if (cfgRate > 0) formatUsbDacRate(cfgRate) else autoText
            "$bitText / $rateText"
        } else {
            autoText
        }
    }

    private fun readHalInts(audioManager: AudioManager, keys: String): Map<String, Int> {
        return try {
            val raw = audioManager.getParameters(keys) ?: return emptyMap()
            val result = HashMap<String, Int>(4)
            for (pair in raw.split(';')) {
                val idx = pair.indexOf('=')
                if (idx > 0) {
                    val key = pair.substring(0, idx).trim()
                    val value = pair.substring(idx + 1).trim().toIntOrNull() ?: continue
                    result[key] = value
                }
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun formatUsbDacRate(rate: Int): String = when (rate) {
        44100 -> "44.1 kHz"
        48000 -> "48 kHz"
        88200 -> "88.2 kHz"
        96000 -> "96 kHz"
        176400 -> "176.4 kHz"
        192000 -> "192 kHz"
        352800 -> "352.8 kHz"
        384000 -> "384 kHz"
        else -> "$rate Hz"
    }

    private fun updateSoundCategoryVisibility() {
        val category = fragment.findPreference<PreferenceCategory>("sound")
        val audioVisible = fragment.findPreference<Preference>("audio_settings")?.isVisible == true
        val usbDacVisible = fragment.findPreference<Preference>("usb_dac_settings")?.isVisible == true
        category?.isVisible = audioVisible || usbDacVisible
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
