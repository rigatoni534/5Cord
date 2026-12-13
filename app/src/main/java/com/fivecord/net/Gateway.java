package com.fivecord.net;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import com.fivecord.Store;
import com.fivecord.model.Channel;
import com.fivecord.model.Emoji;
import com.fivecord.model.Guild;
import com.fivecord.model.Message;
import com.fivecord.model.Role;
import com.fivecord.model.User;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

/**
 * Discord gateway v9 with zlib-stream transport compression.
 * All protocol logic runs on one HandlerThread; parsed results are posted to
 * the main thread and applied to {@link Store}.
 */
public final class Gateway {
    private static final String TAG = "12Cord/Gateway";
    private static final String DEFAULT_URL = "wss://gateway.discord.gg";
    // GUILDS | GUILD_MESSAGES | DIRECT_MESSAGES | MESSAGE_CONTENT
    // GUILDS, GUILD_EMOJIS_AND_STICKERS, GUILD_MESSAGES, GUILD_MESSAGE_REACTIONS, GUILD_MESSAGE_TYPING,
    // DIRECT_MESSAGES, DIRECT_MESSAGE_REACTIONS, DIRECT_MESSAGE_TYPING, MESSAGE_CONTENT
    private static final int INTENTS = (1) | (1 << 3) | (1 << 9) | (1 << 10) | (1 << 11) | (1 << 12) | (1 << 13) | (1 << 14) | (1 << 15);
    // DEDUPE_USER_OBJECTS: users are sent once in READY.users instead of per channel.
    private static final int CAPABILITIES = 1 << 4;
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final byte[] ZLIB_SUFFIX = {0, 0, (byte) 0xff, (byte) 0xff};

    public interface Events {
        /** Main thread: token rejected by the gateway (close 4004). */
        void onAuthFailed();
        /** Main thread: a message arrived (for notifications). */
        void onMessage(Message m);
        /** Gateway thread: a trimmed READY worth saving for offline use. Don't block. */
        void onReadyForCache(String userId, JSONObject trimmed);
    }

    private final Context ctx;
    private final Store store;
    private final Events events;
    private final Handler h;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random();

    // --- state below is only touched on the gateway thread ---
    private WebSocket ws;
    private int gen;
    private String token;
    private volatile String sessionId;
    private String resumeUrl;
    private long seq = -1;
    private long hbInterval;
    private boolean acked = true;
    private long lastHeartbeat;
    private long backoff = 1000;
    private boolean wantConnected;
    private boolean useIntents = false;
    private boolean networkUp = true;
    private Inflater inflater;
    private final ByteArrayOutputStream zbuf = new ByteArrayOutputStream(64 * 1024);
    private final byte[] inflateChunk = new byte[32 * 1024];
    private final Set<String> requestedMembers = new HashSet<>();
    private String myId;
    private String lastSubscribed;

    public Gateway(Context ctx, Store store, Events events) {
        this.ctx = ctx.getApplicationContext();
        this.store = store;
        this.events = events;
        HandlerThread t = new HandlerThread("gateway", Process.THREAD_PRIORITY_BACKGROUND);
        t.start();
        h = new Handler(t.getLooper());
    }

    // ---- public API (any thread) ----------------------------------------

    public void connect(final String tok) {
        h.post(new Runnable() { @Override public void run() {
            if (tok == null) return;
            if (!tok.equals(token)) { sessionId = null; resumeUrl = null; seq = -1; requestedMembers.clear(); }
            token = tok;
            wantConnected = true;
            if (ws == null) { h.removeCallbacks(reconnect); open(); }
        }});
    }

    /** Whether to send a minimal intents set in IDENTIFY (takes effect on next identify). */
    public void setUseIntents(final boolean use) {
        h.post(new Runnable() { @Override public void run() { useIntents = use; } });
    }

    /** Drop the session and identify again (e.g. after changing intents). */
    public void reidentify() {
        h.post(new Runnable() { @Override public void run() {
            sessionId = null; resumeUrl = null; seq = -1;
            closeSocket(1000);
            if (wantConnected) { backoff = 500; scheduleReconnect("Reconnecting…"); }
        }});
    }

    /** Full disconnect, session discarded (logout). */
    public void disconnect() {
        h.post(new Runnable() { @Override public void run() {
            wantConnected = false;
            token = null; sessionId = null; resumeUrl = null; seq = -1;
            h.removeCallbacks(reconnect);
            closeSocket(1000);
            postState(Store.ConnState.DISCONNECTED, null);
        }});
    }

    /** Disconnect but keep the session so we can RESUME later (app in background). */
    public void pause() {
        h.post(new Runnable() { @Override public void run() {
            wantConnected = false;
            h.removeCallbacks(reconnect);
            closeSocket(4000);
            postState(Store.ConnState.DISCONNECTED, "Paused");
        }});
    }

    public void onNetworkChanged(final boolean up) {
        h.post(new Runnable() { @Override public void run() {
            boolean was = networkUp;
            networkUp = up;
            if (up && !was && wantConnected && ws == null) {
                h.removeCallbacks(reconnect);
                backoff = 1000;
                open();
            } else if (!up) {
                postState(Store.ConnState.DISCONNECTED, "No network");
            }
        }});
    }

    /** Called by the keep-alive alarm: send a heartbeat if one is due (device may have slept). */
    public void heartbeatIfDue() {
        h.post(new Runnable() { @Override public void run() {
            if (ws != null && hbInterval > 0 && SystemClock.elapsedRealtime() - lastHeartbeat >= hbInterval * 9 / 10) {
                h.removeCallbacks(heartbeat);
                heartbeat.run();
            } else if (ws == null && wantConnected) {
                h.removeCallbacks(reconnect);
                open();
            }
        }});
    }

    public long heartbeatInterval() { return hbInterval; }

    /** Ask for nick/roles of the given users (op 8, ≤100 ids, de-duplicated). */
    public void requestMembers(final String guildId, final Collection<String> userIds) {
        final List<String> ids = new ArrayList<>(userIds);
        h.post(new Runnable() { @Override public void run() {
            if (ws == null || guildId == null) return;
            JSONArray arr = new JSONArray();
            for (String id : ids) {
                if (arr.length() >= 100) break;
                if (requestedMembers.add(guildId + ":" + id)) arr.put(id);
            }
            if (arr.length() == 0) return;
            try {
                JSONObject d = new JSONObject();
                d.put("guild_id", guildId);
                d.put("user_ids", arr);
                d.put("presences", false);
                send(8, d);
            } catch (Exception e) { Log.w(TAG, "op8", e); }
        }});
    }

    /** Ask for up to 10 members whose name starts with query (the client's @mention lookup). */
    public void searchMembers(final String guildId, final String query) {
        h.post(new Runnable() { @Override public void run() {
            if (ws == null || guildId == null) return;
            try {
                JSONObject d = new JSONObject();
                d.put("guild_id", new JSONArray().put(guildId));
                d.put("query", query);
                d.put("limit", 10);
                d.put("presences", false);
                send(8, d);
            } catch (Exception e) { Log.w(TAG, "op8 query", e); }
        }});
    }

