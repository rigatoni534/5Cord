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

    /** Add, keep or remove the button on this activity to match the setting. Call from onResume. */
    public static void update(final Activity act) {
        App app = App.get(act);
        ViewGroup content = (ViewGroup) act.findViewById(android.R.id.content);
        if (content == null) return;
        View existing = content.findViewWithTag(TAG);
        boolean want = app.prefs.floatShot() && app.loggedIn() && !(act instanceof LoginActivity)
                && !(act instanceof ShareActivity) && !act.getWindow().isFloating();
        if (!want) {
            if (existing != null) content.removeView(existing);
            return;
        }
        if (existing != null) {
            existing.bringToFront();
            place(act, existing, false);
            return;
        }
        content.addView(make(act, content));
    }

    private static View make(final Activity act, final ViewGroup content) {
        final float d = act.getResources().getDisplayMetrics().density;
        final int size = (int) (SIZE_DP * d);
        final ImageView b = new ImageView(act);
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
        b.setElevation(6 * d);
        b.setContentDescription("Screenshot");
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
        float left = fx * rangeX, right = (1 - fx) * rangeX, top = fy * rangeY, bottom = (1 - fy) * rangeY;
        float min = Math.min(Math.min(left, right), Math.min(top, bottom));
        if (min == left || min == right) {
            fx = min == left ? 0 : 1;
            if (top < corner) fy = 0; else if (bottom < corner) fy = 1;
        } else {
            fy = min == top ? 0 : 1;
            if (left < corner) fx = 0; else if (right < corner) fx = 1;
        }
        App.get(act).prefs.setFloatPos(fx, fy);
        place(act, b, true);
    }

    private static void open(Activity act) {
        if (act instanceof ChatActivity) Screenshot.start((ChatActivity) act, null);
        else Screenshot.raw(act);
    }

    private static void hide(Activity act, View b) {
        App.get(act).prefs.setFloatShot(false);
        ((ViewGroup) b.getParent()).removeView(b);
        Toast.makeText(act, "Screenshot button hidden. Turn it back on in Settings → Appearance.", Toast.LENGTH_LONG).show();
    }

    private static float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }
}
