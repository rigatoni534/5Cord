package com.fivecord;

import android.util.LruCache;

import com.fivecord.model.Channel;
import com.fivecord.model.Emoji;
import com.fivecord.model.Guild;
import com.fivecord.model.Message;
import com.fivecord.model.Role;
import com.fivecord.model.Sticker;
import com.fivecord.model.User;
import com.fivecord.util.Perms;
import com.fivecord.util.Snowflake;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * In-memory client state. MAIN THREAD ONLY: the gateway parses on its own
 * thread and posts fully-built objects here.
 */
public final class Store {
    public enum ConnState { DISCONNECTED, CONNECTING, CONNECTED }

    /** Override what you need. All callbacks on the main thread. */
    public static abstract class Listener {
        public void onStateChanged() {}
        public void onGuildsChanged() {}
        public void onChannelsChanged(String guildId) {}
        public void onUnreadChanged() {}
        public void onMessageCreate(Message m) {}
        public void onMessageUpdate(Message m, boolean hasContent) {}
        public void onMessageDelete(String channelId, String messageId) {}
        public void onMembersLoaded(String guildId) {}
        /** kind: REACTION_ADD / REMOVE / REMOVE_ALL / REMOVE_EMOJI. emoji null for REMOVE_ALL. */
        public void onReaction(String channelId, String messageId, Emoji emoji, String userId, int kind, boolean burst, int[] burstColors) {}
        public void onEmojisChanged(String guildId) {}
        public void onMemberList(String guildId) {}
        public void onPresence(String userId) {}
        public void onTyping(String channelId) {}
        public void onRelationships() {}
        public void onChannelCounts(String channelId) {}
        public void onPollVote(String channelId, String messageId, int answerId, String userId, boolean add) {}
        /** INTERACTION_SUCCESS / FAILURE / MODAL_CREATE (bot buttons, slash commands). */
        public void onInteraction(String event, org.json.JSONObject d) {}
    }

    public void interaction(String event, org.json.JSONObject d) {
        for (Listener l : listeners) l.onInteraction(event, d);
    }

    /** A friend, blocked user or friend request (Discord "relationship"). */
    public static final class Relationship {
        public static final int FRIEND = 1, BLOCKED = 2, INCOMING = 3, OUTGOING = 4;
        public String id;
        public int type;
        public User user;
        public String nickname;
        public String name() { return nickname != null ? nickname : user != null ? user.displayName() : id; }
    }

    /** One row of a server's member sidebar: a group header (role/online/offline) or a member. */
    public static final class ListItem {
        public String groupId;   // header: role id, "online" or "offline"
        public int groupCount;
        public User user;        // member (null for headers)
        public String nick;
        public List<String> roles;
        public String status;    // online / idle / dnd / offline
        public String activity;  // custom status or "Playing …"
        public boolean isHeader() { return user == null; }
    }

    public static final class MemberList {
        public String guildId, listId;
        public int memberCount, onlineCount;
        public final List<ListItem> items = new ArrayList<>();
    }

    /** A parsed GUILD_MEMBER_LIST_UPDATE operation. */
    public static final class ListOp {
        public String op;            // SYNC, INSERT, UPDATE, DELETE, INVALIDATE
        public int index, start, end;
        public List<ListItem> items; // SYNC
        public ListItem item;        // INSERT / UPDATE
    }

    public static final int REACTION_ADD = 0, REACTION_REMOVE = 1, REACTION_REMOVE_ALL = 2, REACTION_REMOVE_EMOJI = 3;

    /** A server folder from Discord's settings. id null = a server that's not in a folder. */
    public static final class Folder {
        public String id, name;
        public int color;   // 0 = default
        public final List<String> guildIds = new ArrayList<>();
        public boolean isFolder() { return id != null && !"null".equals(id); }
    }

    public static final class Member {
        public String nick;
        public List<String> roles;
    }

    public static final class ReadyData {
        public User me;
        public String sessionId;
        public final List<Guild> guilds = new ArrayList<>();
        public final List<Channel> privates = new ArrayList<>();
        public final Map<String, String[]> readStates = new HashMap<>(); // channel -> {lastId, mentions}
        public final Map<String, Boolean> mutedGuilds = new HashMap<>();
        public final Map<String, Boolean> mutedChannels = new HashMap<>();
        public final Map<String, com.fivecord.model.NotifySettings> notify = new HashMap<>();
        public final List<String> guildOrder = new ArrayList<>();
        public final List<Folder> folders = new ArrayList<>();
        public final List<Relationship> relationships = new ArrayList<>();
        public final Map<String, String> presences = new HashMap<>();   // user -> status
        public final Map<String, String> activities = new HashMap<>();  // user -> activity text
        public String status;                                           // my status, null = unknown
        public String customText, customEmoji;
        public org.json.JSONObject settings;
    }

    public User me;
    public ConnState state = ConnState.DISCONNECTED;
    public String stateDetail;
    public boolean ready;
    /** Showing the offline copy of the last READY until the live one arrives. */
    public boolean fromCache;
    public final List<Guild> guilds = new ArrayList<>();
    public final List<Channel> privates = new ArrayList<>();
    private final Map<String, Guild> guildMap = new HashMap<>();
    private final Map<String, Channel> channelMap = new HashMap<>();
    private final LruCache<String, Member> members = new LruCache<>(3000);
    private final Map<String, String[]> pendingReadStates = new HashMap<>();
    private final Map<String, Boolean> mutedChannels = new HashMap<>();
    private final Map<String, Boolean> mutedGuilds = new HashMap<>();
    private final Map<String, com.fivecord.model.NotifySettings> notify = new HashMap<>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Map<String, MemberList> memberLists = new HashMap<>();
    /** Last known presence status by user id (online/idle/dnd/offline). */
    private final Map<String, String> presences = new HashMap<>();
    private final Map<String, String> activities = new HashMap<>();
    /** Friends, blocked users and requests by user id, in arrival order. */
    public final Map<String, Relationship> relationships = new java.util.LinkedHashMap<>();
    /** Discord's own user settings (privacy etc.) as last received; never null. */
    public org.json.JSONObject settings = new org.json.JSONObject();

