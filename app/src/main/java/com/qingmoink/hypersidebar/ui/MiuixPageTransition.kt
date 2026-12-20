package com.qingmoink.hypersidebar.ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.view.RoundedCorner
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.squircle.absoluteSquircleClip
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Matches Miuix 0.9.3's official NavTransitionEasing (damped harmonic spring
 * curve with response = 0.8f, damping = 0.95f).
 */
@Immutable
private class MiuixNavTransitionEasing(
    response: Float,
    damping: Float
) : Easing {
    private val r: Float
    private val w: Float
    private val c2: Float

    init {
        val omega = 2.0 * PI / response
        val k = omega * omega
        val c = damping * 4.0 * PI / response

        w = (sqrt(4.0 * k - c * c) / 2.0).toFloat()
        r = (-c / 2.0).toFloat()
        c2 = r / w
    }

    override fun transform(fraction: Float): Float {
        val t = fraction.toDouble()
        val decay = exp(r * t)
        return (decay * (-cos(w * t) + c2 * sin(w * t)) + 1.0).toFloat()
    }
}

private val MiuixNavEasing: Easing = MiuixNavTransitionEasing(response = 0.8f, damping = 0.95f)
private const val MIUIX_NAV_DURATION_MS = 500
private const val MIUIX_PREDICTIVE_COMMIT_MS = 320
private const val MIUIX_PREDICTIVE_CANCEL_MS = 280
private const val MIUIX_NAV_DIM_AMOUNT = 0.5f

