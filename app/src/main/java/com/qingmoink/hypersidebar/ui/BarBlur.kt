package com.qingmoink.hypersidebar.ui

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.FloatingToolbarDefaults
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurBlendMode
import top.yukonga.miuix.kmp.blur.BlurColors
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.progressiveTextureBlurBand
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.glass.GlassPopupVisuals
import top.yukonga.miuix.kmp.glass.glass
import top.yukonga.miuix.kmp.material.EdgeLightSource
import top.yukonga.miuix.kmp.material.EdgeStroke
import top.yukonga.miuix.kmp.material.GlassBackground
import top.yukonga.miuix.kmp.material.GlassBlend
import top.yukonga.miuix.kmp.material.GlassBlur
import top.yukonga.miuix.kmp.material.GlassCapsule
import top.yukonga.miuix.kmp.material.GlassColorBlendMode
import top.yukonga.miuix.kmp.material.GlassColorLayer
import top.yukonga.miuix.kmp.material.GlassEdge
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.material.GlassInner
import top.yukonga.miuix.kmp.material.GlassLight
import top.yukonga.miuix.kmp.material.GlassMaterial
import top.yukonga.miuix.kmp.material.GlassReflect
import top.yukonga.miuix.kmp.material.GlassRefract
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.GlassStyle
import top.yukonga.miuix.kmp.material.internal.InternalGraphicsResourceApi
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.preference.WindowDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val LocalBarBlurEnabled = staticCompositionLocalOf { false }
internal val LocalBarMaterialStyle = staticCompositionLocalOf { BarMaterialStyle.LightFrosted }
internal val LocalPopupBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

internal enum class BarBlurTarget {
    FloatingBar,
    TopBar,
    BottomBar
}

internal fun isBarBlurSupported(): Boolean {
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        runCatching { isRuntimeShaderSupported() }.getOrDefault(false)
}

@Composable
internal fun rememberBarBackdrop(enabled: Boolean): LayerBackdrop? {
    if (!enabled || !isBarBlurSupported()) return null
    val surfaceColor = MiuixTheme.colorScheme.surface
    return rememberLayerBackdrop(
        onDrawUnderlay = {
            drawRect(surfaceColor)
        }
    )
}

internal fun Modifier.barBackdropSource(backdrop: LayerBackdrop?): Modifier {
    return if (backdrop != null) this.layerBackdrop(backdrop) else this
}

/**
 * Identity / passthrough [GlassStyle] with `unShade = 1f` and zero darkening/burn.
 * Components like `GlassNavigationBar` and `GlassPopupBackground` enable `shading = true`
 * by default using `GlassDefaults.style` (which crushes dark UI to pure black via
 * negative brightness + burn = 1.0). Passing this style lets [softGlassMaterial] and
 * frosted materials render with their true neutral Xiaomi Control Center luminance.
 */
internal val neutralPassthroughGlassStyle: GlassStyle = GlassStyle(
    blend = GlassBlend(
        curveA = 0.0f,
        curveB = 0.0f,
        curveC = 0.0f,
        curveD = 1.0f,
        amount = 0.0f,
        saturation = 1.0f,
        brightness = 0.0f,
        darker = 0.0f,
        darkerStart = 1.0f,
        darkerEnd = 1.0f,
    ),
    inner = GlassInner(
        bottom = 0.0f,
        tint = Color.Transparent,
        tintStrength = 0.0f,
        colorWhite = 0.0f,
        colorMix = 0.0f,
        colorPow = 1.0f,
        alpha = 1.0f,
    ),
    edge = GlassEdge(
        width = 0.0f,
        pow = 1.0f,
        thickness = 0.0f,
        reflectOffset = 0.0f,
    ),
    reflect = GlassReflect(
        lighten = 0.0f,
        strength = 0.0f,
    ),
    light = GlassLight(
        directionX = 0.0f,
        directionY = 0.0f,
        directionZ = -1.0f,
        intensity = 0.0f,
        oppositeIntensity = 0.0f,
        angleRange = 1.0f,
    ),
    refract = GlassRefract(ior = 1.0f),
    background = GlassBackground(
        saturation = 1.0f,
        brightness = 0.0f,
        burn = 0.0f,
        unShade = 1.0f,
    ),
    blur = GlassBlur(small = 0.0f, big = 0.0f),
)

