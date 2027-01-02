/*
 * Copyright (C) 2027 XperiaLabs Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.usbdac

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.preference.ListPreference
import androidx.preference.Preference
import com.android.settingslib.widget.SettingsBasePreferenceFragment

class UsbDacSettingsFragment : SettingsBasePreferenceFragment(),
    Preference.OnPreferenceChangeListener {

    private lateinit var controller: UsbDacController
    private lateinit var audioManager: AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var infoNamePref: Preference? = null
    private var infoBitWidthPref: Preference? = null
    private var infoSampleRatePref: Preference? = null
    private var formatCategory: ResettablePreferenceCategory? = null
    private var sampleRatePref: ListPreference? = null
    private var bitWidthPref: ListPreference? = null

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            refreshUi()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            refreshUi()
        }
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.usb_dac_settings, rootKey)
        val ctx = requireContext()
        controller = UsbDacController(ctx)
        audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager

        infoNamePref = findPreference("usb_dac_info_name")
        infoBitWidthPref = findPreference("usb_dac_info_bit_width")
        infoSampleRatePref = findPreference("usb_dac_info_sample_rate")
        formatCategory = findPreference("cat_usb_dac_format")
        sampleRatePref = findPreference("usb_dac_sample_rate")
        bitWidthPref = findPreference("usb_dac_bit_width")

        sampleRatePref?.onPreferenceChangeListener = this
        bitWidthPref?.onPreferenceChangeListener = this

        formatCategory?.onResetClick = {
            controller.reset()
            refreshUi()
            Toast.makeText(requireContext(), R.string.usb_dac_reset_done, Toast.LENGTH_SHORT).show()
        }

        refreshUi()
    }

    override fun onStart() {
        super.onStart()
        audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)
        refreshUi()
    }

    override fun onStop() {
        audioManager.unregisterAudioDeviceCallback(deviceCallback)
        super.onStop()
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any?): Boolean {
        val intVal = (newValue as? String)?.toIntOrNull() ?: return false
        when (preference.key) {
            "usb_dac_sample_rate" -> {
                controller.setSampleRate(intVal)
                refreshUi()
                return true
            }
            "usb_dac_bit_width" -> {
                controller.setBitWidth(intVal)
                refreshUi()
                return true
            }
        }
        return false
    }

    private fun refreshUi() {
        if (!isAdded) return
        val dac = controller.getConnectedUsbDac()
        if (dac != null) {
            infoNamePref?.summary = dac.productName.ifEmpty {
                getString(R.string.usb_dac_connected_default_name)
            }
            infoBitWidthPref?.summary = dac.bitWidths.joinToString(" / ") { formatBitWidth(it) }
            infoSampleRatePref?.summary = dac.sampleRates.joinToString(" / ") { formatRate(it) }
        } else {
            infoNamePref?.setSummary(R.string.usb_dac_disconnected_title)
            infoBitWidthPref?.setSummary(R.string.usb_dac_info_unavailable)
            infoSampleRatePref?.setSummary(R.string.usb_dac_info_unavailable)
        }

        val currentRate = controller.getSampleRate()
        val availableRates = dac?.sampleRates ?: UsbDacController.STANDARD_SAMPLE_RATES
        bindOptions(
            pref = sampleRatePref,
            supportedValues = availableRates,
            currentValue = currentRate,
            dacConnected = dac != null,
            formatter = ::formatRate,
        )

        val currentBit = controller.getBitWidth()
        val availableBits = dac?.bitWidths ?: UsbDacController.STANDARD_BIT_WIDTHS
        bindOptions(
            pref = bitWidthPref,
            supportedValues = availableBits,
            currentValue = currentBit,
            dacConnected = dac != null,
            formatter = ::formatBitWidth,
        )

        formatCategory?.resetEnabled = (currentRate != 0 || currentBit != 0)
    }

    private fun bindOptions(
        pref: ListPreference?,
        supportedValues: List<Int>,
        currentValue: Int,
        dacConnected: Boolean,
        formatter: (Int) -> String,
    ) {
        pref ?: return
        val entries = ArrayList<CharSequence>(supportedValues.size + 2)
        val values = ArrayList<CharSequence>(supportedValues.size + 2)

        entries.add(getString(R.string.usb_dac_auto))
        values.add("0")

        for (v in supportedValues) {
            entries.add(formatter(v))
            values.add(v.toString())
        }

        if (currentValue != 0 && currentValue !in supportedValues) {
            val baseLabel = formatter(currentValue)
            val label = if (dacConnected) {
                getString(R.string.usb_dac_unsupported_suffix, baseLabel)
            } else {
                baseLabel
            }
            entries.add(label)
            values.add(currentValue.toString())
        }

        pref.entries = entries.toTypedArray()
        pref.entryValues = values.toTypedArray()
        pref.value = currentValue.toString()
    }

    private fun formatRate(rate: Int): String = when (rate) {
        44100 -> getString(R.string.usb_dac_rate_44100)
        48000 -> getString(R.string.usb_dac_rate_48000)
        88200 -> getString(R.string.usb_dac_rate_88200)
        96000 -> getString(R.string.usb_dac_rate_96000)
        176400 -> getString(R.string.usb_dac_rate_176400)
        192000 -> getString(R.string.usb_dac_rate_192000)
        352800 -> getString(R.string.usb_dac_rate_352800)
        384000 -> getString(R.string.usb_dac_rate_384000)
        else -> "$rate Hz"
    }

    private fun formatBitWidth(bitWidth: Int): String = when (bitWidth) {
        16 -> getString(R.string.usb_dac_bit_16)
        24 -> getString(R.string.usb_dac_bit_24)
        32 -> getString(R.string.usb_dac_bit_32)
        else -> "$bitWidth-bit"
    }
}
