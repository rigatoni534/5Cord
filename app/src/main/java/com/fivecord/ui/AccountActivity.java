package com.fivecord.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.fivecord.R;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;
import com.fivecord.util.Palette;
import com.fivecord.util.TimeFmt;

import org.json.JSONArray;
import org.json.JSONObject;

import java.security.SecureRandom;

/**
 * Account settings Discord's apps have: email, password, two-factor, connections, authorized apps,
 * devices, data and privacy, and disabling or deleting the account. Every change is one request
 * the person makes; sensitive ones go through {@link Sudo} when Discord asks to verify it's them.
 */
public final class AccountActivity extends PageActivity {
    static final String HOME = "home", CONNECTIONS = "connections", APPS = "apps", DEVICES = "devices", PRIVACY = "privacy";

    static Intent page(Context c, String page) { return intent(c, AccountActivity.class, page, null, null); }

    /** GET /users/@me, for email, two-factor and phone (not in the gateway's user). */
    private JSONObject me;

    @Override protected void build() {
        if (page == null) page = HOME;
        switch (page) {
            case CONNECTIONS: connections(); break;
            case APPS: apps(); break;
            case DEVICES: devices(); break;
            case PRIVACY: privacy(); break;
            default: home();
        }
    }

    // ---- home ---------------------------------------------------------------------------------

    private void home() {
        title("Account");
        if (me == null) {
            loading();
            app.api.get("/users/@me", cb(null, new Got() { @Override public void got(String body) {
                try { me = new JSONObject(body); } catch (Exception e) { me = new JSONObject(); }
                rebuild();
            }}));
            return;
        }
        String email = me.optString("email", "");
        boolean mfa = me.optBoolean("mfa_enabled");
        header("LOGIN");
        button(R.drawable.mi_mail, "Email", email.isEmpty() ? "No email" : mask(email) + (me.optBoolean("verified") ? "" : " · not verified"),
                new View.OnClickListener() { @Override public void onClick(View v) { changeEmail(); } }).setTag("acct_email");
        button(R.drawable.mi_lock, "Password", "Change your password", new View.OnClickListener() {
            @Override public void onClick(View v) { changePassword(); } }).setTag("acct_password");
        header("TWO-FACTOR AUTHENTICATION");
        note(mfa ? "Two-factor is on: logging in needs a code from your authenticator app."
                : "Protect your account with a code from an authenticator app (Google Authenticator, Aegis, Authy…) as well as your password.");
        if (mfa) {
            button(R.drawable.mi_receipt_long, "View backup codes", "Codes for when you don't have your phone", new View.OnClickListener() {
                @Override public void onClick(View v) { backupCodes(); } }).setTag("acct_backup");
            LinearLayout off = button(R.drawable.mi_shield, "Turn off two-factor", null, new View.OnClickListener() {
                @Override public void onClick(View v) { disableMfa(); } });
            off.setTag("acct_mfa_off");
            ((TextView) off.findViewWithTag("title")).setTextColor(Palette.c(R.color.danger));
        } else {
            button(R.drawable.mi_shield, "Turn on authenticator app", null, new View.OnClickListener() {
                @Override public void onClick(View v) { enableMfa(); } }).setTag("acct_mfa_on");
        }
        header("CONNECTED");
        link(R.drawable.mi_link, "Connections", "Accounts shown on your profile", page(this, CONNECTIONS)).setTag("acct_connections");
        link(R.drawable.mi_smart_button, "Authorized apps", "Apps that can use your account", page(this, APPS)).setTag("acct_apps");
        link(R.drawable.mi_smartphone, "Devices", "Where you're logged in", page(this, DEVICES)).setTag("acct_devices");
        link(R.drawable.mi_security, "Data & privacy", "How Discord uses your data, and a copy of it", page(this, PRIVACY)).setTag("acct_privacy");
        header("ACCOUNT REMOVAL");
        note("Disabling hides your account until you log in again. Deleting removes it for good after 14 days. "
                + "You can't do either while you own a server: transfer or delete those first.");
        LinearLayout dis = button(R.drawable.mi_visibility_off, "Disable account", null, new View.OnClickListener() {
            @Override public void onClick(View v) { removeAccount(false); } });
        dis.setTag("acct_disable");
        ((TextView) dis.findViewWithTag("title")).setTextColor(Palette.c(R.color.danger));
        LinearLayout del = button(R.drawable.mi_delete, "Delete account", null, new View.OnClickListener() {
            @Override public void onClick(View v) { removeAccount(true); } });
        del.setTag("acct_delete");
        ((TextView) del.findViewWithTag("title")).setTextColor(Palette.c(R.color.danger));
    }

