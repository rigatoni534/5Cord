package com.fivecord.ui.kit

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.composed

/**
 * Shows [content] for [current] and handles back to [backTarget]. While you swipe back, the screen
 * you'd land on is drawn underneath and the current one shrinks and slides away from the edge
 * you're swiping from, so you can see where back goes. Let go to finish the slide; swipe back
 * the other way to cancel. A plain back press (3-button navigation) uses [transitionSpec].
 */
@Composable
fun <T> PredictiveBackHost(
    current: T,
    backTarget: T,
    enabled: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = "predictiveBack",
    transitionSpec: AnimatedContentTransitionScope<T>.() -> ContentTransform,
    content: @Composable (T) -> Unit,
) {
    var progress by remember { mutableFloatStateOf(0f) }
    var fromLeft by remember { mutableStateOf(true) }
    var gesturing by remember { mutableStateOf(false) }
    // After a finished swipe the new screen is already on show, so skip the usual transition.
    var skipTransition by remember { mutableStateOf(false) }
    val exit = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val latestOnBack by rememberUpdatedState(onBack)

    PredictiveBackHandler(enabled) { events ->
        try {
            events.collect { e ->
                gesturing = true
                progress = e.progress
                fromLeft = e.swipeEdge == BackEventCompat.EDGE_LEFT
            }
            if (gesturing) exit.animateTo(1f, tween(170, easing = FastOutLinearInEasing))
            skipTransition = gesturing
            latestOnBack()
        } finally {
            gesturing = false
            progress = 0f
            scope.launch { exit.snapTo(0f) }
        }
    }
    LaunchedEffect(current) { skipTransition = false }

    val surface = MaterialTheme.colorScheme.surface
    val revealing = gesturing && enabled
    Box(modifier) {
        if (revealing) {
            // Where you'll go: slightly zoomed out and dimmed, coming forward as you swipe.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val reveal = maxOf(progress, exit.value)
                        val s = 0.94f + 0.06f * reveal
                        scaleX = s
                        scaleY = s
                    }
                    .background(surface),
            ) { content(backTarget) }
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 1f - maxOf(progress, exit.value) }
                    .background(Color.Black.copy(alpha = 0.3f)),
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (!revealing) return@graphicsLayer
                    val p = progress
                    val e = exit.value
                    val s = 1f - 0.12f * p
                    scaleX = s
                    scaleY = s
                    val dir = if (fromLeft) 1f else -1f
                    translationX = dir * (size.width * 0.05f * p + size.width * 0.9f * e)
                    alpha = 1f - e
                    shape = RoundedCornerShape((32 * p).dp)
                    clip = true
                    shadowElevation = 16.dp.toPx() * p
                }
                .then(if (revealing) Modifier.background(surface) else Modifier),
        ) {
            AnimatedContent(
                targetState = current,
                transitionSpec = {
                    if (skipTransition) EnterTransition.None togetherWith ExitTransition.None else transitionSpec()
                },
                label = label,
            ) { content(it) }
        }
    }
}

/**
 * Swipe right anywhere on a screen to leave it, the way back works from the edge: the page follows
 * your finger (shrinking a little, like predictive back) and lets go into [onLeave] past a third of
 * the width or on a fling; otherwise it springs back. Vertical scrolls and left swipes (reply)
 * pass through untouched: the gesture only claims a drag that starts clearly to the right.
 */
fun Modifier.swipeRightToLeave(enabled: Boolean = true, onLeave: () -> Unit): Modifier = composed {
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val leave by rememberUpdatedState(onLeave)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val slop = with(density) { 24.dp.toPx() }
    if (!enabled) return@composed this
    this
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val tracker = VelocityTracker()
                tracker.addPosition(down.uptimeMillis, down.position)
                var claimed = false
                var dx = 0f
                var dy = 0f
                while (true) {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) break
                    val d = ch.position - ch.previousPosition
                    dx += d.x; dy += d.y
                    tracker.addPosition(ch.uptimeMillis, ch.position)
                    if (!claimed) {
                        if (kotlin.math.abs(dy) > slop && kotlin.math.abs(dy) > kotlin.math.abs(dx)) return@awaitEachGesture
                        if (dx < -slop) return@awaitEachGesture
                        if (dx > slop && dx > 2 * kotlin.math.abs(dy)) claimed = true
                    }
                    if (claimed) {
                        ev.changes.forEach { it.consume() }
                        scope.launch { offset.snapTo((offset.value + d.x).coerceAtLeast(0f)) }
                    }
                }
                if (!claimed) return@awaitEachGesture
                val v = tracker.calculateVelocity().x
                val w = size.width.toFloat()
                scope.launch {
                    if (offset.value > w / 3 || v > 1500f) {
                        offset.animateTo(w, tween(180, easing = FastOutLinearInEasing))
                        leave()
                    } else offset.animateTo(0f, androidx.compose.animation.core.spring())
                }
            }
        }
        .graphicsLayer {
            val p = if (size.width > 0) (offset.value / size.width).coerceIn(0f, 1f) else 0f
            translationX = offset.value
            scaleX = 1f - 0.08f * p; scaleY = 1f - 0.08f * p
            if (p > 0f) { shape = RoundedCornerShape(28.dp); clip = true }
        }
}
