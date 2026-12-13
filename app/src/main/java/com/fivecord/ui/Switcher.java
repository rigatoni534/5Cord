package com.fivecord.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Channel;
import com.fivecord.model.Guild;
import com.fivecord.util.Icons;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Discord's quick switcher: type to find any channel, DM, group or server and jump there.
 * Also used as a channel picker (forwarding). Without a query it lists unread places first.
 */
public final class Switcher {
    public interface Picked { void picked(Channel c); }

    /** For tests. */
    public static volatile Dialog lastShown;

    static final class Row {
        final Channel channel;
        final Guild guild;
        final String label, sub;
        Row(Channel c, Guild g, String label, String sub) { channel = c; guild = g; this.label = label; this.sub = sub; }
        @Override public String toString() { return label; }
    }

    /** Jump to whatever is picked. */
    public static void open(final Activity act) {
        show(act, "Where would you like to go?", true, null);
    }

    /** Pick a text channel or DM. */
    public static void pick(Activity act, String title, Picked p) {
        show(act, title, false, p);
    }

    private static void show(final Activity act, String title, final boolean navigate, final Picked picked) {
        lastShown = SwitcherUi.show(act, title, navigate, picked);
    }

    /** Places matching a query typed in the switcher. */
    static List<Row> search(Store store, String query, boolean navigate) {
        String s = query.trim().toLowerCase(Locale.ROOT);
        if (s.startsWith("#") || s.startsWith("@") || s.startsWith("*")) s = s.substring(1);
        List<Row> rows = new ArrayList<>();
        collect(store, s, navigate, rows);
        return rows;
    }

    /** Go to a picked place (or hand it to the picker). */
    static void go(Activity act, Row r, boolean navigate, Picked picked) {
        App app = App.get(act);
        if (picked != null) { if (r.channel != null) picked.picked(r.channel); return; }
        if (r.channel == null) {
            // a server: open it in the main screen
            app.prefs.setLastGuild(r.guild.id);
            act.startActivity(new android.content.Intent(act, MainActivity.class)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(MainActivity.EXTRA_GUILD, r.guild.id));
        } else if (r.channel.isForum()) ThreadsActivity.open(act, r.channel);
        else ChatActivity.open(act, r.channel);
    }

    /** Matching places; with no query: unread ones first, then recent DMs. */
    private static void collect(Store store, String s, boolean withGuilds, List<Row> out) {
        int max = 60;
        List<Row> unread = new ArrayList<>(), rest = new ArrayList<>();
        for (Channel c : store.privates) {
            String name = c.title().replaceFirst("^@", "");
            if (!s.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(s)
                    && !(c.type == Channel.DM && !c.recipients.isEmpty() && c.recipients.get(0).username.toLowerCase(Locale.ROOT).contains(s))) continue;
            Row r = new Row(c, null, name, c.type == Channel.GROUP_DM ? "Group" : null);
            (c.isUnread() && !c.muted ? unread : rest).add(r);
        }
        for (Guild g : store.guilds) {
            if (g.unavailable) continue;
            if (withGuilds && (s.isEmpty() ? false : g.name.toLowerCase(Locale.ROOT).contains(s))) rest.add(0, new Row(null, g, g.name, "Server"));
            for (Channel c : store.channelRows(g)) {
                if (c.type == Channel.GUILD_CATEGORY || c.name == null) continue;
                if (!withGuilds && c.isForum()) continue; // can't post into a forum directly
                if (!s.isEmpty() && !c.name.toLowerCase(Locale.ROOT).contains(s)) continue;
                Row r = new Row(c, g, c.name, g.name);
                if (c.isUnread() && !c.muted && !g.muted) unread.add(r);
                else if (!s.isEmpty()) rest.add(r);
            }
        }
        for (Row r : unread) { if (out.size() >= max) return; out.add(r); }
        for (Row r : rest) { if (out.size() >= max) return; out.add(r); }
    }
}
