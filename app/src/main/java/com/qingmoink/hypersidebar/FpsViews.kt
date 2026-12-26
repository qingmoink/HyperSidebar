package com.qingmoink.hypersidebar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.ceil
import kotlin.math.roundToInt

internal data class ChartSample(val value: Float, val atMs: Long)

/**
 * The top 1-minute curve card:
 *
 *   ┌──────────────────────────────────────────┐
 *   │ 帧率 120 FPS   ┌──────────────────────┐  │
 *   │                 │  1min rolling chart  │  │
 *   │                 └──────────────────────┘  │
 *   └──────────────────────────────────────────┘
 *
 * Keeps the native tv_fps TextView attached in place so the host continues
 * updating FPS without interruption, while allowing the user to switch the
 * displayed metric and 1-minute curve to SoC temp, battery temp, charging
 * power, fan RPM, or network Ping.
 */
internal class FpsCardView(
    context: Context,
    typography: MetricTypography,
    nativeFps: TextView?
) : LinearLayout(context) {
    val chart: FpsChartView = FpsChartView(context)
    val numberView: TextView
    private val labelView: TextView
    private val customNumberView: TextView
    private val suffixView: TextView
    private val density = context.resources.displayMetrics.density
    private var currentMode: ChartMetric = ChartMetric.FPS
    private val origValueColor = typography.valueColor
    private val origLabelTypeface = typography.labelTypeface
    private val origValueTypeface = typography.valueTypeface

    init {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), dp(8), dp(10), dp(8))
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(Color.argb(22, 255, 255, 255))
            setStroke(dp(1), Color.argb(40, 255, 255, 255))
        }

        val left = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val label = TextView(context).apply {
            text = "帧率"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(withAlpha(typography.valueColor, 0.82f))
            setTypeface(typography.labelTypeface)
            includeFontPadding = false
            maxLines = 1
        }
        labelView = label

        val number = nativeFps ?: TextView(context).apply {
            text = "—"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 32f)
            setTextColor(typography.valueColor)
            setTypeface(typography.valueTypeface)
            includeFontPadding = false
            maxLines = 1
        }
        (number.parent as? ViewGroup)?.removeView(number)
        number.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 32f)
            setTextColor(typography.valueColor)
            setTypeface(typography.valueTypeface)
            includeFontPadding = false
            maxLines = 1
            isSingleLine = true
            ellipsize = null
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(4)
            }
        }
        numberView = number

        customNumberView = TextView(context).apply {
            text = "—"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            setTextColor(typography.valueColor)
            setTypeface(typography.valueTypeface)
            includeFontPadding = false
            maxLines = 1
            isSingleLine = true
            fontFeatureSettings = "tnum"
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(4)
            }
        }

        val suffix = TextView(context).apply {
            text = "FPS"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(withAlpha(typography.valueColor, 0.82f))
            setTypeface(typography.labelTypeface)
            includeFontPadding = false
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(3)
            }
        }
        suffixView = suffix

        left.addView(label)
        left.addView(number)
        left.addView(customNumberView)
        left.addView(suffix)

        addView(
            left,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        )
        addView(
            chart,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                marginStart = dp(8)
            }
        )
    }

    fun setMode(mode: ChartMetric) {
        currentMode = mode
        labelView.text = when (mode) {
            ChartMetric.FPS -> "帧率"
            ChartMetric.SOC_TEMP -> "SoC"
            ChartMetric.BATTERY_TEMP -> "电池"
            ChartMetric.CHARGE_POWER -> "功率"
            ChartMetric.FAN_RPM -> "风扇"
            ChartMetric.PING -> "Ping"
        }
        suffixView.text = when (mode) {
            ChartMetric.FPS -> "FPS"
            ChartMetric.SOC_TEMP, ChartMetric.BATTERY_TEMP -> "°C"
            ChartMetric.CHARGE_POWER -> "W"
            ChartMetric.FAN_RPM -> "RPM"
            ChartMetric.PING -> "ms"
        }
        val isFps = mode == ChartMetric.FPS
        numberView.visibility = if (isFps) View.VISIBLE else View.GONE
        customNumberView.visibility = if (isFps) View.GONE else View.VISIBLE
        if (isFps) {
            suffixView.visibility = View.VISIBLE
        } else {
            setCustomValue(null)
        }
        chart.setMode(mode)
    }

    fun setCustomValue(text: String?) {
        if (currentMode == ChartMetric.FPS) return
        if (text == null) {
            customNumberView.text = "—"
            customNumberView.alpha = 0.55f
            customNumberView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            suffixView.visibility = View.GONE
        } else {
            customNumberView.text = text
            customNumberView.alpha = 1f
            val sp = when {
                text.length >= 5 -> 21f
                text.length >= 4 -> 26f
                else -> 30f
            }
            customNumberView.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            suffixView.visibility = View.VISIBLE
        }
    }

    fun applyAppearance(palette: SidebarPalette?, typeface: Typeface?) {
        val labelTf = typeface?.let { Typeface.create(it, origLabelTypeface?.style ?: Typeface.NORMAL) }
            ?: origLabelTypeface
        val valueTf = typeface?.let { Typeface.create(it, origValueTypeface?.style ?: Typeface.BOLD) }
            ?: origValueTypeface
        labelView.typeface = labelTf
        suffixView.typeface = labelTf
        numberView.typeface = valueTf
        customNumberView.typeface = valueTf

        if (palette != null) {
            labelView.setTextColor(palette.secondaryText)
            suffixView.setTextColor(palette.secondaryText)
            numberView.setTextColor(palette.primaryText)
            customNumberView.setTextColor(palette.primaryText)
            val shadowR = if (palette.needsContrastShadow) 3.5f else 0f
            val shadowC = if (palette.needsContrastShadow) palette.shadowColor else Color.TRANSPARENT
            labelView.setShadowLayer(shadowR, 0f, 1f, shadowC)
            suffixView.setShadowLayer(shadowR, 0f, 1f, shadowC)
            numberView.setShadowLayer(shadowR, 0f, 1f, shadowC)
            customNumberView.setShadowLayer(shadowR, 0f, 1f, shadowC)
            (background as? GradientDrawable)?.apply {
                setColor(palette.cardOverlayBg)
                setStroke(dp(1), palette.cardBorder)
            }
        } else {
            labelView.setTextColor(withAlpha(origValueColor, 0.82f))
            suffixView.setTextColor(withAlpha(origValueColor, 0.82f))
            numberView.setTextColor(origValueColor)
            customNumberView.setTextColor(origValueColor)
            labelView.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
            suffixView.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
            numberView.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
            customNumberView.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
            (background as? GradientDrawable)?.apply {
                setColor(Color.argb(22, 255, 255, 255))
                setStroke(dp(1), Color.argb(40, 255, 255, 255))
            }
        }
        chart.applyAppearance(palette, typeface)
    }

    private fun dp(value: Int): Int =
        (value * density + 0.5f).toInt()

    private fun withAlpha(color: Int, alpha: Float): Int {
        val a = (Color.alpha(color) * alpha).toInt().coerceIn(0, 255)
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
    }
}

