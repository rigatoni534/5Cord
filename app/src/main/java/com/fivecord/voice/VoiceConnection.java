package com.fivecord.voice;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.util.Log;

import com.fivecord.net.Http;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

/**
 * One voice gateway session (v8): websocket, heartbeats, UDP setup and DAVE. Created by
 * {@link Calls} after the main gateway hands over VOICE_STATE_UPDATE + VOICE_SERVER_UPDATE.
 * All protocol state lives on the "voice" thread; the listener is called on that thread too.
 */
public final class VoiceConnection {
    private static final String TAG = "12Cord/Voice";

    public interface Listener {
        /** Media is flowing: start the mic and speaker. */
        void onConnected(long media, int micRate);
        /** Status line for the call screen ("Connecting…", "Encrypting…"). */
        void onStatus(String status);
        /** DAVE version changed (0 = transport encryption only). */
        void onSecure(int daveVersion);
        /** Someone joined or left the voice session. */
        void onPeers(java.util.Set<String> userIds);
        /** The session is over. fatal: don't retry (kicked, call ended, out of retries). */
        void onClosed(boolean fatal, String reason);
        /** A user's video (camera, or the screen on a stream connection): their ssrcs, empty = off. */
        void onVideo(String userId, int[] ssrcs);
    }

    /** RTP payload types we declare in Select Protocol (the server maps everyone's to these). */
    public static final int PT_OPUS = 120, PT_H264 = 103, PT_RTX = 104;

    /** Tests point this at a mock voice server ("ws://127.0.0.1:port", or "ws://" + the endpoint). */
    public static volatile String urlOverride;

    private final OkHttpClient client;
    private final Handler h;
    private final Listener listener;
    private final String endpoint, serverId, userId, sessionId, token;
    private final long groupId;
    private final int micRate;
    /** A Go Live viewer connection: receive only (no mic, no camera). */
    private final boolean viewer;

    // voice-thread state
    private WebSocket ws;
    private int gen;
    private long seqAck = -1;
    private long hbInterval;
    private boolean acked = true;
    private int resumes;
    private volatile boolean closed;
    private long media;
    private Dave dave;
    private int ssrc;
    private boolean selected;
    private boolean speaking;
    private volatile boolean announced;
    private final Map<Integer, String> ssrcUsers = new HashMap<>();
    // video
    private int videoSsrc, rtxSsrc;
    private boolean videoOn;
    private int videoW = 640, videoH = 480;
    private volatile boolean videoReady;
    private final Map<String, int[]> userVideo = new HashMap<>();

    public VoiceConnection(Context ctx, String endpoint, String serverId, long groupId, String userId,
                           String sessionId, String token, int micRate, boolean viewer, Listener listener) {
        this.client = Http.client(ctx).newBuilder()
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .pingInterval(0, TimeUnit.MILLISECONDS)
                .build();
        this.endpoint = endpoint;
        this.serverId = serverId;
        this.groupId = groupId;
        this.viewer = viewer;
        this.userId = userId;
        this.sessionId = sessionId;
        this.token = token;
        this.micRate = micRate;
        this.listener = listener;
        HandlerThread t = new HandlerThread("voice", Process.THREAD_PRIORITY_URGENT_AUDIO);
        t.start();
        h = new Handler(t.getLooper());
    }

    public void start() {
        h.post(new Runnable() { @Override public void run() { open(false); } });
    }

    public void close() {
        h.post(new Runnable() { @Override public void run() { shutdown(false, "Left the call"); } });
    }

    /** Op 5 Speaking. Called from the mic thread when voice activity starts or stops. */
    public void setSpeaking(final boolean on) {
        h.post(new Runnable() { @Override public void run() {
            if (ssrc == 0 || speaking == on) return;
            speaking = on;
            try {
                JSONObject d = new JSONObject();
                d.put("speaking", on ? 1 : 0);
                d.put("delay", 0);
                d.put("ssrc", ssrc & 0xFFFFFFFFL);
                send(5, d);
                if (on) announced = true;
            } catch (Exception ignored) {}
        }});
    }

    public boolean isClosed() { return closed; }

    /** Whether this session can carry our camera (the server gave us a video stream, codec H.264). */
    public boolean videoReady() { return videoReady; }

