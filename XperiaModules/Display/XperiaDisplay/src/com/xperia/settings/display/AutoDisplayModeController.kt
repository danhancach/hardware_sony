/*
 * Copyright (C) 2026 XperiaLabs Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.display

import android.app.ActivityManager
import android.app.ActivityTaskManager
import android.app.TaskStackListener
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.HandlerThread
import android.os.RemoteException
import android.util.Log
import android.view.Display
import java.util.concurrent.Executor
import java.util.function.Consumer

/**
 * Bo dieu phoi che do Tu dong chuan Sony Xperia 1 VII:
 *   - Mac dinh giu Standard + bat san X1 for mobile (xrfm=1) de VPP tu dong chay
 *     khi giai ma video SDR (khong anh huong giao dien thuong).
 *   - Tu dong chuyen sang Creator Mode (xrfm=0) khi mo app trong danh sach
 *     "Apps in Creator Mode" hoac khi hien thi noi dung HDR / Ultra HDR / wide-color.
 */
class AutoDisplayModeController private constructor(private val context: Context) {

    enum class ContentProfile {
        STANDARD_X1,
        CREATOR,
    }

    private val lock = Any()
    private val creatorMode = CreatorModeUtils.get(context)
    private val xRealityMode = XRealityModeUtils(context)
    private val displayManager: DisplayManager? by lazy(LazyThreadSafetyMode.NONE) {
        context.getSystemService(DisplayManager::class.java)
    }

    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var monitoredDisplay: Display? = null

    @Volatile
    private var active = false
    private var listenersRegistered = false
    private var hdrListenerRegistered = false
    private var windowReceiverRegistered = false

    private var appliedProfile: ContentProfile? = null
    private var hdrContentActive = false
    private var windowPkg: String? = null
    private var windowWideColor = false
    private var autoCreatorApps: Set<String> = emptySet()

    private val evaluateRunnable = Runnable { evaluateAndApply() }

    private val taskStackListener = object : TaskStackListener() {
        override fun onTaskStackChanged() {
            scheduleEvaluate(EVALUATE_DEBOUNCE_MS)
        }

        override fun onTaskMovedToFront(taskInfo: ActivityManager.RunningTaskInfo) {
            scheduleEvaluate(EVALUATE_DEBOUNCE_MS)
        }
    }

    private val hdrRatioListener = Consumer<Display> { display ->
        val isHdr = display.hdrSdrRatio > HDR_RATIO_THRESHOLD
        val changed = synchronized(lock) {
            if (hdrContentActive == isHdr) return@synchronized false
            hdrContentActive = isHdr
            true
        }
        if (changed) {
            scheduleEvaluate(EVALUATE_DEBOUNCE_MS)
        }
    }

