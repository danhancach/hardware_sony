package com.sonyericsson.soundenhancement.ui

import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.ChipGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.sonyericsson.soundenhancement.R
import com.sonyericsson.soundenhancement.backend.AudioConstants
import com.sonyericsson.soundenhancement.backend.AudioModeManager
import com.sonyericsson.soundenhancement.backend.DolbyController

// Ap dung mau dong Material 3, edge-to-edge va chieu cao expanded cho BottomSheetDialog khi dung host SettingsLib
internal fun configureSoundBottomSheetDialog(
    resources: android.content.res.Resources,
    dialog: BottomSheetDialog,
    fillMaxHeight: Boolean = false,
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dialog.context.theme.applyStyle(
            com.google.android.material.R.style.ThemeOverlay_Material3_DynamicColors_DayNight,
            true,
        )
    }
    dialog.window?.let { window ->
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val isDarkTheme = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isDarkTheme
            isAppearanceLightNavigationBars = !isDarkTheme
        }
        window.navigationBarColor = Color.TRANSPARENT
        window.statusBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
    }
    dialog.setOnShowListener {
        val bottomSheet = dialog.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet)
            ?: return@setOnShowListener
        applySheetBackground(bottomSheet)
        applyNavigationBarInset(bottomSheet)

        val behavior = BottomSheetBehavior.from(bottomSheet)
        behavior.isFitToContents = true
        behavior.isShouldRemoveExpandedCorners = false
        behavior.skipCollapsed = true

        val windowHeight = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            dialog.window?.windowManager?.currentWindowMetrics?.bounds?.height()
                ?: resources.displayMetrics.heightPixels
        } else {
            resources.displayMetrics.heightPixels
        }

        val statusBarHeight = run {
            val insetsTop = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                dialog.window?.decorView?.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.statusBars())?.top ?: 0
            } else 0
            if (insetsTop > 0) {
                insetsTop
            } else {
                val resourceId = resources.getIdentifier("status_bar_height", "dimen", "android")
                if (resourceId > 0) resources.getDimensionPixelSize(resourceId) else (28 * resources.displayMetrics.density).toInt()
            }
        }

        val targetHeight = windowHeight - statusBarHeight
        behavior.maxHeight = targetHeight
        if (fillMaxHeight) {
            bottomSheet.layoutParams.height = targetHeight
            bottomSheet.requestLayout()
        }
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
    }
}

// Gan nen sheet theo dung theme cua view noi dung. Neu dung setBackgroundResource thi mau
// duoc resolve theo theme dialog nen vung padding nav bar phia duoi sheet bi toi hon than sheet.
private fun applySheetBackground(bottomSheet: FrameLayout) {
    val contentBackground = bottomSheet.getChildAt(0)?.background
    val cloned = contentBackground?.constantState?.newDrawable()
    if (cloned == null) {
        bottomSheet.setBackgroundResource(R.drawable.sound_dialog_bg)
        return
    }
    // Bo tint cua style (backgroundTint) de mau clone khong bi phu them
    ViewCompat.setBackgroundTintList(bottomSheet, null)
    bottomSheet.background = cloned
}

// Day inset nav bar xuong view noi dung thay vi de BottomSheetBehavior cat bot day sheet.
// Nho vay nen sheet phu kin toi day man hinh, khong con dai scrim toi o thanh gesture.
private fun applyNavigationBarInset(bottomSheet: FrameLayout) {
    val content = bottomSheet.getChildAt(0) ?: return
    val baseBottom = content.paddingBottom
    fun applyInset(navBottom: Int) {
        content.setPadding(content.paddingLeft, content.paddingTop, content.paddingRight, baseBottom + navBottom)
    }
    val initialBottom = bottomSheet.rootWindowInsets
        ?.getInsets(android.view.WindowInsets.Type.navigationBars())?.bottom
        ?: 0
    bottomSheet.setPadding(0, 0, 0, 0)
    applyInset(initialBottom)
    ViewCompat.setOnApplyWindowInsetsListener(bottomSheet) { view, insets ->
        view.setPadding(0, 0, 0, 0)
        applyInset(insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom)
        insets
    }
}

