package com.fivecord.ui;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.fivecord.R;
import com.fivecord.model.Attachment;
import com.fivecord.net.Http;
import com.fivecord.util.Icons;
import com.fivecord.util.LinkTouch;
import com.fivecord.util.Palette;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

import okhttp3.Request;
import okhttp3.Response;

/**
 * Voice messages and audio files, played in the chat: a play button, the waveform (or a bar)
 * and the time. Files are downloaded through 5Cord's own TLS stack first. Discord's voice
 * messages are Ogg Opus, which Android 5's MediaPlayer can't open, so those are demuxed here
 * and fed to the platform Opus decoder (MediaCodec, Android 5+) and an AudioTrack.
 */
public final class AudioPlayer {
    private static final String TAG = "12Cord/Audio";
    private static final Handler main = new Handler(Looper.getMainLooper());
    /** Test hooks: the newest playback position and any failure. */
    public static volatile long testPosMs;
    public static volatile String testFail;
    /** Only one thing plays at a time. */
    private static Player current;

    static final String NO_SOUND = "no sound output";
    /** The phone's audio output couldn't be opened (busy, or broken): not the file's fault. */
    static final class NoSound extends java.io.IOException {}

    static boolean isAudio(Attachment a) {
        if (a.contentType != null && a.contentType.startsWith("audio/")) return true;
        String f = a.filename == null ? "" : a.filename.toLowerCase(java.util.Locale.ROOT);
        return f.endsWith(".mp3") || f.endsWith(".ogg") || f.endsWith(".opus") || f.endsWith(".m4a")
                || f.endsWith(".wav") || f.endsWith(".aac") || f.endsWith(".flac");
    }

    static boolean isOggOpus(Attachment a) {
        String f = a.filename == null ? "" : a.filename.toLowerCase(java.util.Locale.ROOT);
        return (a.contentType != null && a.contentType.startsWith("audio/ogg")) || f.endsWith(".ogg") || f.endsWith(".opus");
    }

    /** The inline player row for an audio attachment. */
    static View view(final Activity act, final Attachment a, int maxW) {
        final float d = act.getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(act);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Palette.drawable(R.drawable.embed_bg));
        row.setPadding((int) (6 * d), (int) (4 * d), (int) (12 * d), (int) (4 * d));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.min(maxW, (int) (300 * d)), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (4 * d);
        row.setLayoutParams(lp);
        row.setTag(a);

