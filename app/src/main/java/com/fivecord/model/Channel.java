package com.fivecord.model;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public final class Channel {
    public static final int GUILD_TEXT = 0, DM = 1, GUILD_VOICE = 2, GROUP_DM = 3,
            GUILD_CATEGORY = 4, GUILD_ANNOUNCEMENT = 5;

    public String id;
    public String guildId;
    public int type;
    public String name;
    public String topic;
    public int position;
    public String parentId;
    public String lastMessageId;
    public String icon;
    public String ownerId;       // group DMs
    public final List<Overwrite> overwrites = new ArrayList<>();
    public final List<User> recipients = new ArrayList<>();
    public List<String> recipientIds; // when the gateway dedupes users

    // client state
    public String lastReadId;
    public int mentionCount;
    public boolean muted;
    /** Computed permissions for the current user (guild channels). -1 = unknown. */
    public long myPerms = -1;

    public boolean isText() { return type == GUILD_TEXT || type == GUILD_ANNOUNCEMENT; }
    public boolean isPrivate() { return type == DM || type == GROUP_DM; }

    public static Channel parse(JSONObject o, String guildId) {
        Channel c = new Channel();
        c.id = o.optString("id");
        c.guildId = guildId != null ? guildId : User.str(o, "guild_id");
        c.type = o.optInt("type", 0);
        c.name = User.str(o, "name");
        c.topic = User.str(o, "topic");
        c.position = o.optInt("position", 0);
        c.parentId = User.str(o, "parent_id");
        c.lastMessageId = User.str(o, "last_message_id");
        c.icon = User.str(o, "icon");
        c.ownerId = User.str(o, "owner_id");
        JSONArray ow = o.optJSONArray("permission_overwrites");
        if (ow != null) for (int i = 0; i < ow.length(); i++) {
            JSONObject w = ow.optJSONObject(i);
            if (w != null) c.overwrites.add(Overwrite.parse(w));
        }
        JSONArray rec = o.optJSONArray("recipients");
        if (rec != null) for (int i = 0; i < rec.length(); i++) {
            JSONObject u = rec.optJSONObject(i);
            if (u != null) c.recipients.add(User.parse(u));
        }
        JSONArray rids = o.optJSONArray("recipient_ids");
        if (rids != null) {
            c.recipientIds = new ArrayList<>();
            for (int i = 0; i < rids.length(); i++) c.recipientIds.add(rids.optString(i));
        }
        return c;
    }

    /** Title shown in lists / the chat header. */
    public String title() {
        if (type == DM) {
            return recipients.isEmpty() ? "Direct message" : "@" + recipients.get(0).displayName();
        }
        if (type == GROUP_DM) {
            if (name != null) return name;
            StringBuilder sb = new StringBuilder();
            for (User u : recipients) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(u.displayName());
            }
            return sb.length() == 0 ? "Group DM" : sb.toString();
        }
        return "#" + (name == null ? "channel" : name);
    }

    public boolean isUnread() {
        if (lastMessageId == null || lastReadId == null) return false;
        return com.fivecord.util.Snowflake.compare(lastMessageId, lastReadId) > 0;
    }
}
