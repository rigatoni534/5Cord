package com.fivecord.ui;

import com.fivecord.ui.kit.M3Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Channel;
import com.fivecord.model.Guild;
import com.fivecord.model.Role;
import com.fivecord.model.User;
import com.fivecord.util.Palette;
import com.fivecord.util.Perms;
import com.fivecord.util.Snowflake;
import com.fivecord.util.TimeFmt;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Server settings for the people who run a server: overview, channels, roles, bans and the
 * audit log. Each section only appears with the permission it needs, and every change is one
 * request the person makes (with an optional audit-log reason where Discord takes one).
 */
public final class AdminActivity extends PageActivity {
    static final String HOME = "home", OVERVIEW = "overview", CHANNELS = "channels", CHANNEL = "channel",
            ROLES = "roles", ROLE = "role", BANS = "bans", AUDIT = "audit";

    static Intent page(Context c, String page, String guildId, String id) { return intent(c, AdminActivity.class, page, guildId, id); }

    static boolean can(Store store, Guild g, long perm) {
        // guildPerms says -1 both for "unknown" and for owners/admins (Perms.ALL), so tell them apart here
        if (store.me == null || g.myRoles == null && !store.me.id.equals(g.ownerId)) return false;
        return Perms.has(store.guildPerms(g), perm);
    }

    /** Any part of server settings is open to me. */
    static boolean canAdmin(Store store, Guild g) {
        return g != null && (can(store, g, Perms.MANAGE_GUILD) || can(store, g, Perms.MANAGE_CHANNELS) || can(store, g, Perms.MANAGE_ROLES)
                || can(store, g, Perms.BAN_MEMBERS) || can(store, g, Perms.VIEW_AUDIT_LOG));
    }