    /**
     * Subscribe to a channel's member sidebar, typing, activities and threads (op 37 "guild
     * subscriptions bulk", which replaced op 14 in the official clients). ranges: how many
     * blocks of 100 rows to keep (max 3).
     */
    public void requestMemberList(final String guildId, final String channelId, final int blocks) {
        h.post(new Runnable() { @Override public void run() {
            if (ws == null) return;
            try {
                JSONArray ranges = new JSONArray();
                for (int i = 0; i < Math.min(3, Math.max(1, blocks)); i++) ranges.put(new JSONArray().put(i * 100).put(i * 100 + 99));
                JSONObject g = new JSONObject();
                g.put("typing", true);
                g.put("activities", true);
                g.put("threads", true);
                if (channelId != null) g.put("channels", new JSONObject().put(channelId, ranges));
                send(37, new JSONObject().put("subscriptions", new JSONObject().put(guildId, g)));
                lastSubscribed = guildId;
            } catch (Exception e) { Log.w(TAG, "op37", e); }
        }});
    }

    /** Ask for a channel's member and online counts (op 39 → CHANNEL_MEMBER_COUNT_UPDATE). */
    public void requestChannelCounts(final String guildId, final String channelId) {
        h.post(new Runnable() { @Override public void run() {
            if (ws == null || guildId == null || channelId == null) return;
            try {
                send(39, new JSONObject().put("guild_id", guildId).put("channel_id", channelId));
            } catch (Exception e) { Log.w(TAG, "op39", e); }
        }});
    }

    // ---- connection lifecycle (gateway thread) --------------------------

    private final Runnable reconnect = new Runnable() { @Override public void run() {
        if (wantConnected && ws == null) open();
    }};

    private void open() {
        if (token == null) return;
        if (!networkUp) { postState(Store.ConnState.DISCONNECTED, "No network"); return; }
        final int myGen = ++gen;
        if (inflater != null) inflater.end();
        inflater = new Inflater();
        zbuf.reset();
        acked = true;
        String base = (sessionId != null && resumeUrl != null) ? resumeUrl : DEFAULT_URL;
        String url = base + "/?v=9&encoding=json&compress=zlib-stream";
        postState(Store.ConnState.CONNECTING, sessionId != null ? "Resuming…" : "Connecting…");
        Request req = new Request.Builder().url(url).header("User-Agent", Http.USER_AGENT).build();
        try {
            ws = Http.client(ctx).newWebSocket(req, new WebSocketListener() {
                @Override public void onMessage(WebSocket w, final ByteString bytes) {
                    final byte[] b = bytes.toByteArray();
                    h.post(new Runnable() { @Override public void run() { if (myGen == gen) onBinary(b); } });
                }
                @Override public void onMessage(WebSocket w, final String text) {
                    h.post(new Runnable() { @Override public void run() { if (myGen == gen) onText(text); } });
                }
                @Override public void onClosing(WebSocket w, int code, String reason) {
                    w.close(code == 1000 ? 1000 : 4000, null);
                    closed(myGen, code, reason);
                }
                @Override public void onClosed(WebSocket w, int code, String reason) { closed(myGen, code, reason); }
                @Override public void onFailure(WebSocket w, Throwable t, Response r) {
                    Log.w(TAG, "socket failure: " + t);
                    closed(myGen, -1, String.valueOf(t.getMessage()));
                }
            });
        } catch (RuntimeException e) {
            Log.e(TAG, "open failed", e);
            ws = null;
            scheduleReconnect("Connection failed");
        }
    }

    private void closed(final int myGen, final int code, final String reason) {
        h.post(new Runnable() { @Override public void run() {
            if (myGen != gen) return;
            gen++; // ignore any further callbacks from this socket
            ws = null;
            h.removeCallbacks(heartbeat);
            Log.i(TAG, "closed " + code + " " + reason);
            handleClose(code);
        }});
    }

    private void handleClose(int code) {
        switch (code) {
            case 4004: // authentication failed
                wantConnected = false;
                sessionId = null;
                postState(Store.ConnState.DISCONNECTED, "Token rejected");
                main.post(new Runnable() { @Override public void run() { events.onAuthFailed(); } });
                return;
            case 4013: case 4014: // invalid / disallowed intents -> retry without
                if (useIntents) { useIntents = false; sessionId = null; seq = -1; backoff = 1000; scheduleReconnect("Reconnecting…"); return; }
                wantConnected = false;
                postState(Store.ConnState.DISCONNECTED, "Gateway refused connection (" + code + ")");
                return;
            case 4010: case 4011: case 4012:
                wantConnected = false;
                postState(Store.ConnState.DISCONNECTED, "Gateway refused connection (" + code + ")");
                return;
            case 4007: case 4009: // invalid seq / session timed out
                sessionId = null; seq = -1; resumeUrl = null;
                break;
            case 4008: // rate limited
                backoff = Math.max(backoff, 30000);
                break;
            default:
        }
        if (wantConnected) scheduleReconnect(networkUp ? "Reconnecting…" : "No network");
        else postState(Store.ConnState.DISCONNECTED, null);
    }

    private void scheduleReconnect(String why) {
        postState(Store.ConnState.DISCONNECTED, why);
        if (!wantConnected) return;
        long delay = backoff + rnd.nextInt(1000);
        backoff = Math.min(backoff * 2, 60000);
        h.removeCallbacks(reconnect);
        h.postDelayed(reconnect, delay);
    }

    private void closeSocket(int code) {
        h.removeCallbacks(heartbeat);
        if (ws != null) {
            gen++;
            try { ws.close(code, null); } catch (Exception ignored) {}
            ws = null;
        }
    }

    // ---- incoming --------------------------------------------------------

