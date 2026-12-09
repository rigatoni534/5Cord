package com.fivecord.voice;

import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.os.Handler;
import android.os.Looper;
import android.os.Vibrator;
import android.util.Log;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.model.Channel;
import com.fivecord.model.User;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;
import com.fivecord.service.CallService;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * DM voice calls: one call at a time. Main thread only. The main gateway feeds it
 * VOICE_STATE_UPDATE / VOICE_SERVER_UPDATE / CALL_* for DMs (guild_id null); it joins with
 * gateway op 4, rings with one REST call, and runs a {@link VoiceConnection} + {@link AudioIO}.
 * Nothing here acts on its own: every join, ring or hang-up is a button the user pressed.
 */
public final class Calls {
    private static final String TAG = "5Cord/Calls";
    private static final long RING_TIMEOUT_MS = 60_000;

    public enum State { IDLE, INCOMING, OUTGOING, CONNECTING, CONNECTED }

    public interface Listener { void onCallChanged(); }

    private static Calls instance;
    public static Calls get() {
        if (instance == null) instance = new Calls(App.get());
        return instance;
    }

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<>();
    /** Who is in each DM's voice call right now (channel id -> user ids, me included). */
    private final Map<String, Set<String>> dmVoice = new HashMap<>();
    /** Who each DM call is ringing. */
    private final Map<String, Set<String>> dmRinging = new HashMap<>();

    private State state = State.IDLE;
    private String channelId, peerId;
    private boolean muted, deafened, speaker;
    private boolean wantRing, rang;
    private String sessionId, voiceToken, endpoint;
    private VoiceConnection conn;
    private String connStatus;
    private int daveVersion = -1;
    private long talkingSince;
    private String endReason;

    private final Object lock = new Object();  // audio + media vs. the voice thread
    private AudioIO audio;
    private long media;

    private Ringtone ringtone;
    private Vibrator vibrator;

    private Calls(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    // ---- read side (UI) -----------------------------------------------------------

    public State state() { return state; }
    public boolean active() { return state != State.IDLE; }
    public String channelId() { return channelId; }
    public String peerId() { return peerId; }
    public boolean muted() { return muted; }
    public boolean deafened() { return deafened; }
    public boolean speaker() { return speaker; }
    /** -1 not yet known, 0 transport encryption only, 1+ end-to-end encrypted (DAVE). */
    public int daveVersion() { return daveVersion; }
    public long talkingSince() { return talkingSince; }
    public String endReason() { return endReason; }

    public Set<String> inVoice(String cid) {
        Set<String> s = dmVoice.get(cid);
        return s == null ? new HashSet<String>() : s;
    }

    /** Someone is in this DM's call and we aren't: offer "Join". */
    public boolean joinable(String cid) {
        if (cid == null || (cid.equals(channelId) && active() && state != State.INCOMING)) return false;
        return !inVoice(cid).isEmpty();
    }

    public String statusLine() {
        switch (state) {
            case INCOMING: return "Incoming call…";
            case CONNECTING: return connStatus != null ? connStatus : "Connecting…";
            case OUTGOING: {
                Set<String> r = dmRinging.get(channelId);
                return r != null && peerId != null && r.contains(peerId) ? "Ringing…" : "Waiting for them to join…";
            }
            case CONNECTED: {
                if (connStatus != null) return connStatus;
                long s = (System.currentTimeMillis() - talkingSince) / 1000;
                return String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60);
            }
            default: return "";
        }
    }

    /** Whether the other person's audio is coming through loud enough to light their ring. */
    public boolean peerSpeaking() {
        synchronized (lock) {
            if (media == 0) return false;
            return VoiceNative.mediaSpeaking(media).length > 0;
        }
    }

    public float micLevel() {
        synchronized (lock) { return audio == null || muted ? 0 : audio.micLevel(); }
    }

    public void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    public void removeListener(Listener l) { listeners.remove(l); }

    private void changed() {
        for (Listener l : new ArrayList<>(listeners)) l.onCallChanged();
        CallService.update(ctx);
    }

    // ---- user actions ---------------------------------------------------------------

