/*
 * Copyright (C) 2026 XperiaLabs Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.ui

import android.view.View
import android.view.ViewGroup
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.RecyclerView

/**
 * Cau hinh scrollable doc trong Xperia Settings:
 * - Bat nested scroll + clipChildren (EdgeEffect native AOSP).
 * - Bo qua RecyclerView ngang / noi bo ViewPager2.
 *
 * Khong dang ky global; khong thay overScrollMode; khong fling(0) tren NestedScrollView.
 * Ngat fling chi tren RecyclerView doc owning gan nhat khi horizontal takeover.
 */
object XperiaMiuixScrollCoordinator {

    /** Tu dong tim va cau hinh tat ca scrollable doc hop le trong cay view (idempotent). */
    fun attachInHierarchy(root: View) {
        if (isEligibleScrollable(root)) {
            attach(root)
            return
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                attachInHierarchy(root.getChildAt(i))
            }
        }
    }

    fun attach(view: View) {
        if (!isEligibleScrollable(view)) return
        when (view) {
            is RecyclerView, is NestedScrollView -> {
                view.isNestedScrollingEnabled = true
                view.clipChildren = true
            }
        }
    }

    /**
     * Ngat fling cua RecyclerView doc eligible owning gan nhat tu [start].
     * Khong dung NestedScrollView.fling(0); khong quet toan window.
     */
    fun stopOwningVerticalRecyclerView(start: View?, stopAt: View? = null) {
        var cur: View? = start
        while (cur != null) {
            if (cur is RecyclerView && isEligibleVerticalRecyclerView(cur)) {
                cur.stopScroll()
                return
            }
            if (cur === stopAt) return
            cur = cur.parent as? View
        }
    }

    internal fun isEligibleScrollable(view: View): Boolean {
        if (view is NestedScrollView) return true
        if (view is RecyclerView) return isEligibleVerticalRecyclerView(view)
        return false
    }

    private fun isEligibleVerticalRecyclerView(view: RecyclerView): Boolean {
        if (XperiaTouchArbitrationController.isViewPager2Class(view.parent)) return false
        if (view.layoutManager?.canScrollHorizontally() == true) return false
        return true
    }
}
