package com.qingmoink.hypersidebar.ui

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader as AndroidRuntimeShader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.glass.glass
import top.yukonga.miuix.kmp.glass.glassShadow
import top.yukonga.miuix.kmp.material.GlassBackground
import top.yukonga.miuix.kmp.material.GlassBlend
import top.yukonga.miuix.kmp.material.GlassBlur
import top.yukonga.miuix.kmp.material.GlassCapsule
import top.yukonga.miuix.kmp.material.GlassEdge
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.material.GlassInner
import top.yukonga.miuix.kmp.material.GlassLight
import top.yukonga.miuix.kmp.material.GlassReflect
import top.yukonga.miuix.kmp.material.GlassRefract
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassStyle
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Real-time AGSL convex liquid-glass droplet lens shader (Android 13+ / API 33+).
 *
 * Performs genuine optical refraction, center convex magnification, vivid RGB
 * chromatic dispersion (prismatic rainbow fringes along the curved glass bevel),
 * and dual-light Fresnel specular rim lighting over the live icons & backdrop
 * underneath the sliding droplet.
 */
private const val LIQUID_DROPLET_LENS_AGSL = """
uniform shader content;
uniform float2 size;
uniform float rimWidth;
uniform float refractStrength;
uniform float dispersion;
uniform float zoom;
uniform float rimStroke;
uniform float morph;
uniform float isDark;

float sdCapsule(float2 p, float2 halfSize, float r) {
    float2 q = abs(p) - halfSize + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

float2 gradCapsule(float2 p, float2 halfSize, float r) {
    float eps = 1.0;
    float dx = sdCapsule(p + float2(eps, 0.0), halfSize, r) - sdCapsule(p - float2(eps, 0.0), halfSize, r);
    float dy = sdCapsule(p + float2(0.0, eps), halfSize, r) - sdCapsule(p - float2(0.0, eps), halfSize, r);
    float2 g = float2(dx, dy);
    return g / (length(g) + 0.0001);
}

half4 main(float2 fragCoord) {
    float2 halfSize = size * 0.5;
    float r = min(halfSize.x, halfSize.y);
    float2 p = fragCoord - halfSize;
    float sd = sdCapsule(p, halfSize, r);
    if (sd > 0.75) {
        return half4(0.0);
    }

    float aa = smoothstep(0.75, -0.75, sd);
    float distIn = max(-sd, 0.0);
    float2 n = gradCapsule(p, halfSize, r);

    // Gentle convex dome magnification toward center of the liquid droplet
    float2 zoomedCoord = halfSize + p / max(zoom, 1.0);

    // Curved glass rim refraction profile (razor-sharp center, crisp steep bend right at the lip)
    float edgeT = clamp(1.0 - distIn / max(rimWidth, 1.0), 0.0, 1.0);
    float curve = edgeT * edgeT * edgeT;
    float2 domeDir = normalize(n * 0.86 + (p / (length(p) + 1.0)) * 0.14);
    float disp = refractStrength * curve;

    float2 minP = float2(1.0, 1.0);
    float2 maxP = max(size - float2(1.0, 1.0), minP);

    // Chromatic dispersion: R refracts most, G middle, B least -> vivid rainbow prism fringe
    float2 posR = clamp(zoomedCoord - domeDir * (disp * (1.0 + dispersion)), minP, maxP);
    float2 posG = clamp(zoomedCoord - domeDir * disp, minP, maxP);
    float2 posB = clamp(zoomedCoord - domeDir * (disp * (1.0 - dispersion)), minP, maxP);

    half4 sR = content.eval(posR);
    half4 sG = content.eval(posG);
    half4 sB = content.eval(posB);
    half3 rgb = half3(sR.r, sG.g, sB.b);

    // Slight optical color vibrancy boost inside the liquid lens
    half luma = dot(rgb, half3(0.2126, 0.7152, 0.0722));
    rgb = mix(half3(luma), rgb, half(1.08 + 0.16 * morph));

    // Resting translucent pill tint vs expanded crystal-clear liquid droplet:
    // - Dark mode: soft bright translucent pill at rest -> clear crystal lens on morph
    // - Light mode: unmistakable soft cool-gray pill (#E5E6EA) at rest -> crystal-clear
    //   elevated lens with crisp cool-silver outer edge contour on morph
    if (isDark > 0.5) {
        float restTint = (1.0 - morph) * 0.11;
        float activeTint = morph * 0.04;
        rgb = mix(rgb, half3(1.0), half(restTint + activeTint));
    } else {
        float restGray = (1.0 - morph) * 0.115;
        rgb = mix(rgb, half3(0.08, 0.10, 0.14), half(restGray));
        float activeLift = morph * 0.18;
        rgb = mix(rgb, half3(1.0), half(activeLift));
    }

    // Dual-light Fresnel specular rim + subtle inner liquid caustic glow
    float rimLine = smoothstep(rimStroke, 0.0, distIn);
    float innerHalo = smoothstep(rimWidth * 0.55, 0.0, distIn);
    float2 light1 = normalize(float2(-0.55, -0.83));
    float2 light2 = normalize(float2(0.58, 0.81));
    float spec1 = pow(max(dot(n, light1), 0.0), 1.6);
    float spec2 = pow(max(dot(n, light2), 0.0), 2.1) * 0.72;

    if (isDark > 0.5) {
        float rimPower = (0.34 + spec1 * 0.78 + spec2 * 0.58) * mix(0.65, 1.15, morph);
        float topDomeSheen = smoothstep(size.y * 0.52, 0.0, fragCoord.y) *
            0.06 * mix(0.6, 1.0, morph);
        half gloss = half(
            topDomeSheen +
            innerHalo * 0.05 * morph +
            rimLine * rimPower * 0.62
        );
        rgb = clamp(rgb + half3(0.97, 0.98, 1.0) * gloss, half3(0.0), half3(1.0));
    } else {
        // Light mode: crisp cool-silver bevel contour + subtle inner white catchlight
        // so both the resting gray pill and expanded liquid droplet stay sharp on white UI
        float outerContour = smoothstep(rimStroke * 1.15, 0.0, distIn);
        float innerCatchlight = smoothstep(rimStroke * 2.4, rimStroke * 0.8, distIn) *
            smoothstep(0.0, rimStroke * 0.8, distIn);
        float contourAlpha = mix(0.11, 0.24, morph) * (0.65 + 0.35 * (1.0 - spec1));
        rgb = mix(rgb, half3(0.32, 0.36, 0.44), half(outerContour * contourAlpha));
        rgb = clamp(
            rgb + half3(1.0) * half(innerCatchlight * (0.45 + spec1 * 0.45) * mix(0.25, 0.85, morph)),
            half3(0.0),
            half3(1.0)
        );
    }

    return half4(rgb * half(aa), half(aa));
}
"""