    /** Call button in a DM. Returns false (with a toast) if voice can't start here. */
    public boolean start(String cid) {
        if (cid == null || !ready()) return false;
        if (active() && !cid.equals(channelId)) hangUp();
        if (active() && cid.equals(channelId) && state != State.INCOMING) return true;
        boolean answering = state == State.INCOMING && cid.equals(channelId);
        stopRinging();
        begin(cid);
        // Somebody's already there (or ringing us): just join. Otherwise ring them once joined.
        wantRing = !answering && inVoice(cid).isEmpty();
        join();
        return true;
    }

    public void accept() {
        if (state == State.INCOMING) start(channelId);
    }

    public void decline() {
        if (state != State.INCOMING) return;
        String cid = channelId;
        stopRinging();
        stopRingingFor(cid, myId());
        end(null);
    }

    public void hangUp() {
        if (!active()) return;
        if (state == State.INCOMING) { decline(); return; }
        App.get().gateway.voiceState(null, null, muted, deafened);
        // If they never picked up, stop their phone ringing too.
        if (rang && peerId != null && !inVoice(channelId).contains(peerId)) stopRingingFor(channelId, peerId);
        VoiceConnection c = conn;
        conn = null;
        if (c != null) c.close();   // its onClosed stops audio and frees the engine
        else stopAudio();
        end(null);
    }

    public void setMuted(boolean m) {
        muted = m;
        if (!m && deafened) {              // unmuting while deafened undeafens too, as on Discord
            deafened = false;
            synchronized (lock) { if (audio != null) audio.setDeafened(false); }
        }
        synchronized (lock) { if (audio != null) audio.setMuted(m); }
        if (state != State.IDLE && state != State.INCOMING) App.get().gateway.voiceState(null, channelId, muted, deafened);
        changed();
    }

    public void setDeafened(boolean d) {
        deafened = d;
        synchronized (lock) {
            if (audio != null) { audio.setDeafened(d); audio.setMuted(d || muted); }
        }
        if (state != State.IDLE && state != State.INCOMING) App.get().gateway.voiceState(null, channelId, muted || d, d);
        changed();
    }

    public void setSpeaker(boolean on) {
        speaker = on;
        App.get().prefs.setCallSpeaker(on);
        synchronized (lock) { if (audio != null) audio.setSpeaker(on); }
        changed();
    }

    // ---- main gateway events (main thread) -----------------------------------------

    public void onVoiceState(JSONObject d) {
        String uid = User.str(d, "user_id");
        String cid = User.str(d, "channel_id");
        if (uid == null) return;
        for (Map.Entry<String, Set<String>> e : dmVoice.entrySet()) {
            if (!e.getKey().equals(cid)) e.getValue().remove(uid);
        }
        if (cid != null) {
            Set<String> s = dmVoice.get(cid);
            if (s == null) dmVoice.put(cid, s = new LinkedHashSet<>());
            s.add(uid);
        }
        String me = myId();
        if (uid.equals(me)) {
            String sid = User.str(d, "session_id");
            String gw = App.get().gateway.sessionId();
            boolean mine = sid != null && (gw == null || sid.equals(gw));
            if (active() && state != State.INCOMING) {
                if (channelId.equals(cid) && mine) {
                    sessionId = sid;
                    if (wantRing && !rang) ring();
                    maybeConnect();
                } else if (cid == null || !mine) {
                    // Left elsewhere, or joined the call from another device.
                    dropConnection(mine ? "Disconnected" : "Moved to another device");
                }
            }
        } else if (active() && uid.equals(peerId)) {
            if (cid != null && cid.equals(channelId)) peerJoined();
            else if (state == State.CONNECTED) { state = State.OUTGOING; talkingSince = 0; }
        }
        changed();
    }

    public void onVoiceServer(JSONObject d) {
        String cid = User.str(d, "channel_id");
        if (cid == null) cid = User.str(d, "guild_id");
        if (!active() || state == State.INCOMING || cid == null || !cid.equals(channelId)) return;
        String ep = User.str(d, "endpoint");
        String tok = User.str(d, "token");
        if (ep == null) return;                         // server still being allocated
        boolean moved = conn != null && (!ep.equals(endpoint) || !tok.equals(voiceToken));
        endpoint = ep;
        voiceToken = tok;
        if (moved) {                                   // voice server changed mid-call
            VoiceConnection c = conn;
            conn = null;
            c.close();
            state = State.CONNECTING;
        }
        maybeConnect();
        changed();
    }

