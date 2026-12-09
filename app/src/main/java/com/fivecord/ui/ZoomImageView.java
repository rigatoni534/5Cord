package com.fivecord.ui;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.widget.ImageView;

/** Minimal pinch-zoom / pan / double-tap image view (no libraries). */
public final class ZoomImageView extends ImageView {
    private final Matrix m = new Matrix();
    private final ScaleGestureDetector scaler;
    private final GestureDetector gestures;
    private float minScale = 1f;

    /** Swipe a picture that isn't zoomed up or down to close it; tap to show or hide the bars. */
    public interface Host {
        void onTap();
        void onDrag(float dy);
        void onDragEnd(float dy, boolean fling);
    }
    public Host host;
    private boolean dragging;
    private float dragY;

    public boolean isZoomed() { return scale() > minScale * 1.05f; }

    public ZoomImageView(Context c) {
        super(c);
        setScaleType(ScaleType.MATRIX);
        scaler = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                float cur = scale();
                float f = d.getScaleFactor();
                float target = Math.max(minScale, Math.min(cur * f, minScale * 8));
                f = target / cur;
                m.postScale(f, f, d.getFocusX(), d.getFocusY());
                clamp();
                return true;
            }
        });
        gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                if (host != null) host.onTap();
                return true;
            }
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (dragging && host != null && Math.abs(vy) > 1500) {
                    dragging = false;
                    host.onDragEnd(dragY, true);
                    dragY = 0;
                    return true;
                }
                return false;
            }
            @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (host != null && !isZoomed() && !scaler.isInProgress() && b.getPointerCount() == 1
                        && (dragging || Math.abs(b.getY() - a.getY()) > Math.abs(b.getX() - a.getX()) * 1.5f)) {
                    dragging = true;
                    dragY = b.getY() - a.getY();
                    host.onDrag(dragY);
                    return true;
                }
                m.postTranslate(-dx, -dy);
                clamp();
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) {
                if (scale() > minScale * 1.1f) fit();
                else { float f = 2.5f; m.postScale(f, f, e.getX(), e.getY()); clamp(); }
                return true;
            }
        });
    }

    private float scale() {
        float[] v = new float[9];
        m.getValues(v);
        return v[Matrix.MSCALE_X];
    }

    @Override public void setImageDrawable(Drawable d) {
        super.setImageDrawable(d);
        fit();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        fit();
    }

    private void fit() {
        Drawable d = getDrawable();
        if (d == null || getWidth() == 0) return;
        float dw = d.getIntrinsicWidth(), dh = d.getIntrinsicHeight();
        minScale = Math.min(getWidth() / dw, getHeight() / dh);
        m.reset();
        m.postScale(minScale, minScale);
        m.postTranslate((getWidth() - dw * minScale) / 2f, (getHeight() - dh * minScale) / 2f);
        setImageMatrix(m);
    }

    private void clamp() {
        Drawable d = getDrawable();
        if (d == null) return;
        RectF r = new RectF(0, 0, d.getIntrinsicWidth(), d.getIntrinsicHeight());
        m.mapRect(r);
        float dx = 0, dy = 0;
        if (r.width() <= getWidth()) dx = (getWidth() - r.width()) / 2f - r.left;
        else if (r.left > 0) dx = -r.left;
        else if (r.right < getWidth()) dx = getWidth() - r.right;
        if (r.height() <= getHeight()) dy = (getHeight() - r.height()) / 2f - r.top;
        else if (r.top > 0) dy = -r.top;
        else if (r.bottom < getHeight()) dy = getHeight() - r.bottom;
        m.postTranslate(dx, dy);
        setImageMatrix(m);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        scaler.onTouchEvent(e);
        if (!scaler.isInProgress()) gestures.onTouchEvent(e);
        if ((e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) && dragging) {
            dragging = false;
            if (host != null) host.onDragEnd(dragY, false);
            dragY = 0;
        }
        return true;
    }
}