/**
 * Xiaomi HyperOS Control Center "Soft Glass" (柔光玻璃) material recipe:
 * - Dark mode: deep creamy Gaussian diffusion (26dp) + pure neutral satin graphite mist
 *   (#242424 over pure black, #343434 over dark cards, zero blue cast, comfortable on OLED).
 * - Light mode: airy cool-pearl translucent satin glass (14dp blur + subtle cool-silver tint)
 *   so it reads clearly as luminous frosted glass rather than flat milky-white Light Frosted.
 */
@Composable
internal fun softGlassMaterial(dark: Boolean): GlassMaterial = remember(dark) {
    if (dark) {
        GlassMaterial(
            blurRadius = 26.dp,
            first = GlassColorLayer(
                color = Color(0x6E2A2A2A),
                mode = GlassColorBlendMode.SrcOver
            ),
            second = GlassColorLayer(
                color = Color(0x12FFFFFF),
                mode = GlassColorBlendMode.PlusLighter
            )
        )
    } else {
        GlassMaterial(
            blurRadius = 14.dp,
            first = GlassColorLayer(
                color = Color(0x3CDDE3EE),
                mode = GlassColorBlendMode.SrcOver
            ),
            second = GlassColorLayer(
                color = Color(0x42FFFFFF),
                mode = GlassColorBlendMode.SoftLight
            )
        )
    }
}

/**
 * Rim stroke for Soft Glass: in dark mode uses Miuix's crisp silver-white edge stroke;
 * in light mode uses a delicate cool-silver bevel edge so the glass contour stays
 * clearly visible against pure white cards (white-on-white strokes vanish).
 */
@Composable
internal fun softGlassStroke(dark: Boolean): EdgeStroke = remember(dark) {
    if (dark) {
        GlassEdgeStrokes.forTheme(isDark = true)
    } else {
        EdgeStroke(
            width = 1.0.dp,
            bevel = 1.4.dp,
            color = Color(0x2E647084),
            primary = EdgeLightSource(
                x = 0.12f,
                y = 0.10f,
                z = 0.25f,
                color = Color.White.copy(alpha = 0.95f),
                intensity = 1.45f
            ),
            secondary = EdgeLightSource(
                x = 0.88f,
                y = 0.90f,
                z = 0.25f,
                color = Color(0x526E7B90),
                intensity = 1.25f
            )
        )
    }
}