    /** Op 12 Video: announce (or clear) our camera stream. Packets may only flow after this. */
    public void setVideo(final boolean on, final int width, final int height) {
        h.post(new Runnable() { @Override public void run() {
            videoOn = on && videoSsrc != 0;
            videoW = width;
            videoH = height;
            sendVideoState();
        }});
    }

    private void sendVideoState() {
        if (media == 0 || ws == null) return;
        try {
            JSONObject d = new JSONObject();
            d.put("audio_ssrc", ssrc & 0xFFFFFFFFL);
            d.put("video_ssrc", videoOn ? videoSsrc & 0xFFFFFFFFL : 0);
            d.put("rtx_ssrc", videoOn ? rtxSsrc & 0xFFFFFFFFL : 0);
            JSONArray streams = new JSONArray();
            if (videoOn) {
                streams.put(new JSONObject().put("type", "video").put("rid", "100")
                        .put("ssrc", videoSsrc & 0xFFFFFFFFL).put("rtx_ssrc", rtxSsrc & 0xFFFFFFFFL)
                        .put("active", true).put("quality", 100)
                        .put("max_bitrate", VideoSender.BITRATE).put("max_framerate", VideoSender.FPS)
                        .put("max_resolution", new JSONObject().put("type", "fixed").put("width", videoW).put("height", videoH)));
            }
            d.put("streams", streams);
            send(12, d);
        } catch (Exception e) { Log.w(TAG, "video state", e); }
    }

    /** True once a Speaking op has gone out; voice may only flow after that. */
    public boolean speakingAnnounced() { return announced; }

    /** Synchronous view for the UI; may lag by a message. */
    public synchronized String userForSsrc(int s) { return ssrcUsers.get(s); }

    // ---- websocket ------------------------------------------------------------

    private void open(final boolean resume) {
        if (closed) return;
        final int myGen = ++gen;
        String o = urlOverride;
        String base = o != null ? (o.endsWith("://") ? o + endpoint : o) : "wss://" + endpoint.replaceAll(":443$", "");
        Request req = new Request.Builder().url(base + "/?v=8").build();
        listener.onStatus(resume ? "Reconnecting…" : "Connecting…");
        ws = client.newWebSocket(req, new WebSocketListener() {
            @Override public void onMessage(WebSocket w, final String text) {
                h.post(new Runnable() { @Override public void run() { if (myGen == gen) onText(text, resume); } });
            }
            @Override public void onMessage(WebSocket w, final ByteString bytes) {
                final byte[] b = bytes.toByteArray();
                h.post(new Runnable() { @Override public void run() { if (myGen == gen) onBinary(b); } });
            }
            @Override public void onClosing(WebSocket w, int code, String reason) { w.close(1000, null); }
            @Override public void onClosed(WebSocket w, final int code, final String reason) {
                h.post(new Runnable() { @Override public void run() { if (myGen == gen) lost(code, reason); } });
            }
            @Override public void onFailure(WebSocket w, final Throwable t, Response r) {
                h.post(new Runnable() { @Override public void run() { if (myGen == gen) lost(-1, String.valueOf(t.getMessage())); } });
            }
        });
    }

    private void lost(int code, String reason) {
        if (closed) return;
        Log.w(TAG, "voice ws closed " + code + " " + reason);
        h.removeCallbacks(heartbeat);
        ws = null;
        // 4014: removed from the channel / call ended. 4006: session gone. 4004: bad token.
        if (code == 4014 || code == 4006 || code == 4004 || code == 4011 || code == 4016) {
            shutdown(true, code == 4014 ? "Disconnected" : "Voice session ended (" + code + ")");
            return;
        }
        if (resumes++ < 5) {
            // Once media is up only a resume keeps the same UDP session; if the server refuses
            // it (4006) the call ends and Calls can rejoin from scratch.
            final boolean resume = media != 0;
            h.postDelayed(new Runnable() { @Override public void run() { open(resume); } }, 1000L * resumes);
        } else {
            shutdown(true, "Lost the voice connection");
        }
    }

    private void shutdown(boolean fatal, String reason) {
        if (closed) return;
        closed = true;
        gen++;
        h.removeCallbacksAndMessages(null);
        if (ws != null) { ws.close(1000, null); ws = null; }
        listener.onClosed(fatal, reason);
        // The listener stops audio before we free the engine it uses.
        if (dave != null) { dave.close(); dave = null; }
        if (media != 0) { VoiceNative.mediaDestroy(media); media = 0; }
        h.getLooper().quitSafely();
    }