    static String mask(String email) {
        int at = email.indexOf('@');
        if (at <= 1) return email;
        return email.charAt(0) + "•••••" + email.substring(at);
    }

    /** A dialog with several fields. */
    private EditText field(LinearLayout box, String hint, boolean password, String tag) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setTag(tag);
        e.setSingleLine(true);
        e.setInputType(password ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        if (password) Windows.markSensitive(e);
        box.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return e;
    }

    private LinearLayout box() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        return box;
    }

    /** Positive button that only closes the dialog when go returns true. */
    private interface Check { boolean go(); }

    private void dialog(String title, String message, View view, String action, final Check c) {
        final AlertDialog d = new AlertDialog.Builder(this).setTitle(title).setMessage(message).setView(view)
                .setNegativeButton("Cancel", null).setPositiveButton(action, null).create();
        d.setOnShowListener(new DialogInterface.OnShowListener() { @Override public void onShow(DialogInterface x) {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { if (c.go()) d.dismiss(); }
            });
        }});
        track(d);
        d.show();
    }

    /** Discord answers password and two-factor changes with a new token: switch to it. */
    private void newToken(String body) {
        try {
            String t = new JSONObject(body).optString("token", null);
            if (t != null && t.length() > 0) app.replaceToken(t);
        } catch (Exception ignored) {}
    }

    private Api.Callback errors(final Got ok) {
        return new Api.Callback() {
            @Override public void onResult(String body) { if (!isFinishing()) ok.got(body); }
            @Override public void onError(ApiException e) {
                if (isFinishing() || e.code == -1) return;      // -1: they cancelled the check
                Toast.makeText(AccountActivity.this, fieldError(e), Toast.LENGTH_LONG).show();
            }
        };
    }

    /** Discord's own words for a field error ("Password does not match", "Email already registered"). */
    static String fieldError(ApiException e) {
        try {
            JSONObject o = new JSONObject(e.body);
            JSONObject errs = o.optJSONObject("errors");
            if (errs != null) {
                java.util.Iterator<String> it = errs.keys();
                while (it.hasNext()) {
                    JSONObject f = errs.optJSONObject(it.next());
                    JSONArray ea = f != null ? f.optJSONArray("_errors") : null;
                    if (ea != null && ea.length() > 0) return ea.getJSONObject(0).optString("message", e.userMessage());
                }
            }
        } catch (Exception ignored) {}
        return e.userMessage();
    }

    // ---- email ----------------------------------------------------------------------------------

    /** Discord's flow: a code to the current email, then the new address with your password. */
    private void changeEmail() {
        if (me.optString("email", "").isEmpty() || !me.optBoolean("verified")) { newEmail(null); return; }
        confirm("Change email", "Discord sends a code to " + mask(me.optString("email")) + " to check it's you.", "Send code", new Runnable() {
            @Override public void run() {
                app.api.post("/users/@me/email", new JSONObject(), new Api.Callback() {
                    @Override public void onResult(String body) { emailCode(); }
                    @Override public void onError(ApiException e) {
                        // older accounts or flows: go straight to the new address + password
                        if (e.status == 404 || e.status == 405) newEmail(null);
                        else Toast.makeText(AccountActivity.this, fieldError(e), Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    private void emailCode() {
        LinearLayout b = box();
        final EditText code = field(b, "Code from the email", false, "email_code");
        code.setInputType(InputType.TYPE_CLASS_TEXT);
        dialog("Check your email", "Enter the code Discord sent you.", b, "Next", new Check() { @Override public boolean go() {
            String c = code.getText().toString().trim();
            if (c.isEmpty()) return false;
            try {
                app.api.post("/users/@me/email/verify-code", new JSONObject().put("code", c), errors(new Got() {
                    @Override public void got(String body) {
                        try { newEmail(new JSONObject(body).optString("token", null)); } catch (Exception e) { newEmail(null); }
                    }
                }));
            } catch (Exception ignored) {}
            return true;
        }});
    }

    private void newEmail(final String emailToken) {
        LinearLayout b = box();
        final EditText email = field(b, "New email", false, "new_email");
        final EditText pw = field(b, "Current password", true, "email_password");
        dialog("New email", "Discord will ask you to verify the new address.", b, "Change", new Check() { @Override public boolean go() {
            String e = email.getText().toString().trim(), p = pw.getText().toString();
            if (!e.contains("@") || p.isEmpty()) { toast("Enter the new email and your password"); return false; }
            try {
                JSONObject body = new JSONObject().put("email", e).put("password", p);
                if (emailToken != null) body.put("email_token", emailToken);
                Sudo.run(AccountActivity.this, "PATCH", "/users/@me", body, errors(new Got() { @Override public void got(String r) {
                    newToken(r);
                    toast("Email changed. Check your inbox to verify it.");
                    me = null;
                    rebuild();
                }}));
            } catch (Exception ignored) {}
            return true;
        }});
    }

    // ---- password -------------------------------------------------------------------------------

    private void changePassword() {
        LinearLayout b = box();
        final EditText cur = field(b, "Current password", true, "pw_current");
        final EditText nw = field(b, "New password", true, "pw_new");
        final EditText again = field(b, "New password again", true, "pw_again");
        dialog("Change password", "Your other devices will be logged out. 5Cord stays logged in.", b, "Change", new Check() {
            @Override public boolean go() {
                String c = cur.getText().toString(), n = nw.getText().toString();
                if (c.isEmpty() || n.length() < 8) { toast("The new password needs at least 8 characters"); return false; }
                if (!n.equals(again.getText().toString())) { toast("The new passwords don't match"); return false; }
                try {
                    Sudo.run(AccountActivity.this, "PATCH", "/users/@me", new JSONObject().put("password", c).put("new_password", n),
                            errors(new Got() { @Override public void got(String r) { newToken(r); toast("Password changed"); } }));
                } catch (Exception ignored) {}
                return true;
            }
        });
    }

    // ---- two-factor -------------------------------------------------------------------------------

    /** Test hook: the secret of the last setup dialog. */
    static volatile String lastSecret;

    static String newSecret() {
        byte[] b = new byte[10];
        new SecureRandom().nextBytes(b);
        return base32(b);
    }

    static String base32(byte[] data) {
        String abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
        StringBuilder sb = new StringBuilder();
        int buf = 0, bits = 0;
        for (byte x : data) {
            buf = (buf << 8) | (x & 0xff);
            bits += 8;
            while (bits >= 5) { sb.append(abc.charAt((buf >> (bits - 5)) & 31)); bits -= 5; }
        }
        if (bits > 0) sb.append(abc.charAt((buf << (5 - bits)) & 31));
        return sb.toString();
    }

    private void enableMfa() {
        if (!me.optBoolean("verified")) { toast("Verify your email first: Discord needs it for two-factor"); return; }
        final String secret = newSecret();
        lastSecret = secret;
        String user = store.me != null ? store.me.username : "account";
        final String uri = "otpauth://totp/Discord:" + Uri.encode(user) + "?secret=" + secret + "&issuer=Discord";
        LinearLayout b = box();
        TextView steps = new TextView(this);
        steps.setText("1. Add this key to your authenticator app (scan it from another phone, tap Open, or type it in).\n"
                + "2. Enter the 6-digit code it shows, and your password.");
        steps.setTextColor(Palette.get().text);
        b.addView(steps);
        ImageView qr = new ImageView(this);
        qr.setTag("mfa_qr");
        qr.setImageBitmap(com.fivecord.util.Qr.bitmap(uri, dp(180)));
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(dp(180), dp(180));
        qlp.gravity = android.view.Gravity.CENTER_HORIZONTAL;
        qlp.topMargin = dp(8);
        b.addView(qr, qlp);
        TextView key = new TextView(this);
        key.setTag("mfa_key");
        key.setText(secret.replaceAll("(.{4})", "$1 ").trim());
        key.setTypeface(android.graphics.Typeface.MONOSPACE);
        key.setTextIsSelectable(true);
        key.setTextColor(Palette.get().textBright);
        key.setGravity(android.view.Gravity.CENTER);
        key.setPadding(0, dp(6), 0, dp(6));
        b.addView(key);
        TextView open = new TextView(this);
        open.setText("Open in authenticator app");
        open.setTextColor(Palette.get().accent);
        open.setGravity(android.view.Gravity.CENTER);
        open.setPadding(0, 0, 0, dp(6));
        open.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(uri))); }
            catch (Exception e) { toast("No authenticator app found. Type the key in instead."); }
        }});
        b.addView(open);
        final EditText code = field(b, "6-digit code", false, "mfa_code");
        code.setInputType(InputType.TYPE_CLASS_NUMBER);
        final EditText pw = field(b, "Password", true, "mfa_password");
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(b);
        dialog("Turn on two-factor", null, sv, "Turn on", new Check() { @Override public boolean go() {
            String c = code.getText().toString().replace(" ", "");
            if (c.length() != 6) { toast("Enter the 6-digit code from the app"); return false; }
            try {
                JSONObject body = new JSONObject().put("code", c).put("secret", secret).put("password", pw.getText().toString());
                Sudo.run(AccountActivity.this, "POST", "/users/@me/mfa/totp/enable", body, errors(new Got() { @Override public void got(String r) {
                    newToken(r);
                    try { showCodes(new JSONObject(r).optJSONArray("backup_codes"), "Two-factor is on. Keep these backup codes somewhere safe: each logs you in once without your phone."); }
                    catch (Exception ignored) {}
                    me = null;
                    rebuild();
                }}));
            } catch (Exception ignored) {}
            return true;
        }});
    }

    private void disableMfa() {
        LinearLayout b = box();
        final EditText code = field(b, "6-digit code or backup code", false, "mfa_off_code");
        dialog("Turn off two-factor?", "Your account will only be protected by your password.", b, "Turn off", new Check() {
            @Override public boolean go() {
                String c = code.getText().toString().replace(" ", "").replace("-", "");
                if (c.length() < 6) { toast("Enter a code"); return false; }
                try {
                    Sudo.run(AccountActivity.this, "POST", "/users/@me/mfa/totp/disable", new JSONObject().put("code", c), errors(new Got() {
                        @Override public void got(String r) { newToken(r); toast("Two-factor is off"); me = null; rebuild(); }
                    }));
                } catch (Exception ignored) {}
                return true;
            }
        });
    }

    /** Backup codes: password, then the key Discord emails, then the codes. */
    private void backupCodes() {
        LinearLayout b = box();
        final EditText pw = field(b, "Password", true, "codes_password");
        dialog("View backup codes", "Discord emails you a key to unlock them.", b, "Next", new Check() { @Override public boolean go() {
            try {
                app.api.post("/auth/verify/view-backup-codes-challenge", new JSONObject().put("password", pw.getText().toString()), errors(new Got() {
                    @Override public void got(String r) {
                        try {
                            JSONObject o = new JSONObject(r);
                            codesKey(o.optString("nonce"));
                        } catch (Exception ignored) {}
                    }
                }));
            } catch (Exception ignored) {}
            return true;
        }});
    }

    private void codesKey(final String nonce) {
        LinearLayout b = box();
        final EditText key = field(b, "Key from the email", false, "codes_key");
        key.setInputType(InputType.TYPE_CLASS_TEXT);
        dialog("Check your email", "Enter the key Discord just sent you.", b, "Show codes", new Check() { @Override public boolean go() {
            try {
                app.api.post("/users/@me/mfa/codes-verification", new JSONObject().put("key", key.getText().toString().trim())
                        .put("nonce", nonce).put("regenerate", false), errors(new Got() { @Override public void got(String r) {
                    try { showCodes(new JSONObject(r).optJSONArray("backup_codes"), "Each code works once. Used ones are crossed out."); }
                    catch (Exception ignored) {}
                }}));
            } catch (Exception ignored) {}
            return true;
        }});
    }

    private void showCodes(JSONArray codes, String message) {
        if (codes == null || codes.length() == 0) return;
        final StringBuilder sb = new StringBuilder();
        StringBuilder shown = new StringBuilder(message).append("\n\n");
        for (int i = 0; i < codes.length(); i++) {
            JSONObject c = codes.optJSONObject(i);
            if (c == null) continue;
            String code = c.optString("code");
            String nice = code.length() == 8 ? code.substring(0, 4) + "-" + code.substring(4) : code;
            sb.append(nice).append('\n');
            shown.append(c.optBoolean("consumed") ? "(used) " : "").append(nice).append('\n');
        }
        track(new AlertDialog.Builder(this).setTitle("Backup codes").setMessage(shown.toString().trim())
                .setPositiveButton("Done", null)
                .setNeutralButton("Copy", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { Actions.copy(AccountActivity.this, "Backup codes", sb.toString().trim()); }
                }).show());
    }

    // ---- disable / delete ---------------------------------------------------------------------------

    private void removeAccount(final boolean delete) {
        LinearLayout b = box();
        final EditText pw = field(b, "Password", true, "remove_password");
        dialog(delete ? "Delete your account?" : "Disable your account?",
                delete ? "Your account is deleted for good after 14 days. Logging in before then cancels it."
                        : "Your account is hidden until you log in again. 5Cord logs out of it now.",
                b, delete ? "Delete account" : "Disable account", new Check() { @Override public boolean go() {
            if (pw.getText().length() == 0) { toast("Enter your password"); return false; }
            try {
                Sudo.run(AccountActivity.this, "POST", delete ? "/users/@me/delete" : "/users/@me/disable",
                        new JSONObject().put("password", pw.getText().toString()), errors(new Got() { @Override public void got(String r) {
                    toast(delete ? "Account deletion scheduled" : "Account disabled");
                    boolean still = app.logout();
                    Intent i = new Intent(AccountActivity.this, still ? MainActivity.class : LoginActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    startActivity(i);
                    finish();
                }}));
            } catch (Exception ignored) {}
            return true;
        }});
    }

    // ---- connections ----------------------------------------------------------------------------------

    private void connections() {
        title("Connections");
        loading();
        app.api.get("/users/@me/connections", cb(null, new Got() { @Override public void got(String body) {
            col.removeAllViews();
            note("Accounts you've connected to Discord. Adding a new one needs the platform's own sign-in page, so do that on discord.com.");
            try {
                JSONArray a = new JSONArray(body);
                if (a.length() == 0) note("No connections yet.");
                for (int i = 0; i < a.length(); i++) {
                    final JSONObject c = a.getJSONObject(i);
                    final String type = c.optString("type"), id = c.optString("id");
                    header(ProfileSheet.platform(type).toUpperCase() + " · " + c.optString("name"));
                    final String base = "/users/@me/connections/" + type + "/" + Uri.encode(id);
                    toggle("Show on profile", null, c.optInt("visibility") == 1, new Toggle() { @Override public void set(boolean on) {
                        try { app.api.patch(base, new JSONObject().put("visibility", on ? 1 : 0), cb(null, null)); } catch (Exception ignored) {}
                    }}).setTag("conn_visible_" + type);
                    if (c.has("show_activity")) toggle("Show as your activity", "e.g. what you're playing or listening to", c.optBoolean("show_activity"), new Toggle() {
                        @Override public void set(boolean on) {
                            try { app.api.patch(base, new JSONObject().put("show_activity", on), cb(null, null)); } catch (Exception ignored) {}
                        }});
                    LinearLayout rm = button(R.drawable.mi_close, "Remove", null, new View.OnClickListener() { @Override public void onClick(View v) {
                        confirm("Remove " + ProfileSheet.platform(type) + "?", "It disappears from your profile.", "Remove", new Runnable() {
                            @Override public void run() { app.api.delete(base, cb("Removed", new Got() { @Override public void got(String b) { rebuild(); } })); }
                        });
                    }});
                    rm.setTag("conn_remove_" + type);
                    ((TextView) rm.findViewWithTag("title")).setTextColor(Palette.c(R.color.danger));
                }
            } catch (Exception e) { note("Couldn't read the connections."); }
            link(R.drawable.mi_open_in_new, "Add a connection on discord.com", null,
                    new Intent(Intent.ACTION_VIEW, Uri.parse("https://discord.com/app")));
        }}));
    }

    // ---- authorized apps ----------------------------------------------------------------------------------

    private void apps() {
        title("Authorized apps");
        loading();
        app.api.get("/oauth2/tokens", cb(null, new Got() { @Override public void got(String body) {
            col.removeAllViews();
            note("Apps you've let use your Discord account. Removing one stops it right away.");
            try {
                JSONArray a = new JSONArray(body);
                if (a.length() == 0) note("No apps have access.");
                for (int i = 0; i < a.length(); i++) {
                    final JSONObject t = a.getJSONObject(i);
                    JSONObject ap = t.optJSONObject("application");
                    final String name = ap != null ? ap.optString("name", "App") : "App";
                    JSONArray sc = t.optJSONArray("scopes");
                    StringBuilder s = new StringBuilder();
                    for (int j = 0; sc != null && j < sc.length(); j++) { if (s.length() > 0) s.append(", "); s.append(scope(sc.optString(j))); }
                    LinearLayout r = button(R.drawable.mi_smart_button, name, s.length() > 0 ? "Can: " + s : null, new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            confirm("Deauthorize " + name + "?", "It loses access to your account. You can authorize it again later.", "Deauthorize", new Runnable() {
                                @Override public void run() {
                                    app.api.delete("/oauth2/tokens/" + t.optString("id"), cb(name + " removed", new Got() { @Override public void got(String b) { rebuild(); } }));
                                }
                            });
                        }
                    });
                    r.setTag("app_" + t.optString("id"));
                }
            } catch (Exception e) { note("Couldn't read the apps."); }
        }}));
    }

    static String scope(String s) {
        switch (s) {
            case "identify": return "see your name and picture";
            case "email": return "see your email";
            case "guilds": return "see your servers";
            case "guilds.join": return "join servers for you";
            case "connections": return "see your connections";
            case "bot": return "add a bot";
            case "applications.commands": return "add commands";
            case "messages.read": return "read messages";
            case "rpc": return "control your Discord app";
            case "activities.write": return "update your activity";
            default: return s;
        }
    }

    // ---- devices ----------------------------------------------------------------------------------

    private void devices() {
        title("Devices");
        loading();
        app.api.get("/auth/sessions", cb(null, new Got() { @Override public void got(String body) {
            col.removeAllViews();
            note("Other places your account is logged in. Log one out if you don't recognize it, then change your password.");
            try {
                JSONArray a = new JSONObject(body).optJSONArray("user_sessions");
                final java.util.List<String> all = new java.util.ArrayList<>();
                for (int i = 0; a != null && i < a.length(); i++) {
                    final JSONObject s = a.getJSONObject(i);
                    final String hash = s.optString("id_hash");
                    all.add(hash);
                    JSONObject ci = s.optJSONObject("client_info");
                    String os = ci != null ? ci.optString("os", "") : "", platform = ci != null ? ci.optString("platform", "") : "";
                    String where = ci != null ? ci.optString("location", "") : "";
                    String name = (platform.isEmpty() ? "Discord" : platform) + (os.isEmpty() ? "" : " on " + os);
                    long used = TimeFmt.parseIso(s.optString("approx_last_used_time"));
                    String sum = (where.isEmpty() ? "" : where + " · ") + (used > 0 ? "Last used " + TimeFmt.stamp(AccountActivity.this, used, 'R') : "");
                    final String fname = name;
                    LinearLayout r = button(os.toLowerCase(java.util.Locale.ROOT).matches(".*(android|ios).*") ? R.drawable.mi_smartphone : R.drawable.mi_dashboard,
                            name, sum, new View.OnClickListener() { @Override public void onClick(View v) {
                                confirm("Log out " + fname + "?", "That device has to log in again.", "Log out", new Runnable() {
                                    @Override public void run() { logoutSessions(java.util.Collections.singletonList(hash)); }
                                });
                            }});
                    r.setTag("session_" + hash);
                }
                if (all.isEmpty()) note("No other devices.");
                else {
                    LinearLayout out = button(R.drawable.mi_logout, "Log out all other devices", null, new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            confirm("Log out all other devices?", "Every device listed here has to log in again.", "Log out all", new Runnable() {
                                @Override public void run() { logoutSessions(all); }
                            });
                        }
                    });
                    out.setTag("sessions_logout_all");
                    ((TextView) out.findViewWithTag("title")).setTextColor(Palette.c(R.color.danger));
                }
            } catch (Exception e) { note("Couldn't read the devices."); }
        }}));
    }

    private void logoutSessions(java.util.List<String> hashes) {
        try {
            JSONArray h = new JSONArray();
            for (String x : hashes) h.put(x);
            Sudo.run(this, "POST", "/auth/sessions/logout", new JSONObject().put("session_id_hashes", h),
                    errors(new Got() { @Override public void got(String b) { toast("Logged out"); rebuild(); } }));
        } catch (Exception ignored) {}
    }

    // ---- data & privacy ----------------------------------------------------------------------------------

    private void privacy() {
        title("Data & privacy");
        loading();
        app.api.get("/users/@me/consent", cb(null, new Got() { @Override public void got(String body) {
            col.removeAllViews();
            header("HOW DISCORD USES YOUR DATA");
            try {
                JSONObject o = new JSONObject(body);
                consent(o, "usage_statistics", "Use data to improve Discord", "Lets Discord use how you use it to make it better.");
                consent(o, "personalization", "Use data to customize my Discord experience", "Suggestions and recommendations based on what you do.");
            } catch (Exception e) { note("Couldn't read these settings."); }
            header("YOUR DATA");
            final TextView status = note("Checking for a data request…");
            status.setTag("harvest_status");
            final LinearLayout req = button(R.drawable.mi_save_alt, "Request all of my data", "Discord emails you a download link when it's ready (it can take up to 30 days)",
                    new View.OnClickListener() { @Override public void onClick(View v) { requestData(status); } });
            req.setTag("harvest_request");
            app.api.get("/users/@me/harvest", new Api.Callback() {
                @Override public void onResult(String b) { showHarvest(status, b); }
                @Override public void onError(ApiException e) { status.setText("You haven't asked for a copy of your data."); }
            });
        }}));
    }

    private void consent(JSONObject o, final String key, String title, String summary) {
        JSONObject c = o.optJSONObject(key);
        toggle(title, summary, c != null && c.optBoolean("consented"), new Toggle() { @Override public void set(boolean on) {
            try {
                JSONArray k = new JSONArray().put(key);
                app.api.post("/users/@me/consent", new JSONObject().put("grant", on ? k : new JSONArray()).put("revoke", on ? new JSONArray() : k), cb(null, null));
            } catch (Exception ignored) {}
        }}).setTag("consent_" + key);
    }

    private void showHarvest(TextView status, String body) {
        try {
            if (body == null || body.trim().isEmpty() || body.trim().equals("null")) { status.setText("You haven't asked for a copy of your data."); return; }
            JSONObject h = new JSONObject(body);
            long created = TimeFmt.parseIso(h.optString("created_at"));
            String done = h.optString("completed_at", "");
            status.setText(!done.isEmpty() && !"null".equals(done)
                    ? "Your last data package is ready: check the email Discord sent you."
                    : "You asked for your data" + (created > 0 ? " " + TimeFmt.stamp(this, created, 'R') : "") + ". Discord emails you when it's ready.");
        } catch (Exception e) { status.setText("You haven't asked for a copy of your data."); }
    }

    private void requestData(final TextView status) {
        confirm("Request your data?", "Discord collects everything it has about you into a file and emails you a link. You can ask once every 30 days.", "Request", new Runnable() {
            @Override public void run() {
                Sudo.run(AccountActivity.this, "POST", "/users/@me/harvest", new JSONObject(), errors(new Got() { @Override public void got(String b) {
                    toast("Requested. Discord will email you.");
                    showHarvest(status, b);
                }}));
            }
        });
    }
}