@OptIn(InternalGraphicsResourceApi::class)
@Composable
internal fun barBlurModifier(
    backdrop: LayerBackdrop?,
    dark: Boolean,
    target: BarBlurTarget
): Modifier {
    if (backdrop == null) return Modifier
    val material = LocalBarMaterialStyle.current
    val floating = target == BarBlurTarget.FloatingBar
    val baseColor = if (floating) {
        MiuixTheme.colorScheme.surfaceContainer
    } else {
        MiuixTheme.colorScheme.surface
    }
    val shape: Shape = if (floating) {
        RoundedCornerShape(FloatingToolbarDefaults.CornerRadius)
    } else {
        RectangleShape
    }

    return when (material) {
        BarMaterialStyle.LightFrosted -> {
            val tintAlpha = when {
                floating && dark -> 0.72f
                floating -> 0.76f
                dark -> 0.68f
                else -> 0.74f
            }
            val colors = remember(baseColor, tintAlpha) {
                BlurColors(
                    blendColors = listOf(
                        BlendColorEntry(baseColor.copy(alpha = tintAlpha), BlurBlendMode.SrcOver)
                    ),
                    brightness = 0f,
                    contrast = 1.02f,
                    saturation = 1.12f
                )
            }
            Modifier.textureBlur(
                backdrop = backdrop,
                shape = shape,
                blurRadius = 22f,
                noiseCoefficient = 0.008f,
                colors = colors
            )
        }
        BarMaterialStyle.SoftGlass -> {
            val airyGlassMaterial = softGlassMaterial(dark)
            when (target) {
                BarBlurTarget.FloatingBar -> {
                    val stroke = softGlassStroke(dark)
                    Modifier.glass(
                        backdrop = backdrop,
                        shape = GlassCapsule,
                        material = airyGlassMaterial,
                        stroke = stroke,
                        shading = false
                    )
                }
                BarBlurTarget.BottomBar -> {
                    val flatShape = remember { GlassShape(0.dp) }
                    val topRimBrush = remember(dark) {
                        val centerAlpha = if (dark) 0.34f else 0.78f
                        val sideAlpha = if (dark) 0.14f else 0.40f
                        Brush.horizontalGradient(
                            0f to Color.White.copy(alpha = sideAlpha),
                            0.5f to Color.White.copy(alpha = centerAlpha),
                            1f to Color.White.copy(alpha = sideAlpha)
                        )
                    }
                    Modifier
                        .glass(
                            backdrop = backdrop,
                            shape = flatShape,
                            material = airyGlassMaterial,
                            stroke = null,
                            shading = false
                        )
                        .drawBehind {
                            val strokePx = 0.75.dp.toPx()
                            drawLine(
                                brush = topRimBrush,
                                start = Offset(0f, strokePx * 0.5f),
                                end = Offset(size.width, strokePx * 0.5f),
                                strokeWidth = strokePx
                            )
                        }
                }
                BarBlurTarget.TopBar -> {
                    // Airy progressive blur band + lighter seamless top scrim (no hard bottom edge)
                    val surfaceColor = MiuixTheme.colorScheme.surface
                    val scrimBrush = remember(surfaceColor, dark) {
                        val topAlpha = if (dark) 0.42f else 0.48f
                        Brush.verticalGradient(
                            0f to surfaceColor.copy(alpha = topAlpha),
                            0.25f to surfaceColor.copy(alpha = topAlpha * 0.82f),
                            0.55f to surfaceColor.copy(alpha = topAlpha * 0.48f),
                            0.82f to surfaceColor.copy(alpha = topAlpha * 0.15f),
                            1f to Color.Transparent
                        )
                    }
                    Modifier
                        .progressiveTextureBlurBand(
                            backdrop = backdrop,
                            shape = RectangleShape,
                            gradient = ProgressiveBlur.Top,
                            blurRadius = 14f
                        )
                        .drawBehind {
                            drawRect(brush = scrimBrush)
                        }
                }
            }
        }
        BarMaterialStyle.LiquidGlass -> {
            when (target) {
                BarBlurTarget.FloatingBar -> {
                    val liquidStyle = remember(dark) { liquidGlassNavStyle(dark) }
                    val stroke = remember(dark) { GlassEdgeStrokes.forTheme(isDark = dark) }
                    Modifier.glass(
                        backdrop = backdrop,
                        shape = GlassCapsule,
                        style = liquidStyle,
                        material = null,
                        stroke = stroke,
                        shading = true
                    )
                }
                BarBlurTarget.BottomBar -> {
                    val liquidFlatMaterial = remember(dark) {
                        GlassMaterial(
                            blurRadius = 5.dp,
                            first = GlassColorLayer(
                                color = if (dark) Color(0x10000000) else Color(0x04000000),
                                mode = GlassColorBlendMode.PlusDarker
                            ),
                            second = GlassColorLayer(
                                color = if (dark) Color(0x28565656) else Color(0x38FFFFFF),
                                mode = GlassColorBlendMode.SoftLight
                            )
                        )
                    }
                    val flatShape = remember { GlassShape(0.dp) }
                    val topRimBrush = remember(dark) {
                        val centerAlpha = if (dark) 0.50f else 0.88f
                        val sideAlpha = if (dark) 0.20f else 0.48f
                        Brush.horizontalGradient(
                            0f to Color.White.copy(alpha = sideAlpha),
                            0.5f to Color.White.copy(alpha = centerAlpha),
                            1f to Color.White.copy(alpha = sideAlpha)
                        )
                    }
                    val topSheenBrush = remember(dark) {
                        Brush.verticalGradient(
                            0f to Color.White.copy(alpha = if (dark) 0.11f else 0.24f),
                            1f to Color.Transparent
                        )
                    }
                    Modifier
                        .glass(
                            backdrop = backdrop,
                            shape = flatShape,
                            material = liquidFlatMaterial,
                            stroke = null,
                            shading = false
                        )
                        .drawBehind {
                            val strokePx = 0.9.dp.toPx()
                            val sheenH = 10.dp.toPx().coerceAtMost(size.height)
                            drawRect(
                                brush = topSheenBrush,
                                size = size.copy(height = sheenH)
                            )
                            drawLine(
                                brush = topRimBrush,
                                start = Offset(0f, strokePx * 0.5f),
                                end = Offset(size.width, strokePx * 0.5f),
                                strokeWidth = strokePx
                            )
                        }
                }
                BarBlurTarget.TopBar -> {
                    val surfaceColor = MiuixTheme.colorScheme.surface
                    val scrimBrush = remember(surfaceColor, dark) {
                        val topAlpha = if (dark) 0.30f else 0.36f
                        Brush.verticalGradient(
                            0f to surfaceColor.copy(alpha = topAlpha),
                            0.28f to surfaceColor.copy(alpha = topAlpha * 0.78f),
                            0.60f to surfaceColor.copy(alpha = topAlpha * 0.38f),
                            0.85f to surfaceColor.copy(alpha = topAlpha * 0.10f),
                            1f to Color.Transparent
                        )
                    }
                    Modifier
                        .progressiveTextureBlurBand(
                            backdrop = backdrop,
                            shape = RectangleShape,
                            gradient = ProgressiveBlur.Top,
                            blurRadius = 10f
                        )
                        .drawBehind {
                            drawRect(brush = scrimBrush)
                        }
                }
            }
        }
    }
}

