package com.fivecord.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Sensitive account changes: Discord may answer "verify it's you" (code 60003 with an MFA ticket).
 * Then this asks for a 2FA code, a backup code or the password, sends it to /mfa/finish, and repeats
 * the request once with the token it gets back. Every step is something the person typed.
 */
final class Sudo {
    private Sudo() {}

    static void run(final Activity act, final String method, final String path, final JSONObject body, final Api.Callback cb) {
        App.get(act).api.enqueue(method, path, body, null, null, new Api.Callback() {
            @Override public void onResult(String r) { cb.onResult(r); }
            @Override public void onError(ApiException e) {
                JSONObject mfa = mfaOf(e);
                if (mfa == null || act.isFinishing()) { cb.onError(e); return; }
                verify(act, mfa, new Verified() {
                    @Override public void ok(String mfaToken) {
                        Map<String, String> h = new HashMap<>();
                        h.put("X-Discord-MFA-Authorization", mfaToken);
                        App.get(act).api.enqueue(method, path, body, null, h, cb);
                    }
                    @Override public void cancelled() { cb.onError(new ApiException(0, -1, "Cancelled")); }
                });
            }
        });
    }

    static JSONObject mfaOf(ApiException e) {
        if (e.code != 60003 || e.body == null) return null;
        try {
            JSONObject m = new JSONObject(e.body).optJSONObject("mfa");
            return m != null && m.optString("ticket", "").length() > 0 ? m : null;
        } catch (Exception x) { return null; }
    }

    interface Verified { void ok(String mfaToken); void cancelled(); }

    static void verify(final Activity act, final JSONObject mfa, final Verified v) {
        final String ticket = mfa.optString("ticket");
        JSONArray ms = mfa.optJSONArray("methods");
        final List<String> types = new ArrayList<>();
        boolean backup = false;
        for (int i = 0; ms != null && i < ms.length(); i++) {
            JSONObject m = ms.optJSONObject(i);
            if (m == null) continue;
            String t = m.optString("type");
            if (t.equals("totp") || t.equals("password") || t.equals("sms")) types.add(t);
            if (m.optBoolean("backup_codes_allowed")) backup = true;
        }
        if (backup) types.add("backup");
        if (types.isEmpty()) {
            Toast.makeText(act, "Discord wants a security key for this, which 5Cord can't use", Toast.LENGTH_LONG).show();
            v.cancelled();
            return;
        }
        if (types.size() == 1) { ask(act, ticket, types.get(0), v); return; }
        String[] labels = new String[types.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = label(types.get(i));
        PageActivity.track(new AlertDialog.Builder(act).setTitle("Verify it's you")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { ask(act, ticket, types.get(w), v); }
                })
                .setOnCancelListener(new DialogInterface.OnCancelListener() {
                    @Override public void onCancel(DialogInterface d) { v.cancelled(); }
                }).show());
    }

    private static String label(String type) {
        switch (type) {
            case "totp": return "Code from your authenticator app";
            case "sms": return "Code by text message";
            case "backup": return "A backup code";
            default: return "Your password";
        }
    }

    private static void ask(final Activity act, final String ticket, final String type, final Verified v) {
        if (type.equals("sms")) {
            try {
                App.get(act).api.post("/mfa/sms/send", new JSONObject().put("ticket", ticket), new Api.Callback() {
                    @Override public void onResult(String r) { prompt(act, ticket, type, v); }
                    @Override public void onError(ApiException e) {
                        Toast.makeText(act, "Couldn't send the text: " + e.userMessage(), Toast.LENGTH_LONG).show();
                        v.cancelled();
                    }
                });
            } catch (Exception ignored) {}
            return;
        }
        prompt(act, ticket, type, v);
    }

    private static void prompt(final Activity act, final String ticket, final String type, final Verified v) {
        final EditText e = new EditText(act);
        e.setTag("sudo_input");
        boolean pw = type.equals("password");
        e.setInputType(pw ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : type.equals("backup") ? InputType.TYPE_CLASS_TEXT : InputType.TYPE_CLASS_NUMBER);
        e.setHint(pw ? "Password" : type.equals("backup") ? "8-character backup code" : "6-digit code");
        Windows.markSensitive(e);
        LinearLayout box = new LinearLayout(act);
        float d = act.getResources().getDisplayMetrics().density;
        box.setPadding((int) (20 * d), (int) (8 * d), (int) (20 * d), 0);
        box.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        PageActivity.track(new AlertDialog.Builder(act).setTitle("Verify it's you").setMessage(label(type)).setView(box)
                .setNegativeButton("Cancel", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface di, int w) { v.cancelled(); }
                })
                .setPositiveButton("Verify", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface di, int w) { finish(act, ticket, type, e.getText().toString().trim(), v); }
                }).show());
    }

    private static void finish(final Activity act, final String ticket, final String type, String data, final Verified v) {
        try {
            // codes may be typed with spaces or a dash ("1234-5678"); passwords go as typed
            String d = type.equals("password") ? data : data.replace(" ", "").replace("-", "");
            JSONObject b = new JSONObject().put("ticket", ticket).put("mfa_type", type).put("data", d);
            App.get(act).api.post("/mfa/finish", b, new Api.Callback() {
                @Override public void onResult(String r) {
                    try { v.ok(new JSONObject(r).getString("token")); }
                    catch (Exception x) { v.cancelled(); }
                }
                @Override public void onError(ApiException e) {
                    Toast.makeText(act, e.code == 60008 || e.status == 400 ? "That code or password isn't right" : e.userMessage(), Toast.LENGTH_LONG).show();
                    v.cancelled();
                }
            });
        } catch (Exception ignored) {}
    }
}
