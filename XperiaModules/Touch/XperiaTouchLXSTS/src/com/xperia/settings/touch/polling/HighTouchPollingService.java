/*
 * Copyright (C) 2024 XperiaLabs
 * Copyright (C) 2023 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.touch.polling;

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.hardware.display.DisplayManager;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.UserHandle;
import android.util.Log;
import android.view.Display;
import android.view.Surface;

import lineageos.providers.LineageSettings;

import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Dong bo cau hinh cam ung lxs_ts (SW82907): tan so quet, bo loc jitter,
 * huong man hinh (bat/tat GRAB_MODE) va trang thai sac USB/khong day.
 */
public class HighTouchPollingService extends Service {

    private static final String TAG = "HighTouchPollingService";
    private static final boolean DEBUG = false;

    // Trung key Settings Display (LineageSettings, khong phai Settings.System)
    private static final String SETTING_KEY =
            LineageSettings.System.HIGH_TOUCH_POLLING_RATE_ENABLE;
    private static final String TS_BASE = "/sys/devices/virtual/input/lxs_ts_input/";
    private static final String TS_NODE_FRAME_RATE = TS_BASE + "frame_rate_np";
    private static final String TS_NODE_ORIENTATION = TS_BASE + "orientation_change";
    private static final String TS_NODE_BLEND_FILTER = TS_BASE + "blend_filter";
    private static final String TS_NODE_STOP_FILTER = TS_BASE + "stop_filter";
    private static final String TS_NODE_USB_STATUS = TS_BASE + "usb_status";
    // Ten node trong driver kernel la wirelss_status (thieu chu e)
    private static final String TS_NODE_WIRELESS_STATUS = TS_BASE + "wirelss_status";

    private static final String RATE_HIGH = "0 4";
    private static final String RATE_NORMAL = "0 2";
    private static final String DEFAULT_BLEND_FILTER = "2";
    private static final String DEFAULT_STOP_FILTER = "0";

    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private boolean mEnabled;
    private boolean mScreenOn = true;
    private boolean mPowerSave;
    private int mLastLandscape = -1;
    private int mLastUsbState = -1;
    private int mLastWirelessState = -1;

    private PowerManager mPowerManager;
    private DisplayManager mDisplayManager;

    private final ContentObserver mSettingObserver = new ContentObserver(mHandler) {
        @Override
        public void onChange(boolean selfChange) {
            updateTouchPollingState(true);
        }
    };

    private final DisplayManager.DisplayListener mDisplayListener =
            new DisplayManager.DisplayListener() {
        @Override
        public void onDisplayAdded(int displayId) {
        }

        @Override
        public void onDisplayRemoved(int displayId) {
        }

        @Override
        public void onDisplayChanged(int displayId) {
            if (displayId == Display.DEFAULT_DISPLAY) {
                updateOrientationState();
            }
        }
    };

    private final BroadcastReceiver mIntentReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            final String action = intent.getAction();
            if (action == null) {
                return;
            }
            switch (action) {
                case Intent.ACTION_SCREEN_ON:
                    mScreenOn = true;
                    updateTouchPollingState(false);
                    break;
                case Intent.ACTION_SCREEN_OFF:
                    mScreenOn = false;
                    updateTouchPollingState(false);
                    break;
                case PowerManager.ACTION_POWER_SAVE_MODE_CHANGED:
                    mPowerSave = mPowerManager != null && mPowerManager.isPowerSaveMode();
                    updateTouchPollingState(false);
                    break;
                case Intent.ACTION_BATTERY_CHANGED:
                    updateChargerState(intent);
                    break;
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        mPowerManager = getSystemService(PowerManager.class);
        mDisplayManager = getSystemService(DisplayManager.class);
        getContentResolver().registerContentObserver(
                LineageSettings.System.getUriFor(SETTING_KEY), false, mSettingObserver);
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
        filter.addAction(Intent.ACTION_BATTERY_CHANGED);
        registerReceiver(mIntentReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        if (mDisplayManager != null) {
            mDisplayManager.registerDisplayListener(mDisplayListener, mHandler);
        }
        mScreenOn = mPowerManager == null || mPowerManager.isInteractive();
        mPowerSave = mPowerManager != null && mPowerManager.isPowerSaveMode();

        writeNode(TS_NODE_BLEND_FILTER, DEFAULT_BLEND_FILTER);
        writeNode(TS_NODE_STOP_FILTER, DEFAULT_STOP_FILTER);
        updateOrientationState();
        final Intent batteryStatus =
                registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        updateChargerState(batteryStatus);
        updateTouchPollingState(true);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        dlog("onStartCommand");
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        getContentResolver().unregisterContentObserver(mSettingObserver);
        unregisterReceiver(mIntentReceiver);
        if (mDisplayManager != null) {
            mDisplayManager.unregisterDisplayListener(mDisplayListener);
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    public static void startService(Context context) {
        context.startServiceAsUser(new Intent(context, HighTouchPollingService.class),
                UserHandle.CURRENT);
    }

    private void updateTouchPollingState(boolean readSetting) {
        if (readSetting) {
            mEnabled = LineageSettings.System.getIntForUser(
                    getContentResolver(), SETTING_KEY, 0, UserHandle.USER_CURRENT) == 1;
        }

        final String value = mScreenOn && mEnabled && !mPowerSave ? RATE_HIGH : RATE_NORMAL;
        // Driver tu bo qua ghi trung gia tri nen khong can cache phia service
        writeNode(TS_NODE_FRAME_RATE, value);
    }

    private void updateOrientationState() {
        final Display display = mDisplayManager != null
                ? mDisplayManager.getDisplay(Display.DEFAULT_DISPLAY) : null;
        if (display == null) {
            return;
        }
        final int rot = display.getRotation();
        final int landscape = (rot == Surface.ROTATION_90 || rot == Surface.ROTATION_270) ? 1 : 0;
        if (landscape == mLastLandscape) {
            return;
        }
        if (writeNode(TS_NODE_ORIENTATION, String.valueOf(landscape))) {
            mLastLandscape = landscape;
        }
    }

    private void updateChargerState(Intent intent) {
        if (intent == null) {
            return;
        }
        final int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        // Anh xa sang enum TS_CONNECT_* trong lxs_ts.h (2=DCP->DC, 1=SDP->USB, 0=NONE)
        final int usbState;
        if ((plugged & BatteryManager.BATTERY_PLUGGED_AC) != 0) {
            usbState = 2;
        } else if ((plugged & BatteryManager.BATTERY_PLUGGED_USB) != 0) {
            usbState = 1;
        } else {
            usbState = 0;
        }
        final int wirelessState = (plugged & BatteryManager.BATTERY_PLUGGED_WIRELESS) != 0 ? 1 : 0;

        if (usbState != mLastUsbState && writeNode(TS_NODE_USB_STATUS, String.valueOf(usbState))) {
            mLastUsbState = usbState;
        }
        if (wirelessState != mLastWirelessState
                && writeNode(TS_NODE_WIRELESS_STATUS, String.valueOf(wirelessState))) {
            mLastWirelessState = wirelessState;
        }
    }

    private boolean writeNode(String path, String value) {
        try (FileOutputStream fos = new FileOutputStream(path)) {
            fos.write(value.getBytes(StandardCharsets.UTF_8));
            fos.flush();
            return true;
        } catch (IOException e) {
            Log.e(TAG, "Error writing " + value + " to " + path, e);
            return false;
        }
    }

    private static void dlog(String msg) {
        if (DEBUG) {
            Log.d(TAG, msg);
        }
    }
}
