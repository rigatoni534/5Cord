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
    public volatile View video;
    private MediaPlayer player;
    /** Test hook: what the player found out about the file (codecs, chosen audio track). */
    public volatile String probe;
    public volatile boolean prepared;
    private ProgressBar progress;
    private volatile boolean destroyed;
    private File file;

    public static void openVideo(Context ctx, String url, String page) {
        ctx.startActivity(new Intent(ctx, MediaActivity.class).putExtra(EXTRA_URL, url).putExtra(EXTRA_PAGE, page));
    }

    /** A real video (attachment or link): with sound and play/pause/seek controls. */
    public static void playVideo(Context ctx, String url, String name) {
        Intent i = new Intent(ctx, MediaActivity.class).putExtra(EXTRA_URL, url).putExtra(EXTRA_PAGE, url)
                .putExtra(EXTRA_PLAY, true).putExtra(EXTRA_NAME, name);
        if (!(ctx instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(i);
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

    /** What's in the file and whether this phone can decode it. */
    static final class Probe {
        String videoMime, why;
        int width, height;
        boolean videoOk = true;
        final java.util.List<String> audioMimes = new java.util.ArrayList<>();
        final java.util.List<Boolean> audioOk = new java.util.ArrayList<>();
    }

    static Probe probe(File f) {
        Probe p = new Probe();
        android.media.MediaExtractor ex = new android.media.MediaExtractor();
        try {
            ex.setDataSource(f.getPath());
            android.media.MediaCodecList list = new android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS);
            for (int i = 0; i < ex.getTrackCount(); i++) {
                android.media.MediaFormat fmt = ex.getTrackFormat(i);
                String mime = fmt.getString(android.media.MediaFormat.KEY_MIME);
                if (mime == null) continue;
                // Android 5 can't match a format that names a frame rate: leave it out of the question
                android.media.MediaFormat q = mime.startsWith("video/")
                        ? android.media.MediaFormat.createVideoFormat(mime, fmt.getInteger(android.media.MediaFormat.KEY_WIDTH), fmt.getInteger(android.media.MediaFormat.KEY_HEIGHT))
                        : mime.startsWith("audio/") && fmt.containsKey(android.media.MediaFormat.KEY_SAMPLE_RATE) && fmt.containsKey(android.media.MediaFormat.KEY_CHANNEL_COUNT)
                        ? android.media.MediaFormat.createAudioFormat(mime, fmt.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE), fmt.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT))
                        : null;
                boolean ok;
                try { ok = q != null && list.findDecoderForFormat(q) != null; } catch (Exception e) { ok = false; }
                if (mime.startsWith("video/") && p.videoMime == null) {
                    p.videoMime = mime;
                    p.width = fmt.getInteger(android.media.MediaFormat.KEY_WIDTH);
                    p.height = fmt.getInteger(android.media.MediaFormat.KEY_HEIGHT);
                    p.videoOk = ok;
                } else if (mime.startsWith("audio/")) {
                    p.audioMimes.add(mime);
                    p.audioOk.add(ok);
                }
            }
        } catch (Exception e) {
            p.why = e.getMessage();
        } finally {
            ex.release();
        }
        return p;
    }

    /** "HEVC (H.265)" for "video/hevc". */
    static String codecName(String mime) {
        if (mime == null) return "an unknown format";
        switch (mime) {
            case "video/hevc": return "HEVC (H.265)";
            case "video/av01": return "AV1";
            case "video/x-vnd.on2.vp9": return "VP9";
            case "video/avc": return "H.264";
            case "audio/apac": return "Apple spatial audio";
            case "audio/raw": return "uncompressed PCM";
            case "audio/alac": return "Apple Lossless";
            case "audio/ac3": case "audio/eac3": return "Dolby Digital";
            case "audio/opus": return "Opus";
            default: return mime.substring(mime.indexOf('/') + 1).toUpperCase(java.util.Locale.ROOT);
        }
    }

    /**
     * Plays on a TextureView (so screenshots can include the picture) with the system controls.
     * Before playing, the file is checked: if the phone has no decoder for the picture (for
     * example HEVC or a resolution it can't handle) that's said plainly instead of a black
     * screen; with several sound tracks (iPhone videos: spatial audio plus AAC) the first one
     * this phone can decode is chosen.
     */
    private void showVideo(final boolean withSound) {
        final Probe pr = probe(file);
        StringBuilder pb = new StringBuilder();
        pb.append("video=").append(pr.videoMime).append(pr.videoOk ? "" : "(no decoder)");
        for (int i = 0; i < pr.audioMimes.size(); i++) pb.append(" audio=").append(pr.audioMimes.get(i)).append(pr.audioOk.get(i) ? "" : "(no decoder)");
        if (pr.why != null) pb.append(" error=").append(pr.why);
        pb.append(" size=").append(file.length());
        probe = pb.toString();
        android.util.Log.i("5Cord/Video", probe);
        // a TextureView (screenshots can copy its picture) when the window draws with the GPU;
        // otherwise the classic SurfaceView
        boolean hw = getWindow().getDecorView().isHardwareAccelerated();
        final View view;
        if (hw) {
            final android.view.TextureView tv = new android.view.TextureView(this);
            tv.setSurfaceTextureListener(new android.view.TextureView.SurfaceTextureListener() {
                @Override public void onSurfaceTextureAvailable(android.graphics.SurfaceTexture st, int w, int h) { start(new android.view.Surface(st), pr, withSound); }
                @Override public void onSurfaceTextureSizeChanged(android.graphics.SurfaceTexture st, int w, int h) {}
                @Override public boolean onSurfaceTextureDestroyed(android.graphics.SurfaceTexture st) { release(); return true; }
                @Override public void onSurfaceTextureUpdated(android.graphics.SurfaceTexture st) {}
            });
            view = tv;
        } else {
            android.view.SurfaceView sv = new android.view.SurfaceView(this);
            sv.getHolder().addCallback(new android.view.SurfaceHolder.Callback() {
                @Override public void surfaceCreated(android.view.SurfaceHolder h) { start(h.getSurface(), pr, withSound); }
                @Override public void surfaceChanged(android.view.SurfaceHolder h, int f, int w, int hh) {}
                @Override public void surfaceDestroyed(android.view.SurfaceHolder h) { release(); }
            });
            view = sv;
        }
        // screenshots: the frame being shown, taken from the file (works for both kinds of view)
        view.setTag(R.id.tag_frame, new Windows.FrameSource() {
            @Override public android.graphics.Bitmap frame() {
                MediaPlayer mp = player;
                long us = mp != null ? mp.getCurrentPosition() * 1000L : 0;
                android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
                try {
                    r.setDataSource(file.getPath());
                    return r.getFrameAtTime(us, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                } catch (Exception e) {
                    return null;
                } finally {
                    try { r.release(); } catch (Exception ignored) {}
                }
            }
        });
        video = view;
        view.setTag("viewer_video");
        root.addView(view, 0, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        if (pr.videoMime != null && !pr.videoOk) {
            note("This video is " + codecName(pr.videoMime) + (pr.width > 0 ? " at " + pr.width + "×" + pr.height : "")
                    + ", which this phone can't show. The sound still plays; use Open in browser to watch it elsewhere.");
        }
        final String details = details(pr);
        chrome.action(R.drawable.mi_info, "Video details", new View.OnClickListener() {
            @Override public void onClick(View v) {
                new android.app.AlertDialog.Builder(MediaActivity.this).setTitle("Video details").setMessage(details)
                        .setPositiveButton(android.R.string.ok, null).show();
            }
        });
    }

    /** What's inside the file, in words, for when something doesn't play. */
    private String details(Probe pr) {
        StringBuilder sb = new StringBuilder();
        sb.append("Picture: ").append(pr.videoMime == null ? "none found" : codecName(pr.videoMime)
                + (pr.width > 0 ? ", " + pr.width + "×" + pr.height : "") + (pr.videoOk ? "" : " (this phone has no decoder for it)"));
        if (pr.audioMimes.isEmpty()) sb.append("\nSound: none found");
        for (int i = 0; i < pr.audioMimes.size(); i++) {
            sb.append("\nSound ").append(i + 1).append(": ").append(codecName(pr.audioMimes.get(i)))
                    .append(pr.audioOk.get(i) ? "" : " (this phone has no decoder for it)");
        }
        sb.append("\nSize: ").append(MessageExtras.size(file.length()));
        if (pr.why != null) sb.append("\nAndroid couldn't read the file: ").append(pr.why);
        else if (pr.videoMime == null && pr.audioMimes.isEmpty()) sb.append("\nAndroid 5 couldn't read any tracks in this file.");
        return sb.toString();
    }

    private void start(android.view.Surface surface, final Probe pr, final boolean withSound) {
        final MediaPlayer mp = new MediaPlayer();
        player = mp;
        try {
            mp.setDataSource(file.getPath());
            if (pr.videoOk || pr.videoMime == null) mp.setSurface(surface);
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override public void onPrepared(MediaPlayer m) {
                    if (destroyed) return;
                    prepared = true;
                    chooseAudio(m, pr);
                    fitVideo(m.getVideoWidth(), m.getVideoHeight());
                    if (!withSound) { m.setLooping(true); m.setVolume(0, 0); }
                    else controls(m);
                    m.start();
                }
            });
            mp.setOnVideoSizeChangedListener(new MediaPlayer.OnVideoSizeChangedListener() {
                @Override public void onVideoSizeChanged(MediaPlayer m, int w, int h) { fitVideo(w, h); }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override public boolean onError(MediaPlayer m, int what, int extra) {
                    fail(pr.videoOk ? "This phone can't play this video." : "This phone can't play this video (" + codecName(pr.videoMime) + ").");
                    return true;
                }
            });
            mp.prepareAsync();
        } catch (Exception e) {
            fail("This phone can't play this video.");
        }
    }

    /** With several sound tracks, play the first this phone can decode; say so if none can. */
    private void chooseAudio(MediaPlayer mp, Probe pr) {
        try {
            MediaPlayer.TrackInfo[] ti = mp.getTrackInfo();
            int audioIdx = -1, firstAudio = -1;
            int k = 0;
            for (int i = 0; i < ti.length; i++) {
                if (ti[i].getTrackType() != MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO) continue;
                if (firstAudio < 0) firstAudio = i;
                boolean ok = k < pr.audioOk.size() && pr.audioOk.get(k);
                k++;
                if (ok && audioIdx < 0) audioIdx = i;
            }
            if (audioIdx >= 0 && audioIdx != firstAudio) {
                mp.selectTrack(audioIdx);
                probe += " chose=" + audioIdx;
            }
            if (firstAudio >= 0 && audioIdx < 0 && !pr.audioMimes.isEmpty()) {
                android.widget.Toast.makeText(this, "No sound: this video's audio (" + codecName(pr.audioMimes.get(0))
                        + ") can't play on this phone", android.widget.Toast.LENGTH_LONG).show();
            }
        } catch (Exception e) {
            android.util.Log.w("5Cord/Video", "tracks", e);
        }
    }

    /** Keep the picture's shape: letterbox it inside the screen. */
    private void fitVideo(int vw, int vh) {
        View tv = video;
        if (tv == null || vw <= 0 || vh <= 0 || root.getWidth() == 0) return;
        float s = Math.min(root.getWidth() / (float) vw, root.getHeight() / (float) vh);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams((int) (vw * s), (int) (vh * s), Gravity.CENTER);
        tv.setLayoutParams(lp);
    }

    private android.widget.MediaController controller;

    private void controls(final MediaPlayer mp) {
        controller = new android.widget.MediaController(this);
        controller.setMediaPlayer(new android.widget.MediaController.MediaPlayerControl() {
            @Override public void start() { mp.start(); }
            @Override public void pause() { mp.pause(); }
            @Override public int getDuration() { return mp.getDuration(); }
            @Override public int getCurrentPosition() { return mp.getCurrentPosition(); }
            @Override public void seekTo(int pos) { mp.seekTo(pos); }
            @Override public boolean isPlaying() { return mp.isPlaying(); }
            @Override public int getBufferPercentage() { return 100; }
            @Override public boolean canPause() { return true; }
            @Override public boolean canSeekBackward() { return true; }
            @Override public boolean canSeekForward() { return true; }
            @Override public int getAudioSessionId() { return mp.getAudioSessionId(); }
        });
        controller.setAnchorView(root);
        controller.setEnabled(true);
        root.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                chrome.toggleBar();
                if (controller.isShowing()) controller.hide(); else controller.show();
            }
        });
        root.post(new Runnable() { @Override public void run() { if (!destroyed) controller.show(); } });
    }

    private void release() {
        MediaPlayer mp = player;
        player = null;
        if (mp != null) { try { mp.release(); } catch (Exception ignored) {} }
    }

    /** A note over the video (e.g. the picture can't be shown), keeping the controls usable. */
    private void note(String msg) {
        TextView t = new TextView(this);
        t.setText(msg);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        int p = (int) (24 * getResources().getDisplayMetrics().density);
        t.setPadding(p, p, p, p);
        t.setTag("video_note");
        root.addView(t, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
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

    @Override protected void onPause() {
        super.onPause();
        if (controller != null) controller.hide();
        MediaPlayer mp = player;
        if (mp != null && isFinishing()) release();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        release();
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
