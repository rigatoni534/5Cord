package com.fivecord.update;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/** Serves the downloaded update APK to the system installer on Android 7+ (content:// URIs). */
public final class ApkProvider extends ContentProvider {
    public static final String PATH = "update.apk", OTHER = "12Cord.apk";

    public static Uri uri(android.content.Context ctx) {
        return Uri.parse("content://" + ctx.getPackageName() + ".apk/" + PATH);
    }

    public static Uri otherUri(android.content.Context ctx) {
        return Uri.parse("content://" + ctx.getPackageName() + ".apk/" + OTHER);
    }

    private File file(Uri uri) {
        return OTHER.equals(uri.getLastPathSegment()) ? Get12Cord.apkFile(getContext()) : Updater.apkFile(getContext());
    }

    @Override public boolean onCreate() { return true; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!PATH.equals(uri.getLastPathSegment()) && !OTHER.equals(uri.getLastPathSegment())) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public String getType(Uri uri) { return "application/vnd.android.package-archive"; }

    @Override public Cursor query(Uri uri, String[] p, String s, String[] a, String o) {
        MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        c.addRow(new Object[]{OTHER.equals(uri.getLastPathSegment()) ? "12Cord.apk" : "5cord-update.apk", file(uri).length()});
        return c;
    }

    @Override public Uri insert(Uri uri, ContentValues v) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
