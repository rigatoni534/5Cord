package com.fivecord;

import android.content.Context;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Last-known servers, channels, DMs and the latest messages of recently opened channels,
 * gzipped in the app's private cache (per account), so 5Cord opens instantly and still
 * shows something without a connection. Nothing here is sent anywhere.
 */
public final class OfflineCache {
    private static final String TAG = "12Cord/Offline";
    private static final Charset UTF8 = Charset.forName("UTF-8");
    /** Channels whose latest messages are kept. */
    private static final int MAX_CHANNELS = 60;

    private final File root;
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    OfflineCache(Context ctx) { root = new File(ctx.getCacheDir(), "offline"); }

    private File dir(String account) { return new File(root, account.replaceAll("[^0-9]", "")); }

    /** json is serialised on the cache thread (READY can be big). */
    public void saveReady(final String account, final Object json) {
        io.execute(new Runnable() { @Override public void run() { write(new File(dir(account), "ready.json.gz"), json.toString()); } });
    }

    /** Blocking read: call off the main thread. */
    public String loadReady(String account) { return read(new File(dir(account), "ready.json.gz")); }

    public void saveMessages(final String account, final String channelId, final String json) {
        if (account == null) return;
        io.execute(new Runnable() { @Override public void run() {
            File d = new File(dir(account), "messages");
            write(new File(d, channelId.replaceAll("[^0-9]", "") + ".json.gz"), json);
            prune(d);
        }});
    }

    public interface Loaded { void onLoaded(String json); }

    /** Reads on the cache thread, answers on the main thread (null if nothing saved). */
    public void loadMessages(final String account, final String channelId, final android.os.Handler main, final Loaded cb) {
        if (account == null) { cb.onLoaded(null); return; }
        io.execute(new Runnable() { @Override public void run() {
            final String s = read(new File(new File(dir(account), "messages"), channelId.replaceAll("[^0-9]", "") + ".json.gz"));
            main.post(new Runnable() { @Override public void run() { cb.onLoaded(s); } });
        }});
    }

    /** Remove everything saved for one account (logout / account removed). */
    public void delete(final String account) {
        if (account == null) return;
        io.execute(new Runnable() { @Override public void run() { deleteTree(dir(account)); } });
    }

    private static void prune(File d) {
        File[] fs = d.listFiles();
        if (fs == null || fs.length <= MAX_CHANNELS) return;
        Arrays.sort(fs, new Comparator<File>() {
            @Override public int compare(File a, File b) { return Long.compare(b.lastModified(), a.lastModified()); }
        });
        for (int i = MAX_CHANNELS; i < fs.length; i++) //noinspection ResultOfMethodCallIgnored
            fs[i].delete();
    }

    private static void write(File f, String s) {
        File tmp = new File(f.getPath() + ".tmp");
        try {
            //noinspection ResultOfMethodCallIgnored
            f.getParentFile().mkdirs();
            OutputStream o = new GZIPOutputStream(new FileOutputStream(tmp), 16 * 1024);
            try { o.write(s.getBytes(UTF8)); } finally { o.close(); }
            if (!tmp.renameTo(f)) Log.w(TAG, "rename failed: " + f);
        } catch (Exception e) {
            Log.w(TAG, "write " + f.getName() + ": " + e);
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    private static String read(File f) {
        if (!f.isFile()) return null;
        try {
            InputStream in = new GZIPInputStream(new FileInputStream(f), 16 * 1024);
            try {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[16 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                return new String(bo.toByteArray(), UTF8);
            } finally { in.close(); }
        } catch (Exception e) {
            Log.w(TAG, "read " + f.getName() + ": " + e);
            return null;
        }
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
