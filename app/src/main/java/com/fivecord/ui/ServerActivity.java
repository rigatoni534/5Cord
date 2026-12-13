package com.fivecord.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Channel;
import com.fivecord.model.Guild;
import com.fivecord.model.NotifySettings;
import com.fivecord.model.User;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;
import com.fivecord.util.Icons;
import com.fivecord.util.Palette;
import com.fivecord.util.Snowflake;
import com.fivecord.util.TimeFmt;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The server pages a member uses: notification settings, server info and boosts, events,
 * onboarding questions ("Channels & Roles"), the channel browser, and Discover.
 */
public final class ServerActivity extends PageActivity {
    static final String NOTIFY = "notify", INFO = "info", EVENTS = "events", ONBOARDING = "onboarding",
            BROWSE = "browse", DISCOVER = "discover";

    static Intent page(Context c, String page, String guildId) { return intent(c, ServerActivity.class, page, guildId, null); }

    static void open(Context c, String page, String guildId) { c.startActivity(page(c, page, guildId)); }

    @Override protected void build() {
        if (!DISCOVER.equals(page) && guild == null) { note("This server isn't available."); return; }
        switch (page) {
            case NOTIFY: notifyPage(); break;
            case EVENTS: eventsPage(); break;
            case ONBOARDING: onboardingPage(); break;
            case BROWSE: browsePage(); break;
            case DISCOVER: discoverPage(); break;
            default: infoPage();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        store.addListener(listener);
    }

    @Override protected void onPause() {
        super.onPause();
        store.removeListener(listener);
    }

    /** Mute or settings changed on another device (or by us): redraw the settings pages. */
    private final Store.Listener listener = new Store.Listener() {
        @Override public void onGuildsChanged() {
            if (NOTIFY.equals(page) || BROWSE.equals(page)) rebuild();
        }
    };

    // =========================================================================================
    // notification settings
    // =========================================================================================

    private void notifyPage() {
        title("Notification settings");
        subtitle(guild.name);
        final NotifySettings ns = store.notifySettings(guild.id);
        LinearLayout mute = button(guild.muted ? R.drawable.mi_notifications : R.drawable.mi_notifications_off,
                guild.muted ? "Unmute " + guild.name : "Mute " + guild.name,
                guild.muted ? "You won't get notifications or see unread dots until you unmute" : "Turn off notifications and unread dots for a while",
                new View.OnClickListener() { @Override public void onClick(View v) { Actions.mute(ServerActivity.this, guild.id, null, guild.muted, guild.name); } });
        mute.setTag("notify_mute");

        header("SERVER NOTIFICATION SETTINGS");
        int cur = ns.level == NotifySettings.DEFAULT ? (guild.defaultNotifications == 0 ? 0 : 1) : ns.level;
        radios("notify_level_", new String[]{ "All messages", "Only @mentions", "Nothing" },
                new String[]{ null, "Recommended for big servers", null }, cur, new Choice() {
            @Override public void set(int i) { save(new String[]{ "message_notifications" }, new Object[]{ i }); }
        });
        if (ns.level == NotifySettings.DEFAULT) note("Following the server's default (" + NotifySettings.label(guild.defaultNotifications == 0 ? 0 : 1) + ").");

        header("SUPPRESS");
        toggle("Suppress @everyone and @here", null, ns.suppressEveryone, new Toggle() {
            @Override public void set(boolean on) { save(new String[]{ "suppress_everyone" }, new Object[]{ on }); }
        });
        toggle("Suppress all role @mentions", null, ns.suppressRoles, new Toggle() {
            @Override public void set(boolean on) { save(new String[]{ "suppress_roles" }, new Object[]{ on }); }
        });

        header("ON THIS PHONE");
        toggle("Mobile push notifications", "Turn off to keep this server's messages off your lock screen (badges still count them).",
                ns.mobilePush, new Toggle() {
            @Override public void set(boolean on) { save(new String[]{ "mobile_push" }, new Object[]{ on }); }
        });
        toggle("Hide muted channels", "Muted channels drop out of the channel list.", ns.hideMutedChannels, new Toggle() {
            @Override public void set(boolean on) { save(new String[]{ "hide_muted_channels" }, new Object[]{ on }); }
        });

        header("CHANNEL OVERRIDES");
        int n = 0;
        for (Channel c : store.channelRows(guild)) {
            Integer lv = ns.channelLevels.get(c.id);
            boolean muted = c.muted;
            if ((lv == null || lv == NotifySettings.DEFAULT) && !muted) continue;
            n++;
            final Channel fc = c;
            String what = (lv != null && lv != NotifySettings.DEFAULT ? NotifySettings.label(lv) : "Server default") + (muted ? " · muted" : "");
            button(c.type == Channel.GUILD_CATEGORY ? R.drawable.mi_folder : R.drawable.mi_tag, channelName(c), what,
                    new View.OnClickListener() { @Override public void onClick(View v) { channelNotify(ServerActivity.this, fc); } })
                    .setTag("override_" + c.id);
        }
        if (n == 0) note("No channel has its own settings. Add one to get more (or fewer) notifications from it.");
        button(R.drawable.mi_add, "Add a channel or category", null, new View.OnClickListener() {
            @Override public void onClick(View v) { pickChannel(); }
        }).setTag("override_add");
    }

    private static String channelName(Channel c) {
        return c.type == Channel.GUILD_CATEGORY ? (c.name != null ? c.name.toUpperCase() : "Category") : "#" + c.name;
    }

    private void pickChannel() {
        final List<Channel> rows = store.channelRows(guild);
        List<String> names = new ArrayList<>();
        for (Channel c : rows) names.add(c.type == Channel.GUILD_CATEGORY ? channelName(c) : "    #" + c.name);
        PageActivity.track(new AlertDialog.Builder(this).setTitle("Pick a channel or category")
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int i) { channelNotify(ServerActivity.this, rows.get(i)); }
                }).show());
    }

    /** One server setting (or several) in a single PATCH; the reply is the whole new settings object. */
    private void save(String[] keys, Object[] values) {
        try {
            JSONObject body = new JSONObject();
            for (int i = 0; i < keys.length; i++) body.put(keys[i], values[i]);
            patchSettings(this, guild.id, body);
        } catch (Exception ignored) {}
    }

    static void patchSettings(final Activity act, final String guildId, JSONObject body) {
        App.get(act).api.patch("/users/@me/guilds/" + guildId + "/settings", body, new Api.Callback() {
            @Override public void onResult(String r) {
                try {
                    NotifySettings s = NotifySettings.parse(new JSONObject(r));
                    if (s.guildId == null) s.guildId = guildId;
                    App.get(act).store.setNotifySettings(s);
                } catch (Exception ignored) {}
            }
            @Override public void onError(ApiException e) { android.widget.Toast.makeText(act, Moderation.message(e), android.widget.Toast.LENGTH_LONG).show(); }
        });
    }

    /** A channel's own notification level ("Use server default" clears it). From the channel menu too. */
    static void channelNotify(final Activity act, final Channel c) {
        final Store store = App.get(act).store;
        NotifySettings ns = store.notifySettings(c.guildId);
        Integer own = ns.channelLevels.get(c.id);
        Guild g = store.guild(c.guildId);
        int def = ns.effective(null, c.type == Channel.GUILD_CATEGORY ? null : c.parentId, g != null ? g.defaultNotifications : 1);
        String inherit = (c.parentId != null && c.type != Channel.GUILD_CATEGORY ? "Use category default" : "Use server default")
                + " (" + NotifySettings.label(def) + ")";
        final String[] opts = { inherit, "All messages", "Only @mentions", "Nothing", c.muted ? "Unmute" : "Mute…" };
        int sel = own == null || own == NotifySettings.DEFAULT ? 0 : own + 1;
        PageActivity.track(new AlertDialog.Builder(act).setTitle((c.type == Channel.GUILD_CATEGORY ? "" : "#") + c.name)
                .setSingleChoiceItems(opts, sel, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int i) {
                        d.dismiss();
                        if (i == 4) { Actions.mute(act, c.guildId, c.id, c.muted, "#" + c.name); return; }
                        try {
                            JSONObject ov = new JSONObject().put("message_notifications", i == 0 ? NotifySettings.DEFAULT : i - 1);
                            patchSettings(act, c.guildId, new JSONObject().put("channel_overrides", new JSONObject().put(c.id, ov)));
                        } catch (Exception ignored) {}
                    }
                }).show());
    }

    // =========================================================================================
    // server info and boosts
    // =========================================================================================

    static final int[] BOOSTS_FOR = { 0, 2, 7, 14 };

    private void infoPage() {
        title(guild.name);
        subtitle(null);
        // banner or icon, name, counts
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setGravity(Gravity.CENTER_HORIZONTAL);
        top.setPadding(dp(16), dp(16), dp(16), dp(8));
        if (guild.banner != null) {
            ImageView b = new ImageView(this);
            b.setScaleType(ImageView.ScaleType.CENTER_CROP);
            int w = getResources().getDisplayMetrics().widthPixels - dp(32);
            top.addView(b, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, w * 9 / 16 / 2));
            app.images.load(b, guild.bannerUrl(480), w, w * 9 / 32, false);
        }
        ImageView icon = new ImageView(this);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(72), dp(72));
        ilp.topMargin = dp(8);
        top.addView(icon, ilp);
        if (guild.iconUrl(128) != null) app.images.load(icon, guild.iconUrl(128), dp(72), dp(72), true);
        else icon.setImageDrawable(com.fivecord.util.Dot.drawable(this, Palette.get().accent, 72));
        TextView name = new TextView(this);
        name.setText(guild.name);
        name.setTextColor(Palette.c(R.color.text_bright));
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, dp(8), 0, 0);
        top.addView(name);
        TextView counts = new TextView(this);
        counts.setTag("info_counts");
        counts.setTextColor(Palette.c(R.color.text_muted));
        counts.setGravity(Gravity.CENTER);
        String since = TimeFmt.full(this, Snowflake.time(guild.id));
        counts.setText((guild.memberCount > 0 ? guild.memberCount + " members · " : "") + "Created " + since);
        top.addView(counts);
        col.addView(top);
        if (guild.description != null) note(guild.description);
        List<String> badges = new ArrayList<>();
        if (guild.hasFeature("VERIFIED")) badges.add("Verified");
        if (guild.hasFeature("PARTNERED")) badges.add("Discord Partner");
        if (guild.hasFeature("COMMUNITY")) badges.add("Community server");
        if (guild.hasFeature("DISCOVERABLE")) badges.add("In Discover");
        if (guild.vanityCode != null) badges.add("discord.gg/" + guild.vanityCode);
        if (!badges.isEmpty()) note(TextUtils.join(" · ", badges));

        // boosts
        header("SERVER BOOSTS");
        int tier = Math.max(0, Math.min(3, guild.premiumTier));
        LinearLayout boost = row(R.drawable.mi_rocket_launch, 0xFFFF73FA,
                tier == 0 ? "No boost level yet" : "Level " + tier,
                guild.boostCount + (guild.boostCount == 1 ? " boost" : " boosts")
                        + (tier < 3 ? " · " + Math.max(0, BOOSTS_FOR[tier + 1] - guild.boostCount) + " more for level " + (tier + 1) : " · highest level"));
        boost.setTag("info_boost");
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(14);
        bar.setProgress(Math.min(14, guild.boostCount));
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFFFF73FA));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        blp.setMargins(dp(16), 0, dp(16), dp(4));
        col.addView(bar, blp);
        note("Level 1 at 2 boosts · level 2 at 7 · level 3 at 14.");
        header(tier == 0 ? "PERKS (UNLOCKED AT LEVEL 1)" : "PERKS AT LEVEL " + tier);
        for (String p : perks(Math.max(1, tier))) row(R.drawable.mi_check, tier == 0 ? Palette.c(R.color.text_muted) : Palette.get().success, p, null);
        note("Boosting is a Nitro purchase, so 12Cord only shows boosts; boost from Discord's app.");

        header("MORE");
        link(R.drawable.mi_event, "Events", "What's coming up, and mark yourself interested", page(this, EVENTS, guild.id)).setTag("info_events");
        if (guild.hasFeature("GUILD_ONBOARDING") || guild.hasFeature("COMMUNITY"))
            link(R.drawable.mi_checklist, "Channels & Roles", "Answer the server's questions to pick roles and channels", page(this, ONBOARDING, guild.id)).setTag("info_onboarding");
        link(R.drawable.mi_list, "Browse channels", "Follow or hide channels", page(this, BROWSE, guild.id)).setTag("info_browse");
        link(R.drawable.mi_notifications, "Notification settings", null, page(this, NOTIFY, guild.id)).setTag("info_notify");
        if (AdminActivity.canAdmin(store, guild))
            link(R.drawable.mi_admin_panel_settings, "Server settings", "Overview, channels, roles, bans, audit log",
                    AdminActivity.page(this, AdminActivity.HOME, guild.id, null)).setTag("info_admin");
    }

    static List<String> perks(int tier) {
        List<String> l = new ArrayList<>();
        int[] emoji = { 50, 100, 150, 250 }, stickers = { 5, 15, 30, 60 };
        String[] audio = { "96", "128", "256", "384" };
        String[] upload = { "10 MB", "10 MB", "50 MB", "100 MB" };
        l.add(emoji[tier] + " emoji slots");
        l.add(stickers[tier] + " sticker slots");
        l.add(audio[tier] + " kbps voice quality");
        if (tier >= 2) l.add(upload[tier] + " uploads for everyone");
        l.add("Animated server icon");
        l.add("Custom invite background");
        if (tier >= 2) { l.add("Server banner"); l.add("Role icons"); l.add("1080p 60 fps Go Live"); }
        if (tier >= 3) { l.add("Custom invite link (vanity URL)"); l.add("Animated server banner"); }
        if (tier == 1) l.add("720p 60 fps Go Live");
        return l;
    }

    // =========================================================================================
    // events
    // =========================================================================================

    private void eventsPage() {
        title("Events");
        subtitle(guild.name);
        final TextView wait = loading();
        final Set<String> mine = new HashSet<>();
        // which ones I'm interested in, then the events themselves
        app.api.get("/users/@me/scheduled-events?guild_ids=" + guild.id, new Api.Callback() {
            @Override public void onResult(String b) {
                try {
                    JSONArray a = new JSONArray(b);
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject o = a.optJSONObject(i);
                        if (o != null && o.optInt("response", 1) == 1) mine.add(o.optString("guild_scheduled_event_id"));
                    }
                } catch (Exception ignored) {}
                loadEvents(wait, mine);
            }
            @Override public void onError(ApiException e) { loadEvents(wait, mine); }
        });
    }

    private void loadEvents(final TextView wait, final Set<String> mine) {
        app.api.get("/guilds/" + guild.id + "/scheduled-events?with_user_count=true", cb(null, new Got() {
            @Override public void got(String body) {
                col.removeView(wait);
                try {
                    JSONArray a = new JSONArray(body);
                    List<JSONObject> l = new ArrayList<>();
                    for (int i = 0; i < a.length(); i++) l.add(a.getJSONObject(i));
                    java.util.Collections.sort(l, new java.util.Comparator<JSONObject>() {
                        @Override public int compare(JSONObject x, JSONObject y) {
                            int s = (y.optInt("status") == 2 ? 1 : 0) - (x.optInt("status") == 2 ? 1 : 0);   // live first
                            if (s != 0) return s;
                            return Long.compare(TimeFmt.parseIso(x.optString("scheduled_start_time")), TimeFmt.parseIso(y.optString("scheduled_start_time")));
                        }
                    });
                    if (l.isEmpty()) note("No upcoming events. Events people schedule in this server show up here.").setTag("events_empty");
                    for (JSONObject e : l) eventCard(e, mine);
                } catch (Exception ex) { note("Couldn't read the events."); }
            }
        }));
    }

    private void eventCard(final JSONObject e, final Set<String> mine) {
        final String id = e.optString("id");
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setTag("event_" + id);
        card.setBackground(Palette.drawable(R.drawable.embed_bg));
        card.setPadding(dp(12), dp(10), dp(12), dp(12));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.setMargins(dp(12), dp(8), dp(12), dp(4));
        col.addView(card, clp);
        String image = User.str(e, "image");
        if (image != null) {
            ImageView cover = new ImageView(this);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            int w = getResources().getDisplayMetrics().widthPixels - dp(48);
            card.addView(cover, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, w * 2 / 5));
            app.images.load(cover, "https://cdn.discordapp.com/guild-events/" + id + "/" + image + ".png?size=512", w, w * 2 / 5, false);
        }
        int status = e.optInt("status", 1);
        long start = TimeFmt.parseIso(e.optString("scheduled_start_time"));
        TextView when = small(status == 2 ? "LIVE NOW" : TimeFmt.full(this, start), status == 2 ? Palette.get().success : Palette.get().accent);
        when.setTypeface(Typeface.DEFAULT_BOLD);
        Icons.left(when, status == 2 ? R.drawable.mi_fiber_manual_record : R.drawable.mi_event, status == 2 ? Palette.get().success : Palette.get().accent, 16);
        when.setCompoundDrawablePadding(dp(6));
        card.addView(when);
        TextView name = new TextView(this);
        name.setText(e.optString("name"));
        name.setTextColor(Palette.c(R.color.text_bright));
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setPadding(0, dp(4), 0, dp(2));
        card.addView(name);
        String desc = User.str(e, "description");
        if (desc != null) card.addView(small(desc, Palette.c(R.color.text)));
        // where
        String where = null;
        int type = e.optInt("entity_type", 2);
        final String cid = User.str(e, "channel_id");
        if (type == 3) {
            JSONObject md = e.optJSONObject("entity_metadata");
            where = md != null ? User.str(md, "location") : null;
        } else if (cid != null) {
            Channel c = store.channel(cid);
            where = c != null ? (type == 1 ? "Stage: " : "Voice: ") + c.name : null;
        }
        if (where != null) {
            TextView w = small(where, Palette.c(R.color.text_muted));
            Icons.left(w, type == 3 ? R.drawable.mi_location_on : R.drawable.mi_volume_up, Palette.c(R.color.text_muted), 16);
            w.setCompoundDrawablePadding(dp(6));
            w.setPadding(0, dp(6), 0, 0);
            card.addView(w);
        }
        final int count = e.optInt("user_count", -1);
        final boolean[] interested = { mine.contains(id) };
        final TextView people = small(count >= 0 ? interested(count) : "", Palette.c(R.color.text_muted));
        people.setPadding(0, dp(4), 0, 0);
        Icons.left(people, R.drawable.mi_people, Palette.c(R.color.text_muted), 16);
        people.setCompoundDrawablePadding(dp(6));
        if (count >= 0) card.addView(people);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setPadding(0, dp(10), 0, 0);
        card.addView(buttons);
        final TextView rsvp = pill(interested[0] ? "Interested" : "Mark interested", interested[0]);
        rsvp.setTag("event_rsvp_" + id);
        buttons.addView(rsvp);
        final int[] n = { count };
        rsvp.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final boolean now = !interested[0];
                String path = "/guilds/" + guild.id + "/scheduled-events/" + id + "/users/@me";
                Api.Callback c = cb(null, new Got() {
                    @Override public void got(String b) {
                        interested[0] = now;
                        if (now) mine.add(id); else mine.remove(id);
                        if (n[0] >= 0) { n[0] += now ? 1 : -1; people.setText(interested(n[0])); }
                        stylePill(rsvp, now ? "Interested" : "Mark interested", now);
                        toast(now ? "You'll be reminded when it starts" : "Not interested any more");
                    }
                });
                if (now) app.api.put(path, null, c); else app.api.delete(path, c);
            }
        });
        if (status == 2 && cid != null && store.channel(cid) != null && store.channel(cid).isVoice()) {
            TextView join = pill("Join", true);
            join.setTag("event_join_" + id);
            LinearLayout.LayoutParams jl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            jl.leftMargin = dp(8);
            buttons.addView(join, jl);
            join.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { VoiceSheet.show(ServerActivity.this, store.channel(cid)); }
            });
        }
    }

    private static String interested(int n) { return n + (n == 1 ? " person interested" : " people interested"); }

    private TextView small(CharSequence s, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        return t;
    }

    TextView pill(String text, boolean filled) {
        TextView t = new TextView(this);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(36));
        t.setPadding(dp(16), 0, dp(16), 0);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        stylePill(t, text, filled);
        return t;
    }

    void stylePill(TextView t, String text, boolean filled) {
        t.setText(text);
        Palette p = Palette.get();
        android.graphics.drawable.GradientDrawable g = Palette.round(filled ? p.accent : 0, dp(4));
        if (!filled) g.setStroke(dp(1), p.textMuted);
        t.setBackground(g);
        t.setTextColor(filled ? p.onAccent : p.textBright);
    }

    // =========================================================================================
    // onboarding ("Channels & Roles")
    // =========================================================================================

    private void onboardingPage() {
        title("Channels & Roles");
        subtitle(guild.name);
        final TextView wait = loading();
        app.api.get("/guilds/" + guild.id + "/onboarding", cb(null, new Got() {
            @Override public void got(String body) {
                col.removeView(wait);
                try { onboarding(new JSONObject(body)); } catch (Exception e) { note("Couldn't read this server's questions."); }
            }
        }));
    }

    private void onboarding(JSONObject o) throws Exception {
        JSONArray prompts = o.optJSONArray("prompts");
        if (prompts == null || prompts.length() == 0) {
            note("This server has no questions. Use Browse channels to pick what you see.").setTag("onboarding_empty");
            return;
        }
        final Set<String> picked = new HashSet<>();
        final boolean answeredBefore = o.optJSONArray("responses") != null && o.optJSONArray("responses").length() > 0;
        JSONArray resp = o.optJSONArray("responses");
        for (int i = 0; resp != null && i < resp.length(); i++) picked.add(resp.optString(i));
        note("Answer these to get the roles and channels that fit you. You can change your answers any time.");
        final Map<String, List<String>> optionsOf = new HashMap<>();
        final List<String> promptIds = new ArrayList<>();
        for (int i = 0; i < prompts.length(); i++) {
            JSONObject p = prompts.getJSONObject(i);
            final String pid = p.optString("id");
            promptIds.add(pid);
            final boolean single = p.optBoolean("single_select", false);
            header(p.optString("title").toUpperCase() + (p.optBoolean("required") ? " *" : ""));
            if (single) note("Pick one");
            JSONArray opts = p.optJSONArray("options");
            final List<String> ids = new ArrayList<>();
            optionsOf.put(pid, ids);
            final List<LinearLayout> rows = new ArrayList<>();
            for (int j = 0; opts != null && j < opts.length(); j++) {
                JSONObject op = opts.getJSONObject(j);
                final String oid = op.optString("id");
                ids.add(oid);
                JSONObject em = op.optJSONObject("emoji");
                String emoji = em != null && User.str(em, "id") == null ? User.str(em, "name") : null;
                String label = (emoji != null ? emoji + "  " : "") + op.optString("title");
                final LinearLayout r = row(picked.contains(oid) ? R.drawable.mi_check_circle : R.drawable.mi_radio_button_unchecked,
                        picked.contains(oid) ? Palette.get().accent : 0, label, User.str(op, "description"));
                r.setTag("option_" + oid);
                rows.add(r);
                r.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        boolean on = !picked.contains(oid);
                        if (single) picked.removeAll(ids);
                        if (on) picked.add(oid); else picked.remove(oid);
                        for (int k = 0; k < rows.size(); k++) {
                            boolean sel = picked.contains(ids.get(k));
                            ((ImageView) rows.get(k).findViewWithTag("icon")).setImageDrawable(Icons.get(ServerActivity.this,
                                    sel ? R.drawable.mi_check_circle : R.drawable.mi_radio_button_unchecked,
                                    sel ? Palette.get().accent : Palette.c(R.color.text_muted), 24));
                        }
                    }
                });
            }
        }
        LinearLayout save = button(R.drawable.mi_check, "Save my answers", null, new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    long now = System.currentTimeMillis();
                    JSONObject seenP = new JSONObject(), seenR = new JSONObject();
                    for (String pid : promptIds) {
                        seenP.put(pid, now);
                        for (String oid : optionsOf.get(pid)) seenR.put(oid, now);
                    }
                    JSONArray r = new JSONArray();
                    for (String id : picked) r.put(id);
                    JSONObject body = new JSONObject().put("onboarding_responses", r)
                            .put("onboarding_prompts_seen", seenP).put("onboarding_responses_seen", seenR);
                    // POST the first answers, PUT to change them
                    app.api.enqueue(answeredBefore ? "PUT" : "POST", "/guilds/" + guild.id + "/onboarding-responses", body,
                            cb("Saved. Your roles and channels are updated.", new Got() { @Override public void got(String b) { finish(); } }));
                } catch (Exception ignored) {}
            }
        });
        save.setTag("onboarding_save");
        ((TextView) save.findViewWithTag("title")).setTextColor(Palette.get().accent);
    }

    // =========================================================================================
    // channel browser
    // =========================================================================================

    static final int OPT_IN_CHANNELS_OFF = 1 << 13, OPT_IN_CHANNELS_ON = 1 << 14, OPT_IN_ENABLED = 1 << 12;

    /** The server shows only the channels I follow (opt-in channels on). */
    static boolean optInOn(NotifySettings ns) { return (ns.flags & OPT_IN_CHANNELS_ON) != 0 && (ns.flags & OPT_IN_CHANNELS_OFF) == 0; }

    static boolean following(NotifySettings ns, Channel c) {
        Integer f = ns.channelFlags.get(c.id);
        return f != null && (f & OPT_IN_ENABLED) != 0;
    }

    private void browsePage() {
        title("Browse channels");
        subtitle(guild.name);
        final NotifySettings ns = store.notifySettings(guild.id);
        final boolean optIn = optInOn(ns);
        toggle("Show all channels", "Off: only the channels you follow (and ones you're mentioned in) are in the list.", !optIn, new Toggle() {
            @Override public void set(boolean all) {
                int f = ns.flags & ~(OPT_IN_CHANNELS_ON | OPT_IN_CHANNELS_OFF);
                f |= all ? OPT_IN_CHANNELS_OFF : OPT_IN_CHANNELS_ON;
                try { patchSettings(ServerActivity.this, guild.id, new JSONObject().put("flags", f)); } catch (Exception ignored) {}
            }
        });
        for (final Channel c : store.channelRows(guild)) {
            if (c.isThread()) continue;
            if (c.type == Channel.GUILD_CATEGORY) { header(c.name != null ? c.name.toUpperCase() : ""); continue; }
            boolean on = following(ns, c);
            final LinearLayout r = row(c.isVoice() ? R.drawable.mi_volume_up : c.isForum() ? R.drawable.mi_forum : R.drawable.mi_tag,
                    c.name, c.topic);
            r.setTag("browse_" + c.id);
            final android.widget.CheckBox box = new android.widget.CheckBox(this);
            box.setChecked(on || !optIn);
            box.setEnabled(optIn);
            box.setTag("browse_check_" + c.id);
            r.addView(box);
            if (!optIn) continue;
            r.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    boolean now = !following(ns, c);
                    Integer cur = ns.channelFlags.get(c.id);
                    int f = (cur != null ? cur : 0) & ~OPT_IN_ENABLED;
                    if (now) f |= OPT_IN_ENABLED;
                    box.setChecked(now);
                    try {
                        patchSettings(ServerActivity.this, guild.id, new JSONObject().put("channel_overrides",
                                new JSONObject().put(c.id, new JSONObject().put("flags", f))));
                    } catch (Exception ignored) {}
                }
            });
        }
        if (optIn) note("Tick a channel to add it to your list; untick to hide it. The server's own picks come from Channels & Roles.");
    }

    // =========================================================================================
    // Discover
    // =========================================================================================

    private int discoverOffset;
    private String discoverQuery;
    private LinearLayout results;
    private TextView more;

    private void discoverPage() {
        title("Discover");
        subtitle("Find a community to join");
        final EditText q = new EditText(this);
        q.setTag("discover_search");
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        q.setHint("Explore communities");
        q.setSingleLine(true);
        q.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        q.setTextColor(Palette.c(R.color.text_bright));
        q.setHintTextColor(Palette.c(R.color.text_muted));
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qlp.setMargins(dp(12), dp(8), dp(12), 0);
        col.addView(q, qlp);
        q.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int a, android.view.KeyEvent e) {
                search(q.getText().toString().trim());
                return true;
            }
        });
        header("FEATURED COMMUNITIES").setTag("discover_header");
        results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        col.addView(results);
        more = note("");
        more.setTag("discover_more");
        more.setGravity(Gravity.CENTER);
        more.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { loadDiscover(false); } });
        search("");
    }

    private void search(String query) {
        discoverQuery = query;
        discoverOffset = 0;
        TextView h = (TextView) col.findViewWithTag("discover_header");
        if (h != null) h.setText(query.isEmpty() ? "FEATURED COMMUNITIES" : "RESULTS FOR “" + query.toUpperCase() + "”");
        loadDiscover(true);
    }

    private void loadDiscover(final boolean fresh) {
        if (fresh) results.removeAllViews();
        more.setText("Loading…");
        more.setClickable(false);
        String path = discoverQuery.isEmpty()
                ? "/discoverable-guilds?limit=24&offset=" + discoverOffset
                : "/discoverable-guilds/search?query=" + android.net.Uri.encode(discoverQuery) + "&limit=24&offset=" + discoverOffset;
        app.api.get(path, new Api.Callback() {
            @Override public void onResult(String body) {
                try {
                    JSONObject o = new JSONObject(body);
                    JSONArray a = o.optJSONArray("guilds");
                    int total = o.optInt("total", 0);
                    for (int i = 0; a != null && i < a.length(); i++) results.addView(discoverRow(a.getJSONObject(i)));
                    discoverOffset += a != null ? a.length() : 0;
                    boolean any = discoverOffset > 0;
                    more.setText(!any ? "Nothing found." : discoverOffset < total ? "Show more" : "That's everything.");
                    more.setClickable(any && discoverOffset < total);
                    more.setTextColor(any && discoverOffset < total ? Palette.get().accent : Palette.c(R.color.text_muted));
                } catch (Exception e) { more.setText("Couldn't read the results."); }
            }
            @Override public void onError(ApiException e) { more.setText("Couldn't load Discover: " + Moderation.message(e)); }
        });
    }

    private View discoverRow(final JSONObject g) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(16), dp(10), dp(16), dp(10));
        r.setBackground(Palette.drawable(R.drawable.row_bg));
        final String id = g.optString("id");
        r.setTag("discover_" + id);
        ImageView icon = new ImageView(this);
        String ic = User.str(g, "icon");
        if (ic != null) app.images.load(icon, "https://cdn.discordapp.com/icons/" + id + "/" + ic + ".png?size=96", dp(48), dp(48), true);
        else icon.setImageDrawable(com.fivecord.util.Dot.drawable(this, Palette.get().accent, 48));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(48), dp(48));
        ilp.rightMargin = dp(14);
        r.addView(icon, ilp);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView n = new TextView(this);
        n.setText(g.optString("name"));
        n.setTextColor(Palette.c(R.color.text_bright));
        n.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        n.setTypeface(Typeface.DEFAULT_BOLD);
        if (g.optJSONArray("features") != null && g.optJSONArray("features").toString().contains("\"VERIFIED\""))
            Icons.right(n, R.drawable.mi_check_circle, Palette.get().success, 16);
        texts.addView(n);
        String d = User.str(g, "description");
        if (d != null) {
            TextView dv = small(d, Palette.c(R.color.text));
            dv.setMaxLines(2);
            dv.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(dv);
        }
        texts.addView(small(counts(g), Palette.c(R.color.text_muted)));
        r.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        r.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { discoverDetail(g); } });
        return r;
    }

    static String counts(JSONObject g) {
        int on = g.optInt("approximate_presence_count", -1), all = g.optInt("approximate_member_count", -1);
        return (on >= 0 ? String.format(java.util.Locale.US, "%,d online", on) + " · " : "")
                + (all >= 0 ? String.format(java.util.Locale.US, "%,d members", all) : "");
    }

    private void discoverDetail(final JSONObject g) {
        final String id = g.optString("id");
        final boolean member = store.guild(id) != null;
        String d = User.str(g, "description");
        PageActivity.track(new AlertDialog.Builder(this).setTitle(g.optString("name"))
                .setMessage((d != null ? d + "\n\n" : "") + counts(g))
                .setNegativeButton("Close", null)
                .setPositiveButton(member ? "Open" : "Join", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dlg, int w) {
                        if (member) { openGuild(id); return; }
                        joinDiscoverable(id, g.optString("name"));
                    }
                }).show());
    }

    /** Join a server from Discover (no invite): the same request Discord's apps send. */
    private void joinDiscoverable(final String id, final String name) {
        app.api.put("/guilds/" + id + "/members/@me?lurker=false", new JSONObject(), new Api.Callback() {
            @Override public void onResult(String body) {
                toast("Joined " + name);
                openGuild(id);
            }
            @Override public void onError(ApiException e) {
                String msg = e.body != null && e.body.contains("captcha")
                        ? "Discord wants a captcha to join this server, which 12Cord can't show. Join with an invite link instead."
                        : Moderation.message(e);
                android.widget.Toast.makeText(ServerActivity.this, msg, android.widget.Toast.LENGTH_LONG).show();
            }
        });
    }

    private void openGuild(String id) {
        startActivity(new Intent(this, MainActivity.class).putExtra(MainActivity.EXTRA_GUILD, id)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }
}
