@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.fivecord.ui.kit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.toPath
import com.fivecord.ui.theme.ThemeSettings
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/*
 * Liquid glass, as in Pastaboard: built on Kyant's Backdrop library (github.com/Kyant0/AndroidLiquidGlass,
 * Apache 2.0). Colorful Material shapes sit at the back of every screen; bars, cards and grouped
 * rows are panes of glass that blur, brighten and bend whatever is behind them at their edges.
 * Lens bending needs Android 13, blur Android 12.
 */

/** What glass surfaces refract, when liquid glass is on. */
val LocalGlass = compositionLocalOf<Backdrop?> { null }

/** The screen's own color under the glass (surfaces are see-through in glass mode). */
val LocalGlassBase = compositionLocalOf { Color.Transparent }

/** False when only navigation is glass (Faithful glass, or glass off for this screen's content). */
val LocalGlassSurfaces = compositionLocalOf { true }

/** True when surfaces should be glass instead of solid. */
val glassOn: Boolean @Composable get() = LocalGlass.current != null && LocalGlassSurfaces.current

/** A surface's color: clear in glass mode, since [glassSurface] paints it. */
@Composable
fun glassColor(color: Color): Color = if (glassOn) Color.Transparent else color

/**
 * The screen with liquid glass: a solid background with still Material shapes recorded for the
 * glass to read, then the screen on top with see-through surfaces and [LocalGlass] set.
 */
@Composable
fun GlassRoot(enabled: Boolean, surfaces: Boolean = true, shapes: Boolean = true, content: @Composable () -> Unit) {
    if (!enabled) {
        content()
        return
    }
    val backdrop = rememberLayerBackdrop()
    val scheme = MaterialTheme.colorScheme
    if (!surfaces) {
        // Content stays solid; the backdrop is still there for navigation (the tab bar) to use.
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(scheme.surface))
            CompositionLocalProvider(LocalGlass provides backdrop, LocalGlassBase provides scheme.surface,
                LocalGlassSurfaces provides false, content = content)
        }
        return
    }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(scheme.surface).then(if (shapes) Modifier.glassWallpaper() else Modifier))
        MaterialTheme(
            colorScheme = scheme.copy(background = Color.Transparent, surface = Color.Transparent),
            motionScheme = MaterialTheme.motionScheme,
            shapes = MaterialTheme.shapes,
            typography = MaterialTheme.typography,
        ) {
            CompositionLocalProvider(LocalGlass provides backdrop, LocalGlassBase provides scheme.surface, content = content)
        }
    }
}

private class Spot(val x: Float, val y: Float, val size: Float, val rot: Float, val shape: Int, val color: Int)

private val Spots = listOf(
    Spot(0.06f, 0.07f, 0.42f, 15f, 0, 0), Spot(0.86f, 0.15f, 0.30f, -20f, 2, 3), Spot(0.50f, 0.22f, 0.22f, 30f, 8, 4),
    Spot(0.20f, 0.33f, 0.36f, 40f, 4, 1), Spot(0.92f, 0.42f, 0.40f, 10f, 1, 2), Spot(0.10f, 0.56f, 0.34f, -30f, 5, 4),
    Spot(0.60f, 0.60f, 0.28f, 25f, 9, 0), Spot(0.88f, 0.74f, 0.38f, -10f, 3, 1), Spot(0.25f, 0.81f, 0.40f, 60f, 6, 3),
    Spot(0.70f, 0.94f, 0.34f, 5f, 10, 2), Spot(0.04f, 0.97f, 0.30f, -45f, 7, 0),
)

private val SpotShapes = listOf(
    MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.Sunny, MaterialShapes.Pill,
    MaterialShapes.Cookie6Sided, MaterialShapes.SoftBurst, MaterialShapes.Gem, MaterialShapes.Flower,
    MaterialShapes.Puffy, MaterialShapes.Cookie4Sided, MaterialShapes.Arch,
)

/** A still scatter of Material shapes in the theme's colors: something for the glass to bend. */
@Composable
fun Modifier.glassWallpaper(): Modifier {
    val c = MaterialTheme.colorScheme
    val palette = listOf(c.primaryContainer, c.tertiaryContainer, c.secondaryContainer, c.primary, c.tertiary)
    return drawWithCache {
        val u = minOf(size.width, size.height)
        val paths = Spots.map { s ->
            val px = s.size * u
            SpotShapes[s.shape].normalized().toPath().apply {
                transform(android.graphics.Matrix().apply { setScale(px, px) })
            }.asComposePath()
        }
        onDrawBehind {
            Spots.forEachIndexed { i, s ->
                val px = s.size * u
                translate(s.x * size.width - px / 2, s.y * size.height - px / 2) {
                    rotate(s.rot, pivot = Offset(px / 2, px / 2)) { drawPath(paths[i], palette[s.color].copy(alpha = 0.8f)) }
                }
            }
        }
    }
}

/** How much tint survives at a clarity: more at Frosted, less at Crystal. */
private fun clarityScale(clarity: Float) = 1.35f - 0.7f * clarity