    public void settingsUpdate(org.json.JSONObject changed) {
        java.util.Iterator<String> it = changed.keys();
        while (it.hasNext()) {
            String k = it.next();
            try { settings.put(k, changed.get(k)); } catch (Exception ignored) {}
        }
        if (changed.has("guild_folders")) {
            folders.clear();
            folders.addAll(com.fivecord.net.Gateway.folders(changed.optJSONArray("guild_folders")));
            List<String> order = new ArrayList<>();
            for (Folder f : folders) order.addAll(f.guildIds);
            orderGuilds(order);
            for (Listener l : listeners) l.onGuildsChanged();
        }
    }

    /** Server folders as Discord has them (may be empty: then every server stands alone). */
    public final List<Folder> folders = new ArrayList<>();

    /** The folder a server is in, or null. */
    public Folder folderOf(String guildId) {
        for (Folder f : folders) if (f.isFolder() && f.guildIds.contains(guildId)) return f;
        return null;
    }

    /** VOICE_STATE_UPDATE: someone joined, moved, muted or left (channelId null). */
    /** Something about a server's channels changed (e.g. a stage went live): redraw them. */
    public void channelsChanged(String guildId) {
        for (Listener l : listeners) l.onChannelsChanged(guildId);
    }

    public void voiceState(String guildId, Guild.Voice v) {
        Guild g = guildMap.get(guildId);
        if (g == null) return;
        if (v.user != null) rememberUser(v.user);
        if (v.channelId == null) g.voice.remove(v.userId); else g.voice.put(v.userId, v);
        for (Listener l : listeners) l.onChannelsChanged(guildId);
    }

    /** A user we've seen anywhere (members, DMs, friends), or null. */
    public User knownUser(String id) {
        if (id == null) return null;
        if (me != null && id.equals(me.id)) return me;
        User u = knownUsers.get(id);
        if (u != null) return u;
        Relationship r = relationships.get(id);
        return r != null ? r.user : null;
    }

    /** My own status (online / idle / dnd / invisible) and custom status. */
    public String myStatus = "online";
    public String myCustomText, myCustomEmoji;
    /** Channel currently on screen (no unread/mention increments). */
    public String openChannelId;

    public void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    public void removeListener(Listener l) { listeners.remove(l); }

    public Guild guild(String id) { return id == null ? null : guildMap.get(id); }
    public Channel channel(String id) { return id == null ? null : channelMap.get(id); }

    public void setState(ConnState s, String detail) {
        state = s;
        stateDetail = detail;
        for (Listener l : listeners) l.onStateChanged();
    }

    public void clear() {
        me = null;
        ready = false;
        fromCache = false;
        guilds.clear();
        privates.clear();
        guildMap.clear();
        channelMap.clear();
        members.evictAll();
        pendingReadStates.clear();
        mutedChannels.clear();
        mutedGuilds.clear();
        notify.clear();
        relationships.clear();
        folders.clear();
        presences.clear();
        activities.clear();
        myStatus = "online";
        settings = new org.json.JSONObject();
        myCustomText = myCustomEmoji = null;
        openChannelId = null;
        state = ConnState.DISCONNECTED;
        for (Listener l : listeners) { l.onGuildsChanged(); l.onStateChanged(); }
    }

    // ---- gateway application ------------------------------------------

    /** The saved READY: same as a live one, but the connection state stays as it is. */
    public void applyCached(ReadyData r) { applyReady(r, true); }

    public void applyReady(ReadyData r) { applyReady(r, false); }

    private void applyReady(ReadyData r, boolean cached) {
        fromCache = cached;
        me = r.me;
        guilds.clear();
        privates.clear();
        guildMap.clear();
        channelMap.clear();
        pendingReadStates.clear();
        pendingReadStates.putAll(r.readStates);
        mutedGuilds.clear();
        mutedGuilds.putAll(r.mutedGuilds);
        mutedChannels.clear();
        mutedChannels.putAll(r.mutedChannels);
        notify.clear();
        notify.putAll(r.notify);
        for (Guild g : r.guilds) addGuildInternal(g);
        orderGuilds(r.guildOrder);
        folders.clear();
        folders.addAll(r.folders);
        for (Channel c : r.privates) { addChannelInternal(c); privates.add(c); }
        sortPrivates();
        relationships.clear();
        for (Relationship x : r.relationships) relationships.put(x.id, x);
        syncNicks();
        presences.putAll(r.presences);
        activities.putAll(r.activities);
        if (r.status != null) { myStatus = r.status; myCustomText = r.customText; myCustomEmoji = r.customEmoji; }
        if (r.settings != null) settings = r.settings;
        ready = true;
        if (!cached) {
            state = ConnState.CONNECTED;
            stateDetail = null;
        }
        for (Listener l : listeners) { l.onStateChanged(); l.onGuildsChanged(); l.onUnreadChanged(); l.onRelationships(); }
    }

    // ---- friends & presence --------------------------------------------------------

    /** READY_SUPPLEMENTAL: presences of friends and server members. */
    public void presencesLoaded(Map<String, String> status, Map<String, String> acts) {
        presences.putAll(status);
        for (Map.Entry<String, String> e : status.entrySet()) {
            String a = acts.get(e.getKey());
            if (a != null) activities.put(e.getKey(), a); else activities.remove(e.getKey());
        }
        for (Listener l : listeners) { l.onPresence(null); l.onRelationships(); }
    }

