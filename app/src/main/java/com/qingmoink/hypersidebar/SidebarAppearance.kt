package com.qingmoink.hypersidebar

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.Checkable
import android.widget.ImageView
import android.widget.RadioButton
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

internal data class SidebarPalette(
    val primaryText: Int,
    val secondaryText: Int,
    val iconNormal: Int,
    val iconActive: Int,
    val isLightBackground: Boolean,
    val needsContrastShadow: Boolean,
    val shadowColor: Int,
    val cardOverlayBg: Int,
    val cardBorder: Int
)

internal data class SidebarStyleConfig(
    val mode: SidebarStyleMode = SidebarStyleMode.DEFAULT_MODE,
    val videoRealtime: Boolean = true,
    val contrastBoost: Boolean = true,
    val customTextColor: Int = ThemePrefs.DEFAULT_STYLE_TEXT_COLOR,
    val customSubtextColor: Int = ThemePrefs.DEFAULT_STYLE_SUBTEXT_COLOR,
    val customIconColor: Int = ThemePrefs.DEFAULT_STYLE_ICON_COLOR,
    val customAccentColor: Int = ThemePrefs.DEFAULT_STYLE_ACCENT_COLOR,
    val customFontEnabled: Boolean = false,
    val styleRevision: Int = 0
) {
    val isActive: Boolean
        get() = mode != SidebarStyleMode.DEFAULT || customFontEnabled
}

/**
 * Extracts high-contrast dynamic palettes from sidebar background bitmaps or
 * live video frames, caches user-imported custom fonts, and applies/restores
 * typography and icon colors cleanly across both Game Toolbox and Video Toolbox.
 */
internal object SidebarAppearance {
    private const val SAMPLE_SIZE = 28
    private const val VIDEO_POLL_INTERVAL_MS = 520L
    private const val TRANSITION_DURATION_MS = 340L

    // Approximate stock HyperOS frosted panel base (#252525) used to estimate
    // perceived background luminance when background opacity < 100%.
    private const val BASE_GLASS_R = 37f
    private const val BASE_GLASS_G = 37f
    private const val BASE_GLASS_B = 37f

    private data class OrigTextStyle(
        val colors: ColorStateList?,
        val currentColor: Int,
        val typeface: Typeface?,
        val shadowRadius: Float,
        val shadowDx: Float,
        val shadowDy: Float,
        val shadowColor: Int,
        val isSecondaryByDefault: Boolean,
        var appliedColors: ColorStateList? = null,
        var hostStaticAccent: Boolean = false
    )

    private data class OrigImageStyle(
        val tintList: ColorStateList?,
        val tintMode: PorterDuff.Mode?
    )

    private class SessionState(val root: ViewGroup) {
        var currentPalette: SidebarPalette? = null
        var targetPalette: SidebarPalette? = null
        var animator: ValueAnimator? = null
        var videoPollRunnable: Runnable? = null
        var lastIsLight: Boolean? = null
        var panelTheme: PanelTheme? = null
        var lastOpacity: Float = ThemePrefs.DEFAULT_BACKGROUND_OPACITY
        var lastConfig: SidebarStyleConfig = SidebarStyleConfig()
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val origTextStyles = WeakHashMap<TextView, OrigTextStyle>()
    private val origImageStyles = WeakHashMap<ImageView, OrigImageStyle>()
    private val sessions = WeakHashMap<ViewGroup, SessionState>()
    private val argbEvaluator = ArgbEvaluator()

    @Volatile
    private var cachedFontRevision: Int = -1
    @Volatile
    private var cachedTypeface: Typeface? = null

    fun currentCustomTypeface(): Typeface? = cachedTypeface

    fun clearCachedTypeface() {
        cachedFontRevision = -1
        cachedTypeface = null
    }

