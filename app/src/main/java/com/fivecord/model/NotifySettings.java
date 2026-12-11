package com.fivecord.model;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

/**
 * My notification settings for one server (Discord's user guild settings): the level for the
 * server and per channel, and the "suppress" switches. Mute stays in Guild.muted / Channel.muted.
 */
public final class NotifySettings {
    public static final int ALL = 0, MENTIONS = 1, NOTHING = 2, DEFAULT = 3;

    public String guildId;
    /** ALL, MENTIONS, NOTHING or DEFAULT (the server's own default). */
    public int level = DEFAULT;
    public boolean suppressEveryone, suppressRoles, mobilePush = true, hideMutedChannels;
    /** Guild settings flags (opt-in channels on/off live here). */
    public int flags;
    /** channel id -> level (DEFAULT = follow the server). */
    public final Map<String, Integer> channelLevels = new HashMap<>();
    /** channel id -> channel override flags (opt-in, favourite). */
    public final Map<String, Integer> channelFlags = new HashMap<>();

    public static NotifySettings parse(JSONObject o) {
        NotifySettings s = new NotifySettings();
        if (o == null) return s;
        s.guildId = User.str(o, "guild_id");
        s.level = o.optInt("message_notifications", DEFAULT);
        s.suppressEveryone = o.optBoolean("suppress_everyone", false);
        s.suppressRoles = o.optBoolean("suppress_roles", false);
        s.mobilePush = o.optBoolean("mobile_push", true);
        s.hideMutedChannels = o.optBoolean("hide_muted_channels", false);
        s.flags = o.optInt("flags", 0);
        JSONArray ov = o.optJSONArray("channel_overrides");
        if (ov != null) for (int i = 0; i < ov.length(); i++) {
            JSONObject c = ov.optJSONObject(i);
            String id = c == null ? null : User.str(c, "channel_id");
            if (id == null) continue;
            s.channelLevels.put(id, c.optInt("message_notifications", DEFAULT));
            s.channelFlags.put(id, c.optInt("flags", 0));
        }
        return s;
    }

    /** What actually applies in a channel: its own level, else the server's, else the server default. */
    public int effective(String channelId, String parentId, int guildDefault) {
        Integer c = channelId != null ? channelLevels.get(channelId) : null;
        if ((c == null || c == DEFAULT) && parentId != null) c = channelLevels.get(parentId);   // category or thread parent
        if (c != null && c != DEFAULT) return c;
        if (level != DEFAULT) return level;
        return guildDefault == NOTHING ? NOTHING : guildDefault == MENTIONS ? MENTIONS : guildDefault == ALL ? ALL : MENTIONS;
    }

    public static String label(int level) {
        switch (level) {
            case ALL: return "All messages";
            case MENTIONS: return "Only @mentions";
            case NOTHING: return "Nothing";
            default: return "Server default";
        }
    }
}
