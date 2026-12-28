/*
 * Copyright (C) 2026 XperiaLabs Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.storage

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.os.storage.StorageManager
import android.os.storage.VolumeInfo
import android.provider.DocumentsContract
import android.provider.Settings
import java.io.File
import java.util.Locale

data class SdCardState(
    val mounted: Boolean,
    val uuid: String?,
    val label: String?,
    val freeBytes: Long,
    val totalBytes: Long
)

enum class AddFolderResult {
    ADDED,
    INVALID,
    ALREADY_EXISTS
}

object SdRedirectPrefs {
    private const val KEY_ENABLED = "xperia_sd_redirect_enabled"
    private const val KEY_FOLDERS = "xperia_sd_redirect_folders"
    private const val KEY_CUSTOM_FOLDERS = "xperia_sd_redirect_custom_folders"
    private const val KEY_KNOWN_SD_UUIDS = "xperia_sd_redirect_known_sd_uuids"
    private const val MAX_KNOWN_UUIDS = 8
    private const val PRIMARY_TREE_PREFIX = "primary:"

    val DEFAULT_FOLDERS = listOf(
        "Download",
        "Pictures",
        "Movies",
        "Music",
        "Documents",
        "DCIM"
    )

    fun isEnabled(context: Context): Boolean =
        Settings.Global.getInt(context.contentResolver, KEY_ENABLED, 0) == 1

    fun setEnabled(context: Context, enabled: Boolean) {
        if (enabled) {
            syncKnownSdVolumes(context)
        }
        Settings.Global.putInt(context.contentResolver, KEY_ENABLED, if (enabled) 1 else 0)
    }

    fun normalizeFolderPath(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val cleaned = raw.replace('\\', '/')
            .replace(",", "")
            .split("/")
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
        return cleaned.joinToString("/")
    }

    fun normalizeKey(raw: String?): String =
        normalizeFolderPath(raw).lowercase(Locale.ROOT)

    fun getEnabledFolderKeys(context: Context): LinkedHashSet<String> {
        val raw = Settings.Global.getString(context.contentResolver, KEY_FOLDERS).orEmpty()
        val result = LinkedHashSet<String>()
        raw.split(",").forEach { item ->
            val key = normalizeKey(item)
            if (key.isNotEmpty()) {
                result.add(key)
            }
        }
        return result
    }

    private fun setEnabledFolderKeys(context: Context, keys: Collection<String>) {
        val joined = keys.map { normalizeKey(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(",")
        Settings.Global.putString(context.contentResolver, KEY_FOLDERS, joined)
    }

    fun isFolderEnabled(context: Context, folderPath: String): Boolean {
        val key = normalizeKey(folderPath)
        return key.isNotEmpty() && getEnabledFolderKeys(context).contains(key)
    }

    fun setFolderEnabled(context: Context, folderPath: String, enabled: Boolean) {
        val key = normalizeKey(folderPath)
        if (key.isEmpty()) return
        val current = getEnabledFolderKeys(context)
        if (enabled) {
            current.add(key)
        } else {
            current.remove(key)
        }
        setEnabledFolderKeys(context, current)
    }

    fun getCustomFolders(context: Context): List<String> {
        val defaultKeys = DEFAULT_FOLDERS.map { normalizeKey(it) }.toSet()
        val raw = Settings.Global.getString(context.contentResolver, KEY_CUSTOM_FOLDERS).orEmpty()
        val seenKeys = HashSet<String>()
        val result = ArrayList<String>()
        raw.split(",").forEach { item ->
            val normalized = normalizeFolderPath(item)
            val key = normalized.lowercase(Locale.ROOT)
            if (key.isNotEmpty() && key !in defaultKeys && seenKeys.add(key)) {
                result.add(normalized)
            }
        }
        return result
    }

    private fun setCustomFolders(context: Context, folders: Collection<String>) {
        val joined = folders.map { normalizeFolderPath(it) }
            .filter { it.isNotEmpty() }
            .joinToString(",")
        Settings.Global.putString(context.contentResolver, KEY_CUSTOM_FOLDERS, joined)
    }

    fun addCustomFolder(context: Context, rawPath: String): AddFolderResult {
        val normalized = normalizeFolderPath(rawPath)
        val key = normalized.lowercase(Locale.ROOT)
        if (key.isEmpty()) return AddFolderResult.INVALID

        val currentCustom = getCustomFolders(context)
        val existingKeys = (DEFAULT_FOLDERS + currentCustom)
            .map { normalizeKey(it) }
            .toSet()
        if (key in existingKeys) {
            return AddFolderResult.ALREADY_EXISTS
        }

        val updated = currentCustom + normalized
        setCustomFolders(context, updated)
        setFolderEnabled(context, normalized, true)
        return AddFolderResult.ADDED
    }

    fun removeCustomFolder(context: Context, folderPath: String) {
        val targetKey = normalizeKey(folderPath)
        if (targetKey.isEmpty()) return
        val updated = getCustomFolders(context).filterNot { normalizeKey(it) == targetKey }
        setCustomFolders(context, updated)
        setFolderEnabled(context, folderPath, false)
    }

    fun extractInternalRelativePath(treeUri: Uri): String? {
        val docId = try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (_: IllegalArgumentException) {
            return null
        } ?: return null

        if (!docId.startsWith(PRIMARY_TREE_PREFIX)) {
            return null
        }
        val relative = normalizeFolderPath(docId.removePrefix(PRIMARY_TREE_PREFIX))
        return relative.ifEmpty { null }
    }

    // Luu lai UUID cua the microSD that (disk.isSd) de MediaProvider phan biet voi USB OTG
    fun syncKnownSdVolumes(context: Context) {
        val sm = context.getSystemService(StorageManager::class.java) ?: return
        val sdUuids = sm.volumes.asSequence()
            .filter { it.type == VolumeInfo.TYPE_PUBLIC && it.disk?.isSd == true }
            .mapNotNull { it.fsUuid?.trim()?.lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .toList()
        if (sdUuids.isEmpty()) return

        val existing = Settings.Global.getString(context.contentResolver, KEY_KNOWN_SD_UUIDS)
            .orEmpty()
            .split(",")
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }

        val merged = LinkedHashSet<String>()
        // Dua UUID dang gan len dau de khong bi cat mat boi gioi han
        merged.addAll(sdUuids)
        merged.addAll(existing)

        val trimmedList = merged.take(MAX_KNOWN_UUIDS)
        val newValue = trimmedList.joinToString(",")
        val oldValue = existing.joinToString(",")
        if (newValue != oldValue) {
            Settings.Global.putString(context.contentResolver, KEY_KNOWN_SD_UUIDS, newValue)
        }
    }

    fun getCurrentSdCardState(context: Context): SdCardState {
        val sm = context.getSystemService(StorageManager::class.java)
            ?: return SdCardState(false, null, null, 0L, 0L)

        val mountedSd = sm.volumes.firstOrNull { vol ->
            vol.type == VolumeInfo.TYPE_PUBLIC &&
                vol.disk?.isSd == true &&
                vol.state == VolumeInfo.STATE_MOUNTED &&
                !vol.fsUuid.isNullOrBlank() &&
                vol.path != null
        } ?: return SdCardState(false, null, null, 0L, 0L)

        val label = mountedSd.description?.takeIf { it.isNotBlank() }
            ?: mountedSd.disk?.description?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.sd_default_label)

        var freeBytes = 0L
        var totalBytes = 0L
        val path = mountedSd.path?.let { File(it) }
        if (path != null && path.exists()) {
            try {
                val stat = StatFs(path.absolutePath)
                freeBytes = stat.availableBytes
                totalBytes = stat.totalBytes
            } catch (_: IllegalArgumentException) {
                // Bo qua neu the vua bi rut ngay luc doc StatFs
                return SdCardState(false, null, null, 0L, 0L)
            }
        }

        return SdCardState(
            mounted = true,
            uuid = mountedSd.fsUuid?.lowercase(Locale.ROOT),
            label = label,
            freeBytes = freeBytes,
            totalBytes = totalBytes
        )
    }
}
