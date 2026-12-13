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
