/*
 * Copyright (C) 2023-2024 XperiaLabs Project
 * Copyright (C) 2022 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.display

import android.content.Context
import android.content.Intent
import android.hardware.display.ColorDisplayManager
import android.os.DeadObjectException
import android.os.Handler
import android.os.Looper
import android.os.ServiceManager
import android.os.SystemClock
import android.os.SystemProperties
import android.os.UserHandle
import android.util.Log
import android.view.Display
import vendor.semc.hardware.aidldisplay.IDisplay
import vendor.semc.hardware.aidldisplay.IDisplayCallback
import vendor.semc.hardware.aidldisplay.PccMatrix

import com.xperia.settings.display.server.DisplayTransformManager

/**
 * Creator / Standard - Option B (khop stock DisplayBooster orchestration, khong port APK):
 *   HAL sspp -> ColorDisplayManager + DTM SF Managed/Enhanced -> HAL cgamut (PCC callback)
 * Creator: NATURAL / Managed / COLORIMETRIC + PCC identity
 * Standard: giu/khoi phuc cau hinh mau nguoi dung (NATURAL/BOOSTED/AUTOMATIC) + PCC tu HAL,
 *           chuyen mau noi suy muot 350ms de tranh nhay man hinh.
 */
class CreatorModeUtils private constructor(private val context: Context) : IDisplayCallback.Stub() {
    private var initialized = false
    private var callbackRegistered = false

    // true = dang Creator: PCC phai identity; false = Standard: nhan matrix HAL
    @Volatile
    private var expectCreatorPcc: Boolean = false

    private val animLock = Any()
    private val animHandler = Handler(Looper.getMainLooper())
    private var hasAppliedPcc = false
    private var currentPccR = 1f
    private var currentPccG = 1f
    private var currentPccB = 1f
    private var targetPccR = 1f
    private var targetPccG = 1f
    private var targetPccB = 1f
    private var lastStandardPccR = 1f
    private var lastStandardPccG = 1f
    private var lastStandardPccB = 1f
    private var hasStandardPcc = false
    private var currentSat = NATURAL_SATURATION
    private var liveColorMode = -1
    private var transitionToken = 0
    private var animRunnable: Runnable? = null

    private val colorDisplayManager: ColorDisplayManager =
            context.getSystemService(ColorDisplayManager::class.java)
                    ?: throw Exception("Display manager is NULL")
    private val semcDisplayService: IDisplay by lazy { openDisplayService() }

    /**
     * getService -> registerCallback -> setup.
     * setup()/applyPccMatrix goi callback cu neu chua thay stub sau process death
     * -> DEAD_OBJECT + HAL SIGABRT (blob khong check return_status).
     */
    private fun openDisplayService(): IDisplay {
        var last: Exception? = null
        for (attempt in 1..8) {
            try {
                val binder = ServiceManager.waitForDeclaredService("${IDisplay.DESCRIPTOR}/default")
                    ?: ServiceManager.getService("${IDisplay.DESCRIPTOR}/default")
                    ?: throw Exception("SEMC Display AIDL not found")
                val service = IDisplay.Stub.asInterface(binder)
                    ?: throw Exception("SEMC Display AIDL asInterface null")
                // Thay stub truoc setup de applyPccMatrix khong goi peer da chet
                service.registerCallback(this)
                callbackRegistered = true
                service.setup()
                return service
            } catch (e: Exception) {
                last = e
                callbackRegistered = false
                val dead = e is DeadObjectException || e.cause is DeadObjectException
                Log.w(
                    TAG,
                    if (dead) {
                        "Display HAL dead/stale callback (attempt $attempt), doi HAL restart"
                    } else {
                        "Display HAL not ready (attempt $attempt)"
                    },
                    e
                )
                // HAL SIGABRT can them thoi gian init restart
                Thread.sleep(if (dead) 500L else 250L)
            }
        }
        throw last ?: Exception("SEMC Display HIDL not found")
    }

    private val dtm: DisplayTransformManager = DisplayTransformManager()

    val isEnabled: Boolean
        get() = DisplayModeSettings.isCreatorEnabled(context)

    fun applyRuntimeMode(enabled: Boolean): Boolean {
        return try {
            // Chi dang ky HAL; khong apply persisted (tranh Standard xen khi bat Creator)
            registerCallbackIfNeeded()
            applyMode(enabled, animate = true)
            synchronized(this) { initialized = true }
            Log.i(TAG, "Creator Mode runtime enabled=$enabled")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to set Creator Mode runtime enabled=$enabled", e)
            false
        }
    }