    @Override protected void build() {
        if (guild == null) { note("This server isn't available."); return; }
        subtitle(guild.name);
        switch (page) {
            case OVERVIEW: overview(); break;
            case CHANNELS: channels(); break;
            case CHANNEL: channel(); break;
            case ROLES: roles(); break;
            case ROLE: role(); break;
            case BANS: bans(); break;
            case AUDIT: audit(); break;
            default: home();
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

    /** GUILD_UPDATE, channel and role events: show the new state. */
    private final Store.Listener listener = new Store.Listener() {
        @Override public void onGuildsChanged() { if (OVERVIEW.equals(page) || ROLES.equals(page) || ROLE.equals(page)) rebuild(); }
        @Override public void onChannelsChanged(String gid) {
            if (guild.id.equals(gid) && (CHANNELS.equals(page) || CHANNEL.equals(page) || ROLES.equals(page) || ROLE.equals(page))) rebuild();
        }
    };

    private void home() {
        title("Server settings");
        boolean any = false;
        if (can(store, guild, Perms.MANAGE_GUILD)) { any = true;
            link(R.drawable.mi_info, "Overview", "Name, description, default notifications, safety", page(this, OVERVIEW, guild.id, null)).setTag("admin_overview"); }
        if (can(store, guild, Perms.MANAGE_CHANNELS)) { any = true;
            link(R.drawable.mi_tag, "Channels", "Create, rename, slowmode, delete", page(this, CHANNELS, guild.id, null)).setTag("admin_channels"); }
        if (can(store, guild, Perms.MANAGE_ROLES)) { any = true;
            link(R.drawable.mi_shield, "Roles", "Create roles, colours, permissions", page(this, ROLES, guild.id, null)).setTag("admin_roles"); }
        if (can(store, guild, Perms.BAN_MEMBERS)) { any = true;
            link(R.drawable.mi_gavel, "Bans", "See and lift bans", page(this, BANS, guild.id, null)).setTag("admin_bans"); }
        if (can(store, guild, Perms.VIEW_AUDIT_LOG)) { any = true;
            link(R.drawable.mi_receipt_long, "Audit log", "Who changed what, and why", page(this, AUDIT, guild.id, null)).setTag("admin_audit"); }
        if (!any) note("You don't have permission to change anything in this server.");
        else note("To time out, kick or ban someone, open their profile in this server and tap ⋮.");
    }

    // ---- overview ---------------------------------------------------------------------------

    private void overview() {
        title("Overview");
        button(R.drawable.mi_edit, "Server name", guild.name, new View.OnClickListener() {
            @Override public void onClick(View v) {
                prompt("Server name", null, guild.name, "Server name", false, new Text() {
                    @Override public void got(String s) { if (!s.isEmpty()) patchGuild("name", s); }
                });
            }
        }).setTag("overview_name");
        button(R.drawable.mi_sticky_note_2, "Description", guild.description != null ? guild.description : "None", new View.OnClickListener() {
            @Override public void onClick(View v) {
                prompt("Description", "Shown in Discover and on invites.", guild.description, "What's this server about?", true, new Text() {
                    @Override public void got(String s) { patchGuild("description", s.isEmpty() ? JSONObject.NULL : s); }
                });
            }
        }).setTag("overview_description");
        header("NOTIFICATIONS");
        choice("Default notification settings", new String[]{ "All messages", "Only @mentions" }, guild.defaultNotifications == 0 ? 0 : 1, new Choice() {
            @Override public void set(int i) { patchGuild("default_message_notifications", i); }
        });
        final List<Channel> texts = new ArrayList<>();
        for (Channel c : store.channelRows(guild)) if (c.isText()) texts.add(c);
        String[] names = new String[texts.size() + 1];
        names[0] = "No system messages";
        int cur = 0;
        for (int i = 0; i < texts.size(); i++) { names[i + 1] = "#" + texts.get(i).name; if (texts.get(i).id.equals(guild.systemChannelId)) cur = i + 1; }
        choice("System messages channel", names, cur, new Choice() {
            @Override public void set(int i) { patchGuild("system_channel_id", i == 0 ? JSONObject.NULL : texts.get(i - 1).id); }
        });
        header("SAFETY");
        choice("Verification level", new String[]{ "None", "Low: verified email", "Medium: on Discord 5+ minutes",
                "High: member 10+ minutes", "Highest: verified phone" }, guild.verificationLevel, new Choice() {
            @Override public void set(int i) { patchGuild("verification_level", i); }
        });
        choice("Explicit media filter", new String[]{ "Don't scan", "Scan from members without roles", "Scan from everyone" },
                guild.explicitFilter, new Choice() {
            @Override public void set(int i) { patchGuild("explicit_content_filter", i); }
        });
    }

    private void patchGuild(String key, Object value) {
        try {
            app.api.enqueue("PATCH", "/guilds/" + guild.id, new JSONObject().put(key, value), null, cb("Saved", null));
        } catch (Exception ignored) {}
    }

    // ---- channels ---------------------------------------------------------------------------

    private void channels() {
        title("Channels");
        button(R.drawable.mi_add, "Create channel", null, new View.OnClickListener() {
            @Override public void onClick(View v) { createChannel(null); }
        }).setTag("channels_create");
        for (final Channel c : allChannels()) {
            if (c.type == Channel.GUILD_CATEGORY) {
                LinearLayout h = button(R.drawable.mi_folder, c.name != null ? c.name.toUpperCase() : "", "Category · tap to edit", new View.OnClickListener() {
                    @Override public void onClick(View v) { startActivity(page(AdminActivity.this, CHANNEL, guild.id, c.id)); }
                });
                h.setTag("channel_" + c.id);
                continue;
            }
            String what = c.isVoice() ? "Voice" : c.isForum() ? "Forum" : c.type == Channel.GUILD_ANNOUNCEMENT ? "Announcements" : "Text";
            if (c.slowmode > 0) what += " · slowmode " + TimeFmt.duration(c.slowmode);
            link(c.isVoice() ? R.drawable.mi_volume_up : c.isForum() ? R.drawable.mi_forum : R.drawable.mi_tag, "   " + c.name, what,
                    page(this, CHANNEL, guild.id, c.id)).setTag("channel_" + c.id);
        }
    }

    /** Every channel (hidden ones too: admins see them on Discord) under its category. */
    private List<Channel> allChannels() {
        List<Channel> cats = new ArrayList<>(), out = new ArrayList<>();
        Map<String, List<Channel>> kids = new HashMap<>();
        for (Channel c : guild.channels) {
            if (c.isThread()) continue;
            if (c.type == Channel.GUILD_CATEGORY) { cats.add(c); continue; }
            String p = c.parentId == null ? "" : c.parentId;
            if (!kids.containsKey(p)) kids.put(p, new ArrayList<Channel>());
            kids.get(p).add(c);
        }
        Comparator<Channel> pos = new Comparator<Channel>() {
            @Override public int compare(Channel a, Channel b) {
                if (a.isVoice() != b.isVoice()) return a.isVoice() ? 1 : -1;
                return a.position != b.position ? (a.position < b.position ? -1 : 1) : Snowflake.compare(a.id, b.id);
            }
        };
        Collections.sort(cats, pos);
        if (kids.containsKey("")) { Collections.sort(kids.get(""), pos); out.addAll(kids.get("")); }
        for (Channel cat : cats) {
            out.add(cat);
            List<Channel> k = kids.get(cat.id);
            if (k != null) { Collections.sort(k, pos); out.addAll(k); }
        }
        return out;
    }

    private void createChannel(final String parentId) {
        final String[] types = { "Text", "Voice", "Announcements", "Forum", "Category" };
        final int[] codes = { Channel.GUILD_TEXT, Channel.GUILD_VOICE, Channel.GUILD_ANNOUNCEMENT, Channel.GUILD_FORUM, Channel.GUILD_CATEGORY };
        PageActivity.track(new M3Dialog.Builder(this).setTitle("Channel type").setItems(types, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, final int t) {
                prompt("New " + types[t].toLowerCase() + (t == 4 ? "" : " channel"), null, null, t == 4 ? "Category name" : "new-channel", false, new Text() {
                    @Override public void got(String name) {
                        if (name.isEmpty()) return;
                        try {
                            JSONObject body = new JSONObject().put("name", codes[t] == Channel.GUILD_TEXT || codes[t] == Channel.GUILD_ANNOUNCEMENT
                                    ? name.toLowerCase().replace(' ', '-') : name).put("type", codes[t]);
                            if (parentId != null && codes[t] != Channel.GUILD_CATEGORY) body.put("parent_id", parentId);
                            app.api.enqueue("POST", "/guilds/" + guild.id + "/channels", body, null, cb("Channel created", null));
                        } catch (Exception ignored) {}
                    }
                });
            }
        }).show());
    }

