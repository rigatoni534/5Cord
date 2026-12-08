package com.fivecord.util;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.widget.TextView;

/** Material icons, tinted in code (compound-drawable tint only arrived in Android 6). */
public final class Icons {
    private Icons() {}

    public static Drawable get(Context ctx, int res, int color, float sizeDp) {
        Drawable d = ctx.getResources().getDrawable(res).mutate();
        d.setTint(color);
        int px = (int) (sizeDp * ctx.getResources().getDisplayMetrics().density + 0.5f);
        d.setBounds(0, 0, px, px);
        return d;
    }

    /** Put an icon at the start of a TextView. res 0 removes it. */
    public static void left(TextView t, int res, int color, float sizeDp) {
        Drawable d = res == 0 ? null : get(t.getContext(), res, color, sizeDp);
        t.setCompoundDrawables(d, null, null, null);
        t.setCompoundDrawablePadding(res == 0 ? 0 : (int) (8 * t.getResources().getDisplayMetrics().density));
    }

    public static void right(TextView t, int res, int color, float sizeDp) {
        Drawable d = res == 0 ? null : get(t.getContext(), res, color, sizeDp);
        t.setCompoundDrawables(null, null, d, null);
        t.setCompoundDrawablePadding(res == 0 ? 0 : (int) (6 * t.getResources().getDisplayMetrics().density));
    }
}
