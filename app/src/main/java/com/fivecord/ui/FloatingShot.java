package com.fivecord.ui;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.Prefs;
import com.fivecord.R;

/**
 * 5Cord's floating screenshot button: a small round button on top of every screen.
 * Drag it anywhere; on release it snaps to the nearest edge (or corner, when it's close to one).
 * Tap: open the screenshot tool. Long-press: hide it (Settings → Appearance brings it back).
 * The position is kept as fractions of the screen, so it survives rotation and the keyboard.
 */
public final class FloatingShot {
    private FloatingShot() {}

    public static final String TAG = "float_shot";
    private static final int SIZE_DP = 48, MARGIN_DP = 10, CORNER_DP = 72;

    /** The activity on screen (for the overlay button), and whether one is resumed. */
    private static java.lang.ref.WeakReference<Activity> current = new java.lang.ref.WeakReference<>(null);
    private static boolean resumed;
    private static View overlay;
    private static final Handler main = new Handler(Looper.getMainLooper());

    /**
     * The button floats in its own window above everything 5Cord shows (menus, dialogs, sheets) when
     * the phone allows it: always on Android 5, after "Display over other apps" on 6+. Otherwise
     * it sits inside each screen.
     */
    public static boolean overlayAllowed(android.content.Context ctx) {
        return android.os.Build.VERSION.SDK_INT < 23 || android.provider.Settings.canDrawOverlays(ctx);
    }

    private static boolean wanted(Activity act) {
        App app = App.get(act);
        return app.prefs.floatShot() && !(act instanceof ShareActivity) && !act.getWindow().isFloating();
    }

    /** Add, keep or remove the button to match the setting. Call from onResume. */
    public static void update(final Activity act) {
        current = new java.lang.ref.WeakReference<>(act);
        resumed = true;
        ViewGroup content = (ViewGroup) act.findViewById(android.R.id.content);
        View inWindow = content != null ? content.findViewWithTag(TAG) : null;
        boolean want = wanted(act);
        if (overlayAllowed(act)) {
            if (inWindow != null) content.removeView(inWindow);
            if (want) showOverlay(act); else hideOverlay();
            return;
        }
        hideOverlay();
        if (content == null) return;
        if (!want) {
            if (inWindow != null) content.removeView(inWindow);
            return;
        }
        if (inWindow != null) {
            inWindow.bringToFront();
            place(act, inWindow, false);
            return;
        }
        content.addView(make(act, content));
    }

    /** Call from onPause: the overlay goes away when 5Cord leaves the screen. */
    public static void paused(Activity act) {
        if (current.get() != act) return;
        resumed = false;
        main.postDelayed(new Runnable() { @Override public void run() { if (!resumed) hideOverlay(); } }, 400);
    }

    /** Test hook: the overlay button, if showing. */
    public static View overlayView() { return overlay; }

    private static void hideOverlay() {
        if (overlay == null) return;
        try { ((android.view.WindowManager) overlay.getContext().getSystemService(android.content.Context.WINDOW_SERVICE)).removeView(overlay); }
        catch (Exception ignored) {}
        overlay = null;
    }