@Composable
internal fun <T> MiuixPageTransition(
    targetState: T,
    depthOf: (T) -> Int,
    parentOf: (T) -> T?,
    predictiveBackEnabled: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit
) {
    val activity = LocalActivity.current
    val transitionState = remember { SeekableTransitionState(targetState) }
    val animScope = rememberCoroutineScope()
    var inPredictiveBack by remember { mutableStateOf(false) }
    var predictiveSession by remember { mutableIntStateOf(0) }
    var cancelJob by remember { mutableStateOf<Job?>(null) }
    val parentState = parentOf(targetState)

    BackHandler(enabled = !predictiveBackEnabled) {
        if (parentState != null) {
            onBack()
        } else {
            activity?.moveTaskToBack(false)
        }
    }

    PredictiveBackHandler(enabled = predictiveBackEnabled && parentState != null) { progress ->
        val parent = parentOf(targetState) ?: return@PredictiveBackHandler
        val current = targetState
        cancelJob?.cancel()
        cancelJob = null
        val session = ++predictiveSession
        var hasSeeked = false
        try {
            progress.collect { backEvent ->
                if (!hasSeeked) {
                    inPredictiveBack = true
                    hasSeeked = true
                }
                val fraction = backEvent.progress.coerceIn(0f, 0.99f)
                transitionState.seekTo(fraction = fraction, targetState = parent)
            }
            onBack()
        } catch (e: CancellationException) {
            if (hasSeeked) {
                cancelJob = animScope.launch {
                    try {
                        val startFraction = transitionState.fraction
                        if (startFraction > 0.001f) {
                            val durationMs = (
                                MIUIX_PREDICTIVE_CANCEL_MS * startFraction.coerceIn(0.4f, 1f)
                                ).toInt()
                            val anim = TargetBasedAnimation(
                                animationSpec = tween(
                                    durationMillis = durationMs,
                                    easing = MiuixNavEasing
                                ),
                                typeConverter = Float.VectorConverter,
                                initialValue = startFraction,
                                targetValue = 0f
                            )
                            var startNanos = -1L
                            while (true) {
                                val (value, finished) = withFrameNanos { frameNanos ->
                                    if (startNanos < 0L) startNanos = frameNanos
                                    val playTimeNanos = frameNanos - startNanos
                                    val done = playTimeNanos >= anim.durationNanos
                                    val v = if (done) {
                                        0f
                                    } else {
                                        anim.getValueFromNanos(playTimeNanos).coerceIn(0f, 1f)
                                    }
                                    v to done
                                }
                                transitionState.seekTo(fraction = value, targetState = parent)
                                if (finished) break
                            }
                        }
                        transitionState.snapTo(current)
                    } finally {
                        if (predictiveSession == session) {
                            inPredictiveBack = false
                        }
                    }
                }
            } else if (predictiveSession == session) {
                inPredictiveBack = false
            }
            throw e
        }
    }

    LaunchedEffect(targetState) {
        cancelJob?.cancel()
        cancelJob = null
        val session = predictiveSession
        if (transitionState.targetState != targetState || transitionState.currentState != targetState) {
            if (inPredictiveBack && transitionState.targetState == targetState) {
                transitionState.animateTo(
                    targetState = targetState,
                    animationSpec = tween(
                        durationMillis = MIUIX_PREDICTIVE_COMMIT_MS,
                        easing = MiuixNavEasing
                    )
                )
            } else {
                inPredictiveBack = false
                transitionState.animateTo(targetState)
            }
        }
        if (predictiveSession == session) {
            inPredictiveBack = false
        }
    }
    val transition = rememberTransition(transitionState, label = "miuixPageTransition")

    transition.AnimatedContent(
        modifier = modifier.fillMaxSize(),
        transitionSpec = {
            val isForward = depthOf(this.targetState) >= depthOf(this.initialState)
            val targetZIndex = depthOf(this.targetState).toFloat()
            val animSpec = tween<androidx.compose.ui.unit.IntOffset>(
                durationMillis = MIUIX_NAV_DURATION_MS,
                easing = if (inPredictiveBack && !isForward) LinearEasing else MiuixNavEasing
            )
            if (isForward) {
                ContentTransform(
                    targetContentEnter = slideInHorizontally(
                        initialOffsetX = { it },
                        animationSpec = animSpec
                    ),
                    initialContentExit = slideOutHorizontally(
                        targetOffsetX = { -it / 4 },
                        animationSpec = animSpec
                    ),
                    targetContentZIndex = targetZIndex
                )
            } else {
                ContentTransform(
                    targetContentEnter = slideInHorizontally(
                        initialOffsetX = { -it / 4 },
                        animationSpec = animSpec
                    ),
                    initialContentExit = slideOutHorizontally(
                        targetOffsetX = { it },
                        animationSpec = animSpec
                    ),
                    targetContentZIndex = targetZIndex
                )
            }
        }
    ) { page ->
        val isSettled = transition.currentState == transition.targetState
        val currentDepth = depthOf(transition.currentState)
        val targetDepth = depthOf(transition.targetState)
        val pageDepth = depthOf(page)
        val topDepth = maxOf(currentDepth, targetDepth)
        val isTopPage = !isSettled && pageDepth > minOf(currentDepth, targetDepth) && currentDepth != targetDepth
        val isBottomPage = !isSettled && pageDepth < topDepth

        val roundedModifier = if (isTopPage) {
            val corner = if (!isInMultiWindowMode()) getSystemCornerRadius() else 0.dp
            if (corner > 0.dp) {
                Modifier.absoluteSquircleClip(
                    topLeft = corner,
                    topRight = 0.dp,
                    bottomRight = 0.dp,
                    bottomLeft = corner
                )
            } else {
                Modifier
            }
        } else {
            Modifier
        }

        val blockInputModifier = if (!isSettled && page != transition.targetState) {
            remember {
                Modifier.pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                            event.changes.fastForEach { it.consume() }
                        }
                    }
                }
            }
        } else {
            Modifier
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(roundedModifier)
                .then(blockInputModifier)
        ) {
            content(page)

            if (isBottomPage) {
                val isExitingPage = page == transition.currentState
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val settled = transition.currentState == transition.targetState
                            alpha = if (!settled) {
                                val progress = if (inPredictiveBack) {
                                    transitionState.fraction
                                } else {
                                    MiuixNavEasing.transform(transitionState.fraction)
                                }
                                if (isExitingPage) {
                                    progress * MIUIX_NAV_DIM_AMOUNT
                                } else {
                                    (1f - progress) * MIUIX_NAV_DIM_AMOUNT
                                }
                            } else {
                                0f
                            }
                        }
                        .background(Color.Black)
                )
            }
        }
    }
}

@Composable
private fun isInMultiWindowMode(): Boolean {
    val activity = LocalActivity.current
    return activity?.isInMultiWindowMode == true
}

@SuppressLint("NewApi")
@Composable
private fun getSystemCornerRadius(): Dp {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val insets = LocalView.current.rootWindowInsets

    val roundedCornerRadius = remember(context, insets) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            insets?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius
                ?.takeIf { it > 0 }
                ?: getCornerRadiusBottom(context)
        } else {
            getCornerRadiusBottom(context)
        }
    }
    return (roundedCornerRadius / density).dp
}

@SuppressLint("DiscouragedApi")
private fun getCornerRadiusBottom(context: Context): Int {
    val resourceId = context.resources.getIdentifier("rounded_corner_radius_bottom", "dimen", "android")
    return if (resourceId > 0) context.resources.getDimensionPixelSize(resourceId) else 0
}
