package com.sonyericsson.soundenhancement.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import androidx.appcompat.R as AppCompatR
import com.google.android.material.R as MaterialR
import com.google.android.material.color.MaterialColors
import kotlin.math.abs
import kotlin.math.roundToInt

// Custom View bo can bang do hoa Dolby 10 dai tan chuan Material 3 Expressive
class DolbyGeqView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        // Bien do mac dinh cua bo can bang Dolby DAP va Game EQ (dB)
        const val DEFAULT_MIN_GAIN = -10.0f
        const val DEFAULT_MAX_GAIN = 10.0f
        // Nhan tan so mac dinh cho bo can bang 10 dai cua Dolby DAP
        val FREQUENCIES = arrayOf("32", "64", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
    }

    // Bien do hien hanh, doi duoc theo nguon dieu khien (mac dinh +-10 dB)
    private var minGain = DEFAULT_MIN_GAIN
    private var maxGain = DEFAULT_MAX_GAIN
    private var stepDb = 0.5f
    private var integerBadge = false

    // Mang do loi tung dai tan (dB, mac dinh -10.0 den +10.0); so dai co the doi theo DSP
    private var bandGains = FloatArray(10) { 0.0f }
    // Nhan hien thi duoi chan tung dai
    private var bandLabels: Array<String> = FREQUENCIES.copyOf()

    private var selectedBand = -1
    private var isDragging = false
    private var activePointerId = MotionEvent.INVALID_POINTER_ID

    var onGainsChangedListener: ((FloatArray) -> Unit)? = null
    var onGainsCommittedListener: ((FloatArray) -> Unit)? = null

    // Mau sac Material 3
    private var colorPrimary: Int = Color.parseColor("#4C8DF6")
    private var colorSecondary: Int = Color.parseColor("#8E919A")
    private var colorTrack: Int = Color.parseColor("#383B46")
    private var colorZeroLine: Int = Color.parseColor("#60636D")
    private var colorText: Int = Color.parseColor("#C4C6D0")
    private var colorThumbBorder: Int = Color.parseColor("#2B2930")

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val zeroLinePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val curvePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val curveFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val valueTextPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val valueBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val curvePath = Path()
    private val curveFillPath = Path()
    private var bandCentersX = FloatArray(10)
    private var bandPointsY = FloatArray(10)

    // Cau hinh lai so dai tan theo tan so tam DSP tra ve (don vi Hz) va bien do cho phep
    fun configureBands(
        centerFreqsHz: IntArray,
        minGainDb: Float = DEFAULT_MIN_GAIN,
        maxGainDb: Float = DEFAULT_MAX_GAIN,
        stepGainDb: Float = 0.5f,
        useIntegerBadge: Boolean = false,
    ) {
        if (centerFreqsHz.isEmpty()) return
        minGain = minGainDb
        maxGain = maxGainDb
        stepDb = stepGainDb
        integerBadge = useIntegerBadge
        val count = centerFreqsHz.size
        bandGains = FloatArray(count) { 0.0f }
        bandCentersX = FloatArray(count)
        bandPointsY = FloatArray(count)
        bandLabels = Array(count) { i -> formatFreqLabel(centerFreqsHz[i]) }
        selectedBand = -1
        isDragging = false
        invalidate()
    }

    // Doi Hz sang nhan ngan gon (500 -> 500, 1000 -> 1k, 14000 -> 14k)
    private fun formatFreqLabel(hz: Int): String {
        return when {
            hz >= 1000 -> {
                val k = hz / 1000.0f
                if (k == k.toInt().toFloat()) "${k.toInt()}k" else "%.1fk".format(k)
            }
            else -> hz.toString()
        }
    }

    init {
        resolveColors()

        trackPaint.apply {
            style = Paint.Style.STROKE
            strokeWidth = dpToPx(3f)
            strokeCap = Paint.Cap.ROUND
        }

        zeroLinePaint.apply {
            style = Paint.Style.STROKE
            strokeWidth = dpToPx(1f)
        }

        curvePaint.apply {
            style = Paint.Style.STROKE
            strokeWidth = dpToPx(2.5f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            pathEffect = CornerPathEffect(dpToPx(16f))
        }

        curveFillPaint.apply {
            style = Paint.Style.FILL
            pathEffect = CornerPathEffect(dpToPx(16f))
        }

        thumbPaint.apply {
            style = Paint.Style.FILL
        }

        thumbBorderPaint.apply {
            style = Paint.Style.STROKE
            strokeWidth = dpToPx(2f)
        }

        textPaint.apply {
            textSize = dpToPx(11f)
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }

        valueTextPaint.apply {
            textSize = dpToPx(9.5f)
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }

        valueBadgePaint.apply {
            textSize = dpToPx(11f)
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }

        applyVisualColors()
    }

    private fun resolveColors() {
        // Doc token Material 3 dong theo theme Light/Dark va Monet hien tai
        colorPrimary = MaterialColors.getColor(
            this,
            AppCompatR.attr.colorPrimary,
            Color.parseColor("#4C8DF6")
        )
        colorSecondary = MaterialColors.getColor(
            this,
            MaterialR.attr.colorOnSurfaceVariant,
            Color.parseColor("#8E919A")
        )
        colorText = colorSecondary
        colorTrack = MaterialColors.getColor(
            this,
            MaterialR.attr.colorSurfaceContainerHighest,
            Color.parseColor("#383B46")
        )
        colorZeroLine = MaterialColors.getColor(
            this,
            MaterialR.attr.colorOutlineVariant,
            Color.parseColor("#60636D")
        )
        colorThumbBorder = MaterialColors.getColor(
            this,
            MaterialR.attr.colorSurfaceContainerHigh,
            Color.parseColor("#2B2930")
        )
    }

    private fun applyVisualColors() {
        trackPaint.color = colorTrack
        zeroLinePaint.color = colorZeroLine
        thumbBorderPaint.color = colorThumbBorder
        textPaint.color = colorText
        valueTextPaint.color = colorSecondary
        if (isEnabled) {
            curvePaint.color = colorPrimary
            curveFillPaint.color = (colorPrimary and 0x00FFFFFF) or 0x22000000
            thumbPaint.color = colorPrimary
            valueBadgePaint.color = colorPrimary
        } else {
            curvePaint.color = colorSecondary
            curveFillPaint.color = (colorSecondary and 0x00FFFFFF) or 0x1A000000
            thumbPaint.color = colorSecondary
            valueBadgePaint.color = colorSecondary
        }
    }

    override fun setEnabled(enabled: Boolean) {
        if (isEnabled == enabled) return
        super.setEnabled(enabled)
        if (!enabled) {
            finishDragging(notifyListener = false)
        }
        applyVisualColors()
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        resolveColors()
        applyVisualColors()
    }

    fun getBandGains(): FloatArray {
        return bandGains.clone()
    }

    fun setBandGains(gains: FloatArray) {
        val size = minOf(gains.size, bandGains.size)
        for (i in 0 until size) {
            bandGains[i] = gains[i].coerceIn(minGain, maxGain)
        }
        invalidate()
    }

    fun resetGains() {
        for (i in bandGains.indices) {
            bandGains[i] = 0.0f
        }
        invalidate()
        onGainsCommittedListener?.invoke(bandGains.clone())
    }

    private fun chartTop(): Float = paddingTop + dpToPx(24f)

    private fun chartBottom(): Float = height - paddingBottom - dpToPx(42f)

    private fun formatGainValue(gain: Float, includeUnit: Boolean): String {
        val raw = if (integerBadge) {
            val iv = gain.roundToInt()
            when {
                iv == 0 -> "0"
                iv > 0 -> "+$iv"
                else -> "$iv"
            }
        } else {
            val dbVal = (gain * 10f).roundToInt() / 10f
            when {
                abs(dbVal) < 0.05f -> "0"
                dbVal == dbVal.roundToInt().toFloat() -> {
                    val iv = dbVal.roundToInt()
                    if (iv > 0) "+$iv" else "$iv"
                }
                else -> {
                    if (dbVal > 0f) "+$dbVal" else "$dbVal"
                }
            }
        }
        return if (includeUnit) "$raw dB" else raw
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val paddingLeft = paddingStart + dpToPx(16f)
        val paddingRight = paddingEnd + dpToPx(16f)
        val topLimitY = chartTop()
        val bottomLimitY = chartBottom()

        val availableWidth = width - paddingLeft - paddingRight
        val availableHeight = bottomLimitY - topLimitY

        if (availableWidth <= 0 || availableHeight <= 0) return

        val centerY = topLimitY + (availableHeight / 2f)

        // 1. Ve duong trung gian 0dB va duong bien do tham chieu
        canvas.drawLine(paddingLeft, centerY, width - paddingRight, centerY, zeroLinePaint)

        // 2. Tinh toan toa do X cua tung dai tan
        val stepX = if (bandGains.size > 1) availableWidth / (bandGains.size - 1) else 0f
        for (i in bandGains.indices) {
            bandCentersX[i] = paddingLeft + (i * stepX)
        }

        // 3. Ve track doc cho tung band
        for (i in bandGains.indices) {
            val cx = bandCentersX[i]
            canvas.drawLine(cx, topLimitY, cx, bottomLimitY, trackPaint)
        }

        // 4. Tao duong cong noi giua cac diem do loi (spline curve)
        curvePath.reset()
        curveFillPath.reset()

        if (bandPointsY.size != bandGains.size) {
            bandPointsY = FloatArray(bandGains.size)
        }
        val pointsY = bandPointsY
        for (i in bandGains.indices) {
            // gain = maxGain -> topLimitY; gain = minGain -> bottomLimitY
            val normalized = (bandGains[i] - minGain) / (maxGain - minGain)
            pointsY[i] = bottomLimitY - (normalized * availableHeight)
        }

        curvePath.moveTo(bandCentersX[0], pointsY[0])
        curveFillPath.moveTo(bandCentersX[0], centerY)
        curveFillPath.lineTo(bandCentersX[0], pointsY[0])

        for (i in 1 until bandGains.size) {
            val prevX = bandCentersX[i - 1]
            val prevY = pointsY[i - 1]
            val curX = bandCentersX[i]
            val curY = pointsY[i]

            val controlX1 = prevX + (curX - prevX) / 2f
            val controlY1 = prevY
            val controlX2 = prevX + (curX - prevX) / 2f
            val controlY2 = curY

            curvePath.cubicTo(controlX1, controlY1, controlX2, controlY2, curX, curY)
            curveFillPath.cubicTo(controlX1, controlY1, controlX2, controlY2, curX, curY)
        }

        curveFillPath.lineTo(bandCentersX.last(), centerY)
        curveFillPath.close()

        canvas.drawPath(curveFillPath, curveFillPaint)
        canvas.drawPath(curvePath, curvePaint)

        // 5. Ve nut dieu khien (thumb), nhan tan so va gia tri dB cho tung band
        val thumbRadius = dpToPx(7f)
        val selectedRadius = dpToPx(9.5f)
        val freqLabelY = height - paddingBottom - dpToPx(22f)
        val valueLabelY = height - paddingBottom - dpToPx(6f)
        val edgeMargin = dpToPx(4f)

        for (i in bandGains.indices) {
            val cx = bandCentersX[i]
            val cy = pointsY[i]
            val isCurrentSelected = (i == selectedBand && isDragging)

            val currentRadius = if (isCurrentSelected) selectedRadius else thumbRadius

            // Ve thumb
            canvas.drawCircle(cx, cy, currentRadius, thumbPaint)
            canvas.drawCircle(cx, cy, currentRadius, thumbBorderPaint)

            // Hang 1: nhan tan so duoi chan
            canvas.drawText(bandLabels.getOrElse(i) { "" }, cx, freqLabelY, textPaint)

            // Hang 2: gia tri dB thuong truc cua tung dai
            valueTextPaint.color = if (isEnabled && (isCurrentSelected || abs(bandGains[i]) >= 0.05f)) {
                colorPrimary
            } else {
                colorSecondary
            }
            canvas.drawText(formatGainValue(bandGains[i], includeUnit = false), cx, valueLabelY, valueTextPaint)

            // Neu dang keo band nay, hien thi badge gia tri dB phia tren va kep bien ngang
            if (isCurrentSelected && isEnabled) {
                val text = formatGainValue(bandGains[i], includeUnit = true)
                val halfW = valueBadgePaint.measureText(text) / 2f
                val badgeX = cx.coerceIn(halfW + edgeMargin, (width - halfW - edgeMargin).coerceAtLeast(halfW + edgeMargin))
                val badgeY = (cy - dpToPx(14f)).coerceAtLeast(dpToPx(16f))
                canvas.drawText(text, badgeX, badgeY, valueBadgePaint)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) {
            finishDragging(notifyListener = false)
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val pointerId = event.getPointerId(0)
                val band = findClosestBand(event.x)
                if (band != -1) {
                    activePointerId = pointerId
                    selectedBand = band
                    isDragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    updateGainFromY(band, event.y)
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (isDragging && selectedBand != -1) {
                    val pointerIndex = event.findPointerIndex(activePointerId)
                    if (pointerIndex < 0) return true
                    val touchX = event.getX(pointerIndex)
                    val touchY = event.getY(pointerIndex)
                    // Cho phep keo ngang chuyen dai tan linh hoat theo dung pointer dang giu
                    val band = findClosestBand(touchX)
                    if (band != -1) {
                        selectedBand = band
                    }
                    updateGainFromY(selectedBand, touchY)
                    return true
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (isDragging) {
                    val actionIndex = event.actionIndex
                    val liftedId = event.getPointerId(actionIndex)
                    if (liftedId == activePointerId) {
                        val successorIndex = (0 until event.pointerCount).firstOrNull { it != actionIndex }
                        if (successorIndex != null) {
                            activePointerId = event.getPointerId(successorIndex)
                            val band = findClosestBand(event.getX(successorIndex))
                            if (band != -1) {
                                selectedBand = band
                            }
                            updateGainFromY(selectedBand, event.getY(successorIndex))
                        } else {
                            finishDragging(notifyListener = true)
                        }
                    }
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isDragging) {
                    finishDragging(notifyListener = true)
                    return true
                }
                activePointerId = MotionEvent.INVALID_POINTER_ID
            }
        }
        return super.onTouchEvent(event)
    }

    private fun finishDragging(notifyListener: Boolean) {
        if (!isDragging && activePointerId == MotionEvent.INVALID_POINTER_ID) return
        val wasDragging = isDragging
        isDragging = false
        selectedBand = -1
        activePointerId = MotionEvent.INVALID_POINTER_ID
        parent?.requestDisallowInterceptTouchEvent(false)
        if (wasDragging) {
            invalidate()
            if (notifyListener) {
                onGainsCommittedListener?.invoke(bandGains.clone())
            }
        }
    }

    private fun findClosestBand(touchX: Float): Int {
        var closest = -1
        var minDistance = Float.MAX_VALUE
        val maxTouchTolerance = dpToPx(36f)

        for (i in bandCentersX.indices) {
            val dist = abs(touchX - bandCentersX[i])
            if (dist < minDistance && dist <= maxTouchTolerance) {
                minDistance = dist
                closest = i
            }
        }
        return closest
    }

    private fun updateGainFromY(bandIndex: Int, touchY: Float) {
        val topLimitY = chartTop()
        val bottomLimitY = chartBottom()
        val availableHeight = bottomLimitY - topLimitY
        if (availableHeight <= 0) return

        val normalized = 1.0f - ((touchY - topLimitY) / availableHeight).coerceIn(0f, 1f)
        val rawGain = minGain + (normalized * (maxGain - minGain))

        // Lam tron theo buoc stepDb (0.5 dB cho Dolby DAP, 1.0 dB cho Game EQ)
        val rounded = if (stepDb > 0f) {
            (rawGain / stepDb).roundToInt() * stepDb
        } else {
            rawGain
        }
        val clamped = rounded.coerceIn(minGain, maxGain)

        if (bandGains[bandIndex] != clamped) {
            bandGains[bandIndex] = clamped
            invalidate()
            onGainsChangedListener?.invoke(bandGains.clone())
        }
    }

    private fun dpToPx(dp: Float): Float {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp,
            context.resources.displayMetrics
        )
    }
}
