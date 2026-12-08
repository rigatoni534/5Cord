package com.fivecord.util.anim;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.fivecord.net.Http;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.Request;
import okhttp3.Response;

/**
 * An inline, muted, looping MP4 (Tenor / GIPHY "GIFs" are really videos). The still preview
 * shows until the first video frame is ready. The file is fetched with 5Cord's own TLS stack
 * into a small cache (Android 5's media player can't verify Discord's certificates), and the
 * player only exists while the view is on screen. At most MAX_PLAYERS play at once.
 */
public final class VideoLoop extends FrameLayout implements TextureView.SurfaceTextureListener {
    private static final int MAX_PLAYERS = 3;
    private static final long MAX_FILE = 6L * 1024 * 1024;
    private static int playing;
    private static final ExecutorService dl = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());

    public final ImageView still;
    private final TextureView tex;
    private String url;
    private File file;
    private MediaPlayer mp;
    private Surface surface;
    private boolean counted;

    public VideoLoop(Context c) {
        super(c);
        tex = new TextureView(c);
        tex.setSurfaceTextureListener(this);
        tex.setAlpha(0f);
        addView(tex, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        still = new ImageView(c);
        still.setScaleType(ImageView.ScaleType.FIT_CENTER);
        addView(still, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    public void setVideo(String videoUrl) {
        if (videoUrl != null && videoUrl.equals(url)) return;
        stop();
        url = videoUrl;
        file = null;
        if (url == null) return;
        final String want = url;
        final File dst = cacheFile(getContext(), url);
        if (dst.exists() && dst.length() > 0) { file = dst; maybeStart(); return; }
        dl.execute(new Runnable() { @Override public void run() {
            final boolean ok = download(getContext(), want, dst);
            main.post(new Runnable() { @Override public void run() {
                if (!ok || !want.equals(url)) return;
                file = dst;
                maybeStart();
            }});
        }});
    }

    static File cacheFile(Context c, String url) {
        File dir = new File(c.getCacheDir(), "gifv");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        String name;
        try {
            byte[] h = MessageDigest.getInstance("SHA-1").digest(url.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 10; i++) sb.append(String.format("%02x", h[i]));
            name = sb.toString();
        } catch (Exception e) { name = Integer.toHexString(url.hashCode()); }
        return new File(dir, name + ".mp4");
    }

    private static boolean download(Context c, String url, File dst) {
        File tmp = new File(dst.getPath() + ".part");
        try {
            trimCache(dst.getParentFile());
            Response r = Http.client(c).newCall(new Request.Builder().url(url).build()).execute();
            try {
                if (!r.isSuccessful() || r.body() == null || r.body().contentLength() > MAX_FILE) return false;
                InputStream in = r.body().byteStream();
                FileOutputStream out = new FileOutputStream(tmp);
                byte[] buf = new byte[16 * 1024];
                long total = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_FILE) { out.close(); return false; }
                    out.write(buf, 0, n);
                }
                out.close();
            } finally { r.close(); }
            return tmp.renameTo(dst);
        } catch (Exception e) {
            return false;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    /** Keep the newest ~30 MB of looping videos. */
    private static void trimCache(File dir) {
        File[] fs = dir != null ? dir.listFiles() : null;
        if (fs == null) return;
        java.util.Arrays.sort(fs, new java.util.Comparator<File>() {
            @Override public int compare(File a, File b) { return Long.compare(b.lastModified(), a.lastModified()); }
        });
        long total = 0;
        for (File f : fs) {
            total += f.length();
            //noinspection ResultOfMethodCallIgnored
            if (total > 30L * 1024 * 1024) f.delete();
        }
    }

    private void maybeStart() {
        if (mp != null || file == null || surface == null || !isShown()) return;
        if (playing >= MAX_PLAYERS) return;
        try {
            mp = new MediaPlayer();
            playing++;
            counted = true;
            mp.setSurface(surface);
            mp.setDataSource(file.getPath());
            mp.setLooping(true);
            mp.setVolume(0, 0);
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override public void onPrepared(MediaPlayer p) { if (p == mp) p.start(); }
            });
            mp.setOnInfoListener(new MediaPlayer.OnInfoListener() {
                @Override public boolean onInfo(MediaPlayer p, int what, int extra) {
                    if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) { tex.setAlpha(1f); still.setVisibility(View.INVISIBLE); }
                    return false;
                }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override public boolean onError(MediaPlayer p, int what, int extra) { stop(); return true; }
            });
            mp.prepareAsync();
        } catch (Exception e) {
            stop();
        }
    }

    private void stop() {
        if (mp != null) {
            try { mp.release(); } catch (Exception ignored) {}
            mp = null;
        }
        if (counted) { playing--; counted = false; }
        tex.setAlpha(0f);
        still.setVisibility(View.VISIBLE);
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
        surface = new Surface(st);
        maybeStart();
    }

    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
        stop();
        if (surface != null) { surface.release(); surface = null; }
        return true;
    }

    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {}
    @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {}

    @Override protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    @Override protected void onVisibilityChanged(View v, int vis) {
        super.onVisibilityChanged(v, vis);
        if (tex == null) return; // called while constructing
        if (vis != VISIBLE) stop(); else maybeStart();
    }
}
