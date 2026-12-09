package com.fivecord.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import com.fivecord.util.ImageLoader;
import com.fivecord.util.Palette;

import java.util.ArrayList;
import java.util.List;

/**
 * Up to two round profile pictures, each tucked halfway under the next, then a "+N" bubble for
 * everyone else (the typing bar: "Clyde, ice, and 2 more are typing…").
 */
public final class AvatarStack extends View {
    private final List<String> urls = new ArrayList<>();
    private final List<Bitmap> pics = new ArrayList<>();
    private int more;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG),
            text = new Paint(Paint.ANTI_ALIAS_FLAG), img = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    public AvatarStack(Context c) { this(c, null); }
    public AvatarStack(Context c, AttributeSet a) {
        super(c, a);
        ring.setStyle(Paint.Style.STROKE);
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
    }

    /** Test hook: how many pictures and the "+N". */
    public int pictures() { return urls.size(); }
    public int more() { return more; }

    public void set(ImageLoader images, List<String> list, int moreCount) {
        if (list.equals(urls) && moreCount == more) return;
        urls.clear();
        urls.addAll(list);
        pics.clear();
        for (int i = 0; i < list.size(); i++) pics.add(null);
        more = moreCount;
        int px = size();
        for (int i = 0; i < list.size(); i++) {
            final int idx = i;
            final String u = list.get(i);
            if (u == null) continue;
            images.get(u, px * 2, px * 2, new ImageLoader.Got() {
                @Override public void got(Bitmap b) {
                    if (idx < urls.size() && u.equals(urls.get(idx))) { pics.set(idx, b); invalidate(); }
                }
            });
        }
        requestLayout();
        invalidate();
    }

    private int size() {
        int h = getLayoutParams() != null && getLayoutParams().height > 0 ? getLayoutParams().height : (int) (20 * getResources().getDisplayMetrics().density);
        return h;
    }

    private int count() { return urls.size() + (more > 0 ? 1 : 0); }

    @Override protected void onMeasure(int w, int h) {
        int s = size(), n = count();
        // each circle after the first only adds half its width
        int width = n == 0 ? 0 : s + (n - 1) * s / 2;
        setMeasuredDimension(width, s);
    }

    @Override protected void onDraw(Canvas c) {
        int s = getHeight();
        float r = s / 2f, d = getResources().getDisplayMetrics().density;
        int bg = Palette.get().bg;
        ring.setColor(bg);
        ring.setStrokeWidth(2 * d);
        for (int i = 0; i < count(); i++) {
            float cx = r + i * s / 2f;
            if (i < urls.size()) {
                Bitmap b = pics.get(i);
                if (b != null) {
                    BitmapShader sh = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                    Matrix m = new Matrix();
                    float sc = s / (float) Math.min(b.getWidth(), b.getHeight());
                    m.setScale(sc, sc);
                    m.postTranslate(cx - r - (b.getWidth() * sc - s) / 2f, -(b.getHeight() * sc - s) / 2f);
                    sh.setLocalMatrix(m);
                    img.setShader(sh);
                    c.drawCircle(cx, r, r, img);
                } else {
                    fill.setColor(Palette.get().bgDarker);
                    c.drawCircle(cx, r, r, fill);
                }
            } else {
                fill.setColor(Palette.get().bgDarker);
                c.drawCircle(cx, r, r, fill);
                text.setColor(Palette.get().textBright);
                String t = "+" + more;
                text.setTextSize(s * (t.length() > 2 ? 0.42f : 0.5f));
                c.drawText(t, cx, r - (text.ascent() + text.descent()) / 2, text);
            }
            // a ring in the background color separates each circle from the one it covers
            if (i > 0) c.drawCircle(cx, r, r - d, ring);
        }
    }
}