    private void channel() {
        final Channel c = guild.channel(itemId);
        if (c == null) { note("That channel is gone."); return; }
        boolean cat = c.type == Channel.GUILD_CATEGORY;
        title(cat ? c.name : "#" + c.name);
        button(R.drawable.mi_edit, cat ? "Category name" : "Channel name", c.name, new View.OnClickListener() {
            @Override public void onClick(View v) {
                prompt("Name", null, c.name, "name", false, new Text() {
                    @Override public void got(String s) { if (!s.isEmpty()) patchChannel(c, "name", c.isText() ? s.toLowerCase().replace(' ', '-') : s); }
                });
            }
        }).setTag("channel_name");
        if (c.isText() || c.isForum()) {
            button(R.drawable.mi_sticky_note_2, c.isForum() ? "Guidelines" : "Topic", c.topic != null ? c.topic : "None", new View.OnClickListener() {
                @Override public void onClick(View v) {
                    prompt(c.isForum() ? "Post guidelines" : "Channel topic", null, c.topic, "Let everyone know how to use this channel", true, new Text() {
                        @Override public void got(String s) { patchChannel(c, "topic", s.isEmpty() ? JSONObject.NULL : s); }
                    });
                }
            }).setTag("channel_topic");
            final int[] secs = { 0, 5, 10, 15, 30, 60, 120, 300, 600, 900, 1800, 3600, 7200, 21600 };
            String[] labels = new String[secs.length];
            int cur = 0;
            for (int i = 0; i < secs.length; i++) { labels[i] = secs[i] == 0 ? "Off" : TimeFmt.duration(secs[i]); if (secs[i] == c.slowmode) cur = i; }
            choice("Slowmode", labels, cur, new Choice() {
                @Override public void set(int i) { patchChannel(c, "rate_limit_per_user", secs[i]); }
            });
            toggle("Age-restricted channel", "People have to confirm they're over 18 to see it.", c.nsfw, new Toggle() {
                @Override public void set(boolean on) { patchChannel(c, "nsfw", on); }
            });
        }
        if (cat) button(R.drawable.mi_add, "Create a channel in this category", null, new View.OnClickListener() {
            @Override public void onClick(View v) { createChannel(c.id); }
        });
        header("DANGER ZONE");
        LinearLayout del = button(R.drawable.mi_delete, cat ? "Delete category" : "Delete channel",
                cat ? "Its channels stay, without a category" : "Its messages are gone for good", new View.OnClickListener() {
            @Override public void onClick(View v) {
                confirm("Delete " + (c.type == Channel.GUILD_CATEGORY ? c.name : "#" + c.name) + "?", "This can't be undone.", "Delete", new Runnable() {
                    @Override public void run() {
                        app.api.enqueue("DELETE", "/channels/" + c.id, null, null, cb("Deleted", new Got() { @Override public void got(String b) { finish(); } }));
                    }
                });
            }
        });
        del.setTag("channel_delete");
        ((TextView) del.findViewWithTag("title")).setTextColor(Palette.get().danger);
    }