    public void relationshipAdd(Relationship r) {
        Relationship old = relationships.get(r.id);
        if (old != null && r.user == null) r.user = old.user;
        if (r.user == null) for (Channel c : privates) for (User u : c.recipients) if (u.id.equals(r.id)) r.user = u;
        relationships.put(r.id, r);
        syncNicks();
        for (Listener l : listeners) l.onRelationships();
    }

    public void relationshipRemove(String id) {
        if (relationships.remove(id) != null) { syncNicks(); for (Listener l : listeners) l.onRelationships(); }
    }

    /** User.friendNicks mirrors the relationships' nicknames. */
    private void syncNicks() {
        User.friendNicks.clear();
        for (Relationship r : relationships.values()) if (r.nickname != null && r.nickname.length() > 0) User.friendNicks.put(r.id, r.nickname);
    }

    /** RELATIONSHIP_UPDATE: only the nickname (or type) changes. */
    public void relationshipUpdate(String id, int type, String nickname) {
        Relationship r = relationships.get(id);
        if (r == null) return;
        if (type > 0) r.type = type;
        r.nickname = nickname;
        syncNicks();
        for (Listener l : listeners) l.onRelationships();
    }

    public Relationship relationship(String userId) { return userId == null ? null : relationships.get(userId); }

    public List<Relationship> relationships(int type) {
        List<Relationship> out = new ArrayList<>();
        for (Relationship r : relationships.values()) if (r.type == type) out.add(r);
        return out;
    }

    public int incomingRequests() {
        int n = 0;
        for (Relationship r : relationships.values()) if (r.type == Relationship.INCOMING) n++;
        return n;
    }

    /** My status or custom status changed (here or on another device). */
    public void myStatus(String status, String customText, String customEmoji) {
        if (status != null) myStatus = status;
        myCustomText = customText;
        myCustomEmoji = customEmoji;
        for (Listener l : listeners) l.onPresence(me != null ? me.id : null);
    }

    /** "🙂 Working" from the custom status parts, or null. */
    public static String customStatusText(String text, String emoji) {
        String s = ((emoji != null ? emoji : "") + " " + (text != null ? text : "")).trim();
        return s.isEmpty() ? null : s;
    }

    private void orderGuilds(final List<String> order) {
        if (order.isEmpty()) return;
        final Map<String, Integer> idx = new HashMap<>();
        for (int i = 0; i < order.size(); i++) idx.put(order.get(i), i);
        Collections.sort(guilds, new Comparator<Guild>() {
            @Override public int compare(Guild a, Guild b) {
                Integer x = idx.get(a.id), y = idx.get(b.id);
                // guilds not in the folder list go on top, newest first (as the official client does)
                if (x == null && y == null) return Snowflake.compare(b.id, a.id);
                if (x == null) return -1;
                if (y == null) return 1;
                return x - y;
            }
        });
    }

    private void addGuildInternal(Guild g) {
        Guild old = guildMap.get(g.id);
        if (old != null) {
            if (g.myRoles == null) { g.myRoles = old.myRoles; g.myNick = old.myNick; }
            for (Channel c : old.channels) channelMap.remove(c.id);
            for (Channel c : old.threads) channelMap.remove(c.id);
            int i = guilds.indexOf(old);
            guilds.set(i, g);
        } else {
            guilds.add(g);
        }
        guildMap.put(g.id, g);
        Boolean gm = mutedGuilds.get(g.id);
        g.muted = gm != null && gm;
        for (Channel c : g.channels) addChannelInternal(c);
        for (Channel c : g.threads) addChannelInternal(c);
        recomputePerms(g);
    }

    private void addChannelInternal(Channel c) {
        Channel old = channelMap.get(c.id);
        if (old != null) {
            if (c.lastReadId == null) c.lastReadId = old.lastReadId;
            c.mentionCount = old.mentionCount;
            if (c.recipients.isEmpty()) c.recipients.addAll(old.recipients);
        }
        String[] rs = pendingReadStates.remove(c.id);
        if (rs != null) {
            c.lastReadId = rs[0];
            try { c.mentionCount = Integer.parseInt(rs[1]); } catch (Exception ignored) {}
        }
        if (c.lastReadId == null && c.lastMessageId != null && old == null) {
            // No read state = never visited; treat as read so everything doesn't light up.
            c.lastReadId = c.lastMessageId;
        }
        Boolean cm = mutedChannels.get(c.id);
        c.muted = cm != null && cm;
        channelMap.put(c.id, c);
    }

    /** Server-wide permissions of the current user (-1 = unknown yet, treated as allowed). */
    public long guildPerms(Guild g) {
        if (me == null || (g.myRoles == null && !me.id.equals(g.ownerId))) return -1;
        return Perms.base(g, me.id);
    }

    public void recomputePerms(Guild g) {
        if (me == null) return;
        if (g.myRoles == null && !me.id.equals(g.ownerId)) {
            for (Channel c : g.channels) c.myPerms = -1;
            for (Channel c : g.threads) c.myPerms = -1;
            return;
        }
        long base = Perms.base(g, me.id);
        for (Channel c : g.channels) c.myPerms = Perms.channel(g, c, me.id, base);
        for (Channel t : g.threads) t.myPerms = threadPerms(g.channel(t.parentId));
    }

    /** A thread uses its parent's permissions; "send" there means SEND_MESSAGES_IN_THREADS. */
    public static long threadPerms(Channel parent) {
        if (parent == null || parent.myPerms == -1) return -1;
        long p = parent.myPerms;
        if (Perms.has(p, Perms.SEND_MESSAGES_IN_THREADS)) p |= Perms.SEND_MESSAGES;
        else p &= ~Perms.SEND_MESSAGES;
        return p;
    }

    public void guildCreate(Guild g) {
        addGuildInternal(g);
        for (Listener l : listeners) { l.onGuildsChanged(); l.onChannelsChanged(g.id); l.onUnreadChanged(); }
    }

