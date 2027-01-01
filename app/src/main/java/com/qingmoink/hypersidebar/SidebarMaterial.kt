package com.qingmoink.hypersidebar

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import java.lang.reflect.Method
import java.util.WeakHashMap

/**
 * Dual-engine system sidebar material switcher (Stock Light Frosted <-> Soft Glass)
 * for both Game Toolbox and Video Toolbox floating panels.
 *
 * Engine 1 (HyperOS 4 native HWUI / SurfaceFlinger cross-window glass):
 *   Uses Xiaomi's official GameBooster 42-float GlassToken preset via
 *   View.setMiViewMaterialType(1) + setMiGlassBlurRadius(100, 500) +
 *   setMiGlass(float[42]) + setMiBloomStroke(float[21]).
 *
 * Engine 2 (HyperOS 2/3 graceful fallback):
 *   Switches Xiaomi cross-window blur from heavy #D1252525 (r=50) to an airy
 *   low-radius glass blend (r=22), applies hardware setMiBloomStroke when
 *   supported, mounts a non-intrusive ViewOverlay Fresnel rim drawable
 *   (API 33+ AGSL RuntimeShader with API 31-32 Canvas fallback), and applies
 *   a subtle AGSL edge-refraction RenderEffect on custom image/video backgrounds.
 */
internal object SidebarMaterial {
    private const val PANEL_CORNER_RADIUS_DP = 24f

    // Official HyperOS 4 BionicMediumRegular 42-float optical glass preset
    // (crystal-clear smallBlur=36, crisp curved-edge refraction ior=3.0, luminous dual-source specular rim)
    private val BIONIC_SOFT_GLASS_42 = floatArrayOf(
        // [0..9] GlassBlend: curveA, curveB, curveC, curveD, amount, saturation, brightness, darker, darkerStart, darkerEnd
        0.78f, 0.36f, 0.0f, 1.0f,
        0.30f, 1.80f, -0.18f, 0.10f,
        0.60f, 0.80f,
        // [10..18] GlassInner: bottom, tint(RGB), tintStrength, colorWhite, colorMix, colorPow, alpha
        0.10f,
        1.0f, 1.0f, 1.0f, 0.15f,
        0.16f, 0.30f, 1.10f, 1.0f,
        // [19..22] GlassEdge: width, pow, thickness, reflectOffset
        60.0f, 4.0f, 80.0f, 600.0f,
        // [23..24] GlassReflect: lighten, strength
        1.0f, 0.8f,
        // [25..31] GlassLight: dirX, dirY, dirZ, intensity, oppositeIntensity, angleRange, lightScale
        -0.4f, 0.6f, -0.8f,
        2.6f, 1.2f, 1.4f, 1.15f,
        // [32] GlassRefract: ior
        3.0f,
        // [33..36] GlassBackground: saturation, brightness, burn, unShade
        2.0f, -0.2f, 1.0f, 0.0f,
        // [37..41] reserved/padding
        0.0f, 0.0f, 0.0f,
        0.0f, 0.0f
    )

    // Ultra-clear high-refraction Liquid Glass 42-float optical preset (HyperOS 4 SurfaceFlinger)
    // Low smallBlur=12, broader smooth bevel (pow=2.6, thickness=115), high IOR=3.8, airy body (colorMix=0.14)
    private val LIQUID_GLASS_42 = floatArrayOf(
        // [0..9] GlassBlend
        0.55f, 0.65f, 0.0f, 0.85f,
        0.22f, 2.00f, -0.06f, 0.10f,
        0.62f, 0.85f,
        // [10..18] GlassInner
        0.12f,
        1.0f, 1.0f, 1.0f, 0.08f,
        0.08f, 0.14f, 1.05f, 1.0f,
        // [19..22] GlassEdge: wider smooth liquid lens curve
        68.0f, 2.6f, 115.0f, 800.0f,
        // [23..24] GlassReflect
        1.35f, 0.95f,
        // [25..31] GlassLight: brighter dual-source specular edge highlight
        -0.4f, 0.6f, -0.8f,
        3.1f, 1.55f, 1.5f, 1.25f,
        // [32] GlassRefract: high index of refraction for crisp edge distortion
        3.8f,
        // [33..36] GlassBackground
        1.8f, -0.10f, 0.6f, 0.0f,
        // [37..41] reserved/padding
        0.0f, 0.0f, 0.0f,
        0.0f, 0.0f
    )

    // Official Xiaomi GameBooster dock glass preset (used when restoring dock strip on HyperOS 4)
    private val STOCK_GB_DOCK_GLASS_42 = floatArrayOf(
        0.0f, 2.0f, 0.5f, 0.8f,
        0.15f, 2.6f, 0.08f, 0.2f,
        0.6f, 1.0f,
        0.05f,
        1.0f, 1.0f, 1.0f, 0.10f,
        0.15f, 0.4f, 1.2f, 1.0f,
        60.0f, 3.8f, 100.0f, 600.0f,
        1.0f, 0.8f,
        -0.6f, 0.6f, -0.8f,
        0.9f, 0.6f, 1.0f, 1.15f,
        3.0f,
        0.0f, 0.0f, 0.0f, 0.0f,
        0.0f, 0.0f, 0.0f,
        0.0f, 0.0f
    )

    // Official Xiaomi Pured_Thin_Glass_Dark 21-float hardware bloom stroke
    // Indices 0 (bloomStrokeWidth) and 6 (normalWidth) are scaled by display density.
    private val OFFICIAL_BLOOM_STROKE_21 = floatArrayOf(
        1.15f, 180.0f, 1.0f, 1.0f, 1.0f, 0.14f, 1.15f,
        0.20f, 0.50f, 0.0f, 1.0f, 1.0f, 1.0f, 0.78f,
        0.80f, 0.90f, 0.0f, 1.0f, 1.0f, 1.0f, 0.78f
    )

    // Higher-luminance bloom stroke for Liquid Glass
    private val LIQUID_BLOOM_STROKE_21 = floatArrayOf(
        1.35f, 180.0f, 1.0f, 1.0f, 1.0f, 0.20f, 1.35f,
        0.20f, 0.50f, 0.0f, 1.0f, 1.0f, 1.0f, 0.92f,
        0.80f, 0.90f, 0.0f, 1.0f, 1.0f, 1.0f, 0.88f
    )

