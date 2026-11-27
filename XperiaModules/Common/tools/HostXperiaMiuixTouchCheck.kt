/*
 * Copyright (C) 2026 XperiaLabs Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.ui.tools

import com.xperia.settings.ui.XperiaTouchAxisOwnership
import com.xperia.settings.ui.XperiaTouchAxisOwnership.Axis
import com.xperia.settings.ui.XperiaTouchAxisOwnership.Event

object HostXperiaMiuixTouchCheck {
    @JvmStatic
    fun main(args: Array<String>) {
        verifyTouchAxisOwnership()
        println("PASS HostXperiaMiuixTouchCheck (TouchAxisOwnership)")
    }

    private fun verifyTouchAxisOwnership() {
        val cfg = XperiaTouchAxisOwnership.Config(touchSlopPx = 16f, dominantRatio = 1.0f)

        // 1. Vuot doc dai kem troi ngang nhe -> giu Vertical
        val verticalWithDrift = XperiaTouchAxisOwnership.reduce(
            listOf(
                Event.Down(0, 100f, 100f, hasHorizontalTarget = true),
                Event.Move(0, 108f, 150f),
                Event.Move(0, 125f, 240f),
                Event.Move(0, 145f, 400f),
            ),
            cfg,
        )
        check(verticalWithDrift.axis == Axis.Vertical)
        check(XperiaTouchAxisOwnership.shouldReleaseNestedHorizontalParent(verticalWithDrift))
        check(!XperiaTouchAxisOwnership.shouldBlockVerticalParent(verticalWithDrift))

        // 2. Hoa |dx| == |dy| -> uu tien Vertical
        val tieState = XperiaTouchAxisOwnership.reduce(
            listOf(
                Event.Down(0, 0f, 0f, hasHorizontalTarget = true),
                Event.Move(0, 30f, 30f),
            ),
            cfg,
        )
        check(tieState.axis == Axis.Vertical)

        // 3. Horizontal Takeover (kc2AngleCommit 1.5x) vuot qua nhich doc ban dau
        val initialDown = XperiaTouchAxisOwnership.down(
            XperiaTouchAxisOwnership.reset(),
            0,
            100f,
            100f,
            hasHorizontalTarget = true,
        )
        val afterVerticalJitter = XperiaTouchAxisOwnership.move(initialDown, 0, 104f, 124f, cfg)
        check(afterVerticalJitter.axis == Axis.Vertical)
        val afterHorizontalTakeover = XperiaTouchAxisOwnership.move(afterVerticalJitter, 0, 180f, 130f, cfg)
        check(afterHorizontalTakeover.axis == Axis.Horizontal)
        check(
            XperiaTouchAxisOwnership.shouldClearVerticalTension(
                afterVerticalJitter,
                afterHorizontalTakeover,
            ),
        )
        // Sau takeover, frame tiep theo khong ban clear lap lai
        val afterContinuedHoriz = XperiaTouchAxisOwnership.move(afterHorizontalTakeover, 0, 220f, 132f, cfg)
        check(
            !XperiaTouchAxisOwnership.shouldClearVerticalTension(
                afterHorizontalTakeover,
                afterContinuedHoriz,
            ),
        )

        // 4. childHorizontalClaim bao ve Slider qua keo ngang, dao chieu va pointer handoff
        val sliderState = XperiaTouchAxisOwnership.reduce(
            listOf(
                Event.Down(0, 100f, 200f, childHorizontalClaim = true),
                Event.Move(0, 190f, 205f),
                Event.Move(0, 50f, 198f),
                Event.PointerUp(0, successorId = 1, successorX = 50f, successorY = 198f),
                Event.Move(1, 200f, 202f),
            ),
            cfg,
        )
        check(sliderState.active && sliderState.pointerId == 1)
        check(sliderState.childHorizontalClaim && sliderState.axis == Axis.Horizontal)
        check(XperiaTouchAxisOwnership.shouldBlockVerticalParent(sliderState))
        check(!XperiaTouchAxisOwnership.shouldReleaseNestedHorizontalParent(sliderState))

        // 5. POINTER_UP khi Undecided rebase toa do cho pointer ke tiep
        val undecidedTransfer = XperiaTouchAxisOwnership.reduce(
            listOf(
                Event.Down(0, 0f, 0f, hasHorizontalTarget = true),
                Event.Move(0, 4f, 4f),
                Event.PointerUp(0, successorId = 2, successorX = 50f, successorY = 50f),
                Event.Move(2, 54f, 110f),
            ),
            cfg,
        )
        check(undecidedTransfer.pointerId == 2 && undecidedTransfer.axis == Axis.Vertical)
    }
}
