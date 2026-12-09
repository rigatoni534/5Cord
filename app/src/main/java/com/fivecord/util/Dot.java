package com.fivecord.util;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ImageSpan;

/** A small colored circle drawn as a picture (status, role color), instead of a "●" character. */
public final class Dot {
    private Dot() {}

    public static GradientDrawable drawable(Context ctx, int color, float sizeDp) {
        int px = Math.max(2, (int) (sizeDp * ctx.getResources().getDisplayMetrics().density));
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        g.setSize(px, px);
        g.setBounds(0, 0, px, px);
        return g;
    }

    /** "(dot) text", the dot vertically centered on the text. */
    public static SpannableStringBuilder prefix(Context ctx, int color, float sizeDp, CharSequence text) {
        SpannableStringBuilder sb = new SpannableStringBuilder("\u2009 ");
        sb.setSpan(new CenteredImageSpan(drawable(ctx, color, sizeDp)), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.append(text);
        return sb;
    }

    static final class CenteredImageSpan extends ImageSpan {
        CenteredImageSpan(android.graphics.drawable.Drawable d) { super(d); }
        @Override public void draw(android.graphics.Canvas c, CharSequence text, int start, int end, float x, int top, int y, int bottom, android.graphics.Paint p) {
            android.graphics.drawable.Drawable d = getDrawable();
            android.graphics.Paint.FontMetricsInt fm = p.getFontMetricsInt();
            int ty = y + (fm.descent + fm.ascent) / 2 - d.getBounds().height() / 2;
            c.save();
            c.translate(x, ty);
            d.draw(c);
            c.restore();
        }
    }
}
