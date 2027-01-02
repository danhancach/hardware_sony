/*
 * Copyright (C) 2027 XperiaLabs Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.usbdac

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.util.Log

data class UsbDacInfo(
    val productName: String,
    val sampleRates: List<Int>,
    val bitWidths: List<Int>,
)

class UsbDacController(context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val TAG = "XperiaUsbDac"
        private const val PREFS_NAME = "usb_dac_prefs"
        private const val PARAM_SAMPLE_RATE = "usb_dac_sample_rate"
        private const val PARAM_BIT_WIDTH = "usb_dac_bit_width"

        val STANDARD_SAMPLE_RATES = listOf(44100, 48000, 88200, 96000, 176400, 192000, 352800, 384000)
        val STANDARD_BIT_WIDTHS = listOf(16, 24, 32)
    }

    fun getSampleRate(): Int = readHalInt(PARAM_SAMPLE_RATE, prefs.getInt(PARAM_SAMPLE_RATE, 0))

    fun setSampleRate(rate: Int) {
        val valid = if (rate == 0 || rate in STANDARD_SAMPLE_RATES) rate else 0
        prefs.edit().putInt(PARAM_SAMPLE_RATE, valid).apply()
        writeHalInt(PARAM_SAMPLE_RATE, valid)
    }

    fun getBitWidth(): Int = readHalInt(PARAM_BIT_WIDTH, prefs.getInt(PARAM_BIT_WIDTH, 0))

    fun setBitWidth(bitWidth: Int) {
        val valid = if (bitWidth == 0 || bitWidth in STANDARD_BIT_WIDTHS) bitWidth else 0
        prefs.edit().putInt(PARAM_BIT_WIDTH, valid).apply()
        writeHalInt(PARAM_BIT_WIDTH, valid)
    }

    fun reset() {
        prefs.edit()
            .putInt(PARAM_SAMPLE_RATE, 0)
            .putInt(PARAM_BIT_WIDTH, 0)
            .apply()
        try {
            audioManager.setParameters("$PARAM_SAMPLE_RATE=0;$PARAM_BIT_WIDTH=0")
        } catch (e: Exception) {
            Log.w(TAG, "reset failed: ${e.message}")
        }
    }

    fun getConnectedUsbDac(): UsbDacInfo? {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val usbDev = outputs.firstOrNull { dev ->
            dev.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                dev.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                dev.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
        } ?: return null

        val name = usbDev.productName?.toString()?.trim().orEmpty()
        val rates = usbDev.sampleRates
            .filter { it in STANDARD_SAMPLE_RATES }
            .distinct()
            .sorted()
            .ifEmpty { STANDARD_SAMPLE_RATES }

        val bits = usbDev.encodings
            .toList()
            .mapNotNull { enc ->
                when (enc) {
                    AudioFormat.ENCODING_PCM_16BIT -> 16
                    AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                    AudioFormat.ENCODING_PCM_32BIT -> 32
                    else -> null
                }
            }
            .distinct()
            .sorted()
            .ifEmpty { STANDARD_BIT_WIDTHS }

        return UsbDacInfo(name, rates, bits)
    }

    private fun readHalInt(key: String, fallback: Int): Int {
        return try {
            val raw = audioManager.getParameters(key) ?: return fallback
            val idx = raw.indexOf('=')
            if (idx >= 0) {
                raw.substring(idx + 1).trim().toIntOrNull() ?: fallback
            } else {
                fallback
            }
        } catch (e: Exception) {
            Log.w(TAG, "readHalInt($key) failed: ${e.message}")
            fallback
        }
    }

    private fun writeHalInt(key: String, value: Int) {
        try {
            audioManager.setParameters("$key=$value")
        } catch (e: Exception) {
            Log.w(TAG, "writeHalInt($key=$value) failed: ${e.message}")
        }
    }
}
