package com.qingmoink.hypersidebar.ui

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader as AndroidRuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.FloatingToolbarDefaults
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurBlendMode
import top.yukonga.miuix.kmp.blur.BlurColors
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val LocalBarBlurEnabled = staticCompositionLocalOf { false }
internal val LocalBarMaterialStyle = staticCompositionLocalOf { BarMaterialStyle.LightFrosted }

internal enum class BarBlurTarget {
    FloatingBar,
    TopBar,
    BottomBar
}

private const val LIQUID_GLASS_PILL_AGSL = """
uniform shader content;
uniform float2 size;
uniform float cornerRadius;
uniform float refractStrength;
uniform float rimWidth;
uniform float rimStroke;
uniform float dispersion;
uniform float4 tintColor;
uniform float saturation;
uniform float isDark;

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
    float distFromEdge = max(-sd, 0.0);
    float2 n = gradRoundedBox(p, halfSize, r);

    float edgeT = clamp(1.0 - distFromEdge / max(rimWidth, 1.0), 0.0, 1.0);
    float curve = edgeT * edgeT * (3.0 - 2.0 * edgeT) * edgeT;
    float disp = refractStrength * curve;

    float2 posR = clamp(fragCoord - n * (disp * (1.0 + dispersion)), minP, maxP);
    float2 posG = clamp(fragCoord - n * disp, minP, maxP);
    float2 posB = clamp(fragCoord - n * (disp * (1.0 - dispersion)), minP, maxP);

    half rCh = content.eval(posR).r;
    half gCh = content.eval(posG).g;
    half bCh = content.eval(posB).b;
    half3 rgb = half3(rCh, gCh, bCh);

    half luma = dot(rgb, half3(0.2126, 0.7152, 0.0722));
    rgb = mix(half3(luma), rgb, half(saturation));
    rgb = mix(rgb, half3(tintColor.rgb), half(tintColor.a));

    float rimLine = smoothstep(rimStroke, 0.0, distFromEdge);
    float innerGlow = smoothstep(rimWidth * 0.65, 0.0, distFromEdge);
    float2 lightDir = normalize(float2(-0.62, -0.78));
    float spec1 = pow(max(dot(n, lightDir), 0.0), 1.8);
    float spec2 = pow(max(dot(n, -lightDir), 0.0), 2.4) * 0.65;
    float rimIntensity = rimLine * (0.34 + spec1 * 0.90 + spec2);
    float topSheen = smoothstep(size.y * 0.50, 0.0, fragCoord.y) * (isDark > 0.5 ? 0.04 : 0.14);

    half gloss = half(topSheen + innerGlow * (isDark > 0.5 ? 0.03 : 0.08) + rimIntensity * (isDark > 0.5 ? 0.48 : 0.80));
    rgb += half3(1.0) * gloss;

    return half4(clamp(rgb, half3(0.0), half3(1.0)), 1.0);
}
"""

private const val LIQUID_GLASS_BOTTOM_BAR_AGSL = """
uniform shader content;
uniform float2 size;
uniform float refractStrength;
uniform float rimWidth;
uniform float rimStroke;
uniform float dispersion;
uniform float4 tintColor;
uniform float saturation;
uniform float isDark;

half4 main(float2 fragCoord) {
    float2 minP = float2(1.0, 1.0);
    float2 maxP = max(size - float2(1.0, 1.0), minP);

    float distFromTop = max(fragCoord.y, 0.0);
    float edgeT = clamp(1.0 - distFromTop / max(rimWidth, 1.0), 0.0, 1.0);
    float curve = edgeT * edgeT * (3.0 - 2.0 * edgeT) * edgeT;
    float disp = refractStrength * curve;

    float2 n = float2(0.0, -1.0);
    float2 posR = clamp(fragCoord - n * (disp * (1.0 + dispersion)), minP, maxP);
    float2 posG = clamp(fragCoord - n * disp, minP, maxP);
    float2 posB = clamp(fragCoord - n * (disp * (1.0 - dispersion)), minP, maxP);

    half rCh = content.eval(posR).r;
    half gCh = content.eval(posG).g;
    half bCh = content.eval(posB).b;
    half3 rgb = half3(rCh, gCh, bCh);

    half luma = dot(rgb, half3(0.2126, 0.7152, 0.0722));
    rgb = mix(half3(luma), rgb, half(saturation));
    rgb = mix(rgb, half3(tintColor.rgb), half(tintColor.a));

    float nx = (fragCoord.x / max(size.x, 1.0)) * 2.0 - 1.0;
    float horizontalLight = 0.62 + 0.38 * (1.0 - nx * nx);
    float rimLine = smoothstep(rimStroke, 0.0, distFromTop) * horizontalLight;
    float innerSheen = smoothstep(rimWidth * 0.85, 0.0, distFromTop);

    half gloss = half(
        innerSheen * (isDark > 0.5 ? 0.05 : 0.14) +
        rimLine * (isDark > 0.5 ? 0.30 : 0.65)
    );
    rgb += half3(1.0) * gloss;

    return half4(clamp(rgb, half3(0.0), half3(1.0)), 1.0);
}
"""

