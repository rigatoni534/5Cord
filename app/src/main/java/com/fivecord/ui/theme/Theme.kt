@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fivecord.ui.theme

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import com.fivecord.util.Palette
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.dynamiccolor.ColorSpec

enum class ThemeMode { System, Light, Dark }

/** How a picked seed color is spread over the color roles (Material's dynamic color styles). */
enum class ColorStyle(val label: String) {
    TonalSpot("Tonal spot"), Expressive("Expressive"), Vibrant("Vibrant"), Fidelity("Fidelity"),
    Neutral("Neutral"), Rainbow("Rainbow"), FruitSalad("Fruit salad"), Monochrome("Monochrome");

    fun toPaletteStyle(): PaletteStyle = when (this) {
        TonalSpot -> PaletteStyle.TonalSpot
        Expressive -> PaletteStyle.Expressive
        Vibrant -> PaletteStyle.Vibrant
        Fidelity -> PaletteStyle.Fidelity
        Neutral -> PaletteStyle.Neutral
        Rainbow -> PaletteStyle.Rainbow
        FruitSalad -> PaletteStyle.FruitSalad
        Monochrome -> PaletteStyle.Monochrome
    }
}

/** Seed colors offered in Settings → Appearance (Discord blurple first). */
val SeedColors = listOf(
    0xFF5865F2.toInt(), 0xFF3F51B5.toInt(), 0xFF1E88E5.toInt(), 0xFF00897B.toInt(), 0xFF43A047.toInt(),
    0xFF7CB342.toInt(), 0xFFFDD835.toInt(), 0xFFFB8C00.toInt(), 0xFFE53935.toInt(), 0xFFD81B60.toInt(),
    0xFF8E24AA.toInt(), 0xFF6D4C41.toInt(), 0xFF546E7A.toInt(),
)

