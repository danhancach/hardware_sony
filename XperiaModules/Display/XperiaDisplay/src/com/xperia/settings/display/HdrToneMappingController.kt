/*
 * Copyright (C) 2024-2026 XperiaLabs Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.display

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.DeadObjectException
import android.os.Handler
import android.os.Looper
import android.os.ServiceManager
import android.os.SystemProperties
import android.util.Log
import android.view.Display
import vendor.semc.hardware.aidldisplay.IDisplay

/**
 * Real-time HDR Drive (Huong B) khop stock DisplayBooster:
 *   - Doc persist.sony.display.dynamic_tone_mapping.mode (mac dinh true)
 *   - Goi IDisplay.set_hdr_tm_mode(enabled)
 *   - Khi man hinh noi bo bat (state 2..6), dang ky Sensor.TYPE_LIGHT
 *     de gui lux qua IDisplay.notify_ambientlight_value; tat man thi ve 50.0 lux.
 *   - KHONG goi setup() hay registerCallback() (CreatorModeUtils so huu callback PCC).
 */
class HdrToneMappingController private constructor(private val context: Context) {

    private val lock = Any()
    private val displayManager: DisplayManager? by lazy(LazyThreadSafetyMode.NONE) {
        context.getSystemService(DisplayManager::class.java)
    }
    private val sensorManager: SensorManager? by lazy(LazyThreadSafetyMode.NONE) {
        context.getSystemService(SensorManager::class.java)
    }
    private val lightSensor: Sensor? by lazy(LazyThreadSafetyMode.NONE) {
        sensorManager?.getDefaultSensor(Sensor.TYPE_LIGHT)
    }

    private var initialized = false
    private var displayListenerRegistered = false
    private var alsRegistered = false
    private var screenOn = false
    private var dynTmEnabled = true

    @Volatile
    private var cachedDisplay: IDisplay? = null

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.values.isEmpty()) return
            notifyAmbientLight(event.values[0].toDouble())
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {
            updateDisplayState(displayId)
        }

        override fun onDisplayRemoved(displayId: Int) {
        }

        override fun onDisplayChanged(displayId: Int) {
            updateDisplayState(displayId)
        }
    }

    fun ensureInitialized() {
        synchronized(lock) {
            if (initialized) return
            initialized = true
        }
        initialize()
    }

    fun initialize() {
        val enabled = SystemProperties.getBoolean(PROP_DYN_TM_MODE, true)
        synchronized(lock) {
            dynTmEnabled = enabled
            applyHdrTmMode(enabled)
            val dm = displayManager
            if (dm != null && !displayListenerRegistered) {
                dm.registerDisplayListener(
                    displayListener,
                    Handler(Looper.getMainLooper()),
                )
                displayListenerRegistered = true
                screenOn = isInternalDisplayOn(dm)
            }
            syncSensorLocked()
        }
        Log.i(TAG, "Real-time HDR Drive initialized: dynTmEnabled=$enabled screenOn=$screenOn")
    }

    private fun updateDisplayState(displayId: Int) {
        val dm = displayManager ?: return
        val display = dm.getDisplay(displayId) ?: return
        if (display.type != Display.TYPE_INTERNAL) return
        val isOn = isDisplayActiveState(display.state)
        synchronized(lock) {
            if (isOn == screenOn) return
            screenOn = isOn
            syncSensorLocked()
        }
    }

    private fun isInternalDisplayOn(dm: DisplayManager): Boolean {
        for (display in dm.displays) {
            if (display.type == Display.TYPE_INTERNAL) {
                return isDisplayActiveState(display.state)
            }
        }
        return true
    }

    private fun isDisplayActiveState(state: Int): Boolean {
        return state == Display.STATE_ON ||
            state == Display.STATE_DOZE ||
            state == Display.STATE_DOZE_SUSPEND ||
            state == Display.STATE_ON_SUSPEND ||
            state == Display.STATE_VR
    }

    private fun syncSensorLocked() {
        val sm = sensorManager ?: return
        val sensor = lightSensor ?: return
        val shouldListen = dynTmEnabled && screenOn
        if (shouldListen && !alsRegistered) {
            sm.registerListener(sensorListener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
            alsRegistered = true
            Log.i(TAG, "ALS registered for Real-time HDR Drive")
        } else if (!shouldListen && alsRegistered) {
            notifyAmbientLight(DEFAULT_AMBIENT_LUX_VALUE)
            sm.unregisterListener(sensorListener)
            alsRegistered = false
            Log.i(TAG, "ALS unregistered for Real-time HDR Drive")
        }
    }

    private fun getDisplayService(): IDisplay? {
        cachedDisplay?.let { return it }
        val binder = ServiceManager.waitForDeclaredService("${IDisplay.DESCRIPTOR}/default")
            ?: ServiceManager.getService("${IDisplay.DESCRIPTOR}/default")
            ?: return null
        return IDisplay.Stub.asInterface(binder)?.also { cachedDisplay = it }
    }

    private fun applyHdrTmMode(enabled: Boolean) {
        try {
            getDisplayService()?.set_hdr_tm_mode(enabled)
        } catch (e: Exception) {
            if (e is DeadObjectException || e.cause is DeadObjectException) {
                cachedDisplay = null
            }
            Log.e(TAG, "Failed to call set_hdr_tm_mode($enabled)", e)
        }
    }

    private fun notifyAmbientLight(lux: Double) {
        try {
            getDisplayService()?.notify_ambientlight_value(lux)
        } catch (e: Exception) {
            if (e is DeadObjectException || e.cause is DeadObjectException) {
                cachedDisplay = null
            }
            Log.e(TAG, "Failed to call notify_ambientlight_value($lux)", e)
        }
    }

    private fun shutdown() {
        synchronized(lock) {
            if (alsRegistered) {
                sensorManager?.unregisterListener(sensorListener)
                alsRegistered = false
            }
            if (displayListenerRegistered) {
                displayManager?.unregisterDisplayListener(displayListener)
                displayListenerRegistered = false
            }
            initialized = false
            cachedDisplay = null
        }
    }

    companion object {
        private const val TAG = "HdrToneMappingCtrl"
        private const val PROP_DYN_TM_MODE = "persist.sony.display.dynamic_tone_mapping.mode"
        private const val DEFAULT_AMBIENT_LUX_VALUE = 50.0

        @Volatile
        private var instance: HdrToneMappingController? = null

        fun get(context: Context): HdrToneMappingController {
            val appContext = context.applicationContext
            return instance ?: synchronized(this) {
                instance ?: HdrToneMappingController(appContext).also { instance = it }
            }
        }

        fun resetInitialization() {
            instance?.shutdown()
            instance = null
        }
    }
}