/** Glass over [backdrop] in [shape]: blurred, bent at the edges and tinted. */
fun Modifier.glassOver(
    backdrop: Backdrop,
    shape: Shape,
    tint: Color,
    tintAlpha: Float = 0.38f,
    blur: Dp = 3.dp,
    refraction: Dp = 14.dp,
    highlight: Highlight? = null,
    layerBlock: (androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit)? = null,
): Modifier {
    val s = ThemeSettings.current
    val bends = shape is CornerBasedShape
    val alpha = (tintAlpha * clarityScale(s.clarity)).coerceIn(0f, 1f)
    return drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            val b = blur.toPx() * s.blurScale
            if (b > 0.1f) blur(b)
            val r = refraction.toPx() * s.bendScale
            if (bends && r > 0.5f) lens(r, r * 2f, chromaticAberration = s.rainbow)
        },
        highlight = highlight?.let { h -> { h } },
        shadow = null,
        layerBlock = layerBlock,
        onDrawSurface = { if (alpha > 0f) drawRect(tint.copy(alpha = tint.alpha * alpha)) },
    )
}

/**
 * A pane of glass in [shape] behind a card or row, tinted with a little of [tint]. Does nothing
 * when liquid glass is off (the surface keeps its own solid color then).
 */
@Composable
fun Modifier.glassSurface(shape: Shape, tint: Color = MaterialTheme.colorScheme.surfaceContainer, tintAlpha: Float = 0.3f,
                          refraction: Dp = 22.dp): Modifier {
    val backdrop = LocalGlass.current ?: return this
    val base = LocalGlassBase.current
    val plain = tint == MaterialTheme.colorScheme.surfaceContainer || tint == MaterialTheme.colorScheme.surfaceContainerHigh ||
        tint == MaterialTheme.colorScheme.surfaceContainerLow || tint == MaterialTheme.colorScheme.surfaceContainerHighest
    return glassOver(backdrop, shape, if (plain) base else tint, if (plain) tintAlpha else 0.5f, refraction = refraction,
        highlight = Highlight(width = 1.dp, alpha = 0.5f))
}

/**
 * A floating glass tab bar: a capsule of glass over the page, with a smaller glass pill on the
 * picked tab that stretches like a drop of liquid as it moves. You can grab the pill and slide it.
 */
@Composable
fun GlassTabBar(
    backdrop: Backdrop,
    count: Int,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    item: @Composable (index: Int, selected: Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val currentSelected by androidx.compose.runtime.rememberUpdatedState(selected)
    val currentOnSelect by androidx.compose.runtime.rememberUpdatedState(onSelect)
    val pos = remember { Animatable(selected.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    val settle = spring<Float>(dampingRatio = 0.6f, stiffness = 360f)
    LaunchedEffect(selected) { if (!dragging) pos.animateTo(selected.toFloat(), settle) }
    val lift by animateFloatAsState(if (dragging) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "pillLift")
    val shown = pos.value.roundToInt().coerceIn(0, count - 1)
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 10.dp)) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(64.dp)
                .glassOver(backdrop, CircleShape, colors.surfaceContainer, tintAlpha = 0.5f, blur = 8.dp, refraction = 20.dp,
                    highlight = Highlight(alpha = 0.3f))
                .pointerInput(count) {
                    val tabPx = size.width / count.toFloat()
                    fun release() {
                        val t = pos.value.roundToInt().coerceIn(0, count - 1)
                        dragging = false
                        scope.launch { pos.animateTo(t.toFloat(), settle) }
                        if (t != currentSelected) currentOnSelect(t)
                    }
                    detectHorizontalDragGestures(
                        onDragStart = { at ->
                            dragging = true
                            scope.launch { pos.animateTo((at.x / tabPx - 0.5f).coerceIn(0f, count - 1f), spring(0.7f, 900f)) }
                        },
                        onDragEnd = ::release,
                        onDragCancel = ::release,
                    ) { change, dx ->
                        change.consume()
                        scope.launch { pos.snapTo((pos.value + dx / tabPx).coerceIn(-0.25f, count - 0.75f)) }
                    }
                }
                .pointerInput(count) {
                    // A plain tap picks the tab under the finger.
                    detectTapGestures { at ->
                        val t = (at.x / (size.width / count.toFloat())).toInt().coerceIn(0, count - 1)
                        if (t != currentSelected) currentOnSelect(t) else scope.launch { pos.animateTo(t.toFloat(), settle) }
                    }
                },
        ) {
            val w = maxWidth / count
            val stretch = (kotlin.math.abs(pos.velocity) * 0.07f).coerceAtMost(0.5f)
            val sx = 1f + stretch + lift * 0.16f
            val sy = 1f - stretch * 0.28f + lift * 0.16f
            Box(
                Modifier
                    .offset(x = w * pos.value)
                    .width(w)
                    .fillMaxHeight()
                    .padding(5.dp)
                    .glassOver(
                        backdrop, CircleShape, colors.primary,
                        tintAlpha = 0.22f * (1f - lift * 0.6f), blur = 2.dp * (1f - lift), refraction = 12.dp + 10.dp * lift,
                        highlight = if (lift > 0.05f) Highlight(alpha = 0.5f * lift) else null,
                        layerBlock = { scaleX = sx; scaleY = sy },
                    ),
            )
            Row(Modifier.fillMaxSize()) {
                repeat(count) { i ->
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { item(i, i == shown) }
                }
            }
        }
    }
}
