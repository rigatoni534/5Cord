package com.fivecord.net;

import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;

import javax.net.ssl.X509TrustManager;

/**
 * Trusts a chain if EITHER the device's system store OR the bundled Mozilla
 * root store can build a valid path to a trusted root. Each delegate performs
 * full certificate validation; nothing here weakens verification - it only
 * adds extra trust anchors that Android 5 is missing (ISRG Root X1/X2,
 * Sectigo R46/E46, newer GTS roots, ...). Hostname verification is still
 * done by OkHttp.
 */
final class CompositeTrustManager implements X509TrustManager {
    private final X509TrustManager system;
    private final X509TrustManager bundled;
    private final X509Certificate[] issuers;

    CompositeTrustManager(X509TrustManager system, X509TrustManager bundled) {
        this.system = system;
        this.bundled = bundled;
        X509Certificate[] a = system != null ? system.getAcceptedIssuers() : new X509Certificate[0];
        X509Certificate[] b = bundled.getAcceptedIssuers();
        issuers = new X509Certificate[a.length + b.length];
        System.arraycopy(a, 0, issuers, 0, a.length);
        System.arraycopy(b, 0, issuers, a.length, b.length);
    }

    @Override
    public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
        // We never act as a TLS server; refuse client-auth trust decisions.
        throw new CertificateException("Client certificates are not accepted");
    }

    @Override
    public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
        if (chain == null || chain.length == 0) throw new CertificateException("Empty certificate chain");
        CertificateException first = null;
        if (system != null) {
            try {
                system.checkServerTrusted(chain, authType);
                return;
            } catch (CertificateException e) {
                first = e;
            } catch (RuntimeException e) {
                first = new CertificateException(e);
            }
        }
        try {
            bundled.checkServerTrusted(chain, authType);
        } catch (CertificateException e) {
            throw first != null ? first : e;
        }
    }

    @Override
    public X509Certificate[] getAcceptedIssuers() {
        return issuers.clone();
    }
}