    private val ZERO_BLOOM_STROKE_21 = FloatArray(21)

    // AGSL Fresnel specular rim + subtle top liquid glass sheen (API 33+, premultiplied RGBA)
    private const val SOFT_GLASS_RIM_AGSL = """
uniform float2 size;
uniform float cornerRadius;
uniform float strokeWidth;
uniform float innerWidth;
uniform float isLiquid;

float sdRoundedBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

float2 gradRoundedBox(float2 p, float2 b, float r) {
    float eps = 1.0;
    float dx = sdRoundedBox(p + float2(eps, 0.0), b, r) - sdRoundedBox(p - float2(eps, 0.0), b, r);
    float dy = sdRoundedBox(p + float2(0.0, eps), b, r) - sdRoundedBox(p - float2(0.0, eps), b, r);
    float2 g = float2(dx, dy);
    return g / (length(g) + 0.0001);
}

half4 main(float2 fragCoord) {
    float2 halfSize = size * 0.5;
    float r = min(cornerRadius, min(halfSize.x, halfSize.y));
    float2 p = fragCoord - halfSize;
    float sd = sdRoundedBox(p, halfSize, r);
    if (sd > 0.5) {
        return half4(0.0);
    }
    float distIn = max(-sd, 0.0);
    float2 n = gradRoundedBox(p, halfSize, r);

    // Anti-aliased outer edge fade
    float aa = smoothstep(0.5, -0.75, sd);

    // Dual-light Fresnel specular bloom along the rounded glass rim
    float2 lightDir1 = normalize(float2(-0.58, -0.81));
    float2 lightDir2 = normalize(float2(0.62, 0.78));
    float spec1 = pow(max(dot(n, lightDir1), 0.0), 1.8);
    float spec2 = pow(max(dot(n, lightDir2), 0.0), 2.3) * 0.65;

    float rimLine = smoothstep(strokeWidth, 0.0, distIn);
    float innerGlow = smoothstep(innerWidth, 0.0, distIn);
    float bevelBand = smoothstep(innerWidth * 0.42, 0.0, abs(distIn - innerWidth * 0.28)) * isLiquid;
    float topSheen = smoothstep(min(size.y * 0.26, 150.0), 0.0, fragCoord.y) * (0.045 + 0.045 * isLiquid);

    float rimBoost = 1.0 + 0.32 * isLiquid;
    float rimAlpha = rimLine * (0.22 + spec1 * 0.56 + spec2 * 0.46) * rimBoost;
    float glowAlpha = innerGlow * (0.045 + spec1 * 0.09 + spec2 * 0.05) + bevelBand * (0.06 + spec1 * 0.14);
    float totalAlpha = clamp((rimAlpha + glowAlpha + topSheen) * aa, 0.0, 0.90);

    // Subtle cool-white optical tint with gentle prismatic dispersion shimmer on liquid bevel
    half3 baseCol = half3(0.96, 0.98, 1.0);
    half3 prism = half3(
        1.0 + half(0.10 * isLiquid * n.x),
        1.0,
        1.0 - half(0.10 * isLiquid * n.x)
    );
    half3 col = clamp(baseCol * prism, half3(0.0), half3(1.0));
    return half4(col * half(totalAlpha), half(totalAlpha));
}
"""

    // Finger-following optical glass spotlight + nearest-rim catchlight (API 33+, premultiplied RGBA)
    private const val TOUCH_GLASS_GLOW_AGSL = """
uniform float2 size;
uniform float cornerRadius;
uniform float2 touchPos;
uniform float intensity;
uniform float radius;
uniform float isLiquid;
uniform float rimWidth;

float sdRoundedBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

half4 main(float2 fragCoord) {
    if (intensity <= 0.001) {
        return half4(0.0);
    }
    float2 halfSize = size * 0.5;
    float r = min(cornerRadius, min(halfSize.x, halfSize.y));
    float2 p = fragCoord - halfSize;
    float sd = sdRoundedBox(p, halfSize, r);
    if (sd > 0.5) {
        return half4(0.0);
    }

    float aa = smoothstep(0.5, -0.75, sd);
    float distIn = max(-sd, 0.0);
    float2 delta = fragCoord - touchPos;
    float dist = length(delta);

    // 1. Soft optical surface bloom under the finger
    float u = clamp(dist / max(radius, 1.0), 0.0, 1.0);
    float halo = pow(1.0 - u, 2.15) * (0.20 + 0.08 * isLiquid);
    float core = exp(-(dist * dist) / max(radius * radius * 0.11, 1.0)) * (0.24 + 0.12 * isLiquid);

    // 2. Rim catchlight illuminating the nearest rounded glass border
    float rimRadius = radius * (1.28 + 0.24 * isLiquid);
    float rimProximity = pow(clamp(1.0 - dist / max(rimRadius, 1.0), 0.0, 1.0), 1.80);
    float edgeLine = smoothstep(rimWidth, 0.0, distIn);
    float innerBevel = smoothstep(rimWidth * 5.5, 0.0, distIn) * (0.16 + 0.16 * isLiquid);
    float rimGlow = (edgeLine * (0.68 + 0.24 * isLiquid) + innerBevel) * rimProximity;

    float alpha = clamp((halo + core + rimGlow) * intensity * aa, 0.0, 0.92);

    float angle = (dist > 0.5) ? (delta.x / dist) : 0.0;
    float prismAmp = isLiquid * edgeLine * rimProximity * 0.16;
    half3 tint = half3(
        half(0.97 + prismAmp * angle),
        half(0.99),
        half(1.00 - prismAmp * angle)
    );
    return half4(clamp(tint, half3(0.0), half3(1.0)) * half(alpha), half(alpha));
}
"""