private const val PROGRESSIVE_GLASS_TOP_BAR_AGSL = """
uniform shader content;
uniform float2 size;
uniform float maxBlur;
uniform float4 tintColor;
uniform float saturation;

half4 main(float2 fragCoord) {
    float2 minP = float2(1.0, 1.0);
    float2 maxP = max(size - float2(1.0, 1.0), minP);

    float rawT = clamp((size.y - fragCoord.y) / max(size.y, 1.0), 0.0, 1.0);
    float blurMask = smoothstep(0.0, 0.92, rawT);
    float radius = maxBlur * blurMask * blurMask;

    half3 rgb;
    if (radius < 0.35) {
        rgb = content.eval(clamp(fragCoord, minP, maxP)).rgb;
    } else {
        float angleOffset = fract(52.9829189 * fract(dot(fragCoord, float2(0.06711056, 0.00583715)))) * 6.2831853;

        half3 acc = content.eval(clamp(fragCoord, minP, maxP)).rgb * 1.4;
        float totalW = 1.4;

        float r1 = radius * 0.35;
        for (int i = 0; i < 6; i++) {
            float a = angleOffset + float(i) * 1.04719755;
            float2 o = float2(cos(a), sin(a)) * r1;
            acc += content.eval(clamp(fragCoord + o, minP, maxP)).rgb * 1.15;
            totalW += 1.15;
        }
        float r2 = radius * 0.68;
        for (int i = 0; i < 10; i++) {
            float a = angleOffset + 0.31415926 + float(i) * 0.62831853;
            float2 o = float2(cos(a), sin(a)) * r2;
            acc += content.eval(clamp(fragCoord + o, minP, maxP)).rgb * 0.85;
            totalW += 0.85;
        }
        float r3 = radius;
        for (int i = 0; i < 14; i++) {
            float a = angleOffset + 0.22439947 + float(i) * 0.44879895;
            float2 o = float2(cos(a), sin(a)) * r3;
            acc += content.eval(clamp(fragCoord + o, minP, maxP)).rgb * 0.50;
            totalW += 0.50;
        }
        rgb = acc / half(totalW);
    }

    float tintMask = smoothstep(0.0, 1.0, rawT);
    half luma = dot(rgb, half3(0.2126, 0.7152, 0.0722));
    rgb = mix(half3(luma), rgb, half(mix(1.0, saturation, tintMask)));
    rgb = mix(rgb, half3(tintColor.rgb), half(tintColor.a * tintMask * tintMask));

    return half4(clamp(rgb, half3(0.0), half3(1.0)), 1.0);
}
"""

internal fun isBarBlurSupported(): Boolean {
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        runCatching { isRuntimeShaderSupported() }.getOrDefault(false)
}

@Composable
internal fun rememberBarBackdrop(enabled: Boolean): LayerBackdrop? {
    if (!enabled || !isBarBlurSupported()) return null
    val surfaceColor = MiuixTheme.colorScheme.surface
    return rememberLayerBackdrop {
        drawRect(surfaceColor)
        drawContent()
    }
}

