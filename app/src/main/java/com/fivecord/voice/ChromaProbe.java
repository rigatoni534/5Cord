package com.fivecord.voice;

import android.content.SharedPreferences;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Build;
import android.util.Log;

import com.fivecord.App;

import java.nio.ByteBuffer;

/**
 * Which way round does this phone's H.264 encoder read the colour (chroma) samples?
 *
 * Android says COLOR_FormatYUV420SemiPlanar means U then V (NV12), but some encoders (Samsung's
 * among them) read V then U, which turns faces blue. There is no flag that tells, so we ask the
 * encoder itself: encode a plain red picture, decode it with Android's own software decoder and see
 * whether it came back red or blue. Done once per encoder and size, then remembered.
 */
final class ChromaProbe {
    private static final String TAG = "12Cord/ChromaProbe";
    // A strong red in BT.601 limited range: Y 81, U (Cb) 90, V (Cr) 240.
    private static final int Y = 81, CB = 90, CR = 240;

    /** For tests: the last result, "swapped", "normal" or "unknown". */
    static volatile String last;

    private ChromaProbe() {}

    /** True if U and V must be fed the other way round; false if as documented. */
    static boolean swapped(String encoder, int colorFormat, int w, int h) {
        String key = "chroma/" + encoder + "/" + colorFormat + "/" + w + "x" + h + "/" + Build.VERSION.INCREMENTAL;
        SharedPreferences sp = App.get().getSharedPreferences("video", 0);
        int known = sp.getInt(key, -1);
        if (known >= 0) { last = known == 1 ? "swapped" : "normal"; return known == 1; }
        Boolean r = null;
        try { r = probe(encoder, colorFormat, w, h); }
        catch (Throwable t) { Log.w(TAG, "probe failed", t); }
        last = r == null ? "unknown" : r ? "swapped" : "normal";
        Log.i(TAG, encoder + " color " + colorFormat + " " + w + "x" + h + ": " + last);
        if (r != null) sp.edit().putInt(key, r ? 1 : 0).apply();
        return r != null && r;
    }

    private static Boolean probe(String encName, int colorFormat, int w, int h) throws Exception {
        MediaCodec enc = null, dec = null;
        try {
            enc = MediaCodec.createByCodecName(encName);
            MediaFormat f = MediaFormat.createVideoFormat("video/avc", w, h);
            f.setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat);
            f.setInteger(MediaFormat.KEY_BIT_RATE, 1_000_000);
            f.setInteger(MediaFormat.KEY_FRAME_RATE, 20);
            f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
            enc.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            enc.start();
            dec = MediaCodec.createByCodecName("OMX.google.h264.decoder");
            dec.configure(MediaFormat.createVideoFormat("video/avc", w, h), null, null, 0);
            dec.start();

            int ySize = w * h, q = ySize / 4;
            byte[] frame = new byte[ySize * 3 / 2];
            java.util.Arrays.fill(frame, 0, ySize, (byte) Y);
            if (colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) {
                for (int i = ySize; i + 1 < frame.length; i += 2) { frame[i] = (byte) CB; frame[i + 1] = (byte) CR; }
            } else {
                java.util.Arrays.fill(frame, ySize, ySize + q, (byte) CB);
                java.util.Arrays.fill(frame, ySize + q, frame.length, (byte) CR);
            }

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            MediaFormat outFormat = null;
            long deadline = System.currentTimeMillis() + 4000;
            int fed = 0;
            while (System.currentTimeMillis() < deadline) {
                if (fed < 30) {
                    int in = enc.dequeueInputBuffer(10_000);
                    if (in >= 0) {
                        ByteBuffer b = enc.getInputBuffers()[in];
                        b.clear();
                        int n = Math.min(frame.length, b.remaining());
                        b.put(frame, 0, n);
                        enc.queueInputBuffer(in, 0, n, fed * 50_000L, 0);
                        fed++;
                    }
                }
                int out = enc.dequeueOutputBuffer(info, 10_000);
                if (out >= 0) {
                    ByteBuffer ob = enc.getOutputBuffers()[out];
                    byte[] data = new byte[info.size];
                    ob.position(info.offset);
                    ob.get(data);
                    int flags = info.flags;
                    long pts = info.presentationTimeUs;
                    enc.releaseOutputBuffer(out, false);
                    int di = dec.dequeueInputBuffer(50_000);
                    if (di >= 0) {
                        ByteBuffer db = dec.getInputBuffers()[di];
                        db.clear();
                        db.put(data);
                        dec.queueInputBuffer(di, 0, data.length, pts,
                                (flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0 ? MediaCodec.BUFFER_FLAG_CODEC_CONFIG : 0);
                    }
                }
                int dout = dec.dequeueOutputBuffer(info, 10_000);
                if (dout == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { outFormat = dec.getOutputFormat(); continue; }
                if (dout >= 0) {
                    if (outFormat == null) outFormat = dec.getOutputFormat();
                    ByteBuffer pic = dec.getOutputBuffers()[dout];
                    Boolean r = info.size > 0 ? judge(pic, info.offset, outFormat, w, h) : null;
                    dec.releaseOutputBuffer(dout, false);
                    if (r != null) return r;
                }
            }
            return null;
        } finally {
            if (enc != null) { try { enc.stop(); } catch (Exception ignored) {} enc.release(); }
            if (dec != null) { try { dec.stop(); } catch (Exception ignored) {} dec.release(); }
        }
    }

    /** Average the colour in the middle of the decoded picture: red (as sent) or blue (swapped)? */
    private static Boolean judge(ByteBuffer pic, int off, MediaFormat fmt, int w, int h) {
        int cf = fmt.containsKey(MediaFormat.KEY_COLOR_FORMAT) ? fmt.getInteger(MediaFormat.KEY_COLOR_FORMAT)
                : MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar;
        int stride = fmt.containsKey("stride") ? fmt.getInteger("stride") : fmt.getInteger(MediaFormat.KEY_WIDTH);
        int slice = fmt.containsKey("slice-height") ? fmt.getInteger("slice-height") : fmt.getInteger(MediaFormat.KEY_HEIGHT);
        if (stride <= 0) stride = w;
        if (slice <= 0) slice = h;
        long cb = 0, cr = 0;
        int n = 0;
        int cx = w / 4, cy = h / 4;                          // chroma coordinates of the centre
        for (int y = cy - 4; y < cy + 4; y++) {
            for (int x = cx - 4; x < cx + 4; x++) {
                int u, v;
                if (cf == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) {
                    int p = off + stride * slice + y * stride + 2 * x;
                    u = pic.get(p) & 0xFF;
                    v = pic.get(p + 1) & 0xFF;
                } else if (cf == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar) {
                    int cs = stride / 2;
                    int ub = off + stride * slice, vb = ub + cs * (slice / 2);
                    u = pic.get(ub + y * cs + x) & 0xFF;
                    v = pic.get(vb + y * cs + x) & 0xFF;
                } else {
                    return null;                             // a vendor layout we can't read
                }
                cb += u;
                cr += v;
                n++;
            }
        }
        cb /= n;
        cr /= n;
        Log.i(TAG, "decoded centre Cb " + cb + " Cr " + cr + " (sent " + CB + "/" + CR + ")");
        if (Math.abs(cr - cb) < 60) return null;
        return cb > cr;
    }
}