    /**
     * Loads and caches a custom Typeface from an Xposed remote file descriptor.
     * Safe to call on a background thread.
     */
    fun loadRemoteTypeface(
        context: Context,
        revision: Int,
        openFontPfd: () -> ParcelFileDescriptor?
    ): Typeface? {
        if (cachedFontRevision == revision && cachedTypeface != null) {
            return cachedTypeface
        }
        val pfd = openFontPfd() ?: run {
            cachedFontRevision = revision
            cachedTypeface = null
            return null
        }
        return try {
            val cacheDir = context.cacheDir
            val outFile = File(cacheDir, "hypersidebar_font_$revision.ttf")
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                FileOutputStream(outFile).use { output ->
                    val buf = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > ThemePrefs.MAX_FONT_BYTES) {
                            throw IllegalArgumentException("Font exceeds size limit")
                        }
                        output.write(buf, 0, read)
                    }
                }
            }
            cacheDir.listFiles()?.forEach { f ->
                if (f.name.startsWith("hypersidebar_font_") && f.name != outFile.name) {
                    runCatching { f.delete() }
                }
            }
            val tf = Typeface.createFromFile(outFile)
            cachedFontRevision = revision
            cachedTypeface = tf
            tf
        } catch (t: Throwable) {
            Log.w(ThemeEntry.TAG, "failed to load custom sidebar font", t)
            cachedFontRevision = revision
            cachedTypeface = null
            null
        }
    }

    fun buildCustomPalette(config: SidebarStyleConfig): SidebarPalette {
        val lum = relativeLuminance(config.customTextColor)
        val isDarkText = lum < 0.45f
        return SidebarPalette(
            primaryText = config.customTextColor,
            secondaryText = config.customSubtextColor,
            iconNormal = config.customIconColor,
            iconActive = config.customAccentColor,
            isLightBackground = isDarkText,
            needsContrastShadow = config.contrastBoost,
            shadowColor = if (isDarkText) Color.argb(128, 255, 255, 255) else Color.argb(150, 0, 0, 0),
            cardOverlayBg = if (isDarkText) Color.argb(64, 255, 255, 255) else Color.argb(64, 0, 0, 0),
            cardBorder = if (isDarkText) Color.argb(56, 0, 0, 0) else Color.argb(52, 255, 255, 255)
        )
    }

    /**
     * Analyzes [bitmap] composited at [opacity] over the stock dark frosted glass
     * base and produces a WCAG-readable [SidebarPalette] with an accent hue pulled
     * from the image's dominant chromatic tones.
     */
    fun extractDynamicPalette(
        bitmap: Bitmap,
        opacity: Float,
        contrastBoost: Boolean = true,
        previousIsLight: Boolean? = null
    ): SidebarPalette {
        val alpha = opacity.coerceIn(0f, 1f)
        val invAlpha = 1f - alpha
        val sample = if (bitmap.width > SAMPLE_SIZE || bitmap.height > SAMPLE_SIZE) {
            runCatching {
                Bitmap.createScaledBitmap(bitmap, SAMPLE_SIZE, SAMPLE_SIZE, true)
            }.getOrNull() ?: bitmap
        } else {
            bitmap
        }
        val shouldRecycle = sample !== bitmap
        val w = sample.width.coerceAtLeast(1)
        val h = sample.height.coerceAtLeast(1)
        val pixels = IntArray(w * h)
        try {
            sample.getPixels(pixels, 0, w, 0, 0, w, h)
        } finally {
            if (shouldRecycle) sample.recycle()
        }

        var sumY = 0.0
        var sumY2 = 0.0
        val hueBuckets = FloatArray(12)
        val hueSum = FloatArray(12)
        val satSum = FloatArray(12)
        val hsv = FloatArray(3)
        var count = 0

        for (px in pixels) {
            val r = Color.red(px) * alpha + BASE_GLASS_R * invAlpha
            val g = Color.green(px) * alpha + BASE_GLASS_G * invAlpha
            val b = Color.blue(px) * alpha + BASE_GLASS_B * invAlpha
            val y = (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0
            sumY += y
            sumY2 += y * y
            count++

            Color.RGBToHSV(r.toInt().coerceIn(0, 255), g.toInt().coerceIn(0, 255), b.toInt().coerceIn(0, 255), hsv)
            val s = hsv[1]
            val v = hsv[2]
            if (s >= 0.22f && v in 0.18f..0.96f) {
                val bucket = ((hsv[0] / 30f).toInt()).coerceIn(0, 11)
                val weight = s * (1f - abs(v - 0.58f))
                hueBuckets[bucket] += weight
                hueSum[bucket] += hsv[0] * weight
                satSum[bucket] += s * weight
            }
        }

        val meanY = if (count > 0) (sumY / count).toFloat() else 0.15f
        val variance = if (count > 0) max(0.0, (sumY2 / count) - (meanY * meanY)) else 0.0
        val stdDevY = sqrt(variance).toFloat()

        val isLight = when (previousIsLight) {
            true -> meanY >= 0.45f
            false -> meanY > 0.59f
            null -> meanY >= 0.52f
        }

        var bestBucket = -1
        var bestWeight = 0f
        for (i in hueBuckets.indices) {
            if (hueBuckets[i] > bestWeight) {
                bestWeight = hueBuckets[i]
                bestBucket = i
            }
        }
        val hasDominantHue = bestBucket >= 0 && bestWeight >= (count * 0.015f)
        val accentHue = if (hasDominantHue) {
            (hueSum[bestBucket] / bestWeight).coerceIn(0f, 360f)
        } else {
            214f // Clean HyperOS blue fallback for monochrome / neutral backgrounds
        }
        val avgSat = if (hasDominantHue) {
            (satSum[bestBucket] / bestWeight).coerceIn(0.45f, 0.92f)
        } else {
            0.78f
        }

        val accentColor = if (isLight) {
            hslToColor(accentHue, avgSat.coerceIn(0.62f, 0.92f), 0.40f)
        } else {
            hslToColor(accentHue, avgSat.coerceIn(0.58f, 0.88f), 0.66f)
        }

        val needsShadow = contrastBoost && (stdDevY >= 0.15f || meanY in 0.34f..0.68f)

        return if (isLight) {
            SidebarPalette(
                primaryText = Color.argb(238, 18, 21, 28),
                secondaryText = Color.argb(188, 36, 42, 54),
                iconNormal = Color.argb(232, 22, 26, 34),
                iconActive = accentColor,
                isLightBackground = true,
                needsContrastShadow = needsShadow,
                shadowColor = Color.argb(136, 255, 255, 255),
                cardOverlayBg = Color.argb(72, 255, 255, 255),
                cardBorder = Color.argb(56, 0, 0, 0)
            )
        } else {
            SidebarPalette(
                primaryText = Color.argb(248, 255, 255, 255),
                secondaryText = Color.argb(192, 238, 242, 248),
                iconNormal = Color.argb(242, 255, 255, 255),
                iconActive = accentColor,
                isLightBackground = false,
                needsContrastShadow = needsShadow,
                shadowColor = Color.argb(160, 0, 0, 0),
                cardOverlayBg = Color.argb(72, 0, 0, 0),
                cardBorder = Color.argb(52, 255, 255, 255)
            )
        }
    }

    fun registerPanelTheme(root: ViewGroup, panelTheme: PanelTheme) {
        val state = sessions.getOrPut(root) { SessionState(root) }
        state.panelTheme = panelTheme
        val palette = state.currentPalette
        val tf = if (state.lastConfig.customFontEnabled) cachedTypeface else null
        if (palette != null || tf != null) {
            panelTheme.applyExternalAppearance(palette, tf)
        }
    }

    /**
     * Applies [config] to [root]'s full sidebar container. Pass [sourceBitmap]
     * when a custom image or video poster is active so DYNAMIC mode can extract
     * a palette immediately; if [isVideo] is true and [config.videoRealtime] is
     * enabled, starts lightweight periodic sampling while attached.
     */
    fun apply(
        root: ViewGroup,
        config: SidebarStyleConfig,
        sourceBitmap: Bitmap? = null,
        opacity: Float = ThemePrefs.DEFAULT_BACKGROUND_OPACITY,
        isVideo: Boolean = false
    ) {
        val state = sessions.getOrPut(root) { SessionState(root) }
        state.lastConfig = config
        state.lastOpacity = opacity
        stopVideoPolling(state)

        val typeface = if (config.customFontEnabled) cachedTypeface else null
        val targetPalette: SidebarPalette? = when (config.mode) {
            SidebarStyleMode.DEFAULT -> null
            SidebarStyleMode.CUSTOM -> buildCustomPalette(config)
            SidebarStyleMode.DYNAMIC -> {
                if (sourceBitmap != null && !sourceBitmap.isRecycled) {
                    extractDynamicPalette(
                        bitmap = sourceBitmap,
                        opacity = opacity,
                        contrastBoost = config.contrastBoost,
                        previousIsLight = state.lastIsLight
                    ).also { state.lastIsLight = it.isLightBackground }
                } else {
                    // No custom background bitmap (stock dark frosted glass)
                    defaultDarkGlassPalette(config.contrastBoost)
                }
            }
        }

        if (targetPalette == null && typeface == null) {
            cancelAnimator(state)
            state.currentPalette = null
            state.targetPalette = null
            state.lastIsLight = null
            restoreContainer(root, state.panelTheme)
            return
        }

        if (targetPalette == null) {
            cancelAnimator(state)
            state.currentPalette = null
            state.targetPalette = null
            restoreColorsOnly(root, state.panelTheme)
            applyTypographyOnly(root, typeface, state.panelTheme)
        } else {
            transitionToPalette(state, targetPalette, typeface, animate = state.currentPalette != null)
        }

        // Schedule delayed re-application passes so lazily populated ListView /
        // RecyclerView items in Video Toolbox & Game Toolbox pick up the style.
        scheduleRefreshPasses(root)

        if (config.mode == SidebarStyleMode.DYNAMIC && config.videoRealtime && isVideo) {
            startVideoPolling(state)
        }
    }

    /**
     * Re-applies the active palette & font without restarting animations
     * (e.g. after layout or adapter bind).
     */
    fun reapplyCached(root: ViewGroup) {
        val state = sessions[root] ?: return
        val palette = state.currentPalette
        val tf = if (state.lastConfig.customFontEnabled) cachedTypeface else null
        if (palette == null && tf == null) return
        val container = SidebarBackground.captureTarget(root)
        applyToViewTree(container, palette, tf)
        state.panelTheme?.applyExternalAppearance(palette, tf)
    }

    fun onDetached(root: ViewGroup) {
        val state = sessions[root] ?: return
        stopVideoPolling(state)
        cancelAnimator(state)
    }

    fun clear(root: ViewGroup) {
        val state = sessions.remove(root) ?: return
        stopVideoPolling(state)
        cancelAnimator(state)
        restoreContainer(root, state.panelTheme)
    }

    private fun scheduleRefreshPasses(root: ViewGroup) {
        val passes = longArrayOf(120L, 420L, 950L)
        for (delay in passes) {
            root.postDelayed({
                if (root.isAttachedToWindow) {
                    reapplyCached(root)
                }
            }, delay)
        }
    }

    private fun startVideoPolling(state: SessionState) {
        stopVideoPolling(state)
        val runnable = object : Runnable {
            override fun run() {
                val root = state.root
                if (!root.isAttachedToWindow ||
                    state.lastConfig.mode != SidebarStyleMode.DYNAMIC ||
                    !state.lastConfig.videoRealtime
                ) {
                    stopVideoPolling(state)
                    return
                }
                val frame = SidebarBackground.sampleVideoBitmap(root)
                if (frame != null) {
                    try {
                        val next = extractDynamicPalette(
                            bitmap = frame,
                            opacity = state.lastOpacity,
                            contrastBoost = state.lastConfig.contrastBoost,
                            previousIsLight = state.lastIsLight
                        )
                        state.lastIsLight = next.isLightBackground
                        val prev = state.targetPalette ?: state.currentPalette
                        if (prev == null || palettesDiffer(prev, next)) {
                            val tf = if (state.lastConfig.customFontEnabled) cachedTypeface else null
                            transitionToPalette(state, next, tf, animate = prev != null)
                        }
                    } finally {
                        frame.recycle()
                    }
                }
                mainHandler.postDelayed(this, VIDEO_POLL_INTERVAL_MS)
            }
        }
        state.videoPollRunnable = runnable
        mainHandler.postDelayed(runnable, VIDEO_POLL_INTERVAL_MS)
    }

    private fun stopVideoPolling(state: SessionState) {
        state.videoPollRunnable?.let { mainHandler.removeCallbacks(it) }
        state.videoPollRunnable = null
    }

    private fun cancelAnimator(state: SessionState) {
        state.animator?.cancel()
        state.animator = null
    }

    private fun transitionToPalette(
        state: SessionState,
        target: SidebarPalette,
        typeface: Typeface?,
        animate: Boolean
    ) {
        val from = state.currentPalette
        state.targetPalette = target
        cancelAnimator(state)

        val container = SidebarBackground.captureTarget(state.root)
        if (!animate || from == null) {
            state.currentPalette = target
            applyToViewTree(container, target, typeface)
            state.panelTheme?.applyExternalAppearance(target, typeface)
            return
        }

        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = TRANSITION_DURATION_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener { va ->
                val f = va.animatedFraction
                val blended = SidebarPalette(
                    primaryText = lerpColor(from.primaryText, target.primaryText, f),
                    secondaryText = lerpColor(from.secondaryText, target.secondaryText, f),
                    iconNormal = lerpColor(from.iconNormal, target.iconNormal, f),
                    iconActive = lerpColor(from.iconActive, target.iconActive, f),
                    isLightBackground = if (f >= 0.5f) target.isLightBackground else from.isLightBackground,
                    needsContrastShadow = target.needsContrastShadow || from.needsContrastShadow,
                    shadowColor = lerpColor(from.shadowColor, target.shadowColor, f),
                    cardOverlayBg = lerpColor(from.cardOverlayBg, target.cardOverlayBg, f),
                    cardBorder = lerpColor(from.cardBorder, target.cardBorder, f)
                )
                state.currentPalette = blended
                applyToViewTree(container, blended, typeface)
                state.panelTheme?.applyExternalAppearance(blended, typeface)
            }
        }
        state.animator = anim
        anim.start()
    }

    private fun applyToViewTree(view: View, palette: SidebarPalette?, typeface: Typeface?) {
        if (SidebarBackground.isCustomBackgroundView(view)) return
        if (view is FpsCardView) {
            view.applyAppearance(palette, typeface)
            return
        }
        if (view is BypassPowerCardView) {
            view.applyAppearance(palette, typeface)
            return
        }
        when (view) {
            is TextView -> applyToTextView(view, palette, typeface)
            is ImageView -> if (palette != null) applyToImageView(view, palette)
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                applyToViewTree(view.getChildAt(i), palette, typeface)
            }
        }
    }

    private fun applyTypographyOnly(root: ViewGroup, typeface: Typeface?, panelTheme: PanelTheme?) {
        val container = SidebarBackground.captureTarget(root)
        applyToViewTree(container, null, typeface)
        panelTheme?.applyExternalAppearance(null, typeface)
    }

    private fun applyToTextView(tv: TextView, palette: SidebarPalette?, typeface: Typeface?) {
        val orig = origTextStyles.getOrPut(tv) {
            val curColor = tv.currentTextColor
            val sp = tv.textSize / tv.resources.displayMetrics.scaledDensity
            val alpha = Color.alpha(curColor)
            val isSec = alpha < 210 || sp <= 11.2f
            OrigTextStyle(
                colors = tv.textColors,
                currentColor = curColor,
                typeface = tv.typeface,
                shadowRadius = tv.shadowRadius,
                shadowDx = tv.shadowDx,
                shadowDy = tv.shadowDy,
                shadowColor = tv.shadowColor,
                isSecondaryByDefault = isSec
            )
        }

        if (typeface != null) {
            val style = orig.typeface?.style ?: Typeface.NORMAL
            tv.setTypeface(typeface, style)
        } else if (orig.typeface != null) {
            tv.typeface = orig.typeface
        }

        if (palette == null) return

        // Keep stock colors intact on mode toggle buttons (均衡模式 / 狂暴模式 / 性能模式)
        // and any solid-filled checked RadioButton pills.
        if (isSolidPillText(tv)) {
            if (orig.appliedColors != null) {
                orig.appliedColors = null
                orig.hostStaticAccent = false
                if (orig.colors != null) tv.setTextColor(orig.colors)
                else tv.setTextColor(orig.currentColor)
            }
            tv.setShadowLayer(orig.shadowRadius, orig.shadowDx, orig.shadowDy, orig.shadowColor)
            return
        }

        val selfActive = isSelfActive(tv)
        val parentActive = isParentActive(tv)
        val hostUpdatedColor = orig.appliedColors == null || tv.textColors !== orig.appliedColors
        if (hostUpdatedColor) {
            // Re-evaluate dynamically whenever the host directly sets a new color on this TextView
            // (so turning a feature OFF clears any previous chromatic highlight instead of freezing it).
            orig.hostStaticAccent = (tv.textColors?.isStateful != true) &&
                !selfActive &&
                !parentActive &&
                isChromaticAccentColor(tv.currentTextColor)
        }

        val normalColor = if (orig.isSecondaryByDefault) palette.secondaryText else palette.primaryText
        val forceActive = (!selfActive && parentActive) || orig.hostStaticAccent
        val targetColors = if (forceActive) {
            ColorStateList.valueOf(palette.iconActive)
        } else {
            buildStatefulColorList(normalColor, palette.iconActive)
        }
        orig.appliedColors = targetColors
        tv.setTextColor(targetColors)

        if (palette.needsContrastShadow) {
            tv.setShadowLayer(3.5f, 0f, 1f, palette.shadowColor)
        } else {
            tv.setShadowLayer(orig.shadowRadius, orig.shadowDx, orig.shadowDy, orig.shadowColor)
        }

        // Also tint compound drawables (small icons attached directly to TextView) if present.
        val activeNow = selfActive || parentActive || orig.hostStaticAccent
        val drawables = tv.compoundDrawablesRelative
        val iconColor = if (activeNow) palette.iconActive else palette.iconNormal
        for (d in drawables) {
            if (d != null && max(d.intrinsicWidth, d.intrinsicHeight) <= dpPx(tv, 40f)) {
                d.mutate().colorFilter = PorterDuffColorFilter(iconColor, PorterDuff.Mode.SRC_IN)
            }
        }
    }

    private fun applyToImageView(iv: ImageView, palette: SidebarPalette) {
        if (!shouldTintImageView(iv)) return
        origImageStyles.getOrPut(iv) {
            OrigImageStyle(
                tintList = iv.imageTintList,
                tintMode = iv.imageTintMode
            )
        }
        val selfActive = isSelfActive(iv)
        val parentOnlyActive = !selfActive && isParentActive(iv)
        iv.clearColorFilter()
        iv.imageTintMode = PorterDuff.Mode.SRC_IN
        iv.imageTintList = if (parentOnlyActive) {
            ColorStateList.valueOf(palette.iconActive)
        } else {
            buildStatefulColorList(palette.iconNormal, palette.iconActive)
        }
    }

    private fun buildStatefulColorList(normal: Int, active: Int): ColorStateList =
        ColorStateList(
            arrayOf(
                intArrayOf(android.R.attr.state_selected),
                intArrayOf(android.R.attr.state_activated),
                intArrayOf(android.R.attr.state_checked),
                intArrayOf()
            ),
            intArrayOf(active, active, active, normal)
        )

    private fun shouldTintImageView(iv: ImageView): Boolean {
        val drawable = iv.drawable ?: return false
        val idName = runCatching {
            if (iv.id != View.NO_ID) iv.resources.getResourceEntryName(iv.id) else ""
        }.getOrDefault("")
        if (idName.contains("title_dual_bg") ||
            idName.contains("title_single_bg") ||
            idName.contains("background") ||
            idName.contains("banner") ||
            idName.contains("avatar") ||
            idName.contains("ad_") ||
            idName.contains("poster") ||
            idName.contains("red_dot") ||
            idName.contains("badge")
        ) {
            return false
        }
        val maxIconPx = dpPx(iv, 52f)
        val w = iv.width.takeIf { it > 0 } ?: drawable.intrinsicWidth
        val h = iv.height.takeIf { it > 0 } ?: drawable.intrinsicHeight
        if (w <= 0 || h <= 0) return false
        if (max(w, h) > maxIconPx) return false
        // Skip tiny decorative 1-3dp divider lines or indicator dots.
        if (min(w, h) < dpPx(iv, 8f)) return false
        return true
    }

    private fun isSolidPillText(tv: TextView): Boolean {
        if (tv is RadioButton) {
            val idName = runCatching {
                if (tv.id != View.NO_ID) tv.resources.getResourceEntryName(tv.id) else ""
            }.getOrDefault("")
            if (idName.contains("title")) return false
            // Always preserve stock colors for Balanced / Wild / Performance mode toggle buttons
            // (both checked and unchecked states).
            if (idName.contains("balance") ||
                idName.contains("performance") ||
                idName.contains("wild") ||
                idName.contains("extreme") ||
                idName.contains("mode") ||
                isInsidePerformancePanel(tv)
            ) {
                return true
            }
            val bg = tv.background
            val hasVisibleBg = bg != null && !(bg is ColorDrawable && bg.alpha == 0)
            if (tv.isChecked && hasVisibleBg) {
                return true
            }
        }
        return false
    }

    private fun isInsidePerformancePanel(v: View): Boolean {
        var cur = v.parent
        var depth = 0
        while (cur is View && depth < 6) {
            if (cur.javaClass.name.endsWith("PerformancePanelViewNew")) return true
            cur = cur.parent
            depth++
        }
        return false
    }

    private fun isSelfActive(v: View): Boolean {
        if (v.isSelected || v.isActivated) return true
        if (v is Checkable && v.isChecked) return true
        return false
    }

    private fun isParentActive(v: View): Boolean {
        val parent = v.parent as? View
        return parent != null && (parent.isSelected || parent.isActivated)
    }

    private fun restoreContainer(root: ViewGroup, panelTheme: PanelTheme?) {
        val container = SidebarBackground.captureTarget(root)
        restoreViewTree(container, restoreFont = true, restoreColors = true)
        panelTheme?.applyExternalAppearance(null, null)
    }

    private fun restoreColorsOnly(root: ViewGroup, panelTheme: PanelTheme?) {
        val container = SidebarBackground.captureTarget(root)
        restoreViewTree(container, restoreFont = false, restoreColors = true)
        panelTheme?.applyExternalAppearance(null, cachedTypeface)
    }

    private fun restoreViewTree(view: View, restoreFont: Boolean, restoreColors: Boolean) {
        if (SidebarBackground.isCustomBackgroundView(view)) return
        when (view) {
            is TextView -> {
                origTextStyles[view]?.let { orig ->
                    if (restoreColors) {
                        orig.appliedColors = null
                        orig.hostStaticAccent = false
                        if (orig.colors != null) view.setTextColor(orig.colors)
                        else view.setTextColor(orig.currentColor)
                        view.setShadowLayer(orig.shadowRadius, orig.shadowDx, orig.shadowDy, orig.shadowColor)
                        for (d in view.compoundDrawablesRelative) {
                            d?.clearColorFilter()
                        }
                    }
                    if (restoreFont) {
                        view.typeface = orig.typeface
                    }
                }
            }
            is ImageView -> {
                if (restoreColors) {
                    origImageStyles[view]?.let { orig ->
                        view.clearColorFilter()
                        view.imageTintList = orig.tintList
                        view.imageTintMode = orig.tintMode
                    }
                }
            }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                restoreViewTree(view.getChildAt(i), restoreFont, restoreColors)
            }
        }
    }

    private fun defaultDarkGlassPalette(contrastBoost: Boolean): SidebarPalette = SidebarPalette(
        primaryText = Color.argb(248, 255, 255, 255),
        secondaryText = Color.argb(192, 238, 242, 248),
        iconNormal = Color.argb(242, 255, 255, 255),
        iconActive = Color.parseColor("#3A8BFF"),
        isLightBackground = false,
        needsContrastShadow = contrastBoost,
        shadowColor = Color.argb(140, 0, 0, 0),
        cardOverlayBg = Color.argb(64, 0, 0, 0),
        cardBorder = Color.argb(44, 255, 255, 255)
    )

    private fun isChromaticAccentColor(color: Int): Boolean {
        if (Color.alpha(color) < 120) return false
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        return hsv[1] >= 0.42f && hsv[2] >= 0.45f
    }

    private fun relativeLuminance(color: Int): Float =
        (0.2126f * Color.red(color) + 0.7152f * Color.green(color) + 0.0722f * Color.blue(color)) / 255f

    private fun lerpColor(from: Int, to: Int, fraction: Float): Int =
        argbEvaluator.evaluate(fraction, from, to) as Int

    private fun palettesDiffer(a: SidebarPalette, b: SidebarPalette): Boolean {
        if (a.isLightBackground != b.isLightBackground) return true
        if (a.needsContrastShadow != b.needsContrastShadow) return true
        return colorDistance(a.primaryText, b.primaryText) > 12 ||
            colorDistance(a.iconActive, b.iconActive) > 18
    }

    private fun colorDistance(c1: Int, c2: Int): Int =
        abs(Color.red(c1) - Color.red(c2)) +
            abs(Color.green(c1) - Color.green(c2)) +
            abs(Color.blue(c1) - Color.blue(c2))

    private fun hslToColor(h: Float, s: Float, l: Float): Int {
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
        val m = l - c / 2f
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return Color.rgb(
            ((r1 + m) * 255f).toInt().coerceIn(0, 255),
            ((g1 + m) * 255f).toInt().coerceIn(0, 255),
            ((b1 + m) * 255f).toInt().coerceIn(0, 255)
        )
    }

    private fun dpPx(view: View, dp: Float): Int =
        (dp * view.resources.displayMetrics.density + 0.5f).toInt()
}
