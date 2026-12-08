package com.fivecord.util.anim;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;

/**
 * Animated PNG (APNG stickers). Android 5 only shows the first frame, so each frame is
 * rebuilt as a small stand-alone PNG (IHDR with the frame size + its fdAT data as IDAT),
 * decoded when it is needed and composed with the APNG dispose/blend rules. Only the
 * compressed frames are kept in memory.
 */
public final class ApngFrames implements AnimDrawable.Frames {
    private static final byte[] SIG = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};

    static final class Frame {
        int w, h, x, y, dispose, blend;
        long delay, at; // ms; start time within the loop
        byte[] png;
    }

    /** Shared, immutable part (one per file). */
    public static final class Data {
        int width, height;
        long duration;
        final List<Frame> frames = new ArrayList<>();
    }

    private final Data d;
    private Bitmap canvasBmp, saved;
    private Canvas cc;
    private int composed = -1; // index of the last frame drawn into canvasBmp
    private final Paint src = new Paint();
    private final Paint clear = new Paint();

    public ApngFrames(Data data) {
        d = data;
        src.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC));
        clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
    }

    /** True if this PNG has an animation control chunk before its image data. */
    public static boolean isApng(byte[] b) {
        if (b.length < 8) return false;
        for (int i = 0; i < 8; i++) if (b[i] != SIG[i]) return false;
        int p = 8;
        while (p + 8 <= b.length) {
            int len = int32(b, p);
            String type = new String(b, p + 4, 4);
            if (type.equals("acTL")) return true;
            if (type.equals("IDAT") || len < 0) return false;
            p += 12 + len;
        }
        return false;
    }

    public static Data parse(byte[] b) {
        if (!isApng(b)) return null;
        Data out = new Data();
        byte[] ihdr = null;
        List<byte[]> shared = new ArrayList<>(); // PLTE, tRNS, gAMA… copied into every frame
        Frame cur = null;
        ByteArrayOutputStream idat = null;
        boolean seenIdat = false;
        int p = 8;
        while (p + 12 <= b.length) {
            int len = int32(b, p);
            if (len < 0 || p + 12 + len > b.length) break;
            String type = new String(b, p + 4, 4);
            int dp = p + 8;
            switch (type) {
                case "IHDR": ihdr = slice(b, dp, len); out.width = int32(b, dp); out.height = int32(b, dp + 4); break;
                case "fcTL": {
                    if (cur != null) finish(out, cur, ihdr, shared, idat);
                    cur = new Frame();
                    cur.w = int32(b, dp + 4); cur.h = int32(b, dp + 8);
                    cur.x = int32(b, dp + 12); cur.y = int32(b, dp + 16);
                    int num = ((b[dp + 20] & 0xff) << 8) | (b[dp + 21] & 0xff);
                    int den = ((b[dp + 22] & 0xff) << 8) | (b[dp + 23] & 0xff);
                    if (den == 0) den = 100;
                    cur.delay = Math.max(20, num * 1000L / den);
                    cur.dispose = b[dp + 24];
                    cur.blend = b[dp + 25];
                    idat = new ByteArrayOutputStream();
                    break;
                }
                case "IDAT":
                    seenIdat = true;
                    if (cur != null && idat != null) idat.write(b, dp, len); // default image is frame 0
                    break;
                case "fdAT":
                    if (cur != null && idat != null) idat.write(b, dp + 4, len - 4);
                    break;
                case "IEND": break;
                case "acTL": break;
                default:
                    if (!seenIdat && cur == null && Character.isLowerCase(type.charAt(0)) || type.equals("PLTE")) {
                        shared.add(slice(b, p + 4, len + 4)); // type + data
                    }
            }
            p += 12 + len;
        }
        if (cur != null) finish(out, cur, ihdr, shared, idat);
        if (out.frames.isEmpty() || ihdr == null) return null;
        long t = 0;
        for (Frame f : out.frames) { f.at = t; t += f.delay; }
        out.duration = out.frames.size() > 1 ? t : 0;
        return out;
    }

    private static void finish(Data out, Frame f, byte[] ihdr, List<byte[]> shared, ByteArrayOutputStream idat) {
        if (idat == null || idat.size() == 0 || ihdr == null) return;
        try {
            ByteArrayOutputStream png = new ByteArrayOutputStream(idat.size() + 200);
            png.write(SIG);
            byte[] h = ihdr.clone();
            put32(h, 0, f.w);
            put32(h, 4, f.h);
            chunk(png, "IHDR", h);
            for (byte[] s : shared) {
                byte[] data = slice(s, 4, s.length - 4);
                chunk(png, new String(s, 0, 4), data);
            }
            chunk(png, "IDAT", idat.toByteArray());
            chunk(png, "IEND", new byte[0]);
            f.png = png.toByteArray();
            out.frames.add(f);
        } catch (Exception ignored) {}
    }

    private static void chunk(ByteArrayOutputStream o, String type, byte[] data) throws java.io.IOException {
        byte[] len = new byte[4];
        put32(len, 0, data.length);
        o.write(len);
        byte[] t = type.getBytes("ISO-8859-1");
        o.write(t);
        o.write(data);
        CRC32 crc = new CRC32();
        crc.update(t);
        crc.update(data);
        byte[] c = new byte[4];
        put32(c, 0, (int) crc.getValue());
        o.write(c);
    }

    private static int int32(byte[] b, int p) {
        return ((b[p] & 0xff) << 24) | ((b[p + 1] & 0xff) << 16) | ((b[p + 2] & 0xff) << 8) | (b[p + 3] & 0xff);
    }

    private static void put32(byte[] b, int p, int v) {
        b[p] = (byte) (v >>> 24); b[p + 1] = (byte) (v >>> 16); b[p + 2] = (byte) (v >>> 8); b[p + 3] = (byte) v;
    }

    private static byte[] slice(byte[] b, int off, int len) {
        byte[] o = new byte[len];
        System.arraycopy(b, off, o, 0, len);
        return o;
    }

    @Override public int width() { return d.width; }
    @Override public int height() { return d.height; }
    @Override public long duration() { return d.duration; }

    private int frameAt(long t) {
        int i = 0;
        while (i + 1 < d.frames.size() && d.frames.get(i + 1).at <= t) i++;
        return i;
    }

    @Override public long nextDelay(long t) {
        Frame f = d.frames.get(frameAt(t));
        return Math.max(16, f.at + f.delay - t);
    }

    @Override public void render(Canvas c, long t) {
        if (canvasBmp == null) {
            canvasBmp = Bitmap.createBitmap(d.width, d.height, Bitmap.Config.ARGB_8888);
            cc = new Canvas(canvasBmp);
        }
        int want = frameAt(t);
        if (want < composed) { canvasBmp.eraseColor(0); composed = -1; }
        while (composed < want) {
            if (composed >= 0) dispose(d.frames.get(composed));
            composed++;
            drawFrame(d.frames.get(composed));
        }
        c.drawBitmap(canvasBmp, 0, 0, null);
    }

    private void dispose(Frame f) {
        if (f.dispose == 1) cc.drawRect(f.x, f.y, f.x + f.w, f.y + f.h, clear);
        else if (f.dispose == 2 && saved != null) cc.drawBitmap(saved, 0, 0, src);
    }

    private void drawFrame(Frame f) {
        if (f.dispose == 2) {
            if (saved == null) saved = Bitmap.createBitmap(d.width, d.height, Bitmap.Config.ARGB_8888);
            new Canvas(saved).drawBitmap(canvasBmp, 0, 0, src);
        }
        Bitmap fb = BitmapFactory.decodeByteArray(f.png, 0, f.png.length);
        if (fb == null) return;
        Rect dst = new Rect(f.x, f.y, f.x + f.w, f.y + f.h);
        cc.drawBitmap(fb, null, dst, f.blend == 0 ? src : null);
        fb.recycle();
    }
}
