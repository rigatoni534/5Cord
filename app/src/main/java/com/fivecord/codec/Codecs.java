package com.fivecord.codec;

import android.content.Context;
import android.os.Build;

import com.fivecord.net.Http;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import okhttp3.Request;
import okhttp3.Response;

/**
 * The optional codec pack: FFmpeg's decoders + dav1d built as one library (source and build script
 * in /codecs of the 5Cord repo), downloaded from the download page on request. The pack's SHA-256
 * is pinned here, so it is trusted exactly as much as this APK: anything else is refused.
 */
public final class Codecs {
    public static final String BASE = "https://rigatoni534.github.io/5Cord/assets/codecs/";
    /** 64-bit ARM phones (12Cord runs 64-bit there) get their own build of the pack. */
    static final boolean ARM64 = android.os.Process.is64Bit();
    public static final String PACK = ARM64 ? "fivecodec-1-arm64-v8a.zip" : "fivecodec-1-armeabi-v7a.zip";
    static final String ZIP_SHA256 = ARM64 ? "657e44b75c504fc504800a058551fb65be27895b0cf6f4e27473c6bd40f3cd53"
            : "a305f8052c04e742cac411c81713b33267c0bf29a964feb0ddda184e17306dfc";
    static final String SO_SHA256 = ARM64 ? "b170d34531830f6e12db7edf1a0264331bb93c39eecfbb38b0f49f0ca76ec399"
            : "9fc6f8e4cc60d5cf245481e2eee77af6c126cc6f8f1d7affd2d66eca3b671ec2";
    public static final long PACK_SIZE = ARM64 ? 2464467 : 2361395;
    static final String LIB = "libfivecodec.so";
    /** What the pack plays (for the settings screen). */
    public static final String CODECS = "HEVC/H.265, AV1, VP9, H.264 (all profiles, 10-bit), MPEG-4/DivX/Xvid, MPEG-2, ProRes, Theora, WMV/VC-1"
            + " · AAC, AC-3/E-AC-3, Opus, Vorbis, FLAC, ALAC, MP3, WMA, AMR"
            + " · MKV, MP4/MOV, WebM, AVI, FLV, MPEG-TS, OGG";

    /** Test hook: where the pack is downloaded from. */
    public static String testBase;

    public interface Progress { void onProgress(long done, long total); }

    private static boolean loaded;
    private static String loadError;

    private Codecs() {}

    /** The pack is built for ARM: 32-bit (armeabi-v7a) and 64-bit (arm64-v8a). */
    public static boolean supported() {
        String want = ARM64 ? "arm64-v8a" : "armeabi-v7a";
        for (String a : Build.SUPPORTED_ABIS) if (want.equals(a)) return true;
        return false;
    }

    static File dir(Context c) { return new File(c.getFilesDir(), "codecs"); }
    static File lib(Context c) { return new File(dir(c), LIB); }

    public static boolean installed(Context c) { return lib(c).isFile(); }

    public static synchronized boolean isLoaded() { return loaded; }
    public static synchronized String loadError() { return loadError; }

    /** Size on disk, 0 if not installed. */
    public static long installedSize(Context c) { File f = lib(c); return f.isFile() ? f.length() : 0; }

    /** Loads the installed pack (checking its hash first). Safe to call again; slow the first time. */
    public static synchronized boolean load(Context c) {
        if (loaded) return true;
        File f = lib(c);
        if (!f.isFile()) { loadError = "not installed"; return false; }
        try {
            if (!SO_SHA256.equals(sha256(f))) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
                loadError = "the installed codec pack was damaged and has been removed";
                return false;
            }
            System.load(f.getAbsolutePath());
            NativePlayer.nVersion();
            loaded = true;
            loadError = null;
            return true;
        } catch (Throwable t) {
            loadError = t.getMessage() != null ? t.getMessage() : t.toString();
            return false;
        }
    }

    /** FFmpeg/dav1d versions of the loaded pack, or null. */
    public static synchronized String version() {
        if (!loaded) return null;
        try { return NativePlayer.nVersion(); } catch (Throwable t) { return null; }
    }

    /** Downloads, checks and installs the pack. Blocking; call off the main thread. */
    public static void download(Context c, Progress p) throws IOException {
        if (!supported()) throw new IOException("This phone's processor isn't supported by the codec pack.");
        String url = (testBase != null ? testBase : BASE) + PACK;
        File tmpDir = new File(c.getCacheDir(), "codecs");
        //noinspection ResultOfMethodCallIgnored
        tmpDir.mkdirs();
        File zip = new File(tmpDir, PACK + ".part");
        try {
            Response r = Http.client(c).newCall(new Request.Builder().url(url).build()).execute();
            try {
                if (!r.isSuccessful() || r.body() == null) throw new IOException("The download page returned HTTP " + r.code());
                long total = r.body().contentLength();
                if (total <= 0) total = PACK_SIZE;
                if (total > PACK_SIZE * 2) throw new IOException("Unexpected download size");
                InputStream in = r.body().byteStream();
                OutputStream out = new FileOutputStream(zip);
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                try {
                    byte[] buf = new byte[32768];
                    long done = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        md.update(buf, 0, n);
                        done += n;
                        if (done > PACK_SIZE * 2) throw new IOException("Unexpected download size");
                        if (p != null) p.onProgress(done, total);
                        if (Thread.currentThread().isInterrupted()) throw new IOException("Cancelled");
                    }
                } finally {
                    out.close();
                }
                if (!ZIP_SHA256.equals(hex(md.digest())))
                    throw new IOException("The downloaded codec pack didn't match this version of 12Cord, so it wasn't installed.");
            } finally {
                r.close();
            }
            File d = dir(c);
            //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
            File part = new File(d, LIB + ".part");
            ZipInputStream zin = new ZipInputStream(new FileInputStream(zip));
            boolean found = false;
            try {
                ZipEntry e;
                while ((e = zin.getNextEntry()) != null) {
                    if (!LIB.equals(e.getName())) continue;
                    OutputStream out = new FileOutputStream(part);
                    try {
                        byte[] buf = new byte[32768];
                        int n;
                        long total = 0;
                        while ((n = zin.read(buf)) > 0) {
                            total += n;
                            if (total > 32L << 20) throw new IOException("Unexpected pack contents");
                            out.write(buf, 0, n);
                        }
                    } finally {
                        out.close();
                    }
                    found = true;
                    break;
                }
            } finally {
                zin.close();
            }
            if (!found) throw new IOException("Unexpected pack contents");
            if (!SO_SHA256.equals(sha256(part))) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                throw new IOException("The codec pack's contents didn't match, so it wasn't installed.");
            }
            File f = lib(c);
            if (!part.renameTo(f)) throw new IOException("Couldn't save the codec pack");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e.toString());
        } finally {
            //noinspection ResultOfMethodCallIgnored
            zip.delete();
        }
    }

    /** Deletes the pack. A loaded pack stays usable until 5Cord restarts. */
    public static void remove(Context c) {
        File[] fs = dir(c).listFiles();
        if (fs != null) for (File f : fs) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }

    static String sha256(File f) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            InputStream in = new FileInputStream(f);
            try {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            } finally {
                in.close();
            }
            return hex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e.toString());
        }
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        return sb.toString();
    }
}
