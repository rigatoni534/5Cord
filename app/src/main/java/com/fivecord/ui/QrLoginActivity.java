package com.fivecord.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.model.User;
import com.fivecord.net.ApiException;
import com.fivecord.net.Http;
import com.fivecord.util.Palette;

import org.json.JSONObject;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.spec.MGF1ParameterSpec;

import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/**
 * Log in by scanning a QR code with Discord on another phone (Discord's remote auth).
 * This phone makes an RSA key, shows the code Discord's server gives it, and gets the token
 * back encrypted to that key once you approve on the other phone. No password is typed here.
 */
public final class QrLoginActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(com.fivecord.util.Look.wrap(base));
    }

    private static final String TAG = "12Cord/QrLogin";
    /** Tests point this at a local mock. */
    public static volatile String testUrl;
    private static final String URL = "wss://remote-auth-gateway.discord.gg/?v=2";

    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView status, who;
    private ImageView qr;
    private Button retry;
    private WebSocket ws;
    private KeyPair keys;
    private long heartbeatMs;
    private boolean done;
    /** Test hook: the QR link being shown. */
    public static volatile String lastLink;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (getActionBar() != null) {
            getActionBar().setDisplayHomeAsUpEnabled(true);
            getActionBar().setTitle("Log in with QR code");
        }
        float d = getResources().getDisplayMetrics().density;
        Palette p = Palette.get();
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding((int) (24 * d), (int) (24 * d), (int) (24 * d), (int) (24 * d));
        col.setBackgroundColor(Palette.c(R.color.bg));
        TextView how = new TextView(this);
        how.setText("Open Discord on a phone where you're logged in, go to Settings → Scan QR Code, and point it at this code.");
        how.setTextColor(p.text);
        how.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        how.setGravity(Gravity.CENTER);
        col.addView(how);
        qr = new ImageView(this);
        qr.setTag("qr_code");
        qr.setBackgroundColor(0xFFFFFFFF);
        LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams((int) (240 * d), (int) (240 * d));
        ql.topMargin = (int) (20 * d);
        col.addView(qr, ql);
        who = new TextView(this);
        who.setTextColor(p.textBright);
        who.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        who.setTypeface(Typeface.DEFAULT_BOLD);
        who.setGravity(Gravity.CENTER);
        who.setPadding(0, (int) (16 * d), 0, 0);
        col.addView(who);
        status = new TextView(this);
        status.setTag("qr_status");
        status.setTextColor(p.textMuted);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, (int) (8 * d), 0, 0);
        col.addView(status);
        retry = new Button(this);
        retry.setText("Get a new code");
        retry.setVisibility(View.GONE);
        retry.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { start(); } });
        col.addView(retry);
        setContentView(col);
        start();
    }

    private void start() {
        done = false;
        retry.setVisibility(View.GONE);
        who.setText("");
        qr.setImageDrawable(null);
        status.setText("Making a key…");
        new Thread(new Runnable() { @Override public void run() {
            try {
                if (keys == null) {
                    KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
                    g.initialize(2048);
                    keys = g.generateKeyPair();
                }
                main.post(new Runnable() { @Override public void run() { connect(); } });
            } catch (Exception e) { fail("This phone couldn't make a key: " + e.getMessage()); }
        }}, "qr-key").start();
    }

    private void connect() {
        if (isFinishing()) return;
        status.setText("Connecting to Discord…");
        Request req = new Request.Builder().url(testUrl != null ? testUrl : URL).header("Origin", "https://discord.com").build();
        ws = Http.client(this).newWebSocket(req, new WebSocketListener() {
            @Override public void onMessage(WebSocket s, String text) {
                if (s != ws) return;
                try { handle(new JSONObject(text)); } catch (Exception e) { Log.w(TAG, "message", e); }
            }
            @Override public void onFailure(WebSocket s, Throwable t, Response r) {
                if (s == ws && !done) fail("Lost the connection to Discord. Try again.");
            }
            @Override public void onClosed(WebSocket s, int code, String reason) {
                if (s == ws && !done) fail(code == 4003 ? "The code expired." : "Discord closed the connection (" + code + ").");
            }
            @Override public void onClosing(WebSocket s, int code, String reason) { s.close(1000, null); }
        });
    }

    /** Remote auth messages (on OkHttp's thread). */
    private void handle(JSONObject o) throws Exception {
        switch (o.optString("op")) {
            case "hello":
                heartbeatMs = o.optLong("heartbeat_interval", 40000);
                main.postDelayed(heartbeat, heartbeatMs);
                String spki = Base64.encodeToString(keys.getPublic().getEncoded(), Base64.NO_WRAP);
                ws.send(new JSONObject().put("op", "init").put("encoded_public_key", spki).toString());
                break;
            case "nonce_proof": {
                byte[] nonce = decrypt(o.getString("encrypted_nonce"));
                byte[] hash = MessageDigest.getInstance("SHA-256").digest(nonce);
                String proof = Base64.encodeToString(hash, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
                ws.send(new JSONObject().put("op", "nonce_proof").put("proof", proof).toString());
                break;
            }
            case "pending_remote_init": {
                final String link = "https://discord.com/ra/" + o.getString("fingerprint");
                lastLink = link;
                final int px = (int) (240 * getResources().getDisplayMetrics().density);
                final android.graphics.Bitmap bm = com.fivecord.util.Qr.bitmap(link, px);
                main.post(new Runnable() { @Override public void run() {
                    qr.setImageBitmap(bm);
                    status.setText("Waiting for you to scan it…");
                }});
                break;
            }
            case "pending_ticket": {
                // "id:discriminator:avatar:username"
                String[] u = new String(decrypt(o.getString("encrypted_user_payload")), "UTF-8").split(":", 4);
                final String name = u.length == 4 ? u[3] : "";
                main.post(new Runnable() { @Override public void run() {
                    who.setText(name);
                    status.setText("Approve the login on your other phone.");
                }});
                break;
            }
            case "pending_login":
                finishLogin(o.getString("ticket"));
                break;
            case "cancel":
                fail("The login was cancelled on the other phone.");
                break;
            default:
        }
    }

    private final Runnable heartbeat = new Runnable() { @Override public void run() {
        WebSocket s = ws;
        if (s == null || done) return;
        s.send("{\"op\":\"heartbeat\"}");
        main.postDelayed(this, heartbeatMs);
    }};

    private byte[] decrypt(String b64) throws Exception {
        // RSA-OAEP with SHA-256 for both the hash and MGF1, as Discord uses (not the SHA-1 MGF1 default)
        Cipher c = Cipher.getInstance("RSA/ECB/OAEPPadding");
        c.init(Cipher.DECRYPT_MODE, keys.getPrivate(),
                new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
        return c.doFinal(Base64.decode(b64, Base64.DEFAULT));
    }

    /** Trade the ticket for the encrypted token, decrypt it, check it, and log in. */
    private void finishLogin(final String ticket) {
        done = true;
        main.post(new Runnable() { @Override public void run() { status.setText("Logging in…"); } });
        WebSocket s = ws;
        ws = null;
        if (s != null) s.close(1000, null);
        new Thread(new Runnable() { @Override public void run() {
            try {
                App app = App.get(QrLoginActivity.this);
                String r = app.api.execute("POST", "/users/@me/remote-auth/login", new JSONObject().put("ticket", ticket).toString(), null);
                final String token = new String(decrypt(new JSONObject(r).getString("encrypted_token")), "UTF-8");
                final String me = app.api.execute("GET", "/users/@me", null, token);
                main.post(new Runnable() { @Override public void run() {
                    try { App.get(QrLoginActivity.this).login(token, User.parse(new JSONObject(me))); }
                    catch (Exception e) { App.get(QrLoginActivity.this).login(token); }
                    startActivity(new Intent(QrLoginActivity.this, MainActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                    finish();
                }});
            } catch (ApiException e) {
                String body = e.body != null ? e.body : "";
                fail(body.contains("captcha") ? "Discord wants a captcha for this login, which 12Cord can't show. Use the Token tab instead."
                        : "Couldn't log in: " + e.userMessage());
            } catch (Exception e) {
                fail("Couldn't log in: " + e.getMessage());
            }
        }}, "qr-login").start();
    }

    private void fail(final String why) {
        main.post(new Runnable() { @Override public void run() {
            if (isFinishing()) return;
            done = true;
            main.removeCallbacks(heartbeat);
            WebSocket s = ws;
            ws = null;
            if (s != null) s.close(1000, null);
            qr.setImageDrawable(null);
            status.setText(why);
            retry.setVisibility(View.VISIBLE);
        }});
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        done = true;
        main.removeCallbacks(heartbeat);
        WebSocket s = ws;
        ws = null;
        if (s != null) s.close(1000, null);
    }

    @Override public boolean onOptionsItemSelected(android.view.MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        return super.onOptionsItemSelected(item);
    }
}