data class ThemeSettings(
    val mode: ThemeMode = ThemeMode.System,
    /** Material You: colors from the wallpaper. Off: from [seed]. */
    val dynamic: Boolean = true,
    val seed: Int = SeedColors[0],
    val style: ColorStyle = ColorStyle.TonalSpot,
    /** Pure black surfaces in dark mode. */
    val amoled: Boolean = false,
    /** 0 = standard, 0.5 = medium, 1 = high contrast. */
    val contrast: Float = 0f,
    /** Liquid glass: bars, cards and rows bend and blur colorful shapes behind them (Pastaboard's look). */
    val glass: Boolean = false,
    /** 0 = frosted and tinted, 1 = nearly clear. */
    val glassClarity: Float = 0.5f,
    /** Rainbow fringes where the glass bends. */
    val glassRainbow: Boolean = false,
    /** Blur multiplier (0..3). */
    val glassBlur: Float = 1f,
    /** How much the glass bends at its edges (multiplier, 0..2.5). */
    val glassBend: Float = 1f,
    /** Glass cards and rows on Home. */
    val glassHome: Boolean = true,
    /** Glass on every other screen (Settings, chats, Friends…). */
    val glassPages: Boolean = true,
    /** Still Material shapes behind the other screens, for the glass to bend. */
    val glassShapes: Boolean = true,
    /** The floating glass tab bar (off: the usual navigation bar). */
    val glassTabBar: Boolean = true,
    /** Dialogs, sheets and menus as frosted glass over the app. */
    val glassPopups: Boolean = true,
    /** Like Apple does it: glass only for navigation and controls, content stays solid, fixed look. */
    val faithfulGlass: Boolean = false,
) {
    /** The look actually used: Faithful glass ignores the sliders. */
    val clarity get() = if (faithfulGlass) 0.7f else glassClarity
    val blurScale get() = if (faithfulGlass) 1f else glassBlur
    val bendScale get() = if (faithfulGlass) 1.2f else glassBend
    val rainbow get() = if (faithfulGlass) false else glassRainbow

    fun isDark(systemDark: Boolean) = when (mode) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }

    companion object {
        private const val PREFS = "fivecord"

        @JvmStatic
        fun load(c: Context): ThemeSettings {
            val sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (!sp.contains("theme_mode")) migrate(c)
            return ThemeSettings(
                mode = runCatching { ThemeMode.valueOf(sp.getString("theme_mode", null)!!) }.getOrDefault(ThemeMode.System),
                dynamic = sp.getBoolean("theme_dynamic", true),
                seed = sp.getInt("theme_seed", SeedColors[0]),
                style = runCatching { ColorStyle.valueOf(sp.getString("theme_style", null)!!) }.getOrDefault(ColorStyle.TonalSpot),
                amoled = sp.getBoolean("theme_amoled", false),
                contrast = sp.getFloat("theme_contrast", 0f),
                glass = sp.getBoolean("theme_glass", false),
                glassClarity = sp.getFloat("theme_glass_clarity", 0.5f),
                glassRainbow = sp.getBoolean("theme_glass_rainbow", false),
                glassBlur = sp.getFloat("theme_glass_blur", 1f),
                glassBend = sp.getFloat("theme_glass_bend", 1f),
                glassHome = sp.getBoolean("theme_glass_home", true),
                glassPages = sp.getBoolean("theme_glass_pages", true),
                glassShapes = sp.getBoolean("theme_glass_shapes", true),
                glassTabBar = sp.getBoolean("theme_glass_tabbar", true),
                glassPopups = sp.getBoolean("theme_glass_popups", true),
                faithfulGlass = sp.getBoolean("theme_glass_faithful", false),
            )
        }

        @JvmStatic
        fun save(c: Context, s: ThemeSettings) {
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("theme_mode", s.mode.name)
                .putBoolean("theme_dynamic", s.dynamic)
                .putInt("theme_seed", s.seed)
                .putString("theme_style", s.style.name)
                .putBoolean("theme_amoled", s.amoled)
                .putFloat("theme_contrast", s.contrast)
                .putBoolean("theme_glass", s.glass)
                .putFloat("theme_glass_clarity", s.glassClarity)
                .putBoolean("theme_glass_rainbow", s.glassRainbow)
                .putFloat("theme_glass_blur", s.glassBlur)
                .putFloat("theme_glass_bend", s.glassBend)
                .putBoolean("theme_glass_home", s.glassHome)
                .putBoolean("theme_glass_pages", s.glassPages)
                .putBoolean("theme_glass_shapes", s.glassShapes)
                .putBoolean("theme_glass_tabbar", s.glassTabBar)
                .putBoolean("theme_glass_popups", s.glassPopups)
                .putBoolean("theme_glass_faithful", s.faithfulGlass)
                .apply()
            current = s
            Palette.load(c)
        }

        /** 5Cord's and 12Cord 1.0's theme ids, mapped onto the new settings once. */
        private fun migrate(c: Context) {
            val sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val old = sp.getString("theme", null)
            val custom = sp.getInt("theme_custom_accent", SeedColors[0])
            val s = when (old) {
                "material_you_dark" -> ThemeSettings(mode = ThemeMode.Dark)
                "material_you_light" -> ThemeSettings(mode = ThemeMode.Light)
                "discord_dark", "touchwiz_dark", "material_dark" -> ThemeSettings(mode = ThemeMode.Dark, dynamic = false)
                "amoled" -> ThemeSettings(mode = ThemeMode.Dark, dynamic = false, amoled = true)
                "discord_light", "touchwiz_light", "material_light" -> ThemeSettings(mode = ThemeMode.Light, dynamic = false)
                "custom" -> ThemeSettings(
                    mode = if (sp.getString("theme_custom_base", "dark") == "light") ThemeMode.Light else ThemeMode.Dark,
                    dynamic = false, seed = custom,
                )
                else -> ThemeSettings()
            }
            sp.edit()
                .putString("theme_mode", s.mode.name)
                .putBoolean("theme_dynamic", s.dynamic)
                .putInt("theme_seed", s.seed)
                .putString("theme_style", s.style.name)
                .putBoolean("theme_amoled", s.amoled)
                .putFloat("theme_contrast", s.contrast)
                .putBoolean("theme_glass", s.glass)
                .putFloat("theme_glass_clarity", s.glassClarity)
                .putBoolean("theme_glass_rainbow", s.glassRainbow)
                .putFloat("theme_glass_blur", s.glassBlur)
                .putFloat("theme_glass_bend", s.glassBend)
                .putBoolean("theme_glass_home", s.glassHome)
                .putBoolean("theme_glass_pages", s.glassPages)
                .putBoolean("theme_glass_shapes", s.glassShapes)
                .putBoolean("theme_glass_tabbar", s.glassTabBar)
                .putBoolean("theme_glass_popups", s.glassPopups)
                .putBoolean("theme_glass_faithful", s.faithfulGlass)
                .apply()
        }

        /** Observed by every screen, so a change in Appearance repaints the whole app at once. */
        var current: ThemeSettings by mutableStateOf(ThemeSettings())
            internal set
    }
}

