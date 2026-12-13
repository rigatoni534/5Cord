package com.fivecord.util;

import android.app.ActionBar;
import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.graphics.PorterDuff;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toolbar;

import com.fivecord.R;

/**
 * Paints each screen's window, status bar, navigation bar and app bar from the Palette,
 * and switches light palettes to the compiled light theme (so dialogs, menus, text fields
 * and switches are light too). Driven from App's activity lifecycle callbacks.
 */
public final class ThemeChrome {
    private ThemeChrome() {}

    /** From onActivityCreated: before the activity sets its content. */
    public static void onCreated(Activity a) {
        Palette.refreshDynamic(a); // Material You: wallpaper colors and dark mode may have changed
        Palette p = Palette.get();
        int theme = themeOf(a);
        boolean image = theme == R.style.AppTheme_Image;
        if (p.light && !image) {
            if (theme == R.style.AppTheme_NoBar) a.setTheme(R.style.AppThemeLight_NoBar);
            else if (theme == R.style.AppTheme || theme == 0) a.setTheme(R.style.AppThemeLight);
        }
        ThemeInflater.install(a);
        if (image) return;
        Window w = a.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(p.bg));
        bars(w, p);
    }

    /** Status and navigation bars in the palette's colors, with dark icons on light bars. */
    static void bars(Window w, Palette p) {
        w.setStatusBarColor(p.statusBar);
        w.setNavigationBarColor(p.navBar);
        w.setNavigationBarDividerColor(0);
        // before setContentView there is no decor view yet (getInsetsController would crash):
        // onResumed sets the icon colors then
        if (w.peekDecorView() == null) return;
        android.view.WindowInsetsController c = w.getInsetsController();
        if (c != null) appearance(c, p);
    }

    private static void appearance(android.view.WindowInsetsController c, Palette p) {
        int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        int v = (Palette.isLight(p.statusBar) ? android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS : 0)
                | (Palette.isLight(p.navBar) ? android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS : 0);
        c.setSystemBarsAppearance(v, mask);
    }

    /**
     * The View screens were laid out for windows that stop at the system bars. With a modern target
     * the window is always edge to edge, so pad the content by the bars, the cutout and the keyboard.
     * Screens with an app bar get their top inset from it.
     */
    public static void edgeToEdge(final Activity a) {
        if (android.os.Build.VERSION.SDK_INT < 35) return; // older Androids fit the window to the bars already
        if (themeOf(a) == R.style.AppTheme_Image) return; // full-screen viewers handle it themselves
        final View content = a.findViewById(android.R.id.content);
        if (content == null) return;
        content.setOnApplyWindowInsetsListener((v, in) -> {
            android.graphics.Insets b = in.getInsets(android.view.WindowInsets.Type.systemBars()
                    | android.view.WindowInsets.Type.displayCutout());
            android.graphics.Insets ime = in.getInsets(android.view.WindowInsets.Type.ime());
            ActionBar ab = a.getActionBar();
            int top = ab != null && ab.isShowing() ? 0 : b.top;
            v.setPadding(b.left, top, b.right, Math.max(b.bottom, ime.bottom));
            return in;
        });
        content.requestApplyInsets();
    }

    /** From onActivityResumed: the app bar exists by now; repaint it (cheap, and catches theme changes). */
    public static void onResumed(Activity a) {
        if (themeOf(a) == R.style.AppTheme_Image) return;
        final Palette p = Palette.get();
        Window w = a.getWindow();
        bars(w, p);
        ActionBar ab = a.getActionBar();
        if (ab == null) return;
        ab.setBackgroundDrawable(p.appBarDrawable());
        ab.setElevation(0); // Material 3 top app bars are flat (same color as the screen)
        ab.setHomeAsUpIndicator(Icons.get(a, R.drawable.mi_arrow_back, p.appBarText, 24));
        int id = a.getResources().getIdentifier("action_bar", "id", "android");
        View v = id != 0 ? w.getDecorView().findViewById(id) : null;
        if (!(v instanceof Toolbar)) return;
        final Toolbar tb = (Toolbar) v;
        tb.setTitleTextAppearance(a, R.style.M3_TitleLarge);
        tb.setSubtitleTextAppearance(a, R.style.M3_Subtitle);
        tb.setTitleTextColor(p.appBarText);
        tb.setSubtitleTextColor(p.appBarSub);
        if (tb.getTag(R.id.tag_theme_bar) == null) {
            tb.setTag(R.id.tag_theme_bar, Boolean.TRUE);
            tb.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
                @Override public void onGlobalLayout() { tint(tb, Palette.get().appBarText); }
            });
        }
        tint(tb, p.appBarText);
    }

    /** Action icons, the overflow ⋮ and the up arrow follow the app bar's text color. */
    /** Pictures in the app bar that keep their own colors (a DM's profile picture). */
    public static final java.util.Map<Drawable, Boolean> keepColors = new java.util.WeakHashMap<>();

    static void tint(View v, int color) {
        if (v instanceof ImageView) {
            Drawable d = ((ImageView) v).getDrawable();
            if (d != null && keepColors.containsKey(d)) {
                ((ImageView) v).clearColorFilter();
                v.setTag(R.id.tag_theme_bar, null);
            } else if (d != null && !Integer.valueOf(color).equals(v.getTag(R.id.tag_theme_bar))) {
                ((ImageView) v).setColorFilter(color, PorterDuff.Mode.SRC_IN);
                v.setTag(R.id.tag_theme_bar, color);
            }
        } else if (v instanceof TextView) {
            for (Drawable d : ((TextView) v).getCompoundDrawables()) {
                if (d != null) d.setColorFilter(color, PorterDuff.Mode.SRC_IN);
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) tint(g.getChildAt(i), color);
        }
    }

    private static int themeOf(Activity a) {
        try {
            ActivityInfo ai = a.getPackageManager().getActivityInfo(a.getComponentName(), 0);
            return ai.getThemeResource();
        } catch (Exception e) {
            return 0;
        }
    }
}
