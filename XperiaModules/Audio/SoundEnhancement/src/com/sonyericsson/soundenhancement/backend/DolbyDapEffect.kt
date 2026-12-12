package com.sonyericsson.soundenhancement.backend

import android.media.audiofx.AudioEffect
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

// Hang so ma tham so DAP va lenh AudioEffect cua stack Dolby 1VII (tuong thich com.dolby.dax.DsParams)
object DsParams {
    const val EFFECT_PARAM_EFFECT_ENABLE = 0
    const val EFFECT_PARAM_PROFILE_PARAMETER = 0x01000000        // 16777216
    const val EFFECT_PARAM_PROFILE_PORT_PARAMETER = 0x02000000   // 33554432
    const val EFFECT_PARAM_PROFILE_NUM = 0x03000000              // 50331648
    const val EFFECT_PARAM_IEQ_PRESETS_NUM = 0x04000000          // 67108864
    const val EFFECT_PARAM_CPDP_VALUES = 5
    const val EFFECT_PARAM_PROFILE_NAME = 6
    const val EFFECT_PARAM_IEQ_PRESET_NAME = 8
    const val EFFECT_PARAM_PROFILE = 0x0A000000                  // 167772160
    const val EFFECT_PARAM_PROFILE_SETTINGS_MODIFIED = 0x0B000000 // 184549376
    const val EFFECT_PARAM_RESET_PROFILE_SETTINGS = 0x0C000000   // 201326592
    const val EFFECT_PARAM_MONO_SPEAKER = 0x0D000000             // 218103808

    const val DOLBY_HEADPHONE_VIRTUALIZER = 101 // vdhe
    const val DOLBY_SPEAKER_VIRTUALIZER = 102   // vspe
    const val DOLBY_VOLUME_LEVELER_ENABLE = 103 // dvle
    const val IEQ_PRESET = 104                  // ieid
    const val DIALOG_ENHANCEMENT_ENABLE = 105   // deon
    const val GRAPHIC_EQUALIZER_ENABLE = 106    // geon
    const val IEQ_AMOUNT = 107                  // iea
    const val DIALOG_ENHANCEMENT_AMOUNT = 108   // dea
    const val DIALOG_ENHANCEMENT_DUCKING = 109  // ded
    const val GEQ_BAND_GAINS = 110              // gebg (20 band)
    const val BASS_ENABLE = 111                 // beon
    const val VIRTUAL_BASS_ENABLE = 112         // vbon
    const val STEREO_WIDENING_AMOUNT = 113      // vssd
    const val REVERB_REDUCTION_ENABLE = 114     // rvse
    const val REVERB_REDUCTION_AMOUNT = 115     // rvsa
    const val VOLUME_LEVELER_AMOUNT = 116       // dvla

    const val GEQ_BAND_COUNT = 20
}

