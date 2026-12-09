package com.fivecord.util;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.provider.MediaStore;
import android.provider.OpenableColumns;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

/**
 * Turns a picked image into upload-ready bytes without blowing the S4's heap:
 * big photos are downsampled to at most {@link #MAX_EDGE}px, EXIF rotation is
 * applied, and JPEG is re-encoded at quality 85. Small images and GIFs are
 * uploaded as-is (GIFs stay animated). Call off the main thread.
 */
public final class ImagePrep {
    /** Discord's upload limit for accounts without Nitro. */
    public static final long MAX_UPLOAD = 10L * 1024 * 1024;
    /** Reading more than this from the picker is refused (protects memory). */
    private static final long MAX_SOURCE = 64L * 1024 * 1024;
    public static final int MAX_EDGE = 2048;
    private static final long REENCODE_ABOVE = 3L * 1024 * 1024;

    public static final class Result {
        public byte[] data;
        public String fileName;
        /** Alt text (Discord's attachment description), or null. */
        public String description;
        public String mime;
        public int width, height;
        public boolean resized;
        public Bitmap thumb;
        /** Set instead of {@link #data} for non-image files: streamed from disk when sending. */
        public File file;

        public long length() { return data != null ? data.length : file != null ? file.length() : 0; }
        public boolean isImage() { return thumb != null || (mime != null && mime.startsWith("image/")); }
        /** Deletes the on-disk copy, if any. */
        public void discard() {
            //noinspection ResultOfMethodCallIgnored
            if (file != null) file.delete();
        }
    }

    private ImagePrep() {}

    /**
     * Any picked file: images go through {@link #prepare}; everything else is copied
     * as-is to the cache, refusing files over {@code limit} bytes.
     */
    public static Result prepareAny(Context ctx, Uri uri, long limit) throws IOException {
        ContentResolver cr = ctx.getContentResolver();
        String mime = cr.getType(uri);
        String raw = rawName(cr, uri);
        if (mime == null && raw != null) mime = mimeFromName(raw);
        boolean image = mime != null && mime.startsWith("image/") && !mime.contains("svg");
        if (image) {
            try {
                Result r = prepare(ctx, uri);
                if (r.length() <= limit) return r;
            } catch (OutOfMemoryError ignored) {
                // fall through: send the original if it fits
            }
        }
        File dir = new File(ctx.getCacheDir(), "upload");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        File f = File.createTempFile("file", ".bin", dir);
        long size;
        try {
            size = copy(cr, uri, f, limit);
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            throw e;
        }
        Result r = new Result();
        r.file = f;
        r.fileName = safeName(raw != null ? raw : "file");
        r.mime = mime != null ? mime : "application/octet-stream";
        if (size == 0) { r.discard(); throw new IOException("This file is empty"); }
        return r;
    }