    // Subtle curved-rim refraction shader applied to custom image/video background views (API 33+)
    private const val BG_GLASS_REFRACT_AGSL = """
uniform shader content;
uniform float2 size;
uniform float cornerRadius;
uniform float rimWidth;
uniform float refractStrength;
uniform float dispersion;

float sdRoundedBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

float2 gradRoundedBox(float2 p, float2 b, float r) {
    float eps = 1.0;
    float dx = sdRoundedBox(p + float2(eps, 0.0), b, r) - sdRoundedBox(p - float2(eps, 0.0), b, r);
    float dy = sdRoundedBox(p + float2(0.0, eps), b, r) - sdRoundedBox(p - float2(0.0, eps), b, r);
    float2 g = float2(dx, dy);
    return g / (length(g) + 0.0001);
}

half4 main(float2 fragCoord) {
    float2 minP = float2(1.0, 1.0);
    float2 maxP = max(size - float2(1.0, 1.0), minP);
    float2 halfSize = size * 0.5;
    float r = min(cornerRadius, min(halfSize.x, halfSize.y));
    float2 p = fragCoord - halfSize;
    float sd = sdRoundedBox(p, halfSize, r);
    float distIn = max(-sd, 0.0);

    if (distIn >= rimWidth) {
        return content.eval(clamp(fragCoord, minP, maxP));
    }

    float2 n = gradRoundedBox(p, halfSize, r);
    float edgeT = clamp(1.0 - distIn / max(rimWidth, 1.0), 0.0, 1.0);
    float curve = edgeT * edgeT * (3.0 - 2.0 * edgeT) * edgeT;
    float disp = refractStrength * curve;

    float2 posR = clamp(fragCoord - n * (disp * (1.0 + dispersion)), minP, maxP);
    float2 posG = clamp(fragCoord - n * disp, minP, maxP);
    float2 posB = clamp(fragCoord - n * (disp * (1.0 - dispersion)), minP, maxP);

    half4 gSample = content.eval(posG);
    half rCh = content.eval(posR).r;
    half bCh = content.eval(posB).b;
    return half4(rCh, gSample.g, bCh, gSample.a);
}
"""

    private val mSetPassWindowBlurEnabled: Method? by lazy {
        findViewMethod("setPassWindowBlurEnabled", Boolean::class.javaPrimitiveType)
    }
    private val mSetMiBackgroundBlurMode: Method? by lazy {
        findViewMethod("setMiBackgroundBlurMode", Int::class.javaPrimitiveType)
    }
    private val mGetMiBackgroundBlurMode: Method? by lazy {
        findViewMethod("getMiBackgroundBlurMode")
    }
    private val mSetMiBackgroundBlurRadius: Method? by lazy {
        findViewMethod("setMiBackgroundBlurRadius", Int::class.javaPrimitiveType)
    }
    private val mSetMiViewBlurMode: Method? by lazy {
        findViewMethod("setMiViewBlurMode", Int::class.javaPrimitiveType)
    }
    private val mSetMiBackgroundBlendColorsList: Method? by lazy {
        findViewMethod("setMiBackgroundBlendColors", ArrayList::class.java)
    }
    private val mClearMiBackgroundBlendColor: Method? by lazy {
        findViewMethod("clearMiBackgroundBlendColor")
    }
    private val mSetMiViewMaterialType: Method? by lazy {
        findViewMethod("setMiViewMaterialType", Int::class.javaPrimitiveType)
    }
    private val mSetMiGlassBlurRadius: Method? by lazy {
        findViewMethod(
            "setMiGlassBlurRadius",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType
        )
    }
    private val mSetMiGlass: Method? by lazy {
        findViewMethod("setMiGlass", FloatArray::class.java)
    }
    private val mSetMiBloomStroke: Method? by lazy {
        findViewMethod("setMiBloomStroke", FloatArray::class.java)
    }
    private val mGetMiSupportedMaterialTypes: Method? by lazy {
        findViewMethod("getMiSupportedMaterialTypes")
    }

    @Volatile
    private var loggedEngine = false

    private class TransparentGlassBg : ColorDrawable(Color.TRANSPARENT)

