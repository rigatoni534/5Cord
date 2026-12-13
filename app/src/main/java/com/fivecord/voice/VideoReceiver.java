package com.fivecord.voice;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Process;
import android.util.Log;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Plays other people's video for one media engine (the call, or a screen share). A thread
 * takes assembled H.264 frames from the native side and feeds one hardware decoder per
 * person, rendering straight onto the Surface the call screen gives for them. Nobody on
 * screen (call screen closed): frames are dropped, and a keyframe is asked for when a
 * surface comes back, so the picture starts clean.
 */
public final class VideoReceiver {
    private static final String TAG = "12Cord/VideoRx";

    public interface Listener {
        /** Picture size (after cropping) and rotation in degrees clockwise, for laying out. */
        void onVideoSize(String userId, int width, int height, int rotation);
        /** First frame on screen for this person since their surface was attached. */
        void onFirstFrame(String userId);
    }

    /** Tests (emulators without a GPU): decode into buffers when nobody's surface is attached. */
    public static volatile boolean testDecodeWithoutSurface;

    private final long media;
    private final Listener listener;
    private final Map<Integer, String> ssrcUser = new ConcurrentHashMap<>();
    private final Map<String, Surface> surfaces = new ConcurrentHashMap<>();
    private final Map<String, Boolean> dirty = new ConcurrentHashMap<>();
    private final Map<String, Dec> decoders = new HashMap<>();   // decoder thread only
    private final Map<Integer, Long> lastKeyAsk = new HashMap<>();
    public final AtomicInteger decoded = new AtomicInteger();
    private volatile boolean running = true;
    private final Thread thread;

    private static final class Dec {
        MediaCodec codec;
        int ssrc;
        Surface surface;
        int rotation = -1, w, h;
        boolean shown;
        /** A frame was skipped: wait for a keyframe before feeding it more. */
        boolean needKey;
        /** Frames queued but not out yet, and when the last went in. */
        int inFlight;
        long lastIn;
        /** Decoded pictures waiting for their moment: {output buffer index, show at (nanoTime)}. */
        final java.util.ArrayDeque<long[]> held = new java.util.ArrayDeque<>();
        /** show at = presentation time (µs) * 1000 + offset; 0 = not started. */
        long offset;
        boolean timed;
    }

    // Playout: pictures are shown on the sender's clock plus a small delay, so a frame that came
    // late (a lost packet being sent again) doesn't make the picture stop and then rush.
    private static final long START_DELAY_NS = 40_000_000L, MAX_SLACK_NS = 1_500_000_000L;
    private static final int MAX_HELD = 4;

    public VideoReceiver(long media, Listener listener) {
        this.media = media;
        this.listener = listener;
        thread = new Thread(new Runnable() { @Override public void run() { loop(); } }, "video-rx");
        thread.start();
    }

    /** Which ssrcs carry this person's video (empty: their video stopped). */
    public void setUser(String userId, int[] ssrcs) {
        for (Map.Entry<Integer, String> e : ssrcUser.entrySet()) {
            if (e.getValue().equals(userId)) ssrcUser.remove(e.getKey());
        }
        for (int s : ssrcs) ssrcUser.put(s, userId);
        dirty.put(userId, true);
    }

    public void attach(String userId, Surface s) {
        if (s == null) surfaces.remove(userId); else surfaces.put(userId, s);
        dirty.put(userId, true);
        for (Map.Entry<Integer, String> e : ssrcUser.entrySet()) {
            if (e.getValue().equals(userId)) VoiceNative.mediaRequestKeyframe(media, e.getKey());
        }
    }

    public void detach(String userId) { attach(userId, null); }

    /** Stops the thread and frees the decoders; the engine can be destroyed afterwards. */
    public void stop() {
        running = false;
        try { thread.join(2000); } catch (InterruptedException ignored) {}
    }

