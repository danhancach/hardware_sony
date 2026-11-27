/*
 * Copyright (C) 2026 XperiaLabs Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.ViewCompat
import com.google.android.material.appbar.AppBarLayout

/**
 * AppBarLayout.Behavior giu gate fling cam ung + snap tieu de.
 *
 * Nested scroll thu gon/mo rong header uy thac AppBarLayout.Behavior native;
 * khong claim stretch mep tuy chinh.
 */
class XperiaAppBarScrollBehavior : AppBarLayout.Behavior {

    private val allowHeaderDrag: Boolean
    private val gate = XperiaAppBarScrollGate()

    @JvmOverloads
    constructor(allowHeaderDrag: Boolean = false) : super() {
        this.allowHeaderDrag = allowHeaderDrag
        installDragCallback()
    }

    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs) {
        this.allowHeaderDrag = false
        installDragCallback()
    }

    private fun installDragCallback() {
        setDragCallback(object : DragCallback() {
            override fun canDrag(appBarLayout: AppBarLayout): Boolean = allowHeaderDrag
        })
    }

    override fun onStartNestedScroll(
        parent: CoordinatorLayout,
        child: AppBarLayout,
        directTargetChild: View,
        target: View,
        nestedScrollAxes: Int,
        type: Int,
    ): Boolean {
        val accepted = super.onStartNestedScroll(
            parent,
            child,
            directTargetChild,
            target,
            nestedScrollAxes,
            type,
        )
        gate.onStartNestedScroll(type == ViewCompat.TYPE_TOUCH, accepted)
        return accepted
    }

    override fun onNestedPreFling(
        coordinatorLayout: CoordinatorLayout,
        child: AppBarLayout,
        target: View,
        velocityX: Float,
        velocityY: Float,
    ): Boolean {
        gate.onNestedFlingDispatched()
        return super.onNestedPreFling(coordinatorLayout, child, target, velocityX, velocityY)
    }

    override fun onNestedFling(
        coordinatorLayout: CoordinatorLayout,
        child: AppBarLayout,
        target: View,
        velocityX: Float,
        velocityY: Float,
        consumed: Boolean,
    ): Boolean {
        gate.onNestedFlingDispatched()
        return super.onNestedFling(coordinatorLayout, child, target, velocityX, velocityY, consumed)
    }

    override fun onNestedPreScroll(
        coordinatorLayout: CoordinatorLayout,
        child: AppBarLayout,
        target: View,
        dx: Int,
        dy: Int,
        consumed: IntArray,
        type: Int,
    ) {
        val isTouch = type == ViewCompat.TYPE_TOUCH
        if (!gate.shouldAllowNestedPreScroll(isTouch, dy)) {
            return
        }
        gate.recordPreScroll(dy)
        super.onNestedPreScroll(coordinatorLayout, child, target, dx, dy, consumed, type)
    }

    override fun onNestedScroll(
        coordinatorLayout: CoordinatorLayout,
        child: AppBarLayout,
        target: View,
        dxConsumed: Int,
        dyConsumed: Int,
        dxUnconsumed: Int,
        dyUnconsumed: Int,
        type: Int,
        consumed: IntArray,
    ) {
        val isTouch = type == ViewCompat.TYPE_TOUCH
        if (!gate.shouldAllowNestedScroll(isTouch, dyUnconsumed)) {
            return
        }
        gate.recordPostScroll(dyUnconsumed)
        super.onNestedScroll(
            coordinatorLayout,
            child,
            target,
            dxConsumed,
            dyConsumed,
            dxUnconsumed,
            dyUnconsumed,
            type,
            consumed,
        )
    }

    override fun onStopNestedScroll(
        coordinatorLayout: CoordinatorLayout,
        child: AppBarLayout,
        target: View,
        type: Int,
    ) {
        val isTouch = type == ViewCompat.TYPE_TOUCH
        val shouldSettle = gate.consumeSettleOnStop(isTouch)
        super.onStopNestedScroll(coordinatorLayout, child, target, type)
        if (!shouldSettle) {
            return
        }
        val range = child.totalScrollRange
        if (range > 0) {
            val fraction = XperiaMiuixTitleMotion.collapseFraction(
                topAndBottomOffset.toFloat(),
                range.toFloat(),
            )
            if (fraction > 0f && fraction < 1f) {
                val snapCollapsed = XperiaMiuixTitleMotion.shouldSnapToCollapsed(
                    collapseFraction = fraction,
                    lastScrollDy = gate.lastDirectionDy,
                    canContentScrollUp = target.canScrollVertically(-1),
                )
                child.setExpanded(!snapCollapsed, true)
            }
        }
        gate.resetDirection()
    }
}
