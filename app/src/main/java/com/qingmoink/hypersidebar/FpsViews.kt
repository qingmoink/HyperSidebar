package com.qingmoink.hypersidebar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.ceil

/**
 * The new FPS block:
 *
 *   ┌──────────────────────────────────────────┐
 *   │ 帧率 120 FPS   ┌──────────────────────┐  │
 *   │                 │  1min FPS history    │  │
 *   │                 └──────────────────────┘  │
 *   └──────────────────────────────────────────┘
 *
 * The outer rounded card replaces the stock circular FPS gauge. The native
 * tv_fps TextView is moved into this card so the host keeps updating the
 * number without any extra polling.
 */
internal class FpsCardView(
    context: Context,
    typography: MetricTypography,
    nativeFps: TextView?
) : LinearLayout(context) {
    val chart: FpsChartView = FpsChartView(context)
    val numberView: TextView
    private val density = context.resources.displayMetrics.density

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
        left.addView(label)
        left.addView(number)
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

    private fun dp(value: Int): Int =
        (value * density + 0.5f).toInt()

    private fun withAlpha(color: Int, alpha: Float): Int {
        val a = (Color.alpha(color) * alpha).toInt().coerceIn(0, 255)
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
    }
}

/**
 * A compact 1-minute rolling FPS chart. Samples are pushed once per second by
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
    private var samples: List<Float> = emptyList()
    private var performancePalette = true
    private val box = RectF()
    private val path = Path()
    private val areaPath = Path()

    init {
        setWillNotDraw(false)
    }

    fun setSamples(values: List<Float>) {
        samples = values.toList()
        invalidate()
    }

    fun setPerformanceMode(performance: Boolean) {
        if (performancePalette == performance) return
        performancePalette = performance
        updateAreaShader()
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

        var maxFps = 0f
        for (sample in samples) {
            if (sample > maxFps) maxFps = sample
        }
        val scale = (ceil(maxOf(60f, maxFps) / 30.0) * 30.0).toFloat()

        // 1/3 and 2/3 grid lines, plus the top/bottom bounds.
        for (i in 1..2) {
            val y = top + (bottom - top) * i / 3f
            canvas.drawLine(left, y, right, y, gridPaint)
        }
        canvas.drawLine(left, top, right, top, gridPaint)
        canvas.drawLine(left, bottom, right, bottom, gridPaint)

        if (samples.isNotEmpty()) {
            val step = (right - left) / 59f
            val count = samples.size
            val startX = right - (count - 1) * step
            path.reset()
            areaPath.reset()
            for (i in 0 until count) {
                val x = startX + i * step
                val ratio = (samples[i] / scale).coerceIn(0f, 1f)
                val y = bottom - ratio * (bottom - top)
                if (i == 0) {
                    path.moveTo(x, y)
                    areaPath.moveTo(x, bottom)
                    areaPath.lineTo(x, y)
                } else {
                    path.lineTo(x, y)
                    areaPath.lineTo(x, y)
                }
            }
            areaPath.lineTo(right, bottom)
            areaPath.lineTo(startX, bottom)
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
            val lastY = bottom - (samples.last() / scale).coerceIn(0f, 1f) * (bottom - top)
            canvas.drawCircle(right, lastY, 2.2f * density, linePaint)
            canvas.restoreToCount(save)
        }

        // Small scale labels make the chart readable at a glance.
        val text = axisPaint.textSize
        canvas.drawText("${scale.toInt()}", 6f * density, top + text, axisPaint)
        canvas.drawText("${(scale / 2f).toInt()}", 6f * density, (top + bottom) / 2f + text / 2f, axisPaint)
        canvas.drawText("0", 6f * density, bottom, axisPaint)
        canvas.drawText("1min", right, top + labelPaint.textSize, labelPaint)
    }
}