internal fun Modifier.glassTouchGlow(
    enabled: Boolean,
    isLiquid: Boolean,
    dark: Boolean
): Modifier {
    if (!enabled) return this
    return composed {
        var touchPos by remember { mutableStateOf(Offset.Unspecified) }
        var isTouching by remember { mutableStateOf(false) }
        val glowAlpha = remember { Animatable(0f) }

        LaunchedEffect(isTouching) {
            glowAlpha.animateTo(
                targetValue = if (isTouching) 1f else 0f,
                animationSpec = tween(durationMillis = if (isTouching) 110 else 260)
            )
        }

        this
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val active = event.changes.firstOrNull { it.pressed }
                        if (active != null) {
                            touchPos = active.position
                            isTouching = true
                        } else if (isTouching) {
                            isTouching = false
                        }
                    }
                }
            }
            .drawWithContent {
                drawContent()
                val alpha = glowAlpha.value
                val center = touchPos
                if (alpha <= 0.004f || center == Offset.Unspecified || size.width <= 1f || size.height <= 1f) {
                    return@drawWithContent
                }
                val radius = (if (isLiquid) 84.dp else 72.dp).toPx()
                val corner = CornerRadius(size.height * 0.5f, size.height * 0.5f)
                val coreAlpha = (if (dark) (if (isLiquid) 0.34f else 0.24f) else (if (isLiquid) 0.44f else 0.32f)) * alpha
                val midAlpha = coreAlpha * 0.42f
                val glowColor = if (dark) Color.White else Color(0xFFFFFFFF)

                drawRoundRect(
                    brush = Brush.radialGradient(
                        0f to glowColor.copy(alpha = coreAlpha),
                        0.45f to glowColor.copy(alpha = midAlpha),
                        1f to Color.Transparent,
                        center = center,
                        radius = radius
                    ),
                    cornerRadius = corner
                )

                val strokePx = (if (isLiquid) 1.4.dp else 1.1.dp).toPx()
                val rimAlpha = (if (dark) (if (isLiquid) 0.72f else 0.50f) else (if (isLiquid) 0.85f else 0.60f)) * alpha
                drawRoundRect(
                    brush = Brush.radialGradient(
                        0f to glowColor.copy(alpha = rimAlpha),
                        0.72f to glowColor.copy(alpha = rimAlpha * 0.28f),
                        1f to Color.Transparent,
                        center = center,
                        radius = radius * 1.25f
                    ),
                    cornerRadius = corner,
                    style = Stroke(width = strokePx)
                )
            }
    }
}

/**
 * Crisp dual-corner specular glass rim stroke for Liquid Glass popups:
 * continuous silver-white perimeter with bright top-left and bottom-right
 * specular catchlights so the glass edge stays unmistakably sharp over dark UI.
 */
@Composable
internal fun liquidGlassPopupStroke(dark: Boolean): EdgeStroke = remember(dark) {
    if (dark) {
        EdgeStroke(
            width = 1.0.dp,
            bevel = 1.4.dp,
            color = Color.White.copy(alpha = 0.22f),
            primary = EdgeLightSource(
                x = 0.10f,
                y = 0.08f,
                z = 0.25f,
                color = Color.White.copy(alpha = 0.88f),
                intensity = 1.55f
            ),
            secondary = EdgeLightSource(
                x = 0.90f,
                y = 0.92f,
                z = 0.25f,
                color = Color.White.copy(alpha = 0.70f),
                intensity = 1.35f
            )
        )
    } else {
        EdgeStroke(
            width = 1.0.dp,
            bevel = 1.4.dp,
            color = Color.White.copy(alpha = 0.42f),
            primary = EdgeLightSource(
                x = 0.10f,
                y = 0.08f,
                z = 0.25f,
                color = Color.White.copy(alpha = 0.95f),
                intensity = 1.50f
            ),
            secondary = EdgeLightSource(
                x = 0.90f,
                y = 0.92f,
                z = 0.25f,
                color = Color.White.copy(alpha = 0.78f),
                intensity = 1.25f
            )
        )
    }
}

