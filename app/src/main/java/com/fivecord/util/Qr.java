package com.fivecord.util;

import android.graphics.Bitmap;

import io.nayuki.qrcodegen.QrCode;

/** A QR code picture: dark modules on white with a quiet zone, so any phone camera reads it. */
public final class Qr {
    private Qr() {}

    public static Bitmap bitmap(String text, int sizePx) {
        QrCode q = QrCode.encodeText(text, QrCode.Ecc.MEDIUM);
        int quiet = 4, n = q.size + quiet * 2;
        int scale = Math.max(1, sizePx / n);
        int px = n * scale;
        int[] pixels = new int[px * px];
        for (int y = 0; y < px; y++) {
            int my = y / scale - quiet;
            for (int x = 0; x < px; x++) {
                int mx = x / scale - quiet;
                boolean dark = mx >= 0 && my >= 0 && mx < q.size && my < q.size && q.getModule(mx, my);
                pixels[y * px + x] = dark ? 0xFF000000 : 0xFFFFFFFF;
            }
        }
        return Bitmap.createBitmap(pixels, px, px, Bitmap.Config.RGB_565);
    }
}
