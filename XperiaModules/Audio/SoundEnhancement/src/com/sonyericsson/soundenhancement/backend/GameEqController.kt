package com.sonyericsson.soundenhancement.backend

import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.util.Log

// Dieu khien Game EQ (Dolby for games) theo dung giao thuc SomcGameEnhancer stock.
// Stock gui: somc_eq_enable=1/0, somc_eq_set_bandlevel=<csv dB>,
// hoi: somc_eq_feature, somc_eq_get_bandnum, somc_eq_get_centerfreq, somc_eq_get_bandlevel.
// PAL (SonyGameEqExt) la dau nhan cua cac key nay, khong phai prop he thong.
class GameEqController(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    companion object {
        const val SETTING_GAME_EQ = "dolby_dap_game"
        const val SETTING_GAME_EQ_LEVELS = "dolby_dap_game_eq_levels"

        // Tan so tam mac dinh don vi Hz khi DSP khong tra loi (10 dai chuan)
        val DEFAULT_CENTER_FREQS = intArrayOf(
            31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000
        )
        const val DEFAULT_BAND_COUNT = 10

        @Volatile
        private var instance: GameEqController? = null

        fun getInstance(context: Context): GameEqController {
            return instance ?: synchronized(this) {
                instance ?: GameEqController(context.applicationContext).also { instance = it }
            }
        }
    }

    private fun getIntParameter(key: String): Int? {
        return try {
            val raw = audioManager.getParameters(key) ?: return null
            // Dang "key=value"
            val value = raw.substringAfter('=', "").trim()
            value.toIntOrNull()
        } catch (e: Exception) {
            Log.w(AudioConstants.TAG, "Khong doc duoc param $key: $e")
            null
        }
    }

    private fun getCsvParameter(key: String): IntArray? {
        return try {
            val raw = audioManager.getParameters(key) ?: return null
            val payload = raw.substringAfter('=', "").trim()
            if (payload.isEmpty()) return null
            payload.split(',').mapNotNull { it.trim().toIntOrNull() }.toIntArray()
        } catch (e: Exception) {
            Log.w(AudioConstants.TAG, "Khong doc duoc param $key: $e")
            null
        }
    }

    // Thiet bi co Game EQ hay khong (PAL tra somc_eq_feature=1)
    fun isSupported(): Boolean = (getIntParameter("somc_eq_feature") ?: 0) != 0

    // So dai tan DSP bao; fallback so dai cua EQ bundle
    fun getBandCount(): Int {
        val count = getIntParameter("somc_eq_get_bandnum") ?: 0
        if (count in 1..20) return count
        return DEFAULT_BAND_COUNT
    }

    fun getCenterFreqs(): IntArray {
        val freqs = getCsvParameter("somc_eq_get_centerfreq")
        if (freqs != null && freqs.size >= getBandCount()) {
            // PAL/AELI tra don vi milliHz (31000..16000000), doi sang Hz truoc khi ve UI
            val isMilliHz = freqs.any { it >= 25000 }
            return if (isMilliHz) IntArray(freqs.size) { freqs[it] / 1000 } else freqs
        }
        return DEFAULT_CENTER_FREQS
    }

    // Band level hien tai (don vi dB, am hoac duong), uu tien gia tri da luu ben vung
    fun getBandLevels(): IntArray {
        val saved = try {
            Settings.Global.getString(context.contentResolver, SETTING_GAME_EQ_LEVELS)
        } catch (_: Exception) {
            null
        }
        if (!saved.isNullOrBlank()) {
            val parsed = saved.split(',')
                .mapNotNull { it.trim().toIntOrNull()?.coerceIn(-10, 10) }
                .toIntArray()
            if (parsed.isNotEmpty()) return parsed
        }
        val levels = getCsvParameter("somc_eq_get_bandlevel")
        if (levels != null && levels.isNotEmpty()) {
            return IntArray(levels.size) { levels[it].coerceIn(-10, 10) }
        }
        return IntArray(getBandCount()) { 0 }
    }

    fun setBandLevels(levels: IntArray) {
        if (levels.isEmpty()) return
        val csv = levels.joinToString(",") { it.coerceIn(-10, 10).toString() }
        try {
            Settings.Global.putString(context.contentResolver, SETTING_GAME_EQ_LEVELS, csv)
        } catch (e: Exception) {
            Log.w(AudioConstants.TAG, "Khong luu duoc $SETTING_GAME_EQ_LEVELS: $e")
        }
        try {
            audioManager.setParameters("somc_eq_set_bandlevel=$csv")
        } catch (e: Exception) {
            Log.w(AudioConstants.TAG, "Khong gui duoc somc_eq_set_bandlevel: $e")
        }
    }

    fun isEnabled(): Boolean {
        return try {
            val cr = context.contentResolver
            val value = Settings.Global.getInt(cr, SETTING_GAME_EQ, -1) // -1 = chua co key
            if (value == -1) {
                // Lan boot dau: bat mac dinh, sau do nguoi dung tu tat duoc
                Settings.Global.putInt(cr, SETTING_GAME_EQ, 1)
                true
            } else {
                value == 1
            }
        } catch (_: Exception) {
            false
        }
    }

    // Dolby for games hoat dong doc lap, khong tat/bat so le voi Dolby DAP
    fun setEnabled(enabled: Boolean) {
        val intVal = if (enabled) 1 else 0
        try {
            Settings.Global.putInt(context.contentResolver, SETTING_GAME_EQ, intVal)
        } catch (e: Exception) {
            Log.w(AudioConstants.TAG, "Loi khi ghi Settings.Global $SETTING_GAME_EQ: $e")
        }
        try {
            audioManager.setParameters("somc_eq_enable=$intVal")
        } catch (e: Exception) {
            Log.w(AudioConstants.TAG, "Khong gui duoc somc_eq_enable: $e")
        }
        if (enabled) {
            // Day lai bang band de DSP co he so ngay khi bat, khong doi nguoi dung keo
            setBandLevels(getBandLevels())
        }
    }

    // Day lai trang thai sau khi HAL/audioserver khoi dong lai (param khong ben vung)
    fun syncState() {
        try {
            val rawGames = Settings.System.getString(
                context.contentResolver, "gamespace_game_list"
            ) ?: ""
            val gameCsv = rawGames.split(";")
                .map { it.substringBefore("=").trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString(",")
            audioManager.setParameters("somc-gamespace-apps=$gameCsv")
        } catch (e: Exception) {
            Log.w(AudioConstants.TAG, "Khong day duoc somc-gamespace-apps: $e")
        }
        val enabled = isEnabled()
        try {
            audioManager.setParameters("somc_eq_enable=${if (enabled) 1 else 0}")
        } catch (_: Exception) {
        }
        setBandLevels(getBandLevels())
    }
}