    public void guildUpdate(Guild partial) {
        Guild g = guildMap.get(partial.id);
        if (g == null) return;
        g.name = partial.name;
        g.icon = partial.icon;
        if (partial.ownerId != null) g.ownerId = partial.ownerId;
        g.copyInfo(partial);
        if (!partial.roles.isEmpty()) { g.roles.clear(); g.roles.putAll(partial.roles); }
        if (!partial.emojis.isEmpty()) { g.emojis.clear(); g.emojis.addAll(partial.emojis); }
        if (!partial.stickers.isEmpty()) { g.stickers.clear(); g.stickers.addAll(partial.stickers); }
        recomputePerms(g);
        for (Listener l : listeners) { l.onGuildsChanged(); l.onChannelsChanged(g.id); }
    }

    public void emojisUpdate(String gid, List<Emoji> emojis) {
        Guild g = guildMap.get(gid);
        if (g == null) return;
        g.emojis.clear();
        g.emojis.addAll(emojis);
        for (Listener l : listeners) l.onEmojisChanged(gid);
    }

    public void stickersUpdate(String gid, List<Sticker> stickers) {
        Guild g = guildMap.get(gid);
        if (g == null) return;
        g.stickers.clear();
        g.stickers.addAll(stickers);
        for (Listener l : listeners) l.onEmojisChanged(gid);
    }

    public void reaction(String cid, String mid, Emoji e, String userId, int kind) {
        reaction(cid, mid, e, userId, kind, false, null);
    }

    public void reaction(String cid, String mid, Emoji e, String userId, int kind, boolean burst, int[] colors) {
        for (Listener l : listeners) l.onReaction(cid, mid, e, userId, kind, burst, colors);
    }

    /** Nitro (any tier) lifts the "only this server's static emoji" rule. */
    public boolean hasNitro() { return me != null && me.premiumType > 0; }

    /** Whether the current user may send this custom emoji/sticker in a channel of guildId (null = DM). */
    public boolean canUse(Emoji e, String guildId) {
        if (!e.isCustom()) return true;
        if (!e.available) return false;
        if (hasNitro()) return true;
        return !e.animated && guildId != null && guildId.equals(e.guildId);
    }

    public boolean canUse(Sticker s, String guildId) {
        if (s.guildId == null) return true; // built-in sticker packs
        if (!s.available) return false;
        return hasNitro() || (guildId != null && guildId.equals(s.guildId));
    }

    /** Custom emoji by name for ":name:" typed in a message: this server first, then (Nitro) any. */
    public Emoji findCustomEmoji(String name, String guildId) {
        Guild here = guild(guildId);
        if (here != null) for (Emoji e : here.emojis) if (e.name.equals(name) && canUse(e, guildId)) return e;
        if (!hasNitro()) return null;
        for (Guild g : guilds) for (Emoji e : g.emojis) if (e.name.equals(name) && e.available) return e;
        return null;
    }

    public void guildDelete(String id, boolean unavailable) {
        Guild g = guildMap.get(id);
        if (g == null) return;
        if (unavailable) g.unavailable = true;
        else {
            guilds.remove(g);
            guildMap.remove(id);
            for (Channel c : g.channels) channelMap.remove(c.id);
        }
        for (Listener l : listeners) { l.onGuildsChanged(); l.onUnreadChanged(); }
    }

    public void roleUpdate(String guildId, Role role, String deletedId) {
        Guild g = guildMap.get(guildId);
        if (g == null) return;
        if (deletedId != null) g.roles.remove(deletedId);
        if (role != null) g.roles.put(role.id, role);
        recomputePerms(g);
        for (Listener l : listeners) l.onChannelsChanged(guildId);
    }

    public void channelUpsert(Channel c) {
        if (c.isThread()) { threadUpsert(c); return; }
        if (c.guildId != null) {
            Guild g = guildMap.get(c.guildId);
            if (g == null) return;
            Channel old = g.channel(c.id);
            if (old != null) g.channels.remove(old);
            g.channels.add(c);
            addChannelInternal(c);
            recomputePerms(g);
            for (Listener l : listeners) l.onChannelsChanged(g.id);
        } else if (c.isPrivate()) {
            Channel old = channelMap.get(c.id);
            if (old != null) privates.remove(old);
            privates.add(c);
            addChannelInternal(c);
            sortPrivates();
            for (Listener l : listeners) l.onChannelsChanged(null);
        }
    }

    // ---- threads ---------------------------------------------------------------------

    public void threadUpsert(Channel t) {
        Guild g = guildMap.get(t.guildId);
        if (g == null) return;
        Channel old = g.thread(t.id);
        if (old != null) {
            if (!t.joined) t.joined = old.joined; // THREAD_UPDATE doesn't repeat membership
            g.threads.remove(old);
        }
        if (t.archived && !t.joined) { channelMap.remove(t.id); notifyChannels(g.id); return; }
        g.threads.add(t);
        addChannelInternal(t);
        t.myPerms = me == null ? -1 : threadPerms(g.channel(t.parentId));
        notifyChannels(g.id);
    }

    /** Remember a thread seen in a list (e.g. archived) so the chat can find it and its permissions. */
    public void cacheThread(Channel t) {
        if (channelMap.containsKey(t.id) && guildMap.get(t.guildId) != null && guildMap.get(t.guildId).thread(t.id) != null) return;
        Guild g = guildMap.get(t.guildId);
        addChannelInternal(t);
        t.myPerms = me == null || g == null ? -1 : threadPerms(g.channel(t.parentId));
    }

