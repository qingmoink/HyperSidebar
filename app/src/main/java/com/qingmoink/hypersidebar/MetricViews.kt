package com.qingmoink.hypersidebar

import android.animation.Animator
import android.animation.AnimatorSet
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import android.widget.TextView

internal data class MetricTypography(
    val labelSizePx: Float,
    val labelColor: Int,
    val labelTypeface: Typeface?,
    val valueSizePx: Float,
    val valueColor: Int,
    val valueTypeface: Typeface?
)

internal data class MetricViews(
    val root: LinearLayout,
    val label: TextView,
    val value: TextView,
    val bar: SegmentedBar,
    val unit: TextView
)

internal object MetricFactory {
    fun create(
        context: Context,
        labelText: String,
        typography: MetricTypography,
        initialValue: String = "无数据",
        unitText: String = ""
    ): MetricViews {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            // The stock CPU / memory cells bottom-align the small label and
            // the large number. Centering made the GPU / fan labels float up.
            gravity = Gravity.BOTTOM
            isBaselineAligned = false
        }
        val label = TextView(context).apply {
            text = labelText
            setTextSize(TypedValue.COMPLEX_UNIT_PX, typography.labelSizePx)
            setTextColor(typography.labelColor)
            setTypeface(typography.labelTypeface)
            includeFontPadding = false
            maxLines = 1
        }
        val value = TextView(context).apply {
            text = initialValue
            setTextSize(TypedValue.COMPLEX_UNIT_PX, typography.valueSizePx)
            setTextColor(typography.valueColor)
            setTypeface(typography.valueTypeface)
            includeFontPadding = false
            maxLines = 1
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            fontFeatureSettings = "tnum"
            gravity = Gravity.BOTTOM
        }
        val unit = TextView(context).apply {
            text = unitText
            setTextSize(TypedValue.COMPLEX_UNIT_PX, typography.labelSizePx)
            setTextColor(typography.valueColor)
            setTypeface(typography.labelTypeface)
            includeFontPadding = false
            maxLines = 1
            isSingleLine = true
            visibility = if (unitText.isNotEmpty() && initialValue != "无数据") View.VISIBLE else View.GONE
        }
        val bar = SegmentedBar(context)

        top.addView(label, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        top.addView(value, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            marginStart = context.dp(4)
        })
        top.addView(unit, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            marginStart = context.dp(1)
        })
        root.addView(top, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        root.addView(bar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            context.dp(6)
        ).apply {
            topMargin = context.dp(2)
        })
        return MetricViews(root, label, value, bar, unit)
    }
}

/**
 * Matches the stock CPU/memory bar: the unfilled portion is a run of thin
 * vertical ticks, while the filled portion is one continuous orange-red
 * gradient with rounded ends. With no data only the neutral tick strip
 * remains.
 */
