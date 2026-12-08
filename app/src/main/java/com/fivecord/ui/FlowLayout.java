package com.fivecord.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

/** Lays children out left to right, wrapping to new rows (reaction chips). */
public final class FlowLayout extends ViewGroup {
    private int gap;

    public FlowLayout(Context c) { this(c, null); }
    public FlowLayout(Context c, AttributeSet a) {
        super(c, a);
        gap = (int) (4 * c.getResources().getDisplayMetrics().density);
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int maxW = MeasureSpec.getSize(wSpec) - getPaddingLeft() - getPaddingRight();
        if (MeasureSpec.getMode(wSpec) == MeasureSpec.UNSPECIFIED) maxW = Integer.MAX_VALUE;
        int x = 0, y = 0, rowH = 0, usedW = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            measureChild(c, MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
            if (x > 0 && x + cw > maxW) { x = 0; y += rowH + gap; rowH = 0; }
            x += cw + gap;
            usedW = Math.max(usedW, x - gap);
            rowH = Math.max(rowH, ch);
        }
        int h = getChildCount() == 0 ? 0 : y + rowH;
        int w = MeasureSpec.getMode(wSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(wSpec) : usedW + getPaddingLeft() + getPaddingRight();
        setMeasuredDimension(w, resolveSize(h + getPaddingTop() + getPaddingBottom(), hSpec));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int maxW = r - l - getPaddingLeft() - getPaddingRight();
        int x = 0, y = 0, rowH = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c.getVisibility() == GONE) continue;
            int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
            if (x > 0 && x + cw > maxW) { x = 0; y += rowH + gap; rowH = 0; }
            c.layout(getPaddingLeft() + x, getPaddingTop() + y, getPaddingLeft() + x + cw, getPaddingTop() + y + ch);
            x += cw + gap;
            rowH = Math.max(rowH, ch);
        }
    }
}