// Lop bao AudioEffect bam sat com.dolby.dax.DolbyAudioEffect cua 1VII
class DolbyDapEffect(priority: Int, audioSession: Int) : AudioEffect(
    EFFECT_TYPE_NULL,
    EFFECT_TYPE_DAP,
    priority,
    audioSession,
) {
    companion object {
        val EFFECT_TYPE_DAP: UUID = UUID.fromString("9d4921da-8225-4f29-aefa-39537a04bcaa")
        // Phai trung AudioEffect.EFFECT_TYPE_NULL cua AOSP (isNullUuid so sanh memcmp
        // voi EFFECT_UUID_NULL trong EffectsFactoryHalInterface.cpp), neu sai thi
        // AudioFlinger di tim descriptor cua uuid rac -> NAME_NOT_FOUND -> status -32.
        val EFFECT_TYPE_NULL: UUID = AudioEffect.EFFECT_TYPE_NULL
        private const val DAX_VERSION = "DAX3"
    }

    fun getDsVersion(): String = DAX_VERSION

    fun hasControlSafe(): Boolean {
        return try {
            super.hasControl()
        } catch (_: IllegalStateException) {
            false
        }
    }

    fun setDsOn(enable: Boolean) {
        setBoolParam(DsParams.EFFECT_PARAM_EFFECT_ENABLE, enable)
        checkReturnValue(super.setEnabled(enable))
    }

    fun getDsOn(): Boolean = getBoolParam(DsParams.EFFECT_PARAM_EFFECT_ENABLE)

    fun setProfile(profile: Int) {
        setIntParam(DsParams.EFFECT_PARAM_PROFILE, profile)
    }

    fun getProfile(): Int = getIntParam(DsParams.EFFECT_PARAM_PROFILE)

    fun numProfiles(): Int = getIntParam(DsParams.EFFECT_PARAM_PROFILE_NUM)

    fun isMonoSpeaker(): Boolean = getBoolParam(DsParams.EFFECT_PARAM_MONO_SPEAKER)

    fun getProfileName(profile: Int): String {
        val buf = ByteArray(32)
        checkReturnValue(getParameter((profile shl 16) + DsParams.EFFECT_PARAM_PROFILE_NAME, buf))
        return String(buf, Charsets.UTF_8).trim('\u0000', ' ')
    }

    fun isProfileModified(profile: Int): Boolean {
        val buf = ByteArray(12)
        // 184549381 = EFFECT_PARAM_PROFILE_SETTINGS_MODIFIED (0x0B000000) + EFFECT_PARAM_CPDP_VALUES (5)
        checkReturnValue(getParameter(184549381 + (profile shl 16), buf))
        return readInt32(buf) > 0
    }

    fun resetProfile(profile: Int) {
        setIntParam(DsParams.EFFECT_PARAM_RESET_PROFILE_SETTINGS, profile)
    }

    fun setDapParam(profile: Int, paramId: Int, values: IntArray) {
        if (paramId == DsParams.GEQ_BAND_GAINS && values.size != DsParams.GEQ_BAND_COUNT) {
            throw IllegalArgumentException("Invalid GEQ gains length: ${values.size}")
        }
        if (paramId == DsParams.DOLBY_SPEAKER_VIRTUALIZER && runCatching { isMonoSpeaker() }.getOrDefault(false)) {
            throw UnsupportedOperationException("Speaker virtualizer unsupported on mono speaker")
        }
        val buf = ByteBuffer.allocate((values.size + 4) * 4).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(DsParams.EFFECT_PARAM_PROFILE_PARAMETER)
        buf.putInt(values.size + 1)
        buf.putInt(profile)
        buf.putInt(paramId)
        for (v in values) {
            buf.putInt(v)
        }
        checkReturnValue(setParameter(DsParams.EFFECT_PARAM_CPDP_VALUES, buf.array()))
    }

    fun setDapParam(profile: Int, port: Int, paramId: Int, values: IntArray) {
        if (paramId == DsParams.GEQ_BAND_GAINS && values.size != DsParams.GEQ_BAND_COUNT) {
            throw IllegalArgumentException("Invalid GEQ gains length: ${values.size}")
        }
        if (paramId == DsParams.DOLBY_SPEAKER_VIRTUALIZER && runCatching { isMonoSpeaker() }.getOrDefault(false)) {
            throw UnsupportedOperationException("Speaker virtualizer unsupported on mono speaker")
        }
        val buf = ByteBuffer.allocate((values.size + 5) * 4).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(DsParams.EFFECT_PARAM_PROFILE_PORT_PARAMETER)
        buf.putInt(values.size + 1)
        buf.putInt(profile)
        buf.putInt(port)
        buf.putInt(paramId)
        for (v in values) {
            buf.putInt(v)
        }
        checkReturnValue(setParameter(DsParams.EFFECT_PARAM_CPDP_VALUES, buf.array()))
    }

    fun getDapParam(profile: Int, paramId: Int): IntArray {
        val len = if (paramId == DsParams.GEQ_BAND_GAINS) DsParams.GEQ_BAND_COUNT else 1
        val buf = ByteArray((len + 2) * 4)
        // 16777221 = EFFECT_PARAM_PROFILE_PARAMETER (0x01000000) + EFFECT_PARAM_CPDP_VALUES (5)
        checkReturnValue(getParameter(16777221 + (paramId shl 16) + (profile shl 8), buf))
        return readInt32Array(buf, len)
    }

    fun getDapParam(profile: Int, port: Int, paramId: Int): IntArray {
        val len = if (paramId == DsParams.GEQ_BAND_GAINS) DsParams.GEQ_BAND_COUNT else 1
        val buf = ByteArray((len + 2) * 4)
        // 33554437 = EFFECT_PARAM_PROFILE_PORT_PARAMETER (0x02000000) + EFFECT_PARAM_CPDP_VALUES (5)
        val profilePort = (port shl 8) or (profile shl 12)
        checkReturnValue(getParameter(33554437 + (paramId shl 16) + profilePort, buf))
        return readInt32Array(buf, len)
    }

    fun isGeqEnabled(port: Int): Boolean {
        val enabled = getDapParam(getProfile(), port, DsParams.GRAPHIC_EQUALIZER_ENABLE)
        return enabled.firstOrNull()?.let { it != 0 } ?: false
    }

    fun setGeqBandGains(gains: IntArray) {
        if (gains.size != DsParams.GEQ_BAND_COUNT) {
            throw IllegalArgumentException("Invalid GEQ gains length: ${gains.size}")
        }
        setDapParam(getProfile(), DsParams.GEQ_BAND_GAINS, gains)
    }

    fun getGeqBandGains(): IntArray = getDapParam(getProfile(), DsParams.GEQ_BAND_GAINS)

    fun setIeqPreset(preset: Int) {
        setDapParam(getProfile(), DsParams.IEQ_PRESET, intArrayOf(preset))
    }

    fun setIeqPreset(preset: Int, port: Int) {
        setDapParam(getProfile(), port, DsParams.IEQ_PRESET, intArrayOf(preset))
    }

    fun getIeqPreset(): Int = getDapParam(getProfile(), DsParams.IEQ_PRESET).firstOrNull() ?: 0

    fun getIeqPreset(port: Int): Int = getDapParam(getProfile(), port, DsParams.IEQ_PRESET).firstOrNull() ?: 0

    private fun setBoolParam(paramId: Int, value: Boolean) {
        setIntParam(paramId, if (value) 1 else 0)
    }

    private fun setIntParam(paramId: Int, value: Int) {
        val buf = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(paramId)
        buf.putInt(1)
        buf.putInt(value)
        checkReturnValue(setParameter(DsParams.EFFECT_PARAM_CPDP_VALUES, buf.array()))
    }

    private fun getBoolParam(paramId: Int): Boolean = getIntParam(paramId) > 0

    private fun getIntParam(paramId: Int): Int {
        val buf = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(paramId)
        val arr = buf.array()
        checkReturnValue(getParameter(paramId + DsParams.EFFECT_PARAM_CPDP_VALUES, arr))
        return readInt32(arr)
    }

    private fun readInt32(buf: ByteArray): Int {
        return ByteBuffer.wrap(buf, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
    }

    private fun readInt32Array(buf: ByteArray, length: Int): IntArray {
        val count = minOf(buf.size ushr 2, length)
        val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
        return IntArray(count) { bb.int }
    }

    private fun checkReturnValue(ret: Int) {
        if (ret < 0) {
            when (ret) {
                -5 -> throw UnsupportedOperationException("DolbyDapEffect: invalid parameter operation")
                -4 -> throw IllegalArgumentException("DolbyDapEffect: bad parameter value")
                else -> throw RuntimeException("DolbyDapEffect: set/get parameter error ($ret)")
            }
        }
    }
}
