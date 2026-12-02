package com.sonyericsson.soundenhancement.backend

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.AudioManager
import android.os.UserHandle
import android.util.Log

// Dieu khien 360 Reality Audio va 360 Upmix
class SpatialAudioController(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val prefs: SharedPreferences = context.getSharedPreferences("sound_enhancement_prefs", Context.MODE_PRIVATE)

    companion object {
        const val UPMIX_PROFILE_MUSIC = 1
        const val UPMIX_PROFILE_CINEMA = 2
        const val UPMIX_PROFILE_AUTO = 3
        private const val KEY_CACHED_UPMIX_PROFILE = "cached_upmix_profile"
    }

    // Doc gia tri tho 360ra_upmix_headphone tu AudioManager (0..3)
    private fun readHalUpmixValue(): Int {
        return try {
            val param = audioManager.getParameters(AudioConstants.PARAM_360RA_UPMIX_HEADPHONE) ?: return 0
            val idx = param.indexOf('=')
            if (idx >= 0) {
                val parsed = param.substring(idx + 1).trim().toIntOrNull() ?: 0
                if (parsed in 0..3) parsed else 0
            } else {
                0
            }
        } catch (e: Exception) {
            Log.w(AudioConstants.TAG, "Loi khi doc 360 Upmix state: $e")
            0
        }
    }

    // Doc trang thai 360 Upmix headphone tu AudioManager parameter
    // Gia tri parameter: 0 = tat, 1 = bat (music), 2 = bat (cinema), 3 = bat (auto)
    fun isEnabled(): Boolean = readHalUpmixValue() > 0

    // Doc profile 360 Upmix hien tai (1 = Music, 2 = Cinema, 3 = Auto), khong ghi de prefs khi doc
    fun getProfile(): Int {
        val halVal = readHalUpmixValue()
        if (halVal in 1..3) {
            return halVal
        }
        val cached = prefs.getInt(KEY_CACHED_UPMIX_PROFILE, UPMIX_PROFILE_AUTO)
        return if (cached in 1..3) cached else UPMIX_PROFILE_AUTO
    }

    private fun applyUpmixState(enabled: Boolean, targetProfile: Int) {
        // 1. Cap nhat AudioFlinger parameters truc tiep
        val paramVal = if (enabled) targetProfile.toString() else "0"
        audioManager.setParameters("${AudioConstants.PARAM_360RA_UPMIX_HEADPHONE}=$paramVal")
        Log.i(AudioConstants.TAG, "setParameters 360ra_upmix_headphone=$paramVal")

        // 2. Phat broadcast ACTION_SET_UPMIX_CONFIG cho jp.co.sony.threesixtyra.system
        try {
            val intent = Intent().apply {
                setPackage("jp.co.sony.threesixtyra.system")
                action = AudioConstants.ACTION_SET_UPMIX_CONFIG
                putExtra(AudioConstants.EXTRA_UPMIX_MODE, targetProfile)
                putExtra(AudioConstants.EXTRA_UPMIX_ENABLED, enabled)
            }
            context.sendBroadcastAsUser(intent, UserHandle.ALL)
            Log.i(AudioConstants.TAG, "Da phat broadcast ACTION_SET_UPMIX_CONFIG: enabled=$enabled, mode=$targetProfile")
        } catch (e: Exception) {
            Log.w(AudioConstants.TAG, "Loi khi phat broadcast ACTION_SET_UPMIX_CONFIG: $e")
        }
    }

    // Luu va cap nhat profile 360 Upmix; neu dang bat thi day profile moi xuong HAL ngay
    fun setProfile(profile: Int) {
        val targetProfile = if (profile in 1..3) profile else UPMIX_PROFILE_AUTO
        val halVal = readHalUpmixValue()
        prefs.edit().putInt(KEY_CACHED_UPMIX_PROFILE, targetProfile).apply()
        if (halVal > 0 && halVal != targetProfile) {
            applyUpmixState(true, targetProfile)
        }
    }

    // Bat hoac tat 360 Upmix headphone va dong bo voi SystemMainService
    fun setEnabled(enabled: Boolean, profile: Int = -1) {
        val halVal = readHalUpmixValue()
        val currentEnabled = halVal > 0
        val cached = prefs.getInt(KEY_CACHED_UPMIX_PROFILE, UPMIX_PROFILE_AUTO)
        val fallbackProfile = if (halVal in 1..3) halVal else if (cached in 1..3) cached else UPMIX_PROFILE_AUTO
        val targetProfile = if (profile in 1..3) profile else fallbackProfile

        if (currentEnabled == enabled && (!enabled || halVal == targetProfile)) {
            return
        }
        prefs.edit().putInt(KEY_CACHED_UPMIX_PROFILE, targetProfile).apply()
        applyUpmixState(enabled, targetProfile)
    }
}
