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
 * 5Cord themes. Every color the app draws comes from the current Palette instead of compiled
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

    /** Read the chosen theme from settings. Call at startup and whenever it changes. */
    public static void load(Context c) {
        SharedPreferences sp = c.getSharedPreferences("fivecord", Context.MODE_PRIVATE);
        String id = sp.getString("theme", null);
        if (id == null) id = sp.getBoolean("amoled", false) ? "amoled" : "discord_dark";
        cur = byId(id, sp);
    }

    public static void set(Context c, String id) {
        c.getSharedPreferences("fivecord", Context.MODE_PRIVATE).edit().putString("theme", id).apply();
        load(c);
    }

    public static String currentId(Context c) {
        SharedPreferences sp = c.getSharedPreferences("fivecord", Context.MODE_PRIVATE);
        String id = sp.getString("theme", null);
        return id != null ? id : sp.getBoolean("amoled", false) ? "amoled" : "discord_dark";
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
        if (res == R.drawable.input_bg) return round(p.bgDarker, 8 * d);
        if (res == R.drawable.fab_bg) {
            GradientDrawable o = new GradientDrawable();
            o.setShape(GradientDrawable.OVAL);
            o.setColor(p.accent);
            return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), o, null);
        }
        if (res == R.drawable.guild_bg) {
            GradientDrawable o = new GradientDrawable();
            o.setShape(GradientDrawable.OVAL);
            o.setColor(p.bg);
            return o;
        }
        if (res == R.drawable.guild_bg_selected) return round(p.accent, 16 * d);
        if (res == R.drawable.jump_pill) return round(p.accent, 18 * d);
        if (res == R.drawable.unread_pill) return round(p.textBright, 4 * d);
        if (res == R.drawable.warning_bg) {
            GradientDrawable g = round(p.warningBg, 8 * d);
            g.setStroke((int) d, p.danger);
            return g;
        }
        if (res == R.drawable.embed_bg) {
            GradientDrawable g = new GradientDrawable();
            g.setColor(p.embedBg);
            float r = 4 * d;
            g.setCornerRadii(new float[] { 0, 0, r, r, r, r, 0, 0 });
            return g;
        }
        if (res == R.drawable.react_bg) return react(p.reactPressed, p.reactBg, p.reactBg, d);
        if (res == R.drawable.react_bg_me) return react(darken(p.accent, 0.2f), p.reactMeBg, p.accent, d);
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
            "discord_dark", "amoled", "discord_light", "touchwiz_light", "touchwiz_dark",
            "material_light", "material_dark", "custom" };

    public static List<Palette> all(Context c) {
        SharedPreferences sp = c.getSharedPreferences("fivecord", Context.MODE_PRIVATE);
        List<Palette> l = new ArrayList<>();
        for (String id : IDS) l.add(byId(id, sp));
        return Collections.unmodifiableList(l);
    }

    static Palette byId(String id, SharedPreferences sp) {
        switch (id) {
            case "amoled": return AMOLED();
            case "discord_light": return DISCORD_LIGHT();
            case "touchwiz_light": return TOUCHWIZ_LIGHT();
            case "touchwiz_dark": return TOUCHWIZ_DARK();
            case "material_light": return MATERIAL_LIGHT();
            case "material_dark": return MATERIAL_DARK();
            case "custom": return custom(sp);
            default: return DISCORD_DARK();
        }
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

    /** Galaxy-era TouchWiz (Nature UX) feel: light grey lists, a glossy light app bar with a blue line, black status bar. */
    static Palette TOUCHWIZ_LIGHT() {
        Palette p = light("touchwiz_light", "TouchWiz Light", 0xFFFAFAFA, 0xFFF0F0F0, 0xFFE0E0E0, 0xFF1C8DD9);
        p.text = 0xFF2B2B2B; p.textBright = 0xFF0A0A0A; p.textMuted = 0xFF6F6F6F; p.subtle = 0xFF4A4A4A;
        p.link = 0xFF1279C2;
        p.appBar = 0xFFF8F8F8; p.appBar2 = 0xFFD6D6D6; p.appBarLine = 0xFF1C8DD9;
        p.appBarText = 0xFF1A1A1A; p.appBarSub = 0xFF5C5C5C;
        p.statusBar = 0xFF000000; p.navBar = 0xFF000000;
        return p;
    }

    /** Older TouchWiz dark: near-black lists, a dark glossy app bar with a cyan-blue line. */
    static Palette TOUCHWIZ_DARK() {
        Palette p = dark("touchwiz_dark", "TouchWiz Dark", 0xFF101010, 0xFF1B1B1B, 0xFF272727, 0xFF000000, 0xFF2F9BDB);
        p.text = 0xFFE4E4E4; p.textBright = 0xFFFFFFFF; p.textMuted = 0xFF9C9C9C; p.subtle = 0xFFBDBDBD;
        p.link = 0xFF4DB7F2;
        p.appBar = 0xFF424242; p.appBar2 = 0xFF1C1C1C; p.appBarLine = 0xFF2F9BDB;
        p.statusBar = 0xFF000000; p.navBar = 0xFF000000;
        return p;
    }

    /** Stock Android 5 Material Design: indigo app bar, pink accent, light grey background. */
    static Palette MATERIAL_LIGHT() {
        Palette p = light("material_light", "Material Light", 0xFFFAFAFA, 0xFFFFFFFF, 0xFFEEEEEE, 0xFFFF4081);
        p.text = 0xFF424242; p.textBright = 0xFF212121; p.textMuted = 0xFF757575; p.subtle = 0xFF616161;
        p.link = 0xFF3F51B5;
        p.accentLight = 0xFFE91E63;
        p.appBar = 0xFF3F51B5; p.appBarText = 0xFFFFFFFF; p.appBarSub = 0xFFC5CAE9;
        p.statusBar = 0xFF303F9F;
        p.mentionBg = 0x263F51B5; p.mentionFg = 0xFF303F9F;
        return p;
    }

    /** Material Design dark: grey 900 surfaces, teal app bar and accent. */
    static Palette MATERIAL_DARK() {
        Palette p = dark("material_dark", "Material Dark", 0xFF303030, 0xFF424242, 0xFF212121, 0xFF000000, 0xFF009688);
        p.text = 0xFFE0E0E0; p.textBright = 0xFFFFFFFF; p.textMuted = 0xFFA0A0A0; p.subtle = 0xFFBDBDBD;
        p.link = 0xFF64FFDA;
        p.accentLight = 0xFF64FFDA;
        p.appBar = 0xFF00796B; p.appBarText = 0xFFFFFFFF; p.appBarSub = 0xFFB2DFDB;
        p.statusBar = 0xFF004D40;
        p.secondary = 0xFF616161;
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
