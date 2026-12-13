@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fivecord.ui.kit

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.RoundedPolygon
import com.fivecord.App
import com.fivecord.R
import com.fivecord.ui.theme.StatusColors

// ---- icons ----------------------------------------------------------------------------------

/** A Material Symbols Rounded icon (res/drawable/mi_*, see tools/fetch_symbols.py). */
@Composable
fun Sym(@DrawableRes icon: Int, modifier: Modifier = Modifier, tint: Color = androidx.compose.material3.LocalContentColor.current,
        size: Dp = 24.dp, contentDescription: String? = null, filled: Boolean = false) {
    // As in Pastaboard: Material Symbols Rounded, filled when on / picked, outlined when off.
    Icon(painterResource(if (filled) rememberFilled(icon) else icon), contentDescription, modifier.size(size), tint = tint)
}

/** The filled version of a Material Symbols icon, when there is one. */
@DrawableRes
fun filled(@DrawableRes icon: Int, ctx: android.content.Context): Int {
    val name = ctx.resources.getResourceEntryName(icon)
    val id = ctx.resources.getIdentifier(name + "_fill", "drawable", ctx.packageName)
    return if (id != 0) id else icon
}

@Composable
fun rememberFilled(@DrawableRes icon: Int): Int {
    val ctx = LocalContext.current
    return remember(icon) { filled(icon, ctx) }
}

// ---- entrance motion ------------------------------------------------------------------------

/**
 * When a screen opened, so its rows can spring in one after another. Rows that scroll into view
 * later just appear, so scrolling back up doesn't replay the entrance.
 */
class Entrance {
    val start = android.os.SystemClock.uptimeMillis()
    val playing get() = android.os.SystemClock.uptimeMillis() - start < 900
}

@Composable
fun rememberEntrance() = remember { Entrance() }

/** Slides and fades a row in, [index] steps after the screen opened (see [Entrance]). */
@Composable
fun Modifier.springIn(entrance: Entrance, index: Int): Modifier {
    val appear = remember { Animatable(if (entrance.playing) 0f else 1f) }
    val spatial = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(Unit) {
        if (appear.value < 1f) {
            kotlinx.coroutines.delay(index.coerceAtMost(10) * 40L)
            appear.animateTo(1f, spatial)
        }
    }
    return graphicsLayer {
        val v = appear.value
        alpha = v.coerceIn(0f, 1f)
        translationY = (1f - v) * 28.dp.toPx()
        val sc = 0.95f + 0.05f * v
        scaleX = sc
        scaleY = sc
    }
}

// ---- grouped lists (Android 16 style) -------------------------------------------------------

enum class GroupPosition { First, Middle, Last, Single }

fun positionOf(index: Int, count: Int): GroupPosition = when {
    count <= 1 -> GroupPosition.Single
    index == 0 -> GroupPosition.First
    index == count - 1 -> GroupPosition.Last
    else -> GroupPosition.Middle
}

/** Big outer corners, small inner ones; pressing rounds the inner corners out (shape morph). */
@Composable
fun groupShape(position: GroupPosition, pressed: Boolean, big: Dp = 24.dp): Shape {
    val motion = MaterialTheme.motionScheme
    val small by animateDpAsState(if (pressed) 18.dp else 6.dp, motion.fastSpatialSpec(), label = "groupCorner")
    return when (position) {
        GroupPosition.First -> RoundedCornerShape(big, big, small, small)
        GroupPosition.Middle -> RoundedCornerShape(small)
        GroupPosition.Last -> RoundedCornerShape(small, small, big, big)
        GroupPosition.Single -> RoundedCornerShape(big)
    }
}

/** One row of a grouped list. Squishes a little and morphs its corners while pressed. */
@Composable
fun Group(
    position: GroupPosition,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    selected: Boolean = false,
    padding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val motion = MaterialTheme.motionScheme
    val scale by animateFloatAsState(if (pressed) 0.98f else 1f, motion.fastSpatialSpec(), label = "groupScale")
    val shape = groupShape(position, pressed || selected)
    val bg = if (selected) MaterialTheme.colorScheme.secondaryContainer else color
    Surface(
        shape = shape,
        color = glassColor(bg),
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .glassSurface(shape, bg)
            .clip(shape)
            .then(
                if (onClick != null || onLongClick != null) Modifier.combinedClickable(
                    interactionSource = interaction, indication = ripple(),
                    onClick = { onClick?.invoke() }, onLongClick = onLongClick,
                ) else Modifier,
            ),
    ) {
        Column(Modifier.padding(padding), content = content)
    }
}