/**
 * A compact 1-minute rolling chart. Samples are pushed once per second by
 * PanelTheme; the latest sample is anchored to the right edge.
 */
internal class FpsChartView(context: Context) : View(context) {
    private val density = context.resources.displayMetrics.density
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(64, 0, 0, 0)
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(44, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(18, 255, 255, 255)
        strokeWidth = 1f * density
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EF4A0E")
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val areaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(125, 255, 255, 255)
        textAlign = Paint.Align.RIGHT
        textSize = 9.5f * density
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(145, 255, 255, 255)
        textAlign = Paint.Align.LEFT
        textSize = 9f * density
    }
    private var samples: List<ChartSample> = emptyList()
    private var performancePalette = true
    private var mode: ChartMetric = ChartMetric.FPS
    private val box = RectF()
    private val path = Path()
    private val areaPath = Path()

    init {
        setWillNotDraw(false)
    }

    fun setMode(newMode: ChartMetric) {
        if (mode == newMode) return
        mode = newMode
        invalidate()
    }

    fun setSamples(values: List<ChartSample>) {
        samples = values.toList()
        invalidate()
    }

    fun setPerformanceMode(performance: Boolean) {
        if (performancePalette == performance) return
        performancePalette = performance
        updateAreaShader()
        invalidate()
    }