    /** THREAD_LIST_SYNC: the full set of active threads for some parents. */
    public void threadListSync(String guildId, List<String> parentIds, List<Channel> threads) {
        Guild g = guildMap.get(guildId);
        if (g == null) return;
        for (java.util.Iterator<Channel> it = g.threads.iterator(); it.hasNext(); ) {
            Channel t = it.next();
            if (parentIds == null || parentIds.contains(t.parentId)) { it.remove(); channelMap.remove(t.id); }
        }
        for (Channel t : threads) {
            g.threads.add(t);
            addChannelInternal(t);
            t.myPerms = me == null ? -1 : threadPerms(g.channel(t.parentId));
        }
        notifyChannels(guildId);
    }

    public void threadMembership(String threadId, boolean joined) {
        Channel t = channelMap.get(threadId);
        if (t == null || !t.isThread() || t.joined == joined) return;
        t.joined = joined;
        notifyChannels(t.guildId);
    }

    private void notifyChannels(String guildId) {
        for (Listener l : listeners) l.onChannelsChanged(guildId);
    }

    /** Active threads under a channel, newest activity first. */
    public List<Channel> threadsOf(String parentId, boolean joinedOnly) {
        List<Channel> out = new ArrayList<>();
        Channel parent = channelMap.get(parentId);
        Guild g = parent != null ? guildMap.get(parent.guildId) : null;
        if (g == null) return out;
        for (Channel t : g.threads) {
            if (!parentId.equals(t.parentId) || t.archived || (joinedOnly && !t.joined)) continue;
            out.add(t);
        }
        Collections.sort(out, new Comparator<Channel>() {
            @Override public int compare(Channel a, Channel b) {
                String x = a.lastMessageId != null ? a.lastMessageId : a.id, y = b.lastMessageId != null ? b.lastMessageId : b.id;
                return Snowflake.compare(y, x);
            }
        });
        return out;
    }

    public void channelDelete(String id) {
        Channel c = channelMap.remove(id);
        if (c == null) return;
        if (c.guildId != null) {
            Guild g = guildMap.get(c.guildId);
            if (g != null) { g.channels.remove(c); g.threads.remove(c); }
        } else privates.remove(c);
        for (Listener l : listeners) { l.onChannelsChanged(c.guildId); l.onUnreadChanged(); }
    }

    public void selfMember(String guildId, String nick, List<String> roles) {
        Guild g = guildMap.get(guildId);
        if (g == null) return;
        g.myNick = nick;
        g.myRoles = roles;
        recomputePerms(g);
        for (Listener l : listeners) l.onChannelsChanged(guildId);
    }

    // ---- typing ----------------------------------------------------------------------

    /** Discord shows someone as typing for ~10 s after each TYPING_START. */
    public static final long TYPING_MS = 10000;
    private final Map<String, java.util.LinkedHashMap<String, Long>> typing = new HashMap<>();
    private final Map<String, String> typingNames = new HashMap<>();

    public void typingStart(String channelId, String userId, String name) { typingStart(channelId, userId, name, null, null); }

    /** Someone typing right now, for the bar above the message box. */
    public static final class Typer {
        public String id, name, phrase;
        public User user;
    }

    private final Map<String, String> typingPhrases = new HashMap<>();

    public void typingStart(String channelId, String userId, String name, User user, String phrase) {
        if (me != null && me.id.equals(userId)) return;
        if (user != null) rememberUser(user);
        if (phrase != null) typingPhrases.put(userId, phrase); else typingPhrases.remove(userId);
        java.util.LinkedHashMap<String, Long> t = typing.get(channelId);
        if (t == null) typing.put(channelId, t = new java.util.LinkedHashMap<>());
        t.remove(userId);
        t.put(userId, android.os.SystemClock.uptimeMillis() + TYPING_MS);
        if (name != null) typingNames.put(userId, name);
        for (Listener l : listeners) l.onTyping(channelId);
    }

    private void typingStop(String channelId, String userId) {
        java.util.LinkedHashMap<String, Long> t = typing.get(channelId);
        if (t != null && t.remove(userId) != null) for (Listener l : listeners) l.onTyping(channelId);
    }

    /** People typing in a channel right now, oldest first, with what we know about them. */
    public List<Typer> typers(String channelId) {
        List<Typer> out = new ArrayList<>();
        java.util.LinkedHashMap<String, Long> t = typing.get(channelId);
        if (t == null) return out;
        long now = android.os.SystemClock.uptimeMillis();
        Channel c = channelMap.get(channelId);
        for (java.util.Iterator<Map.Entry<String, Long>> it = t.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Long> e = it.next();
            if (e.getValue() < now) { it.remove(); continue; }
            Typer x = new Typer();
            x.id = e.getKey();
            x.user = knownUser(x.id);
            if (x.user == null && c != null) for (User u : c.recipients) if (u.id.equals(x.id)) x.user = u;
            x.name = typingNames.get(x.id);
            if (x.name == null && x.user != null) x.name = x.user.displayName();
            if (x.name == null) x.name = "Someone";
            x.phrase = typingPhrases.get(x.id);
            out.add(x);
        }
        return out;
    }

    /** Names of people typing in a channel right now, oldest first. */
    public List<String> typingNames(String channelId) {
        List<String> out = new ArrayList<>();
        java.util.LinkedHashMap<String, Long> t = typing.get(channelId);
        if (t == null) return out;
        long now = android.os.SystemClock.uptimeMillis();
        Channel c = channelMap.get(channelId);
        for (java.util.Iterator<Map.Entry<String, Long>> it = t.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Long> e = it.next();
            if (e.getValue() < now) { it.remove(); continue; }
            String name = typingNames.get(e.getKey());
            if (name == null && c != null) for (User u : c.recipients) if (u.id.equals(e.getKey())) name = u.displayName();
            out.add(name != null ? name : "Someone");
        }
        return out;
    }

