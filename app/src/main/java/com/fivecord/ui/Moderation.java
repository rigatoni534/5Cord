package com.fivecord.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.Store;
import com.fivecord.model.Guild;
import com.fivecord.model.User;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;
import com.fivecord.util.Perms;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Timeout, kick and ban from someone's profile, as on Discord: only offered when I have the
 * permission and my highest role is above theirs (the owner can act on anyone). Every action is
 * one request the person confirms, with an optional reason for the audit log.
 */
final class Moderation {
    private Moderation() {}

    /** Discord's own error text, with AutoMod's blocks explained. */
    static String message(ApiException e) {
        if (e.code == 200000) return "AutoMod blocked this message. It contains something this server doesn't allow.";
        if (e.code == 200001) return "AutoMod blocked this title. It contains something this server doesn't allow.";
        if (e.code == 50013) return "You don't have permission to do that.";
        if (e.code == 50001) return "You can't see that here.";
        if (e.code == 40007) return "That person is banned from this server.";
        return e.userMessage();
    }

    /** I can act on them: their highest role is below mine, they aren't the owner, and it isn't me. */
    static boolean above(Store store, Guild g, String userId) { return above(store, g, userId, null); }

    static boolean above(Store store, Guild g, String userId, List<String> theirRoles) {
        if (store.me == null || userId == null || userId.equals(store.me.id) || userId.equals(g.ownerId)) return false;
        if (store.me.id.equals(g.ownerId)) return true;
        Store.Member them = store.member(g.id, userId);
        if (theirRoles == null && them != null) theirRoles = them.roles;
        int theirs = Perms.topPosition(g, theirRoles);
        return Perms.topPosition(g, g.myRoles) > theirs;
    }

    static boolean can(Store store, Guild g, long perm) { return AdminActivity.can(store, g, perm); }

    /** The moderation rows a profile shows for this person in this server (labels, in order). */
    static void addActions(Store store, Guild g, String userId, List<String> out) {
        if (g == null) return;
        if (can(store, g, Perms.MODERATE_MEMBERS)) out.add("Timeout");
        if (can(store, g, Perms.KICK_MEMBERS)) out.add("Kick");
        if (can(store, g, Perms.BAN_MEMBERS)) out.add("Ban");
    }

    static final String[] TIMEOUT_LABELS = { "60 seconds", "5 minutes", "10 minutes", "1 hour", "1 day", "1 week", "Remove timeout" };
    static final int[] TIMEOUT_SECONDS = { 60, 300, 600, 3600, 86400, 604800, 0 };

    static void run(Activity act, Guild g, User u, String action) {
        switch (action) {
            case "Timeout": timeout(act, g, u); break;
            case "Kick": kick(act, g, u); break;
            case "Ban": ban(act, g, u); break;
            default:
        }
    }

    static void timeout(final Activity act, final Guild g, final User u) {
        PageActivity.track(new AlertDialog.Builder(act).setTitle("Time out " + u.displayName())
                .setItems(TIMEOUT_LABELS, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, final int i) {
                        final int sec = TIMEOUT_SECONDS[i];
                        if (sec == 0) { sendTimeout(act, g, u, 0, null); return; }
                        reason(act, "Time out " + u.displayName() + " for " + TIMEOUT_LABELS[i] + "?",
                                "They can't send messages, react, join voice or video for " + TIMEOUT_LABELS[i] + ".", "Time out", false,
                                new Reason() { @Override public void go(String why, boolean extra) { sendTimeout(act, g, u, sec, why); } });
                    }
                }).show());
    }

    static String isoIn(int seconds) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(System.currentTimeMillis() + seconds * 1000L));
    }

    private static void sendTimeout(Activity act, Guild g, User u, int seconds, String why) {
        try {
            JSONObject body = new JSONObject().put("communication_disabled_until", seconds == 0 ? JSONObject.NULL : isoIn(seconds));
            App.get(act).api.enqueue("PATCH", "/guilds/" + g.id + "/members/" + u.id, body, why,
                    done(act, seconds == 0 ? "Timeout removed" : u.displayName() + " is timed out"));
        } catch (Exception ignored) {}
    }

    static void kick(final Activity act, final Guild g, final User u) {
        reason(act, "Kick " + u.displayName() + "?", "They can rejoin with a new invite.", "Kick", false, new Reason() {
            @Override public void go(String why, boolean extra) {
                App.get(act).api.enqueue("DELETE", "/guilds/" + g.id + "/members/" + u.id, null, why, done(act, "Kicked " + u.displayName()));
            }
        });
    }

    static void ban(final Activity act, final Guild g, final User u) {
        reason(act, "Ban " + u.displayName() + "?", "They can't rejoin until someone unbans them.", "Ban", true, new Reason() {
            @Override public void go(String why, boolean deleteRecent) {
                try {
                    JSONObject body = new JSONObject().put("delete_message_seconds", deleteRecent ? 86400 : 0);
                    App.get(act).api.enqueue("PUT", "/guilds/" + g.id + "/bans/" + u.id, body, why, done(act, "Banned " + u.displayName()));
                } catch (Exception ignored) {}
            }
        });
    }

    interface Reason { void go(String why, boolean extra); }

    /** Confirm with an optional reason (and, for bans, "delete their last day of messages"). */
    private static void reason(Activity act, String title, String message, String action, boolean deleteBox, final Reason r) {
        float d = act.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (20 * d), (int) (8 * d), (int) (20 * d), 0);
        final EditText e = new EditText(act);
        e.setHint("Reason (optional, for the audit log)");
        e.setTag("mod_reason");
        e.setSingleLine(true);
        box.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final CheckBox cb = new CheckBox(act);
        cb.setText("Delete their messages from the last 24 hours");
        if (deleteBox) box.addView(cb);
        PageActivity.track(new AlertDialog.Builder(act).setTitle(title).setMessage(message).setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton(action, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dlg, int w) {
                        String why = e.getText().toString().trim();
                        r.go(why.isEmpty() ? null : why, cb.isChecked());
                    }
                }).show());
    }

    static Api.Callback done(final Activity act, final String ok) {
        return new Api.Callback() {
            @Override public void onResult(String body) { if (ok != null) Toast.makeText(act, ok, Toast.LENGTH_SHORT).show(); }
            @Override public void onError(ApiException e) { Toast.makeText(act, message(e), Toast.LENGTH_LONG).show(); }
        };
    }
}