    private void loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        try {
            while (running) {
                if (!dirty.isEmpty()) {
                    for (String u : dirty.keySet().toArray(new String[0])) {
                        dirty.remove(u);
                        Dec d = decoders.get(u);
                        Surface s = surfaces.get(u);
                        if (d != null && (d.surface != s || !ssrcUser.containsKey(d.ssrc))) release(u);
                    }
                }
                // Wake up for the next picture that's due, or soon while frames are being decoded.
                long nowNs = System.nanoTime();
                long wait = 50;
                for (Dec d : decoders.values()) {
                    if (d.inFlight > 0 && nowNs - d.lastIn < 500_000_000L) wait = Math.min(wait, 5);
                    long[] h = d.held.peekFirst();
                    if (h != null) wait = Math.min(wait, Math.max(1, (h[1] - nowNs) / 1_000_000L));
                }
                byte[] f = VoiceNative.mediaVideoNext(media, (int) wait);
                serviceAll(info);
                if (f == null || f.length < 13) continue;
                int ssrc = ((f[0] & 0xFF) << 24) | ((f[1] & 0xFF) << 16) | ((f[2] & 0xFF) << 8) | (f[3] & 0xFF);
                long ts = ((f[4] & 0xFFL) << 24) | ((f[5] & 0xFFL) << 16) | ((f[6] & 0xFFL) << 8) | (f[7] & 0xFFL);
                boolean key = f[8] == 1;
                int rotation = (f[9] & 3) * 90;
                String user = ssrcUser.get(ssrc);
                if (user == null) continue;
                Surface s = surfaces.get(user);
                Dec d = decoders.get(user);
                if (s == null && !testDecodeWithoutSurface) {
                    if (d != null) release(user);
                    continue;
                }
                if (d != null && d.ssrc != ssrc) {           // switched layer / restarted: new decoder
                    release(user);
                    d = null;
                }
                if (d == null) {
                    if (!key) { askKey(ssrc); continue; }
                    d = create(user, ssrc, s, f);
                    if (d == null) { askKey(ssrc); continue; }
                }
                if (d.rotation != rotation) {
                    d.rotation = rotation;
                    if (d.w > 0) listener.onVideoSize(user, d.w, d.h, rotation);
                }
                // After a frame was skipped, the ones that follow refer to it: feeding them gives a
                // smeared picture. Hold the last good picture until the next keyframe instead.
                if (d.needKey && !key) { askKey(ssrc); continue; }
                try {
                    // A busy decoder just needs a moment: keep showing what's done and wait for room,
                    // rather than skipping (which would mean waiting for a keyframe).
                    int idx;
                    long until = System.nanoTime() + 1_000_000_000L;
                    while ((idx = d.codec.dequeueInputBuffer(5000)) < 0 && System.nanoTime() < until) {
                        if (!d.held.isEmpty()) show(user, d, d.held.pollFirst());   // free a buffer early
                        drain(user, d, info);
                        serviceAll(info);
                        if (!decoders.containsKey(user)) break;
                    }
                    if (!decoders.containsKey(user)) continue;
                    if (idx < 0) { d.needKey = true; askKey(ssrc); continue; }   // stuck: start over at a keyframe
                    if (key) d.needKey = false;
                    ByteBuffer in = d.codec.getInputBuffers()[idx];
                    in.clear();
                    if (in.capacity() < f.length - 12) {
                        d.codec.queueInputBuffer(idx, 0, 0, 0, 0);
                        release(user);
                        askKey(ssrc);
                        continue;
                    }
                    in.put(f, 12, f.length - 12);
                    d.codec.queueInputBuffer(idx, 0, f.length - 12, ts * 1000 / 90, 0);
                    d.inFlight++;
                    d.lastIn = System.nanoTime();
                    drain(user, d, info);
                } catch (Exception e) {
                    Log.w(TAG, "decode " + user, e);
                    release(user);
                    askKey(ssrc);
                }
            }
        } finally {
            for (String u : decoders.keySet().toArray(new String[0])) release(u);
        }
    }

    /** Collect finished pictures from every decoder and show the ones whose time has come. */
    private void serviceAll(MediaCodec.BufferInfo info) {
        for (Map.Entry<String, Dec> e : decoders.entrySet().toArray(new Map.Entry[0])) {
            Dec d = e.getValue();
            drain(e.getKey(), d, info);
            long now = System.nanoTime();
            while (!d.held.isEmpty() && d.held.peekFirst()[1] <= now + 2_000_000L) show(e.getKey(), d, d.held.pollFirst());
        }
    }

    /** A decoded picture: work out when to show it, and hold it until then. */
    private void schedule(String user, Dec d, int idx, long ptsUs) {
        long now = System.nanoTime();
        if (d.surface == null) { show(user, d, new long[]{idx, now}); return; }    // tests: no screen
        long at = ptsUs * 1000 + d.offset;
        if (!d.timed || at - now > MAX_SLACK_NS || now - at > MAX_SLACK_NS) {
            // First picture, or the sender's clock jumped: start the clock here.
            d.timed = true;
            d.offset = now + START_DELAY_NS - ptsUs * 1000;
            at = now + START_DELAY_NS;
        } else if (at < now) {
            // Late (it waited for a lost packet): show it now, and give later ones more room
            // (up to 100 ms more at a time, so one long stall doesn't leave the picture far behind).
            d.offset += Math.min(now - at, 100_000_000L) + 5_000_000L;
            at = now;
        } else if (at - now > 150_000_000L) {
            d.offset -= 2_000_000L;                 // well ahead: come back towards low delay
        } else if (at - now > 60_000_000L) {
            d.offset -= 500_000L;                   // calm network: creep back
        }
        d.held.addLast(new long[]{idx, at});
        while (d.held.size() > MAX_HELD) show(user, d, d.held.pollFirst());
    }

    private void show(String user, Dec d, long[] h) {
        try {
            d.codec.releaseOutputBuffer((int) h[0], d.surface != null);
        } catch (Exception e) {
            Log.w(TAG, "render " + user, e);
            return;
        }
        decoded.incrementAndGet();
        if (!d.shown) { d.shown = true; listener.onFirstFrame(user); }
    }

    private void askKey(int ssrc) {
        long now = System.currentTimeMillis();
        Long last = lastKeyAsk.get(ssrc);
        if (last != null && now - last < 1000) return;
        lastKeyAsk.put(ssrc, now);
        VoiceNative.mediaRequestKeyframe(media, ssrc);
    }

    private Dec create(String user, int ssrc, Surface s, byte[] f) {
        int[] size = Sps.size(f, 12);
        int w = size != null ? size[0] : 1280, h = size != null ? size[1] : 720;
        MediaCodec c = null;
        try {
            c = MediaCodec.createDecoderByType("video/avc");
            MediaFormat fmt = MediaFormat.createVideoFormat("video/avc", w, h);
            fmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, Math.max(w * h * 3 / 2, f.length * 2));
            c.configure(fmt, s, null, 0);
            c.start();
            Dec d = new Dec();
            d.codec = c;
            d.ssrc = ssrc;
            d.surface = s;
            d.w = w;
            d.h = h;
            decoders.put(user, d);
            listener.onVideoSize(user, w, h, (f[9] & 3) * 90);
            d.rotation = (f[9] & 3) * 90;
            return d;
        } catch (Exception e) {
            Log.w(TAG, "decoder " + w + "x" + h, e);
            if (c != null) try { c.release(); } catch (Exception ignored) {}
            return null;
        }
    }

    private void drain(String user, Dec d, MediaCodec.BufferInfo info) {
        try {
            for (int guard = 0; guard < 8; guard++) {
                int idx = d.codec.dequeueOutputBuffer(info, 0);
                if (idx >= 0) {
                    if (d.inFlight > 0) d.inFlight--;
                    if (info.size == 0 && (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        d.codec.releaseOutputBuffer(idx, false);
                        continue;
                    }
                    schedule(user, d, idx, info.presentationTimeUs);
                } else if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = d.codec.getOutputFormat();
                    int w = of.getInteger(MediaFormat.KEY_WIDTH), h = of.getInteger(MediaFormat.KEY_HEIGHT);
                    if (of.containsKey("crop-right") && of.containsKey("crop-left")) {
                        w = of.getInteger("crop-right") - of.getInteger("crop-left") + 1;
                        h = of.getInteger("crop-bottom") - of.getInteger("crop-top") + 1;
                    }
                    if (w != d.w || h != d.h) {
                        d.w = w;
                        d.h = h;
                        listener.onVideoSize(user, w, h, Math.max(0, d.rotation));
                    }
                } else if (idx != MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) {
                    break;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "drain " + user, e);
            release(user);
        }
    }

    private void release(String user) {
        Dec d = decoders.remove(user);
        if (d == null) return;
        try { d.codec.stop(); } catch (Exception ignored) {}
        try { d.codec.release(); } catch (Exception ignored) {}
    }

    /** Just enough of an H.264 SPS parser to know the picture size before the decoder does. */
    static final class Sps {
        private final byte[] b;
        private int bit;
        private Sps(byte[] rbsp) { b = rbsp; }

        /** Width and height from the first SPS in an Annex B frame starting at off, or null. */
        static int[] size(byte[] f, int off) {
            for (int i = off; i + 4 < f.length; i++) {
                if (f[i] == 0 && f[i + 1] == 0 && f[i + 2] == 1 && (f[i + 3] & 0x1F) == 7) {
                    int end = i + 4;
                    while (end + 2 < f.length && !(f[end] == 0 && f[end + 1] == 0 && (f[end + 2] == 1 || f[end + 2] == 0))) end++;
                    try { return new Sps(unescape(f, i + 4, end)).parse(); } catch (Exception e) { return null; }
                }
            }
            return null;
        }

        static byte[] unescape(byte[] f, int from, int to) {
            byte[] out = new byte[to - from];
            int n = 0, zeros = 0;
            for (int i = from; i < to; i++) {
                if (zeros >= 2 && f[i] == 3) { zeros = 0; continue; }
                zeros = f[i] == 0 ? zeros + 1 : 0;
                out[n++] = f[i];
            }
            return java.util.Arrays.copyOf(out, n);
        }

        int u(int n) {
            int v = 0;
            for (int i = 0; i < n; i++, bit++) v = (v << 1) | ((b[bit >> 3] >> (7 - (bit & 7))) & 1);
            return v;
        }
        int ue() {
            int z = 0;
            while (u(1) == 0) if (++z > 31) throw new IllegalStateException();
            return (1 << z) - 1 + u(z);
        }
        int se() { int k = ue(); return (k & 1) != 0 ? (k + 1) / 2 : -(k / 2); }

        int[] parse() {
            int profile = u(8);
            u(16);                                    // constraint flags, level
            ue();                                     // sps id
            int chroma = 1;
            if (profile == 100 || profile == 110 || profile == 122 || profile == 244 || profile == 44 || profile == 83
                    || profile == 86 || profile == 118 || profile == 128 || profile == 138 || profile == 139
                    || profile == 134 || profile == 135) {
                chroma = ue();
                if (chroma == 3) u(1);
                ue(); ue(); u(1);
                if (u(1) == 1) {                      // scaling matrices
                    for (int i = 0; i < (chroma != 3 ? 8 : 12); i++) {
                        if (u(1) == 0) continue;
                        int size = i < 6 ? 16 : 64, last = 8, next = 8;
                        for (int j = 0; j < size; j++) {
                            if (next != 0) next = (last + se() + 256) % 256;
                            last = next == 0 ? last : next;
                        }
                    }
                }
            }
            ue();                                     // log2_max_frame_num
            int poc = ue();
            if (poc == 0) ue();
            else if (poc == 1) {
                u(1); se(); se();
                int n = ue();
                for (int i = 0; i < n; i++) se();
            }
            ue(); u(1);                               // max refs, gaps
            int wMbs = ue() + 1, hMap = ue() + 1;
            int frameMbsOnly = u(1);
            if (frameMbsOnly == 0) u(1);
            u(1);                                     // direct_8x8_inference
            int w = wMbs * 16, h = (2 - frameMbsOnly) * hMap * 16;
            if (u(1) == 1) {                          // cropping
                int l = ue(), r = ue(), t = ue(), bo = ue();
                int cx = chroma == 0 ? 1 : (chroma == 3 ? 1 : 2);
                int cy = (chroma == 1 ? 2 : 1) * (2 - frameMbsOnly);
                w -= cx * (l + r);
                h -= cy * (t + bo);
            }
            return w > 0 && h > 0 ? new int[]{w, h} : null;
        }
    }
}