    private void onBinary(byte[] b) {
        zbuf.write(b, 0, b.length);
        int n = zbuf.size();
        if (n < 4) return;
        byte[] all = zbuf.toByteArray();
        for (int i = 0; i < 4; i++) if (all[n - 4 + i] != ZLIB_SUFFIX[i]) return; // message continues in next frame
        zbuf.reset();
        inflater.setInput(all, 0, n);
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(1024, n * 4));
        try {
            while (true) {
                int r = inflater.inflate(inflateChunk);
                if (r > 0) out.write(inflateChunk, 0, r);
                if (r == 0) break; // needs more input (end of this message)
            }
        } catch (DataFormatException e) {
            Log.e(TAG, "inflate failed", e);
            closeSocket(4000);
            scheduleReconnect("Reconnecting…");
            return;
        }
        onText(new String(out.toByteArray(), UTF8));
    }

    private void onText(String text) {
        JSONObject o;
        try { o = new JSONObject(text); } catch (Exception e) { Log.w(TAG, "bad json", e); return; }
        text = null; // allow GC of the big READY string asap
        int op = o.optInt("op", -1);
        switch (op) {
            case 10: { // HELLO
                hbInterval = o.optJSONObject("d").optLong("heartbeat_interval", 41250);
                h.removeCallbacks(heartbeat);
                h.postDelayed(heartbeat, (long) (hbInterval * rnd.nextDouble()));
                if (sessionId != null && seq >= 0) resume(); else identify();
                break;
            }
            case 11: acked = true; break;
            case 1: h.removeCallbacks(heartbeat); heartbeat.run(); break;
            case 7: // RECONNECT
                closeSocket(4000);
                backoff = 500;
                scheduleReconnect("Reconnecting…");
                break;
            case 9: { // INVALID SESSION
                boolean resumable = o.optBoolean("d", false);
                if (!resumable) { sessionId = null; seq = -1; resumeUrl = null; }
                closeSocket(4000);
                backoff = 1000 + rnd.nextInt(4000);
                scheduleReconnect("Reconnecting…");
                break;
            }
            case 0: {
                if (!o.isNull("s")) seq = o.optLong("s", seq);
                String t = o.optString("t");
                Object d = o.opt("d");
                try {
                    if (d instanceof JSONObject) dispatch(t, (JSONObject) d);
                    else if (d instanceof JSONArray && "SESSIONS_REPLACE".equals(t)) sessionsReplace((JSONArray) d);
                } catch (Exception e) {
                    Log.e(TAG, "dispatch " + t + " failed", e);
                }
                break;
            }
            default:
        }
    }

    private final Runnable heartbeat = new Runnable() { @Override public void run() {
        if (ws == null) return;
        if (!acked) { // zombied connection: no ACK since last beat
            Log.w(TAG, "heartbeat not acked, reconnecting");
            closeSocket(4000);
            scheduleReconnect("Reconnecting…");
            return;
        }
        acked = false;
        lastHeartbeat = SystemClock.elapsedRealtime();
        send(1, seq >= 0 ? (Object) seq : JSONObject.NULL);
        h.postDelayed(this, hbInterval);
    }};

    private void identify() {
        try {
            JSONObject props = new JSONObject();
            props.put("os", "Android");
            props.put("browser", "12Cord");
            props.put("device", Build.MODEL);
            props.put("system_locale", Locale.getDefault().toString().replace('_', '-'));
            props.put("os_version", Build.VERSION.RELEASE);
            JSONObject d = new JSONObject();
            d.put("token", token);
            d.put("capabilities", CAPABILITIES);
            d.put("properties", props);
            d.put("compress", false);
            // What the official clients send: no intents for user accounts, the default
            // large_threshold, and an "unknown" presence so the server keeps the saved status.
            d.put("large_threshold", 250);
            d.put("presence", new JSONObject().put("status", "unknown").put("since", 0)
                    .put("activities", new JSONArray()).put("afk", false));
            JSONObject cs = new JSONObject();
            cs.put("guild_versions", new JSONObject());
            d.put("client_state", cs);
            if (useIntents) d.put("intents", INTENTS);
            send(2, d);
        } catch (Exception e) { Log.e(TAG, "identify", e); }
    }

    private void resume() {
        try {
            JSONObject d = new JSONObject();
            d.put("token", token);
            d.put("session_id", sessionId);
            d.put("seq", seq);
            send(6, d);
        } catch (Exception e) { Log.e(TAG, "resume", e); }
    }

    /** Tests: when set, voice and stream ops sent (or that would be sent) are recorded here. */
    public static volatile java.util.List<String> testLog;

    private void send(int op, Object d) {
        java.util.List<String> log = testLog;
        if (log != null && (op == 4 || op == 19 || op == 20)) log.add(op + " " + d);
        if (ws == null) return;
        try {
            JSONObject o = new JSONObject();
            o.put("op", op);
            o.put("d", d);
            ws.send(o.toString());
        } catch (Exception e) { Log.w(TAG, "send", e); }
    }

    // ---- dispatch events --------------------------------------------------

    /** Tests: feed an event as if it came from the gateway (the gateway itself is off in tests). */
    public void dispatchForTests(String t, JSONObject d) { dispatch(t, d); }

    private void dispatch(String t, JSONObject d) {
        switch (t) {
            case "READY": onReady(d); break;
            case "RESUMED":
                backoff = 1000;
                postState(Store.ConnState.CONNECTED, null);
                break;
            case "GUILD_CREATE": {
                final Guild g = Guild.parse(d);
                if (myId != null) findSelfMember(g, d.optJSONArray("members"), myId);
                main.post(new Runnable() { @Override public void run() { store.guildCreate(g); } });
                break;
            }
            case "GUILD_UPDATE": {
                final Guild g = Guild.parse(d);
                main.post(new Runnable() { @Override public void run() { store.guildUpdate(g); } });
                break;
            }
            case "GUILD_DELETE": {
                final String id = d.optString("id");
                final boolean un = d.optBoolean("unavailable", false);
                main.post(new Runnable() { @Override public void run() { store.guildDelete(id, un); } });
                break;
            }
            case "GUILD_ROLE_CREATE": case "GUILD_ROLE_UPDATE": {
                final String gid = d.optString("guild_id");
                final Role r = Role.parse(d.optJSONObject("role"));
                main.post(new Runnable() { @Override public void run() { store.roleUpdate(gid, r, null); } });
                break;
            }
            case "GUILD_ROLE_DELETE": {
                final String gid = d.optString("guild_id");
                final String rid = d.optString("role_id");
                main.post(new Runnable() { @Override public void run() { store.roleUpdate(gid, null, rid); } });
                break;
            }
            case "GUILD_MEMBER_UPDATE": {
                JSONObject u = d.optJSONObject("user");
                if (u != null && u.optString("id").equals(myId)) {
                    final String gid = d.optString("guild_id");
                    final String nick = User.str(d, "nick");
                    final List<String> roles = strings(d.optJSONArray("roles"));
                    main.post(new Runnable() { @Override public void run() { store.selfMember(gid, nick, roles); } });
                }
                break;
            }
            case "CHANNEL_CREATE": case "CHANNEL_UPDATE": {
                final Channel c = Channel.parse(d, null);
                main.post(new Runnable() { @Override public void run() { store.channelUpsert(c); } });
                break;
            }
            case "THREAD_CREATE": case "THREAD_UPDATE": {
                final Channel c = Channel.parse(d, null);
                main.post(new Runnable() { @Override public void run() { store.threadUpsert(c); } });
                break;
            }
            case "THREAD_DELETE": {
                final String id = d.optString("id");
                main.post(new Runnable() { @Override public void run() { store.channelDelete(id); } });
                break;
            }
            case "THREAD_LIST_SYNC": {
                final String gid = d.optString("guild_id");
                final List<String> parents = d.has("channel_ids") ? strings(d.optJSONArray("channel_ids")) : null;
                final List<Channel> threads = new ArrayList<>();
                java.util.Set<String> mine = new java.util.HashSet<>();
                JSONArray mem = d.optJSONArray("members");
                if (mem != null) for (int i = 0; i < mem.length(); i++) {
                    JSONObject m = mem.optJSONObject(i);
                    if (m != null) mine.add(m.optString("id"));
                }
                JSONArray ta = d.optJSONArray("threads");
                if (ta != null) for (int i = 0; i < ta.length(); i++) {
                    JSONObject to = ta.optJSONObject(i);
                    if (to == null) continue;
                    Channel c = Channel.parse(to, gid);
                    if (mine.contains(c.id)) c.joined = true;
                    threads.add(c);
                }
                main.post(new Runnable() { @Override public void run() { store.threadListSync(gid, parents, threads); } });
                break;
            }
            case "THREAD_MEMBER_UPDATE": {
                final String tid = d.optString("id");
                main.post(new Runnable() { @Override public void run() { store.threadMembership(tid, true); } });
                break;
            }
            case "THREAD_MEMBERS_UPDATE": {
                final String tid = d.optString("id");
                final String me = store.me != null ? store.me.id : null;
                if (me == null) break;
                Boolean change = null;
                JSONArray added = d.optJSONArray("added_members");
                if (added != null) for (int i = 0; i < added.length(); i++) {
                    JSONObject m = added.optJSONObject(i);
                    if (m != null && me.equals(User.str(m, "user_id"))) change = true;
                }
                JSONArray removed = d.optJSONArray("removed_member_ids");
                if (removed != null) for (int i = 0; i < removed.length(); i++) if (me.equals(removed.optString(i))) change = false;
                if (change == null) break;
                final boolean joined = change;
                main.post(new Runnable() { @Override public void run() { store.threadMembership(tid, joined); } });
                break;
            }
            case "CHANNEL_DELETE": {
                final String id = d.optString("id");
                main.post(new Runnable() { @Override public void run() { store.channelDelete(id); } });
                break;
            }
            case "MESSAGE_CREATE": {
                final Message m = Message.parse(d);
                main.post(new Runnable() { @Override public void run() {
                    store.messageCreate(m);
                    events.onMessage(m);
                }});
                break;
            }
            case "MESSAGE_UPDATE": {
                final Message m = Message.parse(d);
                final boolean hasContent = d.has("content");
                main.post(new Runnable() { @Override public void run() { store.messageUpdate(m, hasContent); } });
                break;
            }
            case "MESSAGE_DELETE": {
                final String cid = d.optString("channel_id");
                final String id = d.optString("id");
                main.post(new Runnable() { @Override public void run() { store.messageDelete(cid, id); } });
                break;
            }
            case "MESSAGE_DELETE_BULK": {
                final String cid = d.optString("channel_id");
                final List<String> ids = strings(d.optJSONArray("ids"));
                main.post(new Runnable() { @Override public void run() {
                    for (String id : ids) store.messageDelete(cid, id);
                }});
                break;
            }
            case "SAVED_MESSAGE_CREATE": {
                // a reminder set here or on another device: alarm on this phone too
                final JSONObject sm = d;
                main.post(new Runnable() { @Override public void run() { com.fivecord.Reminders.fromSaved(ctx, sm); } });
                break;
            }
            case "SAVED_MESSAGE_DELETE": {
                final String smid = d.optString("message_id");
                main.post(new Runnable() { @Override public void run() { com.fivecord.Reminders.cancel(ctx, smid); } });
                break;
            }
            case "MESSAGE_ACK": {
                final String cid = d.optString("channel_id");
                final String mid = d.optString("message_id");
                final int mc = d.optInt("mention_count", 0);
                main.post(new Runnable() { @Override public void run() { store.messageAck(cid, mid, mc); } });
                break;
            }
            case "MESSAGE_REACTION_ADD": case "MESSAGE_REACTION_REMOVE":
            case "MESSAGE_REACTION_REMOVE_ALL": case "MESSAGE_REACTION_REMOVE_EMOJI": {
                final String cid = d.optString("channel_id");
                final String mid = d.optString("message_id");
                final String uid = User.str(d, "user_id");
                final Emoji e = Emoji.parse(d.optJSONObject("emoji"), null);
                final int kind = t.equals("MESSAGE_REACTION_ADD") ? Store.REACTION_ADD
                        : t.equals("MESSAGE_REACTION_REMOVE") ? Store.REACTION_REMOVE
                        : t.equals("MESSAGE_REACTION_REMOVE_ALL") ? Store.REACTION_REMOVE_ALL : Store.REACTION_REMOVE_EMOJI;
                final boolean burst = d.optBoolean("burst", false) || d.optInt("type", 0) == 1;
                final int[] colors = com.fivecord.model.Reaction.colors(d.optJSONArray("burst_colors"));
                main.post(new Runnable() { @Override public void run() { store.reaction(cid, mid, e, uid, kind, burst, colors); } });
                break;
            }
            case "GUILD_EMOJIS_UPDATE": {
                final Guild tmp = new Guild();
                tmp.id = d.optString("guild_id");
                Guild.parseEmojis(tmp, d.optJSONArray("emojis"));
                main.post(new Runnable() { @Override public void run() { store.emojisUpdate(tmp.id, tmp.emojis); } });
                break;
            }
            case "GUILD_STICKERS_UPDATE": {
                final Guild tmp = new Guild();
                tmp.id = d.optString("guild_id");
                Guild.parseStickers(tmp, d.optJSONArray("stickers"));
                main.post(new Runnable() { @Override public void run() { store.stickersUpdate(tmp.id, tmp.stickers); } });
                break;
            }
            case "GUILD_MEMBER_LIST_UPDATE": {
                final String gid = d.optString("guild_id");
                final String lid = d.optString("id", "everyone");
                final int mc = d.optInt("member_count", 0), oc = d.optInt("online_count", 0);
                final List<Store.ListOp> ops = new ArrayList<>();
                JSONArray oa = d.optJSONArray("ops");
                if (oa != null) for (int i = 0; i < oa.length(); i++) {
                    JSONObject o = oa.optJSONObject(i);
                    if (o == null) continue;
                    Store.ListOp op = new Store.ListOp();
                    op.op = o.optString("op");
                    JSONArray range = o.optJSONArray("range");
                    if (range != null) { op.start = range.optInt(0); op.end = range.optInt(1); }
                    op.index = o.optInt("index", 0);
                    JSONArray items = o.optJSONArray("items");
                    if (items != null) {
                        op.items = new ArrayList<>();
                        for (int j = 0; j < items.length(); j++) op.items.add(listItem(items.optJSONObject(j)));
                    }
                    if (o.has("item")) op.item = listItem(o.optJSONObject("item"));
                    ops.add(op);
                }
                main.post(new Runnable() { @Override public void run() { store.memberListUpdate(gid, lid, mc, oc, ops); } });
                break;
            }
            case "TYPING_START": {
                final String cid = d.optString("channel_id");
                final String uid = User.str(d, "user_id");
                if (uid == null) break;
                JSONObject mem = d.optJSONObject("member");
                String name = null;
                User who = null;
                if (mem != null) {
                    name = User.str(mem, "nick");
                    who = User.parse(mem.optJSONObject("user"));
                    if (name == null && who != null) name = who.displayName();
                }
                final String fname = name, phrase = customTyping(d);
                final User fwho = who;
                main.post(new Runnable() { @Override public void run() { store.typingStart(cid, uid, fname, fwho, phrase); } });
                break;
            }
            case "PRESENCE_UPDATE": {
                JSONObject u = d.optJSONObject("user");
                if (u == null) break;
                final String uid = u.optString("id");
                final String status = d.optString("status", "offline");
                final String act = activityText(d.optJSONArray("activities"));
                main.post(new Runnable() { @Override public void run() { store.presenceUpdate(uid, status, act); } });
                break;
            }
            case "USER_GUILD_SETTINGS_UPDATE": {
                final String gid = User.str(d, "guild_id");
                final boolean gm = isMuted(d);
                final com.fivecord.model.NotifySettings ns = com.fivecord.model.NotifySettings.parse(d);
                final List<String[]> ov = new ArrayList<>();
                JSONArray co = d.optJSONArray("channel_overrides");
                if (co != null) for (int i = 0; i < co.length(); i++) {
                    JSONObject c = co.optJSONObject(i);
                    if (c != null) ov.add(new String[]{ c.optString("channel_id"), isMuted(c) ? "1" : "" });
                }
                main.post(new Runnable() { @Override public void run() {
                    if (gid != null) store.setMuted(gid, null, gm);
                    for (String[] o : ov) store.setMuted(gid, o[0], !o[1].isEmpty());
                    if (gid != null) store.setNotifySettings(ns);
                }});
                break;
            }
            case "CHANNEL_RECIPIENT_ADD": case "CHANNEL_RECIPIENT_REMOVE": {
                final String cid = User.str(d, "channel_id");
                final User u = User.parse(d.optJSONObject("user"));
                final boolean add = t.equals("CHANNEL_RECIPIENT_ADD");
                if (cid != null && u != null) main.post(new Runnable() { @Override public void run() { store.recipient(cid, u, add); } });
                break;
            }
            case "MESSAGE_POLL_VOTE_ADD": case "MESSAGE_POLL_VOTE_REMOVE": {
                final String cid = User.str(d, "channel_id"), mid = User.str(d, "message_id"), uid = User.str(d, "user_id");
                final int aid = d.optInt("answer_id");
                final boolean add = t.endsWith("ADD");
                if (cid != null && mid != null) main.post(new Runnable() { @Override public void run() { store.pollVote(cid, mid, aid, uid, add); } });
                break;
            }
            case "CHANNEL_MEMBER_COUNT_UPDATE": {
                final String gid = User.str(d, "guild_id"), cid = User.str(d, "channel_id");
                final int mc = d.optInt("member_count", -1), pc = d.optInt("presence_count", -1);
                if (cid != null) main.post(new Runnable() { @Override public void run() { store.channelCounts(gid, cid, mc, pc); } });
                break;
            }
            case "READY_SUPPLEMENTAL": {
                final Map<String, String> st = new HashMap<>(), acts = new HashMap<>();
                JSONObject mp = d.optJSONObject("merged_presences");
                if (mp != null) {
                    readPresences(mp.optJSONArray("friends"), st, acts);
                    JSONArray gp = mp.optJSONArray("guilds");
                    if (gp != null) for (int i = 0; i < gp.length() && st.size() < 20000; i++) readPresences(gp.optJSONArray(i), st, acts);
                }
                if (!st.isEmpty()) main.post(new Runnable() { @Override public void run() { store.presencesLoaded(st, acts); } });
                break;
            }
            case "INTERACTION_SUCCESS": case "INTERACTION_FAILURE": case "INTERACTION_MODAL_CREATE":
            case "APPLICATION_COMMAND_AUTOCOMPLETE_RESPONSE": {
                final String ev = t;
                final JSONObject dd = d;
                main.post(new Runnable() { @Override public void run() { store.interaction(ev, dd); } });
                break;
            }
            case "VOICE_STATE_UPDATE": {
                final String gid = User.str(d, "guild_id");
                final com.fivecord.model.Guild.Voice v = com.fivecord.model.Guild.Voice.parse(d);
                if (gid != null && v != null) main.post(new Runnable() { @Override public void run() { store.voiceState(gid, v); } });
                final JSONObject vd = d;     // DM calls, and server voice channels we may be in
                main.post(new Runnable() { @Override public void run() { com.fivecord.voice.Calls.get().onVoiceState(vd); } });
                break;
            }
            case "VOICE_SERVER_UPDATE": {
                final JSONObject vd = d;
                main.post(new Runnable() { @Override public void run() { com.fivecord.voice.Calls.get().onVoiceServer(vd); } });
                break;
            }
            case "STAGE_INSTANCE_CREATE": case "STAGE_INSTANCE_UPDATE": case "STAGE_INSTANCE_DELETE": {
                final String gid = User.str(d, "guild_id"), cid = User.str(d, "channel_id"), topic = d.optString("topic");
                final boolean gone = "STAGE_INSTANCE_DELETE".equals(t);
                if (gid != null && cid != null) main.post(new Runnable() { @Override public void run() {
                    com.fivecord.model.Guild g = store.guild(gid);
                    if (g == null) return;
                    if (gone) g.stageTopics.remove(cid); else g.stageTopics.put(cid, topic);
                    store.channelsChanged(gid);
                }});
                break;
            }
            case "VOICE_CHANNEL_EFFECT_SEND": {
                final JSONObject ed = d;
                main.post(new Runnable() { @Override public void run() { com.fivecord.voice.Calls.get().onEffect(ed); } });
                break;
            }
            case "STREAM_CREATE": case "STREAM_UPDATE": case "STREAM_SERVER_UPDATE": case "STREAM_DELETE": {
                final String ev = t;
                final JSONObject sd = d;
                main.post(new Runnable() { @Override public void run() { com.fivecord.voice.Calls.get().onStream(ev, sd); } });
                break;
            }
            case "CALL_CREATE": case "CALL_UPDATE": case "CALL_DELETE": {
                final String ev = t;
                final JSONObject cd = d;
                main.post(new Runnable() { @Override public void run() { com.fivecord.voice.Calls.get().onCall(ev, cd); } });
                break;
            }
            case "RELATIONSHIP_ADD": {
                final Store.Relationship r = relationship(d, null);
                if (r != null) main.post(new Runnable() { @Override public void run() { store.relationshipAdd(r); } });
                break;
            }
            case "RELATIONSHIP_UPDATE": {
                final String id = d.optString("id");
                final int type = d.optInt("type", 0);
                final String nick = User.str(d, "nickname");
                main.post(new Runnable() { @Override public void run() { store.relationshipUpdate(id, type, nick); } });
                break;
            }
            case "RELATIONSHIP_REMOVE": {
                final String id = d.optString("id");
                main.post(new Runnable() { @Override public void run() { store.relationshipRemove(id); } });
                break;
            }
            case "USER_SETTINGS_UPDATE": {
                final JSONObject changed = d;
                main.post(new Runnable() { @Override public void run() { store.settingsUpdate(changed); } });
                if (!d.has("status") && !d.has("custom_status")) break;
                final String status = User.str(d, "status");
                final String[] cs = customStatus(d);
                final boolean hasCustom = d.has("custom_status");
                main.post(new Runnable() { @Override public void run() {
                    store.myStatus(status, hasCustom ? cs[0] : store.myCustomText, hasCustom ? cs[1] : store.myCustomEmoji);
                } });
                break;
            }
            case "GUILD_MEMBERS_CHUNK": {
                final String gid = d.optString("guild_id");
                final Map<String, Store.Member> loaded = new HashMap<>();
                final List<User> users = new ArrayList<>();
                JSONArray arr = d.optJSONArray("members");
                if (arr != null) for (int i = 0; i < arr.length(); i++) {
                    JSONObject mo = arr.optJSONObject(i);
                    if (mo == null) continue;
                    User u = User.parse(mo.optJSONObject("user"));
                    if (u == null) continue;
                    Store.Member mem = new Store.Member();
                    mem.nick = User.str(mo, "nick");
                    mem.roles = strings(mo.optJSONArray("roles"));
                    loaded.put(u.id, mem);
                    users.add(u);
                }
                // users that weren't found: remember as "no nick" so we don't ask again
                JSONArray nf = d.optJSONArray("not_found");
                if (nf != null) for (int i = 0; i < nf.length(); i++) {
                    Store.Member mem = new Store.Member();
                    loaded.put(nf.optString(i), mem);
                }
                main.post(new Runnable() { @Override public void run() { store.membersLoaded(gid, loaded, users); } });
                break;
            }
            default:
        }
    }

    /** muted, unless a timed mute has already ended. */
    static boolean isMuted(JSONObject o) {
        if (!o.optBoolean("muted", false)) return false;
        JSONObject mc = o.optJSONObject("mute_config");
        String end = mc != null ? User.str(mc, "end_time") : null;
        if (end == null) return true;
        long t = com.fivecord.util.TimeFmt.parseIso(end);
        return t <= 0 || t > System.currentTimeMillis();
    }

    public String sessionId() { return sessionId; }

    /**
     * Op 4 Voice State Update: join (channelId set) or leave (null) a voice channel or DM call.
     * Only ever sent for a button the user pressed.
     */
    public void voiceState(final String guildId, final String channelId, final boolean mute, final boolean deaf) {
        voiceState(guildId, channelId, mute, deaf, false);
    }

    public void voiceState(final String guildId, final String channelId, final boolean mute, final boolean deaf,
                           final boolean video) {
        h.post(new Runnable() { @Override public void run() {
            try {
                JSONObject d = new JSONObject();
                d.put("guild_id", guildId == null ? JSONObject.NULL : guildId);
                d.put("channel_id", channelId == null ? JSONObject.NULL : channelId);
                d.put("self_mute", mute);
                d.put("self_deaf", deaf);
                d.put("self_video", video);
                send(4, d);
            } catch (Exception e) { Log.w(TAG, "voice state", e); }
        }});
    }

    /**
     * Op 20 Stream Watch: start watching someone's screen share ("call:&lt;channel&gt;:&lt;user&gt;").
     * Answered with STREAM_CREATE + STREAM_SERVER_UPDATE (or STREAM_DELETE). Op 19 stops watching.
     */
    public void streamWatch(final String streamKey, final boolean watch) {
        h.post(new Runnable() { @Override public void run() {
            try { send(watch ? 20 : 19, new JSONObject().put("stream_key", streamKey)); }
            catch (Exception e) { Log.w(TAG, "stream", e); }
        }});
    }

    /** The "all" pseudo-session carries the status other people see (changed here or elsewhere). */
    private void sessionsReplace(JSONArray sa) {
        for (int i = 0; i < sa.length(); i++) {
            JSONObject so = sa.optJSONObject(i);
            if (so == null || !"all".equals(so.optString("session_id"))) continue;
            final String status = User.str(so, "status");
            final String[] cs = customStatusFromActivities(so.optJSONArray("activities"));
            if (status != null) main.post(new Runnable() { @Override public void run() { store.myStatus(status, cs[0], cs[1]); } });
        }
    }

    private static void readPresences(JSONArray a, Map<String, String> st, Map<String, String> acts) {
        if (a == null) return;
        for (int i = 0; i < a.length(); i++) {
            JSONObject p = a.optJSONObject(i);
            if (p == null) continue;
            String uid = User.str(p, "user_id");
            if (uid == null && p.optJSONObject("user") != null) uid = User.str(p.optJSONObject("user"), "id");
            if (uid == null) continue;
            st.put(uid, p.optString("status", "offline"));
            String act = activityText(p.optJSONArray("activities"));
            if (act != null) acts.put(uid, act);
        }
    }

    /** A relationship from READY or RELATIONSHIP_ADD (user inline, or by id with deduped users). */
    static Store.Relationship relationship(JSONObject o, Map<String, User> users) {
        if (o == null) return null;
        Store.Relationship r = new Store.Relationship();
        r.id = User.str(o, "id");
        r.type = o.optInt("type", 0);
        r.nickname = User.str(o, "nickname");
        r.user = User.parse(o.optJSONObject("user"));
        if (r.user == null && users != null) {
            String uid = User.str(o, "user_id");
            r.user = users.get(uid != null ? uid : r.id);
        }
        if (r.id == null && r.user != null) r.id = r.user.id;
        return r.id == null ? null : r;
    }

    /** {text, emoji} from user_settings.custom_status (expired ones count as none). */
    static String[] customStatus(JSONObject settings) {
        JSONObject cs = settings.optJSONObject("custom_status");
        if (cs == null) return new String[2];
        String exp = User.str(cs, "expires_at");
        if (exp != null && com.fivecord.util.TimeFmt.parseIso(exp) > 0 && com.fivecord.util.TimeFmt.parseIso(exp) < System.currentTimeMillis()) return new String[2];
        String emoji = User.str(cs, "emoji_id") == null ? User.str(cs, "emoji_name") : null;
        return new String[] { User.str(cs, "text"), emoji };
    }

    static String[] customStatusFromActivities(JSONArray acts) {
        if (acts != null) for (int i = 0; i < acts.length(); i++) {
            JSONObject a = acts.optJSONObject(i);
            if (a == null || a.optInt("type", 0) != 4) continue;
            JSONObject em = a.optJSONObject("emoji");
            String emoji = em != null && User.str(em, "id") == null ? User.str(em, "name") : null;
            return new String[] { User.str(a, "state"), emoji };
        }
        return new String[2];
    }

    /** Op 3: my status (online / idle / dnd / invisible) and custom status for this session. */
    public void setPresence(final String status, final String customText, final String customEmoji) {
        h.post(new Runnable() { @Override public void run() {
            try {
                JSONArray acts = new JSONArray();
                if (customText != null || customEmoji != null) {
                    JSONObject a = new JSONObject().put("type", 4).put("name", "Custom Status");
                    if (customText != null) a.put("state", customText);
                    if (customEmoji != null) a.put("emoji", new JSONObject().put("name", customEmoji));
                    acts.put(a);
                }
                JSONObject d = new JSONObject();
                d.put("status", status);
                d.put("since", 0);
                d.put("activities", acts);
                d.put("afk", false);
                send(3, d);
            } catch (Exception e) { Log.w(TAG, "presence", e); }
        }});
    }

    private void onReady(JSONObject d) {
        sessionId = d.optString("session_id", null);
        resumeUrl = User.str(d, "resume_gateway_url");
        backoff = 1000;
        final Store.ReadyData r = parseReady(d);
        myId = r.me != null ? r.me.id : null;
        if (myId != null) {
            try { events.onReadyForCache(myId, trimForCache(d, myId)); } catch (Exception e) { Log.w(TAG, "cache", e); }
        }
        main.post(new Runnable() { @Override public void run() { store.applyReady(r); } });
    }

    /**
     * READY without the parts that go stale or are big (member lists, presences, voice) and
     * without the session id: enough to show servers, channels and DMs offline.
     */
    public static JSONObject trimForCache(JSONObject d, String myId) throws Exception {
        JSONObject o = new JSONObject();
        for (String k : new String[] { "user", "users", "private_channels", "relationships", "read_state", "user_guild_settings" }) {
            if (d.has(k)) o.put(k, d.get(k));
        }
        JSONObject us = d.optJSONObject("user_settings");
        if (us != null) {
            JSONObject t = new JSONObject();
            for (String k : new String[] { "guild_folders", "guild_positions", "status", "custom_status",
                    "default_guilds_restricted", "friend_source_flags", "explicit_content_filter", "restricted_guilds" }) if (us.has(k)) t.put(k, us.get(k));
            o.put("user_settings", t);
        }
        JSONArray ga = d.optJSONArray("guilds");
        JSONArray merged = d.optJSONArray("merged_members");
        JSONArray out = new JSONArray();
        if (ga != null) for (int i = 0; i < ga.length(); i++) {
            JSONObject go = ga.optJSONObject(i);
            if (go == null) continue;
            JSONObject g = new JSONObject();
            java.util.Iterator<String> it = go.keys();
            while (it.hasNext()) {
                String k = it.next();
                if (k.equals("members") || k.equals("presences") || k.equals("voice_states") || k.equals("activity_instances")
                        || k.equals("stage_instances") || k.equals("guild_scheduled_events") || k.equals("embedded_activities")) continue;
                g.put(k, go.get(k));
            }
            JSONObject self = selfMemberJson(go.optJSONArray("members"), myId);
            if (self == null && merged != null && i < merged.length()) self = selfMemberJson(merged.optJSONArray(i), myId);
            if (self != null) g.put("members", new JSONArray().put(self));
            out.put(g);
        }
        o.put("guilds", out);
        return o;
    }

    private static JSONObject selfMemberJson(JSONArray members, String myId) {
        if (members == null) return null;
        for (int j = 0; j < members.length(); j++) {
            JSONObject m = members.optJSONObject(j);
            if (m == null) continue;
            JSONObject u = m.optJSONObject("user");
            String uid = u != null ? u.optString("id") : m.optString("user_id");
            if (myId.equals(uid)) return m;
        }
        return null;
    }

    /** Pure parse of a READY payload (live or from the offline cache). Any thread. */
    public static Store.ReadyData parseReady(JSONObject d) {
        final Store.ReadyData r = new Store.ReadyData();
        r.me = User.parse(d.optJSONObject("user"));
        String myId = r.me != null ? r.me.id : null;

        Map<String, User> users = new HashMap<>();
        JSONArray ua = d.optJSONArray("users");
        if (ua != null) for (int i = 0; i < ua.length(); i++) {
            User u = User.parse(ua.optJSONObject(i));
            if (u != null) users.put(u.id, u);
        }

        JSONArray ga = d.optJSONArray("guilds");
        JSONArray merged = d.optJSONArray("merged_members");
        if (ga != null) for (int i = 0; i < ga.length(); i++) {
            JSONObject go = ga.optJSONObject(i);
            if (go == null) continue;
            Guild g = Guild.parse(go);
            findSelfMember(g, go.optJSONArray("members"), myId);
            if (g.myRoles == null && merged != null && i < merged.length()) findSelfMember(g, merged.optJSONArray(i), myId);
            r.guilds.add(g);
        }

        JSONArray pa = d.optJSONArray("private_channels");
        if (pa != null) for (int i = 0; i < pa.length(); i++) {
            JSONObject co = pa.optJSONObject(i);
            if (co == null) continue;
            Channel c = Channel.parse(co, null);
            if (c.recipientIds != null) for (String uid : c.recipientIds) {
                User u = users.get(uid);
                if (u != null) c.recipients.add(u);
            }
            r.privates.add(c);
        }

        JSONArray rs = entries(d.opt("read_state"));
        if (rs != null) for (int i = 0; i < rs.length(); i++) {
            JSONObject e = rs.optJSONObject(i);
            if (e == null || e.optInt("read_state_type", 0) != 0) continue;
            r.readStates.put(e.optString("id"), new String[]{User.str(e, "last_message_id"),
                    String.valueOf(e.optInt("mention_count", 0))});
        }

        JSONArray gs = entries(d.opt("user_guild_settings"));
        if (gs != null) for (int i = 0; i < gs.length(); i++) {
            JSONObject e = gs.optJSONObject(i);
            if (e == null) continue;
            String gid = User.str(e, "guild_id");
            if (gid != null && isMuted(e)) r.mutedGuilds.put(gid, true);
            if (gid != null) r.notify.put(gid, com.fivecord.model.NotifySettings.parse(e));
            JSONArray ov = e.optJSONArray("channel_overrides");
            if (ov != null) for (int j = 0; j < ov.length(); j++) {
                JSONObject c = ov.optJSONObject(j);
                if (c != null && isMuted(c)) r.mutedChannels.put(c.optString("channel_id"), true);
            }
        }

        JSONArray rels = d.optJSONArray("relationships");
        if (rels != null) for (int i = 0; i < rels.length(); i++) {
            Store.Relationship rel = relationship(rels.optJSONObject(i), users);
            if (rel != null) r.relationships.add(rel);
        }
        readPresences(d.optJSONArray("presences"), r.presences, r.activities);
        // With DEDUPE_USER_OBJECTS the presences come in merged_presences instead.
        JSONObject mp = d.optJSONObject("merged_presences");
        if (mp != null) {
            readPresences(mp.optJSONArray("friends"), r.presences, r.activities);
            JSONArray gp = mp.optJSONArray("guilds");
            if (gp != null) for (int i = 0; i < gp.length() && r.presences.size() < 20000; i++) readPresences(gp.optJSONArray(i), r.presences, r.activities);
        }

        JSONObject us = d.optJSONObject("user_settings");
        if (us != null) r.settings = us;
        if (us != null && us.has("status")) {
            r.status = User.str(us, "status");
            String[] cs = customStatus(us);
            r.customText = cs[0];
            r.customEmoji = cs[1];
        }
        JSONArray sess = d.optJSONArray("sessions");
        if (r.status == null && sess != null) for (int i = 0; i < sess.length(); i++) {
            JSONObject so = sess.optJSONObject(i);
            if (so == null || (!"all".equals(so.optString("session_id")) && i > 0)) continue;
            r.status = User.str(so, "status");
            String[] cs = customStatusFromActivities(so.optJSONArray("activities"));
            r.customText = cs[0];
            r.customEmoji = cs[1];
        }
        if (us != null) {
            r.folders.addAll(folders(us.optJSONArray("guild_folders")));
            for (Store.Folder f : r.folders) r.guildOrder.addAll(f.guildIds);
            if (r.guildOrder.isEmpty()) r.guildOrder.addAll(strings(us.optJSONArray("guild_positions")));
        }
        return r;
    }

    /**
     * Nitro's custom typing indicator: the phrase ("is yapping…") someone picked, if the event
     * carries one. Discord hasn't documented the field, so any typing-related object or string in
     * the event (or its member/user) is looked at, and only a short phrase is used. Emojis and
     * animations are left out on purpose.
     */
    public static String customTyping(JSONObject d) {
        String p = findTyping(d, 0);
        if (p == null) return null;
        p = p.trim().replaceAll("[.\u2026]+$", "").trim();
        if (p.isEmpty() || p.length() > 40 || p.contains("\n")) return null;
        if (!p.toLowerCase(java.util.Locale.ROOT).startsWith("is ") && !p.toLowerCase(java.util.Locale.ROOT).startsWith("are ")) p = "is " + p;
        return p;
    }

    private static String findTyping(JSONObject o, int depth) {
        if (o == null || depth > 3) return null;
        java.util.Iterator<String> it = o.keys();
        while (it.hasNext()) {
            String k = it.next();
            Object v = o.opt(k);
            boolean named = k.toLowerCase(java.util.Locale.ROOT).contains("typing");
            if (named && v instanceof String && !((String) v).isEmpty()) return (String) v;
            if (v instanceof JSONObject) {
                JSONObject j = (JSONObject) v;
                if (named) {
                    for (String f : new String[]{"text", "label", "phrase", "word", "status", "verb", "action", "message"}) {
                        String t = User.str(j, f);
                        if (t != null) return t;
                    }
                }
                String deeper = findTyping(j, depth + 1);
                if (deeper != null) return deeper;
            }
        }
        return null;
    }

    /** Server folders from user settings; a "folder" without an id is a lone server. */
    public static List<Store.Folder> folders(JSONArray a) {
        List<Store.Folder> out = new ArrayList<>();
        if (a != null) for (int i = 0; i < a.length(); i++) {
            JSONObject f = a.optJSONObject(i);
            if (f == null) continue;
            Store.Folder x = new Store.Folder();
            x.id = f.isNull("id") ? null : f.optString("id", null);
            x.name = User.str(f, "name");
            x.color = f.isNull("color") || !f.has("color") ? 0 : (0xFF000000 | f.optInt("color"));
            x.guildIds.addAll(strings(f.optJSONArray("guild_ids")));
            out.add(x);
        }
        return out;
    }

    private static Store.ListItem listItem(JSONObject o) {
        Store.ListItem x = new Store.ListItem();
        if (o == null) return x;
        JSONObject g = o.optJSONObject("group");
        if (g != null) {
            x.groupId = g.optString("id");
            x.groupCount = g.optInt("count", 0);
            return x;
        }
        JSONObject m = o.optJSONObject("member");
        if (m == null) return x;
        x.user = User.parse(m.optJSONObject("user"));
        x.nick = User.str(m, "nick");
        x.roles = strings(m.optJSONArray("roles"));
        JSONObject p = m.optJSONObject("presence");
        x.status = p != null ? p.optString("status", "offline") : "offline";
        x.activity = p != null ? activityText(p.optJSONArray("activities")) : null;
        return x;
    }

    /** "Custom status text" or "Playing X" from a presence's activities, or null. */
    static String activityText(JSONArray acts) {
        if (acts == null) return null;
        String other = null;
        for (int i = 0; i < acts.length(); i++) {
            JSONObject a = acts.optJSONObject(i);
            if (a == null) continue;
            int type = a.optInt("type", 0);
            if (type == 4) {
                String st = User.str(a, "state");
                JSONObject em = a.optJSONObject("emoji");
                String e = em != null && em.optString("id", "").isEmpty() ? em.optString("name", "") : "";
                if (st != null || e.length() > 0) return (e + " " + (st != null ? st : "")).trim();
            } else if (other == null) {
                String n = User.str(a, "name");
                if (n != null) other = (type == 2 ? "Listening to " : type == 3 ? "Watching " : type == 1 ? "Streaming " : type == 5 ? "Competing in " : "Playing ") + n;
            }
        }
        return other;
    }

    private static void findSelfMember(Guild g, JSONArray members, String myId) {
        if (members == null || myId == null) return;
        for (int j = 0; j < members.length(); j++) {
            JSONObject m = members.optJSONObject(j);
            if (m == null) continue;
            JSONObject u = m.optJSONObject("user");
            String uid = u != null ? u.optString("id") : m.optString("user_id");
            if (myId.equals(uid)) {
                g.myRoles = strings(m.optJSONArray("roles"));
                g.myNick = User.str(m, "nick");
                return;
            }
        }
    }

    private static JSONArray entries(Object o) {
        if (o instanceof JSONArray) return (JSONArray) o;
        if (o instanceof JSONObject) return ((JSONObject) o).optJSONArray("entries");
        return null;
    }

    private static List<String> strings(JSONArray a) {
        List<String> l = new ArrayList<>();
        if (a != null) for (int i = 0; i < a.length(); i++) l.add(a.optString(i));
        return l;
    }

    private void postState(final Store.ConnState s, final String detail) {
        main.post(new Runnable() { @Override public void run() { store.setState(s, detail); } });
    }
}