@OptIn(InternalGraphicsResourceApi::class)
@Composable
internal fun appGlassPopupVisuals(dark: Boolean): GlassPopupVisuals {
    val material = LocalBarMaterialStyle.current
    val baseColor = MiuixTheme.colorScheme.surfaceContainer
    return when (material) {
        BarMaterialStyle.LightFrosted -> {
            val frostedMat = remember(baseColor, dark) {
                GlassMaterial(
                    blurRadius = 28.dp,
                    first = GlassColorLayer(
                        color = baseColor.copy(alpha = if (dark) 0.76f else 0.86f),
                        mode = GlassColorBlendMode.SrcOver
                    )
                )
            }
            GlassPopupDefaults.visuals(
                style = neutralPassthroughGlassStyle,
                material = frostedMat,
                stroke = null,
                containerColor = baseColor
            )
        }
        BarMaterialStyle.SoftGlass -> {
            GlassPopupDefaults.visuals(
                style = neutralPassthroughGlassStyle,
                material = softGlassMaterial(dark),
                stroke = softGlassStroke(dark),
                containerColor = baseColor
            )
        }
        BarMaterialStyle.LiquidGlass -> {
            val liquidStyle = remember(dark) { liquidGlassPopupStyle(dark) }
            GlassPopupDefaults.visuals(
                style = liquidStyle,
                material = null,
                stroke = liquidGlassPopupStroke(dark),
                containerColor = baseColor
            )
        }
    }
}

@OptIn(InternalGraphicsResourceApi::class)
@Composable
internal fun popupSurfaceModifier(
    backdrop: LayerBackdrop?,
    dark: Boolean,
    shape: Shape
): Modifier {
    if (backdrop == null) return Modifier
    val material = LocalBarMaterialStyle.current
    val baseColor = MiuixTheme.colorScheme.surfaceContainer
    return when (material) {
        BarMaterialStyle.LightFrosted -> {
            val colors = remember(baseColor, dark) {
                BlurColors(
                    blendColors = listOf(
                        BlendColorEntry(
                            baseColor.copy(alpha = if (dark) 0.72f else 0.78f),
                            BlurBlendMode.SrcOver
                        )
                    ),
                    brightness = 0f,
                    contrast = 1.02f,
                    saturation = 1.12f
                )
            }
            Modifier.textureBlur(
                backdrop = backdrop,
                shape = shape,
                blurRadius = 22f,
                noiseCoefficient = 0.008f,
                colors = colors
            )
        }
        BarMaterialStyle.SoftGlass -> {
            val softMat = softGlassMaterial(dark)
            val glassShape = remember { GlassShape(16.dp) }
            val stroke = softGlassStroke(dark)
            Modifier.glass(
                backdrop = backdrop,
                shape = glassShape,
                material = softMat,
                stroke = stroke,
                shading = false
            )
        }
        BarMaterialStyle.LiquidGlass -> {
            val liquidStyle = remember(dark) { liquidGlassPopupStyle(dark) }
            val glassShape = remember { GlassShape(16.dp) }
            val stroke = liquidGlassPopupStroke(dark)
            Modifier.glass(
                backdrop = backdrop,
                shape = glassShape,
                style = liquidStyle,
                material = null,
                stroke = stroke,
                shading = true
            )
        }
    }
}

@Composable
internal fun AppDropdownPreference(
    title: String,
    items: List<String>,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true
) {
    val backdrop = LocalPopupBackdrop.current
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    if (backdrop != null) {
        GlassDropdownPreference(
            onSelectedIndexChange = onSelectedIndexChange,
            items = items,
            selectedIndex = selectedIndex,
            title = title,
            backdrop = backdrop,
            modifier = modifier,
            enabled = enabled,
            summary = summary,
            visuals = appGlassPopupVisuals(dark)
        )
    } else {
        WindowDropdownPreference(
            title = title,
            summary = summary,
            items = items,
            selectedIndex = selectedIndex,
            onSelectedIndexChange = onSelectedIndexChange,
            modifier = modifier,
            enabled = enabled
        )
    }
}
