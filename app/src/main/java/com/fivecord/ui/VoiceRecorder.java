package com.fivecord.ui;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import io.github.jaredmdobson.concentus.OpusApplication;
import io.github.jaredmdobson.concentus.OpusEncoder;
import io.github.jaredmdobson.concentus.OpusSignal;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Records a voice message the way Discord wants it: Ogg Opus, mono, plus its length and a
 * waveform (up to 256 loudness bytes). Android 5 has no Opus encoder, so the PCM from the mic
 * goes through Concentus (a pure-Java port of libopus) while recording, and the Ogg pages are
 * written here.
 */
public final class VoiceRecorder {
    private static final String TAG = "12Cord/VoiceRec";
    /** Opus takes 8/12/16/24/48 kHz input; 16 kHz is "wideband" speech and cheap to encode on an S4. */
    static final int RATE = 16000;
    private static final int FRAME = RATE / 50;          // 20 ms
    static final long MAX_MS = 10 * 60 * 1000L;          // stop by itself after 10 minutes

    public interface Listener {
        /** Main thread, ~10 times a second: elapsed time and the current loudness (0..1). */
        void onLevel(long ms, float level);
        /** Main thread: the recording ended by itself (time limit) or failed (error != null). */
        void onStopped(String error);
    }

    /** What a finished recording gives you. */
    public static final class Result {
        public File file;
        public float seconds;
        public String waveform;
    }

    private final File out;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean stop, cancel;
    private Thread thread;
    private volatile Result result;
    private volatile String error;
    /** Tests: feed this instead of the microphone (16 kHz mono PCM). */
    public static volatile short[] testInput;

    public VoiceRecorder(File out, Listener l) {
        this.out = out;
        this.listener = l;
    }

    /** Frames from the mic waiting for the encoder (the mic never waits for encoding). */
    private final java.util.concurrent.LinkedBlockingQueue<short[]> frames = new java.util.concurrent.LinkedBlockingQueue<>();
    private static final short[] END = new short[0];
    private Thread encoder;
    private final List<Integer> levels = new ArrayList<>();   // one per 100 ms
    private volatile long samples;

    public void start() {
        thread = new Thread(new Runnable() { @Override public void run() { read(); } }, "voice-mic");
        encoder = new Thread(new Runnable() { @Override public void run() { encode(); } }, "voice-opus");
        thread.start();
        encoder.start();
    }

    public interface Done { void done(Result r); }

    /** Stop recording; the encoder finishes what's queued in the background, then cb runs on the main thread (null = failed). */
    public void finish(final Done cb) {
        stop = true;
        new Thread(new Runnable() { @Override public void run() {
            join(thread, 5000);
            join(encoder, 120000);
            final Result r = error == null ? result : null;
            main.post(new Runnable() { @Override public void run() { cb.done(r); } });
        }}, "voice-finish").start();
    }

    public void cancel() {
        cancel = true;
        stop = true;
        frames.offer(END);
        join(thread, 2000);
        join(encoder, 2000);
        //noinspection ResultOfMethodCallIgnored
        out.delete();
    }

    public String error() { return error; }

    private static void join(Thread t, long ms) {
        if (t == null) return;
        try { t.join(ms); } catch (InterruptedException ignored) {}
    }

    private void fail(Exception e) {
        Log.w(TAG, "record", e);
        if (error != null) return;
        error = e.getMessage() != null ? e.getMessage() : e.toString();
        stop = true;
        frames.offer(END);
        if (!cancel) main.post(new Runnable() { @Override public void run() { listener.onStopped(error); } });
    }

