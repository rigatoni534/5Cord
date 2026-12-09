package com.fivecord.util;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import java.lang.reflect.Constructor;
import java.util.HashMap;
import java.util.Map;

/**
 * Recolors XML layouts for the current theme as they're inflated. A view whose attributes point
 * at one of 5Cord's color or background resources (textColor="@color/text_muted",
 * background="@drawable/row_bg", …) is created here and then painted from the Palette; every
 * other view is left to the normal inflater. Dialog inflaters are clones of the activity's and
 * inherit this factory, so AlertDialogs are touched up too (panel, title, message, buttons).
 */
public final class ThemeInflater implements LayoutInflater.Factory2 {
    private static final String NS = "http://schemas.android.com/apk/res/android";
    private static final String[] PREFIXES = { "android.widget.", "android.view.", "android.webkit." };
    private static final Map<String, Constructor<? extends View>> CTORS = new HashMap<>();
    private static final Class<?>[] SIG = { Context.class, AttributeSet.class };

    public static void install(Activity a) {
        LayoutInflater li = a.getLayoutInflater();
        if (li.getFactory() == null) li.setFactory2(new ThemeInflater());
    }

    @Override public View onCreateView(String name, Context ctx, AttributeSet attrs) { return onCreateView(null, name, ctx, attrs); }

    @Override public View onCreateView(View parent, String name, Context ctx, AttributeSet attrs) {
        if ("fragment".equals(name) || "include".equals(name) || "merge".equals(name) || "ViewStub".equals(name)) return null;
        int textColor = res(attrs, "textColor"), hint = res(attrs, "textColorHint"), linkColor = res(attrs, "textColorLink");
        int background = res(attrs, "background"), tint = res(attrs, "tint"), divider = res(attrs, "divider");
        int id = res(attrs, "id");
        boolean dialogPart = id == android.R.id.button1 || id == android.R.id.button2 || id == android.R.id.button3
                || id == android.R.id.message || id == ctxId(ctx, "alertTitle") || id == ctxId(ctx, "parentPanel");
        boolean themed = Palette.isColor(textColor) || Palette.isColor(hint) || Palette.isColor(linkColor)
                || Palette.isColor(background) || Palette.isDrawable(background) || Palette.isColor(tint)
                || Palette.isColor(divider) || dialogPart;
        if (!themed) return null;
        View v = create(name, ctx, attrs);
        if (v == null) return null;
        Palette p = Palette.get();
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            if (Palette.isColor(textColor)) t.setTextColor(Palette.c(textColor));
            if (Palette.isColor(hint)) t.setHintTextColor(Palette.c(hint));
            if (Palette.isColor(linkColor)) t.setLinkTextColor(Palette.c(linkColor));
        }
        if (Palette.isColor(background)) v.setBackgroundColor(Palette.c(background));
        else if (Palette.isDrawable(background)) v.setBackground(Palette.drawable(background));
        if (v instanceof ImageView && Palette.isColor(tint)) ((ImageView) v).setColorFilter(Palette.c(tint));
        if (v instanceof ListView && Palette.isColor(divider)) {
            ListView lv = (ListView) v;
            int h = lv.getDividerHeight();
            lv.setDivider(new ColorDrawable(Palette.c(divider)));
            lv.setDividerHeight(h);
        }
        if (dialogPart) {
            if (id == ctxId(ctx, "parentPanel")) roundPanel(v, p.light ? 0xFFFFFFFF : p.bgDark);
            else if (v instanceof Button) ((Button) v).setTextColor(p.accentLight);
            else if (v instanceof TextView) ((TextView) v).setTextColor(id == android.R.id.message ? p.text : p.textBright);
        }
        return v;
    }

    /**
     * Dialogs get rounded corners (12dp) and a soft shadow: the panel draws the card and the
     * window's own square background is swapped for a see-through one with the same margins.
     */
    public static void roundPanel(final View panel, int color) {
        final float d = panel.getResources().getDisplayMetrics().density;
        android.graphics.drawable.GradientDrawable card = new android.graphics.drawable.GradientDrawable();
        card.setColor(color);
        card.setCornerRadius(12 * d);
        panel.setBackground(card);
        panel.setElevation(12 * d);
        panel.setClipToOutline(true);
        panel.post(new Runnable() { @Override public void run() {
            View root = panel.getRootView();
            if (root == null || root == panel) return;
            int in = (int) (16 * d);
            root.setBackground(new android.graphics.drawable.InsetDrawable(new ColorDrawable(0), in, in, in, in));
        }});
    }

    private static int ctxId(Context ctx, String name) {
        Integer cached = IDS.get(name);
        if (cached == null) {
            cached = ctx.getResources().getIdentifier(name, "id", "android");
            IDS.put(name, cached);
        }
        return cached;
    }

    private static final Map<String, Integer> IDS = new HashMap<>();

    private static int res(AttributeSet attrs, String attr) {
        return attrs.getAttributeResourceValue(NS, attr, 0);
    }

    private static View create(String name, Context ctx, AttributeSet attrs) {
        if (name.indexOf('.') >= 0) return make(name, ctx, attrs);
        for (String prefix : PREFIXES) {
            View v = make(prefix + name, ctx, attrs);
            if (v != null) return v;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static View make(String cls, Context ctx, AttributeSet attrs) {
        try {
            Constructor<? extends View> c;
            synchronized (CTORS) {
                c = CTORS.get(cls);
                if (c == null && !CTORS.containsKey(cls)) {
                    try {
                        c = (Constructor<? extends View>) ctx.getClassLoader().loadClass(cls).asSubclass(View.class).getConstructor(SIG);
                        c.setAccessible(true);
                    } catch (ClassNotFoundException e) { c = null; }
                    CTORS.put(cls, c);
                }
            }
            return c == null ? null : c.newInstance(ctx, attrs);
        } catch (Exception e) {
            return null;
        }
    }
}
