package com.fivecord.util;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
import android.util.LruCache;
import android.widget.ImageView;

import com.fivecord.R;
import com.fivecord.net.Http;

import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Tiny lazy image loader: memory LRU capped at 1/8 of the app heap (max 16 MB),
 * OkHttp's disk cache underneath, downsampled decoding, newest request first.
 */
public final class ImageLoader {
    private static final String TAG = "12Cord/Images";
    private static final long MAX_DOWNLOAD = 12L * 1024 * 1024;

    private final Context ctx;
    private final LruCache<String, Bitmap> mem;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService pool;
    private final Set<String> failed = new HashSet<>();

    public ImageLoader(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        int heapMb = am != null ? am.getMemoryClass() : 64;
        int bytes = Math.min(16 * 1024 * 1024, heapMb * 1024 * 1024 / 8);
        mem = new LruCache<String, Bitmap>(bytes) {
            @Override protected int sizeOf(String k, Bitmap b) { return b.getRowBytes() * b.getHeight(); }
        };
        // LIFO queue: the rows the user is looking at now load first while scrolling.
        LinkedBlockingDeque<Runnable> q = new LinkedBlockingDeque<Runnable>() {
            @Override public boolean offer(Runnable r) { return super.offerFirst(r); }
        };
        pool = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS, q, new ThreadFactory() {
            @Override public Thread newThread(final Runnable r) {
                Thread t = new Thread(new Runnable() { @Override public void run() {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                    r.run();
                }}, "img");
                t.setDaemon(true);
                return t;
            }
        });
    }

    public void clear() {
        mem.evictAll();
        synchronized (failed) { failed.clear(); }
    }

    public void trim() { mem.trimToSize(mem.maxSize() / 2); }

    /** Load url into iv, decoded to at most maxW x maxH. circle = round avatar/icon. */
    public void load(final ImageView iv, final String url, final int maxW, final int maxH, final boolean circle) {
        final String key = url + (circle ? "#c" : "");
        iv.setTag(R.id.tag_image_url, key);
        Bitmap cached = url == null ? null : mem.get(key);
        if (cached != null) { iv.setImageBitmap(cached); return; }
        iv.setImageDrawable(null);
        if (url == null) return;
        synchronized (failed) { if (failed.contains(key)) return; }
        final WeakReference<ImageView> ref = new WeakReference<>(iv);
        pool.execute(new Runnable() { @Override public void run() {
            ImageView v = ref.get();
            if (v == null || !key.equals(v.getTag(R.id.tag_image_url))) return; // row was recycled
            Bitmap b = mem.get(key);
            if (b == null) {
                b = fetch(url, maxW, maxH, circle);
                if (b == null) { synchronized (failed) { failed.add(key); } return; }
                mem.put(key, b);
            }
            final Bitmap bm = b;
            main.post(new Runnable() { @Override public void run() {
                ImageView v2 = ref.get();
                if (v2 != null && key.equals(v2.getTag(R.id.tag_image_url))) v2.setImageBitmap(bm);
            }});
        }});
    }

    public interface Got { void got(Bitmap b); }

    /**
     * Round collage of up to 4 member avatars (group DMs without their own icon):
     * 2 = halves, 3 = half + two quarters, 4 = quarters.
     */
    public void loadCollage(final ImageView iv, final java.util.List<String> urls, final int size) {
        final java.util.List<String> use = urls.size() > 4 ? urls.subList(0, 4) : urls;
        if (use.size() <= 1) { load(iv, use.isEmpty() ? null : use.get(0), size, size, true); return; }
        final String key = "collage:" + android.text.TextUtils.join("|", use) + "#" + size;
        iv.setTag(R.id.tag_image_url, key);
        Bitmap cached = mem.get(key);
        if (cached != null) { iv.setImageBitmap(cached); return; }
        iv.setImageDrawable(null);
        final WeakReference<ImageView> ref = new WeakReference<>(iv);
        pool.execute(new Runnable() { @Override public void run() {
            ImageView v = ref.get();
            if (v == null || !key.equals(v.getTag(R.id.tag_image_url))) return;
            int n = use.size();
            Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            c.drawColor(Palette.get().accent);
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            int h = size / 2;
            android.graphics.Rect[] cells;
            if (n == 2) cells = new android.graphics.Rect[]{new android.graphics.Rect(0, 0, h, size), new android.graphics.Rect(h, 0, size, size)};
            else if (n == 3) cells = new android.graphics.Rect[]{new android.graphics.Rect(0, 0, h, size), new android.graphics.Rect(h, 0, size, h), new android.graphics.Rect(h, h, size, size)};
            else cells = new android.graphics.Rect[]{new android.graphics.Rect(0, 0, h, h), new android.graphics.Rect(h, 0, size, h), new android.graphics.Rect(0, h, h, size), new android.graphics.Rect(h, h, size, size)};
            for (int i = 0; i < n; i++) {
                Bitmap b = mem.get(use.get(i));
                if (b == null) {
                    b = fetch(use.get(i), size, size, false);
                    if (b != null) mem.put(use.get(i), b);
                }
                if (b == null) continue;
                android.graphics.Rect d = cells[i];
                // centre-crop each avatar into its cell
                float scale = Math.max(d.width() / (float) b.getWidth(), d.height() / (float) b.getHeight());
                int sw = (int) (d.width() / scale), sh = (int) (d.height() / scale);
                int sx = (b.getWidth() - sw) / 2, sy = (b.getHeight() - sh) / 2;
                c.drawBitmap(b, new android.graphics.Rect(sx, sy, sx + sw, sy + sh), d, p);
            }
            Paint line = new Paint();
            line.setColor(Palette.get().bgDark);
            line.setStrokeWidth(Math.max(1, size / 40f));
            c.drawLine(h, 0, h, size, line);
            if (n >= 3) c.drawLine(h, h, size, h, line);
            if (n >= 4) c.drawLine(0, h, h, h, line);
            final Bitmap bm = toCircle(out);
            mem.put(key, bm);
            main.post(new Runnable() { @Override public void run() {
                ImageView v2 = ref.get();
                if (v2 != null && key.equals(v2.getTag(R.id.tag_image_url))) v2.setImageBitmap(bm);
            }});
        }});
    }

    /**
     * A closed server folder: up to four small round server icons in a 2x2 grid on a transparent
     * background. Servers without a picture (null url) get their initials.
     */
    public void loadGrid(final ImageView iv, final java.util.List<String> urls, final java.util.List<String> labels, final int size) {
        final int n = Math.min(4, urls.size());
        final String key = "grid:" + android.text.TextUtils.join("|", urls.subList(0, n)) + "|" + android.text.TextUtils.join("|", labels.subList(0, n)) + "#" + size;
        iv.setTag(R.id.tag_image_url, key);
        Bitmap cached = mem.get(key);
        if (cached != null) { iv.setImageBitmap(cached); return; }
        iv.setImageDrawable(null);
        final WeakReference<ImageView> ref = new WeakReference<>(iv);
        final int bg = Palette.get().bgDarker, fg = Palette.get().textBright;
        pool.execute(new Runnable() { @Override public void run() {
            ImageView v = ref.get();
            if (v == null || !key.equals(v.getTag(R.id.tag_image_url))) return;
            Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            int gap = Math.max(2, size / 14), cell = (size - gap * 3) / 2;
            for (int i = 0; i < n; i++) {
                int x = gap + (i % 2) * (cell + gap), y = gap + (i / 2) * (cell + gap);
                android.graphics.Rect d = new android.graphics.Rect(x, y, x + cell, y + cell);
                String u = urls.get(i);
                Bitmap b = null;
                if (u != null) {
                    b = mem.get(u);
                    if (b == null) { b = fetch(u, cell * 2, cell * 2, true); if (b != null) mem.put(u, b); }
                }
                if (b != null) { c.drawBitmap(b, null, d, p); continue; }
                p.setColor(bg);
                c.drawCircle(d.exactCenterX(), d.exactCenterY(), cell / 2f, p);
                String l = labels.get(i);
                if (l != null && l.length() > 0) {
                    Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
                    t.setColor(fg);
                    t.setTextSize(cell * 0.42f);
                    t.setTextAlign(Paint.Align.CENTER);
                    String s1 = l.substring(0, Math.min(l.length(), l.offsetByCodePoints(0, Math.min(1, l.codePointCount(0, l.length())))));
                    c.drawText(s1, d.exactCenterX(), d.exactCenterY() - (t.ascent() + t.descent()) / 2, t);
                }
            }
            final Bitmap bm = out;
            mem.put(key, bm);
            main.post(new Runnable() { @Override public void run() {
                ImageView v2 = ref.get();
                if (v2 != null && key.equals(v2.getTag(R.id.tag_image_url))) v2.setImageBitmap(bm);
            }});
        }});
    }

    /** Cached bitmap with transparency (emoji, stickers), or null. */
    public Bitmap peek(String url) { return url == null ? null : mem.get(url + "#a"); }

    /** Load a transparent image (emoji/sticker) and hand it to cb on the main thread (not called on failure). */
    public void get(final String url, final int maxW, final int maxH, final Got cb) {
        if (url == null) return;
        final String key = url + "#a";
        Bitmap cached = mem.get(key);
        if (cached != null) { cb.got(cached); return; }
        synchronized (failed) { if (failed.contains(key)) return; }
        pool.execute(new Runnable() { @Override public void run() {
            Bitmap b = mem.get(key);
            if (b == null) {
                b = fetch(url, maxW, maxH, false, true);
                if (b == null) { synchronized (failed) { failed.add(key); } return; }
                mem.put(key, b);
            }
            final Bitmap bm = b;
            main.post(new Runnable() { @Override public void run() { cb.got(bm); } });
        }});
    }

    /** Like load(), but keeps transparency (stickers, emoji in grids). */
    public void loadAlpha(final ImageView iv, final String url, final int maxW, final int maxH) {
        final String key = url + "#a";
        iv.setTag(R.id.tag_image_url, key);
        Bitmap cached = url == null ? null : mem.get(key);
        if (cached != null) { iv.setImageBitmap(cached); return; }
        iv.setImageDrawable(null);
        if (url == null) return;
        get(url, maxW, maxH, new Got() { @Override public void got(Bitmap b) {
            if (key.equals(iv.getTag(R.id.tag_image_url))) iv.setImageBitmap(b);
        }});
    }

    private Bitmap fetch(String url, int maxW, int maxH, boolean circle) { return fetch(url, maxW, maxH, circle, false); }

    private Bitmap fetch(String url, int maxW, int maxH, boolean circle, boolean alpha) {
        byte[] data;
        try {
            Response r = Http.client(ctx).newCall(new Request.Builder().url(url).build()).execute();
            ResponseBody body = r.body();
            if (!r.isSuccessful() || body == null || body.contentLength() > MAX_DOWNLOAD) {
                r.close();
                return null;
            }
            data = body.bytes();
        } catch (Exception e) {
            Log.w(TAG, "download failed: " + e);
            return null;
        }
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (o.outWidth <= 0) return null;
            int sample = 1;
            while (o.outWidth / (sample * 2) >= maxW && o.outHeight / (sample * 2) >= maxH) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            o.inPreferredConfig = circle || alpha ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565;
            Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (b == null) return null;
            if (b.getWidth() > maxW * 3 / 2 || b.getHeight() > maxH * 3 / 2) {
                float s = Math.min(maxW / (float) b.getWidth(), maxH / (float) b.getHeight());
                Bitmap sc = Bitmap.createScaledBitmap(b, Math.max(1, (int) (b.getWidth() * s)), Math.max(1, (int) (b.getHeight() * s)), true);
                if (sc != b) b.recycle();
                b = sc;
            }
            return circle ? toCircle(b) : b;
        } catch (OutOfMemoryError oom) {
            mem.evictAll();
            return null;
        }
    }

    private static Bitmap toCircle(Bitmap src) {
        int size = Math.min(src.getWidth(), src.getHeight());
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        p.setShader(new BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        c.translate(-(src.getWidth() - size) / 2f, -(src.getHeight() - size) / 2f);
        c.drawCircle(src.getWidth() / 2f, src.getHeight() / 2f, size / 2f, p);
        src.recycle();
        return out;
    }
}
