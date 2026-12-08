package com.fivecord.net;

import android.content.Context;
import android.util.Log;

import com.fivecord.R;

import org.conscrypt.Conscrypt;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.Provider;
import java.security.Security;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/** Modern TLS for Android 5: bundled Conscrypt + system roots + bundled Mozilla roots. */
public final class Tls {
    private static final String TAG = "5Cord/Tls";
    private static X509TrustManager trustManager;
    private static SSLSocketFactory socketFactory;

    private Tls() {}

    public static synchronized void init(Context ctx) throws Exception {
        if (socketFactory != null) return;
        String alg = TrustManagerFactory.getDefaultAlgorithm();

        // 1) Device's own trust store (respects user-installed / system CAs).
        X509TrustManager system = null;
        try {
            TrustManagerFactory sys = TrustManagerFactory.getInstance(alg);
            sys.init((KeyStore) null);
            system = firstX509(sys.getTrustManagers());
        } catch (Exception e) {
            Log.w(TAG, "system trust store unavailable", e);
        }

        // 2) Bundled Mozilla root store (res/raw/cacerts.bin, see tools/update_cacerts.py).
        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        int n = 0;
        InputStream raw = ctx.getResources().openRawResource(R.raw.cacerts);
        DataInputStream in = new DataInputStream(new BufferedInputStream(raw, 16384));
        try {
            while (true) {
                int len;
                try { len = in.readInt(); } catch (EOFException eof) { break; }
                byte[] der = new byte[len];
                in.readFully(der);
                try {
                    Certificate c = cf.generateCertificate(new ByteArrayInputStream(der));
                    ks.setCertificateEntry("moz" + (n++), c);
                } catch (Exception e) {
                    Log.w(TAG, "skipping unparseable bundled root", e);
                }
            }
        } finally {
            in.close();
        }
        TrustManagerFactory b = TrustManagerFactory.getInstance(alg);
        b.init(ks);
        X509TrustManager bundled = firstX509(b.getTrustManagers());
        trustManager = new CompositeTrustManager(system, bundled);

        // 3) Conscrypt for TLS 1.3 / modern ciphers. Also registered as the
        //    preferred provider so anything else in-process benefits too.
        Provider conscrypt = Conscrypt.newProvider();
        try { Security.insertProviderAt(conscrypt, 1); } catch (Exception ignored) {}
        SSLContext sc = SSLContext.getInstance("TLS", conscrypt);
        sc.init(null, new TrustManager[]{trustManager}, null);
        socketFactory = sc.getSocketFactory();
        Log.i(TAG, "TLS ready: " + n + " bundled roots, system store " + (system != null));
    }

    private static X509TrustManager firstX509(TrustManager[] tms) {
        for (TrustManager tm : tms) if (tm instanceof X509TrustManager) return (X509TrustManager) tm;
        throw new IllegalStateException("No X509TrustManager");
    }

    public static X509TrustManager trustManager() { return trustManager; }
    public static SSLSocketFactory socketFactory() { return socketFactory; }
}
