package com.fivecord.update;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.BuildConfig;
import com.fivecord.net.Http;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.Arrays;

import okhttp3.Request;
import okhttp3.Response;

/**
 * In-app updater. Reads update.json from the download page (BuildConfig.UPDATE_URL), falling
 * back to GitHub Releases of BuildConfig.UPDATE_REPO. Checks the APK's SHA-256, package name,
 * version and signing key, then hands it to the system installer.
 */
public final class Updater {
    private static final long AUTO_INTERVAL_MS = 6L * 60 * 60 * 1000;

    static final class Release {
        String version, notes, apkUrl, sha256, htmlUrl;
        long size;
        int versionCode;
        /** Another app to install (12Cord): its package name, and where to save the APK. Null = update 5Cord itself. */
        String otherPackage;
        File otherFile;
    }

    private Updater() {}

    /** Test hook: the last download error shown. */
    public static volatile String lastError;

    public static File apkFile(Context ctx) {
        File dir = new File(ctx.getCacheDir(), "update");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        return new File(dir, "5cord-update.apk");
    }

    public static void autoCheck(Activity a) {
        App app = App.get(a);
        if (!app.prefs.autoUpdateCheck()) return;
        long now = System.currentTimeMillis();
        if (now - app.prefs.lastUpdateCheck() < AUTO_INTERVAL_MS) return;
        check(a, false);
    }

