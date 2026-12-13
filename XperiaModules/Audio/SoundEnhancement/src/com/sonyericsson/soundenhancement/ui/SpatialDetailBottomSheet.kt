package com.sonyericsson.soundenhancement.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.radiobutton.MaterialRadioButton
import com.sonyericsson.soundenhancement.R
import com.sonyericsson.soundenhancement.backend.AudioConstants
import com.sonyericsson.soundenhancement.backend.AudioModeManager
import com.sonyericsson.soundenhancement.backend.AudioModeTransition
import com.sonyericsson.soundenhancement.backend.DseeController
import com.sonyericsson.soundenhancement.backend.SpatialAudioController

// Dialog tuy chinh chi tiet 360 Upmix theo phong cach M3 Expressive
class SpatialDetailBottomSheet : BottomSheetDialogFragment() {

    companion object {
        const val RESULT_KEY = "spatial_detail_changed"
    }

    private lateinit var modeManager: AudioModeManager
    private lateinit var spatialController: SpatialAudioController
    private lateinit var dseeController: DseeController
    private val modeTransition = AudioModeTransition()

    override fun getTheme(): Int = R.style.ThemeOverlay_SoundEnhancement_BottomSheetDialog

    override fun onCreateDialog(savedInstanceState: Bundle?): android.app.Dialog {
        val dialog = super.onCreateDialog(savedInstanceState) as BottomSheetDialog
        configureSoundBottomSheetDialog(resources, dialog, fillMaxHeight = false)
        return dialog
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.bottom_sheet_spatial_detail, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        modeManager = AudioModeManager(ctx)
        spatialController = SpatialAudioController(ctx)
        dseeController = DseeController(ctx)

        val upmixRows = listOf(
            Triple(view.findViewById<View>(R.id.row_upmix_auto), view.findViewById<MaterialRadioButton>(R.id.rb_upmix_auto), SpatialAudioController.UPMIX_PROFILE_AUTO),
            Triple(view.findViewById<View>(R.id.row_upmix_cinema), view.findViewById<MaterialRadioButton>(R.id.rb_upmix_cinema), SpatialAudioController.UPMIX_PROFILE_CINEMA),
            Triple(view.findViewById<View>(R.id.row_upmix_music), view.findViewById<MaterialRadioButton>(R.id.rb_upmix_music), SpatialAudioController.UPMIX_PROFILE_MUSIC),
        )
        fun updateChecks(selectedProfile: Int) {
            for ((_, radio, p) in upmixRows) {
                radio.isChecked = (p == selectedProfile)
            }
        }

        // Doc profile hien tai tu SpatialAudioController
        val currentProfile = spatialController.getProfile()
        val initialProfile = when (currentProfile) {
            SpatialAudioController.UPMIX_PROFILE_CINEMA -> SpatialAudioController.UPMIX_PROFILE_CINEMA
            SpatialAudioController.UPMIX_PROFILE_MUSIC -> SpatialAudioController.UPMIX_PROFILE_MUSIC
            else -> SpatialAudioController.UPMIX_PROFILE_AUTO
        }
        updateChecks(initialProfile)

        for ((row, _, profile) in upmixRows) {
            row.setOnClickListener {
                updateChecks(profile)

                // Neu da bat va cung profile thi bo qua de tranh tieng pop
                if (spatialController.isEnabled() && spatialController.getProfile() == profile) {
                    return@setOnClickListener
                }

                // Chuyen doi tuan tu em ai: Tat DSEE truoc de AudioFlinger dong DIRECT stream
                if (dseeController.isEnabled()) {
                    dseeController.setEnabled(false)
                }

                // Kich hoat 360 Upmix voi profile da chon sau khi DSEE da ngat
                modeTransition.schedule {
                    if (!isAdded) return@schedule
                    spatialController.setEnabled(true, profile)
                    modeManager.setCustomProfile(AudioConstants.KEY_DB_AUDIOEFFECT_CUSTOM_UPMIX_PROFILE, profile.toString())
                    modeManager.setCustomEffect(
                        dolby = modeManager.getCustomProfile(AudioConstants.KEY_DB_AUDIOEFFECT_CUSTOM_EFFECT, "").contains("dolby"),
                        upmix = true,
                        dsee = false
                    )
                    parentFragmentManager.setFragmentResult(RESULT_KEY, Bundle.EMPTY)
                }
            }
        }
    }

    override fun onDestroyView() {
        modeTransition.cancel()
        super.onDestroyView()
    }

    override fun onDestroy() {
        modeTransition.cancel()
        super.onDestroy()
    }
}
