package com.fivecord.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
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
            NOTIFICATIONS = "notifications", VOICE = "voice", DATA = "data", ADVANCED = "advanced", ABOUT = "about",
            CUSTOM_THEME = "custom_theme";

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
        sv.setBackgroundColor(com.fivecord.util.Palette.c(R.color.bg));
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
            case VOICE: voice(); break;
            case DATA: data(); break;
            case ADVANCED: advanced(); break;
            case CUSTOM_THEME: customTheme(); break;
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
        category(VOICE, R.drawable.mi_headset, "Voice & Video", "Noise suppression, speakerphone");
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
        button(R.drawable.mi_lock, "Email, password & two-factor", "Connections, authorized apps, devices, your data", new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(AccountActivity.page(SettingsActivity.this, AccountActivity.HOME)); }
        }).setTag("account_security");
        header("SECURITY");
        note("Your token is stored privately on this phone. Anyone with it can use your account: never share it. "
                + "Changing your password here keeps 5Cord logged in and logs out your other devices.");
        View out = button(R.drawable.mi_logout, "Log out of this account", null, new View.OnClickListener() {
            @Override public void onClick(View v) { confirmLogout(); }
        });
        ((TextView) out.findViewWithTag("title")).setTextColor(com.fivecord.util.Palette.c(R.color.danger));
    }

    private void voice() {
        getActionBar().setTitle("Voice & Video");
        toggle("Noise suppression", "Takes fans, traffic, keyboards and other background noise out of your microphone "
                + "before it's sent (RNNoise, on the phone; nothing leaves it). You can switch it in a call too.",
                prefs.noiseSuppression(), new Toggle() {
            @Override public void set(boolean on) { com.fivecord.voice.Calls.get().setNoiseSuppression(on); }
        });
        toggle("Start calls on the speaker", "Otherwise calls start on the earpiece. Switching on the call screen changes this too.",
                prefs.callSpeaker(), new Toggle() {
            @Override public void set(boolean on) { prefs.setCallSpeaker(on); }
        });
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
        themeCards();
        button(R.drawable.mi_palette, "Custom colors", "Your own accent, app bar and background colors", new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(page(SettingsActivity.this, CUSTOM_THEME)); }
        }).setTag("custom_colors");
        header("APP ICON");
        iconPicker();
        note("Changing the icon can take your launcher a moment. If the home screen shortcut disappears, add it again from the app drawer.");
        header("MESSAGES");
        toggle("Compact mode", "Fits more messages on screen: no profile pictures in chats, tighter rows.", prefs.compact(), new Toggle() {
            @Override public void set(boolean on) { prefs.setCompact(on); }
        });
        toggle("Show profile pictures", "In the DM list and in chats.", prefs.dmAvatars(), new Toggle() {
            @Override public void set(boolean on) { prefs.setDmAvatars(on); }
        });
        header("SCREENSHOTS");
        toggle("Floating screenshot button", "A round button above everything, menus and popups included. Drag it to any edge or corner; tap it to take a screenshot (5Cord asks first if a password, token or login code is showing). Long-press it to hide it.", prefs.floatShot(), new Toggle() {
            @Override public void set(boolean on) {
                prefs.setFloatShot(on);
                FloatingShot.update(SettingsActivity.this);
            }
        });
        if (!FloatingShot.overlayAllowed(this)) {
            // Android 6+: floating above menus needs "Display over other apps"
            button(R.drawable.mi_open_in_new, "Show it above menus and popups", "Allow \"Display over other apps\" for 5Cord. Without it the button stays inside each screen.",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            try {
                                startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        android.net.Uri.parse("package:" + getPackageName())));
                            } catch (Exception e) {
                                Toast.makeText(SettingsActivity.this, "Open Android Settings → Apps → 5Cord to allow it", Toast.LENGTH_LONG).show();
                            }
                        }
                    });
        }
        header("TEXT");
        final int[] sizes = { 85, 100, 115, 130 };
        final String[] names = { "Small", "Normal", "Large", "Huge" };
        int cur = 1;
        for (int i = 0; i < sizes.length; i++) if (sizes[i] == prefs.textScale()) cur = i;
        choice("Text size", names, cur, new Choice() { @Override public void set(int i) {
            if (sizes[i] == prefs.textScale()) return;
            prefs.setTextScale(sizes[i]);
            restartScreens(APPEARANCE);
        }});
    }

    /** A sideways-scrolling row of theme cards, each a miniature 5Cord in that theme. */
    private void themeCards() {
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setPadding(dp(12), dp(4), dp(12), dp(8));
        String cur = com.fivecord.util.Palette.currentId(this);
        com.fivecord.util.Palette now = com.fivecord.util.Palette.get();
        View selected = null;
        for (final com.fivecord.util.Palette p : com.fivecord.util.Palette.all(this)) {
            boolean on = p.id.equals(cur);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setPadding(dp(4), dp(4), dp(4), dp(4));
            card.setTag("theme_" + p.id);
            FrameLayout frame = new FrameLayout(this);
            GradientDrawable ring = new GradientDrawable();
            ring.setCornerRadius(dp(8));
            ring.setStroke(dp(on ? 3 : 1), on ? now.accent : com.fivecord.util.Palette.alpha(now.textMuted, 0x60));
            frame.setForeground(ring);
            frame.setPadding(dp(3), dp(3), dp(3), dp(3));
            ThemeViews.Preview pv = new ThemeViews.Preview(this, p, true);
            frame.addView(pv, new FrameLayout.LayoutParams(dp(92), dp(140)));
            card.addView(frame);
            TextView name = new TextView(this);
            name.setText(p.name);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            name.setTextColor(on ? now.accentLight : now.text);
            if (on) name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            name.setPadding(0, dp(6), 0, 0);
            card.addView(name);
            card.setBackground(com.fivecord.util.Palette.drawable(R.drawable.row_bg));
            card.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (p.id.equals(com.fivecord.util.Palette.currentId(SettingsActivity.this))) return;
                    com.fivecord.util.Palette.set(SettingsActivity.this, p.id);
                    restartScreens(APPEARANCE);
                }
            });
            row.addView(card);
            if (on) selected = card;
        }
        hs.addView(row);
        col.addView(hs);
        if (selected != null) {
            final View sel = selected;
            final android.widget.HorizontalScrollView fhs = hs;
            hs.post(new Runnable() { @Override public void run() { fhs.scrollTo(Math.max(0, sel.getLeft() - dp(40)), 0); } });
        }
    }

    /** App icon styles; tapping one switches the launcher icon. */
    private void iconPicker() {
        LinearLayout row = new LinearLayout(this);
        row.setPadding(dp(8), dp(4), dp(8), dp(4));
        String cur = LauncherIcon.current(this);
        com.fivecord.util.Palette p = com.fivecord.util.Palette.get();
        for (int i = 0; i < LauncherIcon.IDS.length; i++) {
            final String id = LauncherIcon.IDS[i];
            boolean on = id.equals(cur);
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(0, dp(6), 0, dp(6));
            cell.setTag("icon_" + id);
            ImageView iv = new ImageView(this);
            iv.setImageResource(LauncherIcon.ICONS[i]);
            if (on) {
                GradientDrawable ring = new GradientDrawable();
                ring.setShape(GradientDrawable.OVAL);
                ring.setStroke(dp(2), p.accent);
                iv.setBackground(ring);
            }
            iv.setPadding(dp(4), dp(4), dp(4), dp(4));
            cell.addView(iv, new LinearLayout.LayoutParams(dp(56), dp(56)));
            TextView t = new TextView(this);
            t.setText(LauncherIcon.LABELS[i]);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            t.setTextColor(on ? p.accentLight : p.textMuted);
            cell.addView(t);
            cell.setBackground(com.fivecord.util.Palette.drawable(R.drawable.row_bg));
            cell.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (id.equals(LauncherIcon.current(SettingsActivity.this))) return;
                    LauncherIcon.set(SettingsActivity.this, id);
                    Toast.makeText(SettingsActivity.this, "App icon changed", Toast.LENGTH_SHORT).show();
                    recreate();
                }
            });
            row.addView(cell, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        col.addView(row);
    }

    /** Custom theme: base, accent, app bar and background, with a live preview. */
    private void customTheme() {
        getActionBar().setTitle("Custom colors");
        final String base = com.fivecord.util.Palette.customBase(this);
        final int accent = com.fivecord.util.Palette.customAccent(this);
        final int bar = com.fivecord.util.Palette.customBar(this);
        final int bg = com.fivecord.util.Palette.customBg(this);
        boolean active = "custom".equals(com.fivecord.util.Palette.currentId(this));
        FrameLayout box = new FrameLayout(this);
        box.setPadding(dp(16), dp(12), dp(16), dp(4));
        ThemeViews.Preview pv = new ThemeViews.Preview(this, com.fivecord.util.Palette.get(), true);
        pv.setTag("custom_preview");
        box.addView(pv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(200)));
        col.addView(box);
        if (!active) note("Changing any of these switches you to your custom theme.");
        header("COLORS");
        int bi = Math.max(0, java.util.Arrays.asList(com.fivecord.util.Palette.BASES).indexOf(base));
        choice("Base", new String[] { "Dark", "Light", "Black (AMOLED)" }, bi, new Choice() { @Override public void set(int i) {
            com.fivecord.util.Palette.saveCustom(SettingsActivity.this, com.fivecord.util.Palette.BASES[i], accent, bar, bg);
            restartScreens(CUSTOM_THEME);
        }});
        colorRow("Accent", "Buttons, the selected server, links in menus", accent, null, new ThemeViews.Picked() {
            @Override public void picked(int c) {
                com.fivecord.util.Palette.saveCustom(SettingsActivity.this, base, c, bar, bg);
                restartScreens(CUSTOM_THEME);
            }
        });
        colorRow("App bar", bar == 0 ? "Automatic (matches the base)" : "The bar at the top of every screen", bar, "Automatic", new ThemeViews.Picked() {
            @Override public void picked(int c) {
                com.fivecord.util.Palette.saveCustom(SettingsActivity.this, base, accent, c, bg);
                restartScreens(CUSTOM_THEME);
            }
        });
        colorRow("Background", bg == 0 ? "Automatic (matches the base)" : "Chats; lists and bars are shaded from it", bg, "Automatic", new ThemeViews.Picked() {
            @Override public void picked(int c) {
                com.fivecord.util.Palette.saveCustom(SettingsActivity.this, base, accent, bar, c);
                restartScreens(CUSTOM_THEME);
            }
        });
        button(0, "Reset custom colors", null, new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.fivecord.util.Palette.saveCustom(SettingsActivity.this, "dark", 0xFF5865F2, 0, 0);
                restartScreens(CUSTOM_THEME);
            }
        });
    }

    private void colorRow(final String title, String summary, final int color, final String autoLabel, final ThemeViews.Picked p) {
        LinearLayout r = row(0, title, summary);
        r.setTag("color_" + title);
        View sw = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color != 0 ? color : 0);
        g.setStroke(dp(1), com.fivecord.util.Palette.alpha(com.fivecord.util.Palette.get().textMuted, 0x90));
        sw.setBackground(g);
        r.addView(sw, new LinearLayout.LayoutParams(dp(28), dp(28)));
        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { ThemeViews.pick(SettingsActivity.this, title, color, autoLabel, p); }
        });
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
        codecSection();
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

    /** The optional codec pack: download, remove, always use. */
    private void codecSection() {
        header("VIDEO CODECS");
        if (!com.fivecord.codec.Codecs.supported()) {
            row(R.drawable.mi_movie, "Codec pack", "Not available for this phone's processor (needs ARM).");
            return;
        }
        final View r = button(R.drawable.mi_movie, "Codec pack", codecSummary(), null);
        r.setTag("codec_pack");
        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (com.fivecord.codec.Codecs.installed(SettingsActivity.this)) {
                    new AlertDialog.Builder(SettingsActivity.this).setTitle("Codec pack")
                            .setMessage(codecInfo() + "\n\nRemove it? Videos the phone can't play by itself will offer the download again.")
                            .setPositiveButton("Remove", new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface d, int w) {
                                    com.fivecord.codec.Codecs.remove(SettingsActivity.this);
                                    ((TextView) r.findViewWithTag("summary")).setText(codecSummary());
                                }
                            }).setNegativeButton(android.R.string.cancel, null).show();
                    return;
                }
                new AlertDialog.Builder(SettingsActivity.this).setTitle("Download codec pack?")
                        .setMessage("Plays videos this phone can't by itself: " + com.fivecord.codec.Codecs.CODECS + ".\n\n"
                                + MessageExtras.size(com.fivecord.codec.Codecs.PACK_SIZE) + " from the 5Cord download page, checked against this version of 5Cord before it's used. "
                                + "Built from FFmpeg (LGPL 2.1) and dav1d (BSD); the source is in the 5Cord repository.")
                        .setPositiveButton("Download", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) { downloadCodecs((TextView) r.findViewWithTag("summary")); }
                        }).setNegativeButton(android.R.string.cancel, null).show();
            }
        });
        toggle("Always use the codec pack", "Play every video with it, not only ones this phone can't. Smoother on some videos, slower on others.",
                prefs.codecAlways(), new Toggle() { @Override public void set(boolean on) { prefs.setCodecAlways(on); } });
    }

    private String codecSummary() {
        return com.fivecord.codec.Codecs.installed(this)
                ? "Installed · " + MessageExtras.size(com.fivecord.codec.Codecs.installedSize(this)) + " · tap to remove"
                : "Not installed · HEVC, AV1, VP9, MKV and more · " + MessageExtras.size(com.fivecord.codec.Codecs.PACK_SIZE) + " download";
    }

    private String codecInfo() {
        com.fivecord.codec.Codecs.load(this);
        String v = com.fivecord.codec.Codecs.version();
        return "Installed (" + MessageExtras.size(com.fivecord.codec.Codecs.installedSize(this)) + ")"
                + (v != null ? "\n" + v : "") + "\nPlays " + com.fivecord.codec.Codecs.CODECS + ".";
    }

    private void downloadCodecs(final TextView summary) {
        summary.setText("Downloading… 0%");
        new Thread(new Runnable() { @Override public void run() {
            String err = null;
            try {
                com.fivecord.codec.Codecs.download(SettingsActivity.this, new com.fivecord.codec.Codecs.Progress() {
                    int last = -1;
                    @Override public void onProgress(long done, long total) {
                        final int pc = (int) (done * 100 / Math.max(1, total));
                        if (pc == last) return;
                        last = pc;
                        runOnUiThread(new Runnable() { @Override public void run() { summary.setText("Downloading… " + pc + "%"); } });
                    }
                });
                if (!com.fivecord.codec.Codecs.load(SettingsActivity.this)) err = "The codec pack couldn't start: " + com.fivecord.codec.Codecs.loadError();
            } catch (Exception e) {
                err = e.getMessage();
            }
            final String fe = err;
            runOnUiThread(new Runnable() { @Override public void run() {
                summary.setText(codecSummary());
                Toast.makeText(SettingsActivity.this, fe != null ? fe : "Codec pack installed", Toast.LENGTH_LONG).show();
            }});
        }}, "codec-dl").start();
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
        note("5Cord X is the final 5Cord with new features. It keeps working on Android 5 to 11, but new features "
                + "only go into 12Cord, the version for Android 12 and later.");
        if (com.fivecord.update.Get12Cord.newAndroid()) {
            button(R.drawable.mi_new_releases, "Get 12Cord", "The new version for Android 12 and later", new View.OnClickListener() {
                @Override public void onClick(View v) { com.fivecord.update.Get12Cord.show(SettingsActivity.this, false); }
            }).setTag("about_12cord");
        }
        toggle("Check for updates on start", null, prefs.autoUpdateCheck(), new Toggle() {
            @Override public void set(boolean on) { prefs.setAutoUpdateCheck(on); }
        });
        button(R.drawable.mi_refresh, "Check for updates now", "From the 5Cord download page", new View.OnClickListener() {
            @Override public void onClick(View v) { Updater.check(SettingsActivity.this, true); }
        });
        button(R.drawable.mi_new_releases, "What's new", "Everything that changed, version by version", new View.OnClickListener() {
            @Override public void onClick(View v) { DocsActivity.open(SettingsActivity.this, DocsActivity.CHANGELOG); }
        }).setTag("about_changelog");
        com.fivecord.util.Docs.Roadmap rm = com.fivecord.util.Docs.roadmap(com.fivecord.util.Docs.read(this, "ROADMAP.md"));
        button(R.drawable.mi_map, "Roadmap", rm.percent() + "% of Discord done · what's next", new View.OnClickListener() {
            @Override public void onClick(View v) { DocsActivity.open(SettingsActivity.this, DocsActivity.ROADMAP); }
        }).setTag("about_roadmap");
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
        t.setTextColor(com.fivecord.util.Palette.c(R.color.accent_light));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        t.setPadding(dp(16), dp(20), dp(16), dp(6));
        col.addView(t);
    }

    private void note(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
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
        r.setBackground(com.fivecord.util.Palette.drawable(R.drawable.row_bg));
        if (icon != 0) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(Icons.get(this, icon, com.fivecord.util.Palette.c(R.color.text_muted), 24));
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(24), dp(24));
            ip.rightMargin = dp(20);
            r.addView(iv, ip);
        }
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setTag("title");
        t.setText(title);
        t.setTextColor(com.fivecord.util.Palette.c(R.color.text_bright));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        texts.addView(t);
        TextView s = new TextView(this);
        s.setTag("summary");
        s.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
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
        chev.setImageDrawable(Icons.get(this, R.drawable.mi_chevron_right, com.fivecord.util.Palette.c(R.color.text_muted), 24));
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
        tintSwitch(sw);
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
    /** Switches follow the theme's accent (the compiled widget color can't change at runtime). */
    static void tintSwitch(Switch sw) {
        com.fivecord.util.Palette p = com.fivecord.util.Palette.get();
        int[][] states = { { android.R.attr.state_checked }, {} };
        int off = p.light ? 0xFFF1F1F1 : 0xFFB9BBBE;
        android.content.res.ColorStateList thumb = new android.content.res.ColorStateList(states, new int[] { p.accent, off });
        android.content.res.ColorStateList track = new android.content.res.ColorStateList(states,
                new int[] { com.fivecord.util.Palette.alpha(p.accent, 0x80), p.light ? 0x42000000 : 0x4DFFFFFF });
        if (sw.getThumbDrawable() != null) sw.getThumbDrawable().setTintList(thumb);
        if (sw.getTrackDrawable() != null) sw.getTrackDrawable().setTintList(track);
    }

    private void restartScreens(String where) {
        Intent main = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        Intent[] stack = CUSTOM_THEME.equals(where)
                ? new Intent[] { main, new Intent(this, SettingsActivity.class), page(this, APPEARANCE), page(this, CUSTOM_THEME) }
                : new Intent[] { main, new Intent(this, SettingsActivity.class), page(this, where) };
        startActivities(stack);
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        return super.onOptionsItemSelected(item);
    }
}
