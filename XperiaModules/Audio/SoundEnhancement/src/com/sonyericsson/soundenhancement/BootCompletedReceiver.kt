package com.sonyericsson.soundenhancement

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.sonyericsson.soundenhancement.backend.AudioConstants
import com.sonyericsson.soundenhancement.backend.AudioModeManager
import com.sonyericsson.soundenhancement.backend.AudioModeTransition
import com.sonyericsson.soundenhancement.backend.DolbyController
import com.sonyericsson.soundenhancement.backend.DseeController
import com.sonyericsson.soundenhancement.backend.GameEqController
import com.sonyericsson.soundenhancement.backend.SpatialAudioController

// Dong bo trang thai hieu ung am thanh sau khi boot (nhat la lan boot dau sau format data)
class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val appCtx = context.applicationContext
        val pendingResult = goAsync()
        Thread({
            try {
                syncOnBoot(appCtx)
            } catch (e: Exception) {
                Log.w(AudioConstants.TAG, "Loi dong bo hieu ung khi boot: $e")
            } finally {
                pendingResult.finish()
            }
        }, "SoundEnhanceBoot").start()
    }

    private fun syncOnBoot(appCtx: Context) {
        GameEqController.getInstance(appCtx).syncState()

        val modeManager = AudioModeManager(appCtx)
        val mode = modeManager.getAudioEffectMode()
        if (mode == AudioConstants.MODE_RECOMMENDED) {
            val prefs = appCtx.getSharedPreferences("sound_enhancement_prefs", Context.MODE_PRIVATE)
            if (!prefs.contains(AudioConstants.KEY_DB_AUDIOEFFECT_MODE)) {
                modeManager.setAudioEffectMode(AudioConstants.MODE_RECOMMENDED)
            }

            val spatial = SpatialAudioController(appCtx)
            if (spatial.isEnabled()) {
                spatial.setEnabled(false)
                Thread.sleep(AudioModeTransition.ROUTE_SETTLE_MS)
            }

            // Thu toi da 3 lan phong truong hop daxService/DMS khoi dong tre sau format data
            val dolby = DolbyController.getInstance(appCtx)
            for (attempt in 0 until 3) {
                if (dolby.isEnabled()) break
                dolby.setEnabled(true)
                if (dolby.isEnabled()) break
                if (attempt < 2) {
                    Thread.sleep(500L)
                }
            }

            Thread.sleep(AudioModeTransition.EFFECT_GAP_MS)
            val dsee = DseeController(appCtx)
            if (!dsee.isEnabled()) {
                dsee.setEnabled(true)
            } else {
                dsee.restoreEffect()
            }
        } else {
            DseeController(appCtx).restoreEffect()
        }
    }
}
