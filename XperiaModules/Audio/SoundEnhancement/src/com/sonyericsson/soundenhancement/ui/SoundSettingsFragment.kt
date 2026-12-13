package com.sonyericsson.soundenhancement.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.android.settingslib.widget.SettingsBasePreferenceFragment
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.sonyericsson.soundenhancement.R
import com.sonyericsson.soundenhancement.backend.AudioConstants
import com.sonyericsson.soundenhancement.backend.AudioModeManager
import com.sonyericsson.soundenhancement.backend.AudioModeTransition
import com.sonyericsson.soundenhancement.backend.DolbyController
import com.sonyericsson.soundenhancement.backend.DseeController
import com.sonyericsson.soundenhancement.backend.EffectPriorityManager
import com.sonyericsson.soundenhancement.backend.GameEqController
import com.sonyericsson.soundenhancement.backend.SpatialAudioController
import com.sonyericsson.soundenhancement.backend.SpeakerPortraitMonoStore
import com.sonyericsson.soundenhancement.backend.WindNoiseController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Fragment chinh dung PreferenceScreen/RecyclerView chung duong cuon voi toan bo menu Xperia Settings
class SoundSettingsFragment : SettingsBasePreferenceFragment() {

    // Card tu quan ly khoang cach doc trong XML, tat item decoration mac dinh de tranh doi le
    override val isPreferenceSpacingEnabled: Boolean = false

    private lateinit var modeManager: AudioModeManager
    private lateinit var dolbyController: DolbyController
    private lateinit var dseeController: DseeController
    private lateinit var spatialController: SpatialAudioController
    private lateinit var windController: WindNoiseController
    private lateinit var priorityManager: EffectPriorityManager
    private lateinit var speakerPortraitStore: SpeakerPortraitMonoStore
    private val modeTransition = AudioModeTransition()

    // Views Hero Card
    private lateinit var imgIllustration: ImageView
    private lateinit var tvModeTitle: TextView
    private lateinit var tvModeSummary: TextView
    private lateinit var badgeModeStatus: TextView
    private lateinit var chipGroupModes: ChipGroup
    private lateinit var chipRecommended: Chip
    private lateinit var chipCustom: Chip

    // Views Feature Cards
    private lateinit var rowSpeakerPortrait: View
    private lateinit var switchSpeakerPortrait: MaterialSwitch

    private lateinit var btnDolbyDetail: View
    private lateinit var btnDolbyToggleArea: View
    private lateinit var switchDolby: MaterialSwitch
    private lateinit var tvDolbySummary: TextView

    private lateinit var gameEqController: GameEqController
    private lateinit var btnDolbyGameDetail: View
    private lateinit var btnDolbyGameToggleArea: View
    private lateinit var switchDolbyGame: MaterialSwitch
    private lateinit var tvDolbyGameSummary: TextView
    private var dolbyGamePreference: SoundLayoutPreference? = null

    private lateinit var btnDseeDetail: View
    private lateinit var btnDseeToggleArea: View
    private lateinit var switchDsee: MaterialSwitch
    private lateinit var tvDseeSummary: TextView

    private lateinit var btnThreesixtyDetail: View
    private lateinit var btnThreesixtyToggleArea: View
    private lateinit var switchThreesixty: MaterialSwitch
    private lateinit var tvThreesixtySummary: TextView

    private lateinit var rowEffectPriority: View
    private lateinit var tvPriorityCount: TextView

    // Recording Preference & Views
    private var recordingPreference: SoundLayoutPreference? = null
    private lateinit var rowWindNr: View
    private lateinit var switchWindNr: MaterialSwitch

    private var isUpdatingUi = false
    private var observersRegistered = false
    private var pendingScrollToSpeakerMono = false
    private var pendingScrollToRecording = false
    private var cachedPriorityCount = -1
    private var priorityCountJob: Job? = null
    private val uiHandler = Handler(Looper.getMainLooper())
    private val uiRefreshRunnable = Runnable {
        if (isAdded && view != null && !isUpdatingUi) {
            updateUiState()
        }
    }

    private fun scheduleUiRefresh() {
        uiHandler.removeCallbacks(uiRefreshRunnable)
        uiHandler.post(uiRefreshRunnable)
    }