    private class ManagedGlassOutlineProvider(
        private val cornerRadiusPx: Float,
        private val isDockStrip: Boolean,
        val fullCapsule: Boolean,
        private val density: Float
    ) : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            if (view.width <= 0 || view.height <= 0) return
            val r = resolveEffectiveCornerRadius(
                width = view.width,
                height = view.height,
                cornerRadiusPx = cornerRadiusPx,
                isDockStrip = isDockStrip,
                fullCapsule = fullCapsule,
                density = density
            )
            outline.setRoundRect(0, 0, view.width, view.height, r)
        }
    }

    private data class StockOutlineState(
        val origOutlineProvider: ViewOutlineProvider?,
        val origClipToOutline: Boolean
    )

    private data class HostState(
        val origBackground: Drawable?,
        val origOutlineProvider: ViewOutlineProvider?,
        val origClipToOutline: Boolean,
        val isDockStrip: Boolean,
        var rimDrawable: SoftGlassRimDrawable? = null,
        var touchGlowDrawable: GlassTouchGlowDrawable? = null,
        var layoutListener: View.OnLayoutChangeListener? = null,
        var detachListener: View.OnAttachStateChangeListener? = null,
        var appliedSoftGlass: Boolean = false,
        var usedNativeGlass: Boolean = false
    )

    private val rootHosts = WeakHashMap<ViewGroup, MutableList<ViewGroup>>()
    private val hostStates = WeakHashMap<ViewGroup, HostState>()
    private val stockOutlineStates = WeakHashMap<ViewGroup, StockOutlineState>()
    private val bgRefractListeners = WeakHashMap<View, View.OnLayoutChangeListener>()

    @Volatile
    private var hasActiveTouchGlowHosts = false

    fun hasTouchGlowHost(host: ViewGroup): Boolean {
        if (!hasActiveTouchGlowHosts) return false
        return hostStates[host]?.touchGlowDrawable != null
    }

    fun onHostTouchEvent(host: ViewGroup, event: MotionEvent) {
        val glow = hostStates[host]?.touchGlowDrawable ?: return
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_POINTER_DOWN -> glow.onTouchDown(event.x, event.y)
            MotionEvent.ACTION_MOVE -> glow.onTouchMove(event.x, event.y)
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> glow.onTouchUp()
        }
    }

    fun apply(
        root: ViewGroup,
        style: SidebarMaterialStyle,
        target: SidebarTarget,
        fullCapsule: Boolean = false
    ) {
        if (style == SidebarMaterialStyle.STOCK_FROSTED) {
            clear(root)
            return
        }

        val hosts = resolveMaterialHosts(root, target)
        if (hosts.isEmpty()) return
        rootHosts[root] = hosts

        val nativeSupported = isNativeMiGlassSupported()
        val density = root.resources.displayMetrics.density

        for ((index, host) in hosts.withIndex()) {
            val isDockStrip = index > 0
            val cornerRadiusPx = if (isDockStrip && fullCapsule) {
                if (host.width > 0 && host.height > 0) {
                    minOf(host.width, host.height) / 2f
                } else {
                    28f * density
                }
            } else {
                PANEL_CORNER_RADIUS_DP * density
            }
            applyGlassToHost(host, style, cornerRadiusPx, nativeSupported, isDockStrip, fullCapsule)
        }

        val bgView = SidebarBackground.activeBackgroundView(root)
        applyBackgroundRefraction(
            bgView = bgView,
            style = style,
            cornerRadiusPx = PANEL_CORNER_RADIUS_DP * density
        )
    }

    fun applyDockCapsule(
        dock: ViewGroup,
        style: SidebarMaterialStyle,
        fullCapsule: Boolean = false
    ) {
        val density = dock.resources.displayMetrics.density
        val maxPillMinorPx = (110f * density).toInt()
        val isNarrowPill = if (dock.width > 0 && dock.height > 0) {
            minOf(dock.width, dock.height) <= maxPillMinorPx
        } else {
            true
        }
        if (style == SidebarMaterialStyle.STOCK_FROSTED) {
            restoreStockFrosted(dock)
            applyStockDockOutline(dock, isNarrowPill && fullCapsule)
            return
        }
        stockOutlineStates.remove(dock)
        val cornerRadiusPx = if (isNarrowPill && fullCapsule && dock.width > 0 && dock.height > 0) {
            minOf(dock.width, dock.height) / 2f
        } else {
            PANEL_CORNER_RADIUS_DP * density
        }
        applyGlassToHost(
            host = dock,
            style = style,
            cornerRadiusPx = cornerRadiusPx,
            tryNativeGlass = isNativeMiGlassSupported(),
            isDockStrip = isNarrowPill,
            fullCapsule = fullCapsule
        )
    }

    private fun applyStockDockOutline(dock: ViewGroup, enableFullCapsule: Boolean) {
        val density = dock.resources.displayMetrics.density
        if (enableFullCapsule) {
            stockOutlineStates.getOrPut(dock) {
                StockOutlineState(
                    origOutlineProvider = dock.outlineProvider,
                    origClipToOutline = dock.clipToOutline
                )
            }
            ensureRoundedOutline(dock, PANEL_CORNER_RADIUS_DP * density, isDockStrip = true, fullCapsule = true)
        } else {
            val saved = stockOutlineStates.remove(dock)
            if (saved != null) {
                dock.outlineProvider = saved.origOutlineProvider
                dock.clipToOutline = saved.origClipToOutline
                dock.invalidateOutline()
            }
        }
    }

    fun needsDockReapply(
        host: ViewGroup,
        style: SidebarMaterialStyle,
        fullCapsule: Boolean
    ): Boolean {
        val managedOutline = host.outlineProvider as? ManagedGlassOutlineProvider
        return if (style == SidebarMaterialStyle.STOCK_FROSTED) {
            if (!fullCapsule) return false
            val density = host.resources.displayMetrics.density
            val isNarrow = host.width <= 0 || host.height <= 0 ||
                minOf(host.width, host.height) <= (110f * density).toInt()
            isNarrow && (managedOutline == null || !managedOutline.fullCapsule || !host.clipToOutline)
        } else {
            host.background !is TransparentGlassBg ||
                managedOutline == null ||
                managedOutline.fullCapsule != fullCapsule ||
                !host.clipToOutline
        }
    }

    fun clear(root: ViewGroup) {
        val hosts = rootHosts.remove(root)
        if (hosts != null) {
            for (host in hosts) {
                restoreStockFrosted(host)
            }
        } else {
            val fallbackHost = SidebarBackground.captureTarget(root)
            if (hostStates.containsKey(fallbackHost)) {
                restoreStockFrosted(fallbackHost)
            }
        }
        val bgView = SidebarBackground.activeBackgroundView(root)
        applyBackgroundRefraction(bgView, style = SidebarMaterialStyle.STOCK_FROSTED, cornerRadiusPx = 0f)
    }

    fun syncBackgroundRefraction(root: ViewGroup, style: SidebarMaterialStyle) {
        val bgView = SidebarBackground.activeBackgroundView(root) ?: return
        val cornerRadiusPx = PANEL_CORNER_RADIUS_DP * root.resources.displayMetrics.density
        applyBackgroundRefraction(bgView, style = style, cornerRadiusPx = cornerRadiusPx)
    }

    private fun applyGlassToHost(
        host: ViewGroup,
        style: SidebarMaterialStyle,
        cornerRadiusPx: Float,
        tryNativeGlass: Boolean,
        isDockStrip: Boolean,
        fullCapsule: Boolean
    ) {
        val state = hostStates.getOrPut(host) {
            HostState(
                origBackground = host.background,
                origOutlineProvider = host.outlineProvider,
                origClipToOutline = host.clipToOutline,
                isDockStrip = isDockStrip
            )
        }

        val isLiquid = style == SidebarMaterialStyle.LIQUID_GLASS
        val density = host.resources.displayMetrics.density
        val scaledBloom = buildScaledBloomStroke(density, isLiquid)

        var activatedNative = false
        if (tryNativeGlass) {
            activatedNative = applyNativeMiGlass(host, isLiquid, scaledBloom)
        }

        if (activatedNative) {
            // Clear opaque stock fill while keeping crisp rounded outline
            ensureRoundedOutline(host, cornerRadiusPx, isDockStrip, fullCapsule)
            host.background = TransparentGlassBg()
            // Native setMiBloomStroke handles the rim; remove fallback rim overlay if previously attached
            detachRimOverlay(host, state)
            state.usedNativeGlass = true
        } else {
            // HyperOS 2/3 graceful fallback: low-radius cross-window blur + Fresnel/liquid rim overlay
            ensureRoundedOutline(host, cornerRadiusPx, isDockStrip, fullCapsule)
            host.background = TransparentGlassBg()
            applyFallbackGlassBlur(host, isLiquid, scaledBloom)
            attachOrUpdateRimOverlay(host, state, cornerRadiusPx, isDockStrip, isLiquid, fullCapsule)
            state.usedNativeGlass = false
        }

        // Attach interactive finger-following touch light overlay for both Soft Glass & Liquid Glass
        attachOrUpdateTouchGlowOverlay(host, state, cornerRadiusPx, isDockStrip, isLiquid, fullCapsule)

        state.appliedSoftGlass = true
        if (!loggedEngine) {
            loggedEngine = true
            val engineName = if (activatedNative) "native_miglass" else "fallback_agsl"
            val hasBloom = mSetMiBloomStroke != null
            ModuleLogger.xposed(
                LogEntryLevel.INFO,
                "SidebarMaterial",
                "Glass activated (style=${style.key}, engine=$engineName, nativeCheck=$tryNativeGlass, bloomApi=$hasBloom)",
                context = host.context
            )
        }
    }

    private fun enablePassWindowBlurOnAncestors(host: ViewGroup) {
        val setPass = mSetPassWindowBlurEnabled ?: return
        var cur: View? = host
        var depth = 0
        while (cur != null && depth < 5) {
            runCatching { setPass.invoke(cur, true) }
            cur = cur.parent as? View
            depth++
        }
    }

    private fun applyNativeMiGlass(host: ViewGroup, isLiquid: Boolean, scaledBloom: FloatArray): Boolean {
        val setBgMode = mSetMiBackgroundBlurMode
        val setViewMode = mSetMiViewBlurMode
        val setMatType = mSetMiViewMaterialType
        val setGlassRadius = mSetMiGlassBlurRadius
        val setGlass = mSetMiGlass
        if (setMatType == null || setGlassRadius == null || setGlass == null) return false

        return runCatching {
            // SurfaceFlinger requires pass-window-blur enabled on the host AND its ancestor chain
            enablePassWindowBlurOnAncestors(host)
            // Crucial: clear stock #D1252525 frosted blend colors & legacy blur radius first
            // so the opaque charcoal veil does not smother the crystal-clear glass refraction.
            runCatching { mSetMiViewBlurMode?.invoke(host, 0) }
            runCatching { mClearMiBackgroundBlendColor?.invoke(host) }
            runCatching { mSetMiBackgroundBlurRadius?.invoke(host, 0) }

            setBgMode?.invoke(host, 1)
            setViewMode?.invoke(host, 1)
            setMatType.invoke(host, 1)
            if (isLiquid) {
                setGlassRadius.invoke(host, 12, 360)
                setGlass.invoke(host, LIQUID_GLASS_42.copyOf())
            } else {
                setGlassRadius.invoke(host, 36, 500)
                setGlass.invoke(host, BIONIC_SOFT_GLASS_42.copyOf())
            }
            runCatching { mSetMiBloomStroke?.invoke(host, scaledBloom) }
            host.invalidate()
            true
        }.onFailure { t ->
            Log.w(ThemeEntry.TAG, "Native setMiGlass failed, falling back to AGSL soft glass", t)
        }.getOrDefault(false)
    }

    private fun applyFallbackGlassBlur(host: ViewGroup, isLiquid: Boolean, scaledBloom: FloatArray) {
        enablePassWindowBlurOnAncestors(host)
        runCatching { mSetMiViewMaterialType?.invoke(host, 0) }
        runCatching { mSetMiBackgroundBlurMode?.invoke(host, 1) }
        runCatching { mSetMiBackgroundBlurRadius?.invoke(host, if (isLiquid) 8 else 18) }
        runCatching { mSetMiViewBlurMode?.invoke(host, 3) }
        runCatching { mClearMiBackgroundBlendColor?.invoke(host) }
        runCatching {
            val glassBlend = if (isLiquid) {
                arrayListOf(
                    Point(0x1E121620, 3),
                    Point(0x30FFFFFF, 15)
                )
            } else {
                arrayListOf(
                    Point(0x30141820, 3),
                    Point(0x28FFFFFF, 15)
                )
            }
            mSetMiBackgroundBlendColorsList?.invoke(host, glassBlend)
        }
        runCatching { mSetMiBloomStroke?.invoke(host, scaledBloom) }
        host.invalidate()
    }

    private fun restoreStockFrosted(host: ViewGroup) {
        val state = hostStates.remove(host) ?: return
        detachRimOverlay(host, state)
        detachTouchGlowOverlay(host, state)
        state.layoutListener?.let { host.removeOnLayoutChangeListener(it) }
        state.layoutListener = null
        refreshActiveTouchGlowFlag()

        if (state.isDockStrip && state.usedNativeGlass) {
            // Restore Xiaomi's stock HyperOS 4 dock glass preset on the dock strip
            runCatching { mSetMiBloomStroke?.invoke(host, ZERO_BLOOM_STROKE_21) }
            runCatching { mClearMiBackgroundBlendColor?.invoke(host) }
            runCatching { mSetMiBackgroundBlurMode?.invoke(host, 1) }
            runCatching { mSetMiViewBlurMode?.invoke(host, 1) }
            runCatching { mSetMiViewMaterialType?.invoke(host, 1) }
            runCatching { mSetMiGlassBlurRadius?.invoke(host, 100, 500) }
            runCatching { mSetMiGlass?.invoke(host, STOCK_GB_DOCK_GLASS_42.copyOf()) }
        } else {
            runCatching { mSetMiViewMaterialType?.invoke(host, 0) }
            runCatching { mSetMiBloomStroke?.invoke(host, ZERO_BLOOM_STROKE_21) }
            runCatching { mSetPassWindowBlurEnabled?.invoke(host, true) }
            runCatching { mSetMiBackgroundBlurMode?.invoke(host, 1) }
            runCatching { mSetMiBackgroundBlurRadius?.invoke(host, 50) }
            runCatching { mSetMiViewBlurMode?.invoke(host, 3) }
            runCatching { mClearMiBackgroundBlendColor?.invoke(host) }
            runCatching {
                val stockBlend = arrayListOf(
                    Point(0xD1252525.toInt(), 3),
                    Point(0xFF8C8C8C.toInt(), 15)
                )
                mSetMiBackgroundBlendColorsList?.invoke(host, stockBlend)
            }
        }

        host.background = state.origBackground
        host.outlineProvider = state.origOutlineProvider
        host.clipToOutline = state.origClipToOutline
        host.invalidate()
    }

    private fun resolveEffectiveCornerRadius(
        width: Int,
        height: Int,
        cornerRadiusPx: Float,
        isDockStrip: Boolean,
        fullCapsule: Boolean,
        density: Float
    ): Float {
        val minor = minOf(width, height)
        val maxPillMinorPx = (110f * density).toInt()
        return if (isDockStrip && fullCapsule && minor <= maxPillMinorPx) {
            minor / 2f
        } else {
            (PANEL_CORNER_RADIUS_DP * density)
                .coerceAtLeast(if (isDockStrip) 0f else cornerRadiusPx)
                .coerceAtMost(minor / 2f)
        }
    }

    private fun ensureRoundedOutline(
        host: ViewGroup,
        cornerRadiusPx: Float,
        isDockStrip: Boolean,
        fullCapsule: Boolean
    ) {
        val density = host.resources.displayMetrics.density
        host.clipToOutline = true
        host.outlineProvider = ManagedGlassOutlineProvider(
            cornerRadiusPx = cornerRadiusPx,
            isDockStrip = isDockStrip,
            fullCapsule = fullCapsule,
            density = density
        )
        host.invalidateOutline()
    }

    private fun ensureOverlayLayoutListener(host: ViewGroup, state: HostState) {
        if (state.layoutListener != null) return
        val listener = View.OnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
            val w = r - l
            val h = b - t
            if (w > 0 && h > 0) {
                state.rimDrawable?.updateBounds(w, h)
                state.touchGlowDrawable?.updateBounds(w, h)
                v.invalidate()
            }
        }
        state.layoutListener = listener
        host.addOnLayoutChangeListener(listener)
    }

    private fun attachOrUpdateRimOverlay(
        host: ViewGroup,
        state: HostState,
        cornerRadiusPx: Float,
        isDockStrip: Boolean,
        isLiquid: Boolean,
        fullCapsule: Boolean
    ) {
        val density = host.resources.displayMetrics.density
        val existing = state.rimDrawable
        val drawable = existing ?: SoftGlassRimDrawable(density, cornerRadiusPx, isDockStrip, isLiquid, fullCapsule).also {
            state.rimDrawable = it
            host.overlay.add(it)
        }
        drawable.setConfig(isLiquid, fullCapsule)
        drawable.updateBounds(host.width, host.height)
        ensureOverlayLayoutListener(host, state)
        host.invalidate()
    }

    private fun detachRimOverlay(host: ViewGroup, state: HostState) {
        state.rimDrawable?.let { host.overlay.remove(it) }
        state.rimDrawable = null
    }

    private fun attachOrUpdateTouchGlowOverlay(
        host: ViewGroup,
        state: HostState,
        cornerRadiusPx: Float,
        isDockStrip: Boolean,
        isLiquid: Boolean,
        fullCapsule: Boolean
    ) {
        val density = host.resources.displayMetrics.density
        val existing = state.touchGlowDrawable
        val drawable = existing ?: GlassTouchGlowDrawable(
            density = density,
            cornerRadiusPx = cornerRadiusPx,
            isDockStrip = isDockStrip,
            isLiquid = isLiquid,
            fullCapsule = fullCapsule
        ).also {
            state.touchGlowDrawable = it
            host.overlay.add(it)
        }
        drawable.setConfig(isLiquid, fullCapsule)
        drawable.updateBounds(host.width, host.height)
        ensureOverlayLayoutListener(host, state)
        if (state.detachListener == null) {
            val dl = object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit
                override fun onViewDetachedFromWindow(v: View) {
                    state.touchGlowDrawable?.resetImmediately()
                }
            }
            state.detachListener = dl
            host.addOnAttachStateChangeListener(dl)
        }
        hasActiveTouchGlowHosts = true
    }

    private fun detachTouchGlowOverlay(host: ViewGroup, state: HostState) {
        state.detachListener?.let { host.removeOnAttachStateChangeListener(it) }
        state.detachListener = null
        state.touchGlowDrawable?.let {
            it.resetImmediately()
            host.overlay.remove(it)
        }
        state.touchGlowDrawable = null
    }

    private fun refreshActiveTouchGlowFlag() {
        hasActiveTouchGlowHosts = hostStates.values.any { it.touchGlowDrawable != null }
    }

    private fun applyBackgroundRefraction(
        bgView: View?,
        style: SidebarMaterialStyle,
        cornerRadiusPx: Float
    ) {
        if (bgView == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (style == SidebarMaterialStyle.STOCK_FROSTED) {
            bgRefractListeners.remove(bgView)?.let { bgView.removeOnLayoutChangeListener(it) }
            runCatching { bgView.setRenderEffect(null) }
            return
        }

        val isLiquid = style == SidebarMaterialStyle.LIQUID_GLASS
        val density = bgView.resources.displayMetrics.density
        fun updateEffect(w: Int, h: Int) {
            if (w <= 1 || h <= 1) return
            runCatching {
                val shader = RuntimeShader(BG_GLASS_REFRACT_AGSL).apply {
                    setFloatUniform("size", w.toFloat(), h.toFloat())
                    setFloatUniform("cornerRadius", cornerRadiusPx)
                    setFloatUniform("rimWidth", (if (isLiquid) 26f else 18f) * density)
                    setFloatUniform("refractStrength", (if (isLiquid) 13.5f else 7.5f) * density)
                    setFloatUniform("dispersion", if (isLiquid) 0.22f else 0.12f)
                }
                bgView.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"))
            }
        }

        bgRefractListeners.remove(bgView)?.let { bgView.removeOnLayoutChangeListener(it) }
        if (bgView.width > 1 && bgView.height > 1) {
            updateEffect(bgView.width, bgView.height)
        }
        val listener = View.OnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            val nw = r - l
            val nh = b - t
            if (nw > 1 && nh > 1 && (nw != oldR - oldL || nh != oldB - oldT)) {
                updateEffect(nw, nh)
            }
        }
        bgRefractListeners[bgView] = listener
        bgView.addOnLayoutChangeListener(listener)
    }

    private fun resolveMaterialHosts(root: ViewGroup, target: SidebarTarget): MutableList<ViewGroup> {
        val result = ArrayList<ViewGroup>(2)
        val capture = SidebarBackground.captureTarget(root)
        val primary = findBlurHost(capture) ?: capture
        result.add(primary)

        // For Game Toolbox, walk up to TurboLayout (primary -> y1 -> TurboLayout)
        // so we also style the sibling quick-app dock strip (p0) consistently.
        if (target == SidebarTarget.GAME) {
            val density = root.resources.displayMetrics.density
            val maxDockWidthPx = (165f * density).toInt()
            var branch: View = primary
            var ancestor: ViewGroup? = primary.parent as? ViewGroup
            var depth = 0
            while (ancestor != null && depth < 3) {
                for (i in 0 until ancestor.childCount) {
                    val sibling = ancestor.getChildAt(i) as? ViewGroup ?: continue
                    if (sibling === branch || sibling === primary || sibling.visibility != View.VISIBLE) continue
                    val clsName = sibling.javaClass.name
                    val isDockClass = clsName.contains("newbox.p0") || clsName.contains("DockLayout")
                    val blurMode = readMiBlurMode(sibling)
                    val w = sibling.width
                    if ((isDockClass || blurMode > 0) && (w <= 0 || w <= maxDockWidthPx)) {
                        if (sibling !in result) {
                            result.add(sibling)
                        }
                    }
                }
                branch = ancestor
                ancestor = ancestor.parent as? ViewGroup
                depth++
            }
        }
        return result
    }

    private fun findBlurHost(candidate: ViewGroup): ViewGroup? {
        if (readMiBlurMode(candidate) > 0) return candidate
        val parent = candidate.parent as? ViewGroup ?: return null
        if (readMiBlurMode(parent) > 0) {
            val dm = candidate.resources.displayMetrics
            val maxPanelW = (dm.widthPixels * 0.85f).toInt()
            if (parent.width <= 0 || parent.width <= maxPanelW) {
                return parent
            }
        }
        return null
    }

    private fun readMiBlurMode(view: View): Int {
        val method = mGetMiBackgroundBlurMode ?: return 0
        return runCatching { (method.invoke(view) as? Int) ?: 0 }.getOrDefault(0)
    }

    private fun isNativeMiGlassSupported(): Boolean {
        if (mSetMiGlass == null || mSetMiViewMaterialType == null || mSetMiGlassBlurRadius == null) {
            return false
        }
        val bionicProp = readSysPropBool("persist.sys.bionic_material_supported")
        if (bionicProp) return true

        val typesMethod = mGetMiSupportedMaterialTypes
        if (typesMethod != null) {
            val supported = runCatching {
                val res = typesMethod.invoke(null)
                when (res) {
                    is IntArray -> res.contains(1)
                    is Int -> (res and 1) != 0
                    else -> false
                }
            }.getOrDefault(false)
            if (supported) return true
        }
        return false
    }

    private fun readSysPropBool(key: String): Boolean {
        return runCatching {
            val cls = Class.forName("android.os.SystemProperties")
            val m = cls.getMethod("getBoolean", String::class.java, Boolean::class.javaPrimitiveType)
            (m.invoke(null, key, false) as? Boolean) == true
        }.getOrDefault(false)
    }

    private fun buildScaledBloomStroke(density: Float, isLiquid: Boolean): FloatArray {
        val base = if (isLiquid) LIQUID_BLOOM_STROKE_21 else OFFICIAL_BLOOM_STROKE_21
        val arr = base.copyOf()
        arr[0] = arr[0] * density
        arr[6] = arr[6] * density
        return arr
    }

    private fun findViewMethod(name: String, vararg paramTypes: Class<*>?): Method? {
        val types = paramTypes.filterNotNull().toTypedArray()
        return runCatching {
            View::class.java.getMethod(name, *types).apply { isAccessible = true }
        }.getOrElse {
            runCatching {
                View::class.java.getDeclaredMethod(name, *types).apply { isAccessible = true }
            }.getOrNull()
        }
    }

    private class SoftGlassRimDrawable(
        private val density: Float,
        private val cornerRadiusPx: Float,
        private val isDockStrip: Boolean,
        private var isLiquid: Boolean,
        private var fullCapsule: Boolean
    ) : Drawable() {
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.15f * density
        }
        private val rect = RectF()
        private var agslShader: Any? = null
        private var lastW = -1
        private var lastH = -1

        fun setConfig(liquid: Boolean, fullCap: Boolean) {
            if (isLiquid == liquid && fullCapsule == fullCap) return
            isLiquid = liquid
            fullCapsule = fullCap
            strokePaint.strokeWidth = (if (liquid) 1.4f else 1.15f) * density
            lastW = -1
            lastH = -1
            invalidateSelf()
        }

        fun updateBounds(width: Int, height: Int) {
            if (width <= 0 || height <= 0) return
            setBounds(0, 0, width, height)
            if (width == lastW && height == lastH) return
            lastW = width
            lastH = height
            val effectiveRadius = resolveEffectiveCornerRadius(
                width = width,
                height = height,
                cornerRadiusPx = cornerRadiusPx,
                isDockStrip = isDockStrip,
                fullCapsule = fullCapsule,
                density = density
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                runCatching {
                    val shader = (agslShader as? RuntimeShader)
                        ?: RuntimeShader(SOFT_GLASS_RIM_AGSL).also { agslShader = it }
                    shader.setFloatUniform("size", width.toFloat(), height.toFloat())
                    shader.setFloatUniform("cornerRadius", effectiveRadius)
                    shader.setFloatUniform("strokeWidth", (if (isLiquid) 1.55f else 1.25f) * density)
                    shader.setFloatUniform("innerWidth", (if (isLiquid) 20f else 14f) * density)
                    shader.setFloatUniform("isLiquid", if (isLiquid) 1f else 0f)
                    fillPaint.shader = shader
                }.onFailure {
                    fillPaint.shader = null
                    updateFallbackGradient(width, height)
                }
            } else {
                updateFallbackGradient(width, height)
            }
        }

        private fun updateFallbackGradient(width: Int, height: Int) {
            strokePaint.shader = LinearGradient(
                0f,
                0f,
                width.toFloat(),
                height.toFloat(),
                intArrayOf(
                    Color.argb(175, 255, 255, 255),
                    Color.argb(50, 225, 235, 255),
                    Color.argb(135, 255, 255, 255)
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        override fun draw(canvas: Canvas) {
            val w = bounds.width()
            val h = bounds.height()
            if (w <= 0 || h <= 0) return
            if (w != lastW || h != lastH) {
                updateBounds(w, h)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && fillPaint.shader != null) {
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fillPaint)
            } else {
                val inset = strokePaint.strokeWidth * 0.5f
                rect.set(inset, inset, w - inset, h - inset)
                val r = resolveEffectiveCornerRadius(
                    width = w,
                    height = h,
                    cornerRadiusPx = cornerRadiusPx,
                    isDockStrip = isDockStrip,
                    fullCapsule = fullCapsule,
                    density = density
                )
                canvas.drawRoundRect(rect, r, r, strokePaint)
            }
        }

        override fun setAlpha(alpha: Int) {
            fillPaint.alpha = alpha
            strokePaint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            fillPaint.colorFilter = colorFilter
            strokePaint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private class GlassTouchGlowDrawable(
        private val density: Float,
        private val cornerRadiusPx: Float,
        private val isDockStrip: Boolean,
        private var isLiquid: Boolean,
        private var fullCapsule: Boolean
    ) : Drawable() {
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val fallbackStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val rect = RectF()
        private var agslShader: Any? = null
        private var touchX = 0f
        private var touchY = 0f
        private var intensity = 0f
        private var fadeAnimator: ValueAnimator? = null
        private var lastW = -1
        private var lastH = -1

        fun setConfig(liquid: Boolean, fullCap: Boolean) {
            if (isLiquid == liquid && fullCapsule == fullCap) return
            isLiquid = liquid
            fullCapsule = fullCap
            if (intensity > 0.001f) invalidateSelf()
        }

        fun updateBounds(width: Int, height: Int) {
            if (width <= 0 || height <= 0) return
            setBounds(0, 0, width, height)
            lastW = width
            lastH = height
        }

        fun onTouchDown(x: Float, y: Float) {
            touchX = x
            touchY = y
            animateIntensity(to = 1f, durationMs = 115L)
        }

        fun onTouchMove(x: Float, y: Float) {
            touchX = x
            touchY = y
            if (intensity < 0.99f && fadeAnimator?.isRunning != true) {
                animateIntensity(to = 1f, durationMs = 90L)
            } else {
                invalidateSelf()
            }
        }

        fun onTouchUp() {
            animateIntensity(to = 0f, durationMs = 280L)
        }

        fun resetImmediately() {
            fadeAnimator?.cancel()
            fadeAnimator = null
            if (intensity != 0f) {
                intensity = 0f
                invalidateSelf()
            }
        }

        private fun animateIntensity(to: Float, durationMs: Long) {
            fadeAnimator?.cancel()
            val from = intensity
            if (kotlin.math.abs(from - to) < 0.005f) {
                intensity = to
                invalidateSelf()
                return
            }
            fadeAnimator = ValueAnimator.ofFloat(from, to).apply {
                duration = durationMs
                interpolator = DecelerateInterpolator()
                addUpdateListener { anim ->
                    intensity = anim.animatedValue as Float
                    invalidateSelf()
                }
                start()
            }
        }

        override fun draw(canvas: Canvas) {
            if (intensity <= 0.001f) return
            val w = bounds.width()
            val h = bounds.height()
            if (w <= 0 || h <= 0) return
            val effectiveRadius = resolveEffectiveCornerRadius(
                width = w,
                height = h,
                cornerRadiusPx = cornerRadiusPx,
                isDockStrip = isDockStrip,
                fullCapsule = fullCapsule,
                density = density
            )
            val isNarrowPill = isDockStrip && minOf(w, h) <= (110f * density).toInt()
            val glowRadius = if (isNarrowPill) {
                (if (isLiquid) 88f else 76f) * density
            } else {
                (if (isLiquid) 122f else 104f) * density
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val drawn = runCatching {
                    val shader = (agslShader as? RuntimeShader)
                        ?: RuntimeShader(TOUCH_GLASS_GLOW_AGSL).also { agslShader = it }
                    shader.setFloatUniform("size", w.toFloat(), h.toFloat())
                    shader.setFloatUniform("cornerRadius", effectiveRadius)
                    shader.setFloatUniform("touchPos", touchX, touchY)
                    shader.setFloatUniform("intensity", intensity)
                    shader.setFloatUniform("radius", glowRadius)
                    shader.setFloatUniform("isLiquid", if (isLiquid) 1f else 0f)
                    shader.setFloatUniform("rimWidth", (if (isLiquid) 1.75f else 1.4f) * density)
                    fillPaint.shader = shader
                    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fillPaint)
                    true
                }.getOrDefault(false)
                if (drawn) return
            }

            // API 31-32 Canvas fallback
            val coreAlpha = ((if (isLiquid) 108 else 82) * intensity).toInt().coerceIn(0, 255)
            val midAlpha = ((if (isLiquid) 48 else 36) * intensity).toInt().coerceIn(0, 255)
            fillPaint.shader = RadialGradient(
                touchX,
                touchY,
                glowRadius,
                intArrayOf(
                    Color.argb(coreAlpha, 255, 255, 255),
                    Color.argb(midAlpha, 232, 244, 255),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.42f, 1f),
                Shader.TileMode.CLAMP
            )
            rect.set(0f, 0f, w.toFloat(), h.toFloat())
            canvas.drawRoundRect(rect, effectiveRadius, effectiveRadius, fillPaint)

            fallbackStrokePaint.strokeWidth = (if (isLiquid) 1.5f else 1.2f) * density
            fallbackStrokePaint.shader = RadialGradient(
                touchX,
                touchY,
                glowRadius * 1.3f,
                intArrayOf(
                    Color.argb(((if (isLiquid) 210 else 160) * intensity).toInt().coerceIn(0, 255), 255, 255, 255),
                    Color.TRANSPARENT
                ),
                null,
                Shader.TileMode.CLAMP
            )
            val inset = fallbackStrokePaint.strokeWidth * 0.5f
            rect.set(inset, inset, w - inset, h - inset)
            canvas.drawRoundRect(
                rect,
                (effectiveRadius - inset).coerceAtLeast(0f),
                (effectiveRadius - inset).coerceAtLeast(0f),
                fallbackStrokePaint
            )
        }

        override fun setAlpha(alpha: Int) {
            fillPaint.alpha = alpha
            fallbackStrokePaint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            fillPaint.colorFilter = colorFilter
            fallbackStrokePaint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