    /** CALL_CREATE / CALL_UPDATE / CALL_DELETE. */
    public void onCall(String type, JSONObject d) {
        String cid = User.str(d, "channel_id");
        if (cid == null) return;
        if ("CALL_DELETE".equals(type)) {
            dmVoice.remove(cid);
            dmRinging.remove(cid);
            if (state == State.INCOMING && cid.equals(channelId)) { stopRinging(); end(null); }
            changed();
            return;
        }
        JSONArray vs = d.optJSONArray("voice_states");
        if (vs != null) {
            Set<String> s = new LinkedHashSet<>();
            for (int i = 0; i < vs.length(); i++) {
                JSONObject v = vs.optJSONObject(i);
                String u = v == null ? null : User.str(v, "user_id");
                if (u != null) s.add(u);
            }
            dmVoice.put(cid, s);
        }
        Set<String> ringing = new HashSet<>();
        JSONArray r = d.optJSONArray("ringing");
        for (int i = 0; r != null && i < r.length(); i++) ringing.add(r.optString(i));
        dmRinging.put(cid, ringing);
        boolean ringingMe = ringing.contains(myId());
        if (ringingMe && state == State.IDLE) incoming(cid);
        else if (!ringingMe && state == State.INCOMING && cid.equals(channelId)) { stopRinging(); end(null); }
        if (active() && cid.equals(channelId) && peerId != null && inVoice(cid).contains(peerId)
                && (state == State.OUTGOING)) peerJoined();
        changed();
    }

    // ---- internals --------------------------------------------------------------------

    private boolean ready() {
        App app = App.get();
        if (app.store.me == null) { toast("Still connecting to Discord…"); return false; }
        if (!VoiceNative.load()) { toast("Voice calls aren't available on this device"); return false; }
        return true;
    }

    private void begin(String cid) {
        channelId = cid;
        peerId = peerOf(cid);
        speaker = App.get().prefs.callSpeaker();
        state = State.CONNECTING;
        sessionId = voiceToken = endpoint = null;
        rang = false;
        connStatus = null;
        daveVersion = -1;
        talkingSince = 0;
        endReason = null;
        CallService.start(ctx);
        changed();
    }

    private void join() {
        App.get().gateway.voiceState(null, channelId, muted || deafened, deafened);
    }

    private void ring() {
        rang = true;
        try {
            JSONObject body = new JSONObject();
            body.put("recipients", JSONObject.NULL);
            App.get().api.post("/channels/" + channelId + "/call/ring", body, quiet("ring"));
        } catch (Exception ignored) {}
    }

    private void stopRingingFor(String cid, String userId) {
        if (cid == null || userId == null) return;
        try {
            JSONObject body = new JSONObject();
            body.put("recipients", new JSONArray().put(userId));
            App.get().api.post("/channels/" + cid + "/call/stop-ringing", body, quiet("stop-ringing"));
        } catch (Exception ignored) {}
    }

    private static Api.Callback quiet(final String what) {
        return new Api.Callback() {
            @Override public void onResult(String body) {}
            @Override public void onError(ApiException e) { Log.w(TAG, what + ": " + e.getMessage()); }
        };
    }

    private void incoming(String cid) {
        if (!VoiceNative.load()) return;
        channelId = cid;
        peerId = peerOf(cid);
        state = State.INCOMING;
        endReason = null;
        daveVersion = -1;
        connStatus = null;
        talkingSince = 0;
        startRinging();
        CallService.start(ctx);
        main.postDelayed(ringTimeout, RING_TIMEOUT_MS);
        // In the app already: straight to the call screen (otherwise the full-screen notification does it).
        if (App.get().isForeground()) ctx.startActivity(screen());
    }

    private final Runnable ringTimeout = new Runnable() { @Override public void run() {
        if (state == State.INCOMING) { stopRinging(); end("Missed call"); }
    }};

    private void peerJoined() {
        if (state == State.OUTGOING || (state == State.CONNECTING && media != 0)) {
            state = State.CONNECTED;
            talkingSince = System.currentTimeMillis();
        }
    }