    /** Mic (or test input) → 20 ms frames, at the speed they're spoken. */
    private void read() {
        AudioRecord rec = null;
        try {
            short[] test = testInput;
            if (test == null) {
                int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                if (min <= 0) throw new IOException("This phone can't record at 16 kHz");
                rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, Math.max(min, FRAME * 2 * 25));
                if (rec.getState() != AudioRecord.STATE_INITIALIZED) throw new IOException("Microphone not available");
                rec.startRecording();
            }
            int peak = 0, framesInLevel = 0, testPos = 0;
            long lastUi = 0;
            while (!stop && samples * 1000 / RATE < MAX_MS) {
                short[] pcm = new short[FRAME];
                int got = 0;
                if (test != null) {
                    if (testPos >= test.length) { Thread.sleep(20); continue; }
                    got = Math.min(FRAME, test.length - testPos);
                    System.arraycopy(test, testPos, pcm, 0, got);
                    testPos += got;
                    Thread.sleep(20); // like a real mic
                } else {
                    while (got < FRAME && !stop) {
                        int n = rec.read(pcm, got, FRAME - got);
                        if (n < 0) throw new IOException("Microphone read failed (" + n + ")");
                        got += n;
                    }
                }
                if (got == 0) continue;
                for (int i = 0; i < got; i++) peak = Math.max(peak, Math.abs((int) pcm[i]));
                samples += got;
                frames.offer(pcm);
                if (++framesInLevel == 5) {
                    synchronized (levels) { levels.add(peak); }
                    final float lv = Math.min(1f, peak / 20000f);
                    peak = 0;
                    framesInLevel = 0;
                    final long ms = samples * 1000 / RATE;
                    if (ms - lastUi >= 100) {
                        lastUi = ms;
                        main.post(new Runnable() { @Override public void run() { if (!cancel) listener.onLevel(ms, lv); } });
                    }
                }
            }
            if (!stop) main.post(new Runnable() { @Override public void run() { if (!cancel) listener.onStopped(null); } }); // time limit
        } catch (Exception e) {
            fail(e);
        } finally {
            if (rec != null) { try { rec.stop(); } catch (Exception ignored) {} rec.release(); }
            frames.offer(END);
        }
    }

    /** Frames → Opus → Ogg file, then the result. */
    private void encode() {
        OutputStream os = null;
        try {
            OpusEncoder enc = new OpusEncoder(RATE, 1, OpusApplication.OPUS_APPLICATION_VOIP);
            enc.setBitrate(24000);
            enc.setComplexity(3);
            enc.setSignalType(OpusSignal.OPUS_SIGNAL_VOICE);
            int preSkip = enc.getLookahead() * (48000 / RATE);
            Ogg ogg = new Ogg(os = new FileOutputStream(out));
            ogg.headers(preSkip, RATE);
            byte[] packet = new byte[1500];
            long count = 0;
            while (!cancel) {
                short[] pcm = frames.take();
                if (pcm == END) break;
                int len = enc.encode(pcm, 0, FRAME, packet, 0, packet.length);
                count++;
                ogg.packet(packet, len, preSkip + count * 960);
            }
            if (cancel) return;
            ogg.end(preSkip + samples * (48000 / RATE));
            os.close();
            os = null;
            Result r = new Result();
            r.file = out;
            r.seconds = samples / (float) RATE;
            synchronized (levels) { r.waveform = waveform(levels); }
            result = r;
        } catch (Exception e) {
            fail(e);
        } finally {
            if (os != null) try { os.close(); } catch (IOException ignored) {}
        }
    }

    /** Up to 256 bars of loudness (0..255), base64, as Discord stores it. */
    static String waveform(List<Integer> levels) {
        int n = Math.min(256, Math.max(1, levels.size()));
        byte[] w = new byte[n];
        int max = 1;
        for (int v : levels) max = Math.max(max, v);
        for (int i = 0; i < n; i++) {
            int from = (int) ((long) i * levels.size() / n), to = Math.max(from + 1, (int) ((long) (i + 1) * levels.size() / n));
            int m = 0;
            for (int j = from; j < to && j < levels.size(); j++) m = Math.max(m, levels.get(j));
            w[i] = (byte) Math.min(255, m * 255 / max);
        }
        return Base64.encodeToString(w, Base64.NO_WRAP);
    }

    // ---- Ogg writer ------------------------------------------------------------------------

    /** Writes an Ogg Opus stream: OpusHead, OpusTags, then audio pages of ~1 s each. */
    static final class Ogg {
        private final OutputStream os;
        private final int serial = (int) (System.nanoTime() & 0x7fffffff);
        private int seq;
        private final List<byte[]> pagePackets = new ArrayList<>();
        private long lastGranule;

        Ogg(OutputStream os) { this.os = os; }

        void headers(int preSkip, int inputRate) throws IOException {
            ByteArrayOutputStream h = new ByteArrayOutputStream();
            h.write("OpusHead".getBytes("US-ASCII"));
            h.write(1);              // version
            h.write(1);              // channels
            le16(h, preSkip);
            le32(h, inputRate);
            le16(h, 0);              // output gain
            h.write(0);              // mapping family
            page(list(h.toByteArray()), 0, 2);
            ByteArrayOutputStream t = new ByteArrayOutputStream();
            t.write("OpusTags".getBytes("US-ASCII"));
            byte[] vendor = "12Cord (Concentus)".getBytes("UTF-8");
            le32(t, vendor.length);
            t.write(vendor);
            le32(t, 0);
            page(list(t.toByteArray()), 0, 0);
        }

        void packet(byte[] p, int len, long granule) throws IOException {
            // a page is written when the next packet arrives, so the last one can carry the end-of-stream flag
            if (pagePackets.size() >= 50) flush(0);
            byte[] copy = new byte[len];
            System.arraycopy(p, 0, copy, 0, len);
            pagePackets.add(copy);
            lastGranule = granule;
        }

        void end(long finalGranule) throws IOException {
            if (pagePackets.isEmpty()) { pagePackets.add(new byte[]{(byte) 0xF8}); lastGranule = finalGranule; } // keeps a 0 s file valid
            // the final granule trims the padding of the last 20 ms frame
            if (finalGranule > 0 && finalGranule < lastGranule) lastGranule = finalGranule;
            flush(4);
        }

        private void flush(int flags) throws IOException {
            page(new ArrayList<>(pagePackets), lastGranule, flags);
            pagePackets.clear();
        }

        private static List<byte[]> list(byte[] b) {
            List<byte[]> l = new ArrayList<>();
            l.add(b);
            return l;
        }

        private void page(List<byte[]> packets, long granule, int flags) throws IOException {
            ByteArrayOutputStream lacing = new ByteArrayOutputStream();
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            for (byte[] p : packets) {
                int l = p.length;
                while (l >= 255) { lacing.write(255); l -= 255; }
                lacing.write(l);
                body.write(p);
            }
            byte[] lac = lacing.toByteArray();
            if (lac.length > 255) throw new IOException("Ogg page too big");
            ByteArrayOutputStream pg = new ByteArrayOutputStream();
            pg.write("OggS".getBytes("US-ASCII"));
            pg.write(0);
            pg.write(flags);
            le32(pg, (int) granule);
            le32(pg, (int) (granule >>> 32));
            le32(pg, serial);
            le32(pg, seq++);
            le32(pg, 0);             // CRC, filled in below
            pg.write(lac.length);
            pg.write(lac);
            pg.write(body.toByteArray());
            byte[] b = pg.toByteArray();
            int crc = crc(b);
            b[22] = (byte) crc; b[23] = (byte) (crc >>> 8); b[24] = (byte) (crc >>> 16); b[25] = (byte) (crc >>> 24);
            os.write(b);
        }

        private static final int[] TABLE = new int[256];
        static {
            for (int i = 0; i < 256; i++) {
                int r = i << 24;
                for (int j = 0; j < 8; j++) r = (r & 0x80000000) != 0 ? (r << 1) ^ 0x04c11db7 : r << 1;
                TABLE[i] = r;
            }
        }

        static int crc(byte[] b) {
            int c = 0;
            for (byte x : b) c = (c << 8) ^ TABLE[((c >>> 24) & 0xff) ^ (x & 0xff)];
            return c;
        }

        private static void le16(OutputStream o, int v) throws IOException { o.write(v); o.write(v >>> 8); }
        private static void le32(OutputStream o, int v) throws IOException { o.write(v); o.write(v >>> 8); o.write(v >>> 16); o.write(v >>> 24); }
    }
}
