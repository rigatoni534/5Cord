package com.fivecord.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.util.Icons;
import com.fivecord.Store;
import com.fivecord.model.Channel;
import com.fivecord.model.Guild;
import com.fivecord.model.User;
import com.fivecord.update.Updater;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Server strip on the left, channels (or DMs) on the right. */
public final class MainActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(com.fivecord.util.Look.wrap(base));
    }

    private App app;
    private Store store;
    private ListView guildList, channelList;
    private TextView sectionTitle, status, empty;
    private final GuildAdapter guildAdapter = new GuildAdapter();
    private final ChannelAdapter channelAdapter = new ChannelAdapter();
    /** null = Direct Messages. */
    private String selectedGuild;
    private float density;
    /** Sentinel row at the top of the DM list that opens Friends. */
    private static final Channel FRIENDS_ROW = new Channel();
    public static final String EXTRA_GUILD = "guild";
    static { FRIENDS_ROW.id = "friends"; FRIENDS_ROW.type = -1; FRIENDS_ROW.name = "Friends"; }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        app = App.get(this);
        if (!app.loggedIn()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        store = app.store;
        density = getResources().getDisplayMetrics().density;
        setContentView(R.layout.activity_main);
        guildList = (ListView) findViewById(R.id.guilds);
        channelList = (ListView) findViewById(R.id.channels);
        sectionTitle = (TextView) findViewById(R.id.section_title);
        status = (TextView) findViewById(R.id.status);
        empty = (TextView) findViewById(R.id.empty);
        guildList.setAdapter(guildAdapter);
        channelList.setAdapter(channelAdapter);
        selectedGuild = app.prefs.lastGuild();
        if (getIntent().hasExtra(EXTRA_GUILD)) selectedGuild = getIntent().getStringExtra(EXTRA_GUILD);

        // "+" under the servers: create one or join with an invite (as on Discord)
        View add = LayoutInflater.from(this).inflate(R.layout.item_guild, guildList, false);
        ImageView addIcon = (ImageView) add.findViewById(R.id.icon);
        addIcon.setImageDrawable(Icons.get(this, R.drawable.mi_add, 0xFF23A55A, 26));
        addIcon.setScaleType(ImageView.ScaleType.CENTER);
        add.setContentDescription("Add a server");
        add.setTag("add_server");
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Actions.addServer(MainActivity.this); }
        });
        guildList.addFooterView(add, null, true);

        guildList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                if (pos >= guildAdapter.getCount()) return; // footer
                Guild g = pos == 0 ? null : guildAdapter.getItem(pos);
                selectGuild(g == null ? null : g.id);
            }
        });
        guildList.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                if (pos <= 0 || pos >= guildAdapter.getCount()) return false;
                guildMenu(guildAdapter.getItem(pos));
                return true;
            }
        });
        channelList.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                Channel c = channelAdapter.getItem(pos);
                if (c == null || c == FRIENDS_ROW || c.type == Channel.GUILD_CATEGORY) return false;
                channelMenu(c);
                return true;
            }
        });
        channelList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                Channel c = channelAdapter.getItem(pos);
                if (c != null && c.type == Channel.GUILD_CATEGORY) { toggleCategory(c); return; }
                if (c == null) return;
                if (c == FRIENDS_ROW) { startActivity(new Intent(MainActivity.this, FriendsActivity.class)); return; }
                if (c.isForum()) ThreadsActivity.open(MainActivity.this, c);
                else ChatActivity.open(MainActivity.this, c);
            }
        });
        app.connectIfLoggedIn();
        if (b == null) Updater.autoCheck(this);
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.hasExtra(EXTRA_GUILD) && store != null) selectGuild(i.getStringExtra(EXTRA_GUILD));
    }

    // ---- long-press menus ------------------------------------------------------------

    private void guildMenu(final Guild g) {
        final boolean devMode = app.prefs.copyIds();
        BottomSheet sh = new BottomSheet(this).title(g.name);
        sh.add(R.drawable.mi_mark_chat_read, "Mark as read");
        sh.add(R.drawable.mi_person_add, "Invite people");
        sh.add(g.muted ? R.drawable.mi_notifications : R.drawable.mi_notifications_off, g.muted ? "Unmute server" : "Mute server");
        sh.add(R.drawable.mi_badge, "Change nickname");
        if (devMode) sh.add(R.drawable.mi_content_copy, "Copy server ID");
        if (store.me == null || !store.me.id.equals(g.ownerId)) sh.add(R.drawable.mi_exit_to_app, "Leave server");
        sh.show(new BottomSheet.OnPick() {
            @Override public void onPick(String a) {
                switch (a) {
                    case "Mark as read": Actions.markGuildRead(MainActivity.this, g); break;
                    case "Invite people": {
                        Channel c = Actions.inviteChannel(store, g);
                        if (c != null) Actions.createInvite(MainActivity.this, c);
                        break;
                    }
                    case "Mute server": case "Unmute server": Actions.mute(MainActivity.this, g.id, null, g.muted, g.name); break;
                    case "Change nickname": Actions.changeNick(MainActivity.this, g); break;
                    case "Copy server ID": Actions.copy(MainActivity.this, "Server ID", g.id); break;
                    case "Leave server": Actions.leaveGuild(MainActivity.this, g); break;
                    default:
                }
            }
        });
    }

    private void channelMenu(final Channel c) {
        BottomSheet sh = new BottomSheet(this).title(c.isPrivate() ? c.title() : "#" + c.name);
        if (c.isUnread() || c.mentionCount > 0) sh.add(R.drawable.mi_mark_chat_read, "Mark as read");
        sh.add(c.muted ? R.drawable.mi_notifications : R.drawable.mi_notifications_off, c.muted ? "Unmute" : "Mute");
        if (c.type == Channel.GROUP_DM) {
            sh.add(R.drawable.mi_group_add, "Add friends");
            sh.add(R.drawable.mi_edit, "Change group name");
            sh.add(R.drawable.mi_exit_to_app, "Leave group");
        } else if (c.type == Channel.DM) {
            sh.add(R.drawable.mi_person, "Profile");
            sh.add(R.drawable.mi_close, "Close DM");
        } else {
            if (c.isText() || c.isForum()) sh.add(R.drawable.mi_person_add, "Invite people");
            sh.add(R.drawable.mi_link, "Copy link");
        }
        if (app.prefs.copyIds()) sh.add(R.drawable.mi_content_copy, "Copy channel ID");
        sh.show(new BottomSheet.OnPick() {
            @Override public void onPick(String a) {
                switch (a) {
                    case "Mark as read": Actions.markRead(MainActivity.this, c); break;
                    case "Mute": case "Unmute": Actions.mute(MainActivity.this, c.guildId, c.id, c.muted, c.isPrivate() ? c.title() : "#" + c.name); break;
                    case "Add friends": Actions.pickFriends(MainActivity.this, c); break;
                    case "Change group name": Actions.renameGroup(MainActivity.this, c); break;
                    case "Leave group": case "Close DM": Actions.closeOrLeave(MainActivity.this, c); break;
                    case "Profile": if (!c.recipients.isEmpty()) ProfileSheet.show(MainActivity.this, c.recipients.get(0), null); break;
                    case "Invite people": Actions.createInvite(MainActivity.this, c); break;
                    case "Copy link": Actions.copy(MainActivity.this, "Link", Actions.jumpLink(c.guildId, c.id, null)); break;
                    case "Copy channel ID": Actions.copy(MainActivity.this, "Channel ID", c.id); break;
                    default:
                }
            }
        });
    }

    /** Tap a category to fold it away (remembered on this phone). */
    private void toggleCategory(Channel cat) {
        java.util.Set<String> s = app.prefs.collapsed();
        if (!s.remove(cat.id)) s.add(cat.id);
        app.prefs.setCollapsed(s);
        refreshChannels();
    }

    private final Store.Listener listener = new Store.Listener() {
        @Override public void onStateChanged() { updateStatus(); refreshChannels(); }
        @Override public void onGuildsChanged() { guildAdapter.notifyDataSetChanged(); refreshChannels(); }
        @Override public void onChannelsChanged(String guildId) {
            if (guildId == null ? selectedGuild == null : guildId.equals(selectedGuild)) refreshChannels();
        }
        @Override public void onUnreadChanged() {
            guildAdapter.notifyDataSetChanged();
            channelAdapter.notifyDataSetChanged();
        }
        @Override public void onPresence(String userId) {
            if (store.me != null && (userId == null || userId.equals(store.me.id))) updateStatus();
            if (selectedGuild == null) channelAdapter.notifyDataSetChanged();
        }
        @Override public void onRelationships() { if (selectedGuild == null) channelAdapter.notifyDataSetChanged(); }
    };

    @Override protected void onResume() {
        super.onResume();
        if (store == null) return;
        store.addListener(listener);
        guildAdapter.notifyDataSetChanged();
        refreshChannels();
        updateStatus();
    }

    @Override protected void onPause() {
        super.onPause();
        if (store != null) store.removeListener(listener);
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) app.images.trim();
    }

    private void selectGuild(String id) {
        selectedGuild = id;
        app.prefs.setLastGuild(id);
        guildAdapter.notifyDataSetChanged();
        refreshChannels();
        channelList.setSelection(0);
    }

    private void refreshChannels() {
        List<Channel> rows;
        Guild g = store.guild(selectedGuild);
        if (selectedGuild != null && g == null && store.ready) selectedGuild = null;
        if (g == null) {
            sectionTitle.setText(R.string.direct_messages);
            rows = new ArrayList<>();
            if (store.ready) rows.add(FRIENDS_ROW);
            rows.addAll(store.privates);
        } else {
            sectionTitle.setText(g.name);
            if (g.myRoles == null && store.me != null && !store.me.id.equals(g.ownerId)) {
                // we don't know our roles here yet -> ask (channels shown unfiltered meanwhile)
                app.gateway.requestMembers(g.id, Collections.singletonList(store.me.id));
            }
            rows = g.unavailable ? new ArrayList<Channel>() : store.channelRows(g);
            // folded categories keep only their unread / mentioned channels, like Discord
            java.util.Set<String> folded = app.prefs.collapsed();
            if (!folded.isEmpty()) {
                List<Channel> kept = new ArrayList<>();
                boolean inFolded = false;
                for (Channel c : rows) {
                    if (c.type == Channel.GUILD_CATEGORY) { inFolded = folded.contains(c.id); kept.add(c); continue; }
                    if (!inFolded || (!c.muted && c.isUnread()) || c.mentionCount > 0) kept.add(c);
                }
                rows = kept;
            }
        }
        channelAdapter.set(rows);
        if (rows.size() > (g == null && store.ready ? 1 : 0)) empty.setVisibility(View.GONE);
        else {
            empty.setVisibility(View.VISIBLE);
            if (!store.ready) empty.setText(app.isNetworkUp() ? "Connecting to Discord…" : "No network connection.\nWaiting for Wi-Fi or mobile data…");
            else if (g != null && g.unavailable) empty.setText("This server is temporarily unavailable.");
            else empty.setText(g == null ? "No direct messages yet." : "No text channels you can see.");
        }
    }

    private void updateStatus() {
        String s = statusText(app);
        status.setText(s);
        status.setVisibility(s == null ? View.GONE : View.VISIBLE);
        if (store.me != null) {
            // "● Idle · custom status" under the app name; tap the profile icon to change it
            String custom = Store.customStatusText(store.myCustomText, store.myCustomEmoji);
            String st = StatusSheet.label(store.myStatus);
            android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder("● ");
            sb.setSpan(new android.text.style.ForegroundColorSpan("invisible".equals(store.myStatus)
                    ? MembersActivity.statusColor("offline") : MembersActivity.statusColor(store.myStatus)), 0, 1, 0);
            sb.append(custom != null ? custom : store.me.username + " · " + st);
            getActionBar().setSubtitle(sb);
        }
    }

    static String statusText(App app) {
        Store st = app.store;
        if (st.state == Store.ConnState.CONNECTED) return null;
        if (!app.isNetworkUp()) return st.fromCache ? "Offline · showing saved servers and messages" : "No network connection";
        if (st.state == Store.ConnState.CONNECTING) return st.stateDetail != null ? st.stateDetail : "Connecting…";
        return st.stateDetail != null && !"Paused".equals(st.stateDetail) ? st.stateDetail : "Disconnected";
    }

    @Override public boolean onCreateOptionsMenu(Menu m) {
        getMenuInflater().inflate(R.menu.main, m);
        return true;
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.action_settings) {
            startActivity(new Intent(this, SettingsActivity.class));
            return true;
        }
        if (item.getItemId() == R.id.action_search) { Switcher.open(this); return true; }
        if (item.getItemId() == R.id.action_mentions) { startActivity(new Intent(this, MentionsActivity.class)); return true; }
        if (item.getItemId() == R.id.action_new_group) { Actions.pickFriends(this, null); return true; }
        if (item.getItemId() == R.id.action_screenshot) { Screenshot.raw(this); return true; }
        if (item.getItemId() == R.id.action_bookmarks) { startActivity(new Intent(this, BookmarksActivity.class)); return true; }
        if (item.getItemId() == R.id.action_profile) {
            if (store.me != null) StatusSheet.show(this);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    // ---- adapters ----------------------------------------------------------

    private final class GuildAdapter extends BaseAdapter {
        @Override public int getCount() { return 1 + store.guilds.size(); }
        @Override public Guild getItem(int p) { return p == 0 ? null : store.guilds.get(p - 1); }
        @Override public long getItemId(int p) { return p; }

        @Override public View getView(int pos, View v, ViewGroup parent) {
            if (v == null) v = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_guild, parent, false);
            TextView initials = (TextView) v.findViewById(R.id.initials);
            ImageView icon = (ImageView) v.findViewById(R.id.icon);
            View frame = v.findViewById(R.id.icon_frame);
            View pill = v.findViewById(R.id.pill);
            TextView badge = (TextView) v.findViewById(R.id.badge);
            Guild g = getItem(pos);
            boolean selected;
            int mentions;
            boolean unread;
            if (g == null) {
                selected = selectedGuild == null;
                initials.setText("");
                initials.setCompoundDrawablesWithIntrinsicBounds(0, 0, 0, 0);
                icon.setTag(R.id.tag_image_url, null);
                icon.setImageResource(R.drawable.mi_chat);
                icon.setScaleType(ImageView.ScaleType.CENTER);
                mentions = store.privateUnreadCount();
                unread = false;
                v.setContentDescription(getString(R.string.direct_messages));
            } else {
                selected = g.id.equals(selectedGuild);
                initials.setText(g.initials());
                icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                String url = g.iconUrl(64);
                if (url != null) app.images.load(icon, url, (int) (52 * density), (int) (52 * density), true);
                else { icon.setTag(R.id.tag_image_url, null); icon.setImageDrawable(null); }
                mentions = store.guildMentions(g);
                unread = store.guildUnread(g);
                v.setContentDescription(g.name);
                frame.setAlpha(g.unavailable ? 0.4f : 1f);
            }
            frame.setBackground(com.fivecord.util.Palette.drawable(selected ? R.drawable.guild_bg_selected : R.drawable.guild_bg));
            pill.setVisibility(selected || unread ? View.VISIBLE : View.GONE);
            ViewGroup.LayoutParams lp = pill.getLayoutParams();
            lp.height = (int) ((selected ? 36 : 10) * density);
            pill.setLayoutParams(lp);
            badge.setVisibility(mentions > 0 ? View.VISIBLE : View.GONE);
            badge.setText(mentions > 99 ? "99+" : String.valueOf(mentions));
            return v;
        }
    }

    private final class ChannelAdapter extends BaseAdapter {
        private List<Channel> rows = new ArrayList<>();

        void set(List<Channel> r) { rows = r; notifyDataSetChanged(); }

        @Override public int getCount() { return rows.size(); }
        @Override public Channel getItem(int p) { return rows.get(p); }
        @Override public long getItemId(int p) { return p; }
        @Override public boolean isEnabled(int p) { return true; }
        @Override public int getViewTypeCount() { return 1; }
        @Override public boolean areAllItemsEnabled() { return false; }

        @Override public View getView(int pos, View v, ViewGroup parent) {
            if (v == null) v = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_channel, parent, false);
            Channel c = rows.get(pos);
            TextView name = (TextView) v.findViewById(R.id.name);
            TextView sub = (TextView) v.findViewById(R.id.sub);
            TextView badge = (TextView) v.findViewById(R.id.badge);
            ImageView avatar = (ImageView) v.findViewById(R.id.avatar);
            View avatarFrame = v.findViewById(R.id.avatar_frame);
            View dot = v.findViewById(R.id.status);
            dot.setVisibility(View.GONE);
            Icons.left(name, 0, 0, 0); // recycled rows: only guild channels carry an icon
            if (c == FRIENDS_ROW) {
                v.setMinimumHeight((int) (52 * density));
                v.setPadding((int) (12 * density), 0, (int) (12 * density), 0);
                avatarFrame.setVisibility(View.GONE);
                sub.setVisibility(View.GONE);
                name.setText("Friends");
                name.setTextSize(17);
                name.setAlpha(1f);
                name.setTypeface(null, Typeface.BOLD);
                name.setTextColor(com.fivecord.util.Palette.c(R.color.text_bright));
                Icons.left(name, R.drawable.mi_people, com.fivecord.util.Palette.c(R.color.text_bright), 22);
                name.setCompoundDrawablePadding((int) (14 * density));
                int n = store.incomingRequests();
                badge.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
                badge.setText(String.valueOf(n));
                return v;
            }
            if (c.type == Channel.GUILD_CATEGORY) {
                v.setMinimumHeight((int) (40 * density));
                v.setPadding((int) (12 * density), (int) (14 * density), (int) (12 * density), 0);
                name.setText(c.name == null ? "" : c.name.toUpperCase(java.util.Locale.ROOT));
                name.setTextSize(13);
                boolean folded = app.prefs.collapsed().contains(c.id);
                Icons.left(name, folded ? R.drawable.mi_chevron_right : R.drawable.mi_keyboard_arrow_down, com.fivecord.util.Palette.c(R.color.text_muted), 16);
                name.setCompoundDrawablePadding((int) (2 * density));
                name.setTypeface(null, Typeface.BOLD);
                name.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
                sub.setVisibility(View.GONE);
                badge.setVisibility(View.GONE);
                avatarFrame.setVisibility(View.GONE);
                return v;
            }
            v.setMinimumHeight((int) (52 * density));
            v.setPadding((int) (12 * density), 0, (int) (12 * density), 0);
            boolean unread = c.isUnread() && !c.muted;
            name.setTextSize(17);
            name.setTypeface(null, unread || c.mentionCount > 0 ? Typeface.BOLD : Typeface.NORMAL);
            name.setTextColor(com.fivecord.util.Palette.c(unread || c.mentionCount > 0 ? R.color.text_bright : R.color.text_muted));
            name.setAlpha(c.muted ? 0.5f : 1f);
            if (c.isPrivate()) {
                name.setText(c.type == Channel.DM && !c.recipients.isEmpty() ? c.recipients.get(0).displayName() : c.title());
                if (app.prefs.dmAvatars()) {
                    avatarFrame.setVisibility(View.VISIBLE);
                    if (c.type == Channel.DM && !c.recipients.isEmpty()) {
                        String ps = store.presence(c.recipients.get(0).id);
                        if (!"offline".equals(ps)) MembersActivity.styleDot(dot, ps, com.fivecord.util.Palette.c(R.color.bg_dark));
                    }
                    int px = (int) (36 * density);
                    String url = null;
                    if (c.type == Channel.DM && !c.recipients.isEmpty()) url = c.recipients.get(0).avatarOrDefault(128);
                    else if (c.icon != null) url = User.cdn + "/channel-icons/" + c.id + "/" + c.icon + ".png?size=128";
                    else if (!c.recipients.isEmpty()) {
                        // group DM without its own icon: collage of the members' pictures
                        List<String> urls = new ArrayList<>();
                        for (User u : c.recipients) urls.add(u.avatarOrDefault(128));
                        app.images.loadCollage(avatar, urls, px);
                        url = "";
                    }
                    if (url != null && url.length() > 0) app.images.load(avatar, url, px, px, true);
                    else if (url == null) { avatar.setTag(R.id.tag_image_url, null); avatar.setImageResource(R.drawable.guild_bg); }
                } else {
                    avatar.setTag(R.id.tag_image_url, null);
                    avatarFrame.setVisibility(View.GONE);
                }
                if (c.type == Channel.GROUP_DM) {
                    sub.setVisibility(View.VISIBLE);
                    sub.setText((c.recipients.size() + 1) + " members");
                } else if (!c.recipients.isEmpty()) {
                    User u = c.recipients.get(0);
                    String act = store.activity(u.id);
                    if (act != null && !"offline".equals(store.presence(u.id))) { sub.setVisibility(View.VISIBLE); sub.setText(act); }
                    else {
                        sub.setVisibility(u.globalName != null ? View.VISIBLE : View.GONE);
                        sub.setText(u.username);
                    }
                } else sub.setVisibility(View.GONE);
            } else {
                avatarFrame.setVisibility(View.GONE);
                sub.setVisibility(View.GONE);
                int iconColor = name.getCurrentTextColor();
                if (c.isThread()) {
                    // joined thread, shown under its channel
                    v.setMinimumHeight((int) (40 * density));
                    v.setPadding((int) (24 * density), 0, (int) (12 * density), 0);
                    name.setTextSize(15);
                    name.setText(c.name == null ? "thread" : c.name);
                    Icons.left(name, R.drawable.mi_subdirectory_arrow_right, iconColor, 18);
                } else {
                    int icon = c.isForum() ? R.drawable.mi_forum : c.type == Channel.GUILD_ANNOUNCEMENT ? R.drawable.mi_campaign : R.drawable.mi_tag;
                    name.setText(c.name == null ? "" : c.name);
                    Icons.left(name, icon, iconColor, 20);
                }
            }
            badge.setVisibility(c.mentionCount > 0 ? View.VISIBLE : View.GONE);
            badge.setText(c.mentionCount > 99 ? "99+" : String.valueOf(c.mentionCount));
            return v;
        }
    }
}
