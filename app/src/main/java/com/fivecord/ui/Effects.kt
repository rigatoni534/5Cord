package com.fivecord.ui

import android.content.Context
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fivecord.App

/** 12Cord's own chat flourishes, picked in Settings → Appearance (or during setup). Only you see them. */
object Effects {
    enum class Typing(val label: String, val hint: String) {
        Dots("Bouncing dots", "The classic three dots"),
        Shape("Morphing shape", "A Material shape that keeps changing"),
        Wave("Wavy line", "A little squiggle that flows"),
        Pulse("Pulse", "Dots that swell one after another"),
        Off("None", "Just the words"),
    }

    enum class Name(val label: String, val hint: String) {
        Plain("Plain", "Role colors, as on Discord"),
        Gradient("Gradient", "Role color fading into your accent"),
        Rainbow("Rainbow", "A slowly moving rainbow"),
        Shimmer("Shimmer", "A glint that sweeps across"),
        Glow("Neon glow", "A soft glow in the name's color"),
    }

    var typing by mutableStateOf(Typing.Dots)
    var name by mutableStateOf(Name.Plain)
    /** Name effect on everyone's names, or only yours. */
    var nameEveryone by mutableStateOf(false)
    private var loaded = false

    private fun sp(c: Context) = c.getSharedPreferences("fivecord", Context.MODE_PRIVATE)

    @JvmStatic fun load(c: Context = App.get()) {
        val s = sp(c)
        typing = runCatching { Typing.valueOf(s.getString("fx_typing", "Dots")!!) }.getOrDefault(Typing.Dots)
        name = runCatching { Name.valueOf(s.getString("fx_name", "Plain")!!) }.getOrDefault(Name.Plain)
        nameEveryone = s.getBoolean("fx_name_everyone", false)
        loaded = true
    }

    fun ensure() { if (!loaded) load() }

    @JvmStatic fun save(c: Context) {
        sp(c).edit().putString("fx_typing", typing.name).putString("fx_name", name.name).putBoolean("fx_name_everyone", nameEveryone).apply()
    }
}

/** The typing indicator in the chosen style. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TypingIndicator(effect: Effects.Typing = Effects.typing.also { Effects.ensure() }) {
    val primary = MaterialTheme.colorScheme.primary
    when (effect) {
        Effects.Typing.Dots -> {
            val t = rememberInfiniteTransition(label = "typing")
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                repeat(3) { i ->
                    val y by t.animateFloat(0f, -4f, infiniteRepeatable(tween(400, delayMillis = i * 130), RepeatMode.Reverse), label = "dot$i")
                    Box(Modifier.offset(y = y.dp).size(6.dp).clip(CircleShape).background(primary))
                }
            }
        }
        Effects.Typing.Shape -> LoadingIndicator(Modifier.size(22.dp), color = primary)
        Effects.Typing.Wave -> LinearWavyProgressIndicator(Modifier.width(36.dp), color = primary,
            trackColor = MaterialTheme.colorScheme.primaryContainer)
        Effects.Typing.Pulse -> {
            val t = rememberInfiniteTransition(label = "pulse")
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(3) { i ->
                    val s by t.animateFloat(0.5f, 1.15f, infiniteRepeatable(tween(520, delayMillis = i * 170), RepeatMode.Reverse), label = "pulse$i")
                    Box(Modifier.size(7.dp).graphicsLayer { scaleX = s; scaleY = s; alpha = 0.4f + 0.5f * s }.clip(CircleShape).background(primary))
                }
            }
        }
        Effects.Typing.Off -> {}
    }
}

/** A display name drawn with the chosen name effect (or plain, in [color]). */
@Composable
fun EffectName(text: String, color: Color, style: TextStyle, modifier: Modifier = Modifier, mine: Boolean = false,
               effect: Effects.Name = Effects.name.also { Effects.ensure() }) {
    val on = effect != Effects.Name.Plain && (mine || Effects.nameEveryone)
    if (!on) {
        Text(text, style = style, color = color, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
        return
    }
    val accent = MaterialTheme.colorScheme.tertiary
    val t = rememberInfiniteTransition(label = "nameFx")
    val shift by t.animateFloat(0f, 1f, infiniteRepeatable(tween(if (effect == Effects.Name.Shimmer) 2200 else 4000, easing = LinearEasing)), label = "shift")
    val brush: Brush? = when (effect) {
        Effects.Name.Gradient -> Brush.horizontalGradient(listOf(color, accent))
        Effects.Name.Rainbow -> {
            val w = 300f
            Brush.linearGradient(listOf(Color(0xFFFF5F6D), Color(0xFFFFC371), Color(0xFF9BE15D), Color(0xFF00C6FB), Color(0xFFB06AB3), Color(0xFFFF5F6D)),
                start = Offset(-w + shift * w, 0f), end = Offset(shift * w, 0f), tileMode = TileMode.Repeated)
        }
        Effects.Name.Shimmer -> {
            val x = -150f + shift * 600f
            Brush.linearGradient(listOf(color, Color.White, color), start = Offset(x, 0f), end = Offset(x + 120f, 0f))
        }
        else -> null
    }
    val s = when {
        brush != null -> style.copy(brush = brush, fontWeight = FontWeight.Bold)
        else -> style.copy(color = color, fontWeight = FontWeight.Bold, shadow = Shadow(color.copy(alpha = 0.9f), Offset.Zero, 14f))
    }
    Text(text, style = s, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
}
