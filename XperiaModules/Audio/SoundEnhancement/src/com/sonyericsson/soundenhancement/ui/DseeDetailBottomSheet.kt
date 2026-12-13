package com.sonyericsson.soundenhancement.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.RadioGroup
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.sonyericsson.soundenhancement.R
import com.sonyericsson.soundenhancement.backend.AudioConstants
import com.sonyericsson.soundenhancement.backend.AudioModeTransition
import com.sonyericsson.soundenhancement.backend.DseeController

// Dialog tuy chinh sample rate upscale cua DSEE Ultimate theo phong cach M3 Expressive
class DseeDetailBottomSheet : BottomSheetDialogFragment() {

    companion object {
        const val RESULT_KEY = "dsee_detail_changed"
    }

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
        return inflater.inflate(R.layout.bottom_sheet_dsee_detail, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        dseeController = DseeController(requireContext())

        val radioGroup = view.findViewById<RadioGroup>(R.id.rg_dsee_rate)
        when (dseeController.getUpscaleRate()) {
            DseeController.RATE_96000 -> radioGroup.check(R.id.rb_dsee_rate_96)
            else -> radioGroup.check(R.id.rb_dsee_rate_192)
        }

        radioGroup.setOnCheckedChangeListener { _, checkedId ->
            val rate = if (checkedId == R.id.rb_dsee_rate_96) {
                DseeController.RATE_96000
            } else {
                DseeController.RATE_192000
            }
            if (rate == dseeController.getUpscaleRate()) {
                return@setOnCheckedChangeListener
            }

            if (dseeController.isEnabled()) {
                // Fade out that trong AudioFlinger -> doi rate -> AudioFlinger tao lai bo lay mau -> fade in
                dseeController.fadeOut(AudioConstants.DSEE_FADE_OUT_MS)
                modeTransition.scheduleSequence(
                    first = {
                        if (!isAdded) return@scheduleSequence
                        dseeController.setUpscaleRate(rate)
                        // Day lai trang thai de AudioFlinger invalidate track, mo lai output voi rate moi
                        dseeController.refreshRateChange()
                    },
                    second = {
                        if (!isAdded) return@scheduleSequence
                        dseeController.fadeIn(AudioConstants.DSEE_FADE_IN_MS)
                        parentFragmentManager.setFragmentResult(RESULT_KEY, Bundle.EMPTY)
                    },
                    gapMs = 300L
                )
            } else {
                dseeController.setUpscaleRate(rate)
                parentFragmentManager.setFragmentResult(RESULT_KEY, Bundle.EMPTY)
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
