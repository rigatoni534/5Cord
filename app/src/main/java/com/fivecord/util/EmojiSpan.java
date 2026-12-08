package com.fivecord.util;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.text.Spanned;
import android.text.style.ReplacementSpan;
import android.widget.TextView;

/**
 * A custom emoji drawn inline in text. The size is fixed up front so the line
 * doesn't jump when the picture arrives; bind() starts the downloads.
 */
public final class EmojiSpan extends ReplacementSpan {
    public final String url, name;
    final int size;
    Bitmap bm;
    private static final Paint FILTER = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);

    public EmojiSpan(String url, String name, int sizePx) {
        this.url = url;
        this.name = name;
        this.size = sizePx;
    }

    @Override public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
        if (fm != null) {
            Paint.FontMetricsInt p = paint.getFontMetricsInt();
            int textH = p.descent - p.ascent;
            int extra = Math.max(0, size - textH);
            fm.ascent = p.ascent - extra / 2;
            fm.descent = p.descent + (extra - extra / 2);
            fm.top = fm.ascent;
            fm.bottom = fm.descent;
            fm.leading = 0;
        }
        return size + 2;
    }

    @Override public void draw(Canvas c, CharSequence text, int start, int end, float x, int top, int y, int bottom, Paint paint) {
        if (bm == null || bm.isRecycled()) return;
        int cy = (top + bottom) / 2;
        Rect dst = new Rect((int) x + 1, cy - size / 2, (int) x + 1 + size, cy - size / 2 + size);
        c.drawBitmap(bm, null, dst, FILTER);
    }

    /** Start loading every emoji in tv's text; the view redraws as each one arrives. */
    public static void bind(final TextView tv, ImageLoader images) {
        CharSequence t = tv.getText();
        if (!(t instanceof Spanned)) return;
        EmojiSpan[] spans = ((Spanned) t).getSpans(0, t.length(), EmojiSpan.class);
        for (final EmojiSpan sp : spans) {
            if (sp.bm != null) continue;
            Bitmap c = images.peek(sp.url);
            if (c != null) { sp.bm = c; continue; }
            images.get(sp.url, sp.size, sp.size, new ImageLoader.Got() {
                @Override public void got(Bitmap b) { sp.bm = b; tv.invalidate(); }
            });
        }
    }
}