    private void send(int op, Object d) {
        if (ws == null) return;
        try {
            JSONObject o = new JSONObject();
            o.put("op", op);
            o.put("d", d);
            ws.send(o.toString());
        } catch (Exception e) { Log.w(TAG, "send", e); }
    }

    private void sendBinary(int op, byte[] payload) {
        if (ws == null) return;
        byte[] b = new byte[payload.length + 1];
        b[0] = (byte) op;
        System.arraycopy(payload, 0, b, 1, payload.length);
        ws.send(ByteString.of(b));
    }

    private final Runnable heartbeat = new Runnable() { @Override public void run() {
        if (ws == null) return;
        if (!acked) {                     // zombie connection
            Log.w(TAG, "voice heartbeat not acked");
            ws.cancel();
            return;
        }
        acked = false;
        try {
            JSONObject d = new JSONObject();
            d.put("t", System.currentTimeMillis());
            d.put("seq_ack", seqAck);
            send(3, d);
        } catch (Exception ignored) {}
        h.postDelayed(this, hbInterval);
    }};

    private void onText(String text, boolean resume) {
        JSONObject o;
        try { o = new JSONObject(text); } catch (Exception e) { return; }
        if (o.has("seq")) seqAck = o.optLong("seq", seqAck);
        int op = o.optInt("op", -1);
        JSONObject d = o.optJSONObject("d");
        try {
            switch (op) {
                case 8: hello(d, resume); break;
                case 2: ready(d); break;
                case 4: sessionDescription(d); break;
                case 6: acked = true; break;
                case 9: resumes = 0; listener.onStatus(null); break;
                case 5: speakingFrom(d); break;
                case 11: {
                    JSONArray ids = d.optJSONArray("user_ids");
                    for (int i = 0; ids != null && i < ids.length(); i++) {
                        if (dave != null) dave.userJoined(ids.optString(i));
                    }
                    peers();
                    break;
                }
                case 13: {
                    String uid = d.optString("user_id", null);
                    if (dave != null) dave.userLeft(uid);
                    synchronized (this) { while (ssrcUsers.values().remove(uid)) { /* every ssrc of theirs */ } }
                    if (userVideo.remove(uid) != null) listener.onVideo(uid, new int[0]);
                    peers();
                    break;
                }
                case 12: videoFrom(d); break;
                case 14: {
                    String vc = d.optString("video_codec", null);
                    if (vc != null && !"H264".equalsIgnoreCase(vc)) videoReady = false;
                    break;
                }
                case 21: dave.onPrepareTransition(d.optInt("transition_id"), d.optInt("protocol_version")); secure(); break;
                case 22: dave.onExecuteTransition(d.optInt("transition_id")); secure(); break;
                case 24: dave.onPrepareEpoch(d.optLong("epoch"), d.optInt("protocol_version")); break;
                default: break;
            }
        } catch (Exception e) {
            Log.w(TAG, "voice op " + op, e);
        }
    }

    private void onBinary(byte[] b) {
        if (b.length < 3 || dave == null) return;
        seqAck = ((b[0] & 0xFF) << 8) | (b[1] & 0xFF);
        int op = b[2] & 0xFF;
        try {
            switch (op) {
                case 25: dave.onExternalSender(slice(b, 3)); break;
                case 27: dave.onProposals(slice(b, 3)); break;
                case 29: case 30: {
                    if (b.length < 5) return;
                    int tid = ((b[3] & 0xFF) << 8) | (b[4] & 0xFF);
                    if (op == 29) dave.onAnnounceCommit(tid, slice(b, 5));
                    else dave.onWelcome(tid, slice(b, 5));
                    secure();
                    break;
                }
                default: break;
            }
        } catch (Exception e) {
            Log.w(TAG, "voice binary op " + op, e);
        }
    }

    private static byte[] slice(byte[] b, int from) {
        byte[] r = new byte[b.length - from];
        System.arraycopy(b, from, r, 0, r.length);
        return r;
    }