internal fun Modifier.barBackdropSource(backdrop: LayerBackdrop?): Modifier {
    return if (backdrop != null) this.layerBackdrop(backdrop) else this
}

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
                colors = colors,
                highlight = null
            )
        }
        BarMaterialStyle.SoftGlass -> {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return Modifier
            when (target) {
                BarBlurTarget.FloatingBar -> {
                    val pillShader = remember { AndroidRuntimeShader(LIQUID_GLASS_PILL_AGSL) }
                    val tint = if (dark) {
                        Color(0xFF141418).copy(alpha = 0.34f)
                    } else {
                        Color.White.copy(alpha = 0.24f)
                    }
                    Modifier.drawBackdrop(
                        backdrop = backdrop,
                        shape = { shape },
                        effects = {
                            val w = size.width
                            val h = size.height
                            if (w > 1f && h > 1f) {
                                val blurPx = 3.5.dp.toPx()
                                val cornerPx = FloatingToolbarDefaults.CornerRadius.toPx()
                                val rimPx = (h * 0.44f).coerceAtMost(24.dp.toPx())
                                val refractPx = 14.dp.toPx()
                                val strokePx = 1.15.dp.toPx()

                                pillShader.setFloatUniform("size", w, h)
                                pillShader.setFloatUniform("cornerRadius", cornerPx)
                                pillShader.setFloatUniform("refractStrength", refractPx)
                                pillShader.setFloatUniform("rimWidth", rimPx)
                                pillShader.setFloatUniform("rimStroke", strokePx)
                                pillShader.setFloatUniform("dispersion", 0.16f)
                                pillShader.setFloatUniform(
                                    "tintColor",
                                    tint.red,
                                    tint.green,
                                    tint.blue,
                                    tint.alpha
                                )
                                pillShader.setFloatUniform("saturation", if (dark) 1.32f else 1.40f)
                                pillShader.setFloatUniform("isDark", if (dark) 1f else 0f)

                                val blurFx = AndroidRenderEffect.createBlurEffect(
                                    blurPx,
                                    blurPx,
                                    Shader.TileMode.CLAMP
                                )
                                val glassFx = AndroidRenderEffect.createRuntimeShaderEffect(
                                    pillShader,
                                    "content"
                                )
                                renderEffect = AndroidRenderEffect.createChainEffect(glassFx, blurFx)
                                    .asComposeRenderEffect()
                            }
                        }
                    )
                }
                BarBlurTarget.BottomBar -> {
                    val bottomShader = remember { AndroidRuntimeShader(LIQUID_GLASS_BOTTOM_BAR_AGSL) }
                    val tint = if (dark) {
                        Color(0xFF141418).copy(alpha = 0.34f)
                    } else {
                        Color.White.copy(alpha = 0.26f)
                    }
                    Modifier.drawBackdrop(
                        backdrop = backdrop,
                        shape = { RectangleShape },
                        effects = {
                            val w = size.width
                            val h = size.height
                            if (w > 1f && h > 1f) {
                                val blurPx = 4.0.dp.toPx()
                                val rimPx = 18.dp.toPx()
                                val refractPx = 13.dp.toPx()
                                val strokePx = 1.0.dp.toPx()

                                bottomShader.setFloatUniform("size", w, h)
                                bottomShader.setFloatUniform("refractStrength", refractPx)
                                bottomShader.setFloatUniform("rimWidth", rimPx)
                                bottomShader.setFloatUniform("rimStroke", strokePx)
                                bottomShader.setFloatUniform("dispersion", 0.14f)
                                bottomShader.setFloatUniform(
                                    "tintColor",
                                    tint.red,
                                    tint.green,
                                    tint.blue,
                                    tint.alpha
                                )
                                bottomShader.setFloatUniform("saturation", if (dark) 1.32f else 1.40f)
                                bottomShader.setFloatUniform("isDark", if (dark) 1f else 0f)

                                val blurFx = AndroidRenderEffect.createBlurEffect(
                                    blurPx,
                                    blurPx,
                                    Shader.TileMode.CLAMP
                                )
                                val glassFx = AndroidRenderEffect.createRuntimeShaderEffect(
                                    bottomShader,
                                    "content"
                                )
                                renderEffect = AndroidRenderEffect.createChainEffect(glassFx, blurFx)
                                    .asComposeRenderEffect()
                            }
                        }
                    )
                }
                BarBlurTarget.TopBar -> {
                    val topShader = remember { AndroidRuntimeShader(PROGRESSIVE_GLASS_TOP_BAR_AGSL) }
                    val surfaceColor = MiuixTheme.colorScheme.surface
                    val edgeTint = surfaceColor.copy(alpha = if (dark) 0.62f else 0.72f)
                    Modifier.drawBackdrop(
                        backdrop = backdrop,
                        shape = { RectangleShape },
                        effects = {
                            val w = size.width
                            val h = size.height
                            if (w > 1f && h > 1f) {
                                topShader.setFloatUniform("size", w, h)
                                topShader.setFloatUniform("maxBlur", 16.dp.toPx())
                                topShader.setFloatUniform(
                                    "tintColor",
                                    edgeTint.red,
                                    edgeTint.green,
                                    edgeTint.blue,
                                    edgeTint.alpha
                                )
                                topShader.setFloatUniform("saturation", if (dark) 1.18f else 1.20f)

                                renderEffect = AndroidRenderEffect.createRuntimeShaderEffect(
                                    topShader,
                                    "content"
                                ).asComposeRenderEffect()
                            }
                        }
                    )
                }
            }
        }
    }
}
