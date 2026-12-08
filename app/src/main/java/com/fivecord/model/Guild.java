package com.fivecord.model;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class Guild {
    public String id;
    public String name;
    public String icon;
    public String ownerId;
    public boolean unavailable;
    public boolean muted;
    public int memberCount = -1;
    public final Map<String, Role> roles = new HashMap<>();
    public final List<Channel> channels = new ArrayList<>();
    /** Active threads (READY / GUILD_CREATE / THREAD_* events); kept apart from channels. */
    public final List<Channel> threads = new ArrayList<>();
    public final List<Emoji> emojis = new ArrayList<>();
    public final List<Sticker> stickers = new ArrayList<>();
    /** Current user's member info in this guild (null until known). */
    public List<String> myRoles;
    public String myNick;
    /** Who is in which voice channel, by user id (read-only: 5Cord has no voice). */
    public final Map<String, Voice> voice = new java.util.LinkedHashMap<>();

    public static final class Voice {
        public String userId, channelId;
        public boolean mute, deaf, video, stream;
        public User user;   // when the event carries the member
        public String nick;

        public static Voice parse(JSONObject o) {
            if (o == null) return null;
            Voice v = new Voice();
            v.userId = User.str(o, "user_id");
            v.channelId = User.str(o, "channel_id");
            v.mute = o.optBoolean("self_mute", false) || o.optBoolean("mute", false);
            v.deaf = o.optBoolean("self_deaf", false) || o.optBoolean("deaf", false);
            v.video = o.optBoolean("self_video", false);
            v.stream = o.optBoolean("self_stream", false);
            JSONObject m = o.optJSONObject("member");
            if (m != null) {
                v.user = User.parse(m.optJSONObject("user"));
                v.nick = User.str(m, "nick");
            }
            if (v.userId == null && v.user != null) v.userId = v.user.id;
            return v.userId == null ? null : v;
        }
    }

    /** People in a voice channel, in the order they joined. */
    public List<Voice> voiceIn(String channelId) {
        List<Voice> out = new ArrayList<>();
        for (Voice v : voice.values()) if (channelId.equals(v.channelId)) out.add(v);
        return out;
    }

    public static Guild parse(JSONObject o) {
        Guild g = new Guild();
        g.id = o.optString("id");
        g.unavailable = o.optBoolean("unavailable", false);
        JSONObject props = o.optJSONObject("properties"); // newer READY shape
        JSONObject src = props != null ? props : o;
        g.name = src.optString("name", o.optString("name", "Server"));
        g.icon = User.str(src, "icon");
        g.ownerId = User.str(src, "owner_id");
        g.memberCount = o.optInt("member_count", src.optInt("member_count", -1));
        if (g.ownerId == null) g.ownerId = User.str(o, "owner_id");
        JSONArray roles = o.optJSONArray("roles");
        if (roles != null) for (int i = 0; i < roles.length(); i++) {
            JSONObject r = roles.optJSONObject(i);
            if (r != null) { Role role = Role.parse(r); g.roles.put(role.id, role); }
        }
        parseEmojis(g, o.optJSONArray("emojis"));
        parseStickers(g, o.optJSONArray("stickers"));
        JSONArray chans = o.optJSONArray("channels");
        if (chans != null) for (int i = 0; i < chans.length(); i++) {
            JSONObject c = chans.optJSONObject(i);
            if (c != null) g.channels.add(Channel.parse(c, g.id));
        }
        JSONArray th = o.optJSONArray("threads");
        if (th != null) for (int i = 0; i < th.length(); i++) {
            JSONObject t = th.optJSONObject(i);
            if (t != null) g.threads.add(Channel.parse(t, g.id));
        }
        JSONArray vs = o.optJSONArray("voice_states");
        if (vs != null) for (int i = 0; i < vs.length(); i++) {
            Voice v = Voice.parse(vs.optJSONObject(i));
            if (v != null && v.channelId != null) g.voice.put(v.userId, v);
        }
        return g;
    }

    public static void parseEmojis(Guild g, JSONArray a) {
        if (a == null) return;
        g.emojis.clear();
        for (int i = 0; i < a.length(); i++) {
            Emoji e = Emoji.parse(a.optJSONObject(i), g.id);
            if (e != null && e.id != null) g.emojis.add(e);
        }
    }

    public static void parseStickers(Guild g, JSONArray a) {
        if (a == null) return;
        g.stickers.clear();
        for (int i = 0; i < a.length(); i++) {
            Sticker s = Sticker.parse(a.optJSONObject(i), g.id);
            if (s != null) g.stickers.add(s);
        }
    }

    public String iconUrl(int size) {
        if (icon == null) return null;
        return "https://cdn.discordapp.com/icons/" + id + "/" + icon + ".png?size=" + size;
    }

    public String initials() {
        if (name == null) return "?";
        StringBuilder sb = new StringBuilder();
        for (String w : name.trim().split("\\s+")) {
            if (w.length() > 0 && sb.length() < 3) sb.appendCodePoint(w.codePointAt(0));
        }
        return sb.length() == 0 ? "?" : sb.toString();
    }

    public Channel channel(String id) {
        for (Channel c : channels) if (c.id.equals(id)) return c;
        return null;
    }

    public Channel thread(String id) {
        for (Channel c : threads) if (c.id.equals(id)) return c;
        return null;
    }
}