// Dialog tuy chinh Dolby Sound dung chung control per-profile theo stack 1VII
class DolbyDetailBottomSheet : BottomSheetDialogFragment() {

    companion object {
        const val RESULT_KEY = "dolby_detail_changed"
        private const val GEQ_THROTTLE_MS = 50L
    }

    private lateinit var modeManager: AudioModeManager
    private lateinit var dolbyController: DolbyController
    private lateinit var radioGroup: RadioGroup
    private lateinit var rowIeq: LinearLayout
    private lateinit var chipGroupIeq: ChipGroup
    private lateinit var rowDe: LinearLayout
    private lateinit var rowGeq: LinearLayout
    private lateinit var tvDeValue: TextView
    private lateinit var sliderDe: Slider
    private lateinit var rowVl: LinearLayout
    private lateinit var switchVl: MaterialSwitch
    private lateinit var rowGame: LinearLayout
    private lateinit var switchGame: MaterialSwitch
    private lateinit var btnResetProfile: MaterialButton
    private lateinit var btnResetGeq: MaterialButton
    private lateinit var dolbyGeqView: DolbyGeqView

    private var isSyncingUi = false
    private val geqHandler = Handler(Looper.getMainLooper())
    private var pendingGeqGains: FloatArray? = null
    private val applyGeqRunnable = Runnable {
        val gains = pendingGeqGains ?: return@Runnable
        pendingGeqGains = null
        if (::dolbyController.isInitialized) {
            dolbyController.setGeqBandGains(gains)
        }
    }

    override fun getTheme(): Int = R.style.ThemeOverlay_SoundEnhancement_BottomSheetDialog