/** Space between rows of a group. */
val GroupGap = 2.dp

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmallEmphasized,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 8.dp, top = 20.dp, bottom = 8.dp),
    )
}

/** Icon, title and optional subtitle: the content of a settings-style row. */
@Composable
fun RowText(
    title: String,
    subtitle: String? = null,
    @DrawableRes icon: Int = 0,
    modifier: Modifier = Modifier,
    filled: Boolean = false,
    /** A switch row: its icon is outlined and muted while off, filled in the accent while on. */
    toggle: Boolean = false,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (icon != 0) {
            Sym(icon, tint = if (toggle && !filled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary, size = 22.dp,
                filled = filled)
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (!subtitle.isNullOrEmpty()) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        trailing?.invoke(this)
    }
}

@Composable
fun ClickRow(position: GroupPosition, title: String, subtitle: String? = null, @DrawableRes icon: Int = 0,
             modifier: Modifier = Modifier, chevron: Boolean = true, onClick: () -> Unit) {
    Group(position, modifier, onClick = onClick) {
        RowText(title, subtitle, icon) {
            if (chevron) Sym(R.drawable.mi_chevron_right, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 20.dp)
        }
    }
}

@Composable
fun SwitchRow(position: GroupPosition, title: String, subtitle: String? = null, @DrawableRes icon: Int = 0,
              checked: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onCheckedChange: (Boolean) -> Unit) {
    Group(position, modifier, onClick = if (enabled) ({ onCheckedChange(!checked) }) else null) {
        RowText(title, subtitle, icon, filled = checked, toggle = true) {
            Spacer(Modifier.width(12.dp))
            ExpressiveSwitch(checked, if (enabled) onCheckedChange else null)
        }
    }
}

/** M3 switch with a check / close icon in the thumb. */
@Composable
fun ExpressiveSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = onCheckedChange != null,
        thumbContent = {
            Icon(
                painterResource(if (checked) R.drawable.mi_check else R.drawable.mi_close),
                contentDescription = null,
                modifier = Modifier.size(SwitchDefaults.IconSize),
            )
        },
    )
}

/** An icon inside a Material shape (cookie, clover, …) that spins a little while pressed. */
@Composable
fun ShapeIcon(
    @DrawableRes icon: Int,
    shape: RoundedPolygon,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    container: Color = MaterialTheme.colorScheme.primaryContainer,
    content: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    spin: Float = 0f,
) {
    Box(
        modifier
            .size(size)
            .graphicsLayer { rotationZ = spin }
            .clip(shape.toShape())
            .background(container),
        contentAlignment = Alignment.Center,
    ) {
        Sym(icon, tint = content, size = size / 2, modifier = Modifier.graphicsLayer { rotationZ = -spin })
    }
}

/** A settings category: icon in an Expressive shape, title, summary; springs in on open. */
@Composable
fun CategoryRow(
    position: GroupPosition,
    @DrawableRes icon: Int,
    shape: RoundedPolygon,
    title: String,
    summary: String,
    index: Int = 0,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.primaryContainer,
    content: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    onClick: () -> Unit,
) {
    val appear = remember { Animatable(0f) }
    val spatial = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(index.coerceAtMost(12) * 45L)
        appear.animateTo(1f, spatial)
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val spin by animateFloatAsState(if (pressed) 20f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "spin")
    val shapeScale by animateFloatAsState(if (pressed) 0.88f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "scale")
    val colors = MaterialTheme.colorScheme
    val rowShape = groupShape(position, pressed)
    Surface(
        onClick = onClick,
        shape = rowShape,
        color = glassColor(colors.surfaceContainer),
        interactionSource = interaction,
        modifier = modifier.fillMaxWidth().graphicsLayer {
            val v = appear.value
            alpha = v.coerceIn(0f, 1f)
            translationY = (1f - v) * 32.dp.toPx()
            scaleX = 0.94f + 0.06f * v
            scaleY = 0.94f + 0.06f * v
        }.glassSurface(rowShape),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            ShapeIcon(icon, shape, Modifier.graphicsLayer { scaleX = shapeScale; scaleY = shapeScale },
                container = container, content = content, spin = spin)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
                Text(summary, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }
            Sym(R.drawable.mi_chevron_right, tint = colors.onSurfaceVariant, size = 20.dp)
        }
    }
}

