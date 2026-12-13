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
 * DM and group DM calls: one call at a time, with cameras and screen shares to watch. Main thread only. The main gateway feeds it
 * VOICE_STATE_UPDATE / VOICE_SERVER_UPDATE / CALL_* for DMs (guild_id null); it joins with
 * gateway op 4, rings with one REST call, and runs a {@link VoiceConnection} + {@link AudioIO}.
 * Nothing here acts on its own: every join, ring or hang-up is a button the user pressed.
 */
public final class Calls {
    private static final String TAG = "12Cord/Calls";
    private static final long RING_TIMEOUT_MS = 60_000;

    public enum State { IDLE, INCOMING, OUTGOING, CONNECTING, CONNECTED }

    public interface Listener { void onCallChanged(); }

    /** Video on screen: key = a user id (their camera) or {@link #STREAM} (the shared screen). */
    public interface VideoListener {
        void onVideoSize(String key, int width, int height, int rotation);
        void onFirstFrame(String key);
    }

    public static final String STREAM = "stream";
    /** Per-user voice state bits, from VOICE_STATE_UPDATE. */
    public static final int F_VIDEO = 1, F_STREAM = 2, F_MUTE = 4, F_DEAF = 8;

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
    /** Camera / Go Live / mute flags of everyone in a DM call. */
    private final Map<String, Integer> userFlags = new HashMap<>();
    private final List<VideoListener> videoListeners = new ArrayList<>();

    private State state = State.IDLE;
    private String channelId, peerId;
    /** Server voice and stage channels: their server (null in DM calls). */
    private String guildId;
    /** Stage: I'm in the audience / my hand is up. Server-muted by a moderator. */
    private boolean suppressed, handRaised, serverMuted;
    private boolean muted, deafened, speaker;
    private boolean wantRing, rang;
    private String sessionId, voiceToken, endpoint;
    private VoiceConnection conn;
    private String connStatus;
    private int daveVersion = -1;
    private long talkingSince;
    private String endReason;

    private final Object lock = new Object();  // audio + media + video vs. the voice thread
    private AudioIO audio;
    private long media;
    private VideoReceiver receiver;
    private VideoSender sender;
    private boolean cameraOn, cameraLive;
    private int cameraW, cameraH;
    private final Map<String, int[]> remoteVideo = new HashMap<>();
    private final Map<String, android.view.Surface> surfaces = new HashMap<>();

    // watching a screen share (Go Live): its own voice connection, receive only
    private String watchUser, watchKey, streamStatus;
    private String streamServerId, streamChannelId, streamEndpoint, streamToken;
    private boolean streamPaused, streamShowing;
    private VoiceConnection streamConn;
    private long streamMedia;
    private VideoReceiver streamRx;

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

    /** The call stopped (or went back to ringing): count its time for usage stats. */
    private void endTalking() {
        if (talkingSince != 0) com.fivecord.stats.Stats.callEnded(System.currentTimeMillis() - talkingSince);
        talkingSince = 0;
    }
    public String endReason() { return endReason; }

    public boolean isGroup() {
        if (guildId != null) return true;
        Channel c = channelId == null ? null : App.get().store.channel(channelId);
        return c != null && c.type == Channel.GROUP_DM;
    }

    /** In a server voice or stage channel (not a DM call). */
    public String guildId() { return guildId; }

    public boolean isStage() {
        Channel c = channelId == null || guildId == null ? null : App.get().store.channel(channelId);
        return c != null && c.type == Channel.GUILD_STAGE;
    }

    public boolean suppressed() { return suppressed; }
    public boolean handRaised() { return handRaised; }
    public boolean serverMuted() { return serverMuted; }

    /** Everyone else in this call right now, in join order (on a stage: the speakers). */
    public List<String> participants() {
        List<String> out = new ArrayList<>();
        if (channelId == null) return out;
        String me = myId();
        boolean stage = isStage();
        for (String u : inVoice(channelId)) {
            if (u.equals(me)) continue;
            if (stage) { com.fivecord.model.Guild.Voice v = guildVoice(u); if (v != null && v.suppress) continue; }
            out.add(u);
        }
        return out;
    }

    /** Stage: listeners (not me), hands raised first. */
    public List<String> audience() {
        List<String> up = new ArrayList<>(), rest = new ArrayList<>();
        if (!isStage()) return up;
        String me = myId();
        for (String u : inVoice(channelId)) {
            com.fivecord.model.Guild.Voice v = guildVoice(u);
            if (u.equals(me) || v == null || !v.suppress) continue;
            (v.requestToSpeak != null ? up : rest).add(u);
        }
        up.addAll(rest);
        return up;
    }

