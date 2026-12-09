package com.fivecord.voice;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Desktop test of 5Cord's voice stack: the real Dave state machine and the real media engine
 * (fivevoice.cpp built for the host), with a fake voice server: libdave's test ExternalSender
 * for MLS and a loopback UDP relay standing in for Discord's media server.
 *
 * Checks the whole DM call path: key packages -> external proposals -> commit/welcome ->
 * transition -> audio both ways, end-to-end encrypted (the relay can't see Opus, only DAVE
 * frames), then a downgrade to DAVE version 0 and audio again.
 */
public final class DaveHostTest {
    static final String A = "1001", B = "1002";
    static final long GROUP = 555_000_000_000_000_001L;
    static final byte[] KEY = new byte[32];
    static int failures;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static final class Client implements Dave.Out {
        final String id;
        final int ssrc;
        long media;
        Dave dave;
        final List<Object[]> sent = new ArrayList<>();
        Client(String id, int ssrc) { this.id = id; this.ssrc = ssrc; }
        @Override public void binary(int op, byte[] payload) { sent.add(new Object[]{op, payload}); }
        @Override public void transitionReady(int tid) { sent.add(new Object[]{23, tid}); }
        @Override public void invalidCommitWelcome(int tid) { sent.add(new Object[]{31, tid}); }
        Object take(int op) {
            for (Iterator<Object[]> it = sent.iterator(); it.hasNext();) {
                Object[] m = it.next();
                if ((Integer) m[0] == op) { it.remove(); return m[1]; }
            }
            return null;
        }
    }

    /** Discord's media server in miniature: IP discovery + forwarding between the two clients. */
    static final class Relay extends Thread {
        final DatagramSocket sock;
        final Map<Integer, SocketAddress> peers = new ConcurrentHashMap<>();
        final AtomicInteger daveFrames = new AtomicInteger(), plainFrames = new AtomicInteger(), badAead = new AtomicInteger();
        Relay() throws Exception {
            sock = new DatagramSocket(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            setDaemon(true);
        }
        int port() { return sock.getLocalPort(); }
        @Override public void run() {
            byte[] buf = new byte[2048];
            while (true) {
                try {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    sock.receive(p);
                    int n = p.getLength();
                    int ssrc = ((buf[8] & 0xFF) << 24) | ((buf[9] & 0xFF) << 16) | ((buf[10] & 0xFF) << 8) | (buf[11] & 0xFF);
                    if (n == 74 && buf[1] == 1) {                 // IP discovery request
                        int s = ((buf[4] & 0xFF) << 24) | ((buf[5] & 0xFF) << 16) | ((buf[6] & 0xFF) << 8) | (buf[7] & 0xFF);
                        peers.put(s, p.getSocketAddress());
                        byte[] r = new byte[74];
                        r[1] = 2; r[3] = 70;
                        System.arraycopy(buf, 4, r, 4, 4);
                        byte[] ip = "127.0.0.1".getBytes("US-ASCII");
                        System.arraycopy(ip, 0, r, 8, ip.length);
                        r[72] = (byte) (p.getPort() >> 8); r[73] = (byte) p.getPort();
                        sock.send(new DatagramPacket(r, 74, p.getSocketAddress()));
                        continue;
                    }
                    inspect(buf, n);
                    for (Map.Entry<Integer, SocketAddress> e : peers.entrySet()) {
                        if (e.getKey() != ssrc) sock.send(new DatagramPacket(buf, n, e.getValue()));
                    }
                } catch (Exception e) {
                    return;
                }
            }
        }
        /** Transport-decrypt like the SFU would, and see whether the payload is a DAVE frame. */
        void inspect(byte[] b, int n) {
            try {
                byte[] nonce = new byte[12];
                System.arraycopy(b, n - 4, nonce, 0, 4);
                Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(KEY, "AES"), new GCMParameterSpec(128, nonce));
                c.updateAAD(b, 0, 12);
                byte[] plain = c.doFinal(b, 12, n - 12 - 4);
                int L = plain.length;
                if (L >= 2 && (plain[L - 1] & 0xFF) == 0xFA && (plain[L - 2] & 0xFF) == 0xFA) daveFrames.incrementAndGet();
                else plainFrames.incrementAndGet();
            } catch (Exception e) {
                badAead.incrementAndGet();
            }
        }
    }

