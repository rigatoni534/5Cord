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

    private static final String EXTRA_URL = "url", EXTRA_PAGE = "page", EXTRA_GIF = "gif";
    private static final long MAX = 25L * 1024 * 1024;
    private FrameLayout root;
    private ProgressBar progress;
    private volatile boolean destroyed;
    private File file;

    public static void openVideo(Context ctx, String url, String page) {
        ctx.startActivity(new Intent(ctx, MediaActivity.class).putExtra(EXTRA_URL, url).putExtra(EXTRA_PAGE, page));
    }

    public static void openGif(Context ctx, String url, String page) {
        ctx.startActivity(new Intent(ctx, MediaActivity.class).putExtra(EXTRA_URL, url).putExtra(EXTRA_PAGE, page).putExtra(EXTRA_GIF, true));
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        progress = new ProgressBar(this);
        root.addView(progress, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        final String page = getIntent().getStringExtra(EXTRA_PAGE);
        if (page != null) {
            Button open = new Button(this);
            open.setText("Open link");
            open.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { LinkTouch.open(MediaActivity.this, page); } });
            root.addView(open, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.RIGHT));
        }
        setContentView(root);
        final String url = getIntent().getStringExtra(EXTRA_URL);
        final boolean gif = getIntent().getBooleanExtra(EXTRA_GIF, false);
        file = new File(getCacheDir(), gif ? "view.gif" : "view.mp4");
        new Thread(new Runnable() { @Override public void run() {
            String err = download(url, file);
            final String ferr = err;
            runOnUiThread(new Runnable() { @Override public void run() {
                if (destroyed) return;
                progress.setVisibility(View.GONE);
                if (ferr != null) { fail(ferr); return; }
                if (gif) showGif(); else showVideo();
            }});
        }}, "media-dl").start();
    }

    private String download(String url, File dst) {
        try {
            Response r = Http.client(this).newCall(new Request.Builder().url(url).build()).execute();
            try {
                if (!r.isSuccessful() || r.body() == null) return "Couldn't load (" + r.code() + ")";
                if (r.body().contentLength() > MAX) return "Too large to play here";
                InputStream in = r.body().byteStream();
                OutputStream out = new FileOutputStream(dst);
                byte[] buf = new byte[32 * 1024];
                long total = 0;
                int n;
                while ((n = in.read(buf)) > 0 && !destroyed) {
                    total += n;
                    if (total > MAX) { out.close(); return "Too large to play here"; }
                    out.write(buf, 0, n);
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

    private void showVideo() {
        VideoView v = new VideoView(this);
        root.addView(v, 0, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        v.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override public void onPrepared(MediaPlayer mp) { mp.setLooping(true); mp.setVolume(0, 0); }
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