    private void patchChannel(Channel c, String key, Object value) {
        try { app.api.enqueue("PATCH", "/channels/" + c.id, new JSONObject().put(key, value), null, cb("Saved", null)); } catch (Exception ignored) {}
    }

    // ---- roles ------------------------------------------------------------------------------

    private boolean editable(Role r) {
        if (r.managed) return false;
        if (store.me != null && store.me.id.equals(guild.ownerId)) return true;
        return Perms.topPosition(guild, guild.myRoles) > r.position;
    }

    private void roles() {
        title("Roles");
        button(R.drawable.mi_add, "Create role", null, new View.OnClickListener() {
            @Override public void onClick(View v) {
                prompt("New role", null, "new role", "Role name", false, new Text() {
                    @Override public void got(String s) {
                        if (s.isEmpty()) return;
                        try { app.api.enqueue("POST", "/guilds/" + guild.id + "/roles", new JSONObject().put("name", s), null, cb("Role created", null)); }
                        catch (Exception ignored) {}
                    }
                });
            }
        }).setTag("roles_create");
        List<Role> rs = new ArrayList<>(guild.roles.values());
        Collections.sort(rs, new Comparator<Role>() { @Override public int compare(Role a, Role b) { return b.position - a.position; } });
        for (Role r : rs) {
            boolean everyone = r.id.equals(guild.id);
            String sum = everyone ? "Everyone in the server" : (r.managed ? "Managed by an app" : "") + (r.hoist ? (r.managed ? " · " : "") + "Shown apart" : "");
            if (!editable(r)) sum = (sum.isEmpty() ? "" : sum + " · ") + "Above your highest role";
            LinearLayout row = row(R.drawable.mi_shield, r.color != 0 ? 0xFF000000 | r.color : 0, everyone ? "@everyone" : r.name, sum);
            row.setTag("role_" + r.id);
            if (editable(r)) {
                final Intent go = page(this, ROLE, guild.id, r.id);
                row.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { startActivity(go); } });
            } else row.setAlpha(0.6f);
        }
    }

    static final Object[][] PERMS = {
            { "Administrator", 3, "Every permission, and bypasses channel settings. Be careful." },
            { "View channels", 10, null }, { "Manage channels", 4, null }, { "Manage roles", 28, null },
            { "Manage server", 5, null }, { "View audit log", 7, null }, { "Manage emoji and stickers", 30, null },
            { "Manage webhooks", 29, null }, { "Create invite", 0, null }, { "Change nickname", 26, null },
            { "Manage nicknames", 27, null }, { "Kick members", 1, null }, { "Ban members", 2, null },
            { "Time out members", 40, null }, { "Send messages", 11, null }, { "Send messages in threads", 38, null },
            { "Create public threads", 35, null }, { "Create private threads", 36, null }, { "Embed links", 14, null },
            { "Attach files", 15, null }, { "Add reactions", 6, null }, { "Use external emoji", 18, null },
            { "Mention @everyone, @here and all roles", 17, null }, { "Manage messages", 13, null },
            { "Pin messages", 51, null }, { "Manage threads", 34, null }, { "Read message history", 16, null },
            { "Send voice messages", 46, null }, { "Create polls", 49, null }, { "Use application commands", 31, null },
            { "Connect", 20, null }, { "Speak", 21, null }, { "Video", 9, null }, { "Use voice activity", 25, null },
            { "Priority speaker", 8, null }, { "Mute members", 22, null }, { "Deafen members", 23, null },
            { "Move members", 24, null }, { "Create events", 44, null }, { "Manage events", 33, null },
    };

    private void role() {
        final Role r = guild.roles.get(itemId);
        if (r == null) { note("That role is gone."); return; }
        final boolean everyone = r.id.equals(guild.id);
        title(everyone ? "@everyone" : r.name);
        if (!everyone) {
            button(R.drawable.mi_edit, "Role name", r.name, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    prompt("Role name", null, r.name, "Role name", false, new Text() {
                        @Override public void got(String s) { if (!s.isEmpty()) patchRole(r, "name", s); }
                    });
                }
            }).setTag("role_name");
            final int[] colors = { 0, 0x1ABC9C, 0x2ECC71, 0x3498DB, 0x9B59B6, 0xE91E63, 0xF1C40F, 0xE67E22, 0xE74C3C, 0x95A5A6, 0x607D8B };
            String[] names = { "Default", "Teal", "Green", "Blue", "Purple", "Pink", "Yellow", "Orange", "Red", "Grey", "Dark grey" };
            int cur = 0;
            for (int i = 0; i < colors.length; i++) if (colors[i] == r.color) cur = i;
            if (cur == 0 && r.color != 0) { names[0] = String.format("Custom (#%06X) · pick Default to clear", r.color); }
            choice("Colour", names, cur, new Choice() { @Override public void set(int i) { patchRole(r, "color", colors[i]); } });
            toggle("Show members apart", "List people with this role separately in the member list.", r.hoist, new Toggle() {
                @Override public void set(boolean on) { patchRole(r, "hoist", on); }
            });
            toggle("Allow anyone to @mention this role", null, r.mentionable, new Toggle() {
                @Override public void set(boolean on) { patchRole(r, "mentionable", on); }
            });
        }
        header("PERMISSIONS");
        final long[] perms = { r.permissions };
        long mine = store.guildPerms(guild);
        for (final Object[] p : PERMS) {
            final long bit = 1L << (Integer) p[1];
            boolean have = Perms.has(mine, bit);
            android.widget.Switch sw = toggle((String) p[0], have ? (String) p[2] : "You need this permission yourself to change it",
                    (perms[0] & bit) != 0, new Toggle() {
                @Override public void set(boolean on) {
                    perms[0] = on ? perms[0] | bit : perms[0] & ~bit;
                    patchRole(r, "permissions", String.valueOf(perms[0]));
                }
            });
            sw.setEnabled(have);
        }
        if (!everyone) {
            header("DANGER ZONE");
            LinearLayout del = button(R.drawable.mi_delete, "Delete role", "Everyone loses it", new View.OnClickListener() {
                @Override public void onClick(View v) {
                    confirm("Delete " + r.name + "?", "Everyone with this role loses it. This can't be undone.", "Delete", new Runnable() {
                        @Override public void run() {
                            app.api.enqueue("DELETE", "/guilds/" + guild.id + "/roles/" + r.id, null, null,
                                    cb("Role deleted", new Got() { @Override public void got(String b) { finish(); } }));
                        }
                    });
                }
            });
            del.setTag("role_delete");
            ((TextView) del.findViewWithTag("title")).setTextColor(Palette.get().danger);
        }
    }

    private void patchRole(Role r, String key, Object value) {
        try {
            app.api.enqueue("PATCH", "/guilds/" + guild.id + "/roles/" + r.id, new JSONObject().put(key, value), null, cb(null, null));
        } catch (Exception ignored) {}
    }

    // ---- bans -------------------------------------------------------------------------------

    private void bans() {
        title("Bans");
        final TextView wait = loading();
        app.api.get("/guilds/" + guild.id + "/bans?limit=1000", cb(null, new Got() {
            @Override public void got(String body) {
                col.removeView(wait);
                try {
                    JSONArray a = new JSONArray(body);
                    if (a.length() == 0) { note("Nobody is banned.").setTag("bans_empty"); return; }
                    note(a.length() + (a.length() == 1 ? " person is" : " people are") + " banned. Tap someone to lift their ban.");
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject b = a.getJSONObject(i);
                        final User u = User.parse(b.optJSONObject("user"));
                        if (u == null) continue;
                        String why = User.str(b, "reason");
                        final LinearLayout row = row(R.drawable.mi_gavel, u.displayName(), "@" + u.username + (why != null ? " · " + why : ""));
                        row.setTag("ban_" + u.id);
                        row.setOnClickListener(new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                confirm("Unban " + u.displayName() + "?", "They'll be able to join again with an invite.", "Unban", new Runnable() {
                                    @Override public void run() {
                                        app.api.enqueue("DELETE", "/guilds/" + guild.id + "/bans/" + u.id, null, null,
                                                cb("Unbanned " + u.displayName(), new Got() { @Override public void got(String x) { col.removeView(row); } }));
                                    }
                                });
                            }
                        });
                    }
                } catch (Exception e) { note("Couldn't read the bans."); }
            }
        }));
    }

    // ---- audit log --------------------------------------------------------------------------

    static final int[] AUDIT_TYPES = { 0, 20, 22, 23, 24, 25, 10, 11, 12, 30, 31, 32, 40, 72, 74, 1, 143 };
    private int auditType;
    private String auditBefore;
    private TextView auditMore;
    private LinearLayout auditList;

    private void audit() {
        title("Audit log");
        String[] labels = new String[AUDIT_TYPES.length];
        for (int i = 0; i < AUDIT_TYPES.length; i++) labels[i] = AUDIT_TYPES[i] == 0 ? "All actions" : actionName(AUDIT_TYPES[i]);
        int cur = 0;
        for (int i = 0; i < AUDIT_TYPES.length; i++) if (AUDIT_TYPES[i] == auditType) cur = i;
        choice("Filter by action", labels, cur, new Choice() {
            @Override public void set(int i) { auditType = AUDIT_TYPES[i]; auditBefore = null; auditList.removeAllViews(); loadAudit(); }
        }).setTag("audit_filter");
        auditList = new LinearLayout(this);
        auditList.setOrientation(LinearLayout.VERTICAL);
        col.addView(auditList);
        auditMore = note("");
        auditMore.setTag("audit_more");
        auditMore.setGravity(android.view.Gravity.CENTER);
        auditMore.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { loadAudit(); } });
        loadAudit();
    }

    private void loadAudit() {
        auditMore.setText("Loading…");
        auditMore.setClickable(false);
        String path = "/guilds/" + guild.id + "/audit-logs?limit=50" + (auditType != 0 ? "&action_type=" + auditType : "")
                + (auditBefore != null ? "&before=" + auditBefore : "");
        app.api.get(path, new com.fivecord.net.Api.Callback() {
            @Override public void onResult(String body) {
                try {
                    JSONObject o = new JSONObject(body);
                    Map<String, User> users = new HashMap<>();
                    JSONArray us = o.optJSONArray("users");
                    for (int i = 0; us != null && i < us.length(); i++) { User u = User.parse(us.optJSONObject(i)); if (u != null) users.put(u.id, u); }
                    JSONArray es = o.optJSONArray("audit_log_entries");
                    int n = es != null ? es.length() : 0;
                    for (int i = 0; i < n; i++) {
                        JSONObject e = es.getJSONObject(i);
                        auditList.addView(auditRow(e, users));
                        auditBefore = e.optString("id");
                    }
                    if (n == 0 && auditList.getChildCount() == 0) auditMore.setText("Nothing in the last 45 days.");
                    else if (n < 50) auditMore.setText("That's everything from the last 45 days.");
                    else { auditMore.setText("Show older"); auditMore.setClickable(true); auditMore.setTextColor(Palette.get().accent); }
                } catch (Exception ex) { auditMore.setText("Couldn't read the audit log."); }
            }
            @Override public void onError(com.fivecord.net.ApiException e) { auditMore.setText("Couldn't load the audit log: " + Moderation.message(e)); }
        });
    }

    private View auditRow(JSONObject e, Map<String, User> users) {
        int type = e.optInt("action_type");
        User who = users.get(User.str(e, "user_id"));
        String target = targetName(type, User.str(e, "target_id"), users, e);
        StringBuilder sb = new StringBuilder();
        sb.append(who != null ? who.displayName() : "Someone").append(' ').append(verb(type));
        if (target != null) sb.append(' ').append(target);
        List<String> lines = new ArrayList<>();
        lines.add(TimeFmt.message(this, Snowflake.time(e.optString("id"))));
        String ch = changes(e.optJSONArray("changes"));
        if (ch != null) lines.add(ch);
        String reason = User.str(e, "reason");
        if (reason != null) lines.add("Reason: " + reason);
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout row = rowInto(r, icon(type), sb.toString(), android.text.TextUtils.join("\n", lines));
        row.setTag("audit_" + e.optString("id"));
        return row;
    }

    /** row() adds to col; the audit log needs rows in its own list. */
    private LinearLayout rowInto(LinearLayout unused, int icon, String title, String summary) {
        LinearLayout r = row(icon, title, summary);
        col.removeView(r);
        return r;
    }

    private String targetName(int type, String id, Map<String, User> users, JSONObject e) {
        if (id == null) return null;
        if (type >= 20 && type < 30 || type == 28 || type >= 143 && type <= 146) {
            User u = users.get(id);
            return u != null ? u.displayName() : null;
        }
        if (type >= 10 && type < 20 || type >= 110 && type < 120) {
            Channel c = guild.channel(id);
            if (c == null) c = guild.thread(id);
            return c != null ? "#" + c.name : nameChange(e);
        }
        if (type >= 30 && type < 40) {
            Role r = guild.roles.get(id);
            return r != null ? r.name : nameChange(e);
        }
        if (type == 72 || type == 74 || type == 75) {
            User u = users.get(id);
            JSONObject opt = e.optJSONObject("options");
            Channel c = opt != null ? guild.channel(User.str(opt, "channel_id")) : null;
            return (u != null ? "by " + u.displayName() : "") + (c != null ? " in #" + c.name : "");
        }
        return nameChange(e);
    }

    /** The name in the changes (for things that have since been deleted). */
    private static String nameChange(JSONObject e) {
        JSONArray ch = e.optJSONArray("changes");
        for (int i = 0; ch != null && i < ch.length(); i++) {
            JSONObject c = ch.optJSONObject(i);
            if (c != null && "name".equals(c.optString("key"))) {
                Object v = c.opt("new_value");
                if (v == null || v == JSONObject.NULL) v = c.opt("old_value");
                if (v != null && v != JSONObject.NULL) return String.valueOf(v);
            }
        }
        return null;
    }

    private String changes(JSONArray ch) {
        if (ch == null || ch.length() == 0) return null;
        List<String> out = new ArrayList<>();
        for (int i = 0; i < ch.length() && out.size() < 4; i++) {
            JSONObject c = ch.optJSONObject(i);
            if (c == null) continue;
            String k = c.optString("key");
            Object nv = c.opt("new_value"), ov = c.opt("old_value");
            if ("$add".equals(k) || "$remove".equals(k)) {
                JSONArray roles = nv instanceof JSONArray ? (JSONArray) nv : null;
                List<String> names = new ArrayList<>();
                for (int j = 0; roles != null && j < roles.length(); j++) names.add(roles.optJSONObject(j) != null ? roles.optJSONObject(j).optString("name") : "?");
                out.add(("$add".equals(k) ? "Added role " : "Removed role ") + android.text.TextUtils.join(", ", names));
                continue;
            }
            if ("communication_disabled_until".equals(k)) {
                out.add(nv == null || nv == JSONObject.NULL ? "Timeout removed" : "Timed out until " + TimeFmt.full(this, TimeFmt.parseIso(String.valueOf(nv))));
                continue;
            }
            if ("permissions".equals(k) || k.endsWith("_hash") || "id".equals(k)) { out.add(pretty(k) + " changed"); continue; }
            String o = ov == null || ov == JSONObject.NULL ? null : String.valueOf(ov);
            String n = nv == null || nv == JSONObject.NULL ? null : String.valueOf(nv);
            if ("color".equals(k)) { o = o != null ? String.format("#%06X", Integer.parseInt(o)) : null; n = n != null ? String.format("#%06X", Integer.parseInt(n)) : null; }
            out.add(pretty(k) + ": " + (o != null ? o + " → " : "") + (n != null ? n : "(none)"));
        }
        return out.isEmpty() ? null : android.text.TextUtils.join("\n", out);
    }

    private static String pretty(String key) {
        String s = key.replace('_', ' ');
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    static String verb(int t) {
        switch (t) {
            case 1: return "updated the server";
            case 10: return "created";
            case 11: return "updated";
            case 12: return "deleted";
            case 13: case 14: case 15: return "changed permissions in";
            case 20: return "kicked";
            case 21: return "pruned inactive members";
            case 22: return "banned";
            case 23: return "unbanned";
            case 24: return "updated";
            case 25: return "changed the roles of";
            case 26: return "moved someone in voice";
            case 27: return "disconnected someone from voice";
            case 28: return "added the app";
            case 30: return "created the role";
            case 31: return "updated the role";
            case 32: return "deleted the role";
            case 40: return "created an invite";
            case 41: return "updated an invite";
            case 42: return "deleted an invite";
            case 50: return "created a webhook";
            case 51: return "updated a webhook";
            case 52: return "deleted a webhook";
            case 60: return "added an emoji";
            case 61: return "updated an emoji";
            case 62: return "deleted an emoji";
            case 72: return "deleted a message";
            case 73: return "deleted messages in bulk";
            case 74: return "pinned a message";
            case 75: return "unpinned a message";
            case 80: case 81: case 82: return "changed an integration";
            case 83: case 84: case 85: return "changed a stage";
            case 90: return "added a sticker";
            case 91: return "updated a sticker";
            case 92: return "deleted a sticker";
            case 100: return "created the event";
            case 101: return "updated the event";
            case 102: return "deleted the event";
            case 110: return "created the thread";
            case 111: return "updated the thread";
            case 112: return "deleted the thread";
            case 121: return "changed app command permissions";
            case 130: case 131: case 132: return "changed a soundboard sound";
            case 140: return "created an AutoMod rule";
            case 141: return "updated an AutoMod rule";
            case 142: return "deleted an AutoMod rule";
            case 143: return "(AutoMod) blocked a message from";
            case 144: return "(AutoMod) flagged a message from";
            case 145: return "(AutoMod) timed out";
            case 146: return "(AutoMod) quarantined";
            case 163: case 164: case 165: case 166: case 167: return "changed onboarding";
            case 192: case 193: return "changed a voice channel status";
            default: return "did something (action " + t + ") to";
        }
    }

    static String actionName(int t) {
        switch (t) {
            case 1: return "Server updates";
            case 10: return "Channels created";
            case 11: return "Channels updated";
            case 12: return "Channels deleted";
            case 20: return "Kicks";
            case 22: return "Bans";
            case 23: return "Unbans";
            case 24: return "Member updates (timeouts, nicknames)";
            case 25: return "Member role changes";
            case 30: return "Roles created";
            case 31: return "Roles updated";
            case 32: return "Roles deleted";
            case 40: return "Invites created";
            case 72: return "Messages deleted";
            case 74: return "Messages pinned";
            case 143: return "AutoMod blocks";
            default: return "Action " + t;
        }
    }

    private static int icon(int t) {
        if (t == 20 || t == 21) return R.drawable.mi_person_remove;
        if (t == 22 || t == 23) return R.drawable.mi_gavel;
        if (t == 24) return R.drawable.mi_hourglass_empty;
        if (t >= 30 && t < 40 || t == 25) return R.drawable.mi_shield;
        if (t >= 10 && t < 20) return R.drawable.mi_tag;
        if (t >= 40 && t < 50) return R.drawable.mi_link;
        if (t >= 72 && t < 76) return R.drawable.mi_chat;
        if (t >= 140 && t < 150) return R.drawable.mi_security;
        if (t >= 100 && t < 103) return R.drawable.mi_event;
        return R.drawable.mi_history;
    }
}
