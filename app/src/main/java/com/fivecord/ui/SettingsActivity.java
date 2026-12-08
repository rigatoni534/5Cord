package com.fivecord.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.BuildConfig;
import com.fivecord.R;
import com.fivecord.update.Updater;

public final class SettingsActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(com.fivecord.util.Look.wrap(base));
    }

    private App app;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        app = App.get(this);
        setContentView(R.layout.activity_settings);
        getActionBar().setDisplayHomeAsUpEnabled(true);
        getActionBar().setTitle(R.string.settings);

        TextView account = (TextView) findViewById(R.id.account);
        int n = app.accounts().size();
        account.setText((app.store.me != null ? "Logged in as " + app.store.me.username : "Logged in")
                + (n > 1 ? " · " + n + " accounts saved" : ""));
        findViewById(R.id.accounts).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { StatusSheet.accounts(SettingsActivity.this); }
        });

        Switch notify = (Switch) findViewById(R.id.notify);
        notify.setChecked(app.prefs.notificationsEnabled());
        notify.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) {
                app.prefs.setNotificationsEnabled(on);
                app.syncService();
            }
        });
        Switch amoled = (Switch) findViewById(R.id.amoled);
        amoled.setChecked(app.prefs.amoled());
        amoled.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) {
                if (on == app.prefs.amoled()) return;
                app.prefs.setAmoled(on);
                restartScreens();
            }
        });
        Switch compact = (Switch) findViewById(R.id.compact);
        compact.setChecked(app.prefs.compact());
        compact.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) { app.prefs.setCompact(on); }
        });
        final int[] sizes = { 85, 100, 115, 130 };
        android.widget.Spinner size = (android.widget.Spinner) findViewById(R.id.text_size);
        android.widget.ArrayAdapter<String> sa = new android.widget.ArrayAdapter<>(this, android.R.layout.simple_spinner_item,
                new String[] { "Small", "Normal", "Large", "Huge" });
        sa.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        size.setAdapter(sa);
        int cur = 1;
        for (int i = 0; i < sizes.length; i++) if (sizes[i] == app.prefs.textScale()) cur = i;
        size.setSelection(cur, false);
        size.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) {
                if (sizes[pos] == app.prefs.textScale()) return;
                app.prefs.setTextScale(sizes[pos]);
                restartScreens();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> p) {}
        });
        Switch avatars = (Switch) findViewById(R.id.dm_avatars);
        avatars.setChecked(app.prefs.dmAvatars());
        avatars.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) { app.prefs.setDmAvatars(on); }
        });
        Switch images = (Switch) findViewById(R.id.images);
        images.setChecked(app.prefs.compactImages());
        images.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) { app.prefs.setLoadImages(on); }
        });
        Switch auto = (Switch) findViewById(R.id.auto_update);
        auto.setChecked(app.prefs.autoUpdateCheck());
        auto.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) { app.prefs.setAutoUpdateCheck(on); }
        });
        Switch intents = (Switch) findViewById(R.id.intents);
        intents.setChecked(app.prefs.useIntents());
        intents.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) {
                app.prefs.setUseIntents(on);
                app.gateway.setUseIntents(on);
                app.gateway.reidentify();
            }
        });
        findViewById(R.id.check_update).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Updater.check(SettingsActivity.this, true); }
        });
        findViewById(R.id.clear_cache).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                app.images.clear();
                new Thread(new Runnable() { @Override public void run() { com.fivecord.net.Http.clearCache(); } }).start();
                Toast.makeText(SettingsActivity.this, "Image cache cleared", Toast.LENGTH_SHORT).show();
            }
        });
        findViewById(R.id.logout).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(SettingsActivity.this)
                        .setTitle("Log out?")
                        .setMessage("This removes this account's token and saved data from this phone"
                                + (app.accounts().size() > 1 ? " and switches to your next account." : ".")
                                + " (The token stays valid on Discord's side; change your password to revoke it everywhere.)")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Log out", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) {
                                boolean still = app.logout();
                                Intent i = new Intent(SettingsActivity.this, still ? MainActivity.class : LoginActivity.class);
                                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                                startActivity(i);
                                finish();
                            }
                        }).show();
            }
        });
        ((TextView) findViewById(R.id.about)).setText("5Cord " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")\n"
                + "Unofficial lightweight Discord client for old Android phones.\n"
                + "Updates: github.com/" + BuildConfig.UPDATE_REPO + "/releases");
    }

    /** Colours and text size apply when a screen is created: rebuild the open ones. */
    private void restartScreens() {
        Intent main = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivities(new Intent[] { main, new Intent(this, SettingsActivity.class) });
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        return super.onOptionsItemSelected(item);
    }
}