object TwelveColors {
    /** The Material 3 color scheme for these settings. */
    fun scheme(c: Context, s: ThemeSettings, dark: Boolean): ColorScheme {
        val base = if (s.dynamic) {
            val d = if (dark) dynamicDarkColorScheme(c) else dynamicLightColorScheme(c)
            if (s.contrast > 0f) {
                // Wallpaper seed, regenerated at the chosen contrast
                dynamicColorScheme(d.primary, dark, style = PaletteStyle.TonalSpot, contrastLevel = s.contrast.toDouble(),
                    specVersion = ColorSpec.SpecVersion.SPEC_2025)
            } else d
        } else {
            dynamicColorScheme(
                seedColor = Color(s.seed),
                isDark = dark,
                style = s.style.toPaletteStyle(),
                contrastLevel = s.contrast.toDouble(),
                specVersion = ColorSpec.SpecVersion.SPEC_2025,
            )
        }
        return if (s.amoled && dark) base.pureBlack() else base
    }

    private fun systemDark(c: Context) =
        (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** The same colors for the Java side (notifications, the few View-based pieces). */
    @JvmStatic
    fun palette(c: Context): Palette {
        val s = ThemeSettings.load(c)
        ThemeSettings.current = s
        val dark = s.isDark(systemDark(c))
        val k = scheme(c, s, dark)
        return Palette.fromScheme(
            if (s.dynamic) "material_you" else "seed", !dark, s.dynamic,
            k.primary.toArgb(), k.onPrimary.toArgb(), k.primaryContainer.toArgb(), k.onPrimaryContainer.toArgb(),
            k.secondaryContainer.toArgb(), k.onSecondaryContainer.toArgb(), k.tertiary.toArgb(),
            k.surface.toArgb(), k.surfaceContainerLowest.toArgb(), k.surfaceContainerLow.toArgb(), k.surfaceContainer.toArgb(),
            k.surfaceContainerHigh.toArgb(), k.surfaceContainerHighest.toArgb(),
            k.onSurface.toArgb(), k.onSurfaceVariant.toArgb(), k.outline.toArgb(), k.outlineVariant.toArgb(),
            k.error.toArgb(), k.errorContainer.toArgb(),
        )
    }
}

/** AMOLED: black background, containers stepped up just enough to keep rows visible. */
private fun ColorScheme.pureBlack(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0B0B0B),
    surfaceContainer = Color(0xFF101010),
    surfaceContainerHigh = Color(0xFF181818),
    surfaceContainerHighest = Color(0xFF222222),
)

/** True in dark color schemes. */
val ColorScheme.isDark: Boolean get() = surface.luminance() < 0.5f

/** A highlighted card: tertiary container in light themes, a tertiary-tinted surface in dark ones. */
val ColorScheme.accentCard: Color
    get() = if (isDark) lerp(surfaceContainerHigh, tertiary, 0.14f) else tertiaryContainer
val ColorScheme.onAccentCard: Color
    get() = if (isDark) onSurface else onTertiaryContainer

/** Discord status colors, kept recognizable in every theme. */
object StatusColors {
    val online = Color(0xFF23A55A)
    val idle = Color(0xFFF0B232)
    val dnd = Color(0xFFF23F43)
    val offline = Color(0xFF80848E)
    fun of(status: String?): Color = when (status) {
        "online" -> online
        "idle" -> idle
        "dnd" -> dnd
        else -> offline
    }
}

val LocalThemeSettings = staticCompositionLocalOf { ThemeSettings() }

/** 12Cord's Material 3 Expressive theme (the same setup as Pastaboard's). */
@Composable
fun TwelveTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val settings = ThemeSettings.current
    val dark = settings.isDark(isSystemInDarkTheme())
    val scheme = remember(settings, dark) { TwelveColors.scheme(context, settings, dark) }
    CompositionLocalProvider(LocalThemeSettings provides settings) {
        MaterialExpressiveTheme(
            colorScheme = scheme,
            motionScheme = MotionScheme.expressive(),
        ) {
            // Text and icons outside a Surface default to black; follow the theme instead (dark mode).
            CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides scheme.onSurface, content = content)
        }
    }
}
