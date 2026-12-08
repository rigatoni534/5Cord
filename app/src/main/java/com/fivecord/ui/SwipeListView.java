package com.fivecord.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.ListView;

import com.fivecord.R;
import com.fivecord.util.Icons;

/**
 * A ListView whose rows can be dragged to the left, revealing a reply arrow; letting go past
 * the threshold calls the listener (Discord's swipe to reply). Vertical scrolling and long
 * presses work as before: a drag only counts once it is clearly sideways.
 */
public final class SwipeListView extends ListView {
    public interface OnSwipe { void onSwipe(int adapterPosition); }

    private OnSwipe listener;
    private final int slop;
    private final float threshold, max;
    private final Drawable icon;
    private float downX, downY;
    private int downPos = -1;
    private View child;
    private boolean swiping, armed;

    public SwipeListView(Context c, AttributeSet a) {
        super(c, a);
        float d = c.getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        threshold = 64 * d;
        max = 96 * d;
        icon = Icons.get(c, R.drawable.mi_reply, com.fivecord.util.Palette.get().text, 24);
    }

    public void setOnSwipe(OnSwipe l) { listener = l; }

    private void down(MotionEvent ev) {
        downX = ev.getX();
        downY = ev.getY();
        downPos = pointToPosition((int) downX, (int) downY);
        child = downPos >= 0 ? getChildAt(downPos - getFirstVisiblePosition()) : null;
        swiping = false;
        armed = false;
    }

    private boolean startsSwipe(MotionEvent ev) {
        if (listener == null || child == null || downPos < getHeaderViewsCount()) return false;
        float dx = ev.getX() - downX, dy = ev.getY() - downY;
        return dx < -slop && Math.abs(dx) > 2 * Math.abs(dy);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: down(ev); break;
            case MotionEvent.ACTION_MOVE:
                if (!swiping && startsSwipe(ev)) { swiping = true; return true; }
                break;
            default:
        }
        return swiping || super.onInterceptTouchEvent(ev);
    }

    @Override public boolean onTouchEvent(MotionEvent ev) {
        int act = ev.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN && !swiping) down(ev);
        if (!swiping && act == MotionEvent.ACTION_MOVE && startsSwipe(ev)) {
            swiping = true;
            MotionEvent cancel = MotionEvent.obtain(ev);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.onTouchEvent(cancel); // stop the list's own scroll / long press
            cancel.recycle();
        }
        if (!swiping) return super.onTouchEvent(ev);
        getParent().requestDisallowInterceptTouchEvent(true);
        float dx = ev.getX() - downX + slop;
        float tx = Math.max(-max, Math.min(0, dx));
        switch (act) {
            case MotionEvent.ACTION_MOVE:
                child.setTranslationX(tx);
                boolean nowArmed = tx <= -threshold;
                if (nowArmed && !armed) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                armed = nowArmed;
                invalidate();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                final View c = child;
                c.animate().translationX(0).setDuration(150).start();
                postInvalidateOnAnimation();
                postDelayed(new Runnable() { @Override public void run() { invalidate(); } }, 170);
                if (act == MotionEvent.ACTION_UP && armed && listener != null) listener.onSwipe(downPos - getHeaderViewsCount());
                swiping = false;
                armed = false;
                break;
            }
            default:
        }
        return true;
    }

    @Override protected void dispatchDraw(Canvas c) {
        super.dispatchDraw(c);
        View ch = child;
        if (ch == null || ch.getParent() != this) return;
        float tx = ch.getTranslationX();
        if (tx >= -1) return;
        int s = icon.getIntrinsicWidth();
        float progress = Math.min(1f, -tx / threshold);
        int cx = (int) (getWidth() + tx / 2), cy = (ch.getTop() + ch.getBottom()) / 2;
        icon.setAlpha((int) (255 * progress));
        icon.setBounds(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2);
        icon.draw(c);
    }
}