    fun applyAppearance(palette: SidebarPalette?, typeface: Typeface?) {
        val tf = typeface ?: Typeface.DEFAULT
        labelPaint.typeface = tf
        axisPaint.typeface = tf
        if (palette != null) {
            backgroundPaint.color = if (palette.isLightBackground) {
                Color.argb(72, 255, 255, 255)
            } else {
                Color.argb(74, 0, 0, 0)
            }
            borderPaint.color = palette.cardBorder
            gridPaint.color = if (palette.isLightBackground) {
                Color.argb(28, 0, 0, 0)
            } else {
                Color.argb(20, 255, 255, 255)
            }
            labelPaint.color = palette.secondaryText
            axisPaint.color = palette.secondaryText
        } else {
            backgroundPaint.color = Color.argb(64, 0, 0, 0)
            borderPaint.color = Color.argb(44, 255, 255, 255)
            gridPaint.color = Color.argb(18, 255, 255, 255)
            labelPaint.color = Color.argb(125, 255, 255, 255)
            axisPaint.color = Color.argb(145, 255, 255, 255)
        }
        invalidate()
    }

    private fun modeStartColor(): Int =
        if (performancePalette) Color.parseColor("#D30000") else Color.parseColor("#3482FF")

    private fun modeEndColor(): Int =
        if (performancePalette) Color.parseColor("#F54900") else Color.parseColor("#00E1FF")

