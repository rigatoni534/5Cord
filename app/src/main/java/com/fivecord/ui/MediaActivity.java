package com.fivecord.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Movie;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.VideoView;

import com.fivecord.R;
import com.fivecord.net.Http;
import com.fivecord.util.LinkTouch;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

import okhttp3.Request;
import okhttp3.Response;

/**
 * Plays GIFs: Tenor/Giphy embeds as looping MP4 (VideoView), real .gif files with
 * the platform GIF decoder. The file is downloaded with 5Cord's own TLS stack first,
 * because Android 5's media player can't verify Discord's current certificates.
 */
public final class MediaActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(com.fivecord.util.Look.wrap(base));
    }

    private static final String EXTRA_URL = "url", EXTRA_PAGE = "page", EXTRA_GIF = "gif", EXTRA_PLAY = "play", EXTRA_NAME = "name";
    private static final long MAX = 25L * 1024 * 1024, MAX_VIDEO = 100L * 1024 * 1024;
    private FrameLayout root;
    private ViewerChrome chrome;
    private TextView percent;
    /** Test hooks. */
    public static volatile MediaActivity lastShown;
    public volatile VideoView video;
    public volatile boolean prepared;
    private ProgressBar progress;
    private volatile boolean destroyed;
    private File file;

    public static void openVideo(Context ctx, String url, String page) {
        ctx.startActivity(new Intent(ctx, MediaActivity.class).putExtra(EXTRA_URL, url).putExtra(EXTRA_PAGE, page));
    }

    /** A real video (attachment or link): with sound and play/pause/seek controls. */
    public static void playVideo(Context ctx, String url, String name) {
        ctx.startActivity(new Intent(ctx, MediaActivity.class).putExtra(EXTRA_URL, url).putExtra(EXTRA_PAGE, url)
                .putExtra(EXTRA_PLAY, true).putExtra(EXTRA_NAME, name));
    }

    public static void openGif(Context ctx, String url, String page) {
        ctx.startActivity(new Intent(ctx, MediaActivity.class).putExtra(EXTRA_URL, url).putExtra(EXTRA_PAGE, page).putExtra(EXTRA_GIF, true));
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        lastShown = this;
        final boolean play = getIntent().getBooleanExtra(EXTRA_PLAY, false);
        final boolean gif = getIntent().getBooleanExtra(EXTRA_GIF, false);
        String name = getIntent().getStringExtra(EXTRA_NAME);
        chrome = new ViewerChrome(this, name != null ? name : gif ? "GIF" : play ? "Video" : "GIF");
        root = chrome.content;
        progress = new ProgressBar(this);
        root.addView(progress, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        percent = new TextView(this);
        percent.setTextColor(Color.WHITE);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        plp.topMargin = (int) (56 * getResources().getDisplayMetrics().density);
        root.addView(percent, plp);
        final String page = getIntent().getStringExtra(EXTRA_PAGE);
        if (page != null) chrome.action(R.drawable.mi_open_in_new, play ? "Open in browser" : "Open link", new View.OnClickListener() {
            @Override public void onClick(View v) { LinkTouch.open(MediaActivity.this, page); }
        });
        root.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { chrome.toggleBar(); } });
        setContentView(chrome.root);
        final String url = getIntent().getStringExtra(EXTRA_URL);
        file = new File(getCacheDir(), gif ? "view.gif" : "view.mp4");
        new Thread(new Runnable() { @Override public void run() {
            String err = download(url, file, play ? MAX_VIDEO : MAX);
            final String ferr = err;
            runOnUiThread(new Runnable() { @Override public void run() {
                if (destroyed) return;
                progress.setVisibility(View.GONE);
                percent.setVisibility(View.GONE);
                if (ferr != null) { fail(ferr); return; }
                if (gif) showGif(); else showVideo(play);
            }});
        }}, "media-dl").start();
    }

    private String download(String url, File dst, long max) {
        try {
            Response r = Http.client(this).newCall(new Request.Builder().url(url).build()).execute();
            try {
                if (!r.isSuccessful() || r.body() == null) return "Couldn't load (" + r.code() + ")";
                final long len = r.body().contentLength();
                if (len > max) return "Too large to play here";
                InputStream in = r.body().byteStream();
                OutputStream out = new FileOutputStream(dst);
                byte[] buf = new byte[32 * 1024];
                long total = 0;
                int n;
                while ((n = in.read(buf)) > 0 && !destroyed) {
                    total += n;
                    if (total > max) { out.close(); return "Too large to play here"; }
                    out.write(buf, 0, n);
                    if (len > 0) {
                        final int pc = (int) (total * 100 / len);
                        runOnUiThread(new Runnable() { @Override public void run() { percent.setText(pc + "%"); } });
                    }
                }
                out.close();
            } finally {
                r.close();
            }
            return null;
        } catch (Exception e) {
            return "Couldn't load: " + e.getMessage();
        }
    }

    private void showVideo(final boolean withSound) {
        final VideoView v = new VideoView(this);
        video = v;
        v.setTag("viewer_video");
        root.addView(v, 0, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        if (withSound) {
            // play / pause / seek bar, shown on tap like the system player
            final android.widget.MediaController mc = new android.widget.MediaController(this);
            mc.setAnchorView(v);
            v.setMediaController(mc);
        }
        v.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override public void onPrepared(MediaPlayer mp) {
                prepared = true;
                if (!withSound) { mp.setLooping(true); mp.setVolume(0, 0); }
            }
        });
        v.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override public boolean onError(MediaPlayer mp, int what, int extra) { fail("This phone can't play this video."); return true; }
        });
        v.setVideoPath(file.getPath());
        v.start();
    }

    private void showGif() {
        Movie movie = null;
        try {
            InputStream in = new FileInputStream(file);
            byte[] all = new byte[(int) file.length()];
            int off = 0, n;
            while (off < all.length && (n = in.read(all, off, all.length - off)) > 0) off += n;
            in.close();
            movie = Movie.decodeByteArray(all, 0, all.length);
        } catch (Exception | OutOfMemoryError ignored) {}
        if (movie == null || movie.width() <= 0) { fail("Couldn't decode this GIF."); return; }
        root.addView(new GifView(this, movie), 0, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    private void fail(String msg) {
        TextView t = new TextView(this);
        t.setText(msg);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        root.addView(t, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    @Override protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
        if (file != null) //noinspection ResultOfMethodCallIgnored
            file.delete();
    }

    /** Draws an android.graphics.Movie scaled to fit, frame by frame. */
    private static final class GifView extends View {
        private final Movie movie;
        private long start;

        GifView(Context c, Movie m) {
            super(c);
            movie = m;
            setLayerType(LAYER_TYPE_SOFTWARE, null); // Movie can't draw on a hardware canvas
        }

        @Override protected void onDraw(Canvas c) {
            long now = SystemClock.uptimeMillis();
            if (start == 0) start = now;
            int dur = movie.duration() > 0 ? movie.duration() : 1000;
            movie.setTime((int) ((now - start) % dur));
            float s = Math.min(getWidth() / (float) movie.width(), getHeight() / (float) movie.height());
            c.save();
            c.translate((getWidth() - movie.width() * s) / 2f, (getHeight() - movie.height() * s) / 2f);
            c.scale(s, s);
            movie.draw(c, 0, 0);
            c.restore();
            postInvalidateDelayed(40);
        }
    }
}
