package com.sonyericsson.soundenhancement.ui

import android.app.Dialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.sonyericsson.soundenhancement.R
import com.sonyericsson.soundenhancement.backend.GameEqController
import kotlin.math.roundToInt

// Bottom sheet rieng cho Game EQ (Dolby for games), tach khoi DolbyDetailBottomSheet.
// Dieu khien truc tiep giao thuc somc_eq_* qua GameEqController.
class GameEqDetailBottomSheet : BottomSheetDialogFragment() {

    companion object {
        const val RESULT_KEY = "game_eq_detail_changed"
        private const val COMMIT_THROTTLE_MS = 60L
        // Bien do Game EQ theo dung app stock: -10..+10 dB
        private const val GAIN_MIN_DB = -10.0f
        private const val GAIN_MAX_DB = 10.0f
    }

    private lateinit var gameEqController: GameEqController
    private lateinit var rowEnable: LinearLayout
    private lateinit var switchEnabled: MaterialSwitch
    private lateinit var tvStatus: TextView
    private lateinit var rowGeq: LinearLayout
    private lateinit var btnReset: MaterialButton
    private lateinit var geqView: DolbyGeqView

    private var isSyncingUi = false
    private val handler = Handler(Looper.getMainLooper())
    private var pendingGains: FloatArray? = null
    private val commitRunnable = Runnable {
        val gains = pendingGains ?: return@Runnable
        pendingGains = null
        if (::gameEqController.isInitialized) {
            pushGains(gains)
        }
    }

    override fun getTheme(): Int = R.style.ThemeOverlay_SoundEnhancement_BottomSheetDialog

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState) as BottomSheetDialog
        configureSoundBottomSheetDialog(resources, dialog, fillMaxHeight = false)
        return dialog
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View? {
        return inflater.inflate(R.layout.bottom_sheet_game_eq_detail, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        gameEqController = GameEqController.getInstance(requireContext())

        rowEnable = view.findViewById(R.id.row_game_eq_enable)
        switchEnabled = view.findViewById(R.id.switch_game_eq)
        tvStatus = view.findViewById(R.id.tv_game_eq_status)
        rowGeq = view.findViewById(R.id.row_game_eq_geq)
        btnReset = view.findViewById(R.id.btn_reset_game_eq)
        geqView = view.findViewById(R.id.game_eq_view)

        gameEqController.syncState()
        setupBands()
        setupListeners()
        reloadState()
    }

    // Cau hinh so dai tan va bien do theo DSP bao ve
    private fun setupBands() {
        val freqs = gameEqController.getCenterFreqs()
        geqView.configureBands(
            freqs,
            GAIN_MIN_DB,
            GAIN_MAX_DB,
            stepGainDb = 1.0f,
            useIntegerBadge = true,
        )
        val levels = gameEqController.getBandLevels()
        geqView.setBandGains(FloatArray(levels.size) { levels[it].toFloat() })
    }

    private fun setupListeners() {
        rowEnable.setOnClickListener {
            if (isSyncingUi) return@setOnClickListener
            val next = !switchEnabled.isChecked
            switchEnabled.isChecked = next
            gameEqController.setEnabled(next)
            applyEnabledState(next)
            parentFragmentManager.setFragmentResult(RESULT_KEY, Bundle.EMPTY)
        }

        geqView.onGainsChangedListener = { gains ->
            if (!isSyncingUi) {
                val wasPending = pendingGains != null
                pendingGains = gains
                if (!wasPending) {
                    handler.postDelayed(commitRunnable, COMMIT_THROTTLE_MS)
                }
            }
        }

        geqView.onGainsCommittedListener = { gains ->
            if (!isSyncingUi) {
                handler.removeCallbacks(commitRunnable)
                pendingGains = null
                pushGains(gains)
                parentFragmentManager.setFragmentResult(RESULT_KEY, Bundle.EMPTY)
            }
        }

        btnReset.setOnClickListener {
            handler.removeCallbacks(commitRunnable)
            pendingGains = null
            geqView.resetGains()
        }
    }

    private fun pushGains(gains: FloatArray) {
        gameEqController.setBandLevels(IntArray(gains.size) { gains[it].roundToInt() })
    }

    private fun reloadState() {
        isSyncingUi = true
        try {
            val supported = gameEqController.isSupported()
            val enabled = gameEqController.isEnabled()
            switchEnabled.isChecked = enabled
            switchEnabled.isEnabled = supported
            rowEnable.isEnabled = supported
            tvStatus.visibility = if (supported) View.GONE else View.VISIBLE
            tvStatus.setText(R.string.sound_enhance_game_eq_unavailable)
            applyEnabledState(enabled)
        } finally {
            isSyncingUi = false
        }
    }

    // Bo can bang chi cho keo khi Game EQ dang bat
    private fun applyEnabledState(enabled: Boolean) {
        val alpha = if (enabled) 1.0f else 0.38f
        // Chi giam alpha tren container cha de tranh nhan doi do mo cho geqView ben trong
        rowGeq.alpha = alpha
        geqView.isEnabled = enabled
        btnReset.isEnabled = enabled
        applyResetButtonEnabledTint(btnReset, enabled)
    }

    override fun onDestroyView() {
        handler.removeCallbacksAndMessages(null)
        pendingGains = null
        super.onDestroyView()
    }
}
