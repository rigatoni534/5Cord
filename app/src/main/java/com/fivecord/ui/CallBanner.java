package com.fivecord.ui;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.fivecord.R;
import com.fivecord.util.Icons;
import com.fivecord.util.Palette;
import com.fivecord.voice.Calls;

import java.lang.ref.WeakReference;

/**
 * "In call with Alice • 3:07": a green strip (the theme's success color) across the top of every
 * screen while you're in a call and the call screen isn't open. It sits above the app bar,
 * colors the status bar to match, ticks every second, and a tap brings the call screen back.
 */
public final class CallBanner {
    private CallBanner() {}

    public static final String TAG = "call_banner";
    private static final int HEIGHT_DP = 30;
    private static WeakReference<Activity> current = new WeakReference<>(null);
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static boolean listening;

    private static final Calls.Listener changed = new Calls.Listener() {
        @Override public void onCallChanged() {
            Activity a = current.get();
            if (a != null) update(a);
        }
    };

    private static final Runnable tick = new Runnable() { @Override public void run() {
        Activity a = current.get();
        if (a == null || a.isFinishing()) return;
        update(a);
    }};

    /** Screens that get no banner: the call itself, and full-screen pictures and video. */
    private static boolean wanted(Activity a) {
        if (a instanceof CallActivity || a instanceof ImageActivity || a instanceof MediaActivity
                || a instanceof LoginActivity) return false;
        if (a.getWindow().isFloating()) return false;
        Calls c = Calls.get();
        return c.active();
    }

    /** From onResume (and on every call change while that screen is up). */
    public static void update(Activity a) {
        current = new WeakReference<>(a);
        if (!listening) { listening = true; Calls.get().addListener(changed); }
        main.removeCallbacks(tick);
        ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
        View root = decor.getChildCount() > 0 ? decor.getChildAt(0) : null;
        TextView bar = (TextView) decor.findViewWithTag(TAG);
        if (root == null || root == bar) return;
        Palette p = Palette.get();
        float d = a.getResources().getDisplayMetrics().density;
        int h = (int) (HEIGHT_DP * d + 0.5f);
        if (!wanted(a)) {
            if (bar != null) {
                decor.removeView(bar);
                setTopMargin(root, 0);
                a.getWindow().setStatusBarColor(p.statusBar);
            }
            return;
        }
        int color = p.success;
        int text = luminance(color) > 0.6 ? 0xFF111214 : Color.WHITE;
        int status = statusBarHeight(a);
        if (bar == null) {
            bar = new TextView(a);
            bar.setTag(TAG);
            bar.setSingleLine(true);
            bar.setEllipsize(TextUtils.TruncateAt.END);
            bar.setGravity(Gravity.CENTER);
            bar.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            bar.setTypeface(Typeface.DEFAULT_BOLD);
            bar.setContentDescription("Return to call");
            bar.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { CallActivity.open(v.getContext()); }
            });
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, status + h, Gravity.TOP);
            decor.addView(bar, lp);
        }
        bar.setPadding((int) (12 * d), status, (int) (12 * d), 0);
        bar.setBackgroundColor(color);
        bar.setTextColor(text);
        Icons.left(bar, R.drawable.mi_phone_in_talk, text, 16);
        bar.setCompoundDrawablePadding((int) (6 * d));
        bar.setText(Calls.get().bannerText());
        bar.bringToFront();
        setTopMargin(root, h);
        a.getWindow().setStatusBarColor(color);
        main.postDelayed(tick, 1000);
    }

    /** From onPause: stop ticking for a screen that's going away. */
    public static void paused(Activity a) {
        if (current.get() == a) main.removeCallbacks(tick);
    }

    private static void setTopMargin(View root, int m) {
        ViewGroup.LayoutParams lp = root.getLayoutParams();
        if (!(lp instanceof ViewGroup.MarginLayoutParams)) return;
        ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
        if (mlp.topMargin == m) return;
        mlp.topMargin = m;
        root.setLayoutParams(mlp);
    }

    private static int statusBarHeight(Activity a) {
        int id = a.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? a.getResources().getDimensionPixelSize(id) : (int) (24 * a.getResources().getDisplayMetrics().density);
    }

    private static double luminance(int c) {
        return (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)) / 255.0;
    }
}