/** Shapes handed out to category icons, in order (so neighbours differ). */
val CategoryShapes: List<RoundedPolygon> = listOf(
    MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.Sunny, MaterialShapes.Pill,
    MaterialShapes.Cookie6Sided, MaterialShapes.SoftBurst, MaterialShapes.Gem, MaterialShapes.Flower,
    MaterialShapes.Puffy, MaterialShapes.Cookie4Sided, MaterialShapes.Arch, MaterialShapes.Ghostish,
)

// ---- images ---------------------------------------------------------------------------------

/** A network image through 12Cord's image cache (the same one the Java side uses). */
@Composable
fun rememberNetBitmap(url: String?, sizePx: Int, heightPx: Int = sizePx): Bitmap? {
    val loader = App.get().images
    var bmp by remember(url) { mutableStateOf(url?.let { loader.peek(it) }) }
    LaunchedEffect(url, sizePx) {
        if (url != null && bmp == null) loader.get(url, sizePx, heightPx) { b -> bmp = b }
    }
    return bmp
}

@Composable
fun NetImage(
    url: String?,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    shape: Shape = CircleShape,
    contentScale: ContentScale = ContentScale.Crop,
    placeholder: @Composable BoxScope.() -> Unit = {},
) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bmp = rememberNetBitmap(url, px)
    Box(modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = contentScale)
        else placeholder()
    }
}

/** A profile picture with an optional presence dot (Discord's status colors). */
@Composable
fun Avatar(
    url: String?,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    status: String? = null,
    fallback: String? = null,
    shape: Shape = CircleShape,
) {
    Box(modifier.size(size)) {
        NetImage(url, size = size, shape = shape) {
            if (!fallback.isNullOrEmpty()) Initials(fallback, size)
        }
        if (status != null) {
            val dot = size * 0.32f
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(2.dp, 2.dp)
                    .size(dot)
                    .border(2.5.dp, MaterialTheme.colorScheme.surface, CircleShape)
                    .padding(2.5.dp)
                    .clip(CircleShape)
                    .background(StatusColors.of(status)),
            )
        }
    }
}

@Composable
fun Initials(name: String, size: Dp) {
    val letters = name.split(' ', '-', '_').filter { it.isNotBlank() }.take(3).joinToString("") { it.take(1) }.uppercase()
    Text(
        letters.ifEmpty { "?" },
        style = MaterialTheme.typography.titleMedium,
        fontSize = (size.value * 0.34f).sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
}

// ---- states ---------------------------------------------------------------------------------

/** An empty list: a big shaped icon, a title and a hint. */
@Composable
fun EmptyState(@DrawableRes icon: Int, title: String, hint: String? = null, modifier: Modifier = Modifier,
               shape: RoundedPolygon = MaterialShapes.Cookie9Sided, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        ShapeIcon(icon, shape, size = 96.dp, container = MaterialTheme.colorScheme.secondaryContainer,
            content = MaterialTheme.colorScheme.onSecondaryContainer)
        Spacer(Modifier.height(20.dp))
        Text(title, style = MaterialTheme.typography.titleLargeEmphasized, textAlign = TextAlign.Center)
        if (hint != null) {
            Spacer(Modifier.height(6.dp))
            Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center)
        }
        if (action != null) {
            Spacer(Modifier.height(16.dp))
            action()
        }
    }
}

/** M3 Expressive loading indicator, centered. */
@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
}

/** An unread / mention count badge. */
@Composable
fun CountBadge(count: Int, modifier: Modifier = Modifier, container: Color = MaterialTheme.colorScheme.error,
               content: Color = MaterialTheme.colorScheme.onError) {
    if (count <= 0) return
    Box(modifier.height(20.dp).clip(CircleShape).background(container).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center) {
        Text(if (count > 99) "99+" else count.toString(), color = content, style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold)
    }
}
