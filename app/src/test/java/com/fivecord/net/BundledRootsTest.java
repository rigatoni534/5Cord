package com.fivecord.net;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.FileInputStream;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;

import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

public class BundledRootsTest {
    private static List<X509Certificate> load() throws Exception {
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        List<X509Certificate> out = new ArrayList<>();
        DataInputStream in = new DataInputStream(new FileInputStream("src/main/res/raw/cacerts.bin"));
        while (true) {
            int len;
            try { len = in.readInt(); } catch (EOFException e) { break; }
            byte[] der = new byte[len];
            in.readFully(der);
            out.add((X509Certificate) cf.generateCertificate(new ByteArrayInputStream(der)));
        }
        in.close();
        return out;
    }

    @Test public void containsRootsAndroid5Lacks() throws Exception {
        List<X509Certificate> certs = load();
        assertTrue("too few roots: " + certs.size(), certs.size() > 80);
        String all = "";
        for (X509Certificate c : certs) all += c.getSubjectX500Principal().getName() + "\n";
        for (String need : new String[]{"CN=ISRG Root X1", "CN=ISRG Root X2", "CN=GTS Root R1", "CN=GTS Root R4",
                "CN=Sectigo Public Server Authentication Root R46", "CN=Sectigo Public Server Authentication Root E46",
                "CN=DigiCert Global Root G2", "CN=USERTrust RSA Certification Authority"}) {
            assertTrue("missing " + need, all.contains(need));
        }
    }

    @Test public void compositeRejectsUntrustedChain() throws Exception {
        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        int i = 0;
        for (X509Certificate c : load()) ks.setCertificateEntry("c" + i++, c);
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ks);
        X509TrustManager bundled = (X509TrustManager) tmf.getTrustManagers()[0];
        CompositeTrustManager tm = new CompositeTrustManager(null, bundled);
        assertTrue(tm.getAcceptedIssuers().length == i);
        // A chain consisting of a cert we never trusted must fail (no verification bypass).
        X509Certificate stranger = selfSigned();
        try {
            tm.checkServerTrusted(new X509Certificate[]{stranger}, "RSA");
            throw new AssertionError("untrusted chain was accepted");
        } catch (CertificateException expected) {
            // ok
        }
        try {
            tm.checkServerTrusted(new X509Certificate[0], "RSA");
            throw new AssertionError("empty chain was accepted");
        } catch (CertificateException expected) {
            // ok
        }
    }

    /** Self-signed "discord.com" cert (test resource) that no trust store contains. */
    private static X509Certificate selfSigned() throws Exception {
        return (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(BundledRootsTest.class.getResourceAsStream("/stranger.pem"));
    }
}