    /** Stage: whether this listener has their hand up. */
    public boolean handUp(String userId) {
        com.fivecord.model.Guild.Voice v = guildVoice(userId);
        return v != null && v.requestToSpeak != null;
    }

    private com.fivecord.model.Guild.Voice guildVoice(String userId) {
        com.fivecord.model.Guild g = guildId == null ? null : App.get().store.guild(guildId);
        return g == null ? null : g.voice.get(userId);
    }

    public int flags(String userId) {
        Integer f = userFlags.get(userId);
        if (f == null && guildId != null) {
            com.fivecord.model.Guild.Voice v = guildVoice(userId);
            if (v != null) return (v.video ? F_VIDEO : 0) | (v.stream ? F_STREAM : 0) | (v.mute || v.suppress ? F_MUTE : 0) | (v.deaf ? F_DEAF : 0);
        }
        return f == null ? 0 : f;
    }

    /** People sharing their screen in this call (not me). */
    public List<String> streamers() {
        List<String> out = new ArrayList<>();
        for (String u : participants()) if ((flags(u) & F_STREAM) != 0) out.add(u);
        return out;
    }

    /** The DM's other person, or the group's name (or its members). */
    public String title() {
        Channel c = channelId == null ? null : App.get().store.channel(channelId);
        if (guildId != null) return c != null && c.name != null ? c.name : "Voice";
        if (c != null && c.type == Channel.GROUP_DM) return c.title();
        User u = peerId == null ? null : App.get().store.knownUser(peerId);
        return u != null ? u.displayName() : c != null ? c.title() : "Call";
    }

    public String nameOf(String userId) {
        com.fivecord.Store store = App.get().store;
        User u = store.knownUser(userId);
        if (guildId != null) {
            com.fivecord.Store.Member m = store.member(guildId, userId);
            if (m != null && m.nick != null) return m.nick;
            com.fivecord.model.Guild.Voice v = guildVoice(userId);
            if (v != null && v.nick != null) return v.nick;
            if (u == null && v != null) u = v.user;
        }
        return u != null ? u.shownName() : "Someone";
    }

    /** "In call with A, B, 2 more • 3:07" / "In call in Weekend plans • 0:42" for the banner. */
    public String bannerText() {
        if (state == State.INCOMING) return "Incoming call · " + title();
        Channel c = App.get().store.channel(channelId);
        if (guildId != null) {
            com.fivecord.model.Guild g = App.get().store.guild(guildId);
            return (isStage() ? "On stage in " : "In voice in ") + title() + (g != null ? " (" + g.name + ")" : "") + " • "
                    + (state == State.CONNECTED ? elapsed() : "Connecting");
        }
        List<String> ps = participants();
        String who;
        if (c != null && c.type == Channel.GROUP_DM && c.name != null) {
            who = "in " + c.name;
        } else if (ps.isEmpty()) {
            who = "with " + title();
        } else {
            StringBuilder sb = new StringBuilder("with ");
            for (int i = 0; i < ps.size() && i < 2; i++) {
                if (i > 0) sb.append(", ");
                sb.append(nameOf(ps.get(i)));
            }
            if (ps.size() > 2) sb.append(", ").append(ps.size() - 2).append(" more");
            who = sb.toString();
        }
        String tail;
        switch (state) {
            case CONNECTED: tail = elapsed(); break;
            case OUTGOING: tail = statusLine().replace("…", ""); break;
            default: tail = "Connecting"; break;
        }
        return "In call " + who + " • " + tail;
    }

    private String elapsed() {
        long s = talkingSince == 0 ? 0 : (System.currentTimeMillis() - talkingSince) / 1000;
        return s >= 3600 ? String.format(java.util.Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60);
    }

    /** Whether we have a picture coming for this person (their camera is on). */
    public boolean hasVideo(String userId) {
        int[] v = remoteVideo.get(userId);
        return v != null && v.length > 0;
    }

    public boolean cameraOn() { return cameraOn; }
    public boolean cameraLive() { return cameraLive; }
    public boolean cameraFront() { return sender == null || sender.front(); }
    /** Whether this call can carry video at all (the voice server gave us a stream). */
    public boolean videoAvailable() { return conn != null && conn.videoReady(); }

    public String watching() { return watchUser; }
    private static final String WAITING = "Waiting for the picture…";
    private long streamSince, statsAt;
    private String statsLine;

