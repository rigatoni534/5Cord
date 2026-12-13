package com.fivecord.ui;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.model.Channel;
import com.fivecord.model.User;
import com.fivecord.util.Icons;
import com.fivecord.util.Palette;
import com.fivecord.voice.Calls;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The call screen. Ringing: who's calling, Decline / Accept. In the call: a tile for everyone
 * (their camera, or their picture with a green ring while they talk), screen shares to watch,
 * and the controls. The ⌄ button (or Back) goes back to the app and leaves the call running;
 * a green banner on every screen brings you back here.
 */
public final class CallActivity extends Activity implements Calls.Listener, Calls.VideoListener {
    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(com.fivecord.util.Look.wrap(base)); }

    private static final int REQ_MIC = 41, REQ_CAM = 42;
    private static final int GREEN = 0xFF3BA55D, RED = 0xFFED4245;

    private final Handler h = new Handler();
    private float density;
    private Calls calls;

    // ringing
    private LinearLayout incomingBox;
    private TextView inName, inStatus;
    private ImageView inAvatar;
    private Ring inRing;
    // in the call
    private LinearLayout callBox;
    private TextView title, status, secure;
    private ImageView noise;
    private int noiseShown = -1;
    private TileGrid stage;
    private LinearLayout pills;
    private HorizontalScrollView pillScroll;
    private LinearLayout buttons;
    private final Map<String, Tile> tiles = new HashMap<>();
    private String focus;
    private Calls.State shownState;
    private android.os.PowerManager.WakeLock proximity;
    private boolean pendingAccept, resumed;

    public static void open(Context c) { c.startActivity(Calls.get().screen()); }

    private int dp(float v) { return (int) (v * density + 0.5f); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        registerBack();
        density = getResources().getDisplayMetrics().density;
        calls = Calls.get();
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);
        Palette p = Palette.get();
        w.setStatusBarColor(p.bgDarkest);
        w.setNavigationBarColor(p.bgDarkest);

        FrameLayout root = new FrameLayout(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{p.bgDarkest, Palette.blend(p.bgDarkest, p.accent, 0.18f), p.bgDarkest}));

        // ---- ringing layout
        incomingBox = new LinearLayout(this);
        incomingBox.setOrientation(LinearLayout.VERTICAL);
        incomingBox.setGravity(Gravity.CENTER_HORIZONTAL);
        incomingBox.setPadding(dp(24), dp(56), dp(24), dp(32));
        FrameLayout pic = new FrameLayout(this);
        inRing = new Ring(this);
        pic.addView(inRing, new FrameLayout.LayoutParams(dp(152), dp(152)));
        inAvatar = new ImageView(this);
        pic.addView(inAvatar, new FrameLayout.LayoutParams(dp(128), dp(128), Gravity.CENTER));
        incomingBox.addView(pic, new LinearLayout.LayoutParams(dp(152), dp(152)));
        inName = text(26, p.textBright, true);
        inName.setPadding(0, dp(20), 0, dp(4));
        incomingBox.addView(inName);
        inStatus = text(16, p.textMuted, false);
        incomingBox.addView(inStatus);
        incomingBox.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        LinearLayout inButtons = new LinearLayout(this);
        inButtons.setGravity(Gravity.CENTER);
        inButtons.addView(button(R.drawable.mi_call_end, RED, "Decline", "call_decline", true, new View.OnClickListener() {
            @Override public void onClick(View x) { calls.decline(); }
        }));
        inButtons.addView(gap(48));
        inButtons.addView(button(R.drawable.mi_call, GREEN, "Accept", "call_accept", true, new View.OnClickListener() {
            @Override public void onClick(View x) { accept(); }
        }));
        incomingBox.addView(inButtons, new LinearLayout.LayoutParams(-1, -2));
        root.addView(incomingBox, new FrameLayout.LayoutParams(-1, -1));

        // ---- call layout
        callBox = new LinearLayout(this);
        callBox.setOrientation(LinearLayout.VERTICAL);
        callBox.setPadding(dp(8), dp(4), dp(8), dp(16));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView min = new ImageView(this);
        min.setTag("call_minimize");
        min.setScaleType(ImageView.ScaleType.CENTER);
        min.setImageDrawable(Icons.get(this, R.drawable.mi_expand_more, p.textBright, 28));
        min.setBackground(Palette.round(0, dp(22)));
        min.setContentDescription("Back to 12Cord (the call keeps going)");
        min.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { minimize(); } });
        top.addView(min, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.setPadding(dp(6), 0, dp(6), 0);
        title = text(17, p.textBright, true);
        title.setGravity(Gravity.START);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        names.addView(title);
        status = text(13, p.textMuted, false);
        status.setGravity(Gravity.START);
        status.setTag("call_status");
        status.setSingleLine(true);
        status.setEllipsize(TextUtils.TruncateAt.END);
        names.addView(status);
        top.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        secure = text(12, p.textMuted, false);
        secure.setTag("call_secure");
        top.addView(secure, new LinearLayout.LayoutParams(-2, -2));
        noise = new ImageView(this);
        noise.setTag("call_noise");
        noise.setScaleType(ImageView.ScaleType.CENTER);
        noise.setBackground(Palette.round(0, dp(20)));
        noise.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            calls.setNoiseSuppression(!calls.noiseSuppression());
            Toast.makeText(CallActivity.this, calls.noiseSuppression() ? "Noise suppression on" : "Noise suppression off",
                    Toast.LENGTH_SHORT).show();
        } });
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(dp(40), dp(40));
        nlp.leftMargin = dp(4);
        top.addView(noise, nlp);
        callBox.addView(top, new LinearLayout.LayoutParams(-1, dp(52)));

        stage = new TileGrid(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, 0, 1);
        slp.topMargin = dp(4);
        callBox.addView(stage, slp);

        pillScroll = new HorizontalScrollView(this);
        pillScroll.setHorizontalScrollBarEnabled(false);
        pills = new LinearLayout(this);
        pills.setGravity(Gravity.CENTER);
        pills.setPadding(0, dp(10), 0, 0);
        // fillViewport centres a short row; a long one (a stage's pills) scrolls from its start, not clipped
        pillScroll.setFillViewport(true);
        pillScroll.addView(pills, new FrameLayout.LayoutParams(-2, -2));
        callBox.addView(pillScroll, new LinearLayout.LayoutParams(-1, -2));

        buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER);
        buttons.setPadding(0, dp(14), 0, 0);
        callBox.addView(buttons, new LinearLayout.LayoutParams(-1, -2));
        buildButtons();
        root.addView(callBox, new FrameLayout.LayoutParams(-1, -1));

        setContentView(root);
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        try { proximity = pm.newWakeLock(android.os.PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "5cord:call"); }
        catch (Throwable ignored) {}
    }

    /** setText relays the whole screen out even for the same text: skip that while video plays. */
    static void setIfChanged(TextView t, CharSequence s) {
        if (!android.text.TextUtils.equals(t.getText(), s)) t.setText(s);
    }

    private TextView text(float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private final Runnable finisher = new Runnable() { @Override public void run() { finish(); } };

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        calls.addListener(this);
        calls.addVideoListener(this);
        if (!calls.active()) { finish(); return; }
        h.removeCallbacks(finisher);   // reused for a new call while the last one was closing
        shownState = null;
        onCallChanged();
        h.post(tick);
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        calls.removeListener(this);
        calls.removeVideoListener(this);
        h.removeCallbacks(tick);
        setProximity(false);
        // Off screen: let go of every surface (the camera pauses, video stops decoding).
        for (Tile t : tiles.values()) t.setVideo(false);
        stage.removeAllViews();
        tiles.clear();
    }

    private final Runnable tick = new Runnable() { @Override public void run() {
        if (calls.state() == Calls.State.INCOMING) {
            inStatus.setText(calls.statusLine());
        } else {
            setIfChanged(status, statusText());
            Set<String> talking = calls.speaking();
            String me = myId();
            for (Map.Entry<String, Tile> e : tiles.entrySet()) {
                boolean on = me != null && me.equals(e.getKey()) ? calls.micLevel() > 0.12f && !calls.muted()
                        : talking.contains(e.getKey());
                e.getValue().setSpeaking(on);
            }
            Tile st = tiles.get(Calls.STREAM);
            if (st != null) st.setNote(calls.streamShowing() ? null : calls.streamPaused() ? "Paused" : calls.streamStatus());
        }
        h.postDelayed(this, 150);
    }};

    private String statusText() {
        String s = calls.statusLine();
        if (calls.state() == Calls.State.CONNECTED && calls.isGroup()) {
            int n = calls.participants().size() + 1;
            s = n + " people · " + s;
        }
        return s;
    }

    @Override public void onCallChanged() {
        if (!calls.active()) {
            String why = calls.endReason() != null ? calls.endReason() : "Call ended";
            status.setText(why);
            inStatus.setText(why);
            buttons.setVisibility(View.INVISIBLE);
            incomingBox.findViewWithTag("call_accept").setVisibility(View.INVISIBLE);
            incomingBox.findViewWithTag("call_decline").setVisibility(View.INVISIBLE);
            for (Tile t : tiles.values()) t.setVideo(false);
            setProximity(false);
            h.removeCallbacks(tick);
            h.postDelayed(finisher, 1200);
            return;
        }
        h.removeCallbacks(finisher);
        buttons.setVisibility(View.VISIBLE);
        boolean ringing = calls.state() == Calls.State.INCOMING;
        if (calls.state() != shownState) {
            shownState = calls.state();
            incomingBox.setVisibility(ringing ? View.VISIBLE : View.GONE);
            callBox.setVisibility(ringing ? View.GONE : View.VISIBLE);
            incomingBox.findViewWithTag("call_accept").setVisibility(View.VISIBLE);
            incomingBox.findViewWithTag("call_decline").setVisibility(View.VISIBLE);
            if (ringing) showIncoming();
        }
        if (ringing) {
            inStatus.setText(calls.statusLine());
            setProximity(false);
            return;
        }
        Palette p = Palette.get();
        title.setText(calls.title());
        status.setText(statusText());
        int v = calls.daveVersion();
        if (v > 0) {
            secure.setText("E2EE");
            Icons.left(secure, R.drawable.mi_lock, GREEN, 14);
            secure.setTextColor(GREEN);
            secure.setContentDescription("End-to-end encrypted");
        } else {
            secure.setText("");
            Icons.left(secure, v == 0 ? R.drawable.mi_lock : 0, p.textMuted, 14);
            secure.setContentDescription(v == 0 ? "Encrypted to Discord's servers" : null);
        }
        int ns = calls.noiseSuppression() ? 1 : 0;
        if (ns != noiseShown) {
            noiseShown = ns;
            noise.setImageDrawable(Icons.get(this, R.drawable.mi_graphic_eq, ns == 1 ? GREEN : p.textMuted, 22));
            noise.setAlpha(ns == 1 ? 1f : 0.6f);
            noise.setContentDescription(ns == 1 ? "Noise suppression is on" : "Noise suppression is off");
        }
        refreshButtons();
        if (resumed) syncTiles();
        syncPills();
        boolean anyVideo = calls.cameraOn() || calls.watching() != null;
        for (String u : calls.participants()) anyVideo |= calls.hasVideo(u);
        // Earpiece and no video: let the proximity sensor blank the screen against a cheek.
        setProximity(!calls.speaker() && !anyVideo);
    }

    private void showIncoming() {
        inName.setText(calls.title());
        Channel c = App.get().store.channel(calls.channelId());
        User peer = calls.peerId() == null ? null : App.get().store.knownUser(calls.peerId());
        if (peer != null) {
            App.get().images.load(inAvatar, peer.avatarOrDefault(256), dp(128), dp(128), true);
        } else if (c != null && c.icon != null) {
            App.get().images.load(inAvatar, "https://cdn.discordapp.com/channel-icons/" + c.id + "/" + c.icon + ".png?size=256",
                    dp(128), dp(128), true);
        } else {
            inAvatar.setScaleType(ImageView.ScaleType.CENTER);
            inAvatar.setImageDrawable(Icons.get(this, R.drawable.mi_group, 0xFFFFFFFF, 64));
            inAvatar.setBackground(Palette.round(Palette.get().accent, dp(64)));
        }
        inStatus.setText(calls.statusLine());
    }

    // ---- tiles ---------------------------------------------------------------------------

    private String myId() {
        User me = App.get().store.me;
        return me == null ? null : me.id;
    }

    /** One tile per person (me last), plus the shared screen being watched. */
    private void syncTiles() {
        List<String> want = new ArrayList<>();
        if (calls.watching() != null) want.add(Calls.STREAM);
        List<String> ps = calls.participants();
        if (ps.isEmpty() && calls.peerId() != null) ps.add(calls.peerId());     // still ringing them
        want.addAll(ps);
        String me = myId();
        if (me != null) want.add(me);
        for (String k : new ArrayList<>(tiles.keySet())) {
            if (!want.contains(k)) {
                Tile t = tiles.remove(k);
                t.setVideo(false);
                stage.removeView(t);
                if (k.equals(focus)) focus = null;
            }
        }
        for (int i = 0; i < want.size(); i++) {
            String k = want.get(i);
            Tile t = tiles.get(k);
            if (t == null) {
                t = new Tile(this, k);
                tiles.put(k, t);
                stage.addView(t);
            }
            boolean mine = k.equals(me);
            boolean present = Calls.STREAM.equals(k) || mine || calls.inVoice(calls.channelId()).contains(k);
            t.setPresent(present);
            int fl = mine ? 0 : calls.flags(k);
            t.setVoice(mine ? calls.muted() : (fl & Calls.F_MUTE) != 0, mine ? calls.deafened() : (fl & Calls.F_DEAF) != 0);
            t.setVideo(Calls.STREAM.equals(k) || (mine ? calls.cameraOn() : calls.hasVideo(k)));
        }
        if (calls.watching() != null && focus == null && !Calls.STREAM.equals(stage.lastAutoFocus)) {
            focus = Calls.STREAM;                       // just started watching: the screen fills the stage
            stage.lastAutoFocus = Calls.STREAM;
        }
        if (calls.watching() == null) stage.lastAutoFocus = null;
        if (focus != null && !tiles.containsKey(focus)) focus = null;
        stage.setOrder(want, focus);
    }

    private String pillsShown;

    private void syncPills() {
        // Rebuild only when the list changes: refresh() runs on every call event.
        StringBuilder sig = new StringBuilder(String.valueOf(calls.watching()));
        for (String u : calls.streamers()) sig.append(',').append(u).append('=').append(calls.nameOf(u));
        boolean stage = calls.isStage(), live = calls.state() == Calls.State.CONNECTED || calls.state() == Calls.State.OUTGOING;
        sig.append('|').append(live).append(stage).append(calls.suppressed()).append(calls.handRaised()).append(calls.audience().size());
        if (sig.toString().equals(pillsShown)) return;
        pillsShown = sig.toString();
        pills.removeAllViews();
        int glass = Palette.alpha(0xFFFFFFFF, 0x33);
        if (stage) {
            if (calls.suppressed()) {
                if (calls.stageModerator()) pills.addView(pill(R.drawable.mi_mic, "Speak", "stage_speak", GREEN,
                        new View.OnClickListener() { @Override public void onClick(View v) { calls.setStageSpeaker(null, true); } }));
                else pills.addView(pill(R.drawable.mi_campaign, calls.handRaised() ? "Lower hand" : "Raise hand", "stage_hand",
                        calls.handRaised() ? GREEN : glass,
                        new View.OnClickListener() { @Override public void onClick(View v) { calls.raiseHand(!calls.handRaised()); } }));
            } else {
                pills.addView(pill(R.drawable.mi_mic_off, "Move to audience", "stage_audience", glass,
                        new View.OnClickListener() { @Override public void onClick(View v) { calls.setStageSpeaker(null, false); } }));
            }
            pills.addView(pill(R.drawable.mi_people, calls.audience().size() + " listening", "stage_listeners", glass,
                    new View.OnClickListener() { @Override public void onClick(View v) { showAudience(); } }));
        }
        if (live) pills.addView(pill(R.drawable.mi_campaign, "Soundboard", "call_soundboard", glass,
                new View.OnClickListener() { @Override public void onClick(View v) { Soundboard.open(CallActivity.this); } }));
        if (calls.guildId() != null) pills.addView(pill(R.drawable.mi_chat, "Chat", "call_chat", glass,
                new View.OnClickListener() { @Override public void onClick(View v) {
                    com.fivecord.model.Channel ch = com.fivecord.App.get(CallActivity.this).store.channel(calls.channelId());
                    if (ch != null) ChatActivity.open(CallActivity.this, ch);
                } }));
        for (final String u : calls.streamers()) {
            if (u.equals(calls.watching())) continue;
            pills.addView(pill(R.drawable.mi_screen_share, "Watch " + calls.nameOf(u) + "'s screen", "call_watch_" + u,
                    GREEN, new View.OnClickListener() { @Override public void onClick(View v) { calls.watchStream(u); } }));
        }
        if (calls.watching() != null) {
            pills.addView(pill(R.drawable.mi_stop, "Stop watching", "call_stop_watching", Palette.alpha(0xFFFFFFFF, 0x33),
                    new View.OnClickListener() { @Override public void onClick(View v) { calls.stopWatching(); } }));
        }
        pillScroll.setVisibility(pills.getChildCount() > 0 ? View.VISIBLE : View.GONE);
    }

    /** Stage listeners; moderators can invite one to speak. */
    private void showAudience() {
        final List<String> aud = calls.audience();
        if (aud.isEmpty()) { Toast.makeText(this, "No one else is listening", Toast.LENGTH_SHORT).show(); return; }
        final boolean mod = calls.stageModerator();
        BottomSheet sh = new BottomSheet(this).title(mod ? "Listening · tap to invite to speak" : "Listening");
        final List<String> labels = new ArrayList<>();
        for (String u : aud) {
            String l = calls.nameOf(u) + (calls.handUp(u) ? "  ·  hand raised" : "");
            labels.add(l);
            sh.add(calls.handUp(u) ? R.drawable.mi_campaign : R.drawable.mi_person, l);
        }
        sh.show(new BottomSheet.OnPick() { @Override public void onPick(String label) {
            int i = labels.indexOf(label);
            if (i >= 0 && mod) calls.setStageSpeaker(aud.get(i), true);
        }});
    }

    private TextView pill(int icon, String label, String tag, int bg, View.OnClickListener l) {
        TextView t = text(14, 0xFFFFFFFF, true);
        t.setTag(tag);
        t.setText(label);
        t.setPadding(dp(14), dp(8), dp(16), dp(8));
        Icons.left(t, icon, 0xFFFFFFFF, 18);
        t.setCompoundDrawablePadding(dp(6));
        t.setBackground(Palette.round(bg, dp(18)));
        t.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = lp.rightMargin = dp(4);
        t.setLayoutParams(lp);
        return t;
    }

    @Override public void onVideoSize(String key, int w, int hgt, int rotation) {
        Tile t = tiles.get(key);
        if (t != null) t.setSize(w, hgt, rotation);
    }

    @Override public void onFirstFrame(String key) {
        Tile t = tiles.get(key);
        if (t != null) t.showFrames();
    }

    private void toggleFocus(String key) {
        focus = key.equals(focus) ? null : key;
        stage.setOrder(stage.order, focus);
        for (Tile t : tiles.values()) t.fit();
    }

    private int displayRotation() {
        switch (getWindowManager().getDefaultDisplay().getRotation()) {
            case Surface.ROTATION_90: return 90;
            case Surface.ROTATION_180: return 180;
            case Surface.ROTATION_270: return 270;
            default: return 0;
        }
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        calls.setCameraRotation(displayRotation());
        stage.requestLayout();
        h.postDelayed(new Runnable() { @Override public void run() { for (Tile t : tiles.values()) t.fit(); } }, 100);
    }

    /** A person in the call: their camera, or their picture; name and mute at the bottom. */
    private final class Tile extends FrameLayout implements TextureView.SurfaceTextureListener {
        final String key;
        final boolean mine, stream;
        final ImageView avatar;
        final Ring ring;
        final TextView label, note;
        TextureView video;
        SurfaceTexture texture;
        Surface surface;
        int vw, vh, rot;
        boolean framesShown;
        int voiceIcon;
        ImageView flip;

        Tile(Context c, final String key) {
            super(c);
            this.key = key;
            stream = Calls.STREAM.equals(key);
            mine = key.equals(myId());
            setTag("tile_" + key);
            Palette p = Palette.get();
            setBackground(Palette.round(Palette.alpha(p.bgDarker, 0xCC), dp(10)));
            setClipToOutline(true);
            ring = new Ring(c);
            addView(ring, new FrameLayout.LayoutParams(dp(100), dp(100), Gravity.CENTER));
            avatar = new ImageView(c);
            addView(avatar, new FrameLayout.LayoutParams(dp(80), dp(80), Gravity.CENTER));
            String uid = stream ? calls.watching() : key;
            User u = uid == null ? null : App.get().store.knownUser(uid);
            if (u != null) App.get().images.load(avatar, u.avatarOrDefault(256), dp(80), dp(80), true);
            label = text(12, 0xFFFFFFFF, true);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setPadding(dp(8), dp(3), dp(8), dp(3));
            label.setBackground(Palette.round(0x99000000, dp(6)));
            label.setText(stream ? calls.nameOf(calls.watching()) + "'s screen" : mine ? "You" : calls.nameOf(key));
            FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
            llp.leftMargin = llp.bottomMargin = dp(6);
            llp.rightMargin = dp(40);
            addView(label, llp);
            note = text(13, 0xFFFFFFFF, false);
            note.setVisibility(GONE);
            FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
            nlp.bottomMargin = dp(36);
            addView(note, nlp);
            setOnClickListener(new OnClickListener() { @Override public void onClick(View v) {
                if (video != null) toggleFocus(key);
            }});
        }

        @Override protected void onSizeChanged(int w, int hgt, int ow, int oh) {
            super.onSizeChanged(w, hgt, ow, oh);
            int s = Math.min(dp(96), (int) (Math.min(w, hgt) * 0.5f));
            avatar.getLayoutParams().width = avatar.getLayoutParams().height = s;
            ring.getLayoutParams().width = ring.getLayoutParams().height = s + dp(20);
            avatar.requestLayout();
            ring.requestLayout();
            fit();
        }

        void setPresent(boolean present) { setAlpha(present ? 1f : 0.55f); }

        /** Deafened shows the crossed-out headset (it implies muted), else the crossed-out mic. */
        void setVoice(boolean m, boolean d) {
            int icon = d ? R.drawable.mi_headset_off : m ? R.drawable.mi_mic_off : 0;
            if (icon == voiceIcon) return;
            voiceIcon = icon;
            Icons.left(label, icon, d ? RED : 0xFFFFFFFF, 14);
            label.setCompoundDrawablePadding(dp(3));
        }

        private boolean lit;

        void setSpeaking(boolean on) {
            ring.set(on, 0);
            boolean l = on && video != null;
            if (l == lit) return;
            lit = l;
            GradientDrawable g = null;
            if (l) {
                g = new GradientDrawable();
                g.setCornerRadius(dp(10));
                g.setStroke(dp(3), GREEN);
            }
            setForeground(g);
        }

        void setNote(String s) {
            setIfChanged(note, s);
            note.setVisibility(s == null ? GONE : VISIBLE);
        }

        void setVideo(boolean on) {
            if (on == (video != null)) return;
            if (on) {
                video = new TextureView(getContext());
                video.setSurfaceTextureListener(this);
                addView(video, 0, new FrameLayout.LayoutParams(-1, -1));
                framesShown = mine;                  // our own preview shows as soon as the camera runs
                video.setAlpha(framesShown ? 1f : 0f);
                if (mine && VideoSenderInfo.twoCameras()) addFlip();
                // Tests on an emulator without a GPU: no preview surface ever arrives.
                if (mine && com.fivecord.voice.VideoSender.testPattern) calls.startCamera(null, displayRotation());
            } else {
                TextureView v = video;
                video = null;
                framesShown = false;
                if (flip != null) { removeView(flip); flip = null; }
                removeView(v);                       // fires onSurfaceTextureDestroyed
                release();
                avatar.setVisibility(VISIBLE);
                ring.setVisibility(VISIBLE);
            }
        }

        private void addFlip() {
            flip = new ImageView(getContext());
            flip.setTag("call_switch_camera");
            flip.setScaleType(ImageView.ScaleType.CENTER);
            flip.setImageDrawable(Icons.get(getContext(), R.drawable.mi_switch_camera, 0xFFFFFFFF, 20));
            flip.setBackground(Palette.round(0x99000000, dp(16)));
            flip.setContentDescription("Switch camera");
            flip.setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { calls.switchCamera(); } });
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(32), dp(32), Gravity.TOP | Gravity.END);
            lp.topMargin = lp.rightMargin = dp(6);
            addView(flip, lp);
        }

        void showFrames() {
            framesShown = true;
            if (video != null) video.setAlpha(1f);
            avatar.setVisibility(INVISIBLE);
            ring.setVisibility(INVISIBLE);
            fit();
        }

        void setSize(int w, int hgt, int r) {
            vw = w;
            vh = hgt;
            rot = r;
            fit();
        }

        /** Scale (and turn) the picture: fill the tile in the grid, fit it whole when focused. */
        void fit() {
            if (video == null || getWidth() == 0) return;
            float W = getWidth(), H = getHeight();
            int w = vw, hh = vh, r = rot;
            if (mine) {
                // The camera preview arrives already turned upright (setDisplayOrientation).
                int dispRot = displayRotation();
                boolean portrait = dispRot == 0 || dispRot == 180;
                w = portrait ? 3 : 4;
                hh = portrait ? 4 : 3;
                r = 0;
            }
            if (w <= 0 || hh <= 0) { video.setTransform(null); return; }
            float rw = r % 180 == 0 ? w : hh, rh = r % 180 == 0 ? hh : w;
            boolean fitWhole = key.equals(focus) || stream;
            float s = fitWhole ? Math.min(W / rw, H / rh) : Math.max(W / rw, H / rh);
            Matrix m = new Matrix();
            m.postScale(w * s / W, hh * s / H, W / 2, H / 2);
            if (r != 0) m.postRotate(r, W / 2, H / 2);
            video.setTransform(m);
        }

        private void release() {
            if (mine) calls.pauseCamera();
            else calls.bindVideo(key, null);
            final Surface s = surface;
            final SurfaceTexture st = texture;
            surface = null;
            texture = null;
            // Give the decoder a moment to let go before the buffers go away.
            h.postDelayed(new Runnable() { @Override public void run() {
                if (s != null) s.release();
                if (st != null) st.release();
            }}, 600);
        }

        @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int hgt) {
            texture = st;
            if (mine) {
                calls.startCamera(st, displayRotation());
            } else {
                surface = new Surface(st);
                calls.bindVideo(key, surface);
            }
            fit();
        }

        @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int hgt) { fit(); }

        @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
            if (texture == st) release();
            return false;                            // released by release(), a little later
        }

        @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {
            if (!framesShown && !mine) showFrames();
        }
    }

    /** Lays tiles out in a grid (1–2 columns in portrait), or one tile filling the stage. */
    private final class TileGrid extends ViewGroup {
        List<String> order = new ArrayList<>();
        String focused, lastAutoFocus;

        TileGrid(Context c) { super(c); }

        void setOrder(List<String> o, String f) {
            order = new ArrayList<>(o);
            focused = f;
            requestLayout();
        }

        @Override protected void onMeasure(int ws, int hs) {
            setMeasuredDimension(MeasureSpec.getSize(ws), MeasureSpec.getSize(hs));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int W = r - l, H = b - t, gap = dp(6);
            List<Tile> shown = new ArrayList<>();
            if (focused != null && tiles.get(focused) != null) shown.add(tiles.get(focused));
            else for (String k : order) if (tiles.get(k) != null) shown.add(tiles.get(k));
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (!shown.contains(v)) { v.setVisibility(GONE); }
            }
            int n = shown.size();
            if (n == 0) return;
            boolean landscape = W > H;
            int cols = n == 1 ? 1 : n == 2 ? (landscape ? 2 : 1) : landscape ? (n <= 4 ? 2 : n <= 6 ? 3 : 4) : 2;
            int rows = (n + cols - 1) / cols;
            int cw = (W - gap * (cols - 1)) / cols, ch = (H - gap * (rows - 1)) / rows;
            for (int i = 0; i < n; i++) {
                Tile v = shown.get(i);
                v.setVisibility(VISIBLE);
                int row = i / cols, col = i % cols;
                int inRow = Math.min(cols, n - row * cols);
                int x0 = (W - (inRow * cw + (inRow - 1) * gap)) / 2;    // centre a short last row
                int x = x0 + col * (cw + gap), y = row * (ch + gap);
                v.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY));
                v.layout(x, y, x + cw, y + ch);
            }
        }
    }

    // ---- controls ------------------------------------------------------------------------

    private void buildButtons() {
        buttons.removeAllViews();
        buttons.addView(toggle(R.drawable.mi_volume_up, R.drawable.mi_volume_up, false, "Speaker", "call_speaker",
                new View.OnClickListener() { @Override public void onClick(View x) {
                    calls.setSpeaker(!calls.speaker());
                    Toast.makeText(CallActivity.this, calls.speaker() ? "Speaker on" : "Speaker off", Toast.LENGTH_SHORT).show();
                } }));
        buttons.addView(gap(-1));
        buttons.addView(toggle(R.drawable.mi_videocam, R.drawable.mi_videocam_off, false, "Camera", "call_camera",
                new View.OnClickListener() { @Override public void onClick(View x) { camera(); } }));
        buttons.addView(gap(-1));
        buttons.addView(toggle(R.drawable.mi_mic_off, R.drawable.mi_mic, false, "Mute", "call_mute",
                new View.OnClickListener() { @Override public void onClick(View x) { calls.setMuted(!calls.muted()); } }));
        buttons.addView(gap(-1));
        buttons.addView(toggle(R.drawable.mi_headset_off, R.drawable.mi_headset, false, "Deafen", "call_deafen",
                new View.OnClickListener() { @Override public void onClick(View x) { calls.setDeafened(!calls.deafened()); } }));
        buttons.addView(gap(-1));
        buttons.addView(button(R.drawable.mi_call_end, RED, "Hang up", "call_hangup", false, new View.OnClickListener() {
            @Override public void onClick(View x) { calls.hangUp(); }
        }));
    }

    private void refreshButtons() {
        refreshToggle("call_speaker", calls.speaker(), R.drawable.mi_volume_up, R.drawable.mi_volume_up);
        refreshToggle("call_camera", calls.cameraOn(), R.drawable.mi_videocam, R.drawable.mi_videocam_off);
        refreshToggle("call_mute", calls.muted(), R.drawable.mi_mic_off, R.drawable.mi_mic);
        refreshToggle("call_deafen", calls.deafened(), R.drawable.mi_headset_off, R.drawable.mi_headset);
        View cam = buttons.findViewWithTag("call_camera");
        if (cam != null) cam.setAlpha(calls.videoAvailable() || calls.cameraOn() ? 1f : 0.4f);
    }

    private void camera() {
        if (calls.cameraOn()) { calls.setCamera(false); return; }
        if (!VideoSenderInfo.hasCamera()) { Toast.makeText(this, "This phone has no camera", Toast.LENGTH_SHORT).show(); return; }
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAM);
            return;
        }
        calls.setCamera(true);
    }

    /** Back to the app: the call keeps going, with a banner on top to come back. */
    private void minimize() {
        Intent i = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (i != null) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        }
        finish();
    }

    private void accept() {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingAccept = true;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        calls.accept();
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        boolean granted = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
        if (req == REQ_MIC && pendingAccept) {
            pendingAccept = false;
            // Without the mic you can still listen; Discord shows you as muted.
            if (!granted) calls.setMuted(true);
            calls.accept();
        } else if (req == REQ_CAM && granted) {
            calls.setCamera(true);
        }
    }

    private View gap(int dpw) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(dpw >= 0 ? dpw : big5() ? 12 : 6), 1));
        return v;
    }

    /** Five 56 dp buttons fit from 340 dp up (a Galaxy S4 is 360); smaller screens get smaller ones. */
    private boolean big5() { return getResources().getConfiguration().screenWidthDp >= 340; }

    private LinearLayout button(int icon, int bg, String label, String tag, boolean big, View.OnClickListener l) {
        int size = dp(big ? 72 : big5() ? 56 : 48);
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView iv = new ImageView(this);
        iv.setTag(tag);
        iv.setScaleType(ImageView.ScaleType.CENTER);
        iv.setImageDrawable(Icons.get(this, icon, 0xFFFFFFFF, big ? 32 : 24));
        iv.setBackground(Palette.round(bg, size / 2f));
        iv.setContentDescription(label);
        iv.setOnClickListener(l);
        cell.addView(iv, new LinearLayout.LayoutParams(size, size));
        return cell;
    }

    private LinearLayout toggle(int onIcon, int offIcon, boolean on, String label, String tag, View.OnClickListener l) {
        LinearLayout cell = button(offIcon, 0, label, tag, false, l);
        style((ImageView) cell.findViewWithTag(tag), on, onIcon, offIcon);
        return cell;
    }

    private void refreshToggle(String tag, boolean on, int onIcon, int offIcon) {
        View v = buttons.findViewWithTag(tag);
        if (v instanceof ImageView) style((ImageView) v, on, onIcon, offIcon);
    }

    /** On: white disc, dark icon (as Discord). Off: translucent disc, white icon. */
    private void style(ImageView iv, boolean on, int onIcon, int offIcon) {
        Palette p = Palette.get();
        iv.setImageDrawable(Icons.get(this, on ? onIcon : offIcon, on ? 0xFF202225 : 0xFFFFFFFF, 24));
        iv.setBackground(Palette.round(on ? 0xFFFFFFFF : Palette.alpha(p.textBright, 0x33), dp(36)));
        iv.setSelected(on);
    }

    private void setProximity(boolean on) {
        if (proximity == null) return;
        try {
            if (on && !proximity.isHeld()) proximity.acquire();
            else if (!on && proximity.isHeld()) proximity.release();
        } catch (Throwable ignored) {}
    }

    private void registerBack() {
        // with a modern target Android no longer calls onBackPressed: listen for back here
        if (android.os.Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::onBackPressed);
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (calls.state() == Calls.State.INCOMING) { moveTaskToBack(true); return; }
        if (focus != null) { toggleFocus(focus); return; }
        minimize();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
    }

    /** Thin static wrappers so the UI doesn't touch android.hardware.Camera directly. */
    private static final class VideoSenderInfo {
        static boolean hasCamera() { return com.fivecord.voice.VideoSender.hasCamera(); }
        static boolean twoCameras() { return com.fivecord.voice.VideoSender.hasTwoCameras(); }
    }

    /** Green ring while they talk. */
    private static final class Ring extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean speaking;
        Ring(Context c) { super(c); paint.setStyle(Paint.Style.STROKE); }
        void set(boolean speaking, float level) {
            if (speaking == this.speaking) return;
            this.speaking = speaking;
            invalidate();
        }
        @Override protected void onDraw(Canvas c) {
            if (!speaking) return;
            float d = getResources().getDisplayMetrics().density;
            paint.setColor(GREEN);
            paint.setStrokeWidth(3 * d);
            c.drawCircle(getWidth() / 2f, getHeight() / 2f, getWidth() / 2f - 3 * d, paint);
        }
    }
}
