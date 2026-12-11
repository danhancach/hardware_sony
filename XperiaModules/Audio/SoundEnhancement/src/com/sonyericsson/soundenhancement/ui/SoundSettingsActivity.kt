package com.sonyericsson.soundenhancement.ui

import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.service.quicksettings.TileService
import com.sonyericsson.soundenhancement.R
import com.xperia.settings.ui.XperiaCollapsingToolbarBaseActivity

// Man hinh chinh Cai dat am thanh Sony dung chung SettingsBasePreferenceFragment voi menu Xperia
open class SoundSettingsActivity : XperiaCollapsingToolbarBaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.sound_enhance_audio_settings_title)
        volumeControlStream = AudioManager.STREAM_MUSIC

        val contentFrame = com.android.settingslib.collapsingtoolbar.R.id.content_frame
        if (supportFragmentManager.findFragmentById(contentFrame) == null) {
            supportFragmentManager.beginTransaction()
                .replace(
                    contentFrame,
                    SoundSettingsFragment.newInstance(
                        isQsTileSpeakerMonoIntent(intent),
                        isWindNrPanelIntent(intent),
                    ),
                    TAG,
                )
                .commit()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val fragment = supportFragmentManager.findFragmentByTag(TAG) as? SoundSettingsFragment
        if (isQsTileSpeakerMonoIntent(intent)) {
            fragment?.scrollToSpeakerPortraitMono()
        } else if (isWindNrPanelIntent(intent)) {
            fragment?.scrollToRecording()
        }
    }

    private fun isQsTileSpeakerMonoIntent(targetIntent: Intent?): Boolean =
        targetIntent?.action == TileService.ACTION_QS_TILE_PREFERENCES

    // Camera (Photo Pro) mo panel am thanh kem extra nay de vao thang chat luong ban ghi
    private fun isWindNrPanelIntent(targetIntent: Intent?): Boolean =
        targetIntent?.getBooleanExtra(EXTRA_WIND_NR_PANEL_OPEN, false) == true

    companion object {
        private const val TAG = "SoundSettingsFragment"
        private const val EXTRA_WIND_NR_PANEL_OPEN =
            "com.sonyericsson.soundenhancement.extra.WIND_NR_PANEL_OPEN"
    }
}