    public static Result prepare(Context ctx, Uri uri) throws IOException {
        ContentResolver cr = ctx.getContentResolver();
        String name = displayName(cr, uri);
        String mime = cr.getType(uri);
        if (mime == null) mime = guessMime(name);

        // Copy to a private temp file: lets us read EXIF (Android 5 only reads EXIF from paths)
        // and decode twice without holding the whole original in memory.
        File dir = new File(ctx.getCacheDir(), "upload");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        File src = File.createTempFile("source", ".img", dir);
        long size;
        try {
            size = copy(cr, uri, src, MAX_SOURCE);
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            src.delete();
            throw e;
        }
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(src.getPath(), bounds);
            Result r = new Result();
            r.fileName = name;
            r.mime = mime;
            if (bounds.outWidth <= 0) {
                // Not decodable here (e.g. HEIC): send unchanged if it fits.
                if (size > MAX_UPLOAD) throw new IOException("File is larger than 10 MB");
                r.data = readAll(src);
                return r;
            }
            int orientation = rotation(cr, uri, src, mime);
            boolean gif = "image/gif".equals(mime);
            int longEdge = Math.max(bounds.outWidth, bounds.outHeight);
            boolean needResize = longEdge > MAX_EDGE || size > REENCODE_ABOVE;
            if (gif || (!needResize && orientation == 0)) {
                if (size > MAX_UPLOAD) throw new IOException(gif ? "GIF is larger than 10 MB" : "Image is larger than 10 MB");
                r.data = readAll(src);
                r.width = bounds.outWidth;
                r.height = bounds.outHeight;
                r.thumb = thumb(src.getPath(), bounds, 0);
                return r;
            }

            // Re-encode: downsample (power of two), scale to MAX_EDGE, rotate.
            int sample = 1;
            while (longEdge / (sample * 2) >= MAX_EDGE) sample *= 2;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            Bitmap bm;
            try {
                bm = BitmapFactory.decodeFile(src.getPath(), o);
            } catch (OutOfMemoryError e) {
                o.inSampleSize = sample * 2;
                bm = BitmapFactory.decodeFile(src.getPath(), o);
            }
            if (bm == null) throw new IOException("Couldn't read this image");
            float scale = Math.min(1f, MAX_EDGE / (float) Math.max(bm.getWidth(), bm.getHeight()));
            Matrix m = new Matrix();
            if (scale < 1f) m.postScale(scale, scale);
            if (orientation != 0) m.postRotate(orientation);
            if (!m.isIdentity()) {
                Bitmap t = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
                if (t != bm) bm.recycle();
                bm = t;
            }
            boolean png = "image/png".equals(mime) && bm.hasAlpha();
            ByteArrayOutputStream out = new ByteArrayOutputStream(512 * 1024);
            bm.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 85, out);
            r.data = out.toByteArray();
            r.mime = png ? "image/png" : "image/jpeg";
            r.fileName = withExtension(name, png ? "png" : "jpg");
            r.width = bm.getWidth();
            r.height = bm.getHeight();
            r.resized = true;
            int tw = 160, th = Math.max(1, 160 * r.height / Math.max(1, r.width));
            r.thumb = Bitmap.createScaledBitmap(bm, tw, th, true);
            if (r.thumb != bm) bm.recycle();
            if (r.data.length > MAX_UPLOAD) throw new IOException("Image is still larger than 10 MB after resizing");
            return r;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            src.delete();
        }
    }

    public static String humanSize(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return (b / 1024) + " KB";
        return String.format(Locale.US, "%.1f MB", b / (1024f * 1024f));
    }

    private static Bitmap thumb(String path, BitmapFactory.Options bounds, int rotation) {
        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 160) sample *= 2;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        o.inPreferredConfig = Bitmap.Config.RGB_565;
        try { return BitmapFactory.decodeFile(path, o); } catch (OutOfMemoryError e) { return null; }
    }

    private static long copy(ContentResolver cr, Uri uri, File dst, long limit) throws IOException {
        InputStream in = cr.openInputStream(uri);
        if (in == null) throw new IOException("Couldn't open the file");
        OutputStream out = new FileOutputStream(dst);
        long total = 0;
        try {
            byte[] buf = new byte[32 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > limit) throw new IOException("File is larger than " + humanSize(limit));
                out.write(buf, 0, n);
            }
        } finally {
            in.close();
            out.close();
        }
        return total;
    }

    private static byte[] readAll(File f) throws IOException {
        byte[] b = new byte[(int) f.length()];
        FileInputStream in = new FileInputStream(f);
        try {
            int off = 0, n;
            while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
        } finally {
            in.close();
        }
        return b;
    }

    /** Clockwise rotation in degrees from EXIF, or MediaStore's orientation column. */
    private static int rotation(ContentResolver cr, Uri uri, File src, String mime) {
        if ("image/jpeg".equals(mime) || mime == null) {
            try {
                int o = new ExifInterface(src.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                if (o == ExifInterface.ORIENTATION_ROTATE_90) return 90;
                if (o == ExifInterface.ORIENTATION_ROTATE_180) return 180;
                if (o == ExifInterface.ORIENTATION_ROTATE_270) return 270;
                if (o != ExifInterface.ORIENTATION_UNDEFINED && o != ExifInterface.ORIENTATION_NORMAL) return 0;
            } catch (Exception ignored) {}
        }
        if ("content".equals(uri.getScheme())) {
            Cursor c = null;
            try {
                c = cr.query(uri, new String[]{MediaStore.Images.ImageColumns.ORIENTATION}, null, null, null);
                if (c != null && c.moveToFirst() && !c.isNull(0)) return ((c.getInt(0) % 360) + 360) % 360;
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.close();
            }
        }
        return 0;
    }

    private static String displayName(ContentResolver cr, Uri uri) {
        String name = rawName(cr, uri);
        if (name == null || name.length() == 0) name = "image";
        name = safeName(name);
        if (name.indexOf('.') < 0) name += ".jpg";
        return name;
    }

    private static String safeName(String name) {
        name = name.replaceAll("[\\\\/:*?\"<>|\\s]+", "_");
        return name.length() > 0 ? name : "file";
    }

    private static String rawName(ContentResolver cr, Uri uri) {
        String name = null;
        if ("content".equals(uri.getScheme())) {
            Cursor c = null;
            try {
                c = cr.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
                if (c != null && c.moveToFirst() && !c.isNull(0)) name = c.getString(0);
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.close();
            }
        }
        if (name == null) name = uri.getLastPathSegment();
        return name;
    }

    private static String mimeFromName(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0) return null;
        return android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    private static String withExtension(String name, String ext) {
        int dot = name.lastIndexOf('.');
        return (dot > 0 ? name.substring(0, dot) : name) + "." + ext;
    }

    private static String guessMime(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".webp")) return "image/webp";
        return "image/jpeg";
    }
}
