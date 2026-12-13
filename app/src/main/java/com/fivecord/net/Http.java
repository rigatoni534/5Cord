package com.fivecord.net;

import android.content.Context;
import android.os.Build;

import com.fivecord.BuildConfig;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

import okhttp3.Cache;
import okhttp3.ConnectionSpec;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.TlsVersion;

/** Single shared OkHttpClient (one connection pool, one disk cache). */
public final class Http {
    private static OkHttpClient client;
    private static Cache cache;
    public static final String USER_AGENT = "12Cord/" + BuildConfig.VERSION_NAME
            + " (Android " + Build.VERSION.RELEASE + "; " + Build.MODEL + ")";

    /** Instrumentation tests only: allow http:// to a local mock server. */
    public static volatile boolean allowCleartextForTests;

    private Http() {}

    /**
     * Android 12+ has TLS 1.3 and an up-to-date, updatable set of root certificates (the
     * Conscrypt module is updated through Google Play system updates), so 12Cord uses the
     * system's TLS and trust store as-is: no bundled provider or roots.
     */
    public static synchronized OkHttpClient client(Context ctx) {
        if (client != null) return client;
        ConnectionSpec spec = new ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
                .tlsVersions(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2)
                .build();
        cache = new Cache(new File(ctx.getCacheDir(), "http"), 16L * 1024 * 1024);
        client = new OkHttpClient.Builder()
                .connectionSpecs(allowCleartextForTests ? Arrays.asList(spec, ConnectionSpec.CLEARTEXT) : Collections.singletonList(spec))
                .protocols(Arrays.asList(Protocol.HTTP_2, Protocol.HTTP_1_1))
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .cache(cache)
                .addNetworkInterceptor(new Interceptor() {
                    @Override public Response intercept(Chain chain) throws IOException {
                        Request r = chain.request();
                        if (r.header("User-Agent") == null || r.header("User-Agent").startsWith("okhttp")) {
                            r = r.newBuilder().header("User-Agent", USER_AGENT).build();
                        }
                        return chain.proceed(r);
                    }
                })
                .build();
        return client;
    }

    /** Wipe the HTTP disk cache (logout). */
    public static synchronized void clearCache() {
        if (cache != null) {
            try { cache.evictAll(); } catch (IOException ignored) {}
        }
        if (client != null) client.connectionPool().evictAll();
    }
}