    @SuppressWarnings("deprecation")
    private static void showOverlay(Activity act) {
        if (overlay != null) { placeOverlay(act.getApplicationContext(), false); return; }
        final android.content.Context ctx = act.getApplicationContext();
        final android.view.WindowManager wm = (android.view.WindowManager) ctx.getSystemService(android.content.Context.WINDOW_SERVICE);
        final float d = ctx.getResources().getDisplayMetrics().density;
        final int size = (int) (SIZE_DP * d);
        final ImageView b = button(ctx);
        final android.view.WindowManager.LayoutParams lp = new android.view.WindowManager.LayoutParams(size, size,
                android.os.Build.VERSION.SDK_INT >= 26 ? android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : android.view.WindowManager.LayoutParams.TYPE_PHONE,
                android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                android.graphics.PixelFormat.TRANSLUCENT);
        lp.gravity = android.view.Gravity.TOP | android.view.Gravity.LEFT;
        lp.setTitle("5Cord screenshot");
        final int slop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        b.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            int startX, startY;
            boolean dragging, longPressed;
            final Runnable longPress = new Runnable() { @Override public void run() {
                longPressed = true;
                b.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                App.get(ctx).prefs.setFloatShot(false);
                hideOverlay();
                Toast.makeText(ctx, "Screenshot button hidden. Turn it back on in Settings → Appearance.", Toast.LENGTH_LONG).show();
            }};
            @Override public boolean onTouch(View v, MotionEvent e) {
                android.view.WindowManager.LayoutParams p = (android.view.WindowManager.LayoutParams) b.getLayoutParams();
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX(); downY = e.getRawY();
                        startX = p.x; startY = p.y;
                        dragging = false; longPressed = false;
                        b.setAlpha(1f);
                        main.postDelayed(longPress, ViewConfiguration.getLongPressTimeout());
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        if (longPressed) return true;
                        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                        if (!dragging && Math.hypot(dx, dy) > slop) { dragging = true; main.removeCallbacks(longPress); }
                        if (dragging && overlay != null) {
                            int[] scr = screen(ctx);
                            p.x = (int) clamp(startX + dx, 0, scr[0] - size);
                            p.y = (int) clamp(startY + dy, 0, scr[1] - size);
                            wm.updateViewLayout(b, p);
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        main.removeCallbacks(longPress);
                        b.setAlpha(0.85f);
                        if (longPressed) return true;
                        if (dragging) snapOverlay(ctx);
                        else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                            Activity a = current.get();
                            if (a != null && resumed) open(a);
                        }
                        return true;
                    default:
                        return true;
                }
            }
        });
        try {
            wm.addView(b, lp);
            overlay = b;
            placeOverlay(ctx, false);
        } catch (Exception e) {
            // the phone refused the overlay window: fall back to the in-screen button
            android.util.Log.w("5Cord/Float", "overlay", e);
            overlay = null;
            ViewGroup content = (ViewGroup) act.findViewById(android.R.id.content);
            if (content != null && content.findViewWithTag(TAG) == null) content.addView(make(act, content));
        }
    }

    private static int[] screen(android.content.Context ctx) {
        android.util.DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        return new int[]{dm.widthPixels, dm.heightPixels};
    }

    /** Move the overlay to the saved spot (fractions of the screen). */
    private static void placeOverlay(android.content.Context ctx, boolean animate) {
        final View b = overlay;
        if (b == null) return;
        final android.view.WindowManager wm = (android.view.WindowManager) ctx.getSystemService(android.content.Context.WINDOW_SERVICE);
        final android.view.WindowManager.LayoutParams p = (android.view.WindowManager.LayoutParams) b.getLayoutParams();
        Prefs pr = App.get(ctx).prefs;
        float d = ctx.getResources().getDisplayMetrics().density;
        int m = (int) (MARGIN_DP * d), size = p.width;
        int[] scr = screen(ctx);
        int top = (int) (24 * d); // keep clear of the status bar
        final int tx = m + (int) (pr.floatX() * Math.max(0, scr[0] - size - 2 * m));
        final int ty = top + m + (int) (pr.floatY() * Math.max(0, scr[1] - size - 2 * m - top));
        if (!animate) {
            p.x = tx; p.y = ty;
            try { wm.updateViewLayout(b, p); } catch (Exception ignored) {}
            return;
        }
        final int fx = p.x, fy = p.y;
        android.animation.ValueAnimator va = android.animation.ValueAnimator.ofFloat(0, 1);
        va.setDuration(180);
        va.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(android.animation.ValueAnimator a) {
                if (overlay != b) return;
                float f = (Float) a.getAnimatedValue();
                p.x = (int) (fx + (tx - fx) * f);
                p.y = (int) (fy + (ty - fy) * f);
                try { wm.updateViewLayout(b, p); } catch (Exception ignored) {}
            }
        });
        va.start();
    }

    /** Snap the overlay to the closest edge (or corner) and remember the spot. */
    private static void snapOverlay(android.content.Context ctx) {
        View b = overlay;
        if (b == null) return;
        android.view.WindowManager.LayoutParams p = (android.view.WindowManager.LayoutParams) b.getLayoutParams();
        float d = ctx.getResources().getDisplayMetrics().density;
        float m = MARGIN_DP * d, corner = CORNER_DP * d, top = 24 * d;
        int[] scr = screen(ctx);
        float rangeX = Math.max(1, scr[0] - p.width - 2 * m), rangeY = Math.max(1, scr[1] - p.height - 2 * m - top);
        float fx = clamp((p.x - m) / rangeX, 0, 1), fy = clamp((p.y - m - top) / rangeY, 0, 1);
        float[] f = snapFractions(fx, fy, rangeX, rangeY, corner);
        App.get(ctx).prefs.setFloatPos(f[0], f[1]);
        placeOverlay(ctx, true);
    }

    private static float[] snapFractions(float fx, float fy, float rangeX, float rangeY, float corner) {
        float left = fx * rangeX, right = (1 - fx) * rangeX, top = fy * rangeY, bottom = (1 - fy) * rangeY;
        float min = Math.min(Math.min(left, right), Math.min(top, bottom));
        if (min == left || min == right) {
            fx = min == left ? 0 : 1;
            if (top < corner) fy = 0; else if (bottom < corner) fy = 1;
        } else {
            fy = min == top ? 0 : 1;
            if (left < corner) fx = 0; else if (right < corner) fx = 1;
        }
        return new float[]{fx, fy};
    }

    private static ImageView button(android.content.Context ctx) {
        final float d = ctx.getResources().getDisplayMetrics().density;
        ImageView b = new ImageView(ctx);
        b.setTag(TAG);
        b.setImageResource(R.drawable.mi_screenshot);
        int pad = (int) (12 * d);
        b.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(com.fivecord.util.Palette.get().accent);
        bg.setStroke((int) (1.5f * d), 0x55FFFFFF);
        b.setBackground(bg);
        b.setAlpha(0.85f);
        b.setContentDescription("Screenshot");
        return b;
    }

    private static View make(final Activity act, final ViewGroup content) {
        final float d = act.getResources().getDisplayMetrics().density;
        final int size = (int) (SIZE_DP * d);
        final ImageView b = button(act);
        b.setElevation(6 * d);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size);
        b.setLayoutParams(lp);

        final int slop = ViewConfiguration.get(act).getScaledTouchSlop();
        final Handler h = new Handler(Looper.getMainLooper());
        b.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY, startTx, startTy;
            boolean dragging, longPressed;
            final Runnable longPress = new Runnable() { @Override public void run() {
                longPressed = true;
                b.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                hide(act, b);
            }};

            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX(); downY = e.getRawY();
                        startTx = b.getTranslationX(); startTy = b.getTranslationY();
                        dragging = false; longPressed = false;
                        b.animate().cancel();
                        b.setAlpha(1f);
                        h.postDelayed(longPress, ViewConfiguration.getLongPressTimeout());
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        if (longPressed) return true;
                        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                        if (!dragging && Math.hypot(dx, dy) > slop) { dragging = true; h.removeCallbacks(longPress); }
                        if (dragging) {
                            b.setTranslationX(clamp(startTx + dx, 0, content.getWidth() - b.getWidth()));
                            b.setTranslationY(clamp(startTy + dy, 0, content.getHeight() - b.getHeight()));
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        h.removeCallbacks(longPress);
                        b.setAlpha(0.85f);
                        if (longPressed) return true;
                        if (dragging) snap(act, b, content);
                        else if (e.getActionMasked() == MotionEvent.ACTION_UP) open(act);
                        return true;
                    default:
                        return true;
                }
            }
        });
        // keep it on screen when the space changes (rotation, keyboard)
        content.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int bt, int ol, int ot, int or, int ob) {
                if (r - l != or - ol || bt - t != ob - ot) place(act, b, false);
            }
        });
        b.post(new Runnable() { @Override public void run() { place(act, b, false); } });
        return b;
    }

    /** Move to the saved spot (fractions of the free space). */
    private static void place(Activity act, View b, boolean animate) {
        View parent = (View) b.getParent();
        if (parent == null || parent.getWidth() == 0) return;
        Prefs p = App.get(act).prefs;
        float m = MARGIN_DP * act.getResources().getDisplayMetrics().density;
        float rangeX = Math.max(0, parent.getWidth() - b.getLayoutParams().width - 2 * m);
        float rangeY = Math.max(0, parent.getHeight() - b.getLayoutParams().height - 2 * m);
        float x = m + p.floatX() * rangeX, y = m + p.floatY() * rangeY;
        if (animate) b.animate().translationX(x).translationY(y).setDuration(180).start();
        else { b.setTranslationX(x); b.setTranslationY(y); }
    }

    /** Snap to the closest edge; into the corner too when within CORNER_DP of one. Saves the spot. */
    static void snap(Activity act, View b, View parent) {
        float d = act.getResources().getDisplayMetrics().density;
        float m = MARGIN_DP * d, corner = CORNER_DP * d;
        float rangeX = Math.max(1, parent.getWidth() - b.getWidth() - 2 * m);
        float rangeY = Math.max(1, parent.getHeight() - b.getHeight() - 2 * m);
        float fx = clamp((b.getTranslationX() - m) / rangeX, 0, 1);
        float fy = clamp((b.getTranslationY() - m) / rangeY, 0, 1);
        float[] f = snapFractions(fx, fy, rangeX, rangeY, corner);
        App.get(act).prefs.setFloatPos(f[0], f[1]);
        place(act, b, true);
    }

    /** In a chat with nothing open on top: choose messages or the raw screen. Otherwise: what's on screen, menus included. */
    static void open(Activity act) {
        if (act instanceof ChatActivity && !Windows.popupOpen(act)) Screenshot.start((ChatActivity) act, null);
        else Screenshot.raw(act);
    }

    private static void hide(Activity act, View b) {
        App.get(act).prefs.setFloatShot(false);
        ((ViewGroup) b.getParent()).removeView(b);
        Toast.makeText(act, "Screenshot button hidden. Turn it back on in Settings → Appearance.", Toast.LENGTH_LONG).show();
    }

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }
}
