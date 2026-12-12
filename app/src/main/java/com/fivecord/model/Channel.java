package com.fivecord.model;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public final class Channel {
    public static final int GUILD_TEXT = 0, DM = 1, GUILD_VOICE = 2, GROUP_DM = 3,
            GUILD_CATEGORY = 4, GUILD_ANNOUNCEMENT = 5, GUILD_STAGE = 13,
            ANNOUNCEMENT_THREAD = 10, PUBLIC_THREAD = 11, PRIVATE_THREAD = 12, GUILD_FORUM = 15, GUILD_MEDIA = 16;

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

    // threads
    public boolean archived, locked, joined;
    public int messageCount, memberCount;
    public long archiveTimestamp;
    public final List<String> appliedTags = new ArrayList<>();
    /** Forum channels: the tags posts can carry. */
    public final List<Tag> availableTags = new ArrayList<>();
    public boolean requireTag;

    public static final class Tag {
        public String id, name, emoji;
        public boolean moderated;
    }

    public boolean isText() { return type == GUILD_TEXT || type == GUILD_ANNOUNCEMENT; }
    public boolean isThread() { return type == ANNOUNCEMENT_THREAD || type == PUBLIC_THREAD || type == PRIVATE_THREAD; }
    public boolean isForum() { return type == GUILD_FORUM || type == GUILD_MEDIA; }
    /** Channels that open as a chat. */
    public boolean isChat() { return isText() || isThread() || isPrivate() || isVoice(); }

    public Tag tag(String id) {
        for (Tag t : availableTags) if (t.id.equals(id)) return t;
        return null;
    }
    public boolean isPrivate() { return type == DM || type == GROUP_DM; }
    /** Whether a reply can go straight from a notification (you can send here, it's not a pending request). */
    public boolean canSendFromNotification() {
        if (isRequest()) return false;
        return isPrivate() || myPerms == -1 || com.fivecord.util.Perms.has(myPerms, com.fivecord.util.Perms.SEND_MESSAGES);
    }

    public boolean isVoice() { return type == GUILD_VOICE || type == GUILD_STAGE; }
    /** Slowmode in seconds (0 = off). */
    public int slowmode;
    public boolean nsfw;
    /** DMs from people you don't share a friendship with wait in Message requests (or Spam). */
    public boolean messageRequest, spam;
    public long requestedAt;
    public boolean isRequest() { return isPrivate() && (messageRequest || spam); }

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
        c.slowmode = o.optInt("rate_limit_per_user", 0);
        c.nsfw = o.optBoolean("nsfw", false);
        c.messageRequest = o.optBoolean("is_message_request", false);
        c.spam = o.optBoolean("is_spam", false) || (o.optInt("flags", 0) & (1 << 5)) != 0;
        c.requestedAt = com.fivecord.util.TimeFmt.parseIso(o.optString("is_message_request_timestamp", null));
        JSONObject meta = o.optJSONObject("thread_metadata");
        if (meta != null) {
            c.archived = meta.optBoolean("archived", false);
            c.locked = meta.optBoolean("locked", false);
            c.archiveTimestamp = com.fivecord.util.TimeFmt.parseIso(meta.optString("archive_timestamp", null));
        }
        c.messageCount = o.optInt("message_count", o.optInt("total_message_sent", 0));
        c.memberCount = o.optInt("member_count", 0);
        if (o.has("member") && !o.isNull("member")) c.joined = true;
        JSONArray at = o.optJSONArray("applied_tags");
        if (at != null) for (int i = 0; i < at.length(); i++) c.appliedTags.add(at.optString(i));
        JSONArray tags = o.optJSONArray("available_tags");
        if (tags != null) for (int i = 0; i < tags.length(); i++) {
            JSONObject t = tags.optJSONObject(i);
            if (t == null) continue;
            Tag tag = new Tag();
            tag.id = t.optString("id");
            tag.name = t.optString("name");
            tag.emoji = User.str(t, "emoji_name");
            tag.moderated = t.optBoolean("moderated", false);
            c.availableTags.add(tag);
        }
        c.requireTag = (o.optInt("flags", 0) & (1 << 4)) != 0;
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
            // their display name, as Discord shows it (no "@")
            return recipients.isEmpty() ? "Direct message" : recipients.get(0).shownName();
        }
        if (type == GROUP_DM) {
            if (name != null) return name;
            StringBuilder sb = new StringBuilder();
            for (User u : recipients) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(u.shownName());
            }
            return sb.length() == 0 ? "Group DM" : sb.toString();
        }
        if (isThread()) return "# " + (name == null ? "thread" : name);
        return "#" + (name == null ? "channel" : name);
    }

    public boolean isUnread() {
        if (lastMessageId == null || lastReadId == null) return false;
        return com.fivecord.util.Snowflake.compare(lastMessageId, lastReadId) > 0;
    }
}