/**
 * Optical liquid-glass style built for real `shading = true` refraction
 * via `miuix-glass` on Android 13+ (works identically on HyperOS 2, 3, and 4).
 */
internal fun liquidGlassNavStyle(dark: Boolean): GlassStyle = GlassStyle(
    blend = GlassBlend(
        curveA = 0.55f,
        curveB = 0.65f,
        curveC = 0.0f,
        curveD = 0.85f,
        amount = 0.24f,
        saturation = 1.75f,
        brightness = if (dark) 0.03f else 0.05f,
        darker = if (dark) 0.03f else 0.02f,
        darkerStart = 0.60f,
        darkerEnd = 0.85f,
    ),
    inner = GlassInner(
        bottom = if (dark) 0.08f else 0.14f,
        tint = if (dark) Color(0.78f, 0.84f, 0.94f) else Color(1.0f, 1.0f, 1.0f),
        tintStrength = if (dark) 0.10f else 0.34f,
        colorWhite = if (dark) 0.14f else 0.36f,
        colorMix = if (dark) 0.20f else 0.44f,
        colorPow = if (dark) 1.04f else 1.0f,
        alpha = 1.0f,
    ),
    edge = GlassEdge(
        width = 50.0f,
        pow = 2.5f,
        thickness = 100.0f,
        reflectOffset = 680.0f,
    ),
    reflect = GlassReflect(
        lighten = 1.35f,
        strength = 0.92f,
    ),
    light = GlassLight(
        directionX = -0.4f,
        directionY = 0.6f,
        directionZ = -0.8f,
        intensity = if (dark) 3.1f else 1.75f,
        oppositeIntensity = if (dark) 1.6f else 0.95f,
        angleRange = 1.55f,
    ),
    refract = GlassRefract(ior = 3.4f),
    background = GlassBackground(
        saturation = 1.65f,
        brightness = if (dark) 0.02f else 0.02f,
        burn = 0.0f,
        unShade = 0.0f,
    ),
    blur = GlassBlur(small = if (dark) 10.0f else 15.0f, big = 320.0f),
)