    override fun onCreateDialog(savedInstanceState: Bundle?): android.app.Dialog {
        val dialog = super.onCreateDialog(savedInstanceState) as BottomSheetDialog
        configureSoundBottomSheetDialog(resources, dialog, fillMaxHeight = true)
        return dialog
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View? {
        return inflater.inflate(R.layout.bottom_sheet_dolby_detail, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        modeManager = AudioModeManager(ctx)
        dolbyController = DolbyController.getInstance(ctx)

        radioGroup = view.findViewById(R.id.rg_dolby_profile)
        rowIeq = view.findViewById(R.id.row_dolby_ieq)
        chipGroupIeq = view.findViewById(R.id.cg_dolby_ieq)
        rowDe = view.findViewById(R.id.row_dolby_de)
        rowGeq = view.findViewById(R.id.row_dolby_geq)
        tvDeValue = view.findViewById(R.id.tv_de_value)
        sliderDe = view.findViewById(R.id.slider_de)
        rowVl = view.findViewById(R.id.row_dolby_vl)
        switchVl = view.findViewById(R.id.switch_volume_leveler)
        rowGame = view.findViewById(R.id.row_dolby_game)
        switchGame = view.findViewById(R.id.switch_dolby_game)
        btnResetProfile = view.findViewById(R.id.btn_reset_profile)
        btnResetGeq = view.findViewById(R.id.btn_reset_geq)
        dolbyGeqView = view.findViewById(R.id.dolby_geq_view)

        reloadFromProfile()
        setupListeners()

        // Day lai trang thai cong tac game cho PAL sau khi HAL/audio server khoi dong lai
        dolbyController.syncGameEnhancerParam()
    }

    private fun setupListeners() {
        radioGroup.setOnCheckedChangeListener { _, checkedId ->
            if (isSyncingUi) return@setOnCheckedChangeListener
            val profile = when (checkedId) {
                R.id.rb_dolby_movie -> DolbyController.PROFILE_MOVIE
                R.id.rb_dolby_music -> DolbyController.PROFILE_MUSIC
                R.id.rb_dolby_voice -> DolbyController.PROFILE_VOICE
                else -> DolbyController.PROFILE_DYNAMIC
            }
            if (dolbyController.getProfile() == profile) {
                return@setOnCheckedChangeListener
            }
            geqHandler.removeCallbacks(applyGeqRunnable)
            pendingGeqGains = null

            dolbyController.setProfile(profile)
            modeManager.setCustomProfile(AudioConstants.KEY_DB_AUDIOEFFECT_CUSTOM_DOLBY_PROFILE, profile.toString())
            reloadFromProfile()
            parentFragmentManager.setFragmentResult(RESULT_KEY, Bundle.EMPTY)
        }

        chipGroupIeq.setOnCheckedStateChangeListener { group, checkedIds ->
            if (isSyncingUi) return@setOnCheckedStateChangeListener
            if (checkedIds.isEmpty()) {
                group.check(R.id.chip_ieq_off)
                return@setOnCheckedStateChangeListener
            }
            val preset = when (checkedIds.first()) {
                R.id.chip_ieq_bright -> DolbyController.IEQ_BRIGHT
                R.id.chip_ieq_balanced -> DolbyController.IEQ_BALANCED
                R.id.chip_ieq_warm -> DolbyController.IEQ_WARM
                else -> DolbyController.IEQ_OFF
            }
            if (dolbyController.getIeqPreset() != preset) {
                dolbyController.setIeqPreset(preset)
            }
        }

        sliderDe.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || isSyncingUi) return@addOnChangeListener
            val level = value.toInt()
            updateDeText(level)
            dolbyController.setDialogueEnhancerLevel(level)
        }

        rowVl.setOnClickListener {
            if (isSyncingUi) return@setOnClickListener
            val next = !switchVl.isChecked
            switchVl.isChecked = next
            dolbyController.setVolumeLevelerEnabled(next)
        }

        // Cong tac Dolby cho game: doc lap voi profile, chi gui param game_enhancer_active
        rowGame.setOnClickListener {
            if (isSyncingUi) return@setOnClickListener
            val next = !switchGame.isChecked
            switchGame.isChecked = next
            dolbyController.setGameEnhancerActive(next)
        }

        btnResetProfile.setOnClickListener {
            geqHandler.removeCallbacks(applyGeqRunnable)
            pendingGeqGains = null
            dolbyController.resetProfileSettings()
            reloadFromProfile()
            parentFragmentManager.setFragmentResult(RESULT_KEY, Bundle.EMPTY)
        }

        dolbyGeqView.onGainsChangedListener = { newGains ->
            if (!isSyncingUi) {
                val wasPending = pendingGeqGains != null
                pendingGeqGains = newGains
                if (!wasPending) {
                    geqHandler.postDelayed(applyGeqRunnable, GEQ_THROTTLE_MS)
                }
            }
        }

        dolbyGeqView.onGainsCommittedListener = { finalGains ->
            if (!isSyncingUi) {
                geqHandler.removeCallbacks(applyGeqRunnable)
                pendingGeqGains = null
                dolbyController.setGeqBandGains(finalGains)
            }
        }

        btnResetGeq.setOnClickListener {
            geqHandler.removeCallbacks(applyGeqRunnable)
            pendingGeqGains = null
            dolbyGeqView.resetGains()
        }
    }

