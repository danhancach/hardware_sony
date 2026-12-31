/*
 * Copyright (C) 2026 XperiaLabs Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.xperia.settings.cpu

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import java.io.File

/**
 * Chi dieu chinh scaling_max + governor + hotplug CPU7.
 * Khong ghi scaling_min — de stock/PerfHAL giu san.
 *
 * Active (man bat): cap scaling_max theo %, uu tien walt va fallback schedutil, CPU7 online.
 * Idle (man tat): powersave | 35% | 50% (+ offline CPU7); node core_ctl chi ghi khi ton tai.
 */
class CpuUtils(private val context: Context) {

    /** off | powersave | 35 | 50 */
    var idleMode: String
        get() {
            val raw = Settings.Global.getString(context.contentResolver, KEY_IDLE_MODE)
            if (raw != null && raw in IDLE_MODES) return raw
            // Migrate toggle cu (0/1) -> 35
            if (Settings.Global.getInt(context.contentResolver, KEY_IDLE_LIMIT_LEGACY, 0) == 1) {
                Settings.Global.putString(context.contentResolver, KEY_IDLE_MODE, MODE_35)
                Settings.Global.putInt(context.contentResolver, KEY_IDLE_LIMIT_LEGACY, 0)
                return MODE_35
            }
            return MODE_POWERSAVE
        }
        set(value) {
            val v = if (value in IDLE_MODES) value else MODE_OFF
            Settings.Global.putString(context.contentResolver, KEY_IDLE_MODE, v)
        }

    var activeLimitPercent: Int
        get() {
            val v = Settings.Global.getInt(context.contentResolver, KEY_ACTIVE_LIMIT, 80)
            return if (v in ACTIVE_PERCENTS) v else 80
        }
        set(value) {
            Settings.Global.putInt(
                context.contentResolver,
                KEY_ACTIVE_LIMIT,
                if (value in ACTIVE_PERCENTS) value else 80
            )
        }