/**
 * Optical liquid-glass style specifically tuned for floating dropdown popups:
 * crystal-clear low-haze lens with pronounced curved-edge refraction, bright
 * dual-source specular rim lighting, and zero dark-mode black crush.
 */
internal fun liquidGlassPopupStyle(dark: Boolean): GlassStyle = GlassStyle(
    blend = GlassBlend(
        curveA = 0.55f,
        curveB = 0.68f,
        curveC = 0.0f,
        curveD = 0.88f,
        amount = 0.24f,
        saturation = 1.65f,
        brightness = if (dark) 0.04f else 0.05f,
        darker = if (dark) 0.04f else 0.02f,
        darkerStart = 0.62f,
        darkerEnd = 0.88f,
    ),
    inner = GlassInner(
        bottom = 0.12f,
        tint = if (dark) Color(0.14f, 0.15f, 0.17f) else Color(1.0f, 1.0f, 1.0f),
        tintStrength = if (dark) 0.26f else 0.18f,
        colorWhite = if (dark) 0.14f else 0.22f,
        colorMix = if (dark) 0.24f else 0.28f,
        colorPow = 1.02f,
        alpha = 1.0f,
    ),
    edge = GlassEdge(
        width = 52.0f,
        pow = 2.4f,
        thickness = 105.0f,
        reflectOffset = 720.0f,
    ),
    reflect = GlassReflect(
        lighten = 1.40f,
        strength = 0.95f,
    ),
    light = GlassLight(
        directionX = -0.45f,
        directionY = 0.55f,
        directionZ = -0.75f,
        intensity = if (dark) 3.8f else 2.2f,
        oppositeIntensity = if (dark) 2.2f else 1.25f,
        angleRange = 1.75f,
    ),
    refract = GlassRefract(ior = 3.5f),
    background = GlassBackground(
        saturation = 1.55f,
        brightness = if (dark) 0.02f else 0.02f,
        burn = 0.0f,
        unShade = 0.0f,
    ),
    blur = GlassBlur(small = 18.0f, big = 340.0f),
)

/**
 * Floating capsule navigation bar with an iOS 26 / AndroidLiquidGlass-style
 * magnifying, chromatically-dispersing liquid droplet lens indicator that
 * refracts live tab icons, labels, and scrolling backdrop pixels in real time
 * (works identically on HyperOS 2, 3, and 4 on Android 13+).
 */
