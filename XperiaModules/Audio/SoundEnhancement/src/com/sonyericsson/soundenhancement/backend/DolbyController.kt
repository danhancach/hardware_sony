package com.sonyericsson.soundenhancement.backend

import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.util.Log
import org.json.JSONArray
import kotlin.math.roundToInt

// Dieu khien Dolby Sound bam sat DolbyEffectSettings (SE 1VII) + DolbyEffectController (dapUI 1VII)
class DolbyController(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    // Giong DolbyEffectSettings 1VII: giu primary (-1, 0) va tao control (0, 0) khi can ghi
    private var primaryEffect: DolbyDapEffect? = null
    private var controlEffect: DolbyDapEffect? = null

    companion object {
        val EFFECT_TYPE_DAP = DolbyDapEffect.EFFECT_TYPE_DAP
        val EFFECT_TYPE_NULL = DolbyDapEffect.EFFECT_TYPE_NULL

        // Hang so compat cho SoundSettingsFragment observer va Settings fallback
        const val ACTION_DAP_PARAMS_UPDATE = "com.dolby.intent.action.DAP_PARAMS_UPDATE"
        const val SETTING_DOLBY_STATE = "dolby_dap_state"
        const val SETTING_DOLBY_PROFILE = "dolby_dap_profile"
        // Cong tac Dolby cho game (Game EQ) luu qua reboot
        const val SETTING_DOLBY_GAME = "dolby_dap_game"

        // Cac Profile am thanh cua dax-default 1VII (slot 3 = Voice)
        const val PROFILE_DYNAMIC = 0
        const val PROFILE_MOVIE = 1
        const val PROFILE_MUSIC = 2
        const val PROFILE_VOICE = 3
        const val PROFILE_COUNT = 4

        // Cac che do Bo can bang thong minh (IEQ)
        const val IEQ_OFF = 0
        const val IEQ_BRIGHT = 1
        const val IEQ_BALANCED = 2
        const val IEQ_WARM = 4

        // Nguong Dialogue Enhancer (dapUI: SeekBar max=9, 0 = Off, 1..9 = muc)
        const val DE_MAX_LEVEL = 9

        // Nguong Volume Leveler (DolbyAudioEffect: 0..10)
        const val VL_MAX_AMOUNT = 10

        // Bang nang luc control theo dapUI 1VII: Dynamic tu dong theo noi dung nen
        // khong bat DE, chi Movie/Voice co DE (0..9).
        fun supportsDialogueEnhancer(profile: Int): Boolean =
            (profile == PROFILE_MOVIE || profile == PROFILE_VOICE)

        // Bo can bang thong minh (IEQ) dung duoc o ca 4 profile
        fun supportsIeq(profile: Int): Boolean = profile in 0 until PROFILE_COUNT

        // Bo can bang do hoa (GEQ) chi dung o Movie/Music; Dynamic va Voice tat/xam
        fun supportsGeq(profile: Int): Boolean =
            (profile == PROFILE_MOVIE || profile == PROFILE_MUSIC)

        @Volatile
        private var instance: DolbyController? = null

        fun getInstance(context: Context): DolbyController {
            return instance ?: synchronized(this) {
                instance ?: DolbyController(context.applicationContext).also { instance = it }
            }
        }
    }

    @Synchronized
    private fun getOrCreateEffect(requireControl: Boolean): DolbyDapEffect? {
        if (primaryEffect == null) {
            primaryEffect = runCatching { DolbyDapEffect(-1, 0) }
                .onFailure { Log.w(AudioConstants.TAG, "Khong the tao primary DolbyDapEffect: $it") }
                .getOrNull()
        }
        if (!requireControl) {
            return controlEffect ?: primaryEffect
        }
        val currentControl = controlEffect
        if (currentControl != null && currentControl.hasControlSafe()) {
            return currentControl
        }
        val currentPrimary = primaryEffect
        if (currentPrimary != null && currentPrimary.hasControlSafe()) {
            return currentPrimary
        }
        if (controlEffect != null) {
            runCatching { controlEffect?.release() }
            controlEffect = null
        }
        controlEffect = runCatching { DolbyDapEffect(0, 0) }
            .onFailure { Log.w(AudioConstants.TAG, "Khong the tao control DolbyDapEffect: $it") }
            .getOrNull()
        return controlEffect ?: primaryEffect
    }

    @Synchronized
    private fun invalidateEffects() {
        runCatching { controlEffect?.release() }
        controlEffect = null
        runCatching { primaryEffect?.release() }
        primaryEffect = null
    }

    private inline fun <T> withEffectRetry(
        tag: String,
        requireControl: Boolean = false,
        block: (DolbyDapEffect) -> T,
    ): T? {
        for (attempt in 0..1) {
            val effect = getOrCreateEffect(requireControl) ?: return null
            try {
                return block(effect)
            } catch (e: Exception) {
                Log.w(AudioConstants.TAG, "Loi khi $tag (lan ${attempt + 1}): $e")
                invalidateEffects()
            }
        }
        return null
    }

    // Doc trang thai bat/tat tu DSP, fallback Settings.Global
    fun isEnabled(): Boolean {
        val dspState = withEffectRetry("isEnabled") { it.getDsOn() }
        if (dspState != null) {
            return dspState
        }
        return try {
            Settings.Global.getInt(context.contentResolver, SETTING_DOLBY_STATE, -1) == 1
        } catch (_: Exception) {
            false
        }
    }

    // Bat hoac tat Dolby tren DSP + dong bo Settings.Global (compat) va AudioManager HAL
    fun setEnabled(enabled: Boolean) {
        val intVal = if (enabled) 1 else 0
        withEffectRetry("setEnabled($enabled)", requireControl = true) { effect ->
            effect.setDsOn(enabled)
        }
        try {
            Settings.Global.putInt(context.contentResolver, SETTING_DOLBY_STATE, intVal)
        } catch (e: Exception) {
            Log.w(AudioConstants.TAG, "Loi khi ghi Settings.Global $SETTING_DOLBY_STATE: $e")
        }
        audioManager.setParameters(
            "${AudioConstants.PARAM_DOLBY_DAP_ENABLE}=$intVal;${AudioConstants.PARAM_DOLBY_DEC_EXIST}=$intVal",
        )
    }

    // Doc profile hien tai tu DSP, fallback Settings.Global
    fun getProfile(): Int {
        val dspProfile = withEffectRetry("getProfile") { it.getProfile() }
        if (dspProfile != null && dspProfile in 0 until PROFILE_COUNT) {
            return dspProfile
        }
        return try {
            Settings.Global.getInt(context.contentResolver, SETTING_DOLBY_PROFILE, PROFILE_DYNAMIC)
                .coerceIn(0, PROFILE_COUNT - 1)
        } catch (_: Exception) {
            PROFILE_DYNAMIC
        }
    }

    // Chuyen doi profile Dolby (khong sua dle_profile vi blob 1VII dung dolby_profile + AudioEffect)
    fun setProfile(profile: Int) {
        val target = profile.coerceIn(0, PROFILE_COUNT - 1)
        withEffectRetry("setProfile($target)", requireControl = true) { effect ->
            effect.setProfile(target)
        }
        try {
            Settings.Global.putInt(context.contentResolver, SETTING_DOLBY_PROFILE, target)
        } catch (e: Exception) {
            Log.w(AudioConstants.TAG, "Loi khi ghi Settings.Global $SETTING_DOLBY_PROFILE: $e")
        }
        audioManager.setParameters("dolby_profile=$target")
    }

    fun numProfiles(): Int {
        return withEffectRetry("numProfiles") { it.numProfiles() } ?: PROFILE_COUNT
    }

    // ==========================================
    // CONG TAC DOLBY CHO GAME (Game EQ)
    // ==========================================

    // Doc trang thai cong tac tu Settings.Global (khong co node DSP rieng)
    fun isGameEnhancerActive(): Boolean {
        return try {
            Settings.Global.getInt(context.contentResolver, SETTING_DOLBY_GAME, 0) == 1
        } catch (_: Exception) {
            false
        }
    }

    // Gui param game_enhancer_active xuong PAL + luu lai de khoi phuc sau reboot.
    // wsr-debt: ceiling = chi gui param thu cong, khong tu phat hien ung dung game dang
    // foreground nhu SomcGameEnhancer cua stock; upgrade = dung UsageStatsManager hoac port
    // monitor cua SomcGameEnhancer de tu bat/tat theo tien trinh game.
    fun setGameEnhancerActive(enabled: Boolean) {
        val intVal = if (enabled) 1 else 0
        try {
            Settings.Global.putInt(context.contentResolver, SETTING_DOLBY_GAME, intVal)
        } catch (e: Exception) {
            Log.w(AudioConstants.TAG, "Loi khi ghi Settings.Global $SETTING_DOLBY_GAME: $e")
        }
        audioManager.setParameters("${AudioConstants.PARAM_GAME_ENHANCER_ACTIVE}=$intVal")
    }

    fun getProfileName(profile: Int = getProfile()): String {
        val target = profile.coerceIn(0, PROFILE_COUNT - 1)
        return withEffectRetry("getProfileName($target)") { it.getProfileName(target) } ?: ""
    }

    // ==========================================
    // CAC THAM SO PER-PROFILE TRONG DSP 1VII
    // ==========================================

    fun getIeqPreset(): Int {
        val profile = getProfile()
        return withEffectRetry("getIeqPreset($profile)") {
            it.getDapParam(profile, DsParams.IEQ_PRESET).firstOrNull()
        } ?: IEQ_OFF
    }

    fun setIeqPreset(preset: Int) {
        val profile = getProfile()
        withEffectRetry("setIeqPreset($profile, $preset)", requireControl = true) { effect ->
            effect.setDapParam(profile, DsParams.IEQ_PRESET, intArrayOf(preset))
        }
        audioManager.setParameters("dle_ieq_preset=$preset")
    }

    fun isDialogueEnhancerEnabled(): Boolean {
        val profile = getProfile()
        return withEffectRetry("isDialogueEnhancerEnabled($profile)") {
            (it.getDapParam(profile, DsParams.DIALOG_ENHANCEMENT_ENABLE).firstOrNull() ?: 0) != 0
        } ?: false
    }

    fun setDialogueEnhancerEnabled(enabled: Boolean) {
        val profile = getProfile()
        withEffectRetry("setDialogueEnhancerEnabled($profile, $enabled)", requireControl = true) { effect ->
            effect.setDapParam(profile, DsParams.DIALOG_ENHANCEMENT_ENABLE, intArrayOf(if (enabled) 1 else 0))
        }
    }

    fun getDialogueEnhancerAmount(): Int {
        val profile = getProfile()
        return withEffectRetry("getDialogueEnhancerAmount($profile)") {
            it.getDapParam(profile, DsParams.DIALOG_ENHANCEMENT_AMOUNT).firstOrNull()
        }?.coerceIn(0, DE_MAX_LEVEL) ?: 0
    }

    // Muc hien thi tren thanh DE: 0 neu DE dang tat trong DSP (khop VoiceFragment dapUI)
    fun getDialogueEnhancerLevel(): Int {
        return if (isDialogueEnhancerEnabled()) getDialogueEnhancerAmount() else 0
    }

    // Chinh DE 0..9 theo profile hien tai: 0 -> tat DE (giu amount cu); 1..9 -> bat DE + set amount
    fun setDialogueEnhancerLevel(level: Int) {
        val clamped = level.coerceIn(0, DE_MAX_LEVEL)
        val profile = getProfile()
        withEffectRetry("setDialogueEnhancerLevel($profile, $clamped)", requireControl = true) { effect ->
            if (clamped == 0) {
                effect.setDapParam(profile, DsParams.DIALOG_ENHANCEMENT_ENABLE, intArrayOf(0))
            } else {
                effect.setDapParam(profile, DsParams.DIALOG_ENHANCEMENT_ENABLE, intArrayOf(1))
                effect.setDapParam(profile, DsParams.DIALOG_ENHANCEMENT_AMOUNT, intArrayOf(clamped))
            }
        }
        audioManager.setParameters("dle_den_amount=$clamped")
    }

    fun isVolumeLevelerEnabled(): Boolean {
        val profile = getProfile()
        return withEffectRetry("isVolumeLevelerEnabled($profile)") {
            (it.getDapParam(profile, DsParams.DOLBY_VOLUME_LEVELER_ENABLE).firstOrNull() ?: 0) != 0
        } ?: false
    }

    fun setVolumeLevelerEnabled(enabled: Boolean) {
        val profile = getProfile()
        withEffectRetry("setVolumeLevelerEnabled($profile, $enabled)", requireControl = true) { effect ->
            effect.setDapParam(profile, DsParams.DOLBY_VOLUME_LEVELER_ENABLE, intArrayOf(if (enabled) 1 else 0))
        }
    }

    fun getVolumeLevelerAmount(): Int {
        val profile = getProfile()
        return withEffectRetry("getVolumeLevelerAmount($profile)") {
            it.getDapParam(profile, DsParams.VOLUME_LEVELER_AMOUNT).firstOrNull()
        }?.coerceIn(0, VL_MAX_AMOUNT) ?: 0
    }

    fun setVolumeLevelerAmount(amount: Int) {
        val clamped = amount.coerceIn(0, VL_MAX_AMOUNT)
        val profile = getProfile()
        withEffectRetry("setVolumeLevelerAmount($profile, $clamped)", requireControl = true) { effect ->
            effect.setDapParam(profile, DsParams.VOLUME_LEVELER_AMOUNT, intArrayOf(clamped))
        }
    }

    // Doc mang 20 diem tu DSP theo profile hien tai va quy doi ve 10 dai tan (index chan 0,2,...,18)
    fun getGeqBandGains(): FloatArray {
        val profile = getProfile()
        val dap20 = withEffectRetry("getGeqBandGains($profile)") {
            it.getDapParam(profile, DsParams.GEQ_BAND_GAINS)
        } ?: return FloatArray(10) { 0.0f }

        if (dap20.size < DsParams.GEQ_BAND_COUNT) {
            return FloatArray(10) { 0.0f }
        }
        return FloatArray(10) { i ->
            val rawDb = dap20[i * 2] / 16.0f
            val rounded = (rawDb * 10.0f).roundToInt() / 10.0f
            rounded.coerceIn(-5.0f, 5.0f)
        }
    }

    // Gui 10 dai tan -> noi suy 20 diem theo profile hien tai; toan 0 -> tat geon
    fun setGeqBandGains(gains: FloatArray) {
        val clamped10 = FloatArray(10) { i ->
            if (i < gains.size) gains[i].coerceIn(-5.0f, 5.0f) else 0.0f
        }
        val allZero = clamped10.all { kotlin.math.abs(it) < 0.05f }
        val dap20 = if (allZero) IntArray(20) { 0 } else calculateDapGeq20(clamped10)
        val geqEnable = if (allZero) 0 else 1
        val profile = getProfile()

        withEffectRetry("setGeqBandGains($profile)", requireControl = true) { effect ->
            effect.setDapParam(profile, DsParams.GRAPHIC_EQUALIZER_ENABLE, intArrayOf(geqEnable))
            effect.setDapParam(profile, DsParams.GEQ_BAND_GAINS, dap20)
        }

        val jsonArray = JSONArray()
        for (v in dap20) {
            jsonArray.put(v)
        }
        audioManager.setParameters("dle_geq_gains=$jsonArray")
    }

    // Bat/tat bo can bang do hoa cua 1 profile (dung khi profile khong ho tro GEQ)
    fun setGeqEnabled(enabled: Boolean, profile: Int = getProfile()) {
        val target = profile.coerceIn(0, PROFILE_COUNT - 1)
        withEffectRetry("setGeqEnabled($target, $enabled)", requireControl = true) { effect ->
            effect.setDapParam(
                target,
                DsParams.GRAPHIC_EQUALIZER_ENABLE,
                intArrayOf(if (enabled) 1 else 0),
            )
        }
    }

    fun isProfileModified(profile: Int = getProfile()): Boolean {
        val target = profile.coerceIn(0, PROFILE_COUNT - 1)
        return withEffectRetry("isProfileModified($target)") {
            it.isProfileModified(target)
        } ?: false
    }

    fun resetProfileSettings(profile: Int = getProfile()): Boolean {
        val target = profile.coerceIn(0, PROFILE_COUNT - 1)
        val ok = withEffectRetry("resetProfileSettings($target)", requireControl = true) { effect ->
            effect.resetProfile(target)
            true
        } ?: false
        if (ok) {
            val reset20 = withEffectRetry("readResetGeq($target)") {
                it.getDapParam(target, DsParams.GEQ_BAND_GAINS)
            }
            if (reset20 != null && reset20.size == DsParams.GEQ_BAND_COUNT) {
                val jsonArray = JSONArray()
                for (v in reset20) {
                    jsonArray.put(v)
                }
                audioManager.setParameters("dle_geq_gains=$jsonArray")
            }
        }
        return ok
    }

    // Thuat toan tinh toan mang 20 diem noi suy tu 10 dai tan (don vi 1/16 dB)
    private fun calculateDapGeq20(bands10: FloatArray): IntArray {
        val result = IntArray(20)
        val f = 16.0f

        result[0] = (bands10[0] * f).toInt()
        result[1] = (((bands10[0] + bands10[1]) / 2.0f) * f).toInt()

        for (i in 1..8) {
            result[i * 2 - 1] = (((bands10[i - 1] + bands10[i]) / 2.0f) * f).toInt()
            result[i * 2] = (bands10[i] * f).toInt()
            result[i * 2 + 1] = (((bands10[i] + bands10[i + 1]) / 2.0f) * f).toInt()
        }

        result[17] = (((bands10[8] + bands10[9]) / 2.0f) * f).toInt()
        result[18] = (bands10[9] * f).toInt()
        result[19] = (bands10[9] * f).toInt()

        return result
    }

    @Synchronized
    fun release() {
        invalidateEffects()
    }

    // Day lai trang thai cong tac game cho PAL sau khi HAL khoi dong lai (param khong ben vung)
    fun syncGameEnhancerParam() {
        val intVal = if (isGameEnhancerActive()) 1 else 0
        audioManager.setParameters("${AudioConstants.PARAM_GAME_ENHANCER_ACTIVE}=$intVal")
    }
}