    fun isScreenOn(): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return true
        return pm.isInteractive
    }

    fun applyCurrent() {
        val mode = idleMode
        val pct = activeLimitPercent
        when {
            !isScreenOn() && mode != MODE_OFF -> applyIdle(mode)
            !isScreenOn() || pct >= 100 -> restoreDefaults()
            else -> applyActive(pct)
        }
    }

    fun applyActive(percent: Int = activeLimitPercent) {
        ensureCpu7Online()
        for (policy in POLICIES_ALL) {
            setPolicyMaxPercent(policy, percent)
            setActiveGovernor(policy)
        }
        Log.i(TAG, "applyActive percent=$percent")
    }

    fun applyIdle(mode: String = idleMode) {
        when (mode) {
            MODE_POWERSAVE -> applyIdlePowersave()
            MODE_35 -> applyIdlePercent(35)
            MODE_50 -> applyIdlePercent(50)
            else -> Log.w(TAG, "applyIdle ignore mode=$mode")
        }
    }

    /** Offline CPU7 truoc de tranh danh thuc policy7 khi man tat, roi dat powersave cho cum con lai. */
    private fun applyIdlePowersave() {
        offlineCpu7()
        for (policy in idlePolicies()) {
            setGovernor(policy, GOV_POWERSAVE)
        }
        Log.i(TAG, "applyIdle powersave + cpu7 off")
    }

    private fun applyIdlePercent(percent: Int) {
        offlineCpu7()
        for (policy in idlePolicies()) {
            setPolicyMaxPercent(policy, percent)
            setActiveGovernor(policy)
        }
        Log.i(TAG, "applyIdle ${percent}% + cpu7 off")
    }

    fun restoreDefaults() {
        ensureCpu7Online()
        for (policy in POLICIES_ALL) {
            val hw = readLong(policyPath(policy, "cpuinfo_max_freq")) ?: continue
            val avail = readAvail(policy)
            val freq = pickNearest(hw, avail) ?: hw
            writeLongIfChanged(policyPath(policy, "scaling_max_freq"), freq)
            setActiveGovernor(policy)
        }
        Log.i(TAG, "restoreDefaults")
    }

    private fun setPolicyMaxPercent(policy: Int, percent: Int) {
        val hw = readLong(policyPath(policy, "cpuinfo_max_freq")) ?: return
        val avail = readAvail(policy)
        val freq = pickNearest(hw * percent / 100, avail) ?: return
        writeLongIfChanged(policyPath(policy, "scaling_max_freq"), freq)
    }

    private fun readAvailableGovernors(policy: Int): Set<String> {
        val raw = readText(policyPath(policy, "scaling_available_governors"))
        if (raw.isNullOrBlank()) return emptySet()
        return raw.trim().split(WHITESPACE_REGEX).toSet()
    }

    private fun setActiveGovernor(policy: Int) {
        val avail = readAvailableGovernors(policy)
        val gov = when {
            GOV_WALT in avail -> GOV_WALT
            GOV_SCHEDUTIL in avail -> GOV_SCHEDUTIL
            else -> return
        }
        writeTextIfChanged(policyPath(policy, "scaling_governor"), gov)
    }

    private fun setGovernor(policy: Int, gov: String) {
        val path = policyPath(policy, "scaling_governor")
        if (readText(path)?.trim() == gov) return
        val avail = readAvailableGovernors(policy)
        if (avail.isNotEmpty() && gov !in avail) {
            Log.w(TAG, "skip unavailable gov=$gov policy=$policy")
            return
        }
        writeText(path, gov)
    }

    private fun idlePolicies(): IntArray =
        if (isCpu7Online()) POLICIES_ALL else POLICIES_IDLE

    private fun ensureCpu7Online() {
        writeTextIfChanged(CORE_CTL_MAX, "1", optional = true)
        writeTextIfChanged(CORE_CTL_MIN, "0", optional = true)
        writeTextIfChanged(CPU7_ONLINE, "1")
    }

    private fun offlineCpu7() {
        writeTextIfChanged(CORE_CTL_MAX, "0", optional = true)
        writeTextIfChanged(CORE_CTL_MIN, "0", optional = true)
        writeTextIfChanged(CPU7_ONLINE, "0")
    }

    private fun isCpu7Online(): Boolean =
        readText(CPU7_ONLINE)?.trim() == "1"

    private fun readAvail(policy: Int): List<Long> {
        val raw = readText(policyPath(policy, "scaling_available_frequencies")) ?: return emptyList()
        return raw.trim().split(WHITESPACE_REGEX).mapNotNull { it.toLongOrNull() }
    }

    private fun pickNearest(target: Long, avail: List<Long>): Long? {
        if (avail.isEmpty()) return null
        return avail.minByOrNull { kotlin.math.abs(it - target) }
    }

    private fun policyPath(policy: Int, node: String): String =
        "$CPUFREQ/policy$policy/$node"

    private fun readLong(path: String): Long? =
        readText(path)?.trim()?.toLongOrNull()

    private fun readText(path: String): String? = try {
        File(path).takeIf { it.exists() }?.readText()
    } catch (e: Exception) {
        Log.w(TAG, "read fail $path: ${e.message}")
        null
    }

    private fun writeLongIfChanged(path: String, value: Long) {
        if (readLong(path) != value) {
            writeText(path, value.toString())
        }
    }

    private fun writeTextIfChanged(path: String, value: String, optional: Boolean = false) {
        if (!File(path).exists()) {
            if (!optional) Log.w(TAG, "missing $path")
            return
        }
        if (readText(path)?.trim() != value) writeText(path, value)
    }

    private fun writeText(path: String, value: String) {
        try {
            val f = File(path)
            if (!f.exists()) {
                Log.w(TAG, "missing $path")
                return
            }
            f.writeText(value)
        } catch (e: Exception) {
            Log.e(TAG, "write fail $path=$value: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "XperiaCpu"
        const val KEY_IDLE_MODE = "xperia_cpu_idle_mode"
        /** Toggle cu — chi migrate sang KEY_IDLE_MODE. */
        const val KEY_IDLE_LIMIT_LEGACY = "xperia_cpu_idle_limit"
        const val KEY_ACTIVE_LIMIT = "xperia_cpu_active_limit"

        const val MODE_OFF = "off"
        const val MODE_POWERSAVE = "powersave"
        const val MODE_35 = "35"
        const val MODE_50 = "50"
        private val IDLE_MODES = setOf(MODE_OFF, MODE_POWERSAVE, MODE_35, MODE_50)
        private val ACTIVE_PERCENTS = setOf(70, 80, 90, 100)

        private const val CPUFREQ = "/sys/devices/system/cpu/cpufreq"
        private const val CPU7_ONLINE = "/sys/devices/system/cpu/cpu7/online"
        private const val CORE_CTL_MAX = "/sys/devices/system/cpu/cpu7/core_ctl/max_cpus"
        private const val CORE_CTL_MIN = "/sys/devices/system/cpu/cpu7/core_ctl/min_cpus"

        private const val POLICY_LITTLE = 0
        private const val POLICY_GOLD = 3
        private const val POLICY_PRIME = 7
        private val POLICIES_ALL = intArrayOf(POLICY_LITTLE, POLICY_GOLD, POLICY_PRIME)
        private val POLICIES_IDLE = intArrayOf(POLICY_LITTLE, POLICY_GOLD)

        private val WHITESPACE_REGEX = Regex("\\s+")

        private const val GOV_WALT = "walt"
        private const val GOV_SCHEDUTIL = "schedutil"
        private const val GOV_POWERSAVE = "powersave"
    }
}