    private void hello(JSONObject d, boolean resume) throws Exception {
        hbInterval = (long) d.optDouble("heartbeat_interval", 13750);
        acked = true;
        h.removeCallbacks(heartbeat);
        h.postDelayed(heartbeat, hbInterval);
        JSONObject p = new JSONObject();
        p.put("server_id", serverId);
        p.put("session_id", sessionId);
        p.put("token", token);
        if (resume) {
            p.put("seq_ack", seqAck);
            send(7, p);
        } else {
            p.put("user_id", userId);
            p.put("max_dave_protocol_version", Dave.maxVersion());
            p.put("video", true);
            JSONArray st = new JSONArray();
            if (!viewer) st.put(new JSONObject().put("type", "video").put("rid", "100").put("quality", 100));
            p.put("streams", st);
            send(0, p);
        }
    }

    private void ready(JSONObject d) {
        ssrc = (int) d.optLong("ssrc");
        final String ip = d.optString("ip");
        final int port = d.optInt("port");
        JSONArray modes = d.optJSONArray("modes");
        String mode = null;
        for (int i = 0; modes != null && i < modes.length(); i++) {
            String m = modes.optString(i);
            if ("aead_aes256_gcm_rtpsize".equals(m)) { mode = m; break; }
            if ("aead_xchacha20_poly1305_rtpsize".equals(m)) mode = m;
        }
        if (mode == null) { shutdown(true, "No supported voice encryption"); return; }
        final String chosen = mode;
        JSONArray streams = d.optJSONArray("streams");
        for (int i = 0; streams != null && i < streams.length() && !viewer; i++) {
            JSONObject so = streams.optJSONObject(i);
            if (so == null || so.optLong("ssrc") == 0) continue;
            videoSsrc = (int) so.optLong("ssrc");
            rtxSsrc = so.has("rtx_ssrc") ? (int) so.optLong("rtx_ssrc") : videoSsrc + 1;
            break;
        }
        if (media == 0) {
            media = VoiceNative.mediaCreate(micRate);
            if (media == 0) { shutdown(true, "Couldn't start the voice engine"); return; }
            dave = new Dave(media, userId, groupId, new Dave.Out() {
                @Override public void binary(int op, byte[] payload) { sendBinary(op, payload); }
                @Override public void transitionReady(int tid) { jsonTid(23, tid); }
                @Override public void invalidCommitWelcome(int tid) { jsonTid(31, tid); }
            });
        }
        listener.onStatus("Finding a route…");
        final long m = media;
        final int myGen = gen;
        final int s = ssrc;
        // IP discovery blocks for up to a few seconds; keep the websocket thread free.
        new Thread(new Runnable() { @Override public void run() {
            final String self = VoiceNative.mediaConnect(m, ip, port, s);
            h.post(new Runnable() { @Override public void run() {
                if (myGen != gen || closed) return;
                if (self == null) { shutdown(true, "Couldn't reach the voice server (UDP blocked?)"); return; }
                selectProtocol(self, chosen);
            }});
        }}, "voice-discovery").start();
    }

    private void selectProtocol(String self, String mode) {
        if (selected) return;                  // Select Protocol goes once per session
        selected = true;
        int colon = self.lastIndexOf(':');
        try {
            JSONObject data = new JSONObject();
            data.put("address", self.substring(0, colon));
            data.put("port", Integer.parseInt(self.substring(colon + 1)));
            data.put("mode", mode);
            JSONObject d = new JSONObject();
            d.put("protocol", "udp");
            d.put("data", data);
            JSONArray codecs = new JSONArray();
            codecs.put(new JSONObject().put("name", "opus").put("type", "audio").put("priority", 1000)
                    .put("payload_type", PT_OPUS));
            // H.264 only: the Galaxy S4 (and nearly every phone) decodes and encodes it in hardware.
            codecs.put(new JSONObject().put("name", "H264").put("type", "video").put("priority", 1000)
                    .put("payload_type", PT_H264).put("rtx_payload_type", PT_RTX)
                    .put("encode", !viewer).put("decode", true));
            d.put("codecs", codecs);
            send(1, d);
            listener.onStatus("Securing the call…");
        } catch (Exception e) {
            shutdown(true, "Bad discovery reply");
        }
    }

