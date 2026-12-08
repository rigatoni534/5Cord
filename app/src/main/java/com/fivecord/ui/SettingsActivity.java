package com.fivecord.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.BuildConfig;
import com.fivecord.Prefs;
import com.fivecord.R;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;
import com.fivecord.update.Updater;
import com.fivecord.util.Icons;

import org.json.JSONObject;

import java.io.File;
import java.util.Locale;

/**
 * Settings, grouped like Discord's: a list of categories, each opening its own page.
 * Rows are built in code (switch rows, choice rows, buttons) so pages stay short.
 */
public final class SettingsActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(com.fivecord.util.Look.wrap(base));
    }

    public static final String EXTRA_PAGE = "page";
    static final String ACCOUNT = "account", PRIVACY = "privacy", APPEARANCE = "appearance", CHAT = "chat",
            NOTIFICATIONS = "notifications", DATA = "data", ADVANCED = "advanced", ABOUT = "about";

    private App app;
    private Prefs prefs;
    private LinearLayout col;
    private float density;
    private String page;

    public static Intent page(android.content.Context c, String page) {
        return new Intent(c, SettingsActivity.class).putExtra(EXTRA_PAGE, page);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        app = App.get(this);
        prefs = app.prefs;
        density = getResources().getDisplayMetrics().density;
        page = getIntent().getStringExtra(EXTRA_PAGE);
        getActionBar().setDisplayHomeAsUpEnabled(true);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(getResources().getColor(R.color.bg));
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, dp(4), 0, dp(24));
        sv.addView(col);
        setContentView(sv);

        if (page == null) categories();
        else switch (page) {
            case ACCOUNT: account(); break;
            case PRIVACY: privacy(); break;
            case APPEARANCE: appearance(); break;
            case CHAT: chat(); break;
            case NOTIFICATIONS: notifications(); break;
            case DATA: data(); break;
            case ADVANCED: advanced(); break;
            default: about();
        }
    }

    // =========================================================================================
    // pages
    // =========================================================================================

    private void categories() {
        getActionBar().setTitle(R.string.settings);
        String who = app.store.me != null ? app.store.me.displayName() : "Account";
        header("USER SETTINGS");
        category(ACCOUNT, R.drawable.mi_manage_accounts, "My Account", who + " · switch, add or log out");
        category(PRIVACY, R.drawable.mi_security, "Privacy & Safety", "Blocked users, DMs, friend requests");
        header("APP SETTINGS");
        category(APPEARANCE, R.drawable.mi_palette, "Appearance", "AMOLED black, text size, compact mode");
        category(CHAT, R.drawable.mi_chat, "Chat", "GIFs, swipe to reply, reply mentions, typing");
        category(NOTIFICATIONS, R.drawable.mi_notifications, "Notifications", "Background connection, quiet hours, keywords");
        category(DATA, R.drawable.mi_storage, "Data & Storage", "Data saver, image previews, caches");
        category(ADVANCED, R.drawable.mi_tune, "Advanced", "Developer mode, gateway options");
        header("5CORD");
        category(ABOUT, R.drawable.mi_info, "About & Updates", "Version " + BuildConfig.VERSION_NAME);
    }

    private void account() {
        getActionBar().setTitle("My Account");
        int n = app.accounts().size();
        note((app.store.me != null ? "Logged in as " + app.store.me.username : "Logged in")
                + (n > 1 ? " · " + n + " accounts saved on this phone" : ""));
        button(R.drawable.mi_edit, "Edit profile", "Display name, about me, avatar", new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(SettingsActivity.this, EditProfileActivity.class)); }
        });
        button(R.drawable.mi_account_circle, "Status", "Online, idle, do not disturb, custom status", new View.OnClickListener() {
            @Override public void onClick(View v) { StatusSheet.show(SettingsActivity.this); }
        });
        button(R.drawable.mi_group, "Switch or add account", null, new View.OnClickListener() {
            @Override public void onClick(View v) { StatusSheet.accounts(SettingsActivity.this); }
        });
        header("SECURITY");
        note("Your token is stored privately on this phone. Anyone with it can use your account: never share it. "
                + "Changing your Discord password logs out every session, this one included.");
        View out = button(R.drawable.mi_logout, "Log out of this account", null, new View.OnClickListener() {
            @Override public void onClick(View v) { confirmLogout(); }
        });
        ((TextView) out.findViewWithTag("title")).setTextColor(getResources().getColor(R.color.danger));
    }

    private void privacy() {
        getActionBar().setTitle("Privacy & Safety");
        button(R.drawable.mi_block, "Blocked users", null, new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(SettingsActivity.this, FriendsActivity.class).putExtra("tab", FriendsActivity.BLOCKED));
            }
        });
        header("DIRECT MESSAGES");
        final JSONObject st = app.store.settings;
        toggle("Allow DMs from server members", "Applies to servers you join from now on (your Discord setting).",
                !st.optBoolean("default_guilds_restricted", false), new Toggle() {
                    @Override public void set(boolean on) { patchSettings("default_guilds_restricted", !on); }
                });
        header("WHO CAN ADD YOU AS A FRIEND");
        JSONObject fs = st.optJSONObject("friend_source_flags");
        final boolean all = fs == null || fs.optBoolean("all", fs.length() == 0);
        final boolean[] cur = { all || (fs != null && fs.optBoolean("mutual_friends", false)),
                all || (fs != null && fs.optBoolean("mutual_guilds", false)) };
        final Switch[] sw = new Switch[3];
        sw[0] = toggle("Everyone", null, all, new Toggle() { @Override public void set(boolean on) {
            if (on) { sw[1].setChecked(true); sw[2].setChecked(true); }
            sendFriendFlags(on, sw[1].isChecked(), sw[2].isChecked());
        }});
        sw[1] = toggle("Friends of friends", null, cur[0], new Toggle() { @Override public void set(boolean on) {
            if (!on && sw[0].isChecked()) sw[0].setChecked(false); else sendFriendFlags(sw[0].isChecked(), on, sw[2].isChecked());
        }});
        sw[2] = toggle("Server members", null, cur[1], new Toggle() { @Override public void set(boolean on) {
            if (!on && sw[0].isChecked()) sw[0].setChecked(false); else sendFriendFlags(sw[0].isChecked(), sw[1].isChecked(), on);
        }});
        header("THIS PHONE");
        toggle("Show when I'm typing", "5Cord option: turn off to read and write without the \"is typing…\" indicator.",
                prefs.sendTyping(), new Toggle() { @Override public void set(boolean on) { prefs.setSendTyping(on); } });
    }

    private void sendFriendFlags(boolean all, boolean friends, boolean guilds) {
        try {
            JSONObject f = new JSONObject();
            if (all) f.put("all", true);
            else { f.put("mutual_friends", friends); f.put("mutual_guilds", guilds); }
            patchSettings("friend_source_flags", f);
        } catch (Exception ignored) {}
    }

    /** PATCH /users/@me/settings with one key (what the official client sends). */
    private void patchSettings(final String key, final Object value) {
        try {
            JSONObject body = new JSONObject().put(key, value);
            app.api.patch("/users/@me/settings", body, new Api.Callback() {
                @Override public void onResult(String b) {
                    try { app.store.settingsUpdate(new JSONObject().put(key, value)); } catch (Exception ignored) {}
                }
                @Override public void onError(ApiException e) {
                    Toast.makeText(SettingsActivity.this, "Not saved: " + e.userMessage(), Toast.LENGTH_LONG).show();
                }
            });
        } catch (Exception ignored) {}
    }

    private void appearance() {
        getActionBar().setTitle("Appearance");
        header("THEME");
        toggle("AMOLED black", "Pure black backgrounds. Saves battery on the S4's AMOLED screen.", prefs.amoled(), new Toggle() {
            @Override public void set(boolean on) {
                if (on == prefs.amoled()) return;
                prefs.setAmoled(on);
                restartScreens();
            }
        });
        header("MESSAGES");
        toggle("Compact mode", "Fits more messages on screen: no profile pictures in chats, tighter rows.", prefs.compact(), new Toggle() {
            @Override public void set(boolean on) { prefs.setCompact(on); }
        });
        toggle("Show profile pictures", "In the DM list and in chats.", prefs.dmAvatars(), new Toggle() {
            @Override public void set(boolean on) { prefs.setDmAvatars(on); }
        });
        header("SCREENSHOTS");
        toggle("Floating screenshot button", "A round button on top of every screen. Drag it to any edge or corner; tap it to take a screenshot. Long-press it to hide it.", prefs.floatShot(), new Toggle() {
            @Override public void set(boolean on) {
                prefs.setFloatShot(on);
                FloatingShot.update(SettingsActivity.this);
            }
        });
        final int[] sizes = { 85, 100, 115, 130 };
        final String[] names = { "Small", "Normal", "Large", "Huge" };
        int cur = 1;
        for (int i = 0; i < sizes.length; i++) if (sizes[i] == prefs.textScale()) cur = i;
        choice("Text size", names, cur, new Choice() { @Override public void set(int i) {
            if (sizes[i] == prefs.textScale()) return;
            prefs.setTextScale(sizes[i]);
            restartScreens();
        }});
    }

    private void chat() {
        getActionBar().setTitle("Chat");
        header("GIFS & STICKERS");
        choice("Play GIFs and animated stickers", new String[] { "Always", "On Wi-Fi only", "Never (tap to play)" }, prefs.gifMode(), new Choice() {
            @Override public void set(int i) { prefs.setGifMode(i); }
        });
        header("REPLIES");
        toggle("Swipe to reply", "Swipe a message to the left to reply to it.", prefs.swipeReply(), new Toggle() {
            @Override public void set(boolean on) { prefs.setSwipeReply(on); }
        });
        toggle("Mention when replying", "Replies ping the author by default. You can still switch it per reply.", prefs.replyPing(), new Toggle() {
            @Override public void set(boolean on) { prefs.setReplyPing(on); }
        });
        header("TYPING");
        toggle("Show when I'm typing", "5Cord option: turn off to hide the \"is typing…\" indicator from others.", prefs.sendTyping(), new Toggle() {
            @Override public void set(boolean on) { prefs.setSendTyping(on); }
        });
    }

    private void notifications() {
        getActionBar().setTitle("Notifications");
        toggle("Stay connected in background", "Keeps a small foreground service with the gateway open for DM and mention notifications. "
                + "Turn off to save battery; you'll only get messages while the app is open.", prefs.notificationsEnabled(), new Toggle() {
            @Override public void set(boolean on) { prefs.setNotificationsEnabled(on); app.syncService(); }
        });
        note("Do Not Disturb status silences pop-ups, like on Discord. Mute servers and channels from their long-press menu.");
        header("5CORD EXTRAS");
        final View[] quietRow = new View[1];
        toggle("Quiet hours", "Notifications still arrive, but without sound or vibration during these hours.", prefs.quietHours(), new Toggle() {
            @Override public void set(boolean on) { prefs.setQuietHours(on); quietRow[0].setEnabled(on); quietRow[0].setAlpha(on ? 1f : 0.4f); }
        });
        quietRow[0] = button(R.drawable.mi_schedule, "Quiet from " + hm(prefs.quietStart()) + " to " + hm(prefs.quietEnd()), null, new View.OnClickListener() {
            @Override public void onClick(final View v) { pickQuiet((TextView) v.findViewWithTag("title")); }
        });
        quietRow[0].setEnabled(prefs.quietHours());
        quietRow[0].setAlpha(prefs.quietHours() ? 1f : 0.4f);
        final String kw = prefs.keywords();
        button(R.drawable.mi_notifications_active, "Keyword alerts",
                kw.isEmpty() ? "Get notified when a message contains one of your words, even without a mention." : kw,
                new View.OnClickListener() { @Override public void onClick(View v) { editKeywords((TextView) v.findViewWithTag("summary")); } });
    }

    private void pickQuiet(final TextView title) {
        new TimePickerDialog(this, new TimePickerDialog.OnTimeSetListener() {
            @Override public void onTimeSet(TimePicker p, int h, int m) {
                final int start = h * 60 + m;
                new TimePickerDialog(SettingsActivity.this, new TimePickerDialog.OnTimeSetListener() {
                    @Override public void onTimeSet(TimePicker p2, int h2, int m2) {
                        prefs.setQuietRange(start, h2 * 60 + m2);
                        title.setText("Quiet from " + hm(prefs.quietStart()) + " to " + hm(prefs.quietEnd()));
                    }
                }, prefs.quietEnd() / 60, prefs.quietEnd() % 60, android.text.format.DateFormat.is24HourFormat(SettingsActivity.this)) {{ setTitle("Quiet until"); }}.show();
            }
        }, prefs.quietStart() / 60, prefs.quietStart() % 60, android.text.format.DateFormat.is24HourFormat(this)) {{ setTitle("Quiet from"); }}.show();
    }

    private void editKeywords(final TextView summary) {
        final EditText e = new EditText(this);
        e.setText(prefs.keywords());
        e.setHint("e.g. raid, giveaway, my nickname");
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this).setTitle("Keyword alerts")
                .setMessage("Separate words with commas. Matches whole words, ignoring case, in servers you haven't muted.")
                .setView(wrap)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        prefs.setKeywords(normalizeKeywords(e.getText().toString()));
                        summary.setText(prefs.keywords().isEmpty() ? "No keywords" : prefs.keywords());
                        summary.setVisibility(View.VISIBLE);
                    }
                }).show();
    }

    static String normalizeKeywords(String raw) {
        StringBuilder sb = new StringBuilder();
        for (String k : raw.split("[,\\n]")) {
            k = k.trim();
            if (k.isEmpty()) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(k);
        }
        return sb.toString();
    }

    private void data() {
        getActionBar().setTitle("Data & Storage");
        header("MOBILE DATA");
        toggle("Data saver", "On mobile data, pictures load when you tap them and GIFs don't play by themselves. Wi-Fi is unaffected.",
                prefs.dataSaver(), new Toggle() { @Override public void set(boolean on) { prefs.setDataSaver(on); } });
        toggle("Load image previews", "Turn off to never load pictures in chats (links still work).", prefs.compactImages(), new Toggle() {
            @Override public void set(boolean on) { prefs.setLoadImages(on); }
        });
        header("STORAGE");
        button(R.drawable.mi_image, "Clear image cache", sizeOf(new File(getCacheDir(), "http")), new View.OnClickListener() {
            @Override public void onClick(final View v) {
                app.images.clear();
                app.anim.clear();
                new Thread(new Runnable() { @Override public void run() {
                    com.fivecord.net.Http.clearCache();
                    deleteTree(new File(getCacheDir(), "gifv"));
                    runOnUiThread(new Runnable() { @Override public void run() {
                        ((TextView) v.findViewWithTag("summary")).setText(sizeOf(new File(getCacheDir(), "http")));
                    }});
                }}).start();
                Toast.makeText(SettingsActivity.this, "Image cache cleared", Toast.LENGTH_SHORT).show();
            }
        });
        button(R.drawable.mi_save_alt, "Clear saved messages", "Messages kept for reading offline: " + sizeOf(new File(getCacheDir(), "offline")), new View.OnClickListener() {
            @Override public void onClick(View v) {
                deleteTree(new File(getCacheDir(), "offline"));
                ((TextView) v.findViewWithTag("summary")).setText("Messages kept for reading offline: 0 KB");
                Toast.makeText(SettingsActivity.this, "Saved messages cleared", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void advanced() {
        getActionBar().setTitle("Advanced");
        toggle("Developer mode", "Adds \"Copy ID\" to message, channel, server and user menus.", prefs.copyIds(), new Toggle() {
            @Override public void set(boolean on) { prefs.setCopyIds(on); }
        });
        header("GATEWAY");
        toggle("Low-traffic gateway (intents)", "Sends a bot-style intents list to get fewer events. Official clients don't, and with it "
                + "online counts and statuses stop working. Leave off unless data use is a problem.", prefs.useIntents(), new Toggle() {
            @Override public void set(boolean on) {
                prefs.setUseIntents(on);
                app.gateway.setUseIntents(on);
                app.gateway.reidentify();
            }
        });
        button(R.drawable.mi_refresh, "Reconnect now", "Starts a fresh gateway session.", new View.OnClickListener() {
            @Override public void onClick(View v) { app.gateway.reidentify(); Toast.makeText(SettingsActivity.this, "Reconnecting…", Toast.LENGTH_SHORT).show(); }
        });
    }

    private void about() {
        getActionBar().setTitle("About & Updates");
        note("5Cord " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")\n"
                + "Unofficial lightweight Discord client for old Android phones. Not made by or affiliated with Discord. "
                + "Using a third-party client is against Discord's terms and could get an account limited.");
        toggle("Check for updates on start", null, prefs.autoUpdateCheck(), new Toggle() {
            @Override public void set(boolean on) { prefs.setAutoUpdateCheck(on); }
        });
        button(R.drawable.mi_refresh, "Check for updates now", "github.com/" + BuildConfig.UPDATE_REPO + "/releases", new View.OnClickListener() {
            @Override public void onClick(View v) { Updater.check(SettingsActivity.this, true); }
        });
    }

    // =========================================================================================
    // rows
    // =========================================================================================

    interface Toggle { void set(boolean on); }
    interface Choice { void set(int index); }

    private int dp(float v) { return (int) (v * density); }

    private void header(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(getResources().getColor(R.color.accent_light));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        t.setPadding(dp(16), dp(20), dp(16), dp(6));
        col.addView(t);
    }

    private void note(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(getResources().getColor(R.color.text_muted));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setPadding(dp(16), dp(12), dp(16), dp(8));
        col.addView(t);
    }

    /** A row with an icon, a title and an optional grey summary. */
    private LinearLayout row(int icon, String title, String summary) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(56));
        r.setPadding(dp(16), dp(8), dp(16), dp(8));
        r.setBackgroundResource(R.drawable.row_bg);
        if (icon != 0) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(Icons.get(this, icon, getResources().getColor(R.color.text_muted), 24));
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(24), dp(24));
            ip.rightMargin = dp(20);
            r.addView(iv, ip);
        }
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setTag("title");
        t.setText(title);
        t.setTextColor(getResources().getColor(R.color.text_bright));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        texts.addView(t);
        TextView s = new TextView(this);
        s.setTag("summary");
        s.setTextColor(getResources().getColor(R.color.text_muted));
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        if (summary != null) s.setText(summary); else s.setVisibility(View.GONE);
        texts.addView(s);
        r.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        col.addView(r, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return r;
    }

    private void category(final String id, int icon, String title, String summary) {
        LinearLayout r = row(icon, title, summary);
        r.setTag("cat_" + id);
        ImageView chev = new ImageView(this);
        chev.setImageDrawable(Icons.get(this, R.drawable.mi_chevron_right, getResources().getColor(R.color.text_muted), 24));
        r.addView(chev, new LinearLayout.LayoutParams(dp(24), dp(24)));
        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(page(SettingsActivity.this, id)); }
        });
    }

    private View button(int icon, String title, String summary, View.OnClickListener l) {
        LinearLayout r = row(icon, title, summary);
        r.setOnClickListener(l);
        return r;
    }

    private Switch toggle(String title, String summary, boolean on, final Toggle t) {
        LinearLayout r = row(0, title, summary);
        final Switch sw = new Switch(this);
        sw.setChecked(on);
        sw.setTag("switch:" + title);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(12);
        r.addView(sw, lp);
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton c, boolean v) { t.set(v); }
        });
        r.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { sw.toggle(); } });
        return sw;
    }

    private void choice(final String title, final String[] options, int cur, final Choice c) {
        final int[] sel = { cur };
        final View r = row(0, title, options[cur]);
        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(SettingsActivity.this).setTitle(title)
                        .setSingleChoiceItems(options, sel[0], new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int which) {
                                d.dismiss();
                                if (which == sel[0]) return;
                                sel[0] = which;
                                ((TextView) r.findViewWithTag("summary")).setText(options[which]);
                                c.set(which);
                            }
                        }).show();
            }
        });
    }

    // =========================================================================================
    // helpers
    // =========================================================================================

    static String hm(int minutes) {
        return String.format(Locale.US, "%02d:%02d", minutes / 60, minutes % 60);
    }

    private static long treeSize(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long t = 0;
        File[] fs = f.listFiles();
        if (fs != null) for (File c : fs) t += treeSize(c);
        return t;
    }

    private static String sizeOf(File f) { return MessageExtras.size(treeSize(f)); }

    private static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] fs = f.listFiles();
        if (fs != null) for (File c : fs) deleteTree(c);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private void confirmLogout() {
        new AlertDialog.Builder(this)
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

    /** Colours and text size apply when a screen is created: rebuild the open ones. */
    private void restartScreens() {
        Intent main = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivities(new Intent[] { main, new Intent(this, SettingsActivity.class), page(this, APPEARANCE) });
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        return super.onOptionsItemSelected(item);
    }
}