    /** What the stream is doing; after a few seconds of waiting, says why there's no picture yet. */
    public String streamStatus() {
        String s = streamStatus;
        if (!WAITING.equals(s)) return s;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - streamSince < 6000) return s;
        if (statsLine == null || now - statsAt > 1000) {
            statsAt = now;
            int[] st = null;
            synchronized (lock) { if (streamMedia != 0) st = VoiceNative.mediaVideoStats(streamMedia); }
            if (st == null || st.length < 7) return s;
            statsLine = st[5] == 0 ? s + "\nNothing has arrived yet"
                    : st[0] == 0 && st[6] > 0 ? s + "\nCan't unlock it yet (encryption: " + st[6] + " frames)"
                    : st[0] == 0 ? s + "\n" + st[5] + " packets, no complete frame yet"
                    : s + "\n" + st[0] + " frames received, starting the decoder…";
        }
        return statsLine;
    }
    public boolean streamPaused() { return streamPaused; }
    /** Frames of the shared screen are on screen. */
    public boolean streamShowing() { return streamShowing; }

    public void addVideoListener(VideoListener l) { if (!videoListeners.contains(l)) videoListeners.add(l); }
    public void removeVideoListener(VideoListener l) { videoListeners.remove(l); }

    public Set<String> inVoice(String cid) {
        Channel c = cid == null ? null : App.get().store.channel(cid);
        if (c != null && c.guildId != null) {
            // server channels: the store keeps everyone's voice state from GUILD_CREATE on
            Set<String> out = new LinkedHashSet<>();
            com.fivecord.model.Guild g = App.get().store.guild(c.guildId);
            if (g != null) for (com.fivecord.model.Guild.Voice v : g.voiceIn(cid)) out.add(v.userId);
            return out;
        }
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
                boolean ringing = false;
                if (r != null) for (String u : r) if (!u.equals(myId())) ringing = true;
                if (ringing) return "Ringing…";
                return isGroup() ? "Waiting for others to join…" : "Waiting for them to join…";
            }
            case CONNECTED: {
                if (connStatus != null) return connStatus;
                if (isStage()) {
                    int a = audience().size();
                    return (suppressed ? handRaised ? "Hand raised · " : "Listening · " : "Speaker · ") + a + " listening · " + elapsed();
                }
                return elapsed();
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

    /** Who is talking right now (for the green rings in a group). */
    public Set<String> speaking() {
        Set<String> out = new HashSet<>();
        synchronized (lock) {
            if (media == 0 || conn == null) return out;
            for (int s : VoiceNative.mediaSpeaking(media)) {
                String u = conn.userForSsrc(s);
                if (u != null) out.add(u);
            }
        }
        return out;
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

    /**
     * Join a server voice or stage channel (the Join button). Leaves any other call first.
     * Returns false (with a toast) if it can't.
     */
    public boolean joinChannel(Channel c) {
        if (c == null || c.guildId == null || !c.isVoice() || !ready()) return false;
        if (c.myPerms != -1 && !com.fivecord.util.Perms.has(c.myPerms, com.fivecord.util.Perms.CONNECT)) {
            toast("You don't have permission to join this channel");
            return false;
        }
        if (active() && c.id.equals(channelId) && state != State.INCOMING) return true;
        if (active()) hangUp();
        stopRinging();
        begin(c.id);
        guildId = c.guildId;
        peerId = null;
        // a stage puts you in the audience; without Speak you can only listen
        if (c.myPerms != -1 && !com.fivecord.util.Perms.has(c.myPerms, com.fivecord.util.Perms.SPEAK)) muted = true;
        wantRing = false;
        join();
        changed();
        return true;
    }

    /** Stage: raise or lower your hand (ask the moderators to let you speak). */
    public void raiseHand(boolean up) {
        if (guildId == null || !isStage()) return;
        try {
            JSONObject b = new JSONObject().put("channel_id", channelId)
                    .put("request_to_speak_timestamp", up ? isoNow() : JSONObject.NULL);
            handRaised = up;
            App.get().api.patch("/guilds/" + guildId + "/voice-states/@me", b, toastOnError(up ? "Couldn't raise your hand" : "Couldn't lower your hand"));
        } catch (Exception ignored) {}
        changed();
    }

    /** Stage: become a speaker (moderators) or go back to the audience. */
    public void setStageSpeaker(String userId, boolean speak) {
        if (guildId == null || !isStage()) return;
        try {
            JSONObject b = new JSONObject().put("channel_id", channelId).put("suppress", !speak);
            boolean me = userId == null || userId.equals(myId());
            if (me && speak) b.put("request_to_speak_timestamp", JSONObject.NULL);
            App.get().api.patch("/guilds/" + guildId + "/voice-states/" + (me ? "@me" : userId), b,
                    toastOnError(speak ? "Couldn't make them a speaker" : "Couldn't move to the audience"));
        } catch (Exception ignored) {}
    }

    /** Stage moderator: may let people speak (Mute Members in this channel). */
    public boolean stageModerator() {
        Channel c = channelId == null ? null : App.get().store.channel(channelId);
        return c != null && (c.myPerms == -1 || com.fivecord.util.Perms.has(c.myPerms, com.fivecord.util.Perms.MUTE_MEMBERS));
    }

    private static String isoNow() {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date());
    }

    private Api.Callback toastOnError(final String what) {
        return new Api.Callback() {
            @Override public void onResult(String body) {}
            @Override public void onError(ApiException e) { toast(what + ": " + e.userMessage()); }
        };
    }

    // ---- soundboard ------------------------------------------------------------------

    /** Play a soundboard sound for everyone in this call (the button; Discord enforces the cooldown). */
    public void sendSound(final String soundId, String sourceGuildId, final double volume) {
        if (!active() || state == State.INCOMING || soundId == null) return;
        if (suppressed || serverMuted) { toast("You can't use the soundboard while you can't speak"); return; }
        try {
            JSONObject b = new JSONObject().put("sound_id", soundId);
            if (sourceGuildId != null) b.put("source_guild_id", sourceGuildId);
            App.get().api.post("/channels/" + channelId + "/send-soundboard-sound", b, new Api.Callback() {
                @Override public void onResult(String body) { playSound(soundId, volume); }
                @Override public void onError(ApiException e) { toast("Couldn't play the sound: " + e.userMessage()); }
            });
        } catch (Exception ignored) {}
    }

    /** Test hooks: the last sound asked for on this phone, and how many actually started playing. */
    public static volatile String lastSoundPlayed;
    public static volatile int soundsPlayed;

    /** VOICE_CHANNEL_EFFECT_SEND: someone in this call played a sound (or sent an emoji). */
    public void onEffect(JSONObject d) {
        if (!active() || state == State.INCOMING || deafened) return;
        String cid = User.str(d, "channel_id"), uid = User.str(d, "user_id"), sid = User.str(d, "sound_id");
        if (cid == null || !cid.equals(channelId) || sid == null || uid == null || uid.equals(myId())) return;
        playSound(sid, d.optDouble("sound_volume", 1.0));
    }

    /** Fetch the sound through our TLS stack (cached) and play it on the call's audio stream. */
    private void playSound(final String soundId, final double volume) {
        lastSoundPlayed = soundId;
        new Thread(new Runnable() { @Override public void run() {
            try {
                java.io.File f = new java.io.File(ctx.getCacheDir(), "sound_" + soundId.replaceAll("[^0-9a-zA-Z]", ""));
                if (!f.exists() || f.length() == 0) {
                    okhttp3.Response r = com.fivecord.net.Http.client(ctx).newCall(new okhttp3.Request.Builder()
                            .url(User.cdn + "/soundboard-sounds/" + soundId).build()).execute();
                    if (!r.isSuccessful() || r.body() == null) { r.close(); return; }
                    java.io.File tmp = new java.io.File(f.getPath() + ".part");
                    java.io.FileOutputStream out = new java.io.FileOutputStream(tmp);
                    out.write(r.body().bytes());
                    out.close();
                    r.close();
                    if (!tmp.renameTo(f)) return;
                }
                final String path = f.getPath();
                if (com.fivecord.ui.AudioPlayer.isOgg(f)) {
                    // Ogg Opus: MediaPlayer can't open it before Android 10; decode it ourselves
                    if (!active() || deafened) return;
                    float v = (float) Math.max(0, Math.min(1, volume));
                    soundsPlayed++;
                    com.fivecord.ui.AudioPlayer.playClip(f, AudioManager.STREAM_VOICE_CALL, v);
                    return;
                }
                main.post(new Runnable() { @Override public void run() {
                    if (!active() || deafened) return;
                    try {
                        final android.media.MediaPlayer mp = new android.media.MediaPlayer();
                        mp.setAudioStreamType(AudioManager.STREAM_VOICE_CALL);
                        mp.setDataSource(path);
                        float v = (float) Math.max(0, Math.min(1, volume));
                        mp.setVolume(v, v);
                        mp.setOnCompletionListener(new android.media.MediaPlayer.OnCompletionListener() {
                            @Override public void onCompletion(android.media.MediaPlayer m) { m.release(); }
                        });
                        mp.prepare();
                        mp.start();
                        soundsPlayed++;
                    } catch (Exception e) { Log.w(TAG, "sound", e); }
                }});
            } catch (Exception e) { Log.w(TAG, "sound download", e); }
        }}, "soundboard").start();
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
        stopWatching();
        App.get().gateway.voiceState(guildId, null, muted, deafened);
        // If they never picked up, stop their phones ringing too.
        if (rang) {
            Set<String> r = dmRinging.get(channelId);
            List<String> stop = new ArrayList<>();
            if (r != null) for (String u : r) if (!u.equals(myId()) && !inVoice(channelId).contains(u)) stop.add(u);
            if (stop.isEmpty() && peerId != null && !inVoice(channelId).contains(peerId)) stop.add(peerId);
            if (!stop.isEmpty()) stopRingingFor(channelId, stop);
        }
        VoiceConnection c = conn;
        conn = null;
        if (c != null) c.close();   // its onClosed stops audio and frees the engine
        else stopAudio();
        end(null);
    }

    public void setMuted(boolean m) {
        if (!m && (suppressed || serverMuted)) {
            toast(suppressed ? "You're in the audience. Raise your hand to speak." : "A moderator muted you here");
            return;
        }
        muted = m;
        if (!m && deafened) {              // unmuting while deafened undeafens too, as on Discord
            deafened = false;
            synchronized (lock) { if (audio != null) audio.setDeafened(false); }
        }
        applyMic();
        if (state != State.IDLE && state != State.INCOMING) sendVoiceState();
        changed();
    }

    /** The mic is off when muted, deafened, in a stage's audience or muted by a moderator. */
    private void applyMic() {
        synchronized (lock) { if (audio != null) audio.setMuted(muted || deafened || suppressed || serverMuted); }
    }

    private void sendVoiceState() {
        App.get().gateway.voiceState(guildId, channelId, muted || deafened, deafened, cameraLive);
    }

    public void setDeafened(boolean d) {
        deafened = d;
        synchronized (lock) {
            if (audio != null) audio.setDeafened(d);
        }
        applyMic();
        if (state != State.IDLE && state != State.INCOMING) sendVoiceState();
        changed();
    }

    // ---- camera ----------------------------------------------------------------------

    /** The camera button. Turning it on takes effect once the call screen gives us a preview. */
    public void setCamera(boolean on) {
        if (on && !videoAvailable()) { toast("Video isn't available in this call yet"); return; }
        cameraOn = on;
        if (!on) pauseCamera();
        else if (VideoSender.testPattern) startCamera(null, 0);    // emulator: no camera, no GPU preview
        changed();
    }

    /** The call screen's self-view is ready: start the camera on it. */
    public void startCamera(android.graphics.SurfaceTexture preview, int displayRotation) {
        if (!cameraOn) return;
        final VoiceConnection c = conn;
        synchronized (lock) {
            if (media == 0 || c == null || !c.videoReady()) return;
            if (sender != null) { sender.start(preview, displayRotation); return; }
            sender = new VideoSender(media, new VideoSender.Listener() {
                @Override public void onCameraStarted(final int w, final int h) {
                    main.post(new Runnable() { @Override public void run() {
                        if (conn != c || !cameraOn) return;
                        cameraW = w;
                        cameraH = h;
                        c.setVideo(true, w, h);
                        if (!cameraLive) { cameraLive = true; sendVoiceState(); }
                        changed();
                    }});
                }
                @Override public void onCameraFailed(final String reason) {
                    main.post(new Runnable() { @Override public void run() {
                        toast(reason);
                        cameraOn = false;
                        pauseCamera();
                        changed();
                    }});
                }
            });
            sender.start(preview, displayRotation);
        }
    }

    public void setCameraRotation(int displayRotation) {
        synchronized (lock) { if (sender != null) sender.setDisplayRotation(displayRotation); }
    }

    public void switchCamera() {
        synchronized (lock) { if (sender != null) sender.switchCamera(); }
        main.postDelayed(new Runnable() { @Override public void run() { changed(); } }, 300);
    }

    /** The self-view went away (call screen closed): stop sending until it's back. */
    public void pauseCamera() {
        VideoSender s;
        synchronized (lock) { s = sender; sender = null; }
        if (s != null) s.stop();
        if (conn != null) conn.setVideo(false, 0, 0);
        if (cameraLive) {
            cameraLive = false;
            if (state != State.IDLE && state != State.INCOMING) sendVoiceState();
        }
    }

    public int framesSent() {
        synchronized (lock) { return sender == null ? 0 : sender.framesSent.get(); }
    }

    public int framesDecoded(boolean stream) {
        synchronized (lock) {
            VideoReceiver r = stream ? streamRx : receiver;
            return r == null ? 0 : r.decoded.get();
        }
    }

    // ---- video on screen ---------------------------------------------------------------

    /** The call screen has a surface for this person's video (or {@link #STREAM}); null to let go. */
    public void bindVideo(String key, android.view.Surface s) {
        if (s == null) surfaces.remove(key); else surfaces.put(key, s);
        synchronized (lock) {
            if (STREAM.equals(key)) {
                if (streamRx != null && watchUser != null) streamRx.attach(watchUser, s);
            } else if (receiver != null) {
                receiver.attach(key, s);
            }
        }
        if (STREAM.equals(key) && s == null) streamShowing = false;
    }

    private VideoReceiver.Listener videoRelay(final boolean stream) {
        return new VideoReceiver.Listener() {
            @Override public void onVideoSize(final String user, final int w, final int h, final int rot) {
                main.post(new Runnable() { @Override public void run() {
                    for (VideoListener l : new ArrayList<>(videoListeners)) l.onVideoSize(stream ? STREAM : user, w, h, rot);
                }});
            }
            @Override public void onFirstFrame(final String user) {
                main.post(new Runnable() { @Override public void run() {
                    if (stream) { streamShowing = true; streamStatus = null; changed(); }
                    for (VideoListener l : new ArrayList<>(videoListeners)) l.onFirstFrame(stream ? STREAM : user);
                }});
            }
        };
    }

    // ---- watching a screen share -------------------------------------------------------

    public void watchStream(String userId) {
        if (!active() || state == State.INCOMING || userId == null) return;
        if (userId.equals(watchUser)) return;
        stopWatching();
        watchUser = userId;
        watchKey = guildId != null ? "guild:" + guildId + ":" + channelId + ":" + userId : "call:" + channelId + ":" + userId;
        streamStatus = "Joining " + nameOf(userId) + "'s screen…";
        streamShowing = streamPaused = false;
        App.get().gateway.streamWatch(watchKey, true);
        changed();
    }

    public void stopWatching() {
        if (watchKey == null) return;
        App.get().gateway.streamWatch(watchKey, false);
        closeStream();
        changed();
    }

    private void closeStream() {
        VoiceConnection c = streamConn;
        streamConn = null;
        if (c != null) c.close();               // its onClosed stops the receiver and the extra mix
        else stopStreamMedia();
        watchUser = watchKey = streamStatus = null;
        streamServerId = streamChannelId = streamEndpoint = streamToken = null;
        streamShowing = streamPaused = false;
    }

    private void stopStreamMedia() {
        VideoReceiver r;
        synchronized (lock) {
            r = streamRx;
            streamRx = null;
            if (audio != null) audio.setExtra(0);
            streamMedia = 0;
        }
        if (r != null) r.stop();
    }

    /** STREAM_CREATE / STREAM_UPDATE / STREAM_SERVER_UPDATE / STREAM_DELETE from the main gateway. */
    public void onStream(String type, JSONObject d) {
        String key = User.str(d, "stream_key");
        if (key == null || !key.equals(watchKey)) return;
        switch (type) {
            case "STREAM_CREATE": case "STREAM_UPDATE": {
                String sid = User.str(d, "rtc_server_id");
                if (sid != null) streamServerId = sid;
                String cid = User.str(d, "rtc_channel_id");
                if (cid != null) streamChannelId = cid;
                streamPaused = d.optBoolean("paused", false);
                break;
            }
            case "STREAM_SERVER_UPDATE": {
                String ep = User.str(d, "endpoint");
                String tok = User.str(d, "token");
                if (ep == null) break;                     // being moved; another update follows
                boolean moved = streamConn != null && (!ep.equals(streamEndpoint) || !tok.equals(streamToken));
                streamEndpoint = ep;
                streamToken = tok;
                if (moved) {
                    VoiceConnection c = streamConn;
                    streamConn = null;
                    c.close();
                }
                break;
            }
            case "STREAM_DELETE": {
                String reason = User.str(d, "reason");
                String who = nameOf(watchUser);
                closeStream();
                toast("stream_full".equals(reason) ? who + "'s stream is full"
                        : "unauthorized".equals(reason) ? "You can't watch this stream" : who + " stopped sharing");
                changed();
                return;
            }
            default: break;
        }
        maybeConnectStream();
        changed();
    }

    private void maybeConnectStream() {
        if (streamConn != null || watchKey == null || streamServerId == null || streamEndpoint == null
                || streamToken == null || sessionId == null) return;
        long group;
        try {
            // A stream's E2EE (MLS) group is its media session, rtc_server_id - 1. Not rtc_channel_id: with
            // that, every Welcome is rejected (wrong group) and the picture never unlocks.
            group = Long.parseLong(streamServerId) - 1;
        } catch (NumberFormatException e) { return; }
        final VoiceConnection[] self = new VoiceConnection[1];
        self[0] = new VoiceConnection(ctx, streamEndpoint, streamServerId, group, myId(), sessionId, streamToken,
                48000, true, new VoiceConnection.Listener() {
            @Override public void onConnected(final long m, int rate) {
                main.post(new Runnable() { @Override public void run() {
                    synchronized (lock) {
                        if (streamConn != self[0] || self[0].isClosed()) return;
                        streamMedia = m;
                        streamRx = new VideoReceiver(m, videoRelay(true));
                        if (audio != null) audio.setExtra(m);
                        android.view.Surface s = surfaces.get(STREAM);
                        if (s != null && watchUser != null) streamRx.attach(watchUser, s);
                    }
                    streamStatus = WAITING;
                    streamSince = android.os.SystemClock.elapsedRealtime();
                    changed();
                }});
            }
            @Override public void onStatus(final String st) {
                main.post(new Runnable() { @Override public void run() {
                    if (streamConn == self[0] && st != null && !streamShowing) { streamStatus = st; changed(); }
                }});
            }
            @Override public void onSecure(int v) {}
            @Override public void onPeers(Set<String> ids) {}
            @Override public void onVideo(final String uid, final int[] ssrcs) {
                main.post(new Runnable() { @Override public void run() {
                    synchronized (lock) {
                        if (streamConn != self[0] || streamRx == null) return;
                        streamRx.setUser(uid, ssrcs);
                        android.view.Surface s = surfaces.get(STREAM);
                        if (s != null && uid.equals(watchUser)) streamRx.attach(uid, s);
                    }
                }});
            }
            @Override public void onClosed(final boolean fatal, final String reason) {
                stopStreamMedia();                          // voice thread: before the engine goes
                main.post(new Runnable() { @Override public void run() {
                    if (streamConn != self[0]) return;
                    streamConn = null;
                    if (watchKey != null) {
                        toast("Stopped watching: " + reason);
                        App.get().gateway.streamWatch(watchKey, false);
                        closeStream();
                    }
                    changed();
                }});
            }
        });
        streamConn = self[0];
        streamConn.start();
    }

    public boolean noiseSuppression() { return App.get().prefs.noiseSuppression(); }

    public void setNoiseSuppression(boolean on) {
        App.get().prefs.setNoiseSuppression(on);
        synchronized (lock) { if (audio != null) audio.setNoiseSuppression(on); }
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
        int f = (d.optBoolean("self_video") ? F_VIDEO : 0) | (d.optBoolean("self_stream") ? F_STREAM : 0)
                | (d.optBoolean("self_mute") || d.optBoolean("mute") ? F_MUTE : 0)
                | (d.optBoolean("self_deaf") || d.optBoolean("deaf") ? F_DEAF : 0);
        if (cid == null) userFlags.remove(uid); else userFlags.put(uid, f);
        if (uid.equals(watchUser) && (cid == null || !cid.equals(channelId) || (f & F_STREAM) == 0)) {
            toast(nameOf(uid) + " stopped sharing");
            closeStream();
        }
        for (Map.Entry<String, Set<String>> e : dmVoice.entrySet()) {
            if (!e.getKey().equals(cid)) e.getValue().remove(uid);
        }
        if (cid != null) {
            Set<String> s = dmVoice.get(cid);
            if (s == null) dmVoice.put(cid, s = new LinkedHashSet<>());
            s.add(uid);
        }
        String me = myId();
        if (uid.equals(me) && guildId != null && cid != null && cid.equals(channelId)) {
            boolean wasSuppressed = suppressed;
            suppressed = d.optBoolean("suppress", false);
            serverMuted = d.optBoolean("mute", false);
            handRaised = User.str(d, "request_to_speak_timestamp") != null;
            if (wasSuppressed && !suppressed && isStage()) toast("You're a speaker now");
            applyMic();
        }
        String evGuild = User.str(d, "guild_id");
        boolean otherPlace = cid == null && (evGuild == null ? guildId != null : !evGuild.equals(guildId));
        if (uid.equals(me) && !otherPlace) {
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
        } else if (active() && state != State.INCOMING) {
            updateConnected();
        }
        changed();
    }

    public void onVoiceServer(JSONObject d) {
        String cid = User.str(d, "channel_id");
        if (cid == null) cid = User.str(d, "guild_id");
        String want = guildId != null ? guildId : channelId;
        if (!active() || state == State.INCOMING || cid == null || !cid.equals(want)) return;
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
        if (active() && cid.equals(channelId) && state != State.INCOMING) updateConnected();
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
        guildId = null;
        suppressed = handRaised = serverMuted = false;
        peerId = isGroup() ? null : peerOf(cid);
        speaker = App.get().prefs.callSpeaker();
        state = State.CONNECTING;
        sessionId = voiceToken = endpoint = null;
        rang = false;
        connStatus = null;
        daveVersion = -1;
        endTalking();
        endReason = null;
        CallService.start(ctx);
        changed();
    }

    private void join() {
        cameraOn = cameraLive = false;
        sendVoiceState();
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
        if (userId == null) return;
        List<String> one = new ArrayList<>();
        one.add(userId);
        stopRingingFor(cid, one);
    }

    private void stopRingingFor(String cid, List<String> userIds) {
        if (cid == null || userIds.isEmpty()) return;
        try {
            JSONObject body = new JSONObject();
            JSONArray r = new JSONArray();
            for (String u : userIds) r.put(u);
            body.put("recipients", r);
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
        guildId = null;
        peerId = isGroup() ? null : peerOf(cid);
        state = State.INCOMING;
        endReason = null;
        daveVersion = -1;
        connStatus = null;
        endTalking();
        startRinging();
        CallService.start(ctx);
        main.postDelayed(ringTimeout, RING_TIMEOUT_MS);
        // In the app already: straight to the call screen (otherwise the full-screen notification does it).
        if (App.get().isForeground()) ctx.startActivity(screen());
    }

    private final Runnable ringTimeout = new Runnable() { @Override public void run() {
        if (state == State.INCOMING) { stopRinging(); end("Missed call"); }
    }};

    /** Someone else is here (connected) or everyone else left (back to waiting). */
    private void updateConnected() {
        if (media == 0 || (state != State.OUTGOING && state != State.CONNECTED)) return;
        if (guildId != null) {                      // a channel: you're in as soon as you're connected
            state = State.CONNECTED;
            if (talkingSince == 0) talkingSince = System.currentTimeMillis();
            return;
        }
        boolean others = !participants().isEmpty();
        if (others && state == State.OUTGOING) {
            state = State.CONNECTED;
            if (talkingSince == 0) talkingSince = System.currentTimeMillis();
        } else if (!others && state == State.CONNECTED) {
            state = State.OUTGOING;
            endTalking();
        }
    }

    private void maybeConnect() {
        if (conn != null || sessionId == null || voiceToken == null || endpoint == null) return;
        App app = App.get();
        final int micRate = AudioIO.pickMicRate();
        final VoiceConnection[] self = new VoiceConnection[1];
        // server id: the guild for channels, the DM channel for calls; the E2EE group is always the channel
        self[0] = new VoiceConnection(ctx, endpoint, guildId != null ? guildId : channelId, Long.parseLong(channelId), myId(),
                sessionId, voiceToken, micRate, false, new VoiceConnection.Listener() {
            @Override public void onVideo(final String uid, final int[] ssrcs) {
                main.post(new Runnable() { @Override public void run() {
                    if (conn != self[0]) return;
                    if (ssrcs.length == 0) remoteVideo.remove(uid); else remoteVideo.put(uid, ssrcs);
                    synchronized (lock) { if (receiver != null) receiver.setUser(uid, ssrcs); }
                    changed();
                }});
            }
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
                        App.get().gateway.voiceState(guildId, null, muted, deafened);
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
            audio.setMuted(muted || deafened || suppressed || serverMuted);
            audio.setDeafened(deafened);
            audio.setNoiseSuppression(App.get().prefs.noiseSuppression());
            audio.start(speaker);
            receiver = new VideoReceiver(m, videoRelay(false));
            for (Map.Entry<String, int[]> e : remoteVideo.entrySet()) receiver.setUser(e.getKey(), e.getValue());
            for (Map.Entry<String, android.view.Surface> e : surfaces.entrySet()) {
                if (!STREAM.equals(e.getKey())) receiver.attach(e.getKey(), e.getValue());
            }
        }
        connStatus = null;
        state = State.OUTGOING;
        updateConnected();
        changed();
    }

    /** Stops everything that uses the call's media engine (any thread; it's freed right after). */
    private void stopAudio() {
        AudioIO a;
        VideoReceiver r;
        VideoSender vs;
        synchronized (lock) {
            a = audio;
            audio = null;
            r = receiver;
            receiver = null;
            vs = sender;
            sender = null;
            media = 0;
        }
        if (vs != null) vs.stop();
        if (r != null) r.stop();
        if (a != null) { a.setExtra(0); a.stop(); }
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
        if (watchKey != null) { App.get().gateway.streamWatch(watchKey, false); closeStream(); }
        cameraOn = cameraLive = false;
        remoteVideo.clear();
        state = State.IDLE;
        endReason = reason;
        wantRing = rang = false;
        sessionId = voiceToken = endpoint = null;
        connStatus = null;
        endTalking();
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
