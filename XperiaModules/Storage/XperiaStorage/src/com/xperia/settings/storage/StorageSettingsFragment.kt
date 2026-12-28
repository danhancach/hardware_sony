/*
 * Copyright (C) 2026 XperiaLabs Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.storage

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceViewHolder
import androidx.preference.SwitchPreferenceCompat
import com.android.settingslib.widget.MainSwitchPreference
import com.android.settingslib.widget.SettingsBasePreferenceFragment

class StorageSettingsFragment : SettingsBasePreferenceFragment(),
    Preference.OnPreferenceChangeListener {

    private class CustomFolderSwitchPreference(
        context: Context,
        private val onLongClick: () -> Unit
    ) : SwitchPreferenceCompat(context) {
        override fun onBindViewHolder(holder: PreferenceViewHolder) {
            super.onBindViewHolder(holder)
            holder.itemView.setOnLongClickListener {
                onLongClick()
                true
            }
        }
    }

    private var mainSwitch: MainSwitchPreference? = null
    private var statusPref: Preference? = null
    private var foldersCat: PreferenceCategory? = null

    private var mediaReceiverRegistered = false

    private val pickFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri == null || !isAdded) return@registerForActivityResult
        val context = requireContext()
        val relative = SdRedirectPrefs.extractInternalRelativePath(uri)
        if (relative == null) {
            Toast.makeText(context, R.string.sd_custom_folder_invalid, Toast.LENGTH_SHORT).show()
            return@registerForActivityResult
        }
        when (SdRedirectPrefs.addCustomFolder(context, relative)) {
            AddFolderResult.ADDED -> {
                Toast.makeText(
                    context,
                    getString(R.string.sd_custom_folder_added, relative),
                    Toast.LENGTH_SHORT
                ).show()
                rebuildFolderPreferences(SdRedirectPrefs.isEnabled(context))
            }
            AddFolderResult.ALREADY_EXISTS -> {
                Toast.makeText(context, R.string.sd_custom_folder_exists, Toast.LENGTH_SHORT).show()
            }
            AddFolderResult.INVALID -> {
                Toast.makeText(context, R.string.sd_custom_folder_invalid, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val mediaStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!isAdded) return
            SdRedirectPrefs.syncKnownSdVolumes(requireContext())
            updateSdStatus()
        }
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.storage_settings, rootKey)

        mainSwitch = findPreference("sd_redirect_enable")
        statusPref = findPreference("sd_status")
        foldersCat = findPreference("cat_folders")

        mainSwitch?.onPreferenceChangeListener = this

        SdRedirectPrefs.syncKnownSdVolumes(requireContext())
        syncAll()
    }

    override fun onStart() {
        super.onStart()
        registerMediaReceiver()
    }

    override fun onResume() {
        super.onResume()
        activity?.title = getString(R.string.storage_settings_title)
        syncAll()
    }

    override fun onStop() {
        unregisterMediaReceiver()
        super.onStop()
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any?): Boolean {
        val checked = newValue as? Boolean ?: return false
        val context = requireContext()
        if (preference.key == "sd_redirect_enable") {
            SdRedirectPrefs.setEnabled(context, checked)
            foldersCat?.isEnabled = checked
            updateSdStatus()
            return true
        }
        return false
    }

    private fun syncAll() {
        val context = requireContext()
        val enabled = SdRedirectPrefs.isEnabled(context)
        mainSwitch?.isChecked = enabled
        updateSdStatus()
        rebuildFolderPreferences(enabled)
    }

    private fun rebuildFolderPreferences(enabled: Boolean) {
        val category = foldersCat ?: return
        val context = requireContext()
        category.removeAll()

        // 1. Danh sach thu muc chuan
        for (folder in SdRedirectPrefs.DEFAULT_FOLDERS) {
            val pref = SwitchPreferenceCompat(context).apply {
                key = "folder_${SdRedirectPrefs.normalizeKey(folder)}"
                title = folder
                summary = getString(R.string.sd_folder_summary, folder)
                isPersistent = false
                isIconSpaceReserved = false
                isChecked = SdRedirectPrefs.isFolderEnabled(context, folder)
                setOnPreferenceChangeListener { _, newValue ->
                    val checked = newValue as? Boolean ?: return@setOnPreferenceChangeListener false
                    SdRedirectPrefs.setFolderEnabled(context, folder, checked)
                    true
                }
            }
            category.addPreference(pref)
        }

        // 2. Danh sach thu muc rieng nguoi dung da them
        for (customFolder in SdRedirectPrefs.getCustomFolders(context)) {
            val pref = CustomFolderSwitchPreference(context) {
                confirmRemoveCustomFolder(customFolder)
            }.apply {
                key = "custom_${SdRedirectPrefs.normalizeKey(customFolder)}"
                title = customFolder
                summary = getString(R.string.sd_custom_folder_summary, customFolder)
                isPersistent = false
                isIconSpaceReserved = false
                isChecked = SdRedirectPrefs.isFolderEnabled(context, customFolder)
                setOnPreferenceChangeListener { _, newValue ->
                    val checked = newValue as? Boolean ?: return@setOnPreferenceChangeListener false
                    SdRedirectPrefs.setFolderEnabled(context, customFolder, checked)
                    true
                }
            }
            category.addPreference(pref)
        }

        // 3. Lua chon them thu muc rieng o duoi cung danh sach
        val addPref = Preference(context).apply {
            key = "sd_add_custom_folder"
            setIcon(R.drawable.ic_folder_add)
            setTitle(R.string.sd_add_custom_folder_title)
            setSummary(R.string.sd_add_custom_folder_summary)
            isPersistent = false
            setOnPreferenceClickListener {
                val initialUri = DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents",
                    "primary:"
                )
                pickFolderLauncher.launch(initialUri)
                true
            }
        }
        category.addPreference(addPref)
        category.isEnabled = enabled
    }

    private fun confirmRemoveCustomFolder(folderPath: String) {
        val context = requireContext()
        AlertDialog.Builder(context)
            .setTitle(R.string.sd_remove_folder_title)
            .setMessage(getString(R.string.sd_remove_folder_message, folderPath))
            .setPositiveButton(R.string.sd_remove) { _, _ ->
                SdRedirectPrefs.removeCustomFolder(context, folderPath)
                rebuildFolderPreferences(SdRedirectPrefs.isEnabled(context))
            }
            .setNegativeButton(R.string.sd_cancel, null)
            .show()
    }

    private fun updateSdStatus() {
        val context = requireContext()
        val enabled = SdRedirectPrefs.isEnabled(context)
        val sdState = SdRedirectPrefs.getCurrentSdCardState(context)

        statusPref?.summary = if (sdState.mounted) {
            val free = Formatter.formatFileSize(context, sdState.freeBytes)
            val total = Formatter.formatFileSize(context, sdState.totalBytes)
            val label = sdState.label ?: getString(R.string.sd_default_label)
            if (enabled) {
                getString(R.string.sd_status_mounted_active, label, free, total)
            } else {
                getString(R.string.sd_status_mounted_ready, label, free, total)
            }
        } else {
            if (enabled) {
                getString(R.string.sd_status_unmounted_fallback)
            } else {
                getString(R.string.sd_status_unmounted_idle)
            }
        }
    }

    private fun registerMediaReceiver() {
        if (mediaReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addDataScheme("file")
        }
        requireContext().registerReceiver(mediaStateReceiver, filter, Context.RECEIVER_EXPORTED)
        mediaReceiverRegistered = true
    }

    private fun unregisterMediaReceiver() {
        if (!mediaReceiverRegistered) return
        try {
            requireContext().unregisterReceiver(mediaStateReceiver)
        } catch (_: IllegalArgumentException) {
            // Bo qua neu receiver da duoc go truoc do
        }
        mediaReceiverRegistered = false
    }
}
