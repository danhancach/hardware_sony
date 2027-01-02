/*
 * Copyright (C) 2024 XperiaLabs Project
 * Copyright (C) 2022 Paranoid Android
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper

import com.android.settingslib.widget.SettingsBasePreferenceFragment

import com.xperia.settings.R
import com.xperia.settings.XperiaSettingsPackage

class XperiaSettingsFragment : SettingsBasePreferenceFragment() {

    private lateinit var xperiaSettingsPackage: XperiaSettingsPackage
    private lateinit var audioManager: AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            xperiaSettingsPackage.updateUsbDacSummary()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            xperiaSettingsPackage.updateUsbDacSummary()
        }
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.xperia_settings, rootKey)

        audioManager = requireContext().getSystemService(Context.AUDIO_SERVICE) as AudioManager
        xperiaSettingsPackage = XperiaSettingsPackage(this)
        xperiaSettingsPackage.setupDisplaySettings()
        xperiaSettingsPackage.setupAudioSettings()
        xperiaSettingsPackage.setupUsbDacSettings()
        xperiaSettingsPackage.setupCameraSettings()
        xperiaSettingsPackage.setupBatterySettings()
        xperiaSettingsPackage.setupCpuSettings()
        xperiaSettingsPackage.setupStorageSettings()
        xperiaSettingsPackage.setupExtMonSettings()
        xperiaSettingsPackage.setupUSBASettings()
        xperiaSettingsPackage.setupDSMSettings()
        xperiaSettingsPackage.setupACCUISettings()
        xperiaSettingsPackage.updateEmptyState()
    }

    override fun onStart() {
        super.onStart()
        audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)
    }

    override fun onStop() {
        audioManager.unregisterAudioDeviceCallback(deviceCallback)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        activity?.title = getString(R.string.app_name)
        xperiaSettingsPackage.updateUsbDacSummary()
    }
}