    public static void check(final Activity a, final boolean manual) {
        final App app = App.get(a);
        if (manual) Toast.makeText(a, "Checking for updates…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() { @Override public void run() {
            Release r = null;
            String err = null;
            // 1) the download page's update.json (published with every build: no GitHub release needed)
            try {
                // GitHub Pages' CDN keeps files up to 10 minutes: a unique query skips its cache.
                Response resp = Http.client(a).newCall(new Request.Builder()
                        .url(BuildConfig.UPDATE_URL + "?t=" + System.currentTimeMillis())
                        .cacheControl(okhttp3.CacheControl.FORCE_NETWORK).build()).execute();
                String body = resp.body() != null ? resp.body().string() : "";
                if (resp.isSuccessful()) r = parsePage(new JSONObject(body));
                else err = "The download page returned HTTP " + resp.code();
            } catch (Exception e) {
                err = "Update check failed: " + e.getMessage();
            }
            // 2) GitHub Releases, if anyone publishes one
            if (r == null) try {
                Response resp = Http.client(a).newCall(new Request.Builder()
                        .url("https://api.github.com/repos/" + BuildConfig.UPDATE_REPO + "/releases/latest")
                        .header("Accept", "application/vnd.github+json")
                        .header("Cache-Control", "no-cache")
                        .build()).execute();
                String body = resp.body() != null ? resp.body().string() : "";
                if (resp.isSuccessful()) { r = parse(new JSONObject(body)); err = null; }
            } catch (Exception ignored) {}
            app.prefs.setLastUpdateCheck(System.currentTimeMillis());
            final Release fr = r;
            final String fe = err;
            a.runOnUiThread(new Runnable() { @Override public void run() {
                if (a.isFinishing()) return;
                if (fr == null) {
                    if (manual) Toast.makeText(a, fe, Toast.LENGTH_LONG).show();
                    return;
                }
                boolean newer = fr.versionCode > 0 ? fr.versionCode > BuildConfig.VERSION_CODE
                        : compare(fr.version, BuildConfig.VERSION_NAME) > 0;
                if (fr.apkUrl == null || !newer) {
                    if (manual) Toast.makeText(a, "You're on the latest version (" + BuildConfig.VERSION_NAME + ").", Toast.LENGTH_LONG).show();
                    return;
                }
                if (!manual && fr.version.equals(app.prefs.skippedVersion())) return;
                offer(a, fr);
            }});
        }}, "update-check").start();
    }

    /** update.json: {"version", "versionCode", "apk", "sha256", "size", "notes"}. */
    static Release parsePage(JSONObject o) { return parsePage(o, BuildConfig.UPDATE_URL); }

    static Release parsePage(JSONObject o, String pageUrl) {
        Release r = new Release();
        r.version = o.optString("name", o.optString("version", "0"));
        r.versionCode = o.optInt("versionCode", 0);
        r.notes = o.optString("notes", "");
        String apk = o.optString("apk", null);
        if (apk != null && !apk.startsWith("http")) {
            String base = pageUrl.substring(0, pageUrl.lastIndexOf('/') + 1);
            apk = base + apk;
        }
        r.apkUrl = apk;
        r.sha256 = o.optString("sha256", null);
        if (r.sha256 != null) r.sha256 = r.sha256.toLowerCase(java.util.Locale.ROOT);
        r.size = o.optLong("size", 0);
        r.htmlUrl = o.optString("page", null);
        return r;
    }

    static Release parse(JSONObject o) {
        Release r = new Release();
        String tag = o.optString("tag_name", "0");
        r.version = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
        r.notes = o.optString("body", "");
        r.htmlUrl = o.optString("html_url", null);
        JSONArray assets = o.optJSONArray("assets");
        if (assets != null) for (int i = 0; i < assets.length(); i++) {
            JSONObject as = assets.optJSONObject(i);
            if (as == null || !as.optString("name").toLowerCase(java.util.Locale.ROOT).endsWith(".apk")) continue;
            r.apkUrl = as.optString("browser_download_url", null);
            r.size = as.optLong("size", 0);
            String digest = as.optString("digest", "");
            if (digest.startsWith("sha256:")) r.sha256 = digest.substring(7).toLowerCase(java.util.Locale.ROOT);
            break;
        }
        return r;
    }

    /** Numeric dotted-version compare ("1.10.0" > "1.9.3"). */
    static int compare(String a, String b) {
        String[] x = a.split("[.\\-+]"), y = b.split("[.\\-+]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? num(x[i]) : 0, q = i < y.length ? num(y[i]) : 0;
            if (p != q) return p < q ? -1 : 1;
        }
        return 0;
    }

    private static int num(String s) {
        try { return Integer.parseInt(s.replaceAll("\\D.*$", "")); } catch (Exception e) { return 0; }
    }

    private static void offer(final Activity a, final Release r) {
        String notes = r.notes.length() > 1500 ? r.notes.substring(0, 1500) + "…" : r.notes;
        new AlertDialog.Builder(a)
                .setTitle("Update available: " + r.version)
                .setMessage("You have " + BuildConfig.VERSION_NAME + ".\n\n" + notes
                        + (r.size > 0 ? "\n\nDownload size: " + (r.size / 1024) + " KB" : ""))
                .setPositiveButton("Update", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { download(a, r); }
                })
                .setNegativeButton("Later", null)
                .setNeutralButton("Skip version", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { App.get(a).prefs.setSkippedVersion(r.version); }
                })
                .show();
    }

    @SuppressWarnings("deprecation")
    static void download(final Activity a, final Release r) {
        final ProgressDialog pd = new ProgressDialog(a);
        pd.setTitle("Downloading " + r.version);
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(true);
        pd.show();
        final boolean[] cancelled = {false};
        pd.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override public void onCancel(DialogInterface d) { cancelled[0] = true; }
        });
        new Thread(new Runnable() { @Override public void run() {
            final File out = r.otherFile != null ? r.otherFile : apkFile(a);
            String err = null;
            for (int attempt = 0; attempt < 2; attempt++) {
            err = null;
            if (attempt > 0) try { Thread.sleep(3000); } catch (InterruptedException ignored) {}
            try {
                // A URL unique to this build (its checksum) so no cache, the CDN's or ours, can hand
                // back the previous APK; and never stored, since it's 2.5 MB we only need once.
                String url = r.apkUrl + (r.sha256 == null ? "" : (r.apkUrl.contains("?") ? "&" : "?") + "sha=" + r.sha256
                        + (attempt > 0 ? "&retry=" + System.currentTimeMillis() : ""));
                Response resp = Http.client(a).newCall(new Request.Builder().url(url)
                        .cacheControl(okhttp3.CacheControl.FORCE_NETWORK)
                        .header("Cache-Control", "no-store").build()).execute();
                if (!resp.isSuccessful() || resp.body() == null) throw new Exception("HTTP " + resp.code());
                long total = resp.body().contentLength() > 0 ? resp.body().contentLength() : r.size;
                MessageDigest sha = MessageDigest.getInstance("SHA-256");
                InputStream in = resp.body().byteStream();
                FileOutputStream fos = new FileOutputStream(out);
                byte[] buf = new byte[16384];
                long done = 0;
                int n, lastPct = -1;
                try {
                    while ((n = in.read(buf)) > 0) {
                        if (cancelled[0]) throw new Exception("cancelled");
                        fos.write(buf, 0, n);
                        sha.update(buf, 0, n);
                        done += n;
                        if (total > 0) {
                            final int pct = (int) (done * 100 / total);
                            if (pct != lastPct) {
                                lastPct = pct;
                                a.runOnUiThread(new Runnable() { @Override public void run() { pd.setProgress(pct); } });
                            }
                        }
                    }
                } finally {
                    fos.close();
                    in.close();
                }
                if (r.sha256 != null && !r.sha256.equals(hex(sha.digest()))) {
                    throw new ChecksumException("The download doesn't match this update (the download page may still be "
                            + "updating). Try again in a few minutes.");
                }
                verifyApk(a, out, r.otherPackage);
                // Pre-Nougat installers read the file directly: make it readable for them.
                //noinspection ResultOfMethodCallIgnored
                out.getParentFile().setExecutable(true, false);
                //noinspection ResultOfMethodCallIgnored
                out.setReadable(true, false);
            } catch (ChecksumException e) {
                err = e.getMessage();
                //noinspection ResultOfMethodCallIgnored
                out.delete();
                continue;                       // try once more
            } catch (Exception e) {
                err = e.getMessage();
                //noinspection ResultOfMethodCallIgnored
                out.delete();
            }
            break;
            }
            final String fe = err;
            a.runOnUiThread(new Runnable() { @Override public void run() {
                try { pd.dismiss(); } catch (Exception ignored) {}
                if (fe != null) {
                    if (!"cancelled".equals(fe)) {
                        lastError = fe;
                        new AlertDialog.Builder(a).setTitle(r.otherPackage != null ? "Download failed" : "Update failed").setMessage(fe)
                                .setPositiveButton("OK", null).show();
                    }
                    return;
                }
                install(a, out, r.otherFile != null ? ApkProvider.otherUri(a) : ApkProvider.uri(a));
            }});
        }}, "update-download").start();
    }

    @SuppressWarnings("deprecation")
    private static void verifyApk(Context ctx, File f, String otherPackage) throws Exception {
        PackageManager pm = ctx.getPackageManager();
        PackageInfo apk = pm.getPackageArchiveInfo(f.getPath(), PackageManager.GET_SIGNATURES);
        if (apk == null) throw new Exception("downloaded file is not a valid APK");
        String want = otherPackage != null ? otherPackage : ctx.getPackageName();
        if (!want.equals(apk.packageName)) throw new Exception("APK is for a different app (" + apk.packageName + ")");
        if (otherPackage == null && apk.versionCode <= BuildConfig.VERSION_CODE) throw new Exception("APK is not newer than the installed version");
        PackageInfo self = pm.getPackageInfo(ctx.getPackageName(), PackageManager.GET_SIGNATURES);
        if (apk.signatures != null && apk.signatures.length > 0 && self.signatures != null
                && !sameSigs(apk.signatures, self.signatures)) {
            throw new Exception(otherPackage != null ? "The download is signed with a different key than 5Cord, so it isn't installed."
                    : "The update is signed with a different key. Uninstall 5Cord and install the new APK manually.");
        }
    }

    private static boolean sameSigs(Signature[] a, Signature[] b) {
        if (a.length != b.length) return false;
        String[] x = new String[a.length], y = new String[b.length];
        for (int i = 0; i < a.length; i++) { x[i] = a[i].toCharsString(); y[i] = b[i].toCharsString(); }
        Arrays.sort(x);
        Arrays.sort(y);
        return Arrays.equals(x, y);
    }

    private static void install(Activity a, File f, Uri contentUri) {
        Intent i;
        if (Build.VERSION.SDK_INT >= 24) {
            i = new Intent(Intent.ACTION_INSTALL_PACKAGE);
            i.setData(contentUri);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } else {
            i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(Uri.fromFile(f), "application/vnd.android.package-archive");
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            a.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(a, "Couldn't open the installer: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    private static final class ChecksumException extends Exception {
        ChecksumException(String m) { super(m); }
    }
}
