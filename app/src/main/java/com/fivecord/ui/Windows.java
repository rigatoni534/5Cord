package com.fivecord.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Point;
import android.text.InputType;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;

import com.fivecord.R;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * Every window 5Cord has on screen (the activity plus any menu, dialog, sheet or popup above it),
 * found through the platform's window list, so a screenshot shows exactly what you see.
 */
final class Windows {
    private static final String TAG = "5Cord/Windows";

    static final class Win {
        View view;
        WindowManager.LayoutParams params;
    }

    /** Bottom to top. Falls back to just the activity if the platform list can't be read. */
    static List<Win> visible(Activity act) {
        List<Win> out = new ArrayList<>();
        try {
            Class<?> g = Class.forName("android.view.WindowManagerGlobal");
            Object inst = g.getMethod("getInstance").invoke(null);
            Field fr = g.getDeclaredField("mRoots");
            Field fp = g.getDeclaredField("mParams");
            fr.setAccessible(true);
            fp.setAccessible(true);
            List<?> roots = new ArrayList<>((List<?>) fr.get(inst));
            List<?> params = new ArrayList<>((List<?>) fp.get(inst));
            for (int i = 0; i < roots.size() && i < params.size(); i++) {
                Object r = roots.get(i);
                Field fv = r.getClass().getDeclaredField("mView");
                fv.setAccessible(true);
                View v = (View) fv.get(r);
                if (v == null || v.getVisibility() != View.VISIBLE || v.getWidth() == 0 || !v.isShown()) continue;
                if (FloatingShot.TAG.equals(v.getTag())) continue; // never the button itself
                Win w = new Win();
                w.view = v;
                w.params = (WindowManager.LayoutParams) params.get(i);
                out.add(w);
            }
        } catch (Throwable t) {
            Log.w(TAG, "window list", t);
            out.clear();
        }
        // the platform list is in the order windows were added, not how they're stacked: a dialog
        // opened in onCreate is added before its activity. Sort by layer (stable, so equal stays in order).
        java.util.Collections.sort(out, new java.util.Comparator<Win>() {
            @Override public int compare(Win a, Win b) { return layer(a.params.type) - layer(b.params.type); }
        });
        if (out.isEmpty()) {
            Win w = new Win();
            w.view = act.getWindow().getDecorView();
            w.params = act.getWindow().getAttributes();
            out.add(w);
        }
        return out;
    }

    /** Activities at the bottom, then dialogs and other app windows, then panels/popups, then system ones. */
    private static int layer(int type) {
        if (type == WindowManager.LayoutParams.TYPE_BASE_APPLICATION) return 0;
        if (type < WindowManager.LayoutParams.FIRST_SUB_WINDOW) return 1;
        if (type < WindowManager.LayoutParams.FIRST_SYSTEM_WINDOW) return 2;
        return 3;
    }

    /** True when something other than the activity itself (a menu, dialog, sheet) is open. */
    static boolean popupOpen(Activity act) {
        View decor = act.getWindow().getDecorView();
        for (Win w : visible(act)) if (w.view != decor && w.params.type != WindowManager.LayoutParams.TYPE_TOAST) return true;
        return false;
    }

    /** All windows drawn into one picture the size of the screen, dimming where a dialog dims. */
    static Bitmap capture(Activity act) {
        Point size = new Point();
        act.getWindowManager().getDefaultDisplay().getRealSize(size);
        Bitmap b = Bitmap.createBitmap(size.x, size.y, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        int[] loc = new int[2];
        for (Win w : visible(act)) {
            if ((w.params.flags & WindowManager.LayoutParams.FLAG_DIM_BEHIND) != 0) {
                c.drawColor(Color.argb((int) (255 * w.params.dimAmount), 0, 0, 0));
            }
            View fab = w.view.findViewWithTag(FloatingShot.TAG); // the in-window button (older phones' fallback)
            int was = fab != null ? fab.getVisibility() : View.GONE;
            if (fab != null) fab.setVisibility(View.INVISIBLE);
            w.view.getLocationOnScreen(loc);
            c.save();
            c.translate(loc[0], loc[1]);
            w.view.draw(c);
            c.restore();
            drawVideo(w.view, c); // video pictures live on their own surface: copy the current frame in
            if (fab != null) fab.setVisibility(was);
        }
        return b;
    }

    /** A view that can say which video frame it's showing (for SurfaceViews, which can't be copied). */
    public interface FrameSource { Bitmap frame(); }

    /** Draws what each visible TextureView (videos, looping GIF videos) is showing, at its place on screen. */
    private static void drawVideo(View v, Canvas c) {
        if (v.getVisibility() != View.VISIBLE || v.getWidth() == 0) return;
        Object src = v.getTag(com.fivecord.R.id.tag_frame);
        if (src instanceof FrameSource && !(v instanceof android.view.TextureView && ((android.view.TextureView) v).isAvailable())) {
            Bitmap frame = null;
            try { frame = ((FrameSource) src).frame(); } catch (Throwable ignored) {}
            if (frame != null) {
                int[] at = new int[2];
                v.getLocationOnScreen(at);
                c.drawBitmap(frame, null, new android.graphics.Rect(at[0], at[1], at[0] + v.getWidth(), at[1] + v.getHeight()),
                        new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
                frame.recycle();
            }
            return;
        }
        if (v instanceof android.view.TextureView) {
            android.view.TextureView tv = (android.view.TextureView) v;
            if (!tv.isAvailable() || tv.getAlpha() == 0f) return;
            Bitmap frame = null;
            try { frame = tv.getBitmap(); } catch (Throwable ignored) {}
            if (frame == null) return;
            int[] at = new int[2];
            tv.getLocationOnScreen(at);
            android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
            p.setAlpha((int) (255 * tv.getAlpha()));
            c.drawBitmap(frame, null, new android.graphics.Rect(at[0], at[1], at[0] + tv.getWidth(), at[1] + tv.getHeight()), p);
            frame.recycle();
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) drawVideo(g.getChildAt(i), c);
        }
    }

    // ---- sensitive information ----------------------------------------------------------

    /** Mark a view whose contents shouldn't end up in a screenshot without asking (email, token, codes). */
    static void markSensitive(View v) { if (v != null) v.setTag(R.id.tag_sensitive, Boolean.TRUE); }

    /** Whether any window shows a password, token, login email or 2FA code right now. */
    static boolean showsSensitive(Activity act) {
        for (Win w : visible(act)) if (sensitive(w.view)) return true;
        return false;
    }

    private static boolean sensitive(View v) {
        if (v.getVisibility() != View.VISIBLE) return false;
        if (v instanceof EditText) {
            EditText e = (EditText) v;
            int var = e.getInputType() & InputType.TYPE_MASK_VARIATION;
            boolean pw = (e.getInputType() & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT
                    && (var == InputType.TYPE_TEXT_VARIATION_PASSWORD || var == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    || var == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD);
            if ((pw || Boolean.TRUE.equals(v.getTag(R.id.tag_sensitive))) && e.length() > 0) return true;
            return false;
        }
        if (Boolean.TRUE.equals(v.getTag(R.id.tag_sensitive))) return true;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) if (sensitive(g.getChildAt(i))) return true;
        }
        return false;
    }
}
