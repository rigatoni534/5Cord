package com.fivecord.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;

import com.fivecord.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 12Cord themes. The default is Material You: colors from Android 12's wallpaper-based palette
 * (system_accent1/2/3 and system_neutral1/2), mapped onto Material Design 3 color roles, light or
 * dark following the system. Every color the app draws comes from the current Palette instead of compiled
 * resources, so themes (and custom colors) apply everywhere at runtime:
 *  - Java code asks {@link #c(int)} with the old R.color id, or uses the named fields;
 *  - layouts are recolored as they're inflated (see ThemeInflater);
 *  - backgrounds that used themed drawables come from {@link #drawable(int)};
 *  - the app bar, status bar and window are painted by ThemeChrome.
 * Light palettes also switch the activity to the compiled light theme (dialogs, menus, widgets).
 */
public final class Palette {
    public final String id, name;
    public boolean light;

    // surfaces: chat, lists/sheets, rails/inputs, deepest (status bar default)
    public int bg, bgDark, bgDarker, bgDarkest;
    // text
    public int text, textBright, textMuted, subtle, link;
    // brand
    public int accent, accentLight, onAccent, danger, success, secondary;
    // states
    public int pressed, ripple, selected;
    // app chrome
    public int appBar, appBar2, appBarLine, appBarText, appBarSub, statusBar, navBar;
    // Material Design 3 roles (also filled in for the Discord presets)
    public int container, onContainer, secondaryContainer, onSecondaryContainer, tertiary,
            surfaceHigh, surfaceHighest, outline, outlineVariant;
    /** Material You: follows the wallpaper (and, for "material_you", the system's dark mode). */
    public boolean dynamic;
    // chat details
    public int warningBg, mentionRow, mentionBar, mentionBg, mentionFg, codeBg, spoilerBg, quote,
            embedBg, reactBg, reactPressed, reactMeBg, reactMeText, reactText, unreadPill;

    private Palette(String id, String name) { this.id = id; this.name = name; }

    // ---- current ------------------------------------------------------------------------

    private static volatile Palette cur;

    public static Palette get() {
        Palette p = cur;
        if (p == null) p = cur = DISCORD_DARK();
        return p;
    }

    /** Context for reading the system's Material You colors (the application context). */
    private static volatile Context appCtx;

    /** Read the chosen theme from settings. Call at startup and whenever it changes. */
    public static void load(Context c) {
        appCtx = c.getApplicationContext();
        cur = com.fivecord.ui.theme.TwelveColors.palette(appCtx);
    }

    /** Material You follows the wallpaper and dark mode: re-read it when a screen opens. */
    public static void refreshDynamic(Context c) {
        Palette p = cur;
        if (p == null || p.dynamic || !p.light != dark(c)) load(c);
    }


    private static boolean dark(Context c) {
        return (c.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    /** The current Compose color scheme's roles, for the Java side (see TwelveColors.palette). */
    public static Palette fromScheme(String id, boolean light, boolean dynamic,
                                     int primary, int onPrimary, int primaryContainer, int onPrimaryContainer,
                                     int secondaryContainer, int onSecondaryContainer, int tertiary,
                                     int surface, int lowest, int low, int container, int high, int highest,
                                     int onSurface, int onSurfaceVariant, int outline, int outlineVariant,
                                     int error, int errorContainer) {
        Palette p = new Palette(id, dynamic ? "Material You" : "Your colors");
        p.light = light; p.dynamic = dynamic;
        p.bg = surface; p.bgDark = low; p.bgDarker = container; p.bgDarkest = lowest;
        p.surfaceHigh = high; p.surfaceHighest = highest;
        p.text = onSurface; p.textBright = onSurface; p.textMuted = onSurfaceVariant; p.subtle = onSurfaceVariant;
        p.accent = primary; p.onAccent = onPrimary; p.accentLight = primaryContainer;
        p.container = primaryContainer; p.onContainer = onPrimaryContainer;
        p.secondaryContainer = secondaryContainer; p.onSecondaryContainer = onSecondaryContainer; p.secondary = secondaryContainer;
        p.tertiary = tertiary; p.outline = outline; p.outlineVariant = outlineVariant;
        p.link = primary; p.danger = error; p.success = light ? 0xFF146C2E : 0xFF6DD58C;
        p.pressed = alpha(onSurface, light ? 0x14 : 0x1F); p.ripple = alpha(onSurface, light ? 0x1F : 0x29); p.selected = secondaryContainer;
        p.warningBg = errorContainer; p.mentionRow = alpha(tertiary, 0x1F); p.mentionBar = tertiary;
        p.mentionBg = alpha(primary, 0x33); p.mentionFg = light ? onPrimaryContainer : primary;
        p.spoilerBg = highest; p.quote = outlineVariant; p.reactMeText = onSecondaryContainer;
        p.appBar = surface; p.appBar2 = 0; p.appBarLine = 0; p.appBarText = onSurface; p.appBarSub = onSurfaceVariant;
        p.statusBar = surface; p.navBar = surface;
        p.codeBg = high; p.embedBg = container;
        p.reactBg = container; p.reactPressed = highest; p.reactMeBg = secondaryContainer; p.reactText = onSurfaceVariant;
        p.unreadPill = onSurface;
        return p;
    }

    public static void set(Context c, String id) {
        // old preset ids (tests, migration): becomes the matching new theme settings
        c.getSharedPreferences("fivecord", Context.MODE_PRIVATE).edit().putString("theme", id).remove("theme_mode").apply();
        load(c);
    }

    public static String currentId(Context c) {
        SharedPreferences sp = c.getSharedPreferences("fivecord", Context.MODE_PRIVATE);
        String id = sp.getString("theme", null);
        return id != null ? id : "material_you";
    }

    /** The old color resource ids, mapped onto the current palette. */
    public static int c(int res) {
        Palette p = get();
        if (res == R.color.bg) return p.bg;
        if (res == R.color.bg_dark) return p.bgDark;
        if (res == R.color.bg_darker) return p.bgDarker;
        if (res == R.color.bg_darkest) return p.bgDarkest;
        if (res == R.color.text) return p.text;
        if (res == R.color.text_bright) return p.textBright;
        if (res == R.color.text_muted) return p.textMuted;
        if (res == R.color.text_link) return p.link;
        if (res == R.color.accent) return p.accent;
        if (res == R.color.accent_light) return p.accentLight;
        if (res == R.color.danger) return p.danger;
        if (res == R.color.warning_bg) return p.warningBg;
        if (res == R.color.mention_row) return p.mentionRow;
        if (res == R.color.mention_bar) return p.mentionBar;
        if (res == R.color.pressed) return p.pressed;
        if (res == R.color.ripple) return p.ripple;
        if (res == R.color.selected) return p.selected;
        return Resources.getSystem().getColor(android.R.color.white);
    }

    public static boolean isColor(int res) {
        return res == R.color.bg || res == R.color.bg_dark || res == R.color.bg_darker || res == R.color.bg_darkest
                || res == R.color.text || res == R.color.text_bright || res == R.color.text_muted || res == R.color.text_link
                || res == R.color.accent || res == R.color.accent_light || res == R.color.danger || res == R.color.warning_bg
                || res == R.color.mention_row || res == R.color.mention_bar || res == R.color.pressed
                || res == R.color.ripple || res == R.color.selected;
    }

    public static boolean isDrawable(int res) {
        return res == R.drawable.row_bg || res == R.drawable.input_bg || res == R.drawable.fab_bg
                || res == R.drawable.guild_bg || res == R.drawable.guild_bg_selected || res == R.drawable.jump_pill
                || res == R.drawable.unread_pill || res == R.drawable.warning_bg || res == R.drawable.embed_bg
                || res == R.drawable.react_bg || res == R.drawable.react_bg_me;
    }

    /** Themed versions of the app's background drawables (others come from resources as usual). */
    public static Drawable drawable(int res) {
        Palette p = get();
        float d = Resources.getSystem().getDisplayMetrics().density;
        if (res == R.drawable.row_bg) {
            StateListDrawable sl = new StateListDrawable();
            sl.addState(new int[] { android.R.attr.state_activated }, new ColorDrawable(p.selected));
            sl.addState(new int[0], new ColorDrawable(0));
            return new RippleDrawable(ColorStateList.valueOf(p.ripple), sl, new ColorDrawable(0xFFFFFFFF));
        }
        // Material Design 3 shapes: full-pill fields, 16dp FAB and server tiles, 12dp cards, 8dp chips
        if (res == R.drawable.input_bg) return round(p.surfaceHigh, 24 * d);
        if (res == R.drawable.fab_bg) {
            return new RippleDrawable(ColorStateList.valueOf(alpha(p.onContainer, 0x33)), round(p.container, 16 * d), null);
        }
        if (res == R.drawable.guild_bg) return round(p.surfaceHigh, 16 * d);
        if (res == R.drawable.guild_bg_selected) return round(p.accent, 16 * d);
        if (res == R.drawable.jump_pill) return round(p.container, 20 * d);
        if (res == R.drawable.unread_pill) return round(p.textBright, 4 * d);
        if (res == R.drawable.warning_bg) {
            GradientDrawable g = round(p.warningBg, 12 * d);
            g.setStroke((int) d, p.danger);
            return g;
        }
        if (res == R.drawable.embed_bg) {
            GradientDrawable g = new GradientDrawable();
            g.setColor(p.embedBg);
            float r = 12 * d;
            g.setCornerRadii(new float[] { 0, 0, r, r, r, r, 0, 0 });
            return g;
        }
        if (res == R.drawable.react_bg) return react(p.reactPressed, p.reactBg, p.outlineVariant, d);
        if (res == R.drawable.react_bg_me) return react(darken(p.secondaryContainer, 0.1f), p.reactMeBg, p.accent, d);
        return Resources.getSystem().getDrawable(android.R.color.transparent);
    }

    private static Drawable react(int pressed, int fill, int stroke, float d) {
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[] { android.R.attr.state_pressed }, round(pressed, 8 * d));
        GradientDrawable n = round(fill, 8 * d);
        n.setStroke((int) d, stroke);
        sl.addState(new int[0], n);
        return sl;
    }

    public static GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        return g;
    }

    /** The app bar: solid, or a top-to-bottom gradient, with an optional line along the bottom. */
    public Drawable appBarDrawable() {
        Drawable base = appBar2 != 0
                ? new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] { appBar, appBar2 })
                : new ColorDrawable(appBar);
        if (appBarLine == 0) return base;
        float d = Resources.getSystem().getDisplayMetrics().density;
        LayerDrawable l = new LayerDrawable(new Drawable[] { new ColorDrawable(appBarLine), base });
        l.setLayerInset(1, 0, 0, 0, Math.max(2, (int) (2 * d)));
        return l;
    }

    /** A small set of colors to show a theme in the picker: bar, bar 2, background, surface, accent, text. */
    public int[] swatch() { return new int[] { appBar, appBar2 != 0 ? appBar2 : appBar, bg, bgDark, accent, text, appBarLine }; }

    // ---- presets ------------------------------------------------------------------------

    public static final String[] IDS = {
            "material_you", "material_you_dark", "material_you_light", "discord_dark", "amoled", "discord_light", "custom" };

    public static List<Palette> all(Context c) {
        appCtx = c.getApplicationContext();
        SharedPreferences sp = c.getSharedPreferences("fivecord", Context.MODE_PRIVATE);
        List<Palette> l = new ArrayList<>();
        for (String id : IDS) l.add(byId(id, sp));
        return Collections.unmodifiableList(l);
    }

    static Palette byId(String id, SharedPreferences sp) {
        switch (id) {
            case "discord_dark": return DISCORD_DARK();
            case "amoled": return AMOLED();
            case "discord_light": return DISCORD_LIGHT();
            case "custom": return custom(sp);
            case "material_you_dark": return you("material_you_dark", "Material You Dark", false);
            case "material_you_light": return you("material_you_light", "Material You Light", true);
            default: {
                Context c = appCtx;
                boolean night = c == null || (c.getResources().getConfiguration().uiMode
                        & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES;
                return you("material_you", "Material You", !night);
            }
        }
    }

    // ---- Material You -------------------------------------------------------------------

    /** A system palette color (tone 0..1000 as Android names them: 10 = 99%, 500 = 50%, 900 = 10%). */
    private static int sys(Context c, String palette, int tone) {
        int id = c.getResources().getIdentifier("system_" + palette + "_" + tone, "color", "android");
        return id != 0 ? c.getResources().getColor(id, null) : 0;
    }

    /**
     * Material Design 3 color roles from Android 12's dynamic palette (falls back to the M3
     * baseline, seeded with Discord blurple, when there's no context). Dark: surface N10,
     * primary P80; light: surface N99, primary P40.
     */
    static Palette you(String id, String name, boolean light) {
        Context c = appCtx;
        int[] a1 = new int[14], a2 = new int[14], a3 = new int[14], n1 = new int[14], n2 = new int[14];
        int[] tones = { 0, 10, 50, 100, 200, 300, 400, 500, 600, 700, 800, 900, 1000 };
        if (c != null) {
            for (int i = 0; i < tones.length; i++) {
                a1[i] = sys(c, "accent1", tones[i]); a2[i] = sys(c, "accent2", tones[i]); a3[i] = sys(c, "accent3", tones[i]);
                n1[i] = sys(c, "neutral1", tones[i]); n2[i] = sys(c, "neutral2", tones[i]);
            }
        }
        if (c == null || a1[4] == 0) { // baseline tonal palettes around #5865F2
            a1 = new int[]{ 0xFFFFFFFF, 0xFFFEFBFF, 0xFFF0EFFF, 0xFFDFE0FF, 0xFFBCC2FF, 0xFF98A1FF, 0xFF7780F9, 0xFF5D66DD, 0xFF444CC3, 0xFF2930AB, 0xFF0B0D8F, 0xFF000569, 0xFF000000, 0 };
            a2 = new int[]{ 0xFFFFFFFF, 0xFFFEFBFF, 0xFFF0EFFF, 0xFFE0E1F9, 0xFFC4C5DD, 0xFFA8AAC1, 0xFF8E90A6, 0xFF74768B, 0xFF5B5D72, 0xFF444659, 0xFF2D2F42, 0xFF181A2C, 0xFF000000, 0 };
            a3 = new int[]{ 0xFFFFFFFF, 0xFFFFFBFF, 0xFFFFEBF9, 0xFFFFD7F6, 0xFFE8B4E1, 0xFFCB9AC5, 0xFFAE80A9, 0xFF92678F, 0xFF774F75, 0xFF5E385D, 0xFF452146, 0xFF2D0B30, 0xFF000000, 0 };
            n1 = new int[]{ 0xFFFFFFFF, 0xFFFEFBFF, 0xFFF2F0F4, 0xFFE4E1E6, 0xFFC8C5CA, 0xFFACAAAF, 0xFF919094, 0xFF77767A, 0xFF5E5E62, 0xFF46464A, 0xFF303034, 0xFF1B1B1F, 0xFF000000, 0 };
            n2 = new int[]{ 0xFFFFFFFF, 0xFFFEFBFF, 0xFFF2F0FA, 0xFFE3E1EC, 0xFFC7C5D0, 0xFFABAAB4, 0xFF908F9A, 0xFF767680, 0xFF5D5D67, 0xFF46464F, 0xFF2F3038, 0xFF1A1B23, 0xFF000000, 0 };
        }
        // index: 0=T100 1=T99 2=T95 3=T90 4=T80 5=T70 6=T60 7=T50 8=T40 9=T30 10=T20 11=T10 12=T0
        Palette p = new Palette(id, name);
        p.dynamic = true;
        p.light = light;
        if (!light) {
            int surface = blend(n1[11], n1[12], 0.25f);              // ~N6
            p.bg = surface;
            p.bgDark = blend(n1[11], n1[10], 0.15f);                  // surface container low
            p.surfaceHigh = blend(n1[11], n1[10], 0.65f);             // container high ~N17
            p.surfaceHighest = blend(n1[10], n1[9], 0.2f);            // ~N22
            p.bgDarker = blend(n1[11], n1[10], 0.4f);                 // container ~N12
            p.bgDarkest = blend(n1[11], n1[12], 0.55f);
            p.text = n1[3]; p.textBright = n1[2]; p.textMuted = n2[4]; p.subtle = n2[3];
            p.accent = a1[4]; p.onAccent = a1[10]; p.accentLight = a1[3];
            p.container = a1[9]; p.onContainer = a1[3];
            p.secondaryContainer = a2[9]; p.onSecondaryContainer = a2[3];
            p.tertiary = a3[4];
            p.outline = n2[6]; p.outlineVariant = n2[9];
            p.link = a1[4];
            p.danger = 0xFFF2B8B5; p.success = 0xFF6DD58C;
            p.pressed = alpha(n1[3], 0x1F); p.ripple = alpha(n1[3], 0x29); p.selected = p.secondaryContainer;
            p.warningBg = 0xFF601410; p.mentionRow = alpha(a3[4], 0x1F); p.mentionBar = a3[4];
            p.mentionBg = alpha(a1[4], 0x33); p.mentionFg = a1[3];
            p.spoilerBg = n1[10]; p.quote = n2[8];
            p.reactMeText = a2[3];
        } else {
            p.bg = blend(n1[1], n1[2], 0.25f);                        // ~N98
            p.bgDark = blend(n1[1], n1[2], 0.6f);                     // container low ~N96
            p.bgDarker = n1[2];                                       // container ~N94
            p.surfaceHigh = blend(n1[2], n1[3], 0.4f);                // ~N92
            p.surfaceHighest = n1[3];                                 // N90
            p.bgDarkest = n1[4];
            p.text = n1[11]; p.textBright = blend(n1[11], n1[12], 0.4f); p.textMuted = n2[9]; p.subtle = n2[8];
            p.accent = a1[8]; p.onAccent = a1[0]; p.accentLight = a1[9];
            p.container = a1[3]; p.onContainer = a1[11];
            p.secondaryContainer = a2[3]; p.onSecondaryContainer = a2[11];
            p.tertiary = a3[8];
            p.outline = n2[7]; p.outlineVariant = n2[4];
            p.link = a1[8];
            p.danger = 0xFFB3261E; p.success = 0xFF146C2E;
            p.pressed = alpha(n1[11], 0x14); p.ripple = alpha(n1[11], 0x1F); p.selected = p.secondaryContainer;
            p.warningBg = 0xFFF9DEDC; p.mentionRow = alpha(a3[8], 0x1A); p.mentionBar = a3[8];
            p.mentionBg = alpha(a1[8], 0x26); p.mentionFg = a1[9];
            p.spoilerBg = n1[10]; p.quote = n2[5];
            p.reactMeText = a2[11];
        }
        p.secondary = p.secondaryContainer;
        // M3 top app bar: the surface itself, no line or shadow; system bars match it
        p.appBar = p.bg; p.appBar2 = 0; p.appBarLine = 0; p.appBarText = p.textBright; p.appBarSub = p.textMuted;
        p.statusBar = p.bg; p.navBar = p.bgDark;
        p.codeBg = p.surfaceHigh; p.embedBg = p.bgDarker;
        p.reactBg = p.bgDarker; p.reactPressed = p.surfaceHighest; p.reactMeBg = p.secondaryContainer; p.reactText = p.subtle;
        p.unreadPill = p.textBright;
        return p;
    }

    /** Discord's own dark look (5Cord's default). Exact Discord colors. */
    static Palette DISCORD_DARK() {
        Palette p = dark("discord_dark", "Discord Dark", 0xFF313338, 0xFF2B2D31, 0xFF1E1F22, 0xFF111214, 0xFF5865F2);
        p.mentionFg = 0xFFC9CDFB;
        p.reactMeText = 0xFFDEE0FC;
        return p;
    }

    static Palette AMOLED() {
        Palette p = dark("amoled", "AMOLED Black", 0xFF000000, 0xFF0B0B0C, 0xFF000000, 0xFF000000, 0xFF5865F2);
        p.warningBg = 0xFF2A160E;
        p.embedBg = 0xFF121315;
        p.reactBg = 0xFF121315;
        p.reactPressed = 0xFF26282C;
        p.codeBg = 0xFF121315;
        p.secondary = 0xFF35373C;
        p.mentionFg = 0xFFC9CDFB;
        p.appBarLine = 0xFF1E1F22;
        return p;
    }

    static Palette DISCORD_LIGHT() {
        Palette p = light("discord_light", "Discord Light", 0xFFFFFFFF, 0xFFF2F3F5, 0xFFE3E5E8, 0xFF5865F2);
        p.text = 0xFF313338; p.textBright = 0xFF060607; p.textMuted = 0xFF5C5E66; p.subtle = 0xFF4E5058;
        p.link = 0xFF006CE7;
        p.appBar = 0xFFFFFFFF; p.appBarText = 0xFF060607; p.appBarSub = 0xFF5C5E66; p.appBarLine = 0xFFE3E5E8;
        p.statusBar = 0xFF80848E;
        return p;
    }

    // ---- custom -------------------------------------------------------------------------

    public static final String[] BASES = { "dark", "light", "black" };

    /** Custom: a base (dark / light / black) with your own accent, app bar and background. 0 = base default. */
    static Palette custom(SharedPreferences sp) {
        String base = sp.getString("theme_custom_base", "dark");
        int accent = sp.getInt("theme_custom_accent", 0xFF5865F2);
        int bar = sp.getInt("theme_custom_bar", 0);
        int bg = sp.getInt("theme_custom_bg", 0);
        Palette p;
        if ("light".equals(base)) {
            int b = bg != 0 ? bg : 0xFFFFFFFF;
            p = light("custom", "Custom", b, darken(b, 0.05f), darken(b, 0.11f), accent);
            if (!isLight(b)) p = dark("custom", "Custom", b, darken(b, 0.12f), darken(b, 0.38f), darken(b, 0.65f), accent);
        } else if ("black".equals(base)) {
            int b = bg != 0 ? bg : 0xFF000000;
            p = dark("custom", "Custom", b, lighten(b, 0.04f), b, 0xFF000000, accent);
            p.embedBg = p.reactBg = p.codeBg = lighten(b, 0.08f);
        } else {
            int b = bg != 0 ? bg : 0xFF313338;
            p = dark("custom", "Custom", b, darken(b, 0.12f), darken(b, 0.38f), darken(b, 0.65f), accent);
            if (isLight(b)) p = light("custom", "Custom", b, darken(b, 0.05f), darken(b, 0.11f), accent);
        }
        if (bar != 0) {
            p.appBar = bar;
            boolean lightBar = isLight(bar);
            p.appBarText = lightBar ? 0xFF111111 : 0xFFFFFFFF;
            p.appBarSub = lightBar ? 0xFF555555 : 0xCCFFFFFF;
            p.statusBar = darken(bar, 0.25f);
            p.appBarLine = 0;
        }
        return p;
    }

    public static void saveCustom(Context c, String base, int accent, int bar, int bg) {
        c.getSharedPreferences("fivecord", Context.MODE_PRIVATE).edit()
                .putString("theme_custom_base", base).putInt("theme_custom_accent", accent)
                .putInt("theme_custom_bar", bar).putInt("theme_custom_bg", bg)
                .putString("theme", "custom").apply();
        load(c);
    }

    public static String customBase(Context c) { return c.getSharedPreferences("fivecord", 0).getString("theme_custom_base", "dark"); }
    public static int customAccent(Context c) { return c.getSharedPreferences("fivecord", 0).getInt("theme_custom_accent", 0xFF5865F2); }
    public static int customBar(Context c) { return c.getSharedPreferences("fivecord", 0).getInt("theme_custom_bar", 0); }
    public static int customBg(Context c) { return c.getSharedPreferences("fivecord", 0).getInt("theme_custom_bg", 0); }

    // ---- building blocks ----------------------------------------------------------------

    private static Palette dark(String id, String name, int bg, int bgDark, int bgDarker, int bgDarkest, int accent) {
        Palette p = new Palette(id, name);
        p.light = false;
        p.bg = bg; p.bgDark = bgDark; p.bgDarker = bgDarker; p.bgDarkest = bgDarkest;
        p.text = 0xFFDBDEE1; p.textBright = 0xFFF2F3F5; p.textMuted = 0xFF949BA4; p.subtle = 0xFFB5BAC1;
        p.link = 0xFF00A8FC;
        p.accent = accent; p.accentLight = blend(accent, 0xFFFFFFFF, 0.35f);
        p.onAccent = isLight(accent) ? 0xFF111111 : 0xFFFFFFFF;
        p.danger = 0xFFF23F43; p.success = 0xFF248046; p.secondary = 0xFF4E5058;
        p.pressed = 0x22FFFFFF; p.ripple = 0x33FFFFFF; p.selected = 0x33FFFFFF;
        p.appBar = bgDarker; p.appBar2 = 0; p.appBarLine = 0; p.appBarText = p.textBright; p.appBarSub = p.textMuted;
        p.statusBar = bgDarkest; p.navBar = bgDarkest;
        p.warningBg = 0xFF4A2B1E; p.mentionRow = 0x1AFAA81A; p.mentionBar = 0xFFF0B132;
        p.mentionBg = (accent & 0x00FFFFFF) | 0x40000000; p.mentionFg = blend(accent, 0xFFFFFFFF, 0.65f);
        p.codeBg = bgDarker; p.spoilerBg = darken(bgDarkest, 0.2f); p.quote = 0xFF4E5058;
        p.embedBg = bgDark; p.reactBg = bgDark; p.reactPressed = lighten(bgDark, 0.08f);
        p.reactMeBg = (accent & 0x00FFFFFF) | 0x4D000000; p.reactMeText = blend(accent, 0xFFFFFFFF, 0.8f); p.reactText = p.subtle;
        p.unreadPill = p.textBright;
        p.container = blend(accent, bgDarker, 0.55f); p.onContainer = blend(accent, 0xFFFFFFFF, 0.8f);
        p.secondaryContainer = blend(accent, bgDark, 0.75f); p.onSecondaryContainer = p.textBright;
        p.tertiary = 0xFFF0B132;
        p.surfaceHigh = lighten(bgDark, 0.06f); p.surfaceHighest = lighten(bgDark, 0.12f);
        p.outline = 0xFF80848E; p.outlineVariant = lighten(bgDark, 0.14f);
        return p;
    }

    private static Palette light(String id, String name, int bg, int bgDark, int bgDarker, int accent) {
        Palette p = new Palette(id, name);
        p.light = true;
        p.bg = bg; p.bgDark = bgDark; p.bgDarker = bgDarker; p.bgDarkest = 0xFF1E1F22;
        p.text = 0xFF2E3035; p.textBright = 0xFF060607; p.textMuted = 0xFF6D6F78; p.subtle = 0xFF4E5058;
        p.link = 0xFF006CE7;
        p.accent = accent; p.accentLight = darken(accent, 0.15f);
        p.onAccent = isLight(accent) ? 0xFF111111 : 0xFFFFFFFF;
        p.danger = 0xFFDA373C; p.success = 0xFF248046; p.secondary = 0xFF6D6F78;
        p.pressed = 0x14000000; p.ripple = 0x22000000; p.selected = 0x1A000000;
        p.appBar = bgDark; p.appBar2 = 0; p.appBarLine = 0; p.appBarText = p.textBright; p.appBarSub = p.textMuted;
        p.statusBar = 0xFF5C5E66; p.navBar = 0xFF000000;
        p.warningBg = 0xFFFDECEC; p.mentionRow = 0x26F0B232; p.mentionBar = 0xFFE0A21F;
        p.mentionBg = (accent & 0x00FFFFFF) | 0x26000000; p.mentionFg = darken(accent, 0.25f);
        p.codeBg = bgDarker; p.spoilerBg = 0xFF1E1F22; p.quote = 0xFFC4C9CE;
        p.embedBg = bgDark; p.reactBg = bgDark; p.reactPressed = darken(bgDark, 0.08f);
        p.reactMeBg = (accent & 0x00FFFFFF) | 0x26000000; p.reactMeText = darken(accent, 0.3f); p.reactText = p.subtle;
        p.unreadPill = p.textBright;
        p.container = blend(accent, 0xFFFFFFFF, 0.75f); p.onContainer = darken(accent, 0.55f);
        p.secondaryContainer = blend(accent, 0xFFFFFFFF, 0.85f); p.onSecondaryContainer = p.textBright;
        p.tertiary = 0xFFB0740B;
        p.surfaceHigh = darken(bgDark, 0.04f); p.surfaceHighest = darken(bgDark, 0.08f);
        p.outline = 0xFF80848E; p.outlineVariant = darken(bgDark, 0.12f);
        return p;
    }

    // ---- color math ---------------------------------------------------------------------

    public static int blend(int a, int b, float t) {
        int r = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.argb(Color.alpha(a), r, g, bl);
    }

    public static int darken(int c, float t) { return blend(c, 0xFF000000, t); }
    public static int lighten(int c, float t) { return blend(c, 0xFFFFFFFF, t); }
    public static int alpha(int c, int a) { return (c & 0x00FFFFFF) | (a << 24); }

    /** Relative luminance above the middle: dark text reads better on it. */
    public static boolean isLight(int c) {
        double l = 0.2126 * lin(Color.red(c)) + 0.7152 * lin(Color.green(c)) + 0.0722 * lin(Color.blue(c));
        return l > 0.4;
    }

    private static double lin(int v) {
        double s = v / 255.0;
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }
}
