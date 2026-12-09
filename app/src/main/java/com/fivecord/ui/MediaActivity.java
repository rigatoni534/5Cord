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

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.codec.Codecs;
import com.fivecord.codec.NativePlayer;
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
 * Plays videos and GIFs: Tenor/Giphy embeds as looping MP4, real .gif files with the platform
 * GIF decoder, videos with Android's player or, for formats the phone can't decode, the
 * optional codec pack. The file is downloaded with 5Cord's own TLS stack first,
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
        /** Android's own media code would crash on this file: don't hand it over at all. */
        boolean unsafe;
        final java.util.List<String> audioMimes = new java.util.ArrayList<>();
        final java.util.List<Boolean> audioOk = new java.util.ArrayList<>();
    }

    static Probe probe(File f) {
        Probe p = new Probe();
        if (android.os.Build.VERSION.SDK_INT < 22 && riskyHevc(f)) {
            // Android 5.0's extractor aborts the whole app on these (a fixed 1 KB buffer for the
            // HEVC header); its media server would crash on them too, so leave them to the codec pack
            p.videoMime = "video/hevc";
            p.videoOk = false;
            p.unsafe = true;
            return p;
        }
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

    /**
     * HEVC whose decoder setup (hvcC) is over ~1 KB: x265 writes its settings there, so many
     * encodes have one. MP4/MOV: walk the top-level boxes to moov and look inside it; Matroska:
     * any HEVC track counts (its setup is the same structure).
     */
    static boolean riskyHevc(File f) {
        java.io.RandomAccessFile raf = null;
        try {
            raf = new java.io.RandomAccessFile(f, "r");
            long len = raf.length();
            byte[] head = new byte[12];
            if (len < 12) return false;
            raf.readFully(head);
            if ((head[0] & 0xFF) == 0x1A && (head[1] & 0xFF) == 0x45 && (head[2] & 0xFF) == 0xDF && (head[3] & 0xFF) == 0xA3) {
                byte[] b = new byte[(int) Math.min(len, 256 * 1024)];
                raf.seek(0);
                raf.readFully(b);
                return indexOf(b, b.length, "V_MPEGH/ISO/HEVC".getBytes("US-ASCII")) >= 0;
            }
            long pos = 0;
            for (int guard = 0; guard < 64 && pos + 8 <= len; guard++) {
                raf.seek(pos);
                long size = raf.readInt() & 0xFFFFFFFFL;
                int type = raf.readInt();
                long hdr = 8;
                if (size == 1) { size = raf.readLong(); hdr = 16; }
                else if (size == 0) size = len - pos;
                if (size < hdr) return false;
                if (type == 0x6D6F6F76) { // moov
                    long n = Math.min(size - hdr, 16L << 20);
                    byte[] b = new byte[(int) n];
                    raf.readFully(b);
                    byte[] tag = { 'h', 'v', 'c', 'C' };
                    for (int i = indexOf(b, b.length, tag); i >= 4; i = indexOf(b, b.length, tag, i + 4)) {
                        long box = ((b[i - 4] & 0xFFL) << 24) | ((b[i - 3] & 0xFF) << 16) | ((b[i - 2] & 0xFF) << 8) | (b[i - 1] & 0xFF);
                        if (box - 8 > 1000) return true;
                    }
                    return false;
                }
                pos += size;
            }
        } catch (Exception ignored) {
        } finally {
            if (raf != null) try { raf.close(); } catch (Exception ignored) {}
        }
        return false;
    }

    private static int indexOf(byte[] b, int n, byte[] what) { return indexOf(b, n, what, 0); }

    private static int indexOf(byte[] b, int n, byte[] what, int from) {
        outer:
        for (int i = from; i <= n - what.length; i++) {
            for (int j = 0; j < what.length; j++) if (b[i + j] != what[j]) continue outer;
            return i;
        }
        return -1;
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
     * example HEVC or a resolution it can't handle) the codec pack plays it, or is offered for
     * download; with several sound tracks (iPhone videos: spatial audio plus AAC) the first one
     * this phone can decode is chosen.
     */
    private void showVideo(final boolean withSound) {
        final Probe pr = probe(file);
        this.pr = pr;
        this.withSound = withSound;
        StringBuilder pb = new StringBuilder();
        pb.append("video=").append(pr.videoMime).append(pr.videoOk ? "" : "(no decoder)");
        for (int i = 0; i < pr.audioMimes.size(); i++) pb.append(" audio=").append(pr.audioMimes.get(i)).append(pr.audioOk.get(i) ? "" : "(no decoder)");
        if (pr.why != null) pb.append(" error=").append(pr.why);
        pb.append(" size=").append(file.length());
        probe = pb.toString();
        android.util.Log.i("5Cord/Video", probe);
        // a video whose picture Android doesn't even list (AV1 in MKV on Android 5) can't be shown either
        boolean phoneCant = phoneCant(pr) || (withSound && pr.videoMime == null);
        useNative = Codecs.supported() && Codecs.installed(this) && (phoneCant || App.get(this).prefs.codecAlways());
        addVideoView();
        if (!useNative && phoneCant) {
            String what = pr.videoMime != null && !pr.videoOk
                    ? "This video is " + codecName(pr.videoMime) + (pr.width > 0 ? " at " + pr.width + "×" + pr.height : "") + ", which this phone can't show by itself."
                    : pr.videoMime == null && pr.audioMimes.isEmpty() ? "Android 5 can't read this video's format."
                    : pr.videoMime == null ? "This phone can't find a picture it can show in this video."
                    : "This video's sound (" + codecName(pr.audioMimes.get(0)) + ") can't play on this phone by itself.";
            if (Codecs.supported()) offerPack(what);
            else note(what + (pr.unsafe ? " Use Open in browser to watch it elsewhere." : " The sound still plays; use Open in browser to watch it elsewhere."));
        }
        chrome.action(R.drawable.mi_info, "Video details", new View.OnClickListener() {
            @Override public void onClick(View v) {
                new android.app.AlertDialog.Builder(MediaActivity.this).setTitle("Video details").setMessage(details(pr))
                        .setPositiveButton(android.R.string.ok, null).show();
            }
        });
        if (!useNative && Codecs.supported() && Codecs.installed(this)) {
            chrome.action(R.drawable.mi_movie, "Play with codec pack", new View.OnClickListener() {
                @Override public void onClick(View v) { if (!useNative) switchToNative(); }
            });
        }
    }

    /** Whether Android alone can't play the picture or any of the sound. */
    static boolean phoneCant(Probe pr) {
        if (pr.videoMime == null && pr.audioMimes.isEmpty()) return true;
        if (pr.videoMime != null && !pr.videoOk) return true;
        return !pr.audioMimes.isEmpty() && !pr.audioOk.contains(Boolean.TRUE);
    }

    private Probe pr;
    private boolean withSound;
    /** Test hooks: playing through the codec pack, and its description of the file. */
    public volatile boolean useNative, nativeStarted;
    private volatile NativePlayer nplayer;
    /** Test hook. */
    public NativePlayer nativePlayer() { return nplayer; }
    private android.view.Surface surface;

    /** A fresh picture view; its surface starts whichever player is chosen. */
    private void addVideoView() {
        if (video != null) root.removeView(video);
        boolean hw = getWindow().getDecorView().isHardwareAccelerated();
        final View view;
        if (hw) {
            final android.view.TextureView tv = new android.view.TextureView(this);
            tv.setSurfaceTextureListener(new android.view.TextureView.SurfaceTextureListener() {
                @Override public void onSurfaceTextureAvailable(android.graphics.SurfaceTexture st, int w, int h) { begin(new android.view.Surface(st), w, h); }
                @Override public void onSurfaceTextureSizeChanged(android.graphics.SurfaceTexture st, int w, int h) {}
                @Override public boolean onSurfaceTextureDestroyed(android.graphics.SurfaceTexture st) { if (video == tv) release(); return true; }
                @Override public void onSurfaceTextureUpdated(android.graphics.SurfaceTexture st) {}
            });
            view = tv;
        } else {
            final android.view.SurfaceView sv = new android.view.SurfaceView(this);
            sv.getHolder().addCallback(new android.view.SurfaceHolder.Callback() {
                @Override public void surfaceCreated(android.view.SurfaceHolder h) { begin(h.getSurface(), root.getWidth(), root.getHeight()); }
                @Override public void surfaceChanged(android.view.SurfaceHolder h, int f, int w, int hh) {}
                @Override public void surfaceDestroyed(android.view.SurfaceHolder h) { if (video == sv) release(); }
            });
            view = sv;
        }
        // screenshots: the frame being shown (from the codec pack, or taken from the file)
        view.setTag(R.id.tag_frame, new Windows.FrameSource() {
            @Override public android.graphics.Bitmap frame() {
                NativePlayer np = nplayer;
                if (np != null) return np.grab();
                MediaPlayer mp = player;
                if (mp == null || pr.unsafe) return null;
                long us = mp.getCurrentPosition() * 1000L;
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
    }

    private void begin(android.view.Surface s, int w, int h) {
        if (destroyed) return;
        surface = s;
        if (useNative) startNative(s, w > 0 ? w : root.getWidth(), h > 0 ? h : root.getHeight());
        else if (!pr.unsafe) start(s, pr, withSound);
    }

    /** Drops Android's player and plays through the codec pack on a new picture view. */
    private void switchToNative() {
        release();
        useNative = true;
        removeTagged("video_note");
        removeTagged("codec_offer");
        removeTagged("video_fail");
        if (controller != null) { controller.hide(); controller = null; }
        addVideoView();
    }

    private void removeTagged(String tag) {
        View v;
        while ((v = root.findViewWithTag(tag)) != null) root.removeView(v);
    }

    /** Opens the file with the codec pack (off the main thread) and plays it into the surface. */
    private void startNative(final android.view.Surface s, final int w, final int h) {
        progress.setVisibility(View.VISIBLE);
        new Thread(new Runnable() { @Override public void run() {
            String err = null;
            NativePlayer np = null;
            if (!Codecs.load(MediaActivity.this)) err = "The codec pack couldn't start (" + Codecs.loadError() + ").";
            else try {
                np = NativePlayer.open(file.getPath());
            } catch (java.io.IOException e) {
                err = "Even the codec pack can't play this file (" + e.getMessage() + ").";
            }
            final NativePlayer fnp = np;
            final String ferr = err;
            runOnUiThread(new Runnable() { @Override public void run() {
                progress.setVisibility(View.GONE);
                if (destroyed || surface != s) { if (fnp != null) fnp.close(); return; }
                if (ferr != null) { fail(ferr); return; }
                nplayer = fnp;
                fnp.setSurface(s, w, h);
                probe += " native=" + fnp.info();
                android.util.Log.i("5Cord/Video", "codec pack: " + fnp.info());
                if (fnp.hasVideo()) fitVideo(fnp.width(), fnp.height());
                fnp.start(withSound);
                nativeStarted = true;
                prepared = true;
                if (withSound) controls(nativeControl(fnp));
                else loopNative(fnp);
            }});
        }}, "codec-open").start();
    }

    /** Silent looping (GIF-style videos) for the codec pack, which plays once by itself. */
    private void loopNative(final NativePlayer np) {
        root.postDelayed(new Runnable() { @Override public void run() {
            if (destroyed || nplayer != np) return;
            if (np.ended()) np.seekTo(0);
            root.postDelayed(this, 250);
        }}, 250);
    }

    private android.widget.MediaController.MediaPlayerControl nativeControl(final NativePlayer np) {
        return new android.widget.MediaController.MediaPlayerControl() {
            @Override public void start() { if (np.ended()) np.seekTo(0); np.resume(); }
            @Override public void pause() { np.pause(); }
            @Override public int getDuration() { return (int) np.duration(); }
            @Override public int getCurrentPosition() {
                long d = np.duration(), p = np.ended() && d > 0 ? d : np.position();
                return (int) (d > 0 ? Math.min(p, d) : p);
            }
            @Override public void seekTo(int pos) { np.seekTo(pos); }
            @Override public boolean isPlaying() { return np.isPlaying() && !np.ended(); }
            @Override public int getBufferPercentage() { return 100; }
            @Override public boolean canPause() { return true; }
            @Override public boolean canSeekBackward() { return true; }
            @Override public boolean canSeekForward() { return true; }
            @Override public int getAudioSessionId() { return 0; }
        };
    }

    /** Says why the video can't play here and offers the codec pack, with a download button. */
    private void offerPack(String why) {
        final android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setTag("codec_offer");
        int p = (int) (24 * getResources().getDisplayMetrics().density);
        box.setPadding(p, p, p, p);
        box.setBackgroundColor(0xB0000000);
        final TextView t = new TextView(this);
        t.setText(why + " The optional codec pack (" + MessageExtras.size(Codecs.PACK_SIZE) + ") can play it.");
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        final Button b = new Button(this);
        b.setText("Download codec pack");
        b.setTag("codec_download");
        android.widget.LinearLayout.LayoutParams blp = new android.widget.LinearLayout.LayoutParams(-2, -2);
        blp.topMargin = p / 2;
        box.addView(b, blp);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                b.setEnabled(false);
                b.setText("Downloading… 0%");
                new Thread(new Runnable() { @Override public void run() {
                    String err = null;
                    try {
                        Codecs.download(MediaActivity.this, new Codecs.Progress() {
                            int last = -1;
                            @Override public void onProgress(long done, long total) {
                                final int pc = (int) (done * 100 / Math.max(1, total));
                                if (pc == last) return;
                                last = pc;
                                runOnUiThread(new Runnable() { @Override public void run() { b.setText("Downloading… " + pc + "%"); } });
                            }
                        });
                    } catch (Exception e) {
                        err = e.getMessage();
                    }
                    final String fe = err;
                    runOnUiThread(new Runnable() { @Override public void run() {
                        if (destroyed) return;
                        if (fe != null) {
                            b.setEnabled(true);
                            b.setText("Try again");
                            t.setText("Couldn't download the codec pack: " + fe);
                            return;
                        }
                        switchToNative();
                    }});
                }}, "codec-dl").start();
            }
        });
        root.addView(box, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
    }

    /** What's inside the file, in words, for when something doesn't play. */
    private String details(Probe pr) {
        StringBuilder sb = new StringBuilder();
        sb.append("Picture: ").append(pr.videoMime == null ? "none found" : codecName(pr.videoMime)
                + (pr.width > 0 ? ", " + pr.width + "×" + pr.height : "") + (pr.videoOk ? "" : " (this phone has no decoder for it)"));
        if (pr.audioMimes.isEmpty() && !pr.unsafe) sb.append("\nSound: none found");
        for (int i = 0; i < pr.audioMimes.size(); i++) {
            sb.append("\nSound ").append(i + 1).append(": ").append(codecName(pr.audioMimes.get(i)))
                    .append(pr.audioOk.get(i) ? "" : " (this phone has no decoder for it)");
        }
        sb.append("\nSize: ").append(MessageExtras.size(file.length()));
        if (pr.unsafe) sb.append("\nAndroid 5.0 can't open this file safely (its HEVC setup is larger than Android expects), so only the codec pack plays it.");
        else if (pr.why != null) sb.append("\nAndroid couldn't read the file: ").append(pr.why);
        else if (pr.videoMime == null && pr.audioMimes.isEmpty()) sb.append("\nAndroid 5 couldn't read any tracks in this file.");
        NativePlayer np = nplayer;
        if (np != null) {
            sb.append("\n\nPlaying with the codec pack:\n").append(np.info().replace("; ", "\n"));
            if (np.hasVideo()) sb.append("\nFrames shown: ").append(np.shown()).append(", skipped to keep up: ").append(np.dropped());
        } else if (Codecs.supported() && !Codecs.installed(this)) {
            sb.append("\n\nThe optional codec pack (Settings → Data & Storage) plays HEVC, AV1, VP9, MKV and more.");
        }
        return sb.toString();
    }

    private void start(android.view.Surface surface, final Probe pr, final boolean withSound) {
        final MediaPlayer mp = new MediaPlayer();
        player = mp;
        try {
            mp.setDataSource(file.getPath());
            if (pr.videoOk || pr.videoMime == null) mp.setSurface(surface);
            else probe += " (picture off)";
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
                    if (destroyed || player != m) return true;
                    if (Codecs.supported() && Codecs.installed(MediaActivity.this)) { switchToNative(); return true; }
                    String msg = pr.videoOk ? "This phone can't play this video." : "This phone can't play this video (" + codecName(pr.videoMime) + ").";
                    release();
                    if (Codecs.supported()) { removeTagged("codec_offer"); offerPack(msg); }
                    else fail(msg);
                    return true;
                }
            });
            mp.prepareAsync();
        } catch (Exception e) {
            if (Codecs.supported() && Codecs.installed(this)) { switchToNative(); return; }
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
        controls(new android.widget.MediaController.MediaPlayerControl() {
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
    }

    private void controls(android.widget.MediaController.MediaPlayerControl c) {
        controller = new android.widget.MediaController(this);
        controller.setMediaPlayer(c);
        controller.setAnchorView(root);
        controller.setEnabled(true);
        root.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                chrome.toggleBar();
                android.widget.MediaController mc = controller;
                if (mc == null) return;
                if (mc.isShowing()) mc.hide(); else mc.show();
            }
        });
        final android.widget.MediaController mc = controller;
        root.post(new Runnable() { @Override public void run() { if (!destroyed && mc == controller) mc.show(); } });
    }

    private void release() {
        MediaPlayer mp = player;
        player = null;
        if (mp != null) { try { mp.release(); } catch (Exception ignored) {} }
        NativePlayer np = nplayer;
        nplayer = null;
        if (np != null) np.close();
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
        t.setTag("video_fail");
        t.setText(msg);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        root.addView(t, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    @Override protected void onPause() {
        super.onPause();
        if (controller != null) controller.hide();
        MediaPlayer mp = player;
        if ((mp != null || nplayer != null) && isFinishing()) release();
        else if (nplayer != null && withSound) nplayer.pause();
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
