package com.fivecord.util.anim;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;

/**
 * A looping animation (GIF, APNG or Lottie) drawn by a shared background thread into an
 * off-screen bitmap, so scrolling stays smooth on a slow phone. Frames are only rendered
 * while the drawable is actually being drawn: when its view scrolls off screen or the
 * screen turns off, nothing invalidates it and the loop stops by itself; the next draw()
 * starts it again.
 */
public final class AnimDrawable extends Drawable {
    /** What an animation needs to provide. Implementations may keep state (one per drawable). */
    public interface Frames {
        int width();
        int height();
        /** Length of one loop in ms (0 = still image). */
        long duration();
        /** Draw the frame at t (0..duration) into c, which is width() x height() in size. */
        void render(Canvas c, long t);
        /** ms until the frame after t should be shown. */
        long nextDelay(long t);
    }

    private static Handler worker;
    private static final Handler main = new Handler(Looper.getMainLooper());
    /** Longest side of the off-screen buffer; bigger animations are scaled down then up. */
    private static final int MAX_BUFFER = 480;

    private static synchronized Handler worker() {
        if (worker == null) {
            HandlerThread t = new HandlerThread("anim", Process.THREAD_PRIORITY_DISPLAY + 2);
            t.start();
            worker = new Handler(t.getLooper());
        }
        return worker;
    }

    private final Frames frames;
    private final int bw, bh;
    private final float bufScale;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Object lock = new Object();
    private Bitmap front, back;
    private boolean pending, hasFrame;
    private long start = -1;
    private boolean drawn;
    private final Rect src = new Rect();

    public AnimDrawable(Frames f) {
        frames = f;
        int w = Math.max(1, f.width()), h = Math.max(1, f.height());
        float s = Math.min(1f, MAX_BUFFER / (float) Math.max(w, h));
        bufScale = s;
        bw = Math.max(1, Math.round(w * s));
        bh = Math.max(1, Math.round(h * s));
    }

    public Frames frames() { return frames; }

    @Override public int getIntrinsicWidth() { return frames.width(); }
    @Override public int getIntrinsicHeight() { return frames.height(); }

    @Override public void draw(Canvas c) {
        drawn = true;
        Bitmap b;
        synchronized (lock) { b = hasFrame ? front : null; }
        if (b != null) {
            src.set(0, 0, bw, bh);
            c.drawBitmap(b, src, getBounds(), paint);
        }
        if (!pending) {
            pending = true;
            worker().post(render);
        }
    }

    private final Runnable render = new Runnable() { @Override public void run() {
        long delay = 50;
        try {
            if (back == null) back = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            long now = SystemClock.uptimeMillis();
            if (start < 0) start = now;
            long dur = frames.duration();
            long t = dur > 0 ? (now - start) % dur : 0;
            back.eraseColor(0);
            Canvas c = new Canvas(back);
            if (bufScale != 1f) c.scale(bufScale, bufScale);
            frames.render(c, t);
            synchronized (lock) {
                Bitmap x = front; front = back; back = x;
                hasFrame = true;
            }
            delay = dur > 0 ? Math.max(16, frames.nextDelay(t) - (SystemClock.uptimeMillis() - now)) : -1;
        } catch (Throwable e) {
            delay = -1; // broken file / out of memory: keep the last frame
        }
        final long d = delay;
        main.post(new Runnable() { @Override public void run() {
            drawn = false;
            invalidateSelf(); // shows the new frame
            if (d < 0) return; // still image: nothing more to do (pending stays set)
            main.postDelayed(new Runnable() { @Override public void run() {
                pending = false;
                // Only keep going if the last frame was actually drawn (= still on screen).
                if (drawn) invalidateSelf();
            }}, d);
        }});
    }};

    /** Start from the first frame again (e.g. when a recycled view shows it anew). */
    public void restart() { start = -1; }

    @Override public void setAlpha(int a) { paint.setAlpha(a); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