        final ImageView play = new ImageView(act);
        play.setScaleType(ImageView.ScaleType.CENTER);
        play.setImageDrawable(Icons.get(act, R.drawable.mi_play_arrow, Palette.get().onAccent, 26));
        android.graphics.drawable.GradientDrawable circle = new android.graphics.drawable.GradientDrawable();
        circle.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        circle.setColor(Palette.get().accent);
        play.setBackground(circle);
        play.setContentDescription("Play");
        play.setTag("audio_play");
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams((int) (40 * d), (int) (40 * d));
        row.addView(play, plp);

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        clp.leftMargin = (int) (10 * d);
        row.addView(col, clp);
        if (!a.voice) {
            TextView name = new TextView(act);
            name.setText(a.filename);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            name.setTextColor(Palette.get().textBright);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            col.addView(name);
        }
        final Wave wave = new Wave(act, a.waveform);
        col.addView(wave, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) ((a.voice ? 28 : 16) * d)));
        final TextView time = new TextView(act);
        time.setTextColor(Palette.get().textMuted);
        time.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        final long total = (long) (a.durationSecs * 1000);
        time.setText(total > 0 ? fmt(total) : a.voice ? "Voice message" : MessageExtras.size(a.size));
        col.addView(time);

        final UiHook hook = new UiHook() {
            @Override public void state(boolean playing, boolean busy) {
                play.setImageDrawable(Icons.get(act, playing ? R.drawable.mi_pause : R.drawable.mi_play_arrow, Palette.get().onAccent, 26));
                play.setContentDescription(playing ? "Pause" : "Play");
                play.setAlpha(busy ? 0.5f : 1f);
            }
            @Override public void progress(long pos, long dur) {
                wave.setProgress(dur > 0 ? pos / (float) dur : 0);
                time.setText(fmt(pos) + " / " + fmt(dur > 0 ? dur : total));
            }
            @Override public void failed(String why) {
                if (NO_SOUND.equals(why)) { Toast.makeText(act, "Your phone's sound output isn't available right now", Toast.LENGTH_LONG).show(); return; }
                Toast.makeText(act, "Can't play this here (" + why + "). Opening it instead.", Toast.LENGTH_SHORT).show();
                if (a.url != null) LinkTouch.open(act, a.url);
            }
        };
        // reattach to what's playing after the list recycles rows
        if (current != null && current.a.id != null && current.a.id.equals(a.id)) current.hook = hook;
        play.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Player p = current;
                if (p != null && p.a.id != null && p.a.id.equals(a.id)) {
                    p.hook = hook;
                    p.toggle();
                    return;
                }
                if (p != null) p.release();
                current = new Player(act.getApplicationContext(), a, hook);
                current.start();
            }
        });
        wave.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                Player p = current;
                if (p == null || p.a.id == null || !p.a.id.equals(a.id)) return false;
                if (e.getAction() == MotionEvent.ACTION_UP) p.seekTo(e.getX() / Math.max(1, v.getWidth()));
                return true;
            }
        });
        return row;
    }

    static String fmt(long ms) {
        long s = ms / 1000;
        return (s / 60) + ":" + String.format(java.util.Locale.ROOT, "%02d", s % 60);
    }

    /** Stop whatever is playing (leaving the chat). */
    static void stopAll() {
        if (current != null) { current.release(); current = null; }
    }

    interface UiHook {
        void state(boolean playing, boolean busy);
        void progress(long posMs, long durMs);
        void failed(String why);
    }

    // ---- waveform -------------------------------------------------------------------------

    /** Discord's waveform (one byte of loudness per bar, base64) or a plain bar; played part in the accent color. */
    static final class Wave extends View {
        private final byte[] amps;
        private float progress;
        private final Paint on = new Paint(Paint.ANTI_ALIAS_FLAG), off = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Wave(Context c, String b64) {
            super(c);
            byte[] w = null;
            if (b64 != null) try { w = android.util.Base64.decode(b64, android.util.Base64.DEFAULT); } catch (Exception ignored) {}
            amps = w;
            on.setColor(Palette.get().accent);
            off.setColor(Palette.alpha(Palette.get().textMuted, 0x80));
        }

        void setProgress(float p) { progress = Math.max(0, Math.min(1, p)); invalidate(); }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            float d = getResources().getDisplayMetrics().density;
            if (amps == null || amps.length == 0) {
                float y = h / 2f, t = 2 * d;
                r.set(0, y - t, w, y + t);
                c.drawRoundRect(r, t, t, off);
                r.set(0, y - t, w * progress, y + t);
                c.drawRoundRect(r, t, t, on);
                return;
            }
            float bar = 3 * d, gap = 2 * d;
            int n = Math.max(1, (int) ((w + gap) / (bar + gap)));
            for (int i = 0; i < n; i++) {
                int idx = (int) ((long) i * amps.length / n);
                float v = (amps[idx] & 0xFF) / 255f;
                float bh = Math.max(bar, v * h);
                float x = i * (bar + gap);
                r.set(x, (h - bh) / 2f, x + bar, (h + bh) / 2f);
                c.drawRoundRect(r, bar / 2, bar / 2, (i + 0.5f) / n <= progress ? on : off);
            }
        }
    }

    // ---- playback ---------------------------------------------------------------------------

    static final class Player {
        final Context ctx;
        final Attachment a;
        volatile UiHook hook;
        private volatile boolean stopped, paused;
        private volatile float seekFrac = -1;
        private MediaPlayer mp;
        private Thread thread;
        private volatile long posMs, durMs;
        private final Object lock = new Object();

        Player(Context ctx, Attachment a, UiHook hook) {
            this.ctx = ctx;
            this.a = a;
            this.hook = hook;
            durMs = (long) (a.durationSecs * 1000);
        }

        void start() {
            ui(false, true);
            thread = new Thread(new Runnable() { @Override public void run() { runPlayer(); } }, "audio");
            thread.start();
        }

        void toggle() {
            if (mp != null) {
                if (mp.isPlaying()) { mp.pause(); paused = true; } else { mp.start(); paused = false; tick(); }
                ui(!paused, false);
                return;
            }
            synchronized (lock) { paused = !paused; lock.notifyAll(); }
            ui(!paused, false);
        }

        void seekTo(float frac) {
            if (mp != null) { mp.seekTo((int) (frac * mp.getDuration())); return; }
            seekFrac = frac;
            synchronized (lock) { lock.notifyAll(); }
        }

        void release() {
            stopped = true;
            synchronized (lock) { lock.notifyAll(); }
            main.removeCallbacks(ticker);
            if (mp != null) { try { mp.release(); } catch (Exception ignored) {} mp = null; }
            ui(false, false);
        }

        private void ui(final boolean playing, final boolean busy) {
            main.post(new Runnable() { @Override public void run() {
                UiHook h = hook;
                if (h != null) h.state(playing, busy);
            }});
        }

        private void progress() {
            testPosMs = posMs;
            main.post(new Runnable() { @Override public void run() {
                UiHook h = hook;
                if (h != null) h.progress(posMs, durMs);
            }});
        }

        private final Runnable ticker = new Runnable() { @Override public void run() { tick(); } };

        private void tick() {
            main.removeCallbacks(ticker);
            MediaPlayer m = mp;
            if (m == null || stopped) return;
            try { posMs = m.getCurrentPosition(); durMs = m.getDuration(); testPosMs = posMs; } catch (Exception ignored) {}
            UiHook h = hook;
            if (h != null) h.progress(posMs, durMs);
            if (!paused) main.postDelayed(ticker, 250);
        }

        private void fail(final String why) {
            if (stopped) return;
            testFail = why;
            stopped = true;
            ui(false, false);
            main.post(new Runnable() { @Override public void run() {
                UiHook h = hook;
                if (h != null) h.failed(why);
            }});
        }

        private void runPlayer() {
            File f;
            try { f = download(); } catch (Exception e) { Log.w(TAG, "download", e); fail("download failed"); return; }
            if (stopped) return;
            if (isOggOpus(a)) {
                try { playOpus(f); }
                catch (NoSound e) { fail(NO_SOUND); }
                catch (Exception e) { Log.w(TAG, "opus", e); fail("unsupported audio"); }
                return;
            }
            final File file = f;
            main.post(new Runnable() { @Override public void run() {
                if (stopped) return;
                try {
                    mp = new MediaPlayer();
                    mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
                    mp.setDataSource(file.getAbsolutePath());
                    mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                        @Override public void onCompletion(MediaPlayer m) {
                            paused = true;
                            posMs = 0;
                            try { m.seekTo(0); } catch (Exception ignored) {}
                            ui(false, false);
                            progress();
                        }
                    });
                    mp.prepare();
                    mp.start();
                    ui(true, false);
                    tick();
                } catch (Exception e) {
                    Log.w(TAG, "mediaplayer", e);
                    fail("unsupported audio");
                }
            }});
        }

        private File download() throws Exception {
            File dir = new File(ctx.getCacheDir(), "audio");
            if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("cache");
            String name = (a.id != null ? a.id : String.valueOf(a.url.hashCode())) + "_" + a.filename.replaceAll("[^A-Za-z0-9._-]", "_");
            File f = new File(dir, name);
            if (f.length() > 0) return f;
            File tmp = new File(dir, name + ".part");
            Response r = Http.client(ctx).newCall(new Request.Builder().url(a.url).build()).execute();
            try {
                if (!r.isSuccessful() || r.body() == null) throw new java.io.IOException("HTTP " + r.code());
                InputStream in = r.body().byteStream();
                FileOutputStream out = new FileOutputStream(tmp);
                try {
                    byte[] buf = new byte[16384];
                    long total = 0;
                    for (int n; (n = in.read(buf)) > 0; ) {
                        if (stopped) throw new java.io.IOException("stopped");
                        total += n;
                        if (total > 50L * 1024 * 1024) throw new java.io.IOException("too big");
                        out.write(buf, 0, n);
                    }
                } finally { out.close(); }
            } finally { r.close(); }
            if (!tmp.renameTo(f)) throw new java.io.IOException("rename");
            trimCache(dir);
            return f;
        }

        private static void trimCache(File dir) {
            File[] fs = dir.listFiles();
            if (fs == null || fs.length <= 20) return;
            java.util.Arrays.sort(fs, new java.util.Comparator<File>() {
                @Override public int compare(File x, File y) { return Long.compare(x.lastModified(), y.lastModified()); }
            });
            for (int i = 0; i < fs.length - 20; i++) //noinspection ResultOfMethodCallIgnored
                fs[i].delete();
        }

        // ---- Ogg Opus -----------------------------------------------------------------------

        private void playOpus(File f) throws Exception {
            byte[] data = readAll(f);
            List<byte[]> packets = OggDemux.packets(data);
            if (packets.size() < 3 || !startsWith(packets.get(0), "OpusHead")) throw new java.io.IOException("not opus");
            byte[] head = packets.get(0);
            int channels = Math.max(1, Math.min(2, head[9] & 0xFF));
            int preSkip = (head[10] & 0xFF) | ((head[11] & 0xFF) << 8);
            long totalSamples = OggDemux.lastGranule(data) - preSkip;
            if (totalSamples > 0) durMs = totalSamples * 1000 / 48000;

            MediaFormat fmt = MediaFormat.createAudioFormat("audio/opus", 48000, channels);
            fmt.setByteBuffer("csd-0", ByteBuffer.wrap(head));
            fmt.setByteBuffer("csd-1", nanos(preSkip * 1000000000L / 48000));
            fmt.setByteBuffer("csd-2", nanos(80000000L));
            MediaCodec codec = MediaCodec.createDecoderByType("audio/opus");
            AudioTrack track = null;
            try {
                codec.configure(fmt, null, null, 0);
                codec.start();
                int chMask = channels == 2 ? AudioFormat.CHANNEL_OUT_STEREO : AudioFormat.CHANNEL_OUT_MONO;
                int min = AudioTrack.getMinBufferSize(48000, chMask, AudioFormat.ENCODING_PCM_16BIT);
                track = new AudioTrack(AudioManager.STREAM_MUSIC, 48000, chMask, AudioFormat.ENCODING_PCM_16BIT,
                        Math.max(min, 48000 * 2 * channels / 4), AudioTrack.MODE_STREAM);
                if (track.getState() != AudioTrack.STATE_INITIALIZED) throw new NoSound();
                track.play();
                ui(true, false);
                int next = 2;           // packets[0..1] are the headers
                long written = 0;       // frames sent to the track since the last flush
                long base = 0;          // where the last seek went (frames)
                long skip = 0;          // frames to drop (after a seek)
                long ptsUs = 0;
                boolean inputDone = false;
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                byte[] pcm = new byte[0];
                long lastUi = 0;
                while (!stopped) {
                    if (paused) {
                        track.pause();
                        synchronized (lock) { while (paused && !stopped && seekFrac < 0) lock.wait(); }
                        if (stopped) break;
                        if (!paused) track.play();
                    }
                    float sf = seekFrac;
                    if (sf >= 0) {
                        seekFrac = -1;
                        codec.flush();
                        track.pause();
                        track.flush();
                        if (!paused) track.play();
                        next = 2;
                        inputDone = false;
                        ptsUs = 0;
                        long target = (long) (sf * Math.max(1, durMs)) * 48;
                        skip = target;
                        base = target;
                        written = 0;
                        posMs = target / 48;
                        progress();
                        continue; // paused: wait again before decoding into a paused track
                    }
                    if (!inputDone) {
                        int ii = codec.dequeueInputBuffer(5000);
                        if (ii >= 0) {
                            ByteBuffer in = codec.getInputBuffer(ii);
                            if (next < packets.size()) {
                                byte[] p = packets.get(next++);
                                in.clear();
                                in.put(p);
                                codec.queueInputBuffer(ii, 0, p.length, ptsUs, 0);
                                ptsUs += 20000;
                            } else {
                                codec.queueInputBuffer(ii, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                inputDone = true;
                            }
                        }
                    }
                    int oi = codec.dequeueOutputBuffer(info, 5000);
                    if (oi >= 0) {
                        ByteBuffer out = codec.getOutputBuffer(oi);
                        int len = info.size;
                        if (len > 0 && out != null) {
                            if (pcm.length < len) pcm = new byte[len];
                            out.position(info.offset);
                            out.get(pcm, 0, len);
                            int frameBytes = 2 * channels;
                            int frames = len / frameBytes;
                            int off = 0;
                            if (skip > 0) {
                                int drop = (int) Math.min(skip, frames);
                                skip -= drop;
                                off = drop * frameBytes;
                            }
                            if (off < len) {
                                track.write(pcm, off, len - off);
                                written += (len - off) / frameBytes;
                            }
                        }
                        codec.releaseOutputBuffer(oi, false);
                        long now = android.os.SystemClock.uptimeMillis();
                        if (now - lastUi > 250) {
                            lastUi = now;
                            long played = base + Math.min(written, track.getPlaybackHeadPosition() & 0xFFFFFFFFL);
                            posMs = Math.min(durMs > 0 ? durMs : Long.MAX_VALUE, played * 1000 / 48000);
                            progress();
                        }
                        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            // let the track drain, then rewind to the start, paused
                            long wait = 0;
                            while (!stopped && seekFrac < 0 && wait < 3000 && track.getPlaybackHeadPosition() < written - 960) {
                                Thread.sleep(50);
                                wait += 50;
                            }
                            if (seekFrac >= 0) continue;
                            paused = true;
                            posMs = 0;
                            ui(false, false);
                            progress();
                            seekFrac = 0;
                            synchronized (lock) { while (paused && !stopped) lock.wait(); }
                        }
                    }
                }
            } finally {
                try { codec.stop(); } catch (Exception ignored) {}
                codec.release();
                if (track != null) { try { track.stop(); } catch (Exception ignored) {} track.release(); }
            }
        }

        static ByteBuffer nanos(long v) {
            ByteBuffer b = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder());
            b.putLong(v);
            b.flip();
            return b;
        }

        static boolean startsWith(byte[] b, String s) {
            if (b.length < s.length()) return false;
            for (int i = 0; i < s.length(); i++) if (b[i] != s.charAt(i)) return false;
            return true;
        }

        static byte[] readAll(File f) throws java.io.IOException {
            byte[] b = new byte[(int) f.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            try {
                int o = 0;
                while (o < b.length) {
                    int n = in.read(b, o, b.length - o);
                    if (n < 0) break;
                    o += n;
                }
            } finally { in.close(); }
            return b;
        }
    }

    /** Whether a file is Ogg (MediaPlayer on Android 5-9 can't open Ogg Opus; this class can). */
    public static boolean isOgg(File f) {
        try {
            byte[] b = new byte[4];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            try { return in.read(b) == 4 && b[0] == 'O' && b[1] == 'g' && b[2] == 'g' && b[3] == 'S'; } finally { in.close(); }
        } catch (Exception e) { return false; }
    }

    /**
     * Play a short Ogg Opus clip once (soundboard sounds) on the given stream; blocks until it ends.
     * Decoded with the platform Opus decoder, as voice messages are.
     */
    public static void playClip(File f, int stream, float volume) throws Exception {
        byte[] data = Player.readAll(f);
        List<byte[]> packets = OggDemux.packets(data);
        if (packets.size() < 3 || !Player.startsWith(packets.get(0), "OpusHead")) throw new java.io.IOException("not opus");
        byte[] head = packets.get(0);
        int channels = Math.max(1, Math.min(2, head[9] & 0xFF));
        int preSkip = (head[10] & 0xFF) | ((head[11] & 0xFF) << 8);
        MediaFormat fmt = MediaFormat.createAudioFormat("audio/opus", 48000, channels);
        fmt.setByteBuffer("csd-0", ByteBuffer.wrap(head));
        fmt.setByteBuffer("csd-1", Player.nanos(preSkip * 1000000000L / 48000));
        fmt.setByteBuffer("csd-2", Player.nanos(80000000L));
        MediaCodec codec = MediaCodec.createDecoderByType("audio/opus");
        AudioTrack track = null;
        try {
            codec.configure(fmt, null, null, 0);
            codec.start();
            int chMask = channels == 2 ? AudioFormat.CHANNEL_OUT_STEREO : AudioFormat.CHANNEL_OUT_MONO;
            int min = AudioTrack.getMinBufferSize(48000, chMask, AudioFormat.ENCODING_PCM_16BIT);
            track = new AudioTrack(stream, 48000, chMask, AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(min, 48000 * 2 * channels / 4), AudioTrack.MODE_STREAM);
            if (track.getState() != AudioTrack.STATE_INITIALIZED) throw new NoSound();
            //noinspection deprecation
            track.setStereoVolume(volume, volume);
            track.play();
            int next = 2;
            long ptsUs = 0, written = 0;
            boolean inputDone = false;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            byte[] pcm = new byte[0];
            long deadline = android.os.SystemClock.uptimeMillis() + 30000;   // soundboard clips are a few seconds
            while (android.os.SystemClock.uptimeMillis() < deadline) {
                if (!inputDone) {
                    int ii = codec.dequeueInputBuffer(5000);
                    if (ii >= 0) {
                        ByteBuffer in = codec.getInputBuffer(ii);
                        if (next < packets.size()) {
                            byte[] pk = packets.get(next++);
                            in.clear();
                            in.put(pk);
                            codec.queueInputBuffer(ii, 0, pk.length, ptsUs, 0);
                            ptsUs += 20000;
                        } else {
                            codec.queueInputBuffer(ii, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        }
                    }
                }
                int oi = codec.dequeueOutputBuffer(info, 5000);
                if (oi < 0) continue;
                ByteBuffer out = codec.getOutputBuffer(oi);
                if (info.size > 0 && out != null) {
                    if (pcm.length < info.size) pcm = new byte[info.size];
                    out.position(info.offset);
                    out.get(pcm, 0, info.size);
                    track.write(pcm, 0, info.size);
                    written += info.size / (2 * channels);
                }
                codec.releaseOutputBuffer(oi, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
            }
            long wait = 0;
            while (wait < 3000 && (track.getPlaybackHeadPosition() & 0xFFFFFFFFL) < written - 960) { Thread.sleep(50); wait += 50; }
        } finally {
            try { codec.stop(); } catch (Exception ignored) {}
            codec.release();
            if (track != null) { try { track.stop(); } catch (Exception ignored) {} track.release(); }
        }
    }

    /** Minimal Ogg page reader: the packets of the first logical stream. */
    static final class OggDemux {
        static List<byte[]> packets(byte[] d) {
            List<byte[]> out = new ArrayList<>();
            java.io.ByteArrayOutputStream cur = new java.io.ByteArrayOutputStream();
            int p = 0;
            long serial = -1;
            while (p + 27 <= d.length) {
                if (d[p] != 'O' || d[p + 1] != 'g' || d[p + 2] != 'g' || d[p + 3] != 'S') { p++; continue; }
                long ser = le32(d, p + 14);
                int nseg = d[p + 26] & 0xFF;
                int body = p + 27 + nseg;
                if (body > d.length) break;
                boolean mine = serial < 0 || ser == serial;
                if (serial < 0) serial = ser;
                int q = body;
                for (int i = 0; i < nseg; i++) {
                    int len = d[p + 27 + i] & 0xFF;
                    if (q + len > d.length) return out;
                    if (mine) {
                        cur.write(d, q, len);
                        if (len < 255) { out.add(cur.toByteArray()); cur.reset(); }
                    }
                    q += len;
                }
                p = q;
            }
            return out;
        }

        /** Granule position of the last page = total samples (48 kHz) incl. pre-skip. */
        static long lastGranule(byte[] d) {
            for (int p = d.length - 27; p >= 0; p--) {
                if (d[p] == 'O' && d[p + 1] == 'g' && d[p + 2] == 'g' && d[p + 3] == 'S') {
                    return le32(d, p + 6) | (le32(d, p + 10) << 32);
                }
            }
            return 0;
        }

        private static long le32(byte[] d, int o) {
            return (d[o] & 0xFFL) | ((d[o + 1] & 0xFFL) << 8) | ((d[o + 2] & 0xFFL) << 16) | ((d[o + 3] & 0xFFL) << 24);
        }
    }
}
