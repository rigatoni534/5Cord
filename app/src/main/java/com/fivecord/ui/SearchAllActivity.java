package com.fivecord.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Channel;
import com.fivecord.model.Guild;
import com.fivecord.model.User;
import com.fivecord.util.Icons;
import com.fivecord.util.Palette;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Search everything (double-press the Menu key): DMs, group DMs, servers and channels, with
 * filter chips like Discord's, and message search in any server or DM (which opens the message
 * search with Discord's own filters: from, mentions, has, pinned).
 */
public final class SearchAllActivity extends Activity {
    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(com.fivecord.util.Look.wrap(base)); }

    static final String[] FILTERS = {"All", "DMs", "Groups", "Servers", "Channels", "Messages"};
    private String filter = "All";
    private EditText box;
    private final List<Row> rows = new ArrayList<>();
    private final Adapter adapter = new Adapter();
    private final List<TextView> chips = new ArrayList<>();
    private Store store;
    private App app;
    private float density;
    /** Test hook. */
    public static volatile SearchAllActivity lastShown;

    static final class Row {
        Channel channel;
        Guild guild;
        String header;
        boolean messages;   // "search messages in" this guild / DM
    }

    public static void open(Activity a) {
        a.startActivity(new Intent(a, SearchAllActivity.class));
        a.overridePendingTransition(R.anim.popup_enter, R.anim.none);
    }

    public int resultCount() { int n = 0; for (Row r : rows) if (r.header == null) n++; return n; }
    public void setFilterForTests(String f) { setFilter(f); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        lastShown = this;
        app = App.get(this);
        store = app.store;
        density = getResources().getDisplayMetrics().density;
        getActionBar().setDisplayHomeAsUpEnabled(true);
        getActionBar().setTitle("Search");
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setBackgroundColor(Palette.get().bgDark);
        top.setPadding(dp(10), dp(8), dp(10), dp(6));
        box = new EditText(this);
        box.setTag("search_all_box");
        box.setHint("Where would you like to go?");
        box.setSingleLine(true);
        box.setTextColor(Palette.get().textBright);
        box.setHintTextColor(Palette.get().textMuted);
        box.setBackground(Palette.drawable(R.drawable.input_bg));
        box.setPadding(dp(12), dp(10), dp(12), dp(10));
        box.setCompoundDrawables(Icons.get(this, R.drawable.mi_search, Palette.get().textMuted, 20), null, null, null);
        box.setCompoundDrawablePadding(dp(8));
        box.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { fill(); }
        });
        top.addView(box);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(8), 0, dp(2));
        for (final String f : FILTERS) {
            TextView chip = new TextView(this);
            chip.setText(f);
            chip.setTag("chip_" + f);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            chip.setPadding(dp(14), dp(6), dp(14), dp(6));
            chip.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { setFilter(f); } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(6);
            row.addView(chip, lp);
            chips.add(chip);
        }
        hs.addView(row);
        top.addView(hs);
        root.addView(top);
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) { pick(rows.get(pos)); }
        });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        setFilter("All");
        box.requestFocus();
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    }

    private int dp(float v) { return (int) (v * density); }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        return super.onOptionsItemSelected(item);
    }

    private void setFilter(String f) {
        filter = f;
        for (TextView c : chips) {
            boolean on = c.getText().toString().equals(f);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(16));
            g.setColor(on ? Palette.get().accent : Palette.get().bgDarker);
            c.setBackground(g);
            c.setTextColor(on ? Palette.get().onAccent : Palette.get().text);
        }
        box.setHint(f.equals("Messages") ? "Search messages (or just pick a filter)…" : "Where would you like to go?");
        fill();
    }

    private static boolean match(String q, String... names) {
        if (q.isEmpty()) return true;
        for (String n : names) if (n != null && n.toLowerCase(Locale.ROOT).contains(q)) return true;
        return false;
    }

    private void header(String s) {
        Row r = new Row();
        r.header = s;
        rows.add(r);
    }

    private void fill() {
        rows.clear();
        String q = box.getText().toString().trim().toLowerCase(Locale.ROOT);
        boolean all = filter.equals("All");
        if (filter.equals("Messages")) {
            header("Search messages in…");
            for (Guild g : store.guilds) { Row r = new Row(); r.guild = g; r.messages = true; rows.add(r); }
            int n = 0;
            for (Channel c : store.privates) {
                if (n++ >= 30) break;
                Row r = new Row(); r.channel = c; r.messages = true; rows.add(r);
            }
            adapter.notifyDataSetChanged();
            return;
        }
        if (all || filter.equals("DMs")) {
            int start = rows.size();
            for (Channel c : store.privates) {
                if (c.type != Channel.DM || c.recipients.isEmpty()) continue;
                User u = c.recipients.get(0);
                if (match(q, u.displayName(), u.username)) { Row r = new Row(); r.channel = c; rows.add(r); }
                if (all && rows.size() - start >= 8) break;
            }
            if (rows.size() > start) rows.add(start, headerRow("Direct messages"));
        }
        if (all || filter.equals("Groups")) {
            int start = rows.size();
            for (Channel c : store.privates) {
                if (c.type != Channel.GROUP_DM) continue;
                List<String> names = new ArrayList<>();
                names.add(c.title());
                for (User u : c.recipients) { names.add(u.displayName()); names.add(u.username); }
                if (match(q, names.toArray(new String[0]))) { Row r = new Row(); r.channel = c; rows.add(r); }
            }
            if (rows.size() > start) rows.add(start, headerRow("Group DMs"));
        }
        if (all || filter.equals("Servers")) {
            int start = rows.size();
            for (Guild g : store.guilds) if (match(q, g.name)) { Row r = new Row(); r.guild = g; rows.add(r); }
            if (rows.size() > start) rows.add(start, headerRow("Servers"));
        }
        if ((all && !q.isEmpty()) || filter.equals("Channels")) {
            int start = rows.size();
            for (Guild g : store.guilds) {
                for (Channel c : store.channelRows(g)) {
                    if (c.type == Channel.GUILD_CATEGORY) continue;
                    if (match(q, c.name)) { Row r = new Row(); r.channel = c; rows.add(r); }
                    if (rows.size() - start > 200) break;
                }
            }
            if (rows.size() > start) rows.add(start, headerRow("Channels"));
        }
        if (all && !q.isEmpty()) {
            // and a shortcut to search messages for what was typed
            header("Messages");
            Row r = new Row(); r.messages = true; r.header = null; rows.add(r);
        }
        adapter.notifyDataSetChanged();
    }

    private static Row headerRow(String s) { Row r = new Row(); r.header = s; return r; }

    private void pick(Row r) {
        if (r.header != null) return;
        String q = box.getText().toString().trim();
        if (r.messages) {
            if (r.guild == null && r.channel == null) { setFilter("Messages"); return; }
            if (r.guild != null) SearchActivity.openScoped(this, null, r.guild.id, q);
            else SearchActivity.openScoped(this, r.channel.id, null, q);
            return;
        }
        if (r.guild != null) {
            startActivity(new Intent(this, MainActivity.class).putExtra(MainActivity.EXTRA_GUILD, r.guild.id)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish();
            return;
        }
        Channel c = r.channel;
        if (c.isVoice()) { VoiceSheet.show(this, c); return; }
        if (c.isForum()) ThreadsActivity.open(this, c); else ChatActivity.open(this, c);
        finish();
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int p) { return rows.get(p); }
        @Override public long getItemId(int p) { return p; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int p) { return rows.get(p).header != null ? 0 : 1; }
        @Override public boolean isEnabled(int p) { return rows.get(p).header == null; }

        @Override public View getView(int pos, View v, ViewGroup parent) {
            Row r = rows.get(pos);
            if (r.header != null) {
                TextView t = v instanceof TextView ? (TextView) v : new TextView(SearchAllActivity.this);
                t.setText(r.header.toUpperCase(Locale.ROOT));
                t.setTextColor(Palette.get().textMuted);
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                t.setPadding(dp(16), dp(14), dp(16), dp(4));
                return t;
            }
            LinearLayout row = v instanceof LinearLayout ? (LinearLayout) v : null;
            if (row == null) {
                row = new LinearLayout(SearchAllActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(16), 0, dp(16), 0);
                row.setMinimumHeight(dp(52));
                row.setBackground(Palette.drawable(R.drawable.row_bg));
                ImageView iv = new ImageView(SearchAllActivity.this);
                iv.setScaleType(ImageView.ScaleType.CENTER);
                row.addView(iv, new LinearLayout.LayoutParams(dp(32), dp(32)));
                LinearLayout col = new LinearLayout(SearchAllActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                cl.leftMargin = dp(12);
                row.addView(col, cl);
                TextView t1 = new TextView(SearchAllActivity.this);
                t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                t1.setSingleLine(true);
                t1.setEllipsize(android.text.TextUtils.TruncateAt.END);
                col.addView(t1);
                TextView t2 = new TextView(SearchAllActivity.this);
                t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                t2.setSingleLine(true);
                col.addView(t2);
            }
            ImageView iv = (ImageView) row.getChildAt(0);
            LinearLayout col = (LinearLayout) row.getChildAt(1);
            TextView t1 = (TextView) col.getChildAt(0), t2 = (TextView) col.getChildAt(1);
            t1.setTextColor(Palette.get().textBright);
            t2.setTextColor(Palette.get().textMuted);
            iv.setTag(R.id.tag_image_url, null);
            iv.setImageDrawable(null);
            iv.setScaleType(ImageView.ScaleType.CENTER);
            int px = dp(32);
            String q = box.getText().toString().trim();
            if (r.messages) {
                iv.setImageDrawable(Icons.get(SearchAllActivity.this, R.drawable.mi_search, Palette.get().textMuted, 22));
                String where = r.guild != null ? r.guild.name : r.channel != null ? r.channel.title() : null;
                t1.setText(where != null ? where : "Search messages for \"" + q + "\"");
                t2.setText(where != null ? (r.guild != null ? "Server" : r.channel.type == Channel.GROUP_DM ? "Group DM" : "Direct message")
                        : "Pick a server or DM, then filter by person, links, files, pins…");
                if (r.guild != null && r.guild.iconUrl(64) != null) { iv.setScaleType(ImageView.ScaleType.FIT_CENTER); app.images.load(iv, r.guild.iconUrl(64), px, px, true); }
                row.setTag("result_messages_" + (where != null ? where : "all"));
            } else if (r.guild != null) {
                t1.setText(r.guild.name);
                t2.setText("Server");
                if (r.guild.iconUrl(64) != null) { iv.setScaleType(ImageView.ScaleType.FIT_CENTER); app.images.load(iv, r.guild.iconUrl(64), px, px, true); }
                else iv.setImageDrawable(Icons.get(SearchAllActivity.this, R.drawable.mi_group, Palette.get().textMuted, 22));
                row.setTag("result_guild_" + r.guild.id);
            } else {
                Channel c = r.channel;
                if (c.type == Channel.DM && !c.recipients.isEmpty()) {
                    User u = c.recipients.get(0);
                    t1.setText(u.displayName());
                    t2.setText(u.username);
                    iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    app.images.load(iv, u.avatarOrDefault(64), px, px, true);
                } else if (c.type == Channel.GROUP_DM) {
                    t1.setText(c.title());
                    t2.setText((c.recipients.size() + 1) + " members");
                    iv.setImageDrawable(Icons.get(SearchAllActivity.this, R.drawable.mi_group, Palette.get().textMuted, 22));
                } else {
                    Guild g = store.guild(c.guildId);
                    t1.setText(c.name);
                    t2.setText(g != null ? g.name : "");
                    int icon = c.isVoice() ? R.drawable.mi_volume_up : c.isForum() ? R.drawable.mi_forum
                            : c.type == Channel.GUILD_ANNOUNCEMENT ? R.drawable.mi_campaign : R.drawable.mi_tag;
                    iv.setImageDrawable(Icons.get(SearchAllActivity.this, icon, Palette.get().textMuted, 22));
                }
                row.setTag("result_channel_" + c.id);
            }
            return row;
        }
    }
}