    private fun updateAreaShader() {
        if (height <= 0) return
        val end = modeEndColor()
        areaPaint.shader = android.graphics.LinearGradient(
            0f, 0f, 0f, height.toFloat(),
            Color.argb(72, Color.red(end), Color.green(end), Color.blue(end)),
            Color.argb(0, Color.red(end), Color.green(end), Color.blue(end)),
            android.graphics.Shader.TileMode.CLAMP
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateAreaShader()
    }

    private fun computeScale(): Pair<Float, Float> {
        var maxSample = Float.NEGATIVE_INFINITY
        var minSample = Float.POSITIVE_INFINITY
        for (sample in samples) {
            val v = sample.value
            if (v > maxSample) maxSample = v
            if (v < minSample) minSample = v
        }
        val safeMax = if (maxSample.isFinite()) maxSample else 0f
        val safeMin = if (minSample.isFinite()) minSample else 0f
        return when (mode) {
            ChartMetric.FPS -> {
                val max = (ceil(maxOf(60f, safeMax) / 30.0) * 30.0).toFloat()
                0f to max
            }
            ChartMetric.SOC_TEMP -> {
                val max = (ceil(maxOf(70f, safeMax) / 10.0) * 10.0).toFloat()
                20f to max
            }
            ChartMetric.BATTERY_TEMP -> {
                val max = (ceil(maxOf(50f, safeMax) / 10.0) * 10.0).toFloat()
                20f to max
            }
            ChartMetric.CHARGE_POWER -> {
                val hasNeg = safeMin < -0.05f
                val hasPos = safeMax > 0.05f
                when {
                    hasNeg && hasPos -> {
                        val min = -(ceil(maxOf(5f, -safeMin) / 5.0) * 5.0).toFloat()
                        val max = (ceil(maxOf(10f, safeMax) / 10.0) * 10.0).toFloat()
                        min to max
                    }
                    hasNeg -> {
                        val min = -(ceil(maxOf(10f, -safeMin) / 5.0) * 5.0).toFloat()
                        min to 0f
                    }
                    else -> {
                        val max = (ceil(maxOf(20f, safeMax) / 10.0) * 10.0).toFloat()
                        0f to max
                    }
                }
            }
            ChartMetric.FAN_RPM -> {
                val max = (ceil(maxOf(6000f, safeMax) / 5000.0) * 5000.0).toFloat()
                0f to max
            }
            ChartMetric.PING -> {
                val max = (ceil(maxOf(100f, safeMax) / 50.0) * 50.0).toFloat()
                0f to max
            }
        }
    }

    private fun formatAxisValue(value: Float): String {
        return if (mode == ChartMetric.FAN_RPM && value >= 1000f) {
            val k = value / 1000f
            val rounded = (k * 10f).roundToInt() / 10f
            if (rounded == rounded.toInt().toFloat()) {
                "${rounded.toInt()}k"
            } else {
                "${rounded}k"
            }
        } else {
            "${value.roundToInt()}"
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 1f || h <= 1f) return

        val radius = 9f * density
        box.set(0.5f * density, 0.5f * density, w - 0.5f * density, h - 0.5f * density)
        canvas.drawRoundRect(box, radius, radius, backgroundPaint)
        canvas.drawRoundRect(box, radius, radius, borderPaint)

        val left = 31f * density
        val right = w - 8f * density
        val top = 7f * density
        val bottom = h - 8f * density
        if (right <= left || bottom <= top) return

        val (minScale, maxScale) = computeScale()
        val span = (maxScale - minScale).coerceAtLeast(1f)

        // 1/3 and 2/3 grid lines, plus the top/bottom bounds.
        for (i in 1..2) {
            val y = top + (bottom - top) * i / 3f
            canvas.drawLine(left, y, right, y, gridPaint)
        }
        canvas.drawLine(left, top, right, top, gridPaint)
        canvas.drawLine(left, bottom, right, bottom, gridPaint)
        if (minScale < 0f && maxScale > 0f) {
            val zeroY = bottom - ((0f - minScale) / span) * (bottom - top)
            canvas.drawLine(left, zeroY, right, zeroY, borderPaint)
        }

        if (samples.isNotEmpty()) {
            val count = samples.size
            val windowEnd = samples.last().atMs
            val windowStart = windowEnd - CHART_WINDOW_MS
            val plotWidth = right - left
            val windowSpan = CHART_WINDOW_MS.toFloat()
            path.reset()
            areaPath.reset()
            var firstX = right
            var lastX = right
            var lastY = bottom
            for (i in 0 until count) {
                val sample = samples[i]
                val x = if (count == 1) {
                    right
                } else {
                    left + ((sample.atMs - windowStart).toFloat() / windowSpan) * plotWidth
                }
                val ratio = ((sample.value - minScale) / span).coerceIn(0f, 1f)
                val y = bottom - ratio * (bottom - top)
                if (i == 0) {
                    firstX = x
                    path.moveTo(x, y)
                    areaPath.moveTo(x, bottom)
                    areaPath.lineTo(x, y)
                } else {
                    path.lineTo(x, y)
                    areaPath.lineTo(x, y)
                }
                lastX = x
                lastY = y
            }
            areaPath.lineTo(lastX, bottom)
            areaPath.lineTo(firstX, bottom)
            areaPath.close()
            val save = canvas.save()
            canvas.clipRect(left, top - 1f, right + 1f, bottom + 1f)
            linePaint.shader = android.graphics.LinearGradient(
                left, 0f, right, 0f,
                modeStartColor(),
                modeEndColor(),
                android.graphics.Shader.TileMode.CLAMP
            )
            if (count > 1) {
                canvas.drawPath(areaPath, areaPaint)
                canvas.drawPath(path, linePaint)
            }
            canvas.restoreToCount(save)
            dotPaint.color = modeEndColor()
            canvas.drawCircle(right, lastY, 2.2f * density, dotPaint)
        }

        // Small scale labels make the chart readable at a glance.
        val text = axisPaint.textSize
        val midScale = (minScale + maxScale) / 2f
        canvas.drawText(formatAxisValue(maxScale), 6f * density, top + text, axisPaint)
        canvas.drawText(formatAxisValue(midScale), 6f * density, (top + bottom) / 2f + text / 2f, axisPaint)
        canvas.drawText(formatAxisValue(minScale), 6f * density, bottom, axisPaint)
        canvas.drawText("1min", right, top + labelPaint.textSize, labelPaint)
    }

    companion object {
        private const val CHART_WINDOW_MS = 60_000L
    }
}