    fun setMode(enabled: Boolean): Boolean {
        if (!applyRuntimeMode(enabled)) return false
        DisplayModeSettings.setCreatorEnabled(context, enabled)
        Log.i(TAG, "Creator Mode enabled=$enabled")
        return true
    }

    fun ensureInitialized() {
        synchronized(this) {
            if (initialized) return
            initialized = true
        }
        initialize()
    }

    fun initialize() {
        Log.i(TAG, "Creator Mode controller setup")
        try {
            // Dang ky callback truoc orchestration de PCC HAL khong bi mat
            registerCallbackIfNeeded()
            applyMode(isEnabled, animate = false)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize Creator Mode", e)
        }
    }

    private fun compositionColorSpaceFor(colorMode: Int): Int {
        return if (colorMode == COLOR_MODE_AUTOMATIC) {
            Display.COLOR_MODE_DISPLAY_P3
        } else {
            Display.COLOR_MODE_DEFAULT
        }
    }

    private fun baseSaturationFor(colorMode: Int): Float {
        return if (colorMode == COLOR_MODE_BOOSTED) {
            BOOSTED_SATURATION
        } else {
            NATURAL_SATURATION
        }
    }

    private fun smoothStep(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    /**
     * Thu tu khop stock: sspp -> SF/CDM orchestration -> cgamut (kich PCC).
     * Giu lai cau hinh mau nguoi dung truoc khi vao Creator va noi suy muot 350ms.
     */
    private fun applyMode(creatorEnabled: Boolean, animate: Boolean) {
        val currentSystemMode = colorDisplayManager.colorMode.let {
            if (it >= 0) it else COLOR_MODE_AUTOMATIC
        }
        val savedPreMode = DisplayModeSettings.getPreCreatorColorMode(context)
        val activeLiveMode = synchronized(animLock) {
            if (liveColorMode < 0 ||
                (animRunnable == null &&
                    savedPreMode == DisplayModeSettings.PRE_CREATOR_COLOR_MODE_UNSET)
            ) {
                liveColorMode = currentSystemMode
                currentSat = baseSaturationFor(currentSystemMode)
            }
            liveColorMode
        }

        val targetColorMode: Int
        val shouldClearPreCreator: Boolean
        if (creatorEnabled) {
            if (savedPreMode == DisplayModeSettings.PRE_CREATOR_COLOR_MODE_UNSET) {
                DisplayModeSettings.setPreCreatorColorMode(context, currentSystemMode)
            }
            targetColorMode = COLOR_MODE_NATURAL
            shouldClearPreCreator = false
        } else {
            if (savedPreMode != DisplayModeSettings.PRE_CREATOR_COLOR_MODE_UNSET) {
                targetColorMode = savedPreMode
                shouldClearPreCreator = true
            } else {
                targetColorMode = currentSystemMode
                shouldClearPreCreator = false
            }
        }

        val canAnimate = animate && synchronized(animLock) { hasAppliedPcc }
        if (!canAnimate) {
            val token = synchronized(animLock) {
                cancelAnimationLocked()
                ++transitionToken
            }
            expectCreatorPcc = creatorEnabled
            semcDisplayService.set_sspp_color_mode(
                if (creatorEnabled) SSPP_MODE_CREATOR else SSPP_MODE_STANDARD
            )
            if (shouldClearPreCreator) {
                DisplayModeSettings.clearPreCreatorColorMode(context)
            }
            if (colorDisplayManager.colorMode != targetColorMode) {
                colorDisplayManager.setColorMode(targetColorMode)
            }
            dtm.applyDisplayColorSetting(targetColorMode, compositionColorSpaceFor(targetColorMode))
            synchronized(animLock) {
                if (token == transitionToken) {
                    liveColorMode = targetColorMode
                    currentSat = baseSaturationFor(targetColorMode)
                }
            }
            if (creatorEnabled) {
                synchronized(animLock) {
                    applyPccRgbLocked(1f, 1f, 1f)
                    hasAppliedPcc = true
                }
            }
            semcDisplayService.set_color_mode(
                if (creatorEnabled) CGAMUT_MODE_CREATOR else CGAMUT_MODE_STANDARD
            )
            notifySwiqiColorGamutMode(creatorEnabled)
            return
        }

        val token = synchronized(animLock) {
            cancelAnimationLocked()
            ++transitionToken
        }
        expectCreatorPcc = creatorEnabled
        semcDisplayService.set_sspp_color_mode(
            if (creatorEnabled) SSPP_MODE_CREATOR else SSPP_MODE_STANDARD
        )

        val startSat: Float
        val endSat: Float
        val switchHwcAtEnd: Boolean
        if (creatorEnabled) {
            endSat = NATURAL_SATURATION
            switchHwcAtEnd = false
            if (activeLiveMode == COLOR_MODE_AUTOMATIC) {
                // Chuyen sang sRGB kem cau noi bao hoa 1.15f de giam nhay khi roi P3
                dtm.applyDisplayColorSetting(COLOR_MODE_NATURAL, Display.COLOR_MODE_DEFAULT)
                dtm.applySaturation(P3_BRIDGE_SATURATION)
                startSat = P3_BRIDGE_SATURATION
                synchronized(animLock) {
                    liveColorMode = COLOR_MODE_NATURAL
                    currentSat = P3_BRIDGE_SATURATION
                }
            } else {
                startSat = synchronized(animLock) { currentSat }
            }
        } else {
            startSat = synchronized(animLock) { currentSat }
            if (targetColorMode == COLOR_MODE_AUTOMATIC && activeLiveMode != COLOR_MODE_AUTOMATIC) {
                endSat = P3_BRIDGE_SATURATION
                switchHwcAtEnd = true
            } else {
                endSat = baseSaturationFor(targetColorMode)
                switchHwcAtEnd = false
            }
        }

        val (startR, startG, startB) = synchronized(animLock) {
            val tr: Float
            val tg: Float
            val tb: Float
            if (creatorEnabled) {
                tr = 1f
                tg = 1f
                tb = 1f
            } else if (hasStandardPcc) {
                tr = lastStandardPccR
                tg = lastStandardPccG
                tb = lastStandardPccB
            } else {
                tr = currentPccR
                tg = currentPccG
                tb = currentPccB
            }
            targetPccR = tr
            targetPccG = tg
            targetPccB = tb
            Triple(currentPccR, currentPccG, currentPccB)
        }

        startTransitionAnimation(
            token = token,
            creatorEnabled = creatorEnabled,
            targetColorMode = targetColorMode,
            shouldClearPreCreator = shouldClearPreCreator,
            switchHwcAtEnd = switchHwcAtEnd,
            startR = startR,
            startG = startG,
            startB = startB,
            startSat = startSat,
            endSat = endSat,
        )

        // Goi set_color_mode sau khi bat animation de callback PCC cap nhat target in-place
        semcDisplayService.set_color_mode(
            if (creatorEnabled) CGAMUT_MODE_CREATOR else CGAMUT_MODE_STANDARD
        )
        notifySwiqiColorGamutMode(creatorEnabled)
    }

    private fun startTransitionAnimation(
        token: Int,
        creatorEnabled: Boolean,
        targetColorMode: Int,
        shouldClearPreCreator: Boolean,
        switchHwcAtEnd: Boolean,
        startR: Float,
        startG: Float,
        startB: Float,
        startSat: Float,
        endSat: Float,
    ) {
        val startTimeMs = SystemClock.uptimeMillis()
        var steps = 0
        val animateSat = kotlin.math.abs(endSat - startSat) > EPS

        val runnable = object : Runnable {
            override fun run() {
                val elapsed = SystemClock.uptimeMillis() - startTimeMs
                val rawT = (elapsed.toFloat() / TRANSITION_DURATION_MS.toFloat()).coerceIn(0f, 1f)
                val eased = smoothStep(rawT)
                val done = rawT >= 1f

                val shouldScheduleNext = synchronized(animLock) {
                    if (token != transitionToken) return@synchronized false
                    val r = startR + (targetPccR - startR) * eased
                    val g = startG + (targetPccG - startG) * eased
                    val b = startB + (targetPccB - startB) * eased
                    applyPccRgbLocked(r, g, b)
                    if (animateSat) {
                        val sat = startSat + (endSat - startSat) * eased
                        if (kotlin.math.abs(sat - currentSat) > EPS || done) {
                            dtm.applySaturation(sat)
                            currentSat = sat
                        }
                    }
                    steps++
                    if (done) {
                        animRunnable = null
                    }
                    !done
                }

                if (shouldScheduleNext) {
                    animHandler.postDelayed(this, TRANSITION_FRAME_MS)
                } else {
                    val stillValid = synchronized(animLock) { token == transitionToken }
                    if (stillValid) {
                        completeTransition(
                            token = token,
                            creatorEnabled = creatorEnabled,
                            targetColorMode = targetColorMode,
                            shouldClearPreCreator = shouldClearPreCreator,
                            switchHwcAtEnd = switchHwcAtEnd,
                            steps = steps,
                        )
                    }
                }
            }
        }

        synchronized(animLock) {
            if (token != transitionToken) return
            animRunnable = runnable
        }
        animHandler.post(runnable)
    }

    private fun completeTransition(
        token: Int,
        creatorEnabled: Boolean,
        targetColorMode: Int,
        shouldClearPreCreator: Boolean,
        switchHwcAtEnd: Boolean,
        steps: Int,
    ) {
        if (switchHwcAtEnd) {
            dtm.applyDisplayColorSetting(targetColorMode, compositionColorSpaceFor(targetColorMode))
        }
        synchronized(animLock) {
            if (token != transitionToken) return
            liveColorMode = targetColorMode
            currentSat = baseSaturationFor(targetColorMode)
        }
        if (shouldClearPreCreator) {
            DisplayModeSettings.clearPreCreatorColorMode(context)
        }
        if (colorDisplayManager.colorMode != targetColorMode) {
            colorDisplayManager.setColorMode(targetColorMode)
            // Dam bao PCC khong bi ColorDisplayService ghi de sau giao dich bat dong bo
            animHandler.postDelayed({
                val stillValid = synchronized(animLock) { token == transitionToken }
                if (stillValid) {
                    dtm.reapplyColorMatrix()
                }
            }, PCC_REASSERT_DELAY_MS)
        }
        Log.i(TAG, "Color transition done creator=$creatorEnabled mode=$targetColorMode steps=$steps")
    }

    private fun cancelAnimationLocked() {
        animHandler.removeCallbacksAndMessages(null)
        animRunnable = null
    }

    private fun release() {
        synchronized(animLock) {
            ++transitionToken
            cancelAnimationLocked()
        }
    }

    private fun notifySwiqiColorGamutMode(creatorEnabled: Boolean) {
        SystemProperties.set(
            PROP_COLORGAMUT_CURRENT_MODE,
            if (creatorEnabled) SWIQI_MODE_CREATOR else SWIQI_MODE_STANDARD
        )
        val intent = Intent(ACTION_SYSTEM_COLORGAMUT_MODE_CHANGED).apply {
            setPackage(PACKAGE_SWIQI_SYSTEM_SERVICE)
        }
        context.applicationContext.sendBroadcastAsUser(
            intent,
            UserHandle.SYSTEM,
            PERMISSION_SYSTEM_COLORGAMUT_MODE_CHANGED,
        )
    }

    private fun registerCallbackIfNeeded() {
        // Lazy openDisplayService da registerCallback truoc setup
        val service = semcDisplayService
        if (callbackRegistered) return
        service.registerCallback(this)
        callbackRegistered = true
    }

    override fun getInterfaceVersion(): Int = VERSION

    override fun getInterfaceHash(): String = HASH

    override fun onWhiteBalanceMatrixChanged(matrix: PccMatrix) {
        val r = matrix.red
        val g = matrix.green
        val b = matrix.blue
        try {
            if (!expectCreatorPcc) {
                synchronized(animLock) {
                    lastStandardPccR = r
                    lastStandardPccG = g
                    lastStandardPccB = b
                    hasStandardPcc = true
                }
            } else if (!isNearIdentity(r, g, b)) {
                // Bo qua stale Standard neu callback den tre sau khi da ve Creator
                Log.w(TAG, "Bo qua PCC stale khi Creator: $r, $g, $b - giu identity")
            }

            val tr = if (expectCreatorPcc) 1f else r
            val tg = if (expectCreatorPcc) 1f else g
            val tb = if (expectCreatorPcc) 1f else b

            var startPccAnim = false
            var sR = 1f
            var sG = 1f
            var sB = 1f
            var pccToken = 0
            synchronized(animLock) {
                targetPccR = tr
                targetPccG = tg
                targetPccB = tb
                if (!hasAppliedPcc) {
                    applyPccRgbLocked(tr, tg, tb)
                    hasAppliedPcc = true
                } else if (animRunnable == null && (
                        kotlin.math.abs(tr - currentPccR) > EPS ||
                        kotlin.math.abs(tg - currentPccG) > EPS ||
                        kotlin.math.abs(tb - currentPccB) > EPS
                    )
                ) {
                    sR = currentPccR
                    sG = currentPccG
                    sB = currentPccB
                    pccToken = ++transitionToken
                    startPccAnim = true
                }
            }
            if (startPccAnim) {
                val safeTargetMode = synchronized(animLock) { liveColorMode }
                    .takeIf { it >= 0 }
                    ?: colorDisplayManager.colorMode.let {
                        if (it >= 0) it else COLOR_MODE_AUTOMATIC
                    }
                startTransitionAnimation(
                    token = pccToken,
                    creatorEnabled = expectCreatorPcc,
                    targetColorMode = safeTargetMode,
                    shouldClearPreCreator = false,
                    switchHwcAtEnd = false,
                    startR = sR,
                    startG = sG,
                    startB = sB,
                    startSat = synchronized(animLock) { currentSat },
                    endSat = synchronized(animLock) { currentSat },
                )
            }
            Log.i(TAG, "New white balance: $r, $g, $b")
        } catch (e: Exception) {
            Log.e(TAG, "Could not apply setColorMatrix", e)
        }
    }

    private fun applyPccRgbLocked(r: Float, g: Float, b: Float) {
        currentPccR = r
        currentPccG = g
        currentPccB = b
        dtm.setColorMatrix(
            LEVEL_COLOR_MATRIX_CREATOR_MODE,
            floatArrayOf(
                r, 0f, 0f, 0f,
                0f, g, 0f, 0f,
                0f, 0f, b, 0f,
                0f, 0f, 0f, 1f
            )
        )
    }

    private fun isNearIdentity(r: Float, g: Float, b: Float): Boolean {
        return kotlin.math.abs(r - 1f) < PCC_IDENTITY_EPS
            && kotlin.math.abs(g - 1f) < PCC_IDENTITY_EPS
            && kotlin.math.abs(b - 1f) < PCC_IDENTITY_EPS
    }

    companion object {
        private const val TAG = "CreatorModeUtils"
        const val CREATOR_MODE_ENABLE = DisplayModeSettings.CREATOR_ENABLE
        const val SWITCH_CREATOR_MODE = DisplayModeSettings.CREATOR_SWITCH

        private const val CGAMUT_MODE_CREATOR = 0
        private const val CGAMUT_MODE_STANDARD = 1
        private const val SSPP_MODE_CREATOR = 0
        private const val SSPP_MODE_STANDARD = 1
        private const val COLOR_MODE_NATURAL = 0
        private const val COLOR_MODE_BOOSTED = 1
        private const val COLOR_MODE_AUTOMATIC = 3
        private const val TRANSITION_DURATION_MS = 350L
        private const val TRANSITION_FRAME_MS = 16L
        private const val PCC_REASSERT_DELAY_MS = 60L
        private const val P3_BRIDGE_SATURATION = 1.15f
        private const val BOOSTED_SATURATION = 1.1f
        private const val NATURAL_SATURATION = 1.0f
        private const val EPS = 0.002f
        private const val LEVEL_COLOR_MATRIX_CREATOR_MODE = 5690
        private const val PCC_IDENTITY_EPS = 0.02f
        private const val PROP_COLORGAMUT_CURRENT_MODE = "persist.sony.colorgamut.current.mode"
        private const val SWIQI_MODE_CREATOR = "0"
        private const val SWIQI_MODE_STANDARD = "1"
        private const val ACTION_SYSTEM_COLORGAMUT_MODE_CHANGED =
            "com.sonymobile.SYSTEM_COLORGAMUT_MODE_CHANGED"
        private const val PERMISSION_SYSTEM_COLORGAMUT_MODE_CHANGED =
            "com.sonymobile.permission.SYSTEM_COLORGAMUT_MODE_CHANGED"
        private const val PACKAGE_SWIQI_SYSTEM_SERVICE = "com.sonymobile.swiqisystemservice"

        @Volatile
        private var instance: CreatorModeUtils? = null

        fun resetInitialization() {
            instance?.release()
            instance = null
        }

        fun get(context: Context): CreatorModeUtils {
            val appContext = context.applicationContext
            return instance ?: synchronized(this) {
                instance ?: CreatorModeUtils(appContext).also { instance = it }
            }
        }
    }
}
