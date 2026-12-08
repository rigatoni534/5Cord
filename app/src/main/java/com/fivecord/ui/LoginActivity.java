package com.fivecord.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.TextView;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.net.ApiException;

/** First-launch screen: paste a user token, verified with GET /users/@me before saving. */
public final class LoginActivity extends Activity {
    public static final String EXTRA_REASON = "reason";
    private EditText token;
    private Button login;
    private View progress;
    private TextView error;
    private boolean busy;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (App.get(this).loggedIn()) { openMain(); return; }
        setContentView(R.layout.activity_login);
        token = (EditText) findViewById(R.id.token);
        login = (Button) findViewById(R.id.login);
        progress = findViewById(R.id.progress);
        error = (TextView) findViewById(R.id.error);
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
        login.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { tryLogin(); }
        });
        token.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int id, android.view.KeyEvent e) {
                if (id == EditorInfo.IME_ACTION_DONE) { tryLogin(); return true; }
                return false;
            }
        });
    }

    static String clean(String t) {
        t = t.trim();
        if (t.length() >= 2 && (t.startsWith("\"") && t.endsWith("\"") || t.startsWith("'") && t.endsWith("'"))) {
            t = t.substring(1, t.length() - 1).trim();
        }
        if (t.regionMatches(true, 0, "Authorization:", 0, 14)) t = t.substring(14).trim();
        return t;
    }

    private void tryLogin() {
        if (busy) return;
        final String t = clean(token.getText().toString());
        if (t.length() < 20 || t.contains(" ")) {
            error.setText("That doesn't look like a Discord token.");
            return;
        }
        if (!App.get(this).isNetworkUp()) {
            error.setText("No network connection. Connect to Wi-Fi or mobile data and try again.");
            return;
        }
        busy = true;
        error.setText("");
        login.setEnabled(false);
        progress.setVisibility(View.VISIBLE);
        new Thread(new Runnable() { @Override public void run() {
            String err = null;
            try {
                App.get(LoginActivity.this).api.execute("GET", "/users/@me", null, t);
            } catch (ApiException e) {
                err = e.isUnauthorized() ? "Discord rejected this token. Make sure you copied all of it."
                        : e.userMessage() + (e.isNetwork() && e.getMessage() != null ? "\n(" + e.getMessage() + ")" : "");
            } catch (RuntimeException e) {
                err = "Could not set up a secure connection: " + e.getMessage();
            }
            final String fe = err;
            runOnUiThread(new Runnable() { @Override public void run() {
                busy = false;
                if (isFinishing()) return;
                progress.setVisibility(View.GONE);
                login.setEnabled(true);
                if (fe != null) { error.setText(fe); return; }
                App.get(LoginActivity.this).login(t);
                openMain();
            }});
        }}, "login").start();
    }

    private void openMain() {
        startActivity(new Intent(this, MainActivity.class));
        finish();
    }
}
