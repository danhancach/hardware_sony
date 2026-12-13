package com.sonyericsson.soundenhancement.backend

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioManager
import android.util.Log

// Dieu khien DSEE Ultimate (state qua AudioManager + DSP qua AIDL DseeEffect)
class DseeController(context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val prefs: SharedPreferences =
        context.getSharedPreferences("sound_enhancement_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val TAG = "DseeEffect"
        const val RATE_192000 = 192000
        const val RATE_96000 = 96000
        private const val KEY_CACHED_DSEE_RATE = "cached_dsee_rate"
        private val effectLock = Any()
        private var sharedEffect: DseeEffect? = null

        private fun syncEffectLocked(enabled: Boolean) {
            if (enabled) {
                try {
                    val eff = sharedEffect ?: DseeEffect(0).also {
                        sharedEffect = it
                        Log.i(TAG, "created DseeEffect id=${it.id} on session 0")
                    }
                    eff.enable(true)
                } catch (e: Exception) {
                    Log.w(TAG, "khong tao/bat duoc DseeEffect: ${e.message}")
                    sharedEffect?.releaseSafe()
                    sharedEffect = null
                }
            } else {
                val eff = sharedEffect
                sharedEffect = null
                if (eff != null) {
                    eff.enable(false)
                    eff.releaseSafe()
                }
            }
        }
    }

    // Doc trang thai DSEE
    fun isEnabled(): Boolean {
        return try {
            val param = audioManager.getParameters(AudioConstants.PARAM_DSEE_HX_STATE) ?: return false
            val parts = param.split("=")
            if (parts.size >= 2) {
                parts[1].trim() == "1"
            } else {
                false
            }
        } catch (e: Exception) {
            Log.w(AudioConstants.TAG, "Loi khi doc DSEE: $e")
            false
        }
    }

    // Bat hoac tat DSEE
    fun setEnabled(enabled: Boolean) {
        if (isEnabled() != enabled) {
            val stateStr = if (enabled) "1" else "0"
            audioManager.setParameters("${AudioConstants.PARAM_DSEE_HX_STATE}=$stateStr")
        }
        synchronized(effectLock) {
            syncEffectLocked(enabled)
        }
    }

    // Doc sample rate upscale cua DSEE tu HAL, fallback cache
    fun getUpscaleRate(): Int {
        try {
            val param = audioManager.getParameters(AudioConstants.PARAM_DSEE_UPSCALE_RATE)
            if (param != null) {
                val idx = param.indexOf('=')
                if (idx >= 0) {
                    val parsed = param.substring(idx + 1).trim().toIntOrNull()
                    if (parsed == RATE_96000 || parsed == RATE_192000) {
                        return parsed
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(AudioConstants.TAG, "Loi khi doc dsee_upscale_rate: $e")
        }
        val cached = prefs.getInt(KEY_CACHED_DSEE_RATE, RATE_192000)
        return if (cached == RATE_96000 || cached == RATE_192000) cached else RATE_192000
    }

    // Luu va day sample rate upscale xuong HAL
    fun setUpscaleRate(rate: Int) {
        val target = if (rate == RATE_96000) RATE_96000 else RATE_192000
        if (getUpscaleRate() == target) {
            return
        }
        prefs.edit().putInt(KEY_CACHED_DSEE_RATE, target).apply()
        try {
            audioManager.setParameters("${AudioConstants.PARAM_DSEE_UPSCALE_RATE}=$target")
            Log.i(AudioConstants.TAG, "setParameters dsee_upscale_rate=$target")
        } catch (e: Exception) {
            Log.w(AudioConstants.TAG, "Loi khi ghi dsee_upscale_rate: $e")
        }
    }

    fun fadeOut(durationMs: Int) {
        try {
            audioManager.setParameters("sony_sink_fade=0,$durationMs")
        } catch (e: Exception) {
            Log.w(TAG, "fadeOut loi: ${e.message}")
        }
    }

    fun fadeIn(durationMs: Int) {
        try {
            audioManager.setParameters("sony_sink_fade=1000,$durationMs")
        } catch (e: Exception) {
            Log.w(TAG, "fadeIn loi: ${e.message}")
        }
    }

    // Day lai dsee_hx_state=1 de AudioFlinger nhan lai tham so va invalidate track
    fun refreshRateChange() {
        try {
            audioManager.setParameters("${AudioConstants.PARAM_DSEE_HX_STATE}=1")
        } catch (e: Exception) {
            Log.w(TAG, "refreshRateChange loi: ${e.message}")
        }
    }

    // Khoi phuc AIDL effect khi khoi tao UI neu DSEE dang bat
    fun restoreEffect() {
        if (isEnabled()) {
            // Mirror dsee_hx_state vao AudioFlinger khi SE khoi dong lai
            try {
                audioManager.setParameters("${AudioConstants.PARAM_DSEE_HX_STATE}=1")
            } catch (e: Exception) {
                Log.w(AudioConstants.TAG, "Loi mirror DSEE state: ${e.message}")
            }
            synchronized(effectLock) {
                syncEffectLocked(true)
            }
        }
    }
}