    private void maybeConnect() {
        if (conn != null || sessionId == null || voiceToken == null || endpoint == null) return;
        App app = App.get();
        final int micRate = AudioIO.pickMicRate();
        final VoiceConnection[] self = new VoiceConnection[1];
        self[0] = new VoiceConnection(ctx, endpoint, channelId, Long.parseLong(channelId), myId(),
                sessionId, voiceToken, micRate, new VoiceConnection.Listener() {
            @Override public void onConnected(final long m, final int rate) {
                main.post(new Runnable() { @Override public void run() { connected(self[0], m, rate); } });
            }
            @Override public void onStatus(final String s) {
                main.post(new Runnable() { @Override public void run() {
                    if (conn == self[0]) { connStatus = s; changed(); }
                }});
            }
            @Override public void onSecure(final int v) {
                main.post(new Runnable() { @Override public void run() {
                    if (conn == self[0]) { daveVersion = v; changed(); }
                }});
            }
            @Override public void onPeers(java.util.Set<String> ids) {}
            @Override public void onClosed(final boolean fatal, final String reason) {
                // Voice thread: audio must stop before the engine is freed right after this.
                stopAudio();
                main.post(new Runnable() { @Override public void run() {
                    if (conn != self[0]) return;            // we hung up or reconnected
                    conn = null;
                    if (active()) {
                        toast(reason);
                        App.get().gateway.voiceState(null, null, muted, deafened);
                        end(reason);
                    }
                }});
            }
        });
        conn = self[0];
        conn.start();
        changed();
    }

    private void connected(VoiceConnection c, long m, int rate) {
        synchronized (lock) {
            if (conn != c || c.isClosed()) return;
            media = m;
            audio = new AudioIO(ctx, m, rate, c);
            audio.setMuted(muted || deafened);
            audio.setDeafened(deafened);
            audio.start(speaker);
        }
        connStatus = null;
        if (peerId != null && inVoice(channelId).contains(peerId)) {
            state = State.CONNECTED;
            if (talkingSince == 0) talkingSince = System.currentTimeMillis();
        } else {
            state = State.OUTGOING;
        }
        changed();
    }

    private void stopAudio() {
        AudioIO a;
        synchronized (lock) {
            a = audio;
            audio = null;
            media = 0;
        }
        if (a != null) a.stop();
    }

    private void dropConnection(String reason) {
        VoiceConnection c = conn;
        conn = null;
        if (c != null) c.close();
        else stopAudio();
        end(reason);
    }

    private void end(String reason) {
        main.removeCallbacks(ringTimeout);
        state = State.IDLE;
        endReason = reason;
        wantRing = rang = false;
        sessionId = voiceToken = endpoint = null;
        connStatus = null;
        talkingSince = 0;
        changed();
        CallService.stop(ctx);
    }

    private void startRinging() {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        int mode = am.getRingerMode();
        try {
            if (mode == AudioManager.RINGER_MODE_NORMAL) {
                ringtone = RingtoneManager.getRingtone(ctx, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE));
                if (ringtone != null) {
                    ringtone.setStreamType(AudioManager.STREAM_RING);
                    ringtone.play();
                }
            }
            if (mode != AudioManager.RINGER_MODE_SILENT) {
                vibrator = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
                if (vibrator != null) vibrator.vibrate(new long[]{0, 800, 1200}, 0);
            }
        } catch (Throwable t) {
            Log.w(TAG, "ring", t);
        }
    }

    private void stopRinging() {
        main.removeCallbacks(ringTimeout);
        if (ringtone != null) { try { ringtone.stop(); } catch (Throwable ignored) {} ringtone = null; }
        if (vibrator != null) { vibrator.cancel(); vibrator = null; }
    }

    private String myId() {
        User me = App.get().store.me;
        return me == null ? null : me.id;
    }

    private String peerOf(String cid) {
        Channel c = App.get().store.channel(cid);
        if (c == null) return null;
        String me = myId();
        for (User u : c.recipients) if (!u.id.equals(me)) return u.id;
        if (c.recipientIds != null) for (String id : c.recipientIds) if (!id.equals(me)) return id;
        return null;
    }

    private void toast(String s) {
        if (s != null) Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show();
    }

    /** Opens the call screen. */
    public Intent screen() {
        return new Intent(ctx, com.fivecord.ui.CallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }
}
