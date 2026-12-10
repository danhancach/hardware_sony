package com.sonyericsson.soundenhancement.backend

import android.media.audiofx.AudioEffect
import android.util.Log
import java.util.UUID

// Lop bao AudioEffect dieu khien AIDL effect DSEE (libdseeaidl.so)
class DseeEffect(audioSession: Int = 0) : AudioEffect(
    EFFECT_TYPE_NULL,
    EFFECT_DSEE_UUID,
    0,
    audioSession,
) {
    companion object {
        private const val TAG = "DseeEffect"
        val EFFECT_DSEE_UUID: UUID = UUID.fromString("0ca9dd34-7a41-11ee-b962-0242ac120002")
        val EFFECT_TYPE_NULL: UUID = UUID.fromString("ec7178ec-e5e1-4432-a3f4-4f4a7e4fb08d")
    }

    fun enable(on: Boolean): Boolean {
        return try {
            val rc = super.setEnabled(on)
            val ctrl = runCatching { super.hasControl() }.getOrDefault(false)
            Log.i(TAG, "enable($on) rc=$rc id=$id hasControl=$ctrl")
            rc == AudioEffect.SUCCESS
        } catch (e: IllegalStateException) {
            Log.w(TAG, "enable($on) IllegalStateException: ${e.message}")
            false
        } catch (e: UnsupportedOperationException) {
            Log.w(TAG, "enable($on) UnsupportedOperationException: ${e.message}")
            false
        }
    }

    fun releaseSafe() {
        try {
            super.release()
            Log.i(TAG, "released DSEE effect")
        } catch (e: Exception) {
            Log.w(TAG, "releaseSafe loi: ${e.message}")
        }
    }
}
