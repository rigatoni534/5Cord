package com.fivecord.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Channel;
import com.fivecord.model.Guild;
import com.fivecord.model.Role;
import com.fivecord.model.User;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Member list for a server channel (live sidebar from the gateway, grouped by hoisted
 * role / online / offline, with presence) or a group DM (its participants).
 */
public final class MembersActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(com.fivecord.util.Look.wrap(base));
    }

    private static final String EXTRA_CHANNEL = "channel_id", EXTRA_GUILD = "guild_id";
    private App app;
    private Store store;
    private String channelId, guildId;
    private final List<Store.ListItem> rows = new ArrayList<>();
    private final Adapter adapter = new Adapter();
    private TextView empty;
    private int blocksRequested = 1;
    private float density;

    public static void open(Context ctx, String channelId, String guildId) {
        ctx.startActivity(new Intent(ctx, MembersActivity.class).putExtra(EXTRA_CHANNEL, channelId).putExtra(EXTRA_GUILD, guildId));
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        app = App.get(this);
        store = app.store;
        channelId = getIntent().getStringExtra(EXTRA_CHANNEL);
        guildId = getIntent().getStringExtra(EXTRA_GUILD);
        density = getResources().getDisplayMetrics().density;
        getActionBar().setDisplayHomeAsUpEnabled(true);
        getActionBar().setTitle("Members");
        Channel c = store.channel(channelId);
        if (c != null) getActionBar().setSubtitle(c.title());

        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.setBackgroundColor(com.fivecord.util.Palette.c(R.color.bg));
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setAdapter(adapter);
        root.addView(list);
        empty = new TextView(this);
        empty.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
        empty.setGravity(android.view.Gravity.CENTER);
        empty.setPadding(dp(24), dp(24), dp(24), dp(24));
        root.addView(empty);
        setContentView(root);

        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                Store.ListItem x = rows.get(pos);
                if (x != null && x.user != null) ProfileSheet.show(MembersActivity.this, x.user, guildId);
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                Store.ListItem x = rows.get(pos);
                Channel ch = store.channel(channelId);
                if (guildId != null || x == null || x.user == null || ch == null || store.me == null) return false;
                if (!store.me.id.equals(ch.ownerId) || x.user.id.equals(store.me.id)) return false;
                Actions.removeFromGroup(MembersActivity.this, ch, x.user);
                return true;
            }
        });
        if (guildId != null) {
            list.setOnScrollListener(new AbsListView.OnScrollListener() {
                @Override public void onScrollStateChanged(AbsListView v, int s) {}
                @Override public void onScroll(AbsListView v, int first, int visible, int total) {
                    Store.MemberList ml = store.memberList(guildId);
                    // ask for the next block of 100 rows when nearing the end (up to 300 rows)
                    if (ml != null && total > 0 && first + visible >= total - 10 && blocksRequested < 3
                            && total >= blocksRequested * 100 - 5) {
                        blocksRequested++;
                        app.gateway.requestMemberList(guildId, channelId, blocksRequested);
                    }
                }
            });
        }
    }

    private int dp(float v) { return (int) (v * density); }

    @Override protected void onResume() {
        super.onResume();
        store.addListener(listener);
        if (guildId != null) {
            app.gateway.requestMemberList(guildId, channelId, blocksRequested);
            if (store.memberList(guildId) == null) {
                empty.setText(store.state == Store.ConnState.CONNECTED ? "Loading members…" : "Members load once you're connected.");
            }
        }
        refresh();
    }

    @Override protected void onPause() {
        super.onPause();
        store.removeListener(listener);
    }

    private final Store.Listener listener = new Store.Listener() {
        @Override public void onMemberList(String gid) { if (gid.equals(guildId)) refresh(); }
        @Override public void onPresence(String uid) { if (guildId == null) refresh(); }
        @Override public void onChannelsChanged(String gid) { if (guildId == null) refresh(); }
        @Override public void onStateChanged() {
            if (guildId != null && store.state == Store.ConnState.CONNECTED) app.gateway.requestMemberList(guildId, channelId, blocksRequested);
        }
    };

    private void refresh() {
        rows.clear();
        if (guildId != null) {
            Store.MemberList ml = store.memberList(guildId);
            if (ml != null) {
                for (Store.ListItem x : ml.items) if (x != null) rows.add(x);
                getActionBar().setTitle("Members — " + ml.memberCount);
                Channel c = store.channel(channelId);
                String counts = store.countsText(guildId, channelId);
                if (counts != null) getActionBar().setSubtitle(c != null ? c.title() + " · " + ml.onlineCount + " online" : ml.onlineCount + " online");
            }
        } else {
            Channel c = store.channel(channelId);
            if (c != null) {
                List<User> people = new ArrayList<>(c.recipients);
                if (store.me != null) people.add(0, store.me);
                Store.ListItem h = new Store.ListItem();
                h.groupId = "members";
                h.groupCount = people.size();
                rows.add(h);
                for (User u : people) {
                    Store.ListItem x = new Store.ListItem();
                    x.user = u;
                    x.status = store.me != null && u.id.equals(store.me.id) ? null : store.presence(u.id);
                    x.activity = store.activity(u.id);
                    rows.add(x);
                }
            }
        }
        adapter.notifyDataSetChanged();
        empty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private String groupName(Store.ListItem h) {
        if ("online".equals(h.groupId)) return "Online";
        if ("offline".equals(h.groupId)) return "Offline";
        if ("members".equals(h.groupId)) return "Members";
        Guild g = store.guild(guildId);
        Role r = g != null ? g.roles.get(h.groupId) : null;
        return r != null ? r.name : "Members";
    }

    static int statusColor(String s) {
        if (s == null) return 0;
        switch (s) {
            case "online": return 0xFF23A55A;
            case "idle": return 0xFFF0B232;
            case "dnd": return 0xFFF23F43;
            default: return 0xFF80848E;
        }
    }

    static void styleDot(View dot, String status, int bg) {
        int c = statusColor(status);
        if (c == 0) { dot.setVisibility(View.GONE); return; }
        dot.setVisibility(View.VISIBLE);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(c);
        d.setStroke((int) (3 * dot.getResources().getDisplayMetrics().density), bg);
        dot.setBackground(d);
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        return super.onOptionsItemSelected(item);
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int p) { return rows.get(p); }
        @Override public long getItemId(int p) { return p; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int p) { return rows.get(p).isHeader() ? 0 : 1; }
        @Override public boolean isEnabled(int p) { return !rows.get(p).isHeader(); }

        @Override public View getView(int pos, View v, ViewGroup parent) {
            Store.ListItem x = rows.get(pos);
            if (x.isHeader()) {
                TextView t = v instanceof TextView ? (TextView) v : new TextView(MembersActivity.this);
                t.setText(groupName(x).toUpperCase(Locale.getDefault()) + " — " + x.groupCount);
                t.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                t.setPadding(dp(16), dp(16), dp(16), dp(6));
                return t;
            }
            if (v == null) v = LayoutInflater.from(MembersActivity.this).inflate(R.layout.item_member, parent, false);
            ImageView av = (ImageView) v.findViewById(R.id.avatar);
            TextView name = (TextView) v.findViewById(R.id.name);
            TextView sub = (TextView) v.findViewById(R.id.sub);
            app.images.load(av, x.user.avatarOrDefault(128), dp(38), dp(38), true);
            String n = x.nick != null ? x.nick : x.user.displayName();
            Channel c = store.channel(channelId);
            boolean owner = guildId == null && c != null && x.user.id.equals(c.ownerId);
            if (x.user.bot) n += "  [BOT]";
            name.setText(n);
            com.fivecord.util.Icons.right(name, owner ? R.drawable.mi_star : 0, 0xFFFAA61A, 16); // group owner
            int color = guildId != null ? store.roleColor(guildId, x.user.id, x.roles) : 0;
            name.setTextColor(color != 0 ? color : com.fivecord.util.Palette.c(R.color.text_bright));
            boolean offline = "offline".equals(x.status);
            v.setAlpha(offline && guildId != null ? 0.55f : 1f);
            sub.setText(x.activity);
            sub.setVisibility(x.activity != null ? View.VISIBLE : View.GONE);
            styleDot(v.findViewById(R.id.status), x.status, com.fivecord.util.Palette.c(R.color.bg));
            return v;
        }
    }
}
