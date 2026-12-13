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
    private static final Channel REQUESTS_ROW = new Channel();
    static { REQUESTS_ROW.id = "requests"; REQUESTS_ROW.type = -1; REQUESTS_ROW.name = "Message requests"; }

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
                GRow r = guildAdapter.getItem(pos);
                if (r.folder != null) { toggleFolder(r.folder); return; }
                selectGuild(r.guild == null ? null : r.guild.id);
            }
        });
        guildList.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                if (pos <= 0 || pos >= guildAdapter.getCount()) return false;
                GRow r = guildAdapter.getItem(pos);
                if (r.folder != null) folderMenu(r.folder); else guildMenu(r.guild);
                return true;
            }
        });
        channelList.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                Channel c = channelAdapter.getItem(pos);
                if (c == null || c == FRIENDS_ROW || c == REQUESTS_ROW || c.type == Channel.GUILD_CATEGORY || c.type == VOICE_USER) return false;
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
                if (c == REQUESTS_ROW) { MessageRequestsActivity.open(MainActivity.this); return; }
                if (c.type == VOICE_USER) {
                    User u = store.knownUser(c.id);
                    if (u != null) ProfileSheet.show(MainActivity.this, u, c.guildId);
                    return;
                }
                if (c.isVoice()) { VoiceSheet.show(MainActivity.this, c); return; }
                if (c.isForum()) ThreadsActivity.open(MainActivity.this, c);
                else ChatActivity.open(MainActivity.this, c);
            }
        });
        app.connectIfLoggedIn();
        if (b == null) Updater.autoCheck(this);
        if (b == null) {
            android.app.Dialog wn = DocsActivity.showWhatsNewOnce(this);
            // On Android 12+, suggest 12Cord (after "What's new", if that's showing).
            if (wn == null) com.fivecord.update.Get12Cord.maybePrompt(this);
            else wn.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
                @Override public void onDismiss(android.content.DialogInterface d) {
                    if (!isFinishing()) com.fivecord.update.Get12Cord.maybePrompt(MainActivity.this);
                }
            });
        }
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
        sh.add(R.drawable.mi_info, "Server info");
        sh.add(g.muted ? R.drawable.mi_notifications : R.drawable.mi_notifications_off, g.muted ? "Unmute server" : "Mute server");
        sh.add(R.drawable.mi_notifications, "Notification settings");
        sh.add(R.drawable.mi_event, "Events");
        if (g.hasFeature("GUILD_ONBOARDING") || g.hasFeature("COMMUNITY")) sh.add(R.drawable.mi_checklist, "Channels & Roles");
        sh.add(R.drawable.mi_list, "Browse channels");
        sh.add(R.drawable.mi_badge, "Change nickname");
        if (AdminActivity.canAdmin(store, g)) sh.add(R.drawable.mi_admin_panel_settings, "Server settings");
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
                    case "Server info": ServerActivity.open(MainActivity.this, ServerActivity.INFO, g.id); break;
                    case "Notification settings": ServerActivity.open(MainActivity.this, ServerActivity.NOTIFY, g.id); break;
                    case "Events": ServerActivity.open(MainActivity.this, ServerActivity.EVENTS, g.id); break;
                    case "Channels & Roles": ServerActivity.open(MainActivity.this, ServerActivity.ONBOARDING, g.id); break;
                    case "Browse channels": ServerActivity.open(MainActivity.this, ServerActivity.BROWSE, g.id); break;
                    case "Server settings": startActivity(AdminActivity.page(MainActivity.this, AdminActivity.HOME, g.id, null)); break;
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
        if (c.guildId != null) sh.add(R.drawable.mi_notifications_active, "Notification settings");
        if (c.guildId != null && AdminActivity.can(store, store.guild(c.guildId), com.fivecord.util.Perms.MANAGE_CHANNELS))
            sh.add(R.drawable.mi_settings, "Edit channel");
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
                    case "Notification settings": ServerActivity.channelNotify(MainActivity.this, c); break;
                    case "Edit channel": startActivity(AdminActivity.page(MainActivity.this, AdminActivity.CHANNEL, c.guildId, c.id)); break;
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

    private void toggleFolder(Store.Folder f) {
        java.util.Set<String> s = app.prefs.openFolders();
        if (!s.remove(f.id)) s.add(f.id);
        app.prefs.setOpenFolders(s);
        guildAdapter.notifyDataSetChanged();
    }

    private void folderMenu(final Store.Folder f) {
        BottomSheet sh = new BottomSheet(this).title(folderName(f));
        sh.add(R.drawable.mi_mark_chat_read, "Mark folder as read");
        sh.add(app.prefs.openFolders().contains(f.id) ? R.drawable.mi_folder : R.drawable.mi_folder_open,
                app.prefs.openFolders().contains(f.id) ? "Close folder" : "Open folder");
        sh.show(new BottomSheet.OnPick() {
            @Override public void onPick(String a) {
                if (a.equals("Mark folder as read")) {
                    for (String id : f.guildIds) { Guild g = store.guild(id); if (g != null) Actions.markGuildRead(MainActivity.this, g); }
                } else toggleFolder(f);
            }
        });
    }

    /** "Gaming" or, for a folder without a name, its first servers' names (as Discord does). */
    String folderName(Store.Folder f) {
        if (f.name != null && !f.name.trim().isEmpty()) return f.name;
        StringBuilder sb = new StringBuilder();
        for (String id : f.guildIds) {
            Guild g = store.guild(id);
            if (g == null) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(g.name);
            if (sb.length() > 40) break;
        }
        return sb.length() == 0 ? "Folder" : sb.toString();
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
            if (!store.messageRequests(false).isEmpty() || !store.messageRequests(true).isEmpty()) rows.add(REQUESTS_ROW);
            for (Channel c : store.privates) if (!c.isRequest()) rows.add(c);
        } else {
            sectionTitle.setText(g.name);
            if (g.myRoles == null && store.me != null && !store.me.id.equals(g.ownerId)) {
                // we don't know our roles here yet -> ask (channels shown unfiltered meanwhile)
                app.gateway.requestMembers(g.id, Collections.singletonList(store.me.id));
            }
            rows = g.unavailable ? new ArrayList<Channel>() : store.channelRows(g);
            rows = filterHidden(g, rows);
            // folded categories keep only their unread / mentioned channels, like Discord
            java.util.Set<String> folded = app.prefs.collapsed();
            if (!folded.isEmpty()) {
                List<Channel> kept = new ArrayList<>();
                boolean inFolded = false;
                for (Channel c : rows) {
                    if (c.type == Channel.GUILD_CATEGORY) { inFolded = folded.contains(c.id); kept.add(c); continue; }
                    if (!inFolded || (!c.muted && c.isUnread()) || c.mentionCount > 0
                            || (c.isVoice() && !g.voiceIn(c.id).isEmpty())) kept.add(c);
                }
                rows = kept;
            }
            rows = withVoiceUsers(g, rows);
        }
        channelAdapter.set(rows);
        int fixed = 0;
        for (Channel c : rows) if (c == FRIENDS_ROW || c == REQUESTS_ROW) fixed++;
        if (rows.size() > fixed) empty.setVisibility(View.GONE);
        else {
            empty.setVisibility(View.VISIBLE);
            if (!store.ready) empty.setText(app.isNetworkUp() ? "Connecting to Discord…" : "No network connection.\nWaiting for Wi-Fi or mobile data…");
            else if (g != null && g.unavailable) empty.setText("This server is temporarily unavailable.");
            else empty.setText(g == null ? "No direct messages yet." : "No text channels you can see.");
        }
    }

    /**
     * "Hide muted channels" and opt-in channels (Browse channels with "Show all channels" off):
     * drop those rows, but never one with a mention for me, and drop categories left empty.
     */
    private List<Channel> filterHidden(Guild g, List<Channel> rows) {
        com.fivecord.model.NotifySettings ns = store.notifySettings(g.id);
        boolean optIn = ServerActivity.optInOn(ns);
        if (!ns.hideMutedChannels && !optIn) return rows;
        List<Channel> out = new ArrayList<>();
        Channel cat = null;
        for (Channel c : rows) {
            if (c.type == Channel.GUILD_CATEGORY) { cat = c; continue; }
            boolean keep = c.mentionCount > 0;
            if (!keep) {
                boolean hiddenMuted = ns.hideMutedChannels && c.muted;
                boolean notFollowed = optIn && !c.isThread() && !ServerActivity.following(ns, c)
                        && !(c.parentId != null && ServerActivity.following(ns, store.channel(c.parentId) != null ? store.channel(c.parentId) : c));
                keep = !hiddenMuted && !notFollowed;
                if (c.isThread()) keep = !hiddenMuted;
            }
            if (!keep) continue;
            if (cat != null && (c.parentId != null && c.parentId.equals(cat.id))) { out.add(cat); cat = null; }
            out.add(c);
        }
        return out;
    }

    /** Row type for someone sitting in a voice channel (shown under the channel). */
    static final int VOICE_USER = -2;

    /** Adds a row per person under each voice channel. Unknown names are looked up once. */
    private List<Channel> withVoiceUsers(Guild g, List<Channel> rows) {
        if (g.voice.isEmpty()) return rows;
        List<Channel> out = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        for (Channel c : rows) {
            out.add(c);
            if (!c.isVoice()) continue;
            for (Guild.Voice v : g.voiceIn(c.id)) {
                Channel r = new Channel();
                r.type = VOICE_USER;
                r.id = v.userId;
                r.guildId = g.id;
                r.parentId = c.id;
                User u = v.user != null ? v.user : store.knownUser(v.userId);
                Store.Member mem = store.member(g.id, v.userId);
                String nick = mem != null && mem.nick != null ? mem.nick : v.nick;
                r.name = nick != null ? nick : u != null ? u.displayName() : "Someone";
                if (u == null && mem == null) unknown.add(v.userId);
                r.icon = u != null ? u.avatarOrDefault(64) : null;
                r.topic = (v.deaf ? "d" : "") + (v.mute ? "m" : "") + (v.video ? "v" : "") + (v.stream ? "s" : "");
                out.add(r);
            }
        }
        if (!unknown.isEmpty()) app.gateway.requestMembers(g.id, unknown);
        return out;
    }

    private void updateStatus() {
        String s = statusText(app);
        status.setText(s);
        status.setVisibility(s == null ? View.GONE : View.VISIBLE);
        if (store.me != null) {
            // "● Idle · custom status" under the app name; tap the profile icon to change it
            String custom = Store.customStatusText(store.myCustomText, store.myCustomEmoji);
            String st = StatusSheet.label(store.myStatus);
            CharSequence sb = com.fivecord.util.Dot.prefix(this, "invisible".equals(store.myStatus)
                    ? MembersActivity.statusColor("offline") : MembersActivity.statusColor(store.myStatus), 8,
                    custom != null ? custom : store.me.username + " · " + st);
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
        if (item.getItemId() == R.id.action_reminders) { startActivity(new Intent(this, SavedActivity.class)); return true; }
        if (item.getItemId() == R.id.action_bookmarks) { startActivity(new Intent(this, BookmarksActivity.class)); return true; }
        if (item.getItemId() == R.id.action_profile) {
            if (store.me != null) StatusSheet.show(this);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    // ---- adapters ----------------------------------------------------------

    /** A row in the server strip: Direct Messages (both null), a server, or a folder header. */
    static final class GRow {
        Guild guild;
        Store.Folder folder;
        /** Folder this server is shown inside (open folder), or null. */
        Store.Folder in;
    }

    private final class GuildAdapter extends BaseAdapter {
        private final List<GRow> rows = new ArrayList<>();

        private void build() {
            rows.clear();
            rows.add(new GRow());
            java.util.Set<String> open = app.prefs.openFolders();
            java.util.Set<String> placed = new java.util.HashSet<>();
            java.util.Set<String> foldered = new java.util.HashSet<>();
            for (Store.Folder f : store.folders) if (f.isFolder()) foldered.addAll(f.guildIds);
            for (Guild g : store.guilds) {
                if (placed.contains(g.id)) continue;
                Store.Folder f = foldered.contains(g.id) ? store.folderOf(g.id) : null;
                if (f == null) {
                    GRow r = new GRow();
                    r.guild = g;
                    rows.add(r);
                    placed.add(g.id);
                    continue;
                }
                GRow fr = new GRow();
                fr.folder = f;
                rows.add(fr);
                boolean isOpen = open.contains(f.id);
                for (String id : f.guildIds) {
                    Guild x = store.guild(id);
                    if (x == null || placed.contains(id)) continue;
                    placed.add(id);
                    if (!isOpen) continue;
                    GRow r = new GRow();
                    r.guild = x;
                    r.in = f;
                    rows.add(r);
                }
            }
        }

        @Override public void notifyDataSetChanged() { build(); super.notifyDataSetChanged(); }
        @Override public int getCount() { if (rows.isEmpty()) build(); return rows.size(); }
        @Override public GRow getItem(int p) { return rows.get(p); }
        @Override public long getItemId(int p) { return p; }

        @Override public View getView(int pos, View v, ViewGroup parent) {
            if (v == null) v = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_guild, parent, false);
            TextView initials = (TextView) v.findViewById(R.id.initials);
            ImageView icon = (ImageView) v.findViewById(R.id.icon);
            View frame = v.findViewById(R.id.icon_frame);
            View pill = v.findViewById(R.id.pill);
            TextView badge = (TextView) v.findViewById(R.id.badge);
            GRow row = getItem(pos);
            Guild g = row.guild;
            boolean selected;
            int mentions;
            boolean unread;
            frame.setAlpha(1f);
            initials.setCompoundDrawablesWithIntrinsicBounds(0, 0, 0, 0);
            Store.Folder band = row.folder != null && app.prefs.openFolders().contains(row.folder.id) ? row.folder : row.in;
            v.setBackgroundColor(band != null ? com.fivecord.util.Palette.alpha(folderColor(band), 0x30) : 0);
            v.setTag(row.folder != null ? "folder_" + row.folder.id : g != null ? "guild_" + g.id : "guild_dms");
            if (row.folder != null) {
                Store.Folder f = row.folder;
                boolean isOpen = app.prefs.openFolders().contains(f.id);
                selected = false;
                mentions = 0;
                unread = false;
                List<String> urls = new ArrayList<>(), labels = new ArrayList<>();
                for (String id : f.guildIds) {
                    Guild x = store.guild(id);
                    if (x == null) continue;
                    mentions += store.guildMentions(x);
                    unread |= store.guildUnread(x);
                    if (urls.size() < 4) { urls.add(x.iconUrl(64)); labels.add(x.initials()); }
                }
                initials.setText("");
                int fc = folderColor(f);
                if (isOpen) {
                    icon.setTag(R.id.tag_image_url, null);
                    icon.setScaleType(ImageView.ScaleType.CENTER);
                    icon.setImageDrawable(Icons.get(MainActivity.this, R.drawable.mi_folder, fc, 26));
                    frame.setBackground(com.fivecord.util.Palette.drawable(R.drawable.guild_bg));
                } else {
                    icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    app.images.loadGrid(icon, urls, labels, (int) (52 * density));
                    android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
                    gd.setCornerRadius(16 * density);
                    gd.setColor(com.fivecord.util.Palette.alpha(fc, 0x66));
                    frame.setBackground(gd);
                }
                v.setContentDescription("Folder " + folderName(f));
                boolean holdsSel = !isOpen && selectedGuild != null && f.guildIds.contains(selectedGuild);
                pill.setVisibility(!isOpen && (unread || holdsSel) ? View.VISIBLE : View.GONE);
                ViewGroup.LayoutParams lp = pill.getLayoutParams();
                lp.height = (int) ((holdsSel ? 36 : 10) * density);
                pill.setLayoutParams(lp);
                badge.setVisibility(!isOpen && mentions > 0 ? View.VISIBLE : View.GONE);
                badge.setText(mentions > 99 ? "99+" : String.valueOf(mentions));
                return v;
            }
            if (g == null) {
                selected = selectedGuild == null;
                initials.setText("");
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

    private static void sizeAvatar(View frame, View img, int f, int i) {
        ViewGroup.LayoutParams a = frame.getLayoutParams(), b = img.getLayoutParams();
        if (a.width == f && b.width == i) return;
        a.width = a.height = f;
        b.width = b.height = i;
        frame.setLayoutParams(a);
        img.setLayoutParams(b);
    }

    /** The folder's color, or Discord's default blurple-ish folder color in the theme's accent. */
    private static int folderColor(Store.Folder f) {
        return f.color != 0 ? f.color : com.fivecord.util.Palette.get().accent;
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
            v.setTag(null);
            if (c == FRIENDS_ROW || c == REQUESTS_ROW) {
                boolean req = c == REQUESTS_ROW;
                v.setTag(req ? "row_requests" : "row_friends");
                v.setMinimumHeight((int) (52 * density));
                v.setPadding((int) (12 * density), 0, (int) (12 * density), 0);
                avatarFrame.setVisibility(View.GONE);
                sub.setVisibility(View.GONE);
                name.setText(c.name);
                name.setTextSize(17);
                name.setAlpha(1f);
                name.setTypeface(null, Typeface.BOLD);
                name.setTextColor(com.fivecord.util.Palette.c(R.color.text_bright));
                Icons.left(name, req ? R.drawable.mi_mail : R.drawable.mi_people, com.fivecord.util.Palette.c(R.color.text_bright), 22);
                name.setCompoundDrawablePadding((int) (14 * density));
                int n = req ? store.messageRequests(false).size() : store.incomingRequests();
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
            if (c.type == VOICE_USER) {
                v.setMinimumHeight((int) (36 * density));
                v.setPadding((int) (40 * density), 0, (int) (12 * density), 0);
                name.setTextSize(15);
                name.setAlpha(1f);
                name.setTypeface(null, Typeface.NORMAL);
                name.setTextColor(com.fivecord.util.Palette.c(R.color.text));
                name.setText(c.name);
                String f = c.topic == null ? "" : c.topic;
                int ic = f.contains("d") ? R.drawable.mi_headset_off : f.contains("m") ? R.drawable.mi_mic_off : 0;
                if (ic != 0) {
                    name.setCompoundDrawablesWithIntrinsicBounds(null, null, Icons.get(MainActivity.this, ic, com.fivecord.util.Palette.get().textMuted, 16), null);
                    name.setCompoundDrawablePadding((int) (6 * density));
                }
                sub.setVisibility(f.contains("s") ? View.VISIBLE : View.GONE);
                sub.setText("LIVE");
                badge.setVisibility(View.GONE);
                avatarFrame.setVisibility(View.VISIBLE);
                int px = (int) (24 * density);
                sizeAvatar(avatarFrame, avatar, px + (int) (2 * density), px);
                if (c.icon != null) app.images.load(avatar, c.icon, px, px, true);
                else { avatar.setTag(R.id.tag_image_url, null); avatar.setImageResource(R.drawable.guild_bg); }
                v.setTag("voice_user_" + c.id);
                return v;
            }
            v.setTag(null);
            sizeAvatar(avatarFrame, avatar, (int) (40 * density), (int) (36 * density));
            v.setMinimumHeight((int) (52 * density));
            v.setPadding((int) (12 * density), 0, (int) (12 * density), 0);
            boolean unread = c.isUnread() && !c.muted;
            name.setTextSize(17);
            name.setTypeface(null, unread || c.mentionCount > 0 ? Typeface.BOLD : Typeface.NORMAL);
            name.setTextColor(com.fivecord.util.Palette.c(unread || c.mentionCount > 0 ? R.color.text_bright : R.color.text_muted));
            name.setAlpha(c.muted ? 0.5f : 1f);
            if (c.isPrivate()) {
                name.setText(c.type == Channel.DM && !c.recipients.isEmpty() ? c.recipients.get(0).shownName() : c.title());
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
                    int icon = c.isForum() ? R.drawable.mi_forum : c.type == Channel.GUILD_ANNOUNCEMENT ? R.drawable.mi_campaign
                            : c.type == Channel.GUILD_VOICE ? R.drawable.mi_volume_up : c.type == Channel.GUILD_STAGE ? R.drawable.mi_mic : R.drawable.mi_tag;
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