internal class SegmentedBar(context: Context) : View(context) {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(52, 255, 255, 255)
    }
    private val bounds = RectF()
    private val fillMatrix = Matrix()

    private var targetFraction = 0f
    private var displayedFraction = 0f
    private var hasData = false
    private var performancePalette = true
    private var animator: ValueAnimator? = null
    private var modeAnimatorSet: AnimatorSet? = null
    private var modeTransitionRunning = false
    private var modeTransitionSeq = 0L
    private var fillShader: LinearGradient? = null
    private var shaderWidth = -1f
    private var shaderPerformance: Boolean? = null
    private var tickBitmap: Bitmap? = null
    private var tickWidthPx = -1
    private var tickHeightPx = -1

    init {
        setWillNotDraw(false)
    }

    fun setMetric(fraction: Float, hasData: Boolean) {
        val newTarget = if (hasData) fraction.coerceIn(0f, 1f) else 0f
        if (modeTransitionRunning) {
            // The host's normal update is also ignored while its mode-switch
            // AnimatorSet is running.
            this.hasData = hasData
            this.targetFraction = newTarget
            return
        }
        if (this.targetFraction == newTarget && this.hasData == hasData) return
        val start = displayedFraction
        this.hasData = hasData
        this.targetFraction = newTarget
        animator?.cancel()
        animator = null
        if (kotlin.math.abs(start - newTarget) < 0.0005f) {
            displayedFraction = newTarget
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(start, newTarget).apply {
            // Same duration and easing as the stock PerformanceUsageBarView.
            duration = 450L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                displayedFraction = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    /**
     * Balanced mode uses the stock blue-to-cyan gradient; performance mode
     * uses the orange-red gradient. The host's CPU/memory bars switch with
     * the selected mode button, and the GPU/fan bars follow the same palette.
     */
    fun setPerformanceMode(performance: Boolean) {
        if (performancePalette == performance) return
        performancePalette = performance
        fillShader = null
        invalidate()
    }

    /**
     * Stock PerformanceUsageBarView mode-switch animation:
     * 200ms decelerate to 0, a 200ms delay, 250ms Overshoot(0.8) to
     * min(target * 1.05, 100) (or target + 5 when already at the top), then
     * 150ms linear settle. The palette swaps when the first 200ms phase ends.
     */
    fun animateModeChange(performance: Boolean) {
        val current = displayedFraction * 100f
        val target = targetFraction * 100f
        var overshootTarget = minOf(target * 1.05f, 100f)
        if (overshootTarget == target && target < 100f) {
            overshootTarget = minOf(target + 5f, 100f)
        }

        val seq = ++modeTransitionSeq
        animator?.cancel()
        animator = null
        modeAnimatorSet?.cancel()
        modeTransitionRunning = true

        val fadeOut = ValueAnimator.ofFloat(current, 0f).apply {
            duration = 200L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                displayedFraction = (it.animatedValue as Float) / 100f
                invalidate()
            }
            addListener(object : Animator.AnimatorListener {
                override fun onAnimationStart(animator: Animator) = Unit
                override fun onAnimationCancel(animator: Animator) = Unit
                override fun onAnimationRepeat(animator: Animator) = Unit
                override fun onAnimationEnd(animator: Animator) {
                    if (seq == modeTransitionSeq) setPerformanceMode(performance)
                }
            })
        }
        val popUp = ValueAnimator.ofFloat(0f, overshootTarget).apply {
            duration = 250L
            interpolator = OvershootInterpolator(0.8f)
            startDelay = 200L
            addUpdateListener {
                displayedFraction = (it.animatedValue as Float) / 100f
                invalidate()
            }
        }
        val settle = ValueAnimator.ofFloat(overshootTarget, target).apply {
            duration = 150L
            interpolator = LinearInterpolator()
            addUpdateListener {
                displayedFraction = (it.animatedValue as Float) / 100f
                invalidate()
            }
        }

        val finalFraction = targetFraction
        val set = AnimatorSet()
        if (overshootTarget == target) {
            set.playSequentially(fadeOut, popUp)
        } else {
            set.playSequentially(fadeOut, popUp, settle)
        }
        set.addListener(object : Animator.AnimatorListener {
            override fun onAnimationStart(animator: Animator) = Unit
            override fun onAnimationCancel(animator: Animator) = Unit
            override fun onAnimationRepeat(animator: Animator) = Unit
            override fun onAnimationEnd(animator: Animator) {
                if (seq == modeTransitionSeq) {
                    modeTransitionRunning = false
                    modeAnimatorSet = null
                    displayedFraction = finalFraction
                    invalidate()
                }
            }
        })
        modeAnimatorSet = set
        set.start()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0) {
            fillShader = null
        }
        rebuildTickBitmap(w, h)
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        modeAnimatorSet?.cancel()
        modeAnimatorSet = null
        modeTransitionRunning = false
        modeTransitionSeq++
        super.onDetachedFromWindow()
    }

    private fun ensureShader(width: Float) {
        if (fillShader != null && shaderWidth == width && shaderPerformance == performancePalette) {
            return
        }
        // Exact colours used by the stock PerformanceUsageBarView.
        val start = if (performancePalette) "#D30000" else "#3482FF"
        val end = if (performancePalette) "#F54900" else "#00E1FF"
        fillShader = LinearGradient(
            0f, 0f, width, 0f,
            Color.parseColor(start),
            Color.parseColor(end),
            Shader.TileMode.CLAMP
        )
        shaderWidth = width
        shaderPerformance = performancePalette
    }

    private fun rebuildTickBitmap(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        if (tickBitmap != null && tickWidthPx == w && tickHeightPx == h) return
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // The stock bar draws only the filled rectangle; its tick strip is a
        // static background. Cache the same strip once instead of rebuilding
        // dozens of tick rectangles on every animation frame.
        val tickW = (h * 0.14f).coerceAtLeast(1f)
        val tickGap = (h * 0.15f).coerceAtLeast(1f)
        val tickCorner = tickW * 0.25f
        val count = ((w + tickGap) / (tickW + tickGap)).toInt().coerceIn(1, 128)
        val gap = if (count > 1) {
            (w - count * tickW) / (count - 1)
        } else {
            0f
        }
        var x = 0f
        for (i in 0 until count) {
            bounds.set(x, 0f, x + tickW, h.toFloat())
            canvas.drawRoundRect(bounds, tickCorner, tickCorner, trackPaint)
            x += tickW + gap
        }
        tickBitmap = bitmap
        tickWidthPx = w
        tickHeightPx = h
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        tickBitmap?.let { canvas.drawBitmap(it, 0f, 0f, null) }

        // Filled part: one continuous gradient with only a tiny corner radius.
        // The stock CPU/memory fill is effectively rectangular, not a capsule.
        val fillWidth = w * displayedFraction.coerceIn(0f, 1f)
        if (fillWidth > 0f) {
            ensureShader(w)
            val shader = fillShader ?: return
            // CPU / memory scale the gradient over the filled segment, not
            // over the whole track. Compress the cached shader to fillWidth.
            fillMatrix.reset()
            fillMatrix.setScale(fillWidth / w, 1f)
            shader.setLocalMatrix(fillMatrix)
            fillPaint.shader = shader
            bounds.set(0f, 0f, fillWidth, h)
            // The stock bar draws a plain filled rectangle over the static
            // tick strip, with no per-frame tick rebuild.
            canvas.drawRect(bounds, fillPaint)
        }
    }
}

internal fun Context.dp(value: Int): Int =
    (value * resources.displayMetrics.density + 0.5f).toInt()
