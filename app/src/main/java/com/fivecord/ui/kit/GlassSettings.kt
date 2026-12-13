@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.fivecord.ui.kit

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.fivecord.R
import com.fivecord.ui.theme.ThemeSettings

/**
 * Every liquid glass setting, as in Pastaboard: on/off and Faithful glass, where it shows
 * (Home, other screens, the shapes behind them, the tab bar, popups) and how it looks (clarity,
 * blur, refraction, rainbow edges). Shared by Settings → Appearance and setup.
 */
@Composable
fun LiquidGlassSettings(s: ThemeSettings, headers: Boolean = true, set: (ThemeSettings) -> Unit) {
    val glass = s.glass
    val tunable = glass && !s.faithfulGlass
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SwitchRow(GroupPosition.First, "Liquid glass",
            "Bars, cards and the tab bar turn to glass that bends and blurs what's behind it. Bending needs Android 13 or newer.",
            R.drawable.mi_auto_awesome, s.glass, modifier = Modifier.testTag("switch:Liquid glass")) { set(s.copy(glass = it)) }
        SwitchRow(GroupPosition.Last, "Faithful Liquid Glass",
            "Like Apple does it: glass only for navigation and controls, content stays solid, with a set look instead of the sliders below",
            R.drawable.mi_verified, s.faithfulGlass, enabled = glass) { set(s.copy(faithfulGlass = it)) }

        if (headers) SectionHeader("Where")
        Dim(glass) {
            SwitchRow(GroupPosition.First, "Home", "Glass cards and rows on Home, over colorful shapes", R.drawable.mi_home,
                s.glassHome, enabled = glass) { set(s.copy(glassHome = it)) }
        }
        Dim(glass) {
            SwitchRow(GroupPosition.Middle, "Other screens",
                "Chats, Settings, Friends and the rest. Off, they're the usual solid Material 3",
                R.drawable.mi_settings, s.glassPages, enabled = glass) { set(s.copy(glassPages = it)) }
        }
        Dim(glass && s.glassPages) {
            SwitchRow(GroupPosition.Middle, "Shapes behind screens", "Still Material shapes behind the other screens, so the glass has something to bend",
                R.drawable.mi_interests, s.glassShapes, enabled = glass && s.glassPages) { set(s.copy(glassShapes = it)) }
        }
        Dim(glass) {
            SwitchRow(GroupPosition.Middle, "Tab bar", "A floating glass capsule you can tap or slide. Off, it's the usual navigation bar",
                R.drawable.mi_more_horiz, s.glassTabBar, enabled = glass) { set(s.copy(glassTabBar = it)) }
        }
        Dim(glass) {
            SwitchRow(GroupPosition.Last, "Popups", "Dialogs, sheets and menus as frosted glass over the app",
                R.drawable.mi_chat_bubble, s.glassPopups, enabled = glass) { set(s.copy(glassPopups = it)) }
        }

        if (headers) SectionHeader("Look")
        GlassSlider(GroupPosition.First, tunable, R.drawable.mi_visibility, "Clarity", s.glassClarity, 0f..1f,
            { when { it < 0.25f -> "Frosted"; it < 0.6f -> "Balanced"; it < 0.85f -> "Clear"; else -> "Crystal" } }, "glass_clarity") {
            set(s.copy(glassClarity = it))
        }
        GlassSlider(GroupPosition.Middle, tunable, R.drawable.mi_cloud, "Blur", s.glassBlur, 0f..3f,
            { if (it < 0.05f) "None" else "${"%.1f".format(it)}×" }, "glass_blur") { set(s.copy(glassBlur = it)) }
        GlassSlider(GroupPosition.Middle, tunable, R.drawable.mi_brightness_auto, "Refraction", s.glassBend, 0f..2.5f,
            { if (it < 0.05f) "Flat" else "${"%.1f".format(it)}×" }, "glass_bend") { set(s.copy(glassBend = it)) }
        Dim(tunable) {
            SwitchRow(GroupPosition.Last, "Rainbow edges", "Colors split a little where the glass bends, like a real lens",
                R.drawable.mi_looks, s.glassRainbow, enabled = tunable) { set(s.copy(glassRainbow = it)) }
        }
    }
}

@Composable
private fun Dim(enabled: Boolean, content: @Composable () -> Unit) {
    Box(Modifier.alpha(if (enabled) 1f else 0.5f)) { content() }
}

/** A titled slider row that saves when you let go (so the whole app isn't redrawn on every move). */
@Composable
private fun GlassSlider(position: GroupPosition, enabled: Boolean, @DrawableRes icon: Int, title: String, value: Float,
                        range: ClosedFloatingPointRange<Float>, label: (Float) -> String, tag: String, onChange: (Float) -> Unit) {
    var live by remember(value) { mutableFloatStateOf(value) }
    Group(position) {
        Column(Modifier.alpha(if (enabled) 1f else 0.5f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Sym(icon, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 22.dp)
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(start = 16.dp))
                Text(label(live), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            Slider(live, { live = it }, onValueChangeFinished = { onChange(live) }, valueRange = range, enabled = enabled,
                modifier = Modifier.padding(start = 38.dp).testTag(tag))
        }
    }
}
