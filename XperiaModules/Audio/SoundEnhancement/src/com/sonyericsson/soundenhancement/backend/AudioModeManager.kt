package com.sonyericsson.soundenhancement.backend

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.util.Log
import java.util.concurrent.Executors

// Quan ly che do am thanh qua ExtendedAudioService va SharedPreferences cache
class AudioModeManager(private val context: Context) {

    private val appContext = context.applicationContext
    private val contentResolver: ContentResolver get() = appContext.contentResolver
    private val prefs: SharedPreferences = appContext.getSharedPreferences("sound_enhancement_prefs", Context.MODE_PRIVATE)

    companion object {
        private val dbExecutor = Executors.newSingleThreadExecutor()

        @Volatile
        private var cachedMode: String? = null
    }

    // Doc che do hien tai tu cache, ExtendedAudioService hoac SharedPreferences
    fun getAudioEffectMode(): String {
        cachedMode?.let { return it }

        var mode: String? = null
        try {
            val uri = Uri.parse(AudioConstants.URI_EXTAUDIO_INFO)
            contentResolver.query(uri, null, "feature='${AudioConstants.SELECTION_EFFECT_SELECTOR}'", null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex("key_name")
                val valueIndex = cursor.getColumnIndex("key_value")
                if (nameIndex >= 0 && valueIndex >= 0) {
                    while (cursor.moveToNext()) {
                        val key = cursor.getString(nameIndex)
                        if (AudioConstants.KEY_DB_AUDIOEFFECT_MODE == key) {
                            mode = cursor.getString(valueIndex)
                            break
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(AudioConstants.TAG, "Loi khi doc audioeffect_mode tu db: $e")
        }

        // Neu db chua co thi fallback ve SharedPreferences hoac mac dinh MODE_RECOMMENDED
        val finalMode = mode ?: prefs.getString(AudioConstants.KEY_DB_AUDIOEFFECT_MODE, AudioConstants.MODE_RECOMMENDED) ?: AudioConstants.MODE_RECOMMENDED
        cachedMode = finalMode
        return finalMode
    }

    // Ghi hoac cap nhat mot khoa trong extaudio DB tren worker thread
    private fun upsertExtAudioKey(feature: String, keyName: String, value: String) {
        val uri = Uri.parse(AudioConstants.URI_EXTAUDIO_INFO)
        try {
            var rowId = -1L
            contentResolver.query(uri, null, "feature='$feature'", null, null)?.use { cursor ->
                val idIndex = cursor.getColumnIndex("_id")
                val nameIndex = cursor.getColumnIndex("key_name")
                if (idIndex >= 0 && nameIndex >= 0) {
                    while (cursor.moveToNext()) {
                        if (keyName == cursor.getString(nameIndex)) {
                            rowId = cursor.getLong(idIndex)
                            break
                        }
                    }
                }
            }
            if (rowId >= 0) {
                val rowUri = Uri.parse("${AudioConstants.URI_EXTAUDIO_INFO}/$rowId")
                val values = ContentValues().apply {
                    put("key_value", value)
                }
                contentResolver.update(rowUri, values, null, null)
            } else {
                val values = ContentValues().apply {
                    put("feature", feature)
                    put("key_name", keyName)
                    put("key_value", value)
                    put("version", 1)
                    put("hal_sync", 1)
                }
                contentResolver.insert(uri, values)
            }
            contentResolver.call(uri, "sync", feature, null as Bundle?)
        } catch (e: Exception) {
            Log.e(AudioConstants.TAG, "Loi khi cap nhat $keyName ($feature): $e")
        }
    }

    // Cap nhat che do am thanh va dong bo effectselector
    fun setAudioEffectMode(selectedMode: String) {
        cachedMode = selectedMode
        // Luu vao SharedPreferences truoc de UI luon nhat quan
        prefs.edit().putString(AudioConstants.KEY_DB_AUDIOEFFECT_MODE, selectedMode).apply()
        dbExecutor.execute {
            upsertExtAudioKey(AudioConstants.SELECTION_EFFECT_SELECTOR, AudioConstants.KEY_DB_AUDIOEFFECT_MODE, selectedMode)
        }
    }

    // Cap nhat danh sach custom effect (dolby, upmix, dsee - 360 va DSEE loai tru nhau)
    fun setCustomEffect(dolby: Boolean, upmix: Boolean, dsee: Boolean) {
        val active = ArrayList<String>(2)
        if (dolby) active.add("dolby")
        if (upmix) {
            active.add("upmix")
        } else if (dsee) {
            active.add("dsee")
        }
        val state = if (active.isEmpty()) "off" else active.joinToString(",")
        prefs.edit().putString(AudioConstants.KEY_DB_AUDIOEFFECT_CUSTOM_EFFECT, state).apply()
        dbExecutor.execute {
            upsertExtAudioKey(AudioConstants.SELECTION_EFFECT_SELECTOR, AudioConstants.KEY_DB_AUDIOEFFECT_CUSTOM_EFFECT, state)
        }
    }

    // Cap nhat profile custom (dolby profile, upmix profile)
    fun setCustomProfile(keyName: String, profileValue: String) {
        prefs.edit().putString(keyName, profileValue).apply()
        dbExecutor.execute {
            upsertExtAudioKey(AudioConstants.SELECTION_CUSTOM_PROFILE, keyName, profileValue)
        }
    }

    fun getCustomProfile(keyName: String, defaultVal: String): String {
        return prefs.getString(keyName, defaultVal) ?: defaultVal
    }
}