    // Doc trang thai tu DSP cua profile dang chon va dong bo toan bo control
    private fun reloadFromProfile() {
        isSyncingUi = true
        try {
            val profile = readCurrentProfile()
            when (profile) {
                DolbyController.PROFILE_MOVIE -> radioGroup.check(R.id.rb_dolby_movie)
                DolbyController.PROFILE_MUSIC -> radioGroup.check(R.id.rb_dolby_music)
                DolbyController.PROFILE_VOICE -> radioGroup.check(R.id.rb_dolby_voice)
                else -> radioGroup.check(R.id.rb_dolby_dynamic)
            }

            applyProfileCapabilities(profile)

            // Profile khong ho tro GEQ thi tat han bo can bang do hoa tren DSP
            if (!DolbyController.supportsGeq(profile)) {
                dolbyController.setGeqEnabled(false, profile)
            }

            when (dolbyController.getIeqPreset()) {
                DolbyController.IEQ_BRIGHT -> chipGroupIeq.check(R.id.chip_ieq_bright)
                DolbyController.IEQ_BALANCED -> chipGroupIeq.check(R.id.chip_ieq_balanced)
                DolbyController.IEQ_WARM -> chipGroupIeq.check(R.id.chip_ieq_warm)
                else -> chipGroupIeq.check(R.id.chip_ieq_off)
            }

            val deLevel = dolbyController.getDialogueEnhancerLevel().toFloat()
            sliderDe.value = deLevel.coerceIn(sliderDe.valueFrom, sliderDe.valueTo)
            updateDeText(deLevel.toInt())

            switchVl.isChecked = dolbyController.isVolumeLevelerEnabled()
            switchGame.isChecked = dolbyController.isGameEnhancerActive()
            dolbyGeqView.setBandGains(dolbyController.getGeqBandGains())
        } finally {
            isSyncingUi = false
        }
    }

    // Bat/xam control theo nang luc cua profile (Dynamic/Voice xam GEQ; Dynamic/Music xam DE)
    private fun applyProfileCapabilities(profile: Int) {
        val ieqSupported = DolbyController.supportsIeq(profile)
        setSectionEnabled(rowIeq, ieqSupported, chipGroupIeq)
        for (i in 0 until chipGroupIeq.childCount) {
            chipGroupIeq.getChildAt(i).isEnabled = ieqSupported
        }

        val deSupported = DolbyController.supportsDialogueEnhancer(profile)
        setSectionEnabled(rowDe, deSupported, sliderDe)

        val geqSupported = DolbyController.supportsGeq(profile)
        setSectionEnabled(rowGeq, geqSupported, dolbyGeqView, btnResetGeq)
    }

    private fun setSectionEnabled(container: View, enabled: Boolean, vararg interactiveViews: View) {
        container.isEnabled = enabled
        container.alpha = if (enabled) 1.0f else 0.38f
        for (child in interactiveViews) {
            child.isEnabled = enabled
        }
    }

    private fun updateDeText(level: Int) {
        if (level <= 0) {
            tvDeValue.setText(R.string.sound_enhance_dolby_de_off)
        } else {
            tvDeValue.text = getString(R.string.sound_enhance_dolby_de_level, level)
        }
    }

    private fun readCurrentProfile(): Int {
        val current = dolbyController.getProfile()
        if (current in 0 until DolbyController.PROFILE_COUNT) return current

        var profile = DolbyController.PROFILE_DYNAMIC
        try {
            val uri = android.net.Uri.parse(AudioConstants.URI_EXTAUDIO_INFO)
            requireContext().contentResolver.query(
                uri, null, "feature='${AudioConstants.SELECTION_CUSTOM_PROFILE}'", null, null,
            )?.use { cursor ->
                val nameIndex = cursor.getColumnIndex("key_name")
                val valueIndex = cursor.getColumnIndex("key_value")
                if (nameIndex >= 0 && valueIndex >= 0) {
                    while (cursor.moveToNext()) {
                        val key = cursor.getString(nameIndex)
                        if (AudioConstants.KEY_DB_AUDIOEFFECT_CUSTOM_DOLBY_PROFILE == key) {
                            profile = cursor.getString(valueIndex)?.toIntOrNull() ?: DolbyController.PROFILE_DYNAMIC
                            break
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return profile
    }

    override fun onDestroyView() {
        geqHandler.removeCallbacksAndMessages(null)
        pendingGeqGains = null
        super.onDestroyView()
    }
}
