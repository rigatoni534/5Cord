package com.fivecord.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.Store;
import com.fivecord.model.Channel;
import com.fivecord.model.Guild;
import com.fivecord.model.Message;
import com.fivecord.model.User;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;
import com.fivecord.util.Snowflake;

import org.json.JSONArray;
import org.json.JSONObject;

import java.math.BigInteger;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Server, channel and DM actions shared by several screens. Every call is one REST request,
 * sent only when the user picks the action (nothing automatic), with the same endpoints and
 * bodies the official client uses (checked against the public API docs).
 */
public final class Actions {
    private Actions() {}

    // ---- small helpers ------------------------------------------------------------------

    static void toast(Context c, String s) { Toast.makeText(c, s, Toast.LENGTH_SHORT).show(); }

    static void copy(Context c, String label, String text) {
        ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(label, text));
        toast(c, label + " copied");
    }

    static Api.Callback done(final Context c, final String ok) {
        return new Api.Callback() {
            @Override public void onResult(String body) { if (ok != null) toast(c, ok); }
            @Override public void onError(ApiException e) { Toast.makeText(c, e.userMessage(), Toast.LENGTH_LONG).show(); }
        };
    }

    interface Text { void got(String s); }

    /** One-line text prompt. */
    static void prompt(Activity act, String title, String message, String initial, String hint, String okLabel, final Text t) {
        final EditText e = new EditText(act);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        if (initial != null) { e.setText(initial); e.setSelection(initial.length()); }
        if (hint != null) e.setHint(hint);
        LinearLayout wrap = new LinearLayout(act);
        float d = act.getResources().getDisplayMetrics().density;
        wrap.setPadding((int) (20 * d), (int) (8 * d), (int) (20 * d), 0);
        wrap.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog.Builder b = new AlertDialog.Builder(act).setTitle(title).setView(wrap)
                .setNegativeButton("Cancel", null)
                .setPositiveButton(okLabel, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface di, int w) { t.got(e.getText().toString().trim()); }
                });
        if (message != null) b.setMessage(message);
        PageActivity.track(b.show());
    }

    static String jumpLink(String guildId, String channelId, String messageId) {
        return "https://discord.com/channels/" + (guildId != null ? guildId : "@me") + "/" + channelId
                + (messageId != null ? "/" + messageId : "");
    }

    // ---- read states ------------------------------------------------------------------------

    /** Mark one channel read up to its newest message. */
    static void markRead(Activity act, Channel c) {
        App app = App.get(act);
        if (c == null || c.lastMessageId == null) return;
        app.store.markRead(c);
        try { app.api.post("/channels/" + c.id + "/messages/" + c.lastMessageId + "/ack", new JSONObject().put("token", JSONObject.NULL), null); }
        catch (Exception ignored) {}
    }

    /** Mark every unread channel of a server read in one bulk request. */
    static void markGuildRead(Activity act, Guild g) {
        App app = App.get(act);
        try {
            JSONArray rs = new JSONArray();
            for (Channel c : g.channels) {
                if (c.lastMessageId == null || !(c.isUnread() || c.mentionCount > 0)) continue;
                rs.put(new JSONObject().put("channel_id", c.id).put("message_id", c.lastMessageId).put("read_state_type", 0));
                app.store.markRead(c);
                if (rs.length() >= 100) break;
            }
            if (rs.length() == 0) { toast(act, "Already read"); return; }
            app.api.post("/read-states/ack-bulk", new JSONObject().put("read_states", rs), done(act, "Marked as read"));
        } catch (Exception ignored) {}
    }

    /** Mark unread from this message on: ack the id just before it, manually. */
    static void markUnread(Activity act, Message m) {
        App app = App.get(act);
        try {
            String before = new BigInteger(m.id).subtract(BigInteger.ONE).toString();
            app.store.markUnreadFrom(m.channelId, before);
            app.api.post("/channels/" + m.channelId + "/messages/" + before + "/ack",
                    new JSONObject().put("manual", true).put("mention_count", 0), done(act, "Marked unread"));
        } catch (Exception ignored) {}
    }

    // ---- muting -------------------------------------------------------------------------

    static final String[] MUTE_LABELS = { "For 15 minutes", "For 1 hour", "For 8 hours", "For 24 hours", "Until I turn it back on" };
    static final int[] MUTE_SECONDS = { 900, 3600, 28800, 86400, -1 };

    private static JSONObject muteBody(boolean muted, int seconds) throws Exception {
        JSONObject o = new JSONObject().put("muted", muted);
        if (muted) {
            JSONObject mc = new JSONObject().put("selected_time_window", seconds);
            if (seconds > 0) {
                SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
                f.setTimeZone(TimeZone.getTimeZone("UTC"));
                mc.put("end_time", f.format(new Date(System.currentTimeMillis() + seconds * 1000L)));
            } else mc.put("end_time", JSONObject.NULL);
            o.put("mute_config", mc);
        }
        return o;
    }

    /** Mute or unmute a server (channelId null) or one channel/DM, asking for how long first. */
    static void mute(final Activity act, final String guildId, final String channelId, boolean currentlyMuted, String what) {
        if (currentlyMuted) { applyMute(act, guildId, channelId, false, 0); return; }
        new AlertDialog.Builder(act).setTitle("Mute " + what)
                .setItems(MUTE_LABELS, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int i) { applyMute(act, guildId, channelId, true, MUTE_SECONDS[i]); }
                }).show();
    }

    private static void applyMute(Activity act, final String guildId, final String channelId, final boolean muted, int seconds) {
        final App app = App.get(act);
        try {
            JSONObject body;
            if (channelId == null) body = muteBody(muted, seconds);
            else body = new JSONObject().put("channel_overrides", new JSONObject().put(channelId, muteBody(muted, seconds)));
            app.store.setMuted(guildId, channelId, muted);
            app.api.patch("/users/@me/guilds/" + (guildId != null ? guildId : "@me") + "/settings", body,
                    done(act, muted ? "Muted" : "Unmuted"));
        } catch (Exception ignored) {}
    }

    // ---- servers ------------------------------------------------------------------------

    static void leaveGuild(final Activity act, final Guild g) {
        new AlertDialog.Builder(act).setTitle("Leave '" + g.name + "'?")
                .setMessage("You won't be able to rejoin unless you are re-invited.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Leave server", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try {
                            App.get(act).api.enqueue("DELETE", "/users/@me/guilds/" + g.id, new JSONObject().put("lurking", false), done(act, "Left " + g.name));
                        } catch (Exception ignored) {}
                    }
                }).show();
    }

    static void changeNick(final Activity act, final Guild g) {
        prompt(act, "Change nickname", "Only shown in " + g.name + ". Leave empty to reset.", g.myNick,
                App.get(act).store.me != null ? App.get(act).store.me.displayName() : null, "Save", new Text() {
            @Override public void got(final String s) {
                try {
                    App.get(act).api.patch("/guilds/" + g.id + "/members/@me",
                            new JSONObject().put("nick", s.isEmpty() ? JSONObject.NULL : s), new Api.Callback() {
                        @Override public void onResult(String b) { g.myNick = s.isEmpty() ? null : s; toast(act, "Nickname saved"); }
                        @Override public void onError(ApiException e) { Toast.makeText(act, e.userMessage(), Toast.LENGTH_LONG).show(); }
                    });
                } catch (Exception ignored) {}
            }
        });
    }

    /** "Create My Own" server with the official default template (#general + General voice). */
    static void createGuild(final Activity act) {
        String me = App.get(act).store.me != null ? App.get(act).store.me.displayName() : "My";
        prompt(act, "Create a server", "Your server is where you and your friends hang out.", me + "'s server", "Server name", "Create", new Text() {
            @Override public void got(String name) {
                if (name.isEmpty()) return;
                try {
                    JSONObject body = new JSONObject().put("name", name).put("icon", JSONObject.NULL)
                            .put("channels", new JSONArray()).put("system_channel_id", JSONObject.NULL)
                            .put("guild_template_code", "2TffvPucqHkN");
                    App.get(act).api.post("/guilds", body, done(act, "Server created"));
                } catch (Exception ignored) {}
            }
        });
    }

    /** "Add a server": create one or join with an invite. */
    static void addServer(final Activity act) {
        new BottomSheet(act).title("Add a server")
                .add(com.fivecord.R.drawable.mi_add_circle, "Create my own")
                .add(com.fivecord.R.drawable.mi_add_link, "Join with an invite link")
                .add(com.fivecord.R.drawable.mi_explore, "Explore Discover")
                .show(new BottomSheet.OnPick() {
                    @Override public void onPick(String a) {
                        if (a.startsWith("Create")) createGuild(act);
                        else if (a.startsWith("Explore")) ServerActivity.open(act, ServerActivity.DISCOVER, null);
                        else prompt(act, "Join a server", "Enter an invite, like https://discord.gg/hTKzmak or hTKzmak", null,
                                "discord.gg/…", "Next", new Text() {
                            @Override public void got(String s) {
                                String code = inviteCode(s);
                                if (code == null) toast(act, "That isn't an invite link");
                                else openInvite(act, code);
                            }
                        });
                    }
                });
    }

    /** The code of discord.gg/x, discord.com/invite/x or a bare code; null if none. */
    static String inviteCode(String s) {
        if (s == null) return null;
        s = s.trim();
        java.util.regex.Matcher m = INVITE.matcher(s);
        if (m.find()) return m.group(1);
        if (s.matches("[A-Za-z0-9-]{2,32}")) return s;
        return null;
    }

    /** Invite code only when s is an invite link (not a bare word). */
    public static String inviteCodeFromLink(String s) {
        java.util.regex.Matcher m = INVITE.matcher(s);
        return m.find() && m.start() == 0 ? m.group(1) : null;
    }

    static final java.util.regex.Pattern INVITE = java.util.regex.Pattern.compile(
            "(?:https?://)?(?:www\\.)?(?:discord\\.gg|discord(?:app)?\\.com/invite)/([A-Za-z0-9-]{2,32})");

    /** Show the invite's server and join it (one POST, only after the user confirms). */
    public static void openInvite(final Activity act, final String code) {
        final App app = App.get(act);
        app.api.get("/invites/" + code + "?with_counts=true&with_expiration=true", new Api.Callback() {
            @Override public void onResult(String body) {
                try {
                    JSONObject o = new JSONObject(body);
                    JSONObject g = o.optJSONObject("guild");
                    JSONObject ch = o.optJSONObject("channel");
                    final String gid = g != null ? User.str(g, "id") : null;
                    String name = g != null ? g.optString("name") : ch != null ? ch.optString("name", "Group DM") : "this invite";
                    if (gid != null && app.store.guild(gid) != null) {
                        toast(act, "You're already in " + name);
                        return;
                    }
                    String counts = o.has("approximate_member_count") ? o.optInt("approximate_presence_count") + " online · "
                            + o.optInt("approximate_member_count") + " members" : "";
                    JSONObject inviter = o.optJSONObject("inviter");
                    String by = inviter != null ? "\nInvited by " + User.parse(inviter).displayName() : "";
                    new AlertDialog.Builder(act).setTitle(name).setMessage(counts + by)
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Join", new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface d, int w) { join(act, code); }
                            }).show();
                } catch (Exception e) { toast(act, "Couldn't read the invite"); }
            }
            @Override public void onError(ApiException e) {
                Toast.makeText(act, e.status == 404 ? "This invite is invalid or has expired." : e.userMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private static void join(final Activity act, String code) {
        App app = App.get(act);
        try {
            JSONObject body = new JSONObject();
            String sid = app.gateway.sessionId();
            if (sid != null) body.put("session_id", sid);
            app.api.post("/invites/" + code, body, new Api.Callback() {
                @Override public void onResult(String b) { toast(act, "Joined!"); }
                @Override public void onError(ApiException e) {
                    String msg = e.body != null && e.body.contains("captcha")
                            ? "Discord wants a captcha for this join, which 12Cord can't show. Join once from a browser, then it appears here."
                            : e.userMessage();
                    Toast.makeText(act, msg, Toast.LENGTH_LONG).show();
                }
            });
        } catch (Exception ignored) {}
    }

    /** Create a 7-day invite to a channel and offer to copy or share it. */
    static void createInvite(final Activity act, final Channel c) {
        try {
            JSONObject body = new JSONObject().put("max_age", 604800).put("max_uses", 0).put("temporary", false)
                    .put("validate", JSONObject.NULL).put("target_type", JSONObject.NULL);
            App.get(act).api.post("/channels/" + c.id + "/invites", body, new Api.Callback() {
                @Override public void onResult(String b) {
                    try {
                        final String link = "https://discord.gg/" + new JSONObject(b).getString("code");
                        new AlertDialog.Builder(act).setTitle("Invite friends to #" + c.name)
                                .setMessage(link + "\n\nThis link expires in 7 days.")
                                .setNeutralButton("Share", new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface d, int w) {
                                        act.startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                                                .putExtra(Intent.EXTRA_TEXT, link), "Share invite"));
                                    }
                                })
                                .setPositiveButton("Copy", new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface d, int w) { copy(act, "Invite link", link); }
                                }).show();
                    } catch (Exception ignored) {}
                }
                @Override public void onError(ApiException e) { Toast.makeText(act, e.userMessage(), Toast.LENGTH_LONG).show(); }
            });
        } catch (Exception ignored) {}
    }

    /** The first text channel I can see (for "Invite people" on a server). */
    static Channel inviteChannel(Store store, Guild g) {
        for (Channel c : store.channelRows(g)) if (c.isText()) return c;
        return null;
    }

    // ---- DMs and group DMs ---------------------------------------------------------------

    /** Close a DM or leave a group (DELETE /channels/{id}). */
    static void closeOrLeave(final Activity act, final Channel c) {
        final boolean group = c.type == Channel.GROUP_DM;
        new AlertDialog.Builder(act).setTitle(group ? "Leave '" + c.title() + "'?" : "Close this DM?")
                .setMessage(group ? "You won't be able to rejoin this group unless you are re-added."
                        : "The conversation stays on Discord; it reappears when someone sends a message.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton(group ? "Leave group" : "Close DM", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        App.get(act).store.channelDelete(c.id);
                        App.get(act).api.delete("/channels/" + c.id + (group ? "?silent=false" : ""), done(act, null));
                        if (act instanceof ChatActivity) act.finish();
                    }
                }).show();
    }

    static void renameGroup(final Activity act, final Channel c) {
        prompt(act, "Change group name", null, c.name, c.title(), "Save", new Text() {
            @Override public void got(String s) {
                try { App.get(act).api.patch("/channels/" + c.id, new JSONObject().put("name", s.isEmpty() ? JSONObject.NULL : s), done(act, "Group renamed")); }
                catch (Exception ignored) {}
            }
        });
    }

    /** Pick friends; then create a group (or a DM for one), or add them to group c. */
    static void pickFriends(final Activity act, final Channel addTo) {
        final App app = App.get(act);
        final List<Store.Relationship> friends = app.store.relationships(Store.Relationship.FRIEND);
        if (addTo != null) {
            for (int i = friends.size() - 1; i >= 0; i--)
                for (User u : addTo.recipients) if (u.id.equals(friends.get(i).id)) { friends.remove(i); break; }
        }
        if (friends.isEmpty()) { toast(act, addTo != null ? "All your friends are already here" : "Add some friends first"); return; }
        java.util.Collections.sort(friends, new java.util.Comparator<Store.Relationship>() {
            @Override public int compare(Store.Relationship a, Store.Relationship b) { return a.name().compareToIgnoreCase(b.name()); }
        });
        final int room = addTo != null ? 9 - addTo.recipients.size() : 9; // groups hold 10 people
        String[] names = new String[friends.size()];
        for (int i = 0; i < names.length; i++) names[i] = friends.get(i).name();
        final boolean[] checked = new boolean[names.length];
        final AlertDialog dlg = new AlertDialog.Builder(act)
                .setTitle(addTo != null ? "Add friends to " + addTo.title() : "Select friends (up to 9)")
                .setMultiChoiceItems(names, checked, new DialogInterface.OnMultiChoiceClickListener() {
                    @Override public void onClick(DialogInterface d, int i, boolean on) {
                        int n = 0;
                        for (boolean b : checked) if (b) n++;
                        if (on && n > room) {
                            checked[i] = false;
                            ((AlertDialog) d).getListView().setItemChecked(i, false);
                            toast(act, "A group can have up to 10 members");
                        }
                    }
                })
                .setNegativeButton("Cancel", null)
                .setPositiveButton(addTo != null ? "Add" : "Create", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        List<String> ids = new ArrayList<>();
                        for (int i = 0; i < checked.length; i++) if (checked[i]) ids.add(friends.get(i).id);
                        if (ids.isEmpty()) return;
                        if (addTo != null) for (String id : ids) app.api.put("/channels/" + addTo.id + "/recipients/" + id, new JSONObject(), done(act, null));
                        else createGroup(act, ids);
                    }
                }).create();
        dlg.show();
    }

    private static void createGroup(final Activity act, List<String> ids) {
        try {
            JSONArray r = new JSONArray();
            for (String id : ids) r.put(id);
            App.get(act).api.post("/users/@me/channels", new JSONObject().put("recipients", r), new Api.Callback() {
                @Override public void onResult(String body) {
                    try {
                        Channel c = Channel.parse(new JSONObject(body), null);
                        App.get(act).store.channelUpsert(c);
                        ChatActivity.open(act, c);
                    } catch (Exception ignored) {}
                }
                @Override public void onError(ApiException e) { Toast.makeText(act, e.userMessage(), Toast.LENGTH_LONG).show(); }
            });
        } catch (Exception ignored) {}
    }

    static void removeFromGroup(final Activity act, final Channel c, final User u) {
        new AlertDialog.Builder(act).setTitle("Remove " + u.displayName() + " from the group?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        App.get(act).api.delete("/channels/" + c.id + "/recipients/" + u.id, done(act, "Removed"));
                    }
                }).show();
    }

    // ---- messages ----------------------------------------------------------------------

    /** Forward a message to another channel (message_reference type 1 = FORWARD). */
    static void forward(final Activity act, final Message m, final String guildId) {
        Switcher.pick(act, "Forward to…", new Switcher.Picked() {
            @Override public void picked(final Channel target) {
                try {
                    JSONObject ref = new JSONObject().put("type", 1).put("message_id", m.id).put("channel_id", m.channelId);
                    if (guildId != null) ref.put("guild_id", guildId);
                    JSONObject body = new JSONObject().put("message_reference", ref).put("nonce", Snowflake.now()).put("tts", false);
                    App.get(act).api.post("/channels/" + target.id + "/messages", body, done(act, "Forwarded to " + target.title()));
                } catch (Exception ignored) {}
            }
        });
    }

    // ---- users -------------------------------------------------------------------------

    /** Your private note about a user (only you see it). */
    static void editNote(final Activity act, final User u) {
        final App app = App.get(act);
        app.api.get("/users/@me/notes/" + u.id, new Api.Callback() {
            @Override public void onResult(String b) {
                String note = null;
                try { note = User.str(new JSONObject(b), "note"); } catch (Exception ignored) {}
                show(note);
            }
            @Override public void onError(ApiException e) { if (e.status == 404) show(null); else Toast.makeText(act, e.userMessage(), Toast.LENGTH_LONG).show(); }
            void show(String note) {
                prompt(act, "Note about " + u.displayName(), "Only you can see this.", note, "Click to add a note", "Save", new Text() {
                    @Override public void got(String s) {
                        try { app.api.put("/users/@me/notes/" + u.id, new JSONObject().put("note", s), done(act, "Note saved")); }
                        catch (Exception ignored) {}
                    }
                });
            }
        });
    }

    /**
     * Translate a message. With the Google Translate app installed, the text goes straight to it;
     * otherwise 5Cord asks first, then opens Google Translate in the browser in your phone's language.
     * Nothing is sent anywhere without that tap.
     */
    public static void translate(final Activity a, String content) {
        final String text = com.fivecord.util.Markdown.plain(content).trim();
        if (text.isEmpty()) { Toast.makeText(a, "Nothing to translate", Toast.LENGTH_SHORT).show(); return; }
        Intent app = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                .setPackage("com.google.android.apps.translate");
        if (!a.getPackageManager().queryIntentActivities(app, 0).isEmpty()) {
            try { a.startActivity(app); return; } catch (Exception ignored) {}
        }
        final String lang = Locale.getDefault().getLanguage();
        new AlertDialog.Builder(a)
                .setTitle("Translate")
                .setMessage("Open Google Translate in your browser? The message text is sent to Google to translate it.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Open", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try {
                            String url = "https://translate.google.com/?sl=auto&tl=" + lang + "&op=translate&text="
                                    + java.net.URLEncoder.encode(text.length() > 4000 ? text.substring(0, 4000) : text, "UTF-8");
                            a.startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)));
                        } catch (Exception e) {
                            Toast.makeText(a, "No browser to open it in", Toast.LENGTH_SHORT).show();
                        }
                    }
                }).show();
    }
}
