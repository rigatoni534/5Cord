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
        final AtomicInteger daveFrames = new AtomicInteger(), plainFrames = new AtomicInteger(), badAead = new AtomicInteger(),
                videoPackets = new AtomicInteger(), rtcpPackets = new AtomicInteger(), rtxPackets = new AtomicInteger();
        /** Count down video packets; the one that reaches 0 is dropped. */
        volatile int dropVideo;
        /** Lose every retransmission (RTX), so only a keyframe can repair a loss. */
        volatile boolean dropRtx;
        /** rtpsize AEAD: RTP authenticates header + CSRCs + extension preamble; RTCP its 8-byte header. */
        boolean aeadOk(byte[] b, int n, boolean rtcp) {
            try {
                int aad = rtcp ? 8 : 12 + 4 * (b[0] & 0x0F) + ((b[0] & 0x10) != 0 ? 4 : 0);
                byte[] nonce = new byte[12];
                System.arraycopy(b, n - 4, nonce, 0, 4);
                Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(KEY, "AES"), new GCMParameterSpec(128, nonce));
                c.updateAAD(b, 0, aad);
                c.doFinal(b, aad, n - aad - 4);
                return true;
            } catch (Exception e) {
                return false;
            }
        }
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
                    boolean rtcp = (buf[1] & 0xFF) >= 192 && (buf[1] & 0xFF) <= 223;
                    if (rtcp) rtcpPackets.incrementAndGet();
                    else if ((buf[1] & 0x7F) == 103) {
                        videoPackets.incrementAndGet();
                        if (dropVideo > 0 && --dropVideo == 0) continue;     // lose this one
                    } else if ((buf[1] & 0x7F) == 104) {
                        rtxPackets.incrementAndGet();
                        if (dropRtx) continue;
                    } else inspect(buf, n);
                    if (rtcp || (buf[1] & 0x7F) == 103 || (buf[1] & 0x7F) == 104) {
                        if (!aeadOk(buf, n, rtcp)) badAead.incrementAndGet();
                    }
                    for (Map.Entry<Integer, SocketAddress> e : peers.entrySet()) {
                        if (!e.getValue().equals(p.getSocketAddress())) sock.send(new DatagramPacket(buf, n, e.getValue()));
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

    /** Steady hiss should come out much quieter than it went in. */
    static void denoise(long m, int rate) {
        java.util.Random r = new java.util.Random(7);
        int n = rate / 50;
        double in = 0, out = 0, lp = 0;
        for (int f = 0; f < 150; f++) {                  // 3 s of fan-like hiss (low-passed noise, as a phone mic gives)
            short[] pcm = new short[n];
            for (int i = 0; i < n; i++) { lp = 0.9 * lp + 0.1 * r.nextGaussian() * 800; pcm[i] = (short) lp; }
            double e0 = 0, e1 = 0;
            for (short s : pcm) e0 += s * (double) s;
            int vad = VoiceNative.mediaDenoise(m, pcm, rate);
            if (vad < 0) { check(false, "denoise " + rate + " Hz accepted"); return; }
            for (short s : pcm) e1 += s * (double) s;
            if (f >= 50) { in += e0; out += e1; }
            if (f % 50 == 49) System.out.println("  t=" + (f + 1) / 50.0 + " vad=" + vad + " ratio=" + String.format("%.3f", e1 / e0));       // after it has learned the noise
        }
        double db = 10 * Math.log10(out / in);
        check(db < -10, "RNNoise at " + rate + " Hz takes hiss down " + String.format("%.1f", -db) + " dB");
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

        for (int rate : new int[]{48000, 16000}) {
            long m = VoiceNative.mediaCreate(rate);
            denoise(m, rate);
            VoiceNative.mediaDestroy(m);
        }
        video(relay, a, b);

        // Downgrade: op 21 prepare transition 2 to v0, op 23, op 22 execute.
        a.dave.onPrepareTransition(2, 0);
        b.dave.onPrepareTransition(2, 0);
        check(Integer.valueOf(2).equals(a.take(23)) && Integer.valueOf(2).equals(b.take(23)), "ready for downgrade");
        a.dave.onExecuteTransition(2);
        b.dave.onExecuteTransition(2);
        check(a.dave.version() == 0 && b.dave.version() == 0, "both on DAVE v0 (passthrough)");
        talk(relay, a, b, 520, false);
        webrtcStyle(relay, b);

        // A user leaving drops their decryptor and source.
        b.dave.userLeft(A);
        check(!b.dave.users().contains(A), "op 13 removes the user");

        TestServer.destroy(server);
        for (Client c : new Client[]{a, b}) { c.dave.close(); VoiceNative.mediaDestroy(c.media); }
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }

    static final java.util.Random RNG = new java.util.Random(42);

    static byte[] nal(int header, int len) {
        byte[] b = new byte[4 + len];
        b[3] = 1;
        b[4] = (byte) header;
        // Slice header: first_mb_in_slice, slice_type, pps_id all exp-Golomb "1" (= 0).
        if (len > 1) b[5] = (byte) 0xE0;
        for (int i = 6; i < b.length; i++) b[i] = (byte) (1 + RNG.nextInt(255));   // no start codes inside
        return b;
    }

    static byte[] cat(byte[]... parts) {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        for (byte[] x : parts) o.write(x, 0, x.length);
        return o.toByteArray();
    }

    /**
     * A sends H.264 frames (keyframes with SPS/PPS, FU-A sized slices, small P frames); B must get
     * byte-identical frames out of DAVE. Then a lost packet: B drops until a keyframe, asks for it
     * with RTCP PLI, A's encoder is told, and the next keyframe gets through.
     */
    static void video(Relay relay, Client a, Client b) throws Exception {
        final int VSSRC = 0x33333333;
        VoiceNative.mediaVideoSetup(a.media, VSSRC);
        VoiceNative.mediaVideoRtx(a.media, VSSRC + 1, VSSRC);   // A answers NACKs on ssrc + 1
        VoiceNative.mediaSsrc(b.media, VSSRC, A);               // B finds the RTX stream by the +1 rule
        byte[] sps = {0, 0, 0, 1, 0x67, 0x42, (byte) 0xC0, 0x1F, (byte) 0x8C, 0x68, 0x14, 0x19, 0x60};
        byte[] pps = {0, 0, 0, 1, 0x68, (byte) 0xCE, 0x3C, (byte) 0x80};
        final Map<Integer, byte[]> sentFrames = new ConcurrentHashMap<>();
        final List<byte[]> got = java.util.Collections.synchronizedList(new ArrayList<byte[]>());
        final boolean[] stop = {false};
        Thread rx = new Thread(new Runnable() { @Override public void run() {
            while (!stop[0]) {
                byte[] f = VoiceNative.mediaVideoNext(b.media, 100);
                if (f != null) got.add(f);
            }
        }});
        rx.start();
        int ts = 1000;
        int relayed0 = relay.videoPackets.get();
        for (int i = 0; i < 20; i++, ts += 3000) {
            byte[] f = i % 10 == 0 ? cat(sps, pps, nal(0x65, 6000), nal(0x65, 2500)) : nal(0x41, 200 + RNG.nextInt(2200));
            sentFrames.put(ts, f);
            int pk = VoiceNative.mediaVideoSend(a.media, f, f.length, ts, 1);
            if (i == 0) check(pk >= 9, "keyframe split into " + pk + " RTP packets (FU-A)");
            Thread.sleep(20);
        }
        Thread.sleep(400);
        int ok = 0;
        boolean firstKey = !got.isEmpty() && got.get(0)[8] == 1, rot = true;
        for (byte[] g : got) {
            int fts = ((g[4] & 0xFF) << 24) | ((g[5] & 0xFF) << 16) | ((g[6] & 0xFF) << 8) | (g[7] & 0xFF);
            byte[] want = sentFrames.get(fts);
            byte[] data = java.util.Arrays.copyOfRange(g, 12, g.length);
            if (want != null && java.util.Arrays.equals(want, data)) ok++;
            if (g[9] != 1) rot = false;
        }
        int[] vs = VoiceNative.mediaVideoStats(b.media);
        check(ok == 20 && got.size() == 20, "video: " + ok + "/20 frames arrived byte-identical (" + got.size() + " delivered)");
        check(firstKey, "video: first delivered frame is the keyframe");
        check(rot, "video: orientation (CVO) came through as 90 degrees");
        check(relay.badAead.get() == 0, "video: RTP with header extensions passes transport AEAD");
        check(relay.videoPackets.get() - relayed0 > 20, "video: " + (relay.videoPackets.get() - relayed0) + " packets relayed");

        // Loss, repaired: drop one packet; B NACKs it, A resends it on RTX, nothing is lost.
        got.clear();
        VoiceNative.mediaKeyframeWanted(a.media);
        relay.dropVideo = 2;
        java.util.List<Integer> lossTs = new ArrayList<>();
        for (int i = 0; i < 6; i++, ts += 3000) {
            byte[] f = nal(0x41, 2600);
            sentFrames.put(ts, f);
            lossTs.add(ts);
            VoiceNative.mediaVideoSend(a.media, f, f.length, ts, 1);
            Thread.sleep(60);
        }
        Thread.sleep(300);
        int same = 0;
        for (byte[] g : got) {
            int fts = ((g[4] & 0xFF) << 24) | ((g[5] & 0xFF) << 16) | ((g[6] & 0xFF) << 8) | (g[7] & 0xFF);
            if (lossTs.contains(fts) && java.util.Arrays.equals(sentFrames.get(fts), java.util.Arrays.copyOfRange(g, 12, g.length))) same++;
        }
        int[] sb = VoiceNative.mediaVideoStats(b.media), sa = VoiceNative.mediaVideoStats(a.media);
        check(same == 6, "video: lost packet repaired by NACK + RTX, " + same + "/6 frames intact (B NACKs " + sb[7]
                + ", A resent " + sa[10] + ", B got RTX " + sb[8] + ")");
        check(sb[7] >= 1 && sa[9] >= 1 && sa[10] >= 1 && sb[8] >= 1, "video: NACK went out and the RTX copy came back");
        check(!VoiceNative.mediaKeyframeWanted(a.media), "video: no keyframe needed for a repaired loss");

        // Loss, not repairable (retransmissions lost too): drop the 2nd packet of the next P frame.
        got.clear();
        VoiceNative.mediaKeyframeWanted(a.media);
        relay.dropRtx = true;
        relay.dropVideo = 2;
        for (int i = 0; i < 6; i++, ts += 3000) {
            byte[] f = nal(0x41, 2600);
            sentFrames.put(ts, f);
            VoiceNative.mediaVideoSend(a.media, f, f.length, ts, 1);
            Thread.sleep(60);
        }
        Thread.sleep(600);                                  // NACK retries, then give up
        boolean wanted = VoiceNative.mediaKeyframeWanted(a.media);
        check(wanted, "video: B's PLI reached A's encoder (RTCP sent " + VoiceNative.mediaVideoStats(b.media)[2]
                + ", A got " + VoiceNative.mediaVideoStats(a.media)[3] + ")");
        int before = got.size();
        check(before <= 1, "video: frames after the loss are held back until a keyframe (" + before + " delivered)");
        byte[] k = cat(sps, pps, nal(0x65, 5000));
        sentFrames.put(ts, k);
        VoiceNative.mediaVideoSend(a.media, k, k.length, ts, 0);
        ts += 3000;
        byte[] after = nal(0x41, 700);
        sentFrames.put(ts, after);
        VoiceNative.mediaVideoSend(a.media, after, after.length, ts, 0);
        Thread.sleep(300);
        boolean recovered = got.size() >= before + 2;
        if (recovered) {
            byte[] g = got.get(got.size() - 2);
            recovered = g[8] == 1 && java.util.Arrays.equals(k, java.util.Arrays.copyOfRange(g, 12, g.length));
        }
        check(recovered, "video: keyframe after the PLI restores the picture");
        relay.dropRtx = false;
        stop[0] = true;
        rx.join();
    }

    /** Seal one RTP packet like the SFU would (AES-GCM rtpsize, no extensions). */
    static byte[] rtp(int pt, boolean marker, int seq, int ts, int ssrc, byte[] payload, int nonce) throws Exception {
        return rtp(pt, marker, seq, ts, ssrc, payload, nonce, 0);
    }

    /** With pad > 0: RTP padding (P bit), pad bytes on the end, the last one saying how many. */
    static byte[] rtp(int pt, boolean marker, int seq, int ts, int ssrc, byte[] payload, int nonce, int pad) throws Exception {
        if (pad > 0) {
            byte[] p = new byte[pad];
            p[pad - 1] = (byte) pad;
            payload = cat(payload, p);
        }
        byte[] h = {(byte) (pad > 0 ? 0xA0 : 0x80), (byte) ((marker ? 0x80 : 0) | pt), (byte) (seq >> 8), (byte) seq,
                (byte) (ts >> 24), (byte) (ts >> 16), (byte) (ts >> 8), (byte) ts,
                (byte) (ssrc >> 24), (byte) (ssrc >> 16), (byte) (ssrc >> 8), (byte) ssrc};
        byte[] nb = {(byte) (nonce >> 24), (byte) (nonce >> 16), (byte) (nonce >> 8), (byte) nonce};
        byte[] n12 = new byte[12];
        System.arraycopy(nb, 0, n12, 0, 4);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(KEY, "AES"), new GCMParameterSpec(128, n12));
        c.updateAAD(h);
        byte[] sealed = c.doFinal(payload);
        return cat(h, sealed, nb);
    }

    /**
     * What a desktop (WebRTC) sender produces, unencrypted by DAVE (v0): SPS+PPS in one STAP-A,
     * the IDR in FU-A pieces, delivered out of order. B must rebuild the Annex B frame.
     */
    static void webrtcStyle(Relay relay, Client b) throws Exception {
        int SS = 0x44444444;
        VoiceNative.mediaSsrc(b.media, SS, "1003");
        byte[] sps = {0x67, 0x42, (byte) 0xC0, 0x1F, (byte) 0x8C, 0x68, 0x14, 0x19, 0x60};
        byte[] pps = {0x68, (byte) 0xCE, 0x3C, (byte) 0x80};
        byte[] stap = cat(new byte[]{0x18, 0, (byte) sps.length}, sps, new byte[]{0, (byte) pps.length}, pps);
        byte[] idr = java.util.Arrays.copyOfRange(nal(0x65, 2000), 4, 2004);
        byte[] fu1 = cat(new byte[]{0x7C, (byte) 0x85}, java.util.Arrays.copyOfRange(idr, 1, 1000));
        byte[] fu2 = cat(new byte[]{0x7C, 0x45}, java.util.Arrays.copyOfRange(idr, 1000, idr.length));
        InetSocketAddress to = null;
        // B's address as the relay learned it from IP discovery.
        for (Map.Entry<Integer, SocketAddress> e : relay.peers.entrySet()) if (e.getKey() == b.ssrc) to = (InetSocketAddress) e.getValue();
        byte[][] pk = {rtp(103, false, 500, 9000, SS, stap, 9001), rtp(103, true, 502, 9000, SS, fu2, 9002),
                rtp(103, false, 501, 9000, SS, fu1, 9003)};
        for (byte[] x : pk) relay.sock.send(new DatagramPacket(x, x.length, to));
        byte[] f = VoiceNative.mediaVideoNext(b.media, 1000);
        byte[] want = cat(new byte[]{0, 0, 0, 1}, sps, new byte[]{0, 0, 0, 1}, pps, new byte[]{0, 0, 0, 1}, idr);
        check(f != null && f[8] == 1 && java.util.Arrays.equals(want, java.util.Arrays.copyOfRange(f, 12, f.length)),
                "video: WebRTC-style STAP-A + reordered FU-A rebuilt into one keyframe");
        // A padding-only packet (bandwidth probe) between frames, then a frame that carries padding.
        byte[] pf = java.util.Arrays.copyOfRange(nal(0x41, 300), 4, 304);
        byte[][] pk2 = {rtp(103, false, 503, 9000, SS, new byte[0], 9004, 40), rtp(103, true, 504, 12000, SS, pf, 9005, 3)};
        for (byte[] x : pk2) relay.sock.send(new DatagramPacket(x, x.length, to));
        byte[] g = VoiceNative.mediaVideoNext(b.media, 1000);
        check(g != null && java.util.Arrays.equals(cat(new byte[]{0, 0, 0, 1}, pf), java.util.Arrays.copyOfRange(g, 12, g.length)),
                "video: RTP padding stripped, padding-only packets skipped");
        VoiceNative.mediaVideoClose(b.media);
        check(VoiceNative.mediaVideoNext(b.media, 5000) == null, "video: closing the queue releases a waiting reader");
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
