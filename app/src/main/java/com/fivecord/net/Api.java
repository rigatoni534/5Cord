package com.fivecord.net;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONObject;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Discord REST client. Every call goes through a per-route rate-limit bucket
 * tracker built from the X-RateLimit-* headers, plus a global limit; a 429
 * waits retry_after before retrying (max 2 retries). Calls run on a tiny
 * 2-thread pool and results are delivered on the main thread.
 */
public final class Api {
    private static final String TAG = "12Cord/Api";
    public static final String BASE = "https://discord.com/api/v9";
    /** Instrumentation tests point this at a local mock server. */
    public static volatile String testBaseUrl;
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final Pattern SNOWFLAKE = Pattern.compile("/\\d{15,21}");
    private static final Pattern MAJOR = Pattern.compile("^/(channels|guilds|webhooks)/(\\d+)");

    public interface Callback {
        /** Main thread. body is the raw response text ("" for 204). */
        void onResult(String body);
        /** Main thread. */
        void onError(ApiException e);
    }

    public interface UnauthorizedListener { void onUnauthorized(); }

    private static final class Bucket {
        int remaining = 1;
        long resetAt; // elapsedRealtime ms
    }

    private final Context ctx;
    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, String> routeBucket = new HashMap<>();
    private final Map<String, Bucket> buckets = new HashMap<>();
    private long globalResetAt;
    private volatile String token;
    private volatile UnauthorizedListener unauthorizedListener;

