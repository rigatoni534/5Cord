package com.fivecord.ui;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.PowerManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.model.User;
import com.fivecord.util.Icons;
import com.fivecord.util.Palette;
import com.fivecord.voice.Calls;

/** The DM call screen: ringing in or out, then the call itself. */
public final class CallActivity extends Activity implements Calls.Listener {
    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(com.fivecord.util.Look.wrap(base)); }

    private static final int REQ_MIC = 41;
    private static final int GREEN = 0xFF3BA55D, RED = 0xFFED4245;

    private final Handler h = new Handler();
    private float density;
    private Calls calls;
    private TextView name, status, secure;
    private Ring ring;
    private ImageView avatar;
    private LinearLayout buttons;
    private Calls.State shownState;
    private PowerManager.WakeLock proximity;
    private boolean pendingAccept;

    public static void open(Context c) { c.startActivity(Calls.get().screen()); }

    private int dp(float v) { return (int) (v * density + 0.5f); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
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

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(24), dp(56), dp(24), dp(24));
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));

        FrameLayout pic = new FrameLayout(this);
        ring = new Ring(this);
        pic.addView(ring, new FrameLayout.LayoutParams(dp(152), dp(152)));
        avatar = new ImageView(this);
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(dp(128), dp(128), Gravity.CENTER);
        pic.addView(avatar, alp);
        col.addView(pic, new LinearLayout.LayoutParams(dp(152), dp(152)));

        name = text(26, p.textBright, true);
        name.setPadding(0, dp(20), 0, dp(4));
        col.addView(name);
        status = text(16, p.textMuted, false);
        status.setTag("call_status");
        col.addView(status);
        secure = text(13, p.textMuted, false);
        secure.setTag("call_secure");
        secure.setPadding(0, dp(10), 0, 0);
        col.addView(secure, new LinearLayout.LayoutParams(-2, -2));   // wrap, so the lock sits by the words

        View spring = new View(this);
        col.addView(spring, new LinearLayout.LayoutParams(1, 0, 1));
        buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER);
        col.addView(buttons, new LinearLayout.LayoutParams(-1, -2));

        setContentView(root);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        try { proximity = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "5cord:call"); }
        catch (Throwable ignored) {}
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
        calls.addListener(this);
        if (!calls.active()) { finish(); return; }
        h.removeCallbacks(finisher);   // reused for a new call while the last one was closing
        User peer = calls.peerId() == null ? null : App.get().store.knownUser(calls.peerId());
        name.setText(peer != null ? peer.displayName() : "Call");
        if (peer != null) App.get().images.load(avatar, peer.avatarOrDefault(256), dp(128), dp(128), true);
        shownState = null;
        onCallChanged();
        h.post(tick);
    }

    @Override protected void onPause() {
        super.onPause();
        calls.removeListener(this);
        h.removeCallbacks(tick);
        setProximity(false);
    }

    private final Runnable tick = new Runnable() { @Override public void run() {
        status.setText(calls.statusLine());
        ring.set(calls.peerSpeaking(), calls.micLevel());
        h.postDelayed(this, 150);
    }};

    @Override public void onCallChanged() {
        if (!calls.active()) {
            status.setText(calls.endReason() != null ? calls.endReason() : "Call ended");
            buttons.removeAllViews();
            setProximity(false);
            h.removeCallbacks(tick);
            h.postDelayed(finisher, 1200);
            return;
        }
        h.removeCallbacks(finisher);
        Palette p = Palette.get();
        status.setText(calls.statusLine());
        int v = calls.daveVersion();
        if (v > 0) {
            secure.setText("End-to-end encrypted");
            Icons.left(secure, R.drawable.mi_lock, GREEN, 16);
            secure.setTextColor(GREEN);
        } else {
            secure.setText(v == 0 ? "Encrypted to Discord's servers" : "");
            Icons.left(secure, v == 0 ? R.drawable.mi_lock : 0, p.textMuted, 16);
            secure.setTextColor(p.textMuted);
        }
        if (calls.state() != shownState) {
            shownState = calls.state();
            buttons.removeAllViews();
            if (shownState == Calls.State.INCOMING) {
                buttons.addView(button(R.drawable.mi_call_end, RED, "Decline", "call_decline", true, new View.OnClickListener() {
                    @Override public void onClick(View x) { calls.decline(); }
                }));
                buttons.addView(gap());
                buttons.addView(button(R.drawable.mi_call, GREEN, "Accept", "call_accept", true, new View.OnClickListener() {
                    @Override public void onClick(View x) { accept(); }
                }));
            } else {
                buttons.addView(toggle(R.drawable.mi_volume_up, R.drawable.mi_volume_up, calls.speaker(), "Speaker", "call_speaker",
                        new View.OnClickListener() { @Override public void onClick(View x) {
                            calls.setSpeaker(!calls.speaker());
                            android.widget.Toast.makeText(CallActivity.this, calls.speaker() ? "Speaker on" : "Speaker off",
                                    android.widget.Toast.LENGTH_SHORT).show();
                        } }));
                buttons.addView(gap());
                buttons.addView(toggle(R.drawable.mi_mic_off, R.drawable.mi_mic, calls.muted(), "Mute", "call_mute",
                        new View.OnClickListener() { @Override public void onClick(View x) { calls.setMuted(!calls.muted()); } }));
                buttons.addView(gap());
                buttons.addView(toggle(R.drawable.mi_headset_off, R.drawable.mi_headset, calls.deafened(), "Deafen", "call_deafen",
                        new View.OnClickListener() { @Override public void onClick(View x) { calls.setDeafened(!calls.deafened()); } }));
                buttons.addView(gap());
                buttons.addView(button(R.drawable.mi_call_end, RED, "Hang up", "call_hangup", false, new View.OnClickListener() {
                    @Override public void onClick(View x) { calls.hangUp(); }
                }));
            }
        } else if (shownState != Calls.State.INCOMING) {
            refreshToggle("call_speaker", calls.speaker(), R.drawable.mi_volume_up, R.drawable.mi_volume_up);
            refreshToggle("call_mute", calls.muted(), R.drawable.mi_mic_off, R.drawable.mi_mic);
            refreshToggle("call_deafen", calls.deafened(), R.drawable.mi_headset_off, R.drawable.mi_headset);
        }
        // Earpiece: let the proximity sensor blank the screen against a cheek.
        setProximity(shownState != Calls.State.INCOMING && !calls.speaker());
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
        if (req == REQ_MIC && pendingAccept) {
            pendingAccept = false;
            // Without the mic you can still listen; Discord shows you as muted.
            if (res.length == 0 || res[0] != PackageManager.PERMISSION_GRANTED) calls.setMuted(true);
            calls.accept();
        }
    }

    private View gap() { return new View(this) {{ setLayoutParams(new LinearLayout.LayoutParams(dp(big4() ? 14 : 8), 1)); }}; }

    /** Four 60 dp buttons fit from 330 dp up (a Galaxy S4 is 360); smaller screens get smaller ones. */
    private boolean big4() { return getResources().getConfiguration().screenWidthDp >= 330; }

    private LinearLayout button(int icon, int bg, String label, String tag, boolean big, View.OnClickListener l) {
        int size = dp(big ? (big4() ? 72 : 64) : big4() ? 60 : 54);
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView iv = new ImageView(this);
        iv.setTag(tag);
        iv.setScaleType(ImageView.ScaleType.CENTER);
        iv.setImageDrawable(Icons.get(this, icon, 0xFFFFFFFF, big ? 32 : 26));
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
        iv.setImageDrawable(Icons.get(this, on ? onIcon : offIcon, on ? 0xFF202225 : 0xFFFFFFFF, 26));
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

    @Override public void onBackPressed() {
        // Leave the call running (the notification brings you back); back to the chat.
        moveTaskToBack(true);
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
    }

    /** Green ring when they talk; a faint accent ring that breathes with your own mic. */
    private static final class Ring extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean speaking;
        private float level;
        Ring(Context c) { super(c); paint.setStyle(Paint.Style.STROKE); }
        void set(boolean speaking, float level) {
            if (speaking == this.speaking && Math.abs(level - this.level) < 0.03f) return;
            this.speaking = speaking;
            this.level = level;
            invalidate();
        }
        @Override protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density;
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            if (speaking) {
                paint.setColor(GREEN);
                paint.setStrokeWidth(4 * d);
                c.drawCircle(cx, cy, 64 * d + 6 * d, paint);
            }
            if (level > 0.05f) {
                paint.setColor(Palette.alpha(Palette.get().accent, (int) (60 + 120 * level)));
                paint.setStrokeWidth(2 * d);
                c.drawCircle(cx, cy, 64 * d + 10 * d + 2 * d * level, paint);
            }
        }
    }
}
