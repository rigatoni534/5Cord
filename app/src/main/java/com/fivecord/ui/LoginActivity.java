package com.fivecord.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.MenuItem;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.TextView;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.model.User;
import com.fivecord.net.ApiException;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Iterator;

/**
 * Log in with email/phone + password (and a two-factor code if the account has one),
 * or by pasting a token. The password is sent to Discord once and never stored; only the
 * token Discord returns is kept, verified with GET /users/@me first.
 */
public final class LoginActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(com.fivecord.util.Look.wrap(base));
    }

    public static final String EXTRA_REASON = "reason";
    /** Adding another account while logged in (multiple accounts). */
    public static final String EXTRA_ADD_ACCOUNT = "add_account";

    private EditText token, email, password, mfaCode;
    private Button login, loginPassword, mfaVerify, mfaSms, mfaSwitch;
    private View progress, passwordSection, tokenSection, mfaSection;
    private TextView error, mfaHelp;
    private boolean busy, tokenMode, addMode;
    /** Two-factor step: ticket from /auth/login and the method in use (totp / sms / backup). */
    private String ticket, mfaType;
    private boolean canTotp, canSms, canBackup;
    /** For tests. */
    public static volatile LoginActivity lastCreated;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        addMode = getIntent().getBooleanExtra(EXTRA_ADD_ACCOUNT, false);
        if (App.get(this).loggedIn() && !addMode) { openMain(); return; }
        lastCreated = this;
        setContentView(R.layout.activity_login);
        for (int id : new int[]{R.id.email, R.id.password, R.id.mfa_code, R.id.token}) Windows.markSensitive(findViewById(id));
        TextView warn = (TextView) getWindow().getDecorView().findViewWithTag("warning_icon");
        if (warn != null) {
            com.fivecord.util.Icons.left(warn, R.drawable.mi_warning, com.fivecord.util.Palette.get().textBright, 22);
            warn.setCompoundDrawablePadding((int) (10 * getResources().getDisplayMetrics().density));
        }
        if (addMode && getActionBar() != null) {
            getActionBar().setDisplayHomeAsUpEnabled(true);
            getActionBar().setTitle("Add an account");
        } else if (getActionBar() != null) getActionBar().hide();
        if (addMode) ((TextView) findViewById(R.id.title)).setText("Add an account");
        token = (EditText) findViewById(R.id.token);
        email = (EditText) findViewById(R.id.email);
        password = (EditText) findViewById(R.id.password);
        mfaCode = (EditText) findViewById(R.id.mfa_code);
        login = (Button) findViewById(R.id.login);
        loginPassword = (Button) findViewById(R.id.login_password);
        mfaVerify = (Button) findViewById(R.id.mfa_verify);
        mfaSms = (Button) findViewById(R.id.mfa_sms);
        mfaSwitch = (Button) findViewById(R.id.mfa_switch);
        progress = findViewById(R.id.progress);
        passwordSection = findViewById(R.id.password_section);
        tokenSection = findViewById(R.id.token_section);
        mfaSection = findViewById(R.id.mfa_section);
        error = (TextView) findViewById(R.id.error);
        mfaHelp = (TextView) findViewById(R.id.mfa_help);
        String reason = getIntent().getStringExtra(EXTRA_REASON);
        if (reason != null) {
            TextView r = (TextView) findViewById(R.id.reason);
            r.setText(reason);
            r.setVisibility(View.VISIBLE);
        }
        ((CheckBox) findViewById(R.id.show)).setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean show) {
                int sel = token.getSelectionEnd();
                token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                        | (show ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD : InputType.TYPE_TEXT_VARIATION_PASSWORD));
                token.setTypeface(android.graphics.Typeface.MONOSPACE);
                token.setSelection(Math.max(0, sel));
            }
        });
        findViewById(R.id.tab_password).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setMode(false); }
        });
        findViewById(R.id.tab_token).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setMode(true); }
        });
        login.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { tokenLogin(); } });
        loginPassword.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { passwordLogin(); } });
        findViewById(R.id.login_qr).setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            startActivity(new android.content.Intent(LoginActivity.this, QrLoginActivity.class));
        }});
        mfaVerify.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { submitMfa(); } });
        mfaSms.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { sendSms(); } });
        mfaSwitch.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            showMfa("backup".equals(mfaType) ? (canTotp ? "totp" : "sms") : "backup");
        }});
        findViewById(R.id.mfa_back).setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { leaveMfa(); } });
        done(token, new Runnable() { @Override public void run() { tokenLogin(); } });
        done(password, new Runnable() { @Override public void run() { passwordLogin(); } });
        done(mfaCode, new Runnable() { @Override public void run() { submitMfa(); } });
        setMode(b != null && b.getBoolean("token_mode"));
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("token_mode", tokenMode);
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        return super.onOptionsItemSelected(item);
    }

    @Override public void onBackPressed() {
        if (mfaSection != null && mfaSection.getVisibility() == View.VISIBLE) { leaveMfa(); return; }
        super.onBackPressed();
    }

    private static void done(EditText e, final Runnable r) {
        e.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int id, android.view.KeyEvent ev) {
                if (id == EditorInfo.IME_ACTION_DONE) { r.run(); return true; }
                return false;
            }
        });
    }

    public void setMode(boolean tokenMode) {
        this.tokenMode = tokenMode;
        ticket = null;
        mfaSection.setVisibility(View.GONE);
        passwordSection.setVisibility(tokenMode ? View.GONE : View.VISIBLE);
        tokenSection.setVisibility(tokenMode ? View.VISIBLE : View.GONE);
        ((TextView) findViewById(R.id.tab_password)).setTextColor(com.fivecord.util.Palette.c(tokenMode ? R.color.text_muted : R.color.text_bright));
        ((TextView) findViewById(R.id.tab_token)).setTextColor(com.fivecord.util.Palette.c(tokenMode ? R.color.text_bright : R.color.text_muted));
        findViewById(R.id.bar_password).setVisibility(tokenMode ? View.INVISIBLE : View.VISIBLE);
        findViewById(R.id.bar_token).setVisibility(tokenMode ? View.VISIBLE : View.INVISIBLE);
        error.setText("");
    }

    static String clean(String t) {
        t = t.trim();
        if (t.length() >= 2 && (t.startsWith("\"") && t.endsWith("\"") || t.startsWith("'") && t.endsWith("'"))) {
            t = t.substring(1, t.length() - 1).trim();
        }
        if (t.regionMatches(true, 0, "Authorization:", 0, 14)) t = t.substring(14).trim();
        return t;
    }

    private boolean start() {
        if (busy) return false;
        if (!App.get(this).isNetworkUp()) {
            error.setText("No network connection. Connect to Wi-Fi or mobile data and try again.");
            return false;
        }
        busy = true;
        error.setText("");
        setButtons(false);
        progress.setVisibility(View.VISIBLE);
        return true;
    }

    private void stop(String err) {
        busy = false;
        progress.setVisibility(View.GONE);
        setButtons(true);
        if (err != null) error.setText(err);
    }

    private void setButtons(boolean on) {
        login.setEnabled(on);
        loginPassword.setEnabled(on);
        mfaVerify.setEnabled(on);
        mfaSms.setEnabled(on);
        mfaSwitch.setEnabled(on);
    }

    /** Runs a request off the main thread; answer (or error text) back on it. */
    private interface Step { void ok(JSONObject o); }

    private void call(final String method, final String path, final JSONObject body, final String tok, final Step step) {
        new Thread(new Runnable() { @Override public void run() {
            String err = null;
            JSONObject res = null;
            try {
                String r = App.get(LoginActivity.this).api.execute(method, path, body != null ? body.toString() : null, tok);
                res = r.isEmpty() ? new JSONObject() : new JSONObject(r);
            } catch (ApiException e) {
                err = errorText(e);
            } catch (RuntimeException e) {
                err = "Could not set up a secure connection: " + e.getMessage();
            } catch (Exception e) {
                err = "Unexpected answer from Discord.";
            }
            final String fe = err;
            final JSONObject fr = res;
            runOnUiThread(new Runnable() { @Override public void run() {
                if (isFinishing()) return;
                if (fe != null) { stop(fe); return; }
                step.ok(fr);
            }});
        }}, "login").start();
    }

    // ---- token ---------------------------------------------------------------------

    private void tokenLogin() {
        final String t = clean(token.getText().toString());
        if (t.length() < 20 || t.contains(" ")) {
            error.setText("That doesn't look like a Discord token.");
            return;
        }
        if (start()) verify(t);
    }

    /** Check a token with GET /users/@me, then log in with it. */
    private void verify(final String t) {
        call("GET", "/users/@me", null, t, new Step() {
            @Override public void ok(JSONObject o) {
                stop(null);
                App.get(LoginActivity.this).login(t, User.parse(o));
                openMain();
            }
        });
    }

    // ---- email & password ---------------------------------------------------------------

    private void passwordLogin() {
        String who = email.getText().toString().trim();
        String pw = password.getText().toString();
        if (who.isEmpty()) { email.setError("Enter your email or phone number"); return; }
        if (pw.isEmpty()) { password.setError("Enter your password"); return; }
        if (!start()) return;
        JSONObject body = new JSONObject();
        try {
            body.put("login", who).put("password", pw).put("undelete", false)
                    .put("login_source", JSONObject.NULL).put("gift_code_sku_id", JSONObject.NULL);
        } catch (Exception ignored) {}
        call("POST", "/auth/login", body, null, new Step() {
            @Override public void ok(JSONObject o) { onLoginAnswer(o); }
        });
    }

    private void onLoginAnswer(JSONObject o) {
        String t = o.isNull("token") ? null : o.optString("token", null);
        if (t != null && !t.isEmpty()) { password.setText(""); verify(t); return; }
        if (o.optBoolean("mfa", false) && o.optString("ticket", "").length() > 0) {
            stop(null);
            password.setText("");
            ticket = o.optString("ticket");
            canTotp = o.optBoolean("totp", false);
            canSms = o.optBoolean("sms", false);
            canBackup = o.optBoolean("backup", false) || canTotp; // TOTP accounts always have backup codes
            if (!canTotp && !canSms && !canBackup) {
                stop("This account only allows security-key logins, which 5Cord can't do. Use the Token tab instead.");
                return;
            }
            showMfa(canTotp ? "totp" : canSms ? "sms" : "backup");
            return;
        }
        stop("Discord didn't log you in. Try again, or use the Token tab.");
    }

    // ---- two-factor ----------------------------------------------------------------

    void showMfa(String type) {
        mfaType = type;
        passwordSection.setVisibility(View.GONE);
        mfaSection.setVisibility(View.VISIBLE);
        findViewById(R.id.tabs).setVisibility(View.GONE);
        findViewById(R.id.tab_bars).setVisibility(View.GONE);
        mfaCode.setText("");
        error.setText("");
        if ("backup".equals(type)) {
            mfaHelp.setText("Enter one of your 8-character backup codes. Each code works once.");
            mfaCode.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            mfaCode.setHint("abcd1234");
        } else if ("sms".equals(type)) {
            mfaHelp.setText("Tap \"Text me a code\", then enter the 6-digit code from the SMS.");
            mfaCode.setInputType(InputType.TYPE_CLASS_NUMBER);
            mfaCode.setHint("123456");
        } else {
            mfaHelp.setText("Enter the 6-digit code from your authenticator app.");
            mfaCode.setInputType(InputType.TYPE_CLASS_NUMBER);
            mfaCode.setHint("123456");
        }
        mfaSms.setVisibility(canSms && !"backup".equals(type) ? View.VISIBLE : View.GONE);
        mfaSms.setText("sms".equals(type) ? "Text me a code" : "Text me a code instead");
        boolean other = "backup".equals(type) ? (canTotp || canSms) : canBackup;
        mfaSwitch.setVisibility(other ? View.VISIBLE : View.GONE);
        mfaSwitch.setText("backup".equals(type) ? (canTotp ? "Use my authenticator app" : "Use SMS") : "Use a backup code");
        mfaCode.requestFocus();
    }

    private void leaveMfa() {
        ticket = null;
        mfaSection.setVisibility(View.GONE);
        findViewById(R.id.tabs).setVisibility(View.VISIBLE);
        findViewById(R.id.tab_bars).setVisibility(View.VISIBLE);
        setMode(false);
    }

    private void sendSms() {
        if (ticket == null || !start()) return;
        JSONObject body = new JSONObject();
        try { body.put("ticket", ticket); } catch (Exception ignored) {}
        call("POST", "/auth/mfa/sms/send", body, null, new Step() {
            @Override public void ok(JSONObject o) {
                stop(null);
                if (!"sms".equals(mfaType)) showMfa("sms");
                String phone = o.optString("phone", "");
                mfaHelp.setText("We sent a code to " + (phone.isEmpty() ? "your phone" : phone) + ". Enter it below.");
            }
        });
    }

    private void submitMfa() {
        if (ticket == null) return;
        String code = mfaCode.getText().toString().replace(" ", "").replace("-", "");
        if (code.isEmpty()) { mfaCode.setError("Enter the code"); return; }
        if (!"backup".equals(mfaType) && code.length() != 6) { mfaCode.setError("The code has 6 digits"); return; }
        if (!start()) return;
        JSONObject body = new JSONObject();
        try {
            body.put("code", code).put("ticket", ticket)
                    .put("login_source", JSONObject.NULL).put("gift_code_sku_id", JSONObject.NULL);
        } catch (Exception ignored) {}
        call("POST", "/auth/mfa/" + mfaType, body, null, new Step() {
            @Override public void ok(JSONObject o) {
                String t = o.optString("token", "");
                if (t.isEmpty()) { stop("Discord didn't accept the code. Try again."); return; }
                ticket = null;
                verify(t);
            }
        });
    }

    // ---- errors --------------------------------------------------------------------

    /** Human text for a login error, using Discord's field errors when present. */
    static String errorText(ApiException e) {
        JSONObject o = null;
        try { if (e.body != null && e.body.startsWith("{")) o = new JSONObject(e.body); } catch (Exception ignored) {}
        if (o != null && o.has("captcha_key")) {
            return "Discord wants a captcha for this login, which 5Cord can't show. Log in with a token instead (Token tab), or try again later.";
        }
        if (e.isUnauthorized()) return "Discord rejected this token. Make sure you copied all of it.";
        if (o != null) {
            String field = firstFieldError(o.optJSONObject("errors"));
            if (field != null) return field;
            if (e.code == 60008) return "That code isn't right. Check it and try again.";
            if (e.code == 50035 || e.status == 400) {
                String m = o.optString("message", "");
                if (!m.isEmpty() && !m.startsWith("HTTP")) return m;
            }
        }
        if (e.status == 400) return "Discord didn't accept that. Check what you typed.";
        return e.userMessage() + (e.isNetwork() && e.getMessage() != null ? "\n(" + e.getMessage() + ")" : "");
    }

    /** {"login":{"_errors":[{"message":"Login or password is invalid."}]}} -> the message. */
    static String firstFieldError(JSONObject errors) {
        if (errors == null) return null;
        JSONArray direct = errors.optJSONArray("_errors");
        if (direct != null && direct.optJSONObject(0) != null) {
            String m = direct.optJSONObject(0).optString("message", "");
            if (!m.isEmpty()) return m;
        }
        Iterator<String> keys = errors.keys();
        while (keys.hasNext()) {
            String m = firstFieldError(errors.optJSONObject(keys.next()));
            if (m != null) return m;
        }
        return null;
    }

    private void openMain() {
        Intent i = new Intent(this, MainActivity.class);
        if (addMode) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
        finish();
    }
}