    public Api(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    public void setToken(String t) { token = t; }
    public void setUnauthorizedListener(UnauthorizedListener l) { unauthorizedListener = l; }

    // ---- async helpers -------------------------------------------------

    public void get(String path, Callback cb) { enqueue("GET", path, null, cb); }
    public void post(String path, JSONObject body, Callback cb) { enqueue("POST", path, body, cb); }
    public void patch(String path, JSONObject body, Callback cb) { enqueue("PATCH", path, body, cb); }
    public void delete(String path, Callback cb) { enqueue("DELETE", path, null, cb); }
    public void put(String path, JSONObject body, Callback cb) { enqueue("PUT", path, body, cb); }

    public void enqueue(final String method, final String path, final JSONObject body, final Callback cb) {
        enqueue(method, path, body, null, cb);
    }

    /** With an audit-log reason (moderation and server settings): shown to the server's admins. */
    public void enqueue(final String method, final String path, final JSONObject body, final String reason, final Callback cb) {
        enqueue(method, path, body, reason, null, cb);
    }

    /** With extra headers (X-Discord-MFA-Authorization after a two-factor check). */
    public void enqueue(final String method, final String path, final JSONObject body, final String reason,
                        final Map<String, String> headers, final Callback cb) {
        pool.execute(new Runnable() {
            @Override public void run() {
                try {
                    RequestBody rb = body != null ? RequestBody.create(JSON, body.toString())
                            : method.equals("POST") || method.equals("PATCH") || method.equals("PUT") ? RequestBody.create(JSON, "{}") : null;
                    final String r = execute(method, path, rb, token, false, reason, headers);
                    count(method, path, body);
                    if (cb != null) main.post(new Runnable() { @Override public void run() { cb.onResult(r); } });
                } catch (final ApiException e) {
                    if (cb != null) main.post(new Runnable() { @Override public void run() { cb.onError(e); } });
                }
            }
        });
    }

    private static final Pattern SEND = Pattern.compile("^/channels/\\d+/messages$");

    /** Usage stats (on this phone only): messages you sent and reactions you added. */
    private static void count(String method, String path, JSONObject body) {
        try {
            if ("POST".equals(method) && SEND.matcher(path).matches())
                com.fivecord.stats.Stats.messageSent(body != null ? body.optString("content", "").length() : 0);
            else if ("PUT".equals(method) && path.contains("/reactions/") && path.contains("/@me"))
                com.fivecord.stats.Stats.reaction();
        } catch (Throwable ignored) {}
    }

    // ---- synchronous core (worker threads only) ------------------------

    public String execute(String method, String path, String jsonBody) throws ApiException {
        return execute(method, path, jsonBody, token);
    }

    public String execute(String method, String path, String jsonBody, String tok) throws ApiException {
        RequestBody rbody = null;
        if (jsonBody != null) rbody = RequestBody.create(JSON, jsonBody);
        else if (method.equals("POST") || method.equals("PATCH") || method.equals("PUT")) rbody = RequestBody.create(JSON, "{}");
        return execute(method, path, rbody, tok, false, null, null);
    }

    /**
     * Send a message with one file attached (multipart/form-data, as Discord expects:
     * "payload_json" + "files[0]"). Same rate-limit handling as every other call.
     */
    /** One file of a multipart message upload: bytes in memory or a file on disk. */
    public static final class Part {
        public final String fileName, mime;
        public final byte[] data;
        public final java.io.File file;
        public Part(String fileName, String mime, byte[] data, java.io.File file) {
            this.fileName = fileName;
            this.mime = mime;
            this.data = data;
            this.file = file;
        }
    }

    public void upload(String path, JSONObject payload, String fileName, String mime, byte[] data, Callback cb) {
        upload(path, payload, java.util.Collections.singletonList(new Part(fileName, mime, data, null)), cb);
    }

    /**
     * PUT a file to an upload URL Discord handed out (cloud storage, not Discord's API: no token,
     * no rate-limit buckets). Used for voice messages, which go through POST /attachments first.
     */
    public void putFile(final String url, final java.io.File file, final String mime, final Callback cb) {
        pool.execute(new Runnable() {
            @Override public void run() {
                try {
                    OkHttpClient client = Http.client(ctx).newBuilder().writeTimeout(120, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).build();
                    MediaType mt = MediaType.parse(mime);
                    okhttp3.Response r = client.newCall(new Request.Builder().url(url).put(RequestBody.create(mt, file)).build()).execute();
                    final int code = r.code();
                    r.close();
                    if (code / 100 != 2) throw new ApiException(code, 0, "Upload failed (HTTP " + code + ")");
                    com.fivecord.stats.Stats.uploaded(1, file.length());
                    if (cb != null) main.post(new Runnable() { @Override public void run() { cb.onResult(""); } });
                } catch (final ApiException e) {
                    if (cb != null) main.post(new Runnable() { @Override public void run() { cb.onError(e); } });
                } catch (final Exception e) {
                    if (cb != null) main.post(new Runnable() { @Override public void run() { cb.onError(new ApiException(0, 0, "Upload failed: " + e.getMessage())); } });
                }
            }
        });
    }

    /** POSTs payload_json plus files[0..n] as multipart/form-data. */
    public void upload(final String path, final JSONObject payload, final java.util.List<Part> parts, final Callback cb) {
        pool.execute(new Runnable() {
            @Override public void run() {
                try {
                    MultipartBody.Builder mb = new MultipartBody.Builder()
                            .setType(MultipartBody.FORM)
                            .addFormDataPart("payload_json", payload.toString());
                    for (int i = 0; i < parts.size(); i++) {
                        Part p = parts.get(i);
                        MediaType mt = MediaType.parse(p.mime != null ? p.mime : "application/octet-stream");
                        if (mt == null) mt = MediaType.parse("application/octet-stream");
                        RequestBody rb = p.file != null ? RequestBody.create(mt, p.file) : RequestBody.create(mt, p.data);
                        // OkHttp only allows ASCII in part headers; the real (UTF-8) name travels
                        // in payload_json's attachments[i].filename, which Discord prefers.
                        String ascii = p.fileName.replaceAll("[^\\x20-\\x7e]", "_").replace('"', '_');
                        mb.addFormDataPart("files[" + i + "]", ascii, rb);
                    }
                    final String r = execute("POST", path, mb.build(), token, true, null, null);
                    count("POST", path, payload);
                    long bytes = 0;
                    for (Part p : parts) bytes += p.file != null ? p.file.length() : p.data != null ? p.data.length : 0;
                    com.fivecord.stats.Stats.uploaded(parts.size(), bytes);
                    if (cb != null) main.post(new Runnable() { @Override public void run() { cb.onResult(r); } });
                } catch (final ApiException e) {
                    if (cb != null) main.post(new Runnable() { @Override public void run() { cb.onError(e); } });
                }
            }
        });
    }

    private String execute(String method, String path, RequestBody rbody, String tok, boolean slow, String reason,
                           Map<String, String> headers) throws ApiException {
        OkHttpClient client = Http.client(ctx);
        if (slow) {
            // uploads over a slow 3G link: allow long stalls between chunks
            client = client.newBuilder().writeTimeout(120, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).build();
        }
        String route = routeKey(method, path);
        for (int attempt = 0; ; attempt++) {
            waitForBucket(route);
            Request.Builder rb = new Request.Builder().url((testBaseUrl != null ? testBaseUrl : BASE) + path);
            if (tok != null) rb.header("Authorization", tok);
            if (reason != null && reason.trim().length() > 0) {
                try { rb.header("X-Audit-Log-Reason", java.net.URLEncoder.encode(reason.trim(), "UTF-8").replace("+", "%20")); }
                catch (java.io.UnsupportedEncodingException ignored) {}
            }
            if (headers != null) for (Map.Entry<String, String> h : headers.entrySet()) rb.header(h.getKey(), h.getValue());
            rb.method(method, rbody);
            Response resp;
            String text;
            try {
                resp = client.newCall(rb.build()).execute();
                ResponseBody b = resp.body();
                text = b != null ? b.string() : "";
            } catch (IOException e) {
                Log.w(TAG, method + " " + route + " failed: " + e);
                throw new ApiException(e);
            }
            updateBucket(route, resp);
            int code = resp.code();
            if (code == 429) {
                double retry = 1.0;
                boolean global = "true".equalsIgnoreCase(resp.header("X-RateLimit-Global"));
                try {
                    JSONObject o = new JSONObject(text);
                    retry = o.optDouble("retry_after", retry);
                    global |= o.optBoolean("global", false);
                } catch (Exception ignored) {
                    String h = resp.header("Retry-After");
                    if (h != null) try { retry = Double.parseDouble(h); } catch (NumberFormatException ignored2) {}
                }
                long waitMs = (long) Math.ceil(retry * 1000) + 100;
                synchronized (this) {
                    if (global) globalResetAt = SystemClock.elapsedRealtime() + waitMs;
                }
                Log.w(TAG, "429 on " + route + ", retry after " + waitMs + "ms global=" + global);
                if (attempt >= 2 || waitMs > 60000) throw new ApiException(429, 0, "Rate limited");
                SystemClock.sleep(waitMs);
                continue;
            }
            if (code == 401 && !needsVerification(text)) {
                // a dead token; not "verify it's you" (60003), which is also a 401
                UnauthorizedListener l = unauthorizedListener;
                if (l != null && tok != null && tok.equals(token)) l.onUnauthorized();
            }
            if (code >= 200 && code < 300) return text;
            if (code == 413) throw new ApiException(413, 40005, "File is too large for Discord");
            int dcode = 0;
            String msg = "HTTP " + code;
            try {
                JSONObject o = new JSONObject(text);
                dcode = o.optInt("code", 0);
                msg = o.optString("message", msg);
            } catch (Exception ignored) {}
            ApiException ex = new ApiException(code, dcode, msg);
            ex.body = text;
            throw ex;
        }
    }

    /** A 401 that asks to verify the account (two-factor / password check), not an invalid token. */
    static boolean needsVerification(String body) {
        if (body == null) return false;
        try {
            JSONObject o = new JSONObject(body);
            return o.optInt("code", 0) != 0 || o.has("mfa");
        } catch (Exception e) { return false; }
    }

    private void waitForBucket(String route) {
        while (true) {
            long wait = 0;
            long now = SystemClock.elapsedRealtime();
            synchronized (this) {
                if (globalResetAt > now) wait = globalResetAt - now;
                else {
                    String bh = routeBucket.get(route);
                    Bucket b = bh == null ? null : buckets.get(bh + ":" + major(route));
                    if (b != null) {
                        if (b.remaining <= 0 && b.resetAt > now) wait = b.resetAt - now;
                        else {
                            if (b.resetAt <= now) b.remaining = Math.max(b.remaining, 1);
                            b.remaining--; // reserve a slot so parallel calls don't burst
                        }
                    }
                }
            }
            if (wait <= 0) return;
            SystemClock.sleep(Math.min(wait + 50, 60000));
        }
    }

    private synchronized void updateBucket(String route, Response r) {
        String hash = r.header("X-RateLimit-Bucket");
        if (hash == null) return;
        routeBucket.put(route, hash);
        String key = hash + ":" + major(route);
        Bucket b = buckets.get(key);
        if (b == null) { b = new Bucket(); buckets.put(key, b); }
        try {
            String rem = r.header("X-RateLimit-Remaining");
            String after = r.header("X-RateLimit-Reset-After");
            if (rem != null) b.remaining = Integer.parseInt(rem);
            if (after != null) b.resetAt = SystemClock.elapsedRealtime() + (long) (Double.parseDouble(after) * 1000);
        } catch (NumberFormatException ignored) {}
    }

    /** "POST /channels/123/messages/:id" - major params stay, other IDs are collapsed. */
    static String routeKey(String method, String path) {
        int q = path.indexOf('?');
        if (q >= 0) path = path.substring(0, q);
        Matcher m = MAJOR.matcher(path);
        String prefix = "";
        String rest = path;
        if (m.find()) {
            prefix = m.group(0);
            rest = path.substring(m.end());
        }
        rest = SNOWFLAKE.matcher(rest).replaceAll("/:id");
        // all emoji share one reaction bucket
        rest = rest.replaceAll("/reactions/[^/]+", "/reactions/:emoji");
        return method + " " + prefix + rest;
    }

    private static String major(String route) {
        Matcher m = MAJOR.matcher(route.substring(route.indexOf(' ') + 1));
        return m.find() ? m.group(2) : "";
    }
}
