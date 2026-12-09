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

    private static final class Row {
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
        final App app = App.get(act);
        final Store store = app.store;
        final float d = act.getResources().getDisplayMetrics().density;
        final Dialog dlg = new Dialog(act, android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(com.fivecord.util.Palette.c(R.color.bg_dark));
        TextView t = new TextView(act);
        t.setText(title);
        t.setTextColor(com.fivecord.util.Palette.c(R.color.text_bright));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        t.setPadding((int) (16 * d), (int) (16 * d), (int) (16 * d), (int) (8 * d));
        col.addView(t);
        final EditText q = new EditText(act);
        q.setHint("Search channels, DMs and servers");
        q.setSingleLine(true);
        q.setTag("switcher_query");
        Icons.left(q, R.drawable.mi_search, com.fivecord.util.Palette.c(R.color.text_muted), 20);
        q.setCompoundDrawablePadding((int) (8 * d));
        LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ql.setMargins((int) (12 * d), 0, (int) (12 * d), (int) (4 * d));
        col.addView(q, ql);
        final ListView list = new ListView(act);
        list.setDivider(null);
        final List<Row> rows = new ArrayList<>();
        final ArrayAdapter<Row> ad = new ArrayAdapter<Row>(act, 0, rows) {
            @Override public View getView(int pos, View v, ViewGroup parent) {
                TextView tv = v instanceof TextView ? (TextView) v : new TextView(act);
                Row r = rows.get(pos);
                tv.setText(r.sub != null ? android.text.Html.fromHtml(android.text.TextUtils.htmlEncode(r.label)
                        + " <font color='#949BA4'><small>" + android.text.TextUtils.htmlEncode(r.sub) + "</small></font>") : r.label);
                tv.setTextColor(com.fivecord.util.Palette.c(R.color.text_bright));
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                tv.setSingleLine(true);
                tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                tv.setGravity(Gravity.CENTER_VERTICAL);
                tv.setMinHeight((int) (48 * d));
                tv.setPadding((int) (16 * d), 0, (int) (16 * d), 0);
                tv.setBackground(com.fivecord.util.Palette.drawable(R.drawable.row_bg));
                int icon = r.guild != null && r.channel == null ? R.drawable.mi_group
                        : r.channel.type == Channel.DM ? R.drawable.mi_person
                        : r.channel.type == Channel.GROUP_DM ? R.drawable.mi_people
                        : r.channel.isForum() ? R.drawable.mi_forum
                        : r.channel.isThread() ? R.drawable.mi_subdirectory_arrow_right : R.drawable.mi_tag;
                Icons.left(tv, icon, com.fivecord.util.Palette.c(R.color.text_muted), 20);
                tv.setCompoundDrawablePadding((int) (16 * d));
                return tv;
            }
        };
        list.setAdapter(ad);
        col.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (360 * d)));
        final Runnable fill = new Runnable() { @Override public void run() {
            rows.clear();
            String s = q.getText().toString().trim().toLowerCase(Locale.ROOT);
            if (s.startsWith("#") || s.startsWith("@") || s.startsWith("*")) s = s.substring(1);
            collect(store, s, navigate, rows);
            ad.notifyDataSetChanged();
        }};
        q.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { fill.run(); }
            @Override public void afterTextChanged(Editable e) {}
        });
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                Row r = rows.get(pos);
                dlg.dismiss();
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
        });
        fill.run();
        android.graphics.drawable.GradientDrawable bg = BottomSheet.sheetBackground(act);
        float r = 16 * act.getResources().getDisplayMetrics().density;
        bg.setCornerRadii(new float[]{0, 0, 0, 0, r, r, r, r}); // drops down from the top: round the bottom
        col.setBackground(bg);
        col.setClipToOutline(true);
        dlg.setContentView(col);
        dlg.setCanceledOnTouchOutside(true);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.TOP);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        dlg.show();
        lastShown = dlg;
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
