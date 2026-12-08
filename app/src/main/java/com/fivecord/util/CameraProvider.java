package com.fivecord.util;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Hands the camera app a writable content:// URI for one photo in our private cache,
 * so "Take photo" works without storage permissions.
 */
public final class CameraProvider extends ContentProvider {
    public static File dir(Context ctx) {
        File d = new File(ctx.getCacheDir(), "camera");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    /** A fresh, empty file and the URI the camera app should write it through. */
    public static Uri newPhoto(Context ctx) {
        String name = "photo_" + System.currentTimeMillis() + ".jpg";
        return Uri.parse("content://" + ctx.getPackageName() + ".camera/" + name);
    }

    public static File file(Context ctx, Uri uri) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (name == null || !name.matches("(photo_\\d+\\.jpg|5cord_\\d+\\.png)")) throw new FileNotFoundException();
        return new File(dir(ctx), name);
    }

    @Override public boolean onCreate() { return true; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = file(getContext(), uri);
        int m = mode.contains("w")
                ? ParcelFileDescriptor.MODE_READ_WRITE | ParcelFileDescriptor.MODE_CREATE
                        | (mode.contains("t") || "w".equals(mode) ? ParcelFileDescriptor.MODE_TRUNCATE : 0)
                : ParcelFileDescriptor.MODE_READ_ONLY;
        return ParcelFileDescriptor.open(f, m);
    }

    @Override public String getType(Uri uri) {
        String n = uri.getLastPathSegment();
        return n != null && n.endsWith(".png") ? "image/png" : "image/jpeg";
    }

    /** A screenshot file in the same private folder, shared through this provider. */
    public static Uri shotUri(Context ctx, String name) {
        return Uri.parse("content://" + ctx.getPackageName() + ".camera/" + name);
    }

    @Override public Cursor query(Uri uri, String[] p, String s, String[] a, String o) {
        MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        try {
            File f = file(getContext(), uri);
            c.addRow(new Object[]{f.getName(), f.length()});
        } catch (FileNotFoundException ignored) {}
        return c;
    }

    @Override public Uri insert(Uri uri, ContentValues v) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