    public void messageCreate(Message m) {
        if (m.author != null) typingStop(m.channelId, m.author.id);
        Channel c = channelMap.get(m.channelId);
        if (c != null) {
            c.lastMessageId = m.id;
            boolean mine = me != null && m.author != null && me.id.equals(m.author.id);
            if (mine) {
                // sending a message marks the channel read server-side
                c.lastReadId = m.id;
                c.mentionCount = 0;
            } else if (!m.channelId.equals(openChannelId) && (mentionsMe(m) || c.isPrivate())) {
                c.mentionCount++;
            }
            // the open channel is marked read by ChatActivity's ack, which also tells Discord
            if (c.isPrivate() && privates.indexOf(c) != 0) sortPrivates();
        }
        if (m.guildId != null && m.author != null && (m.nick != null || m.memberRoles != null)) {
            Member mem = new Member();
            mem.nick = m.nick;
            mem.roles = m.memberRoles;
            members.put(m.guildId + ":" + m.author.id, mem);
        }
        for (Listener l : listeners) l.onMessageCreate(m);
        if (c != null) for (Listener l : listeners) l.onUnreadChanged();
    }

    // ---- edit history (5Cord-only: Discord doesn't keep old versions) --------------------

    private final java.util.LinkedHashMap<String, List<String[]>> edits = new java.util.LinkedHashMap<String, List<String[]>>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, List<String[]>> e) { return size() > 500; }
    };

    /** Remembers the text a message had before an edit. {@code when} is a label for that version, or null. */
    public void recordEdit(String messageId, String before, String when) {
        List<String[]> l = edits.get(messageId);
        if (l == null) { l = new ArrayList<>(); edits.put(messageId, l); }
        if (!l.isEmpty() && l.get(l.size() - 1)[0].equals(before)) return;
        l.add(new String[] { before == null ? "" : before, when });
        while (l.size() > 20) l.remove(0);
    }

    /** Earlier versions seen, oldest first: {text, label}. */
    public List<String[]> editHistory(String messageId) {
        List<String[]> l = edits.get(messageId);
        return l == null ? new ArrayList<String[]>() : new ArrayList<>(l);
    }

    public void messageUpdate(Message m, boolean hasContent) {
        for (Listener l : listeners) l.onMessageUpdate(m, hasContent);
    }

    public void messageDelete(String channelId, String id) {
        for (Listener l : listeners) l.onMessageDelete(channelId, id);
    }

    public void messageAck(String channelId, String messageId, int mentionCount) {
        Channel c = channelMap.get(channelId);
        if (c == null) return;
        if (Snowflake.compare(messageId, c.lastReadId) >= 0) {
            c.lastReadId = messageId;
            c.mentionCount = Math.max(0, mentionCount);
            for (Listener l : listeners) l.onUnreadChanged();
        }
    }

    public void pollVote(String channelId, String messageId, int answerId, String userId, boolean add) {
        for (Listener l : listeners) l.onPollVote(channelId, messageId, answerId, userId, add);
    }

    /** Mute state changed (by us or another client): applies to the guild or one channel. */
    public void setMuted(String guildId, String channelId, boolean muted) {
        if (channelId != null) {
            if (muted) mutedChannels.put(channelId, true); else mutedChannels.remove(channelId);
            Channel c = channelMap.get(channelId);
            if (c != null) c.muted = muted;
        } else if (guildId != null) {
            if (muted) mutedGuilds.put(guildId, true); else mutedGuilds.remove(guildId);
            Guild g = guildMap.get(guildId);
            if (g != null) g.muted = muted;
        }
        for (Listener l : listeners) { l.onGuildsChanged(); l.onUnreadChanged(); }
    }

    /** My notification settings for a server (never null: defaults when Discord sent none). */
    public com.fivecord.model.NotifySettings notifySettings(String guildId) {
        com.fivecord.model.NotifySettings s = guildId != null ? notify.get(guildId) : null;
        if (s == null) {
            s = new com.fivecord.model.NotifySettings();
            s.guildId = guildId;
            if (guildId != null) notify.put(guildId, s);
        }
        return s;
    }

    /** USER_GUILD_SETTINGS_UPDATE, or our own change: the whole settings object for one server. */
    public void setNotifySettings(com.fivecord.model.NotifySettings s) {
        if (s.guildId == null) return;
        notify.put(s.guildId, s);
        for (Listener l : listeners) { l.onGuildsChanged(); l.onChannelsChanged(s.guildId); }
    }

    /** What notifies in a channel: ALL, MENTIONS or NOTHING. */
    public int notifyLevel(Channel c) {
        if (c == null || c.guildId == null) return com.fivecord.model.NotifySettings.ALL;
        Guild g = guildMap.get(c.guildId);
        String parent = c.parentId;
        // a thread follows its channel, which follows its category
        if (c.isThread() && parent != null) {
            Channel pc = channelMap.get(parent);
            if (pc != null) {
                int own = notifySettings(c.guildId).channelLevels.containsKey(c.id) ? notifySettings(c.guildId).channelLevels.get(c.id) : 3;
                if (own != 3) return own;
                return notifyLevel(pc);
            }
        }
        return notifySettings(c.guildId).effective(c.id, parent, g != null ? g.defaultNotifications : 1);
    }

    /** Group DM members joined or left (CHANNEL_RECIPIENT_ADD / REMOVE). */
    public void recipient(String channelId, User u, boolean added) {
        Channel c = channelMap.get(channelId);
        if (c == null || u == null) return;
        for (int i = c.recipients.size() - 1; i >= 0; i--) if (c.recipients.get(i).id.equals(u.id)) c.recipients.remove(i);
        if (added) c.recipients.add(u);
        for (Listener l : listeners) l.onChannelsChanged(null);
    }

    /** Mark unread: move the read marker back to just before a message. */
    public void markUnreadFrom(String channelId, String beforeId) {
        Channel c = channelMap.get(channelId);
        if (c == null) return;
        c.lastReadId = beforeId;
        for (Listener l : listeners) l.onUnreadChanged();
    }

    /** Locally mark a channel read (after we ack it). */
    public void markRead(Channel c) {
        if (c == null) return;
        c.lastReadId = c.lastMessageId;
        c.mentionCount = 0;
        for (Listener l : listeners) l.onUnreadChanged();
    }

    /** Users seen in member chunks and member lists, for @mention suggestions. */
    private final Map<String, User> knownUsers = new HashMap<>();

    public void rememberUser(User u) {
        if (u != null && u.id != null && knownUsers.size() < 5000) knownUsers.put(u.id, u);
    }

    /** Known members of a server whose name, nickname or username starts with q (case-insensitive). */
    public List<User> searchMembers(String guildId, String q, int max) {
        q = q.toLowerCase(java.util.Locale.ROOT);
        List<User> out = new ArrayList<>();
        for (User u : knownUsers.values()) {
            Member mem = member(guildId, u.id);
            if (mem == null) continue;
            if (matches(q, mem.nick) || matches(q, u.globalName) || matches(q, u.username)) {
                out.add(u);
                if (out.size() >= max) break;
            }
        }
        return out;
    }

    private static boolean matches(String q, String name) {
        return name != null && name.toLowerCase(java.util.Locale.ROOT).startsWith(q);
    }

    public void membersLoaded(String guildId, Map<String, Member> loaded, List<User> users) {
        if (users != null) for (User u : users) rememberUser(u);
        for (Map.Entry<String, Member> e : loaded.entrySet()) members.put(guildId + ":" + e.getKey(), e.getValue());
        if (me != null && loaded.containsKey(me.id)) {
            Member mine = loaded.get(me.id);
            Guild g = guildMap.get(guildId);
            if (g != null && (g.myRoles == null || !g.myRoles.equals(mine.roles))) {
                g.myRoles = mine.roles != null ? mine.roles : new ArrayList<String>();
                g.myNick = mine.nick;
                recomputePerms(g);
                for (Listener l : listeners) l.onChannelsChanged(guildId);
            }
        }
        for (Listener l : listeners) l.onMembersLoaded(guildId);
    }

    public Member member(String guildId, String userId) {
        if (guildId == null || userId == null) return null;
        return members.get(guildId + ":" + userId);
    }

    public MemberList memberList(String guildId) { return memberLists.get(guildId); }

    /** Member and online counts per channel from op 39 (int[]{members, online}). */
    public final Map<String, int[]> channelCounts = new HashMap<>();

    public void channelCounts(String guildId, String channelId, int members, int online) {
        channelCounts.put(channelId, new int[]{members, online});
        for (Listener l : listeners) l.onChannelCounts(channelId);
    }

    /** "1,234 online · 5,678 members" for a guild channel, from whatever counts we have. */
    public String countsText(String guildId, String channelId) {
        int[] c = channelId != null ? channelCounts.get(channelId) : null;
        int members = -1, online = -1;
        if (c != null) { members = c[0]; online = c[1]; }
        MemberList l = guildId != null ? memberLists.get(guildId) : null;
        if (l != null && l.memberCount > 0 && members < 0) { members = l.memberCount; online = l.onlineCount; }
        Guild g = guildId != null ? guildMap.get(guildId) : null;
        if (members < 0 && g != null && g.memberCount > 0) members = g.memberCount;
        if (members < 0) return null;
        java.text.NumberFormat nf = java.text.NumberFormat.getIntegerInstance();
        return (online >= 0 ? nf.format(online) + " online · " : "") + nf.format(members) + (members == 1 ? " member" : " members");
    }

    public void memberListUpdate(String guildId, String listId, int memberCount, int onlineCount, List<ListOp> ops) {
        MemberList l = memberLists.get(guildId);
        if (l == null || !listId.equals(l.listId)) {
            l = new MemberList();
            l.guildId = guildId;
            l.listId = listId;
            memberLists.put(guildId, l);
        }
        l.memberCount = memberCount;
        l.onlineCount = onlineCount;
        List<ListItem> it = l.items;
        for (ListOp op : ops) {
            switch (op.op) {
                case "SYNC":
                    while (it.size() < op.start) it.add(null);
                    for (int i = 0; i < op.items.size(); i++) {
                        int at = op.start + i;
                        if (at < it.size()) it.set(at, op.items.get(i)); else it.add(op.items.get(i));
                    }
                    break;
                case "INSERT":
                    if (op.index <= it.size()) it.add(op.index, op.item); else { while (it.size() < op.index) it.add(null); it.add(op.item); }
                    break;
                case "UPDATE":
                    if (op.index < it.size()) it.set(op.index, op.item);
                    break;
                case "DELETE":
                    if (op.index < it.size()) it.remove(op.index);
                    break;
                case "INVALIDATE":
                    for (int i = op.start; i <= op.end && i < it.size(); i++) it.set(i, null);
                    break;
                default:
            }
        }
        // what the list says about members is useful elsewhere (nicknames, role colours, presence)
        for (ListItem x : it) {
            if (x == null || x.user == null) continue;
            Member mem = new Member();
            mem.nick = x.nick;
            mem.roles = x.roles;
            members.put(guildId + ":" + x.user.id, mem);
            rememberUser(x.user);
            if (x.status != null) presences.put(x.user.id, x.status);
            if (x.activity != null) activities.put(x.user.id, x.activity); else activities.remove(x.user.id);
        }
        for (Listener li : listeners) li.onMemberList(guildId);
    }

    public String presence(String userId) {
        if (me != null && me.id.equals(userId)) return "invisible".equals(myStatus) ? "offline" : myStatus;
        String s = presences.get(userId);
        return s != null ? s : "offline";
    }

    public String activity(String userId) { return activities.get(userId); }

    public void presenceUpdate(String userId, String status, String activity) {
        presences.put(userId, status);
        if (activity != null) activities.put(userId, activity); else activities.remove(userId);
        for (Listener l : listeners) l.onPresence(userId);
    }

    public boolean hasMember(String guildId, String userId) { return member(guildId, userId) != null; }

    /** Name to show for an author: guild nick > global name > username. */
    public String displayName(String guildId, User u, String msgNick) {
        if (u == null) return "unknown";
        if (msgNick != null) return msgNick;
        if (guildId == null) return u.shownName();
        Member mem = member(guildId, u.id);
        if (mem != null && mem.nick != null) return mem.nick;
        return u.displayName();
    }

    /** Role colour of the highest coloured role, or 0. */
    public int roleColor(String guildId, String userId, List<String> msgRoles) {
        Guild g = guild(guildId);
        if (g == null) return 0;
        List<String> roles = msgRoles;
        if (roles == null) {
            Member mem = member(guildId, userId);
            if (mem != null) roles = mem.roles;
        }
        if (roles == null) return 0;
        Role best = null;
        for (String rid : roles) {
            Role r = g.roles.get(rid);
            if (r != null && r.color != 0 && (best == null || r.position > best.position)) best = r;
        }
        return best == null ? 0 : (0xFF000000 | best.color);
    }

    public boolean mentionsMe(Message m) {
        com.fivecord.model.NotifySettings ns = m.guildId != null ? notify.get(m.guildId) : null;
        return mentionsMe(m, ns != null && ns.suppressEveryone, ns != null && ns.suppressRoles);
    }

    /** With the server's "Suppress @everyone and @here" / "Suppress all role @mentions" switches. */
    public boolean mentionsMe(Message m, boolean suppressEveryone, boolean suppressRoles) {
        if (me == null) return false;
        if (m.mentionIds.contains(me.id)) return true;
        if (m.mentionEveryone && !suppressEveryone) return true;
        if (!suppressRoles && m.guildId != null && !m.mentionRoles.isEmpty()) {
            Guild g = guildMap.get(m.guildId);
            if (g != null && g.myRoles != null) for (String r : m.mentionRoles) if (g.myRoles.contains(r)) return true;
        }
        return false;
    }

    // ---- derived views --------------------------------------------------

    public void sortPrivates() {
        Collections.sort(privates, new Comparator<Channel>() {
            @Override public int compare(Channel a, Channel b) {
                String x = a.lastMessageId != null ? a.lastMessageId : a.id;
                String y = b.lastMessageId != null ? b.lastMessageId : b.id;
                return Snowflake.compare(y, x);
            }
        });
    }

    public static boolean canView(Channel c) {
        return c.myPerms == -1 || Perms.has(c.myPerms, Perms.VIEW_CHANNEL);
    }

    /** Text channels grouped under categories, hidden ones removed. Categories are entries with type 4. */
    public List<Channel> channelRows(Guild g) {
        List<Channel> cats = new ArrayList<>();
        Map<String, List<Channel>> byParent = new HashMap<>();
        for (Channel c : g.channels) {
            if (c.type == Channel.GUILD_CATEGORY) { cats.add(c); continue; }
            if (!(c.isText() || c.isForum() || c.isVoice()) || !canView(c)) continue;
            String p = c.parentId == null ? "" : c.parentId;
            List<Channel> l = byParent.get(p);
            if (l == null) { l = new ArrayList<>(); byParent.put(p, l); }
            l.add(c);
        }
        Comparator<Channel> pos = new Comparator<Channel>() {
            @Override public int compare(Channel a, Channel b) {
                // voice channels go below the text ones, as on Discord
                if (a.isVoice() != b.isVoice()) return a.isVoice() ? 1 : -1;
                if (a.position != b.position) return a.position < b.position ? -1 : 1;
                return Snowflake.compare(a.id, b.id);
            }
        };
        Collections.sort(cats, pos);
        List<Channel> out = new ArrayList<>();
        List<Channel> top = byParent.get("");
        if (top != null) { Collections.sort(top, pos); addWithThreads(out, top); }
        for (Channel cat : cats) {
            List<Channel> kids = byParent.get(cat.id);
            if (kids == null || kids.isEmpty()) continue;
            Collections.sort(kids, pos);
            out.add(cat);
            addWithThreads(out, kids);
        }
        return out;
    }

    /** Channels followed by the threads I've joined in them (forum posts stay inside the forum). */
    private void addWithThreads(List<Channel> out, List<Channel> chans) {
        for (Channel c : chans) {
            out.add(c);
            if (c.isText()) out.addAll(threadsOf(c.id, true));
        }
    }

    public boolean guildUnread(Guild g) {
        if (g.muted) return false;
        for (Channel c : g.channels) if (c.isText() && !c.muted && canView(c) && c.isUnread()) return true;
        return false;
    }

    public int guildMentions(Guild g) {
        int n = 0;
        for (Channel c : g.channels) if (c.isText() && canView(c)) n += c.mentionCount;
        return n;
    }

    public int privateUnreadCount() {
        int n = 0;
        for (Channel c : privates) if (!c.muted && !c.isRequest() && c.isUnread()) n += Math.max(1, c.mentionCount);
        return n;
    }

    // ---- message requests ------------------------------------------------------------

    /** Pending message requests ({@code spam} false) or the Spam folder ({@code spam} true), newest first. */
    public List<Channel> messageRequests(boolean spam) {
        List<Channel> out = new ArrayList<>();
        for (Channel c : privates) if (c.isRequest() && c.spam == spam) out.add(c);
        return out;
    }

    /** After accepting: it becomes a normal DM. */
    public void requestAccepted(String channelId) {
        Channel c = channelMap.get(channelId);
        if (c == null) return;
        c.messageRequest = false;
        c.spam = false;
        for (Listener l : listeners) { l.onChannelsChanged(null); l.onUnreadChanged(); }
    }
}