    // Chi dem app uu tien khi onResume de tranh goi PackageManager IPC moi lan dong bo UI
    private fun refreshPriorityAppCount() {
        if (cachedPriorityCount >= 0) {
            tvPriorityCount.text = getString(R.string.sound_enhance_priority_apps_count, cachedPriorityCount)
        }
        priorityCountJob?.cancel()
        priorityCountJob = viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            val count = priorityManager.getActivePriorityAppCount()
            withContext(Dispatchers.Main) {
                if (isAdded && view != null) {
                    cachedPriorityCount = count
                    tvPriorityCount.text = getString(R.string.sound_enhance_priority_apps_count, count)
                }
            }
        }
    }

    // Observer theo doi thay doi trang thai Dolby tu DaxService / DaxUI
    private val dolbySettingsObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            super.onChange(selfChange, uri)
            if (isAdded && !isUpdatingUi) {
                scheduleUiRefresh()
            }
        }
    }

    private val speakerPortraitObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            super.onChange(selfChange, uri)
            if (isAdded && view != null && !isUpdatingUi) {
                switchSpeakerPortrait.isChecked = speakerPortraitStore.isEnabled()
            }
        }
    }

    private val dolbyIntentReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (isAdded && !isUpdatingUi) {
                scheduleUiRefresh()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            pendingScrollToSpeakerMono =
                arguments?.getBoolean(ARG_SCROLL_TO_SPEAKER_MONO, false) == true
            pendingScrollToRecording =
                arguments?.getBoolean(ARG_SCROLL_TO_RECORDING, false) == true
        }
        parentFragmentManager.setFragmentResultListener(DolbyDetailBottomSheet.RESULT_KEY, this) { _, _ ->
            if (!isAdded || view == null) return@setFragmentResultListener
            // Dong bo UI tu HAL/controller truoc khi luu custom state de tranh ghi de switch cu
            updateUiState()
            saveCurrentAsCustomSettings()
        }
        parentFragmentManager.setFragmentResultListener(SpatialDetailBottomSheet.RESULT_KEY, this) { _, _ ->
            if (!isAdded || view == null) return@setFragmentResultListener
            updateUiState()
            saveCurrentAsCustomSettings()
        }
        parentFragmentManager.setFragmentResultListener(DseeDetailBottomSheet.RESULT_KEY, this) { _, _ ->
            if (!isAdded || view == null) return@setFragmentResultListener
            updateUiState()
            saveCurrentAsCustomSettings()
        }
        parentFragmentManager.setFragmentResultListener(GameEqDetailBottomSheet.RESULT_KEY, this) { _, _ ->
            if (!isAdded || view == null) return@setFragmentResultListener
            updateUiState()
            saveCurrentAsCustomSettings()
        }
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.sound_settings, rootKey)

        val ctx = requireContext()
        modeManager = AudioModeManager(ctx)
        dolbyController = DolbyController.getInstance(ctx)
        gameEqController = GameEqController.getInstance(ctx)
        dseeController = DseeController(ctx)
        dseeController.restoreEffect()
        spatialController = SpatialAudioController(ctx)
        windController = WindNoiseController(ctx)
        priorityManager = EffectPriorityManager(ctx)
        speakerPortraitStore = SpeakerPortraitMonoStore(ctx)

        initPreferenceViews()
        initCustomSettingsIfFirstTime()
        setupListeners()
        registerDolbyObserversIfNeeded()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        listView?.let { recycler ->
            recycler.clipToPadding = false
            val extraBottomPx = (40 * resources.displayMetrics.density).toInt()
            recycler.setPadding(
                recycler.paddingLeft,
                recycler.paddingTop,
                recycler.paddingRight,
                extraBottomPx,
            )
        }
        if (pendingScrollToSpeakerMono) {
            pendingScrollToSpeakerMono = false
            scrollToSpeakerPortraitMono()
        }
        if (pendingScrollToRecording) {
            pendingScrollToRecording = false
            scrollToRecording()
        }
    }

    // Cuon toi the chat luong ban ghi (extra WIND_NR_PANEL_OPEN tu camera)
    fun scrollToRecording() {
        if (!scrollToPreferenceWhenReady(KEY_RECORDING)) {
            pendingScrollToRecording = true
        }
    }

    override fun onResume() {
        super.onResume()
        activity?.title = getString(R.string.sound_enhance_audio_settings_title)
        // Day lai trang thai Game EQ sau khi HAL/audio server khoi dong lai
        gameEqController.syncState()
        if (!isCurrentModeCustom()) {
            ensureRecommendedEffectsActive()
        }
        updateUiState()
        refreshPriorityAppCount()
    }

    fun scrollToSpeakerPortraitMono() {
        if (!scrollToPreferenceWhenReady(KEY_SPEAKER_PORTRAIT_MONO)) {
            pendingScrollToSpeakerMono = true
        }
    }

    // Tra ve false khi list chua san sang de caller dat co pending tuong ung
    private fun scrollToPreferenceWhenReady(key: String): Boolean {
        val recycler = listView ?: return false
        recycler.post {
            if (isAdded) {
                scrollToPreference(key)
            }
        }
        return true
    }

    private fun registerDolbyObserversIfNeeded() {
        if (observersRegistered) return
        val ctx = requireContext()
        val resolver = ctx.contentResolver
        try {
            resolver.registerContentObserver(
                Settings.Global.getUriFor(DolbyController.SETTING_DOLBY_STATE),
                false,
                dolbySettingsObserver,
            )
            resolver.registerContentObserver(
                Settings.Global.getUriFor(DolbyController.SETTING_DOLBY_PROFILE),
                false,
                dolbySettingsObserver,
            )
            val filter = IntentFilter(DolbyController.ACTION_DAP_PARAMS_UPDATE)
            ctx.registerReceiver(dolbyIntentReceiver, filter, Context.RECEIVER_EXPORTED)
        } catch (e: Exception) {
            android.util.Log.w(AudioConstants.TAG, "Khong the dang ky dolby observers: $e")
        }
        resolver.registerContentObserver(
            SpeakerPortraitMonoStore.settingsUri(),
            false,
            speakerPortraitObserver,
        )
        observersRegistered = true
    }

    private fun initPreferenceViews() {
        val heroPref = findPreference<SoundLayoutPreference>(KEY_HERO_MODE)!!
        imgIllustration = heroPref.findViewById(R.id.img_mode_illustration)
        tvModeTitle = heroPref.findViewById(R.id.tv_current_mode_title)
        tvModeSummary = heroPref.findViewById(R.id.tv_current_mode_summary)
        badgeModeStatus = heroPref.findViewById(R.id.badge_mode_status)
        chipGroupModes = heroPref.findViewById(R.id.chip_group_modes)
        chipRecommended = heroPref.findViewById(R.id.chip_mode_recommended)
        chipCustom = heroPref.findViewById(R.id.chip_mode_custom)

        val dolbyPref = findPreference<SoundLayoutPreference>(KEY_DOLBY)!!
        btnDolbyDetail = dolbyPref.findViewById(R.id.btn_dolby_detail)
        btnDolbyToggleArea = dolbyPref.findViewById(R.id.btn_dolby_toggle_area)
        switchDolby = dolbyPref.findViewById(R.id.switch_dolby)
        tvDolbySummary = dolbyPref.findViewById(R.id.tv_dolby_summary)

        val dolbyGamePref = findPreference<SoundLayoutPreference>(KEY_DOLBY_GAME)
        dolbyGamePreference = dolbyGamePref
        if (dolbyGamePref != null) {
            btnDolbyGameDetail = dolbyGamePref.findViewById(R.id.btn_dolby_game_detail)
            btnDolbyGameToggleArea = dolbyGamePref.findViewById(R.id.btn_dolby_game_toggle_area)
            switchDolbyGame = dolbyGamePref.findViewById(R.id.switch_dolby_game)
            tvDolbyGameSummary = dolbyGamePref.findViewById(R.id.tv_dolby_game_summary)
        }

        val dseePref = findPreference<SoundLayoutPreference>(KEY_DSEE)!!
        btnDseeDetail = dseePref.findViewById(R.id.btn_dsee_detail)
        btnDseeToggleArea = dseePref.findViewById(R.id.btn_dsee_toggle_area)
        switchDsee = dseePref.findViewById(R.id.switch_dsee)
        tvDseeSummary = dseePref.findViewById(R.id.tv_dsee_summary)

        val threesixtyPref = findPreference<SoundLayoutPreference>(KEY_THREESIXTY)!!
        btnThreesixtyDetail = threesixtyPref.findViewById(R.id.btn_threesixty_detail)
        btnThreesixtyToggleArea = threesixtyPref.findViewById(R.id.btn_threesixty_toggle_area)
        switchThreesixty = threesixtyPref.findViewById(R.id.switch_threesixty)
        tvThreesixtySummary = threesixtyPref.findViewById(R.id.tv_threesixty_summary)

        val speakerMonoPref = findPreference<SoundLayoutPreference>(KEY_SPEAKER_PORTRAIT_MONO)!!
        rowSpeakerPortrait = speakerMonoPref.findViewById(R.id.row_speaker_portrait_mono)
        switchSpeakerPortrait = speakerMonoPref.findViewById(R.id.switch_speaker_portrait_mono)

        val effectPriorityPref = findPreference<SoundLayoutPreference>(KEY_EFFECT_PRIORITY)!!
        rowEffectPriority = effectPriorityPref.findViewById(R.id.row_effect_priority)
        tvPriorityCount = effectPriorityPref.findViewById(R.id.tv_priority_count)

        recordingPreference = findPreference(KEY_RECORDING)
        rowWindNr = recordingPreference!!.findViewById(R.id.row_wind_nr)
        switchWindNr = recordingPreference!!.findViewById(R.id.switch_wind_nr)
    }

    private fun setupListeners() {
        // Rut gon con 2 che do: De xuat va Tuy chinh (single-select + selectionRequired)
        chipGroupModes.setOnCheckedStateChangeListener { _, checkedIds ->
            if (isUpdatingUi) return@setOnCheckedStateChangeListener
            when (checkedIds.firstOrNull()) {
                R.id.chip_mode_recommended -> applyMode(AudioConstants.MODE_RECOMMENDED)
                R.id.chip_mode_custom -> applyMode(AudioConstants.MODE_CUSTOM)
            }
        }

        rowSpeakerPortrait.setOnClickListener {
            if (isUpdatingUi) return@setOnClickListener
            val current = speakerPortraitStore.isEnabled()
            val target = !current
            if (!speakerPortraitStore.setEnabled(target)) {
                switchSpeakerPortrait.isChecked = speakerPortraitStore.isEnabled()
                return@setOnClickListener
            }
            switchSpeakerPortrait.isChecked = target
        }

        // Hang Dolby Sound: Vung chi tiet ben trai -> mo BottomSheet
        btnDolbyDetail.setOnClickListener {
            if (isCurrentModeCustom()) {
                showDolbyDetailBottomSheet()
            } else {
                showManagedByRecommendToast()
            }
        }

        // Hang Dolby Sound: Vung cong tac ben phai -> chi bat/tat
        btnDolbyToggleArea.setOnClickListener {
            if (isCurrentModeCustom()) {
                val newState = !switchDolby.isChecked
                switchDolby.isChecked = newState
                dolbyController.setEnabled(newState)
                saveCurrentAsCustomSettings()
                scheduleUiRefresh()
            } else {
                showManagedByRecommendToast()
            }
        }

        // Hang Dolby for games (Game EQ): the rieng ngay duoi the Dolby Sound, doc lap che do
        if (dolbyGamePreference != null) {
            btnDolbyGameDetail.setOnClickListener {
                showGameEqDetailBottomSheet()
            }

            btnDolbyGameToggleArea.setOnClickListener {
                val newState = !switchDolbyGame.isChecked
                switchDolbyGame.isChecked = newState
                gameEqController.setEnabled(newState)
                updateDolbyGameSummary(newState)
            }
        }

        // Hang DSEE Ultimate
        val dseeClickListener = View.OnClickListener {
            if (isCurrentModeCustom()) {
                val newState = !switchDsee.isChecked
                switchDsee.isChecked = newState
                if (newState) {
                    // Logic loai tru: bat DSEE thi phai tat 360 Upmix truoc
                    if (switchThreesixty.isChecked) {
                        switchThreesixty.isChecked = false
                        spatialController.setEnabled(false)
                    }
                    // Cho route cu xoa buffer truoc khi mo DIRECT DSEE
                    modeTransition.schedule {
                        if (!isAdded || view == null) return@schedule
                        dseeController.setEnabled(true)
                        saveCurrentAsCustomSettings()
                        updateUiState()
                    }
                } else {
                    modeTransition.cancel()
                    dseeController.setEnabled(false)
                    saveCurrentAsCustomSettings()
                    scheduleUiRefresh()
                }
            } else {
                showManagedByRecommendToast()
            }
        }
        btnDseeDetail.setOnClickListener {
            if (isCurrentModeCustom()) {
                showDseeDetailBottomSheet()
            } else {
                showManagedByRecommendToast()
            }
        }
        btnDseeToggleArea.setOnClickListener(dseeClickListener)

        // Hang 360 Upmix: Vung chi tiet ben trai -> mo BottomSheet
        btnThreesixtyDetail.setOnClickListener {
            if (isCurrentModeCustom()) {
                showSpatialDetailBottomSheet()
            } else {
                showManagedByRecommendToast()
            }
        }

        // Hang 360 Upmix: Vung cong tac ben phai -> chi bat/tat
        btnThreesixtyToggleArea.setOnClickListener {
            if (isCurrentModeCustom()) {
                val newState = !switchThreesixty.isChecked
                switchThreesixty.isChecked = newState
                if (newState) {
                    // Logic loai tru: bat 360 Upmix thi phai tat DSEE truoc de AudioFlinger dong DIRECT route
                    if (switchDsee.isChecked) {
                        switchDsee.isChecked = false
                        dseeController.setEnabled(false)
                    }
                    // Cho AudioFlinger dong DIRECT route roi moi bat 360
                    modeTransition.schedule {
                        if (!isAdded || view == null) return@schedule
                        spatialController.setEnabled(true)
                        saveCurrentAsCustomSettings()
                        updateUiState()
                    }
                } else {
                    modeTransition.cancel()
                    spatialController.setEnabled(false)
                    saveCurrentAsCustomSettings()
                    scheduleUiRefresh()
                }
            } else {
                showManagedByRecommendToast()
            }
        }

        // Hang Uu tien hieu ung (Effect Priority)
        rowEffectPriority.setOnClickListener {
            val ctx = requireContext()
            ctx.startActivity(Intent(ctx, EffectPriorityActivity::class.java))
        }

        // Hang Giam tieng on cua gio (Wind Noise Reduction)
        rowWindNr.setOnClickListener {
            val newState = !switchWindNr.isChecked
            switchWindNr.isChecked = newState
            windController.setEnabled(newState)
        }
    }

    private fun isCurrentModeCustom(): Boolean {
        return modeManager.getAudioEffectMode() == AudioConstants.MODE_CUSTOM
    }

    private fun showManagedByRecommendToast() {
        Toast.makeText(
            requireContext(),
            R.string.sound_enhance_managed_by_recommend,
            Toast.LENGTH_SHORT,
        ).show()
    }

    // Khoi tao gia tri tuy chinh ban dau neu chua tung luu
    private fun initCustomSettingsIfFirstTime() {
        val prefs = requireContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains("custom_settings_initialized")) {
            val isCustom = isCurrentModeCustom()
            prefs.edit()
                .putBoolean("custom_settings_initialized", true)
                .putBoolean("custom_saved_dolby", if (isCustom) dolbyController.isEnabled() else true)
                .putBoolean("custom_saved_dsee", if (isCustom) dseeController.isEnabled() else true)
                .putBoolean("custom_saved_spatial", if (isCustom) spatialController.isEnabled() else false)
                .putInt("custom_saved_spatial_profile", spatialController.getProfile())
                .putInt("custom_saved_dolby_profile", dolbyController.getProfile())
                .apply()
        }
    }

    // Luu lai toan bo cai dat tuy chinh hien tai vao SharedPreferences va database
    private fun saveCurrentAsCustomSettings() {
        if (!isCurrentModeCustom()) return
        val prefs = requireContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean("custom_saved_dolby", switchDolby.isChecked)
            .putBoolean("custom_saved_dsee", switchDsee.isChecked)
            .putBoolean("custom_saved_spatial", switchThreesixty.isChecked)
            .putInt("custom_saved_spatial_profile", spatialController.getProfile())
            .putInt("custom_saved_dolby_profile", dolbyController.getProfile())
            .apply()

        modeManager.setCustomEffect(
            dolby = switchDolby.isChecked,
            upmix = switchThreesixty.isChecked,
            dsee = switchDsee.isChecked,
        )
        updateHeroIllustration(
            mode = AudioConstants.MODE_CUSTOM,
            dolbyOn = switchDolby.isChecked,
            spatialOn = switchThreesixty.isChecked,
            dseeOn = switchDsee.isChecked,
        )
    }

    // Khoi phuc chinh xac cac cai dat tuy chinh ma nguoi dung da thiet lap truoc do voi trinh tu em ai
    private fun restoreCustomSettings() {
        val prefs = requireContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedDolby = prefs.getBoolean("custom_saved_dolby", true)
        val savedDolbyProfile = prefs.getInt(
            "custom_saved_dolby_profile",
            DolbyController.PROFILE_DYNAMIC,
        )
        val savedDsee = prefs.getBoolean("custom_saved_dsee", false)
        val savedSpatial = prefs.getBoolean("custom_saved_spatial", true)
        val savedSpatialProfile = prefs.getInt(
            "custom_saved_spatial_profile",
            SpatialAudioController.UPMIX_PROFILE_AUTO,
        )

        // 1. Khoi phuc Dolby neu co su thay doi
        if (dolbyController.getProfile() != savedDolbyProfile) {
            dolbyController.setProfile(savedDolbyProfile)
        }
        if (dolbyController.isEnabled() != savedDolby) {
            dolbyController.setEnabled(savedDolby)
        }

        // 2. Chuyen doi tuan tu em ai giua DSEE va 360 Upmix de tranh xung dot route DIRECT va DSP
        if (savedSpatial) {
            if (dseeController.isEnabled()) {
                dseeController.setEnabled(false)
            }
            modeTransition.schedule {
                if (!isAdded || view == null) return@schedule
                if (!spatialController.isEnabled() || spatialController.getProfile() != savedSpatialProfile) {
                    spatialController.setEnabled(true, savedSpatialProfile)
                }
                updateUiState()
            }
        } else if (savedDsee) {
            if (spatialController.isEnabled()) {
                spatialController.setEnabled(false)
            }
            modeTransition.schedule {
                if (!isAdded || view == null) return@schedule
                if (!dseeController.isEnabled()) {
                    dseeController.setEnabled(true)
                }
                updateUiState()
            }
        } else {
            if (spatialController.isEnabled()) {
                spatialController.setEnabled(false)
            }
            if (dseeController.isEnabled()) {
                dseeController.setEnabled(false)
            }
        }

        // 3. Dong bo lai DB custom effect
        modeManager.setCustomEffect(
            dolby = savedDolby,
            upmix = savedSpatial,
            dsee = if (savedSpatial) false else savedDsee,
        )
    }

    // Bao dam Dolby + DSEE duoc bat va tat 360 khi dang o che do De xuat
    private fun ensureRecommendedEffectsActive() {
        val spatialOn = spatialController.isEnabled()
        val dolbyOn = dolbyController.isEnabled()
        val dseeOn = dseeController.isEnabled()
        if (!spatialOn && dolbyOn && dseeOn) {
            return
        }
        // Chuyen doi tuan tu em ai: Tat 360 truoc de tranh xung dot voi DSEE
        if (spatialOn) {
            spatialController.setEnabled(false)
        }
        // Bat Dolby truoc, sau do moi mo DSEE de tranh hai route doi dau dong thoi
        modeTransition.scheduleSequence(
            first = {
                if (!isAdded || view == null) return@scheduleSequence
                if (!dolbyController.isEnabled()) dolbyController.setEnabled(true)
            },
            second = {
                if (!isAdded || view == null) return@scheduleSequence
                if (!dseeController.isEnabled()) dseeController.setEnabled(true)
                updateUiState()
            },
        )
    }

    private fun applyMode(mode: String) {
        val currentMode = modeManager.getAudioEffectMode()
        // Neu che do nay da dang duoc kich hoat, khong re-apply de tranh lam dut doan DSP audio gay tieng pop
        if (mode == currentMode) {
            return
        }
        modeTransition.cancel()

        if (mode == AudioConstants.MODE_CUSTOM) {
            modeManager.setAudioEffectMode(mode)
            restoreCustomSettings()
        } else if (mode == AudioConstants.MODE_RECOMMENDED) {
            // Luu lai cai dat tuy chinh truoc khi he thong de xuat ghi de
            saveCurrentAsCustomSettings()
            modeManager.setAudioEffectMode(mode)
            ensureRecommendedEffectsActive()
        }
        updateUiState()
    }

    private fun updateUiState() {
        if (!isAdded || view == null) return
        isUpdatingUi = true
        try {
            val currentMode = modeManager.getAudioEffectMode()
            val isCustom = (currentMode == AudioConstants.MODE_CUSTOM)

            // Doc trang thai HAL/Settings mot lan de tranh goi IPC lap lai trong cung mot khung hinh
            val dolbyOn = dolbyController.isEnabled()
            var dseeOn = dseeController.isEnabled()
            val spatialOn = spatialController.isEnabled()

            // 1. Cap nhat Hero Card
            if (isCustom) {
                chipCustom.isChecked = true
                tvModeTitle.setText(R.string.sound_enhance_mode_custom_title)
                tvModeSummary.setText(R.string.sound_enhance_mode_custom_desc)
                badgeModeStatus.setText(R.string.sound_enhance_badge_manual)
                updateHeroIllustration(AudioConstants.MODE_CUSTOM, dolbyOn, spatialOn, dseeOn)
            } else {
                chipRecommended.isChecked = true
                tvModeTitle.setText(R.string.sound_enhance_mode_recommended_title)
                tvModeSummary.setText(R.string.sound_enhance_mode_recommended_desc)
                badgeModeStatus.setText(R.string.sound_enhance_active_badge)
                imgIllustration.setImageResource(R.drawable.effect_recommendation)
            }

            // 2. Cap nhat gia tri cong tac theo logic loai tru stock (DSEE vs 360)
            switchDolby.isChecked = dolbyOn
            if (dseeOn && spatialOn) {
                // Neu ca hai deu dang bat, uu tien 360 va tat DSEE theo chuan stock
                dseeController.setEnabled(false)
                dseeOn = false
            }
            switchDsee.isChecked = dseeOn
            switchThreesixty.isChecked = spatialOn

            // Cap nhat subtitle cua DSEE Ultimate kem sample rate upscale
            if (dseeOn) {
                tvDseeSummary.text =
                    "${getString(R.string.sound_enhance_dsee_summary)} • ${rateLabel(dseeController.getUpscaleRate())}"
            } else {
                tvDseeSummary.setText(R.string.sound_enhance_dsee_summary)
            }

            // Cap nhat subtitle cua 360 Upmix kem theo ten mode hien tai
            if (spatialOn) {
                val profileName = when (spatialController.getProfile()) {
                    SpatialAudioController.UPMIX_PROFILE_CINEMA -> getString(R.string.sound_enhance_upmix_cinema)
                    SpatialAudioController.UPMIX_PROFILE_MUSIC -> getString(R.string.sound_enhance_upmix_music)
                    else -> getString(R.string.sound_enhance_upmix_auto)
                }
                tvThreesixtySummary.text =
                    "${getString(R.string.sound_enhance_threesixty_summary)} • $profileName"
            } else {
                tvThreesixtySummary.setText(R.string.sound_enhance_threesixty_summary)
            }

            // 3. Logic vo hieu hoa cac cong tac phia duoi khi De xuat active
            setFeatureControlsState(isCustom)

            // 4. Wind Noise Reduction (doc lap voi playback mode)
            val windSupported = windController.isSupported()
            recordingPreference?.isVisible = windSupported
            if (windSupported) {
                switchWindNr.isChecked = windController.isEnabled()
            }

            // Mono loa trong: doc lap Recommended/Custom, luon chon duoc
            switchSpeakerPortrait.isChecked = speakerPortraitStore.isEnabled()

            // Game EQ: the rieng, doc lap che do De xuat / Tuy chinh
            if (dolbyGamePreference != null) {
                val gameEqOn = gameEqController.isEnabled()
                switchDolbyGame.isChecked = gameEqOn
                updateDolbyGameSummary(gameEqOn)
            }

            // 5. Hien thi so ung dung uu tien tu cache (duoc lam moi trong onResume)
            if (cachedPriorityCount >= 0) {
                tvPriorityCount.text = getString(R.string.sound_enhance_priority_apps_count, cachedPriorityCount)
            }
        } finally {
            isUpdatingUi = false
        }
    }

    // Vo hieu hoa hoac kich hoat cac cong tac va vung bam theo che do
    private fun setFeatureControlsState(isCustom: Boolean) {
        switchDolby.isEnabled = isCustom
        switchDsee.isEnabled = isCustom
        switchThreesixty.isEnabled = isCustom

        btnDolbyToggleArea.isEnabled = isCustom
        btnDseeToggleArea.isEnabled = isCustom
        btnThreesixtyToggleArea.isEnabled = isCustom

        val alphaValue = if (isCustom) 1.0f else 0.45f
        btnDolbyDetail.alpha = alphaValue
        btnDolbyToggleArea.alpha = alphaValue
        btnDseeDetail.alpha = alphaValue
        btnDseeToggleArea.alpha = alphaValue
        btnThreesixtyDetail.alpha = alphaValue
        btnThreesixtyToggleArea.alpha = alphaValue

        if (dolbyGamePreference != null) {
            // Dolby for game doc lap voi che do Recommended/Custom -> luon bam duoc
            switchDolbyGame.isEnabled = true
            btnDolbyGameToggleArea.isEnabled = true
            btnDolbyGameToggleArea.alpha = 1.0f
            btnDolbyGameDetail.alpha = 1.0f
        }
    }

    // Dong bo noi dung phu cua the Game EQ theo trang thai cong tac
    private fun updateDolbyGameSummary(enabled: Boolean) {
        tvDolbyGameSummary.text = if (enabled) {
            getString(R.string.sound_enhance_game_eq_toggle_title)
        } else {
            getString(R.string.sound_enhance_dolby_game_summary)
        }
    }

    private fun updateHeroIllustration(
        mode: String,
        dolbyOn: Boolean = dolbyController.isEnabled(),
        spatialOn: Boolean = spatialController.isEnabled(),
        dseeOn: Boolean = dseeController.isEnabled(),
    ) {
        if (mode == AudioConstants.MODE_CUSTOM) {
            val res = when {
                dolbyOn -> R.drawable.effect_custom_dolby
                spatialOn -> R.drawable.effect_custom_360upmix
                dseeOn -> R.drawable.effect_custom_dsee
                else -> R.drawable.effect_off_plain
            }
            imgIllustration.setImageResource(res)
        } else {
            imgIllustration.setImageResource(R.drawable.effect_recommendation)
        }
    }

    private fun showDolbyDetailBottomSheet() {
        DolbyDetailBottomSheet().show(parentFragmentManager, "DolbyDetailBottomSheet")
    }

    private fun showGameEqDetailBottomSheet() {
        GameEqDetailBottomSheet().show(parentFragmentManager, "GameEqDetailBottomSheet")
    }

    private fun showSpatialDetailBottomSheet() {
        SpatialDetailBottomSheet().show(parentFragmentManager, "SpatialDetailBottomSheet")
    }

    private fun showDseeDetailBottomSheet() {
        DseeDetailBottomSheet().show(parentFragmentManager, "DseeDetailBottomSheet")
    }

    private fun rateLabel(rate: Int): String {
        return getString(
            if (rate == DseeController.RATE_96000) R.string.sound_enhance_dsee_rate_96
            else R.string.sound_enhance_dsee_rate_192
        )
    }

    override fun onDestroyView() {
        modeTransition.cancel()
        uiHandler.removeCallbacksAndMessages(null)
        priorityCountJob?.cancel()
        priorityCountJob = null
        super.onDestroyView()
    }

    override fun onDestroy() {
        modeTransition.cancel()
        uiHandler.removeCallbacksAndMessages(null)
        if (observersRegistered) {
            val ctx = context
            if (ctx != null) {
                try {
                    ctx.contentResolver.unregisterContentObserver(dolbySettingsObserver)
                    ctx.contentResolver.unregisterContentObserver(speakerPortraitObserver)
                } catch (_: Exception) {
                }
                try {
                    ctx.unregisterReceiver(dolbyIntentReceiver)
                } catch (_: Exception) {
                }
            }
            observersRegistered = false
        }
        if (::dolbyController.isInitialized && activity?.isChangingConfigurations != true) {
            dolbyController.release()
        }
        super.onDestroy()
    }

    companion object {
        private const val ARG_SCROLL_TO_SPEAKER_MONO = "scroll_to_speaker_mono"
        private const val ARG_SCROLL_TO_RECORDING = "scroll_to_recording"
        private const val PREFS_NAME = "sound_enhancement_prefs"

        private const val KEY_HERO_MODE = "pref_hero_mode"
        private const val KEY_DOLBY = "pref_dolby"
        private const val KEY_DOLBY_GAME = "pref_dolby_game"
        private const val KEY_DSEE = "pref_dsee"
        private const val KEY_THREESIXTY = "pref_threesixty"
        private const val KEY_SPEAKER_PORTRAIT_MONO = "pref_speaker_portrait_mono"
        private const val KEY_EFFECT_PRIORITY = "pref_effect_priority"
        private const val KEY_RECORDING = "pref_recording"

        fun newInstance(
            scrollToSpeakerMono: Boolean = false,
            scrollToRecording: Boolean = false,
        ): SoundSettingsFragment {
            return SoundSettingsFragment().apply {
                arguments = Bundle().apply {
                    putBoolean(ARG_SCROLL_TO_SPEAKER_MONO, scrollToSpeakerMono)
                    putBoolean(ARG_SCROLL_TO_RECORDING, scrollToRecording)
                }
            }
        }
    }
}