    private void sessionDescription(JSONObject d) {
        JSONArray k = d.optJSONArray("secret_key");
        if (k == null) return;
        byte[] key = new byte[k.length()];
        for (int i = 0; i < key.length; i++) key[i] = (byte) k.optInt(i);
        if (!VoiceNative.mediaStart(media, d.optString("mode"), key)) {
            shutdown(true, "Voice encryption setup failed");
            return;
        }
        resumes = 0;
        dave.onSelectProtocolAck(d.optInt("dave_protocol_version", 0));
        secure();
        String vc = d.optString("video_codec", "H264");
        if (videoSsrc != 0 && "H264".equalsIgnoreCase(vc)) {
            VoiceNative.mediaVideoSetup(media, videoSsrc);
            VoiceNative.mediaVideoRtx(media, rtxSsrc, videoSsrc);     // answer NACKs with RTX copies
            videoReady = true;
        }
        // A viewer has no mic, but the server wants one Speaking before it sends us anything.
        if (viewer) {
            try { send(5, new JSONObject().put("speaking", 0).put("delay", 0).put("ssrc", ssrc & 0xFFFFFFFFL)); }
            catch (Exception ignored) {}
        }
        // Op 12 has to go out before any video flows either way; then ask for everyone's video.
        sendVideoState();
        try { send(15, new JSONObject().put("any", 100)); } catch (Exception ignored) {}
        listener.onStatus(null);
        listener.onConnected(media, micRate);
        // Video states that came before we were connected (the streamer's, typically): tell again.
        for (Map.Entry<String, int[]> e : new HashMap<>(userVideo).entrySet()) listener.onVideo(e.getKey(), e.getValue());
    }

    private void speakingFrom(JSONObject d) {
        String uid = d.optString("user_id", null);
        if (uid == null || !d.has("ssrc")) return;
        int s = (int) d.optLong("ssrc");
        synchronized (this) { ssrcUsers.put(s, uid); }
        VoiceNative.mediaSsrc(media, s, uid);
        if (dave != null && !dave.users().contains(uid)) { dave.userJoined(uid); peers(); }
    }

    /** Op 12 from the server: someone's camera (or the shared screen) started, changed or stopped. */
    private void videoFrom(JSONObject d) {
        String uid = d.optString("user_id", null);
        if (uid == null || uid.equals(userId)) return;
        java.util.LinkedHashSet<Integer> ids = new java.util.LinkedHashSet<>();
        boolean anyActive = false;
        JSONArray streams = d.optJSONArray("streams");
        for (int i = 0; streams != null && i < streams.length(); i++) {
            JSONObject so = streams.optJSONObject(i);
            if (so == null || so.optLong("ssrc") == 0) continue;
            if (so.optBoolean("active", true)) { anyActive = true; ids.add((int) so.optLong("ssrc")); }
            // Where their retransmissions (RTX) come from, so lost packets can be asked for again.
            if (so.optLong("rtx_ssrc") != 0 && media != 0) {
                VoiceNative.mediaVideoRtx(media, (int) so.optLong("rtx_ssrc"), (int) so.optLong("ssrc"));
            }
        }
        int vs = (int) d.optLong("video_ssrc");
        if (vs != 0 && (streams == null || streams.length() == 0 || anyActive)) ids.add(vs);
        if (vs == 0 && !anyActive) ids.clear();
        int[] arr = new int[ids.size()];
        int k = 0;
        for (int x : ids) {
            arr[k++] = x;
            synchronized (this) { ssrcUsers.put(x, uid); }
            if (media != 0) VoiceNative.mediaSsrc(media, x, uid);
        }
        if (dave != null && !dave.users().contains(uid)) { dave.userJoined(uid); peers(); }
        int[] old = userVideo.get(uid);
        if (old != null && java.util.Arrays.equals(old, arr)) return;
        if (arr.length == 0) userVideo.remove(uid); else userVideo.put(uid, arr);
        listener.onVideo(uid, arr);
    }

    private void jsonTid(int op, int tid) {
        try {
            JSONObject d = new JSONObject();
            d.put("transition_id", tid);
            send(op, d);
        } catch (Exception ignored) {}
    }

    private int lastSecure = -1;
    private void secure() {
        if (dave == null || dave.version() == lastSecure) return;
        lastSecure = dave.version();
        listener.onSecure(lastSecure);
    }

    private void peers() {
        if (dave != null) listener.onPeers(new java.util.LinkedHashSet<>(dave.users()));
    }
}
