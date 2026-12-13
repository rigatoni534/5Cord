package com.fivecord.util.anim;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;
import android.widget.ImageView;

import com.fivecord.R;
import com.fivecord.net.Http;

import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Loads animated images (GIF, APNG, Lottie JSON) into ImageViews as looping AnimDrawables.
 * Decoded sources are cached by URL (a few MB at most); files go through OkHttp's disk
 * cache like every other image. If the file turns out not to be animated, or can't be
 * decoded, the caller's fallback runs (normally the static image loader).
 */
public final class AnimLoader {
    private static final String TAG = "12Cord/Anim";
    private static final long MAX_DOWNLOAD = 8L * 1024 * 1024;

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final Set<String> failed = new HashSet<>();
    /** url -> {GifFrames | ApngFrames.Data | Lottie, approximate size}. */
    private final LruCache<String, Object[]> sources = new LruCache<String, Object[]>(12 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Object[] v) { return (Integer) v[1]; }
    };

    public interface Fallback { void run(); }

    public AnimLoader(Context c) { ctx = c.getApplicationContext(); }

    /** Animate url in iv; calls fallback (main thread) if it can't. */
    public void load(final ImageView iv, final String url, final Fallback fallback) {
        iv.setTag(R.id.tag_image_url, "anim:" + url);
        Object[] cached = url == null ? null : sources.get(url);
        if (cached != null) { show(iv, cached[0]); return; }
        iv.setImageDrawable(null);
        boolean bad;
        synchronized (failed) { bad = url == null || failed.contains(url); }
        if (bad) { if (fallback != null) fallback.run(); return; }
        final WeakReference<ImageView> ref = new WeakReference<>(iv);
        pool.execute(new Runnable() { @Override public void run() {
            ImageView v = ref.get();
            if (v == null || !("anim:" + url).equals(v.getTag(R.id.tag_image_url))) return;
            Object[] src = sources.get(url);
            if (src == null) {
                src = fetch(url);
                if (src == null) synchronized (failed) { failed.add(url); }
                else sources.put(url, src);
            }
            final Object[] s = src;
            main.post(new Runnable() { @Override public void run() {
                ImageView v2 = ref.get();
                if (v2 == null || !("anim:" + url).equals(v2.getTag(R.id.tag_image_url))) return;
                if (s == null) { if (fallback != null) fallback.run(); }
                else show(v2, s[0]);
            }});
        }});
    }

    private static void show(ImageView iv, Object src) {
        AnimDrawable.Frames f;
        if (src instanceof ApngFrames.Data) f = new ApngFrames((ApngFrames.Data) src);
        else f = (AnimDrawable.Frames) src; // GIF (Movie) and Lottie are shared
        iv.setImageDrawable(new AnimDrawable(f));
    }

    private Object[] fetch(String url) {
        byte[] data;
        try {
            Response r = Http.client(ctx).newCall(new Request.Builder().url(url).build()).execute();
            ResponseBody body = r.body();
            if (!r.isSuccessful() || body == null || body.contentLength() > MAX_DOWNLOAD) { r.close(); return null; }
            data = body.bytes();
        } catch (Exception e) {
            Log.w(TAG, "download failed: " + e);
            return null;
        }
        try {
            return decode(data);
        } catch (OutOfMemoryError oom) {
            sources.evictAll();
            return null;
        }
    }

    /** {source, size} or null when the data isn't an animation we can play. */
    public static Object[] decode(byte[] data) {
        if (data.length > 6 && data[0] == 'G' && data[1] == 'I' && data[2] == 'F') {
            GifFrames g = GifFrames.decode(data);
            if (g == null || g.duration() <= 0) return null;
            // One Movie can be shared: every frame is rendered on the same thread (setTime + draw).
            return new Object[]{g, data.length * 4};
        }
        if (ApngFrames.isApng(data)) {
            ApngFrames.Data d = ApngFrames.parse(data);
            return d == null ? null : new Object[]{d, data.length};
        }
        int i = 0;
        while (i < data.length && i < 16 && Character.isWhitespace(data[i])) i++;
        if (i < data.length && data[i] == '{') {
            Lottie l = Lottie.parse(new String(data, java.nio.charset.Charset.forName("UTF-8")));
            return l == null ? null : new Object[]{l, data.length * 4};
        }
        return null;
    }

    public void clear() { sources.evictAll(); synchronized (failed) { failed.clear(); } }
}