    private val windowContentReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            if (intent.action != ACTION_WINDOW_CONTENT_CHANGED) return
            val pkg = intent.getStringExtra(EXTRA_PACKAGE)
            val wideColor = intent.getBooleanExtra(EXTRA_WIDE_COLOR, false)
            val changed = synchronized(lock) {
                if (windowPkg == pkg && windowWideColor == wideColor) {
                    return@synchronized false
                }
                windowPkg = pkg
                windowWideColor = wideColor
                true
            }
            if (changed) {
                scheduleEvaluate(EVALUATE_DEBOUNCE_MS)
            }
        }
    }

    fun start() {
        val handler: Handler
        synchronized(lock) {
            handler = ensureWorkerHandlerLocked()
            autoCreatorApps = DisplayModeSettings.getAutoCreatorApps(context)
            if (!listenersRegistered) {
                try {
                    ActivityTaskManager.getService().registerTaskStackListener(taskStackListener)
                } catch (e: Exception) {
                    Log.e(TAG, "Khong dang ky duoc TaskStackListener", e)
                }
                registerHdrListenerLocked(handler)
                registerWindowContentReceiverLocked(handler)
                listenersRegistered = true
            }
            active = true
            appliedProfile = null
        }
        scheduleEvaluate(0L)
        Log.i(TAG, "Auto display mode started")
    }

    fun stop() {
        synchronized(lock) {
            active = false
            appliedProfile = null
            hdrContentActive = false
            windowPkg = null
            windowWideColor = false
            workerHandler?.removeCallbacks(evaluateRunnable)
            if (listenersRegistered) {
                try {
                    ActivityTaskManager.getService().unregisterTaskStackListener(taskStackListener)
                } catch (e: Exception) {
                    Log.w(TAG, "Huy TaskStackListener that bai", e)
                }
                unregisterHdrListenerLocked()
                unregisterWindowContentReceiverLocked()
                listenersRegistered = false
            }
        }
        Log.i(TAG, "Auto display mode stopped")
    }

    fun reloadCreatorApps() {
        val shouldEvaluate = synchronized(lock) {
            autoCreatorApps = DisplayModeSettings.getAutoCreatorApps(context)
            active
        }
        if (shouldEvaluate) {
            scheduleEvaluate(0L)
        }
    }

    private fun shutdown() {
        stop()
        synchronized(lock) {
            workerThread?.quitSafely()
            workerThread = null
            workerHandler = null
        }
    }

    private fun ensureWorkerHandlerLocked(): Handler {
        workerHandler?.let { return it }
        val thread = HandlerThread("XperiaAutoDisplay").apply { start() }
        workerThread = thread
        return Handler(thread.looper).also { workerHandler = it }
    }

    private fun registerHdrListenerLocked(handler: Handler) {
        if (hdrListenerRegistered) return
        val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY) ?: return
        if (!display.isHdrSdrRatioAvailable) return
        try {
            hdrContentActive = display.hdrSdrRatio > HDR_RATIO_THRESHOLD
            val executor = Executor { runnable -> handler.post(runnable) }
            display.registerHdrSdrRatioChangedListener(executor, hdrRatioListener)
            monitoredDisplay = display
            hdrListenerRegistered = true
        } catch (e: Exception) {
            Log.w(TAG, "Khong dang ky duoc HdrSdrRatioChangedListener", e)
        }
    }

    private fun unregisterHdrListenerLocked() {
        if (!hdrListenerRegistered) return
        try {
            monitoredDisplay?.unregisterHdrSdrRatioChangedListener(hdrRatioListener)
        } catch (e: Exception) {
            Log.w(TAG, "Huy HdrSdrRatioChangedListener that bai", e)
        }
        monitoredDisplay = null
        hdrListenerRegistered = false
    }

    private fun registerWindowContentReceiverLocked(handler: Handler) {
        if (windowReceiverRegistered) return
        try {
            context.registerReceiver(
                windowContentReceiver,
                IntentFilter(ACTION_WINDOW_CONTENT_CHANGED),
                android.Manifest.permission.INTERNAL_SYSTEM_WINDOW,
                handler,
                Context.RECEIVER_EXPORTED,
            )
            windowReceiverRegistered = true
        } catch (e: Exception) {
            Log.w(TAG, "Khong dang ky duoc WindowContent receiver", e)
        }
    }

    private fun unregisterWindowContentReceiverLocked() {
        if (!windowReceiverRegistered) return
        try {
            context.unregisterReceiver(windowContentReceiver)
        } catch (e: Exception) {
            Log.w(TAG, "Huy WindowContent receiver that bai", e)
        }
        windowReceiverRegistered = false
    }

    private fun scheduleEvaluate(delayMs: Long) {
        val handler = synchronized(lock) {
            if (!active) return
            workerHandler ?: return
        }
        handler.removeCallbacks(evaluateRunnable)
        handler.postDelayed(evaluateRunnable, delayMs)
    }

    private fun evaluateAndApply() {
        val isHdrActive: Boolean
        val winPkg: String?
        val winWide: Boolean
        val creatorApps: Set<String>
        val currentProfile: ContentProfile?
        synchronized(lock) {
            if (!active) return
            isHdrActive = hdrContentActive
            winPkg = windowPkg
            winWide = windowWideColor
            creatorApps = autoCreatorApps
            currentProfile = appliedProfile
        }

        val taskInfo = try {
            ActivityTaskManager.getService().focusedRootTaskInfo
        } catch (e: RemoteException) {
            Log.w(TAG, "Khong doc duoc focused task", e)
            null
        }

        val fgPkg = taskInfo?.topActivity?.packageName
        val isFgWideColor = fgPkg != null && winPkg == fgPkg && winWide
        val isCreatorApp = fgPkg != null && fgPkg in creatorApps

        val targetProfile = if (isHdrActive || isFgWideColor || isCreatorApp) {
            ContentProfile.CREATOR
        } else {
            ContentProfile.STANDARD_X1
        }

        if (targetProfile == currentProfile) return

        val ok = when (targetProfile) {
            ContentProfile.CREATOR ->
                xRealityMode.applyRuntimeMode(false) && creatorMode.applyRuntimeMode(true)
            ContentProfile.STANDARD_X1 ->
                creatorMode.applyRuntimeMode(false) && xRealityMode.applyRuntimeMode(true)
        }

        if (ok) {
            synchronized(lock) {
                if (active) {
                    appliedProfile = targetProfile
                }
            }
            Log.i(
                TAG,
                "Auto mode -> $targetProfile (pkg=$fgPkg app=$isCreatorApp hdr=$isHdrActive wide=$isFgWideColor)"
            )
        }
    }

    companion object {
        private const val TAG = "AutoDisplayModeCtrl"
        private const val EVALUATE_DEBOUNCE_MS = 150L
        private const val HDR_RATIO_THRESHOLD = 1.01f
        private const val ACTION_WINDOW_CONTENT_CHANGED =
            "com.xperia.settings.display.WINDOW_CONTENT_CHANGED"
        private const val EXTRA_PACKAGE = "package"
        private const val EXTRA_WIDE_COLOR = "wide_color"

        @Volatile
        private var instance: AutoDisplayModeController? = null

        fun get(context: Context): AutoDisplayModeController {
            val appContext = context.applicationContext
            return instance ?: synchronized(this) {
                instance ?: AutoDisplayModeController(appContext).also { instance = it }
            }
        }

        fun resetInitialization() {
            instance?.shutdown()
            instance = null
        }
    }
}