@Composable
internal fun LiquidGlassNavigationBar(
    items: List<GlassNavigationItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    backdrop: Backdrop?,
    dark: Boolean,
    selectedColor: Color,
    unselectedColor: Color,
    capsuleMaxWidth: Dp = GlassNavigationBarDefaults.maxWidth(items.size),
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val clampedIndex = selectedIndex.coerceIn(0, items.lastIndex)
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val barHeight = 56.dp
    val overflowY = 9.dp
    val wrapperHeight = barHeight + overflowY * 2
    val overflowYPx = with(density) { overflowY.toPx() }
    val barHeightPx = with(density) { barHeight.toPx() }
    val horizontalInsetPx = with(density) { 4.dp.toPx() }

    var barWidthPx by remember { mutableIntStateOf(0) }
    var wrapperCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var dragging by remember { mutableStateOf(false) }
    var expandedDroplet by remember { mutableStateOf(false) }

    val indicatorLeft = remember { Animatable(0f) }
    val indicatorRight = remember { Animatable(0f) }
    var initialized by remember { mutableStateOf(false) }
    var dragVelocityBoost by remember { mutableFloatStateOf(0f) }

    fun animateToSlot(index: Int) {
        if (barWidthPx <= 0) return
        val innerW = (barWidthPx - horizontalInsetPx * 2f).coerceAtLeast(1f)
        val slotW = innerW / items.size
        val targetL = horizontalInsetPx + index * slotW
        val targetR = targetL + slotW
        val movingRight = targetL > indicatorLeft.value
        val leadingSpring = spring<Float>(dampingRatio = 0.72f, stiffness = 500f)
        val trailingSpring = spring<Float>(dampingRatio = 0.76f, stiffness = 270f)
        scope.launch {
            indicatorLeft.animateTo(
                targetL,
                if (movingRight) trailingSpring else leadingSpring
            )
        }
        scope.launch {
            indicatorRight.animateTo(
                targetR,
                if (movingRight) leadingSpring else trailingSpring
            )
        }
    }

    LaunchedEffect(clampedIndex, items.size) {
        snapshotFlow { barWidthPx }.collectLatest { width ->
            if (width <= 0 || dragging) return@collectLatest
            val innerW = (width - horizontalInsetPx * 2f).coerceAtLeast(1f)
            val slotW = innerW / items.size
            val targetL = horizontalInsetPx + clampedIndex * slotW
            val targetR = targetL + slotW
            if (!initialized) {
                indicatorLeft.snapTo(targetL)
                indicatorRight.snapTo(targetR)
                initialized = true
            } else {
                animateToSlot(clampedIndex)
            }
        }
    }

    val morph by animateFloatAsState(
        targetValue = if (expandedDroplet) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 380f),
        label = "liquidDropletMorph"
    )

    val outerBarLayer = rememberGraphicsLayer()
    val selectedLayer = rememberGraphicsLayer()
    val dropletLayer = rememberGraphicsLayer()
    val dropletShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { AndroidRuntimeShader(LIQUID_DROPLET_LENS_AGSL) }.getOrNull()
        } else {
            null
        }
    }

    val glassStyle = remember(dark) { liquidGlassNavStyle(dark) }
    val edgeStroke = remember(dark) { GlassEdgeStrokes.forTheme(isDark = dark) }
    val surfaceColor = MiuixTheme.colorScheme.surface
    val fallbackFill = MiuixTheme.colorScheme.surfaceContainer

    val barSurfaceModifier = if (backdrop != null) {
        Modifier
            .glassShadow(shape = GlassCapsule, shadow = GlassShadows.Float)
            .glass(
                backdrop = backdrop,
                shape = GlassCapsule,
                style = glassStyle,
                material = null,
                stroke = edgeStroke,
                shading = true
            )
            .then(
                if (!dark) {
                    Modifier.drawWithContent {
                        drawContent()
                        // Delicate cool-gray hairline rim so the light-mode floating pill
                        // stays cleanly separated from white cards underneath
                        val strokePx = 0.8.dp.toPx()
                        val cr = size.height * 0.5f
                        drawRoundRect(
                            color = Color.Black.copy(alpha = 0.08f),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(cr, cr),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokePx)
                        )
                    }
                } else {
                    Modifier
                }
            )
    } else {
        Modifier
            .glassShadow(shape = GlassCapsule, shadow = GlassShadows.Float)
            .clip(CircleShape)
            .background(fallbackFill)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = capsuleMaxWidth)
                .fillMaxWidth()
                .height(wrapperHeight)
                .onGloballyPositioned { wrapperCoords = it }
                .onSizeChanged { barWidthPx = it.width }
                .pointerInput(items.size) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val width = size.width.toFloat()
                        if (width <= horizontalInsetPx * 2f) return@awaitEachGesture
                        val innerW = width - horizontalInsetPx * 2f
                        val slotW = innerW / items.size

                        fun indexForX(x: Float): Int =
                            ((x - horizontalInsetPx) / slotW).toInt().coerceIn(0, items.lastIndex)

                        val minCenter = horizontalInsetPx + slotW * 0.5f
                        val maxCenter = horizontalInsetPx + innerW - slotW * 0.5f
                        val dragSlopPx = 6.dp.toPx()

                        var movedEnoughForFreeDrag = false
                        val startX = down.position.x
                        var lastX = startX
                        var targetIdx = indexForX(startX)
                        dragVelocityBoost = 0f

                        // Expand the magnifying liquid droplet only on long-press (>= 160ms) or drag
                        val longPressJob = scope.launch {
                            delay(160L)
                            dragging = true
                            expandedDroplet = true
                            val holdCenter = lastX.coerceIn(minCenter, maxCenter)
                            launch {
                                indicatorLeft.animateTo(
                                    holdCenter - slotW * 0.5f,
                                    spring(dampingRatio = 0.75f, stiffness = 620f)
                                )
                            }
                            launch {
                                indicatorRight.animateTo(
                                    holdCenter + slotW * 0.5f,
                                    spring(dampingRatio = 0.75f, stiffness = 620f)
                                )
                            }
                        }

                        var cancelled = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            if (change.isConsumed) {
                                cancelled = true
                                break
                            }
                            val cx = change.position.x
                            val dx = cx - lastX
                            lastX = cx
                            if (!movedEnoughForFreeDrag && abs(cx - startX) > dragSlopPx) {
                                movedEnoughForFreeDrag = true
                                longPressJob.cancel()
                                dragging = true
                                expandedDroplet = true
                            }
                            targetIdx = indexForX(cx)
                            if (movedEnoughForFreeDrag) {
                                val clampedCenter = cx.coerceIn(minCenter, maxCenter)
                                val stretch = (abs(dx) * 0.45f).coerceAtMost(14f)
                                dragVelocityBoost = stretch
                                val l = (clampedCenter - slotW * 0.5f - stretch * 0.35f)
                                    .coerceAtLeast(0f)
                                val r = (clampedCenter + slotW * 0.5f + stretch * 0.35f)
                                    .coerceAtMost(width)
                                scope.launch {
                                    indicatorLeft.snapTo(l)
                                    indicatorRight.snapTo(r)
                                }
                            }
                        }

                        longPressJob.cancel()
                        dragging = false
                        expandedDroplet = false
                        dragVelocityBoost = 0f
                        if (!cancelled) {
                            animateToSlot(targetIdx)
                            onSelect(targetIdx)
                        } else {
                            animateToSlot(clampedIndex)
                        }
                    }
                }
        ) {
            // Layer 1: Outer translucent glass bar (recorded into outerBarLayer AND drawn on screen)
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .height(barHeight)
                    .drawWithContent {
                        outerBarLayer.record {
                            this@drawWithContent.drawContent()
                        }
                        drawLayer(outerBarLayer)
                    }
                    .then(barSurfaceModifier)
                    .glassTouchGlow(enabled = true, isLiquid = true, dark = dark)
            )

            // Layer 2: Unselected tab icons & labels drawn on screen
            LiquidTabItemsRow(
                items = items,
                selectedIndex = clampedIndex,
                tint = unselectedColor,
                boldSelected = false,
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .height(barHeight)
            )

            // Layer 3: Accent-colored tab icons & labels recorded OFFSCREEN for the droplet lens
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .height(barHeight)
                    .drawWithContent {
                        selectedLayer.record {
                            this@drawWithContent.drawContent()
                        }
                    }
            ) {
                LiquidTabItemsRow(
                    items = items,
                    selectedIndex = clampedIndex,
                    tint = selectedColor,
                    boldSelected = true,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Layer 4: Real-time refractive magnifying + RGB-dispersing liquid droplet lens overlay
            Canvas(modifier = Modifier.fillMaxSize()) {
                val baseL = indicatorLeft.value
                val baseR = indicatorRight.value
                val baseW = (baseR - baseL).coerceAtLeast(0f)
                if (baseW <= 2f || size.width <= 2f) return@Canvas

                // Expand the droplet smoothly past the top & bottom bar edges when dragging/jumping
                val expandX = (5.dp.toPx() * morph) + dragVelocityBoost * 0.25f
                val restInsetY = 3.dp.toPx()
                val activeOverflowY = 7.dp.toPx()

                val dropW = (baseW + expandX * 2f).coerceIn(2f, size.width)
                val dropH = (barHeightPx - restInsetY * 2f) +
                    ((restInsetY + activeOverflowY) * 2f * morph)

                val centerX = (baseL + baseR) * 0.5f
                val dropX = (centerX - dropW * 0.5f).coerceIn(0f, (size.width - dropW).coerceAtLeast(0f))
                val dropY = (overflowYPx + barHeightPx * 0.5f - dropH * 0.5f)
                    .coerceIn(0f, (size.height - dropH).coerceAtLeast(0f))

                val intW = dropW.roundToInt().coerceAtLeast(2)
                val intH = dropH.roundToInt().coerceAtLeast(2)
                val coords = wrapperCoords?.takeIf { it.isAttached }

                dropletLayer.record(size = IntSize(intW, intH)) {
                    // Composite behind-bar live page backdrop + outer glass bar + accent-colored tabs
                    if (backdrop != null && coords != null) {
                        translate(left = -dropX, top = -dropY) {
                            with(backdrop) {
                                drawBackdrop(this@record, coords)
                            }
                        }
                    } else {
                        drawRect(surfaceColor)
                    }
                    translate(left = -dropX, top = overflowYPx - dropY) {
                        drawLayer(outerBarLayer)
                        drawLayer(selectedLayer)
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && dropletShader != null) {
                    val rimWidthPx = (6.dp.toPx() + 7.5.dp.toPx() * morph)
                    val refractPx = (3.5.dp.toPx() + 12.5.dp.toPx() * morph)
                    val disp = 0.04f + 0.16f * morph
                    val zoomFactor = 1.015f + 0.075f * morph
                    val strokePx = (0.9.dp.toPx() + 0.25.dp.toPx() * morph)

                    dropletShader.setFloatUniform("size", intW.toFloat(), intH.toFloat())
                    dropletShader.setFloatUniform("rimWidth", rimWidthPx)
                    dropletShader.setFloatUniform("refractStrength", refractPx)
                    dropletShader.setFloatUniform("dispersion", disp)
                    dropletShader.setFloatUniform("zoom", zoomFactor)
                    dropletShader.setFloatUniform("rimStroke", strokePx)
                    dropletShader.setFloatUniform("morph", morph)
                    dropletShader.setFloatUniform("isDark", if (dark) 1f else 0f)

                    dropletLayer.renderEffect = AndroidRenderEffect.createRuntimeShaderEffect(
                        dropletShader,
                        "content"
                    ).asComposeRenderEffect()
                } else {
                    dropletLayer.renderEffect = null
                }

                // Soft floating drop shadow under the magnified liquid droplet in light mode
                if (!dark && morph > 0.02f) {
                    val cr = dropH * 0.5f
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.09f * morph),
                        topLeft = androidx.compose.ui.geometry.Offset(dropX, dropY + 2.5.dp.toPx() * morph),
                        size = androidx.compose.ui.geometry.Size(dropW, dropH),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(cr, cr)
                    )
                }

                translate(left = dropX, top = dropY) {
                    drawLayer(dropletLayer)
                }
            }
        }
    }
}

@Composable
private fun LiquidTabItemsRow(
    items: List<GlassNavigationItem>,
    selectedIndex: Int,
    tint: Color,
    boldSelected: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEachIndexed { idx, item ->
            val isSelected = idx == selectedIndex
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .semantics {
                        role = Role.Tab
                        selected = isSelected
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = item.icon,
                    contentDescription = item.contentDescription ?: item.label,
                    modifier = Modifier.size(if (item.label != null) 24.dp else 26.dp),
                    tint = tint
                )
                if (item.label != null) {
                    Text(
                        text = item.label!!,
                        fontSize = 11.sp,
                        fontWeight = if (boldSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = tint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