    public static void main(String[] args) throws Exception {
        System.load(args[0]);
        for (int i = 0; i < 32; i++) KEY[i] = (byte) (i * 7 + 3);
        check(Dave.maxVersion() >= 1, "libdave supports DAVE v" + Dave.maxVersion());

        Relay relay = new Relay();
        relay.start();
        Client a = new Client(A, 0x11111111), b = new Client(B, 0x22222222);
        for (Client c : new Client[]{a, b}) {
            c.media = VoiceNative.mediaCreate(48000);
            String self = VoiceNative.mediaConnect(c.media, "127.0.0.1", relay.port(), c.ssrc);
            check(self != null && self.startsWith("127.0.0.1:"), c.id + " IP discovery -> " + self);
            check(VoiceNative.mediaStart(c.media, "aead_aes256_gcm_rtpsize", KEY), c.id + " transport keyed");
            c.dave = new Dave(c.media, c.id, GROUP, c);
        }

        long server = TestServer.create(GROUP);
        // op 11 clients connect, op 25 external sender, op 4 session description (DAVE v1)
        a.dave.userJoined(B);
        b.dave.userJoined(A);
        byte[] ext = TestServer.externalSender(server);
        a.dave.onExternalSender(ext);
        b.dave.onExternalSender(ext);
        a.dave.onSelectProtocolAck(1);
        b.dave.onSelectProtocolAck(1);
        byte[] kpA = (byte[]) a.take(26), kpB = (byte[]) b.take(26);
        check(kpA != null && kpB != null, "both sent op 26 key packages");

        // op 27: neither has a group yet, so the server asks each to add the other; both commit.
        a.dave.onProposals(TestServer.proposeAdd(server, 0, kpB));
        b.dave.onProposals(TestServer.proposeAdd(server, 0, kpA));
        byte[] cwA = (byte[]) a.take(28), cwB = (byte[]) b.take(28);
        check(cwA != null && cwB != null, "both answered op 27 with op 28 commit+welcome");

        // The server takes A's commit: op 29 to A, op 30 welcome to B. B's own commit loses.
        byte[][] parts = TestServer.splitCommitWelcome(server, cwA);
        check(parts[1].length > 0, "commit carries a welcome");
        a.dave.onAnnounceCommit(1, parts[0]);
        b.dave.onWelcome(1, parts[1]);
        check(Integer.valueOf(1).equals(a.take(23)), "A ready for transition 1 (op 23)");
        check(Integer.valueOf(1).equals(b.take(23)), "B ready for transition 1 (op 23)");
        check(a.take(31) == null && b.take(31) == null, "no invalid commit/welcome (op 31)");

        // op 22 execute; op 5 speaking maps ssrcs to users
        a.dave.onExecuteTransition(1);
        b.dave.onExecuteTransition(1);
        check(a.dave.version() == 1 && b.dave.version() == 1, "both on DAVE v1");
        VoiceNative.mediaSsrc(b.media, a.ssrc, A);
        VoiceNative.mediaSsrc(a.media, b.ssrc, B);

        talk(relay, a, b, 440, true);
        talk(relay, b, a, 660, true);

        // Downgrade: op 21 prepare transition 2 to v0, op 23, op 22 execute.
        a.dave.onPrepareTransition(2, 0);
        b.dave.onPrepareTransition(2, 0);
        check(Integer.valueOf(2).equals(a.take(23)) && Integer.valueOf(2).equals(b.take(23)), "ready for downgrade");
        a.dave.onExecuteTransition(2);
        b.dave.onExecuteTransition(2);
        check(a.dave.version() == 0 && b.dave.version() == 0, "both on DAVE v0 (passthrough)");
        talk(relay, a, b, 520, false);

        // A user leaving drops their decryptor and source.
        b.dave.userLeft(A);
        check(!b.dave.users().contains(A), "op 13 removes the user");

        TestServer.destroy(server);
        for (Client c : new Client[]{a, b}) { c.dave.close(); VoiceNative.mediaDestroy(c.media); }
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }

    /** from speaks a tone for 1.2 s; to's mixer must hear roughly that tone. */
    static void talk(Relay relay, final Client from, final Client to, final int hz, boolean e2ee) throws Exception {
        relay.daveFrames.set(0);
        relay.plainFrames.set(0);
        final int[] before = VoiceNative.mediaStats(to.media);
        final short[][] heard = new short[80][];
        Thread mixer = new Thread(new Runnable() { @Override public void run() {
            for (int i = 0; i < heard.length; i++) {
                short[] out = new short[1920];
                VoiceNative.mediaMix(to.media, out);
                heard[i] = out;
                try { Thread.sleep(20); } catch (InterruptedException ignored) {}
            }
        }});
        mixer.start();
        short[] pcm = new short[960];
        double phase = 0;
        for (int f = 0; f < 60; f++) {
            for (int i = 0; i < 960; i++) {
                pcm[i] = (short) (8000 * Math.sin(phase));
                phase += 2 * Math.PI * hz / 48000.0;
            }
            VoiceNative.mediaSend(from.media, pcm, true);
            Thread.sleep(20);
        }
        VoiceNative.mediaSilence(from.media, 5);
        mixer.join();

        int loud = 0, crossings = 0;
        for (short[] fr : heard) {
            long e = 0;
            for (int i = 0; i < 1920; i += 2) e += (long) fr[i] * fr[i];
            if (e / 960 < 1_000_000) continue;              // > ~ -30 dBFS
            loud++;
            for (int i = 2; i < 1920; i += 2) if ((fr[i - 2] < 0) != (fr[i] < 0)) crossings++;
        }
        double freq = loud == 0 ? 0 : crossings / 2.0 / (loud * 0.02);
        int[] after = VoiceNative.mediaStats(to.media);
        String tag = from.id + "->" + to.id + " " + hz + " Hz";
        check(loud >= 40, tag + ": heard " + loud + " loud frames");
        check(Math.abs(freq - hz) < hz * 0.05, tag + ": pitch " + Math.round(freq) + " Hz");
        check(after[3] == before[3], tag + ": no DAVE decrypt failures");
        check(relay.badAead.get() == 0, tag + ": transport AEAD valid");
        if (e2ee) check(relay.daveFrames.get() >= 60 && relay.plainFrames.get() == 0,
                tag + ": relay saw only DAVE frames (" + relay.daveFrames.get() + ")");
        else check(relay.plainFrames.get() >= 60 && relay.daveFrames.get() == 0,
                tag + ": relay saw plain Opus (" + relay.plainFrames.get() + ")");
    }
}
