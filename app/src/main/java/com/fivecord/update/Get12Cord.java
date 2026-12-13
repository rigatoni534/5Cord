package com.fivecord.update;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.net.Http;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.security.MessageDigest;

import okhttp3.Request;
import okhttp3.Response;

/**
 * 5Cord X is the last 5Cord with new features. On Android 12 and later it points people to
 * 12Cord (the Material You rewrite): downloads it from the download page (same checks as our
 * own updates: checksum, package name, signing key), and can move the saved accounts over.
 *
 * Accounts only go to the official 12Cord: the installed APK's SHA-256 has to match the one
 * the download page publishes, and they go by an explicit intent to its import screen.
 */
public final class Get12Cord {
    private Get12Cord() {}

    public static final String PACKAGE = "com.twelvecord";
    public static final String PAGE = "https://rigatoni534.github.io/5Cord/12cord/";
    /** Tests point this at the mock server. */
    public static volatile String updateUrl = PAGE + "update.json";
    static final String IMPORT_ACTIVITY = "com.fivecord.ui.ImportActivity";
    private static final long PROMPT_EVERY_MS = 3L * 24 * 60 * 60 * 1000;

    /** Tests: pretend to be on this Android version (0 = the real one). */
    public static volatile int sdkForTests;

    public static boolean newAndroid() {
        return (sdkForTests > 0 ? sdkForTests : Build.VERSION.SDK_INT) >= 31;
    }

    public static boolean installed(Context c) {
        try { c.getPackageManager().getApplicationInfo(PACKAGE, 0); return true; }
        catch (PackageManager.NameNotFoundException e) { return false; }
    }

    static File apkFile(Context c) {
        File dir = new File(c.getCacheDir(), "update");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        return new File(dir, "12Cord.apk");
    }

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences("fivecord", Context.MODE_PRIVATE); }

    /** From the main screen: on Android 12+, suggest 12Cord (every few days, until "Don't ask again"). */
    public static void maybePrompt(Activity a) {
        if (!newAndroid()) return;
        SharedPreferences sp = sp(a);
        if (sp.getBoolean("twelve_never", false)) return;
        long now = System.currentTimeMillis();
        if (now - sp.getLong("twelve_last", 0) < PROMPT_EVERY_MS) return;
        sp.edit().putLong("twelve_last", now).apply();
        show(a, true);
    }

    public static volatile AlertDialog lastDialog;

    /** The 12Cord dialog (also from Settings → About). */
    public static void show(final Activity a, boolean withNever) {
        final boolean have = installed(a);
        final boolean accounts = App.get(a).prefs.token() != null;
        String msg = "You're on Android " + Build.VERSION.RELEASE + ". 12Cord is the new version of 5Cord, made for "
                + "Android 12 and later: Material You colors that follow your wallpaper, a modern look, and it works "
                + "the way newer Android expects (notification permission, photo picker, background limits).\n\n"
                + "5Cord X is the last 5Cord with new features. It keeps working, but new things will only come to 12Cord.\n\n"
                + (have ? (accounts ? "12Cord is installed. Move your accounts over so you don't have to log in again?"
                                    : "12Cord is installed.")
                        : "12Cord installs next to 5Cord" + (accounts ? ", and can take your accounts with it, so you don't have to log in again." : "."));
        AlertDialog.Builder b = new AlertDialog.Builder(a).setTitle("Get 12Cord").setMessage(msg);
        if (have) {
            b.setPositiveButton(accounts ? "Move accounts" : "Open 12Cord", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { if (accounts) handoff(a); else open(a); }
            });
        } else {
            b.setPositiveButton("Download 12Cord", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { download(a); }
            });
        }
        b.setNegativeButton("Not now", null);
        if (withNever) {
            b.setNeutralButton("Don't ask again", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { sp(a).edit().putBoolean("twelve_never", true).apply(); }
            });
        }
        lastDialog = b.show();
    }

    static void open(Activity a) {
        Intent i = a.getPackageManager().getLaunchIntentForPackage(PACKAGE);
        if (i == null) { Toast.makeText(a, "12Cord isn't installed.", Toast.LENGTH_LONG).show(); return; }
        a.startActivity(i);
    }

    private static JSONObject page(Context c) throws Exception {
        Response resp = Http.client(c).newCall(new Request.Builder()
                .url(updateUrl + "?t=" + System.currentTimeMillis())
                .cacheControl(okhttp3.CacheControl.FORCE_NETWORK).build()).execute();
        String body = resp.body() != null ? resp.body().string() : "";
        if (!resp.isSuccessful()) throw new Exception("The download page returned HTTP " + resp.code());
        return new JSONObject(body);
    }

    /** Download 12Cord from the download page and open the installer. */
    public static void download(final Activity a) {
        Toast.makeText(a, "Getting 12Cord…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() { @Override public void run() {
            Updater.Release r = null;
            String err = null;
            try {
                r = Updater.parsePage(page(a), updateUrl);
                r.otherPackage = PACKAGE;
                r.otherFile = apkFile(a);
                if (r.apkUrl == null) err = "The download page has no 12Cord APK yet.";
            } catch (Exception e) {
                err = "Couldn't reach the download page: " + e.getMessage();
            }
            final Updater.Release fr = r;
            final String fe = err;
            a.runOnUiThread(new Runnable() { @Override public void run() {
                if (a.isFinishing()) return;
                if (fe != null) { new AlertDialog.Builder(a).setTitle("12Cord").setMessage(fe).setPositiveButton("OK", null).show(); return; }
                Updater.download(a, fr);
            }});
        }}, "12cord-download").start();
    }

    /** Send the saved accounts to the official 12Cord's import screen. */
    public static void handoff(final Activity a) {
        new Thread(new Runnable() { @Override public void run() {
            String err = null;
            boolean outdated = false;
            try {
                String want = page(a).optString("sha256", "").toLowerCase(java.util.Locale.ROOT);
                ApplicationInfo ai = a.getPackageManager().getApplicationInfo(PACKAGE, 0);
                String have = sha256(new File(ai.sourceDir));
                if (want.isEmpty() || !want.equals(have)) outdated = true;
            } catch (PackageManager.NameNotFoundException e) {
                err = "12Cord isn't installed.";
            } catch (Exception e) {
                err = "Couldn't check 12Cord: " + e.getMessage();
            }
            final String fe = err;
            final boolean fo = outdated;
            a.runOnUiThread(new Runnable() { @Override public void run() {
                if (a.isFinishing()) return;
                if (fe != null) { Toast.makeText(a, fe, Toast.LENGTH_LONG).show(); return; }
                if (fo) {
                    new AlertDialog.Builder(a).setTitle("Update 12Cord first")
                            .setMessage("The 12Cord on this phone isn't the latest one from the download page, so 5Cord won't "
                                    + "hand it your accounts. Download the latest 12Cord, then try again.")
                            .setPositiveButton("Download", new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface d, int w) { download(a); }
                            })
                            .setNegativeButton("Cancel", null).show();
                    return;
                }
                send(a);
            }});
        }}, "12cord-handoff").start();
    }

    static void send(Activity a) {
        App app = App.get(a);
        JSONArray acc = app.prefs.accounts();
        Intent i = new Intent().setComponent(new ComponentName(PACKAGE, IMPORT_ACTIVITY))
                .putExtra("accounts", acc.toString())
                .putExtra("token", app.prefs.token());
        try {
            a.startActivityForResult(i, 12);
        } catch (Exception e) {
            Toast.makeText(a, "Couldn't open 12Cord: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        InputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
        } finally {
            in.close();
        }
        return Updater.hex(md.digest());
    }
}
