package com.fivecord.model;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public final class Message {
    public String id;
    public String channelId;
    public String guildId;
    public int type;
    public User author;
    public String nick;            // from message.member when present
    public String memberAvatar;    // per-server avatar hash, when set
    public List<String> memberRoles;
    public String content;
    public String editedTimestamp;
    public boolean mentionEveryone;
    public final List<String> mentionIds = new ArrayList<>();
    public final List<String> mentionRoles = new ArrayList<>();
    public final List<User> mentions = new ArrayList<>();
    public final List<Attachment> attachments = new ArrayList<>();
    public final List<Embed> embeds = new ArrayList<>();
    public final List<Sticker> stickers = new ArrayList<>();
    public final List<Reaction> reactions = new ArrayList<>();
    public boolean pinned;
    public String threadId, threadName;  // a thread started from this message
    public Message referenced;     // replied-to message (shallow)
    public String nonce;
    public boolean pending;        // local echo while sending
    public Poll poll;
    /** Call messages (type 3): who joined, and when it ended (null while it's still going). */
    public List<String> callParticipants;
    public String callEnded;
    /** Bot buttons, select menus and (Components V2) layout blocks, as sent. */
    public JSONArray components;
    public int flags;
    public String applicationId;
    /** "name used /command" for a bot's reply to a slash command. */
    public String interactionUser, interactionName;
    public static final int FLAG_EPHEMERAL = 1 << 6, FLAG_LOADING = 1 << 7, FLAG_COMPONENTS_V2 = 1 << 15;
    public boolean isEphemeral() { return (flags & FLAG_EPHEMERAL) != 0; }
    /** Cached rendered content, built lazily by the adapter. */
    public CharSequence rendered;

    public static Message parse(JSONObject o) {
        Message m = new Message();
        m.id = o.optString("id");
        m.channelId = o.optString("channel_id");
        m.guildId = User.str(o, "guild_id");
        m.type = o.optInt("type", 0);
        m.author = User.parse(o.optJSONObject("author"));
        JSONObject mem = o.optJSONObject("member");
        if (mem != null) {
            m.nick = User.str(mem, "nick");
            m.memberAvatar = User.str(mem, "avatar");
            JSONArray r = mem.optJSONArray("roles");
            if (r != null) {
                m.memberRoles = new ArrayList<>();
                for (int i = 0; i < r.length(); i++) m.memberRoles.add(r.optString(i));
            }
        }
        m.content = o.optString("content", "");
        m.poll = Poll.parse(o.optJSONObject("poll"));
        JSONObject call = o.optJSONObject("call");
        if (call != null) {
            m.callParticipants = new ArrayList<>();
            JSONArray ps = call.optJSONArray("participants");
            for (int i = 0; ps != null && i < ps.length(); i++) m.callParticipants.add(ps.optString(i));
            m.callEnded = User.str(call, "ended_timestamp");
        }
        JSONArray comps = o.optJSONArray("components");
        if (comps != null && comps.length() > 0) m.components = comps;
        m.flags = o.optInt("flags", 0);
        m.applicationId = User.str(o, "application_id");
        JSONObject im = o.optJSONObject("interaction_metadata");
        JSONObject in = o.optJSONObject("interaction");
        JSONObject iu = im != null ? im.optJSONObject("user") : in != null ? in.optJSONObject("user") : null;
        if (iu != null) {
            User u = User.parse(iu);
            m.interactionUser = u != null ? u.displayName() : null;
            String n = in != null ? User.str(in, "name") : im != null ? User.str(im, "name") : null;
            if (n != null && (im == null || im.optInt("type", 2) == 2)) m.interactionName = n;
        }
        m.editedTimestamp = User.str(o, "edited_timestamp");
        m.mentionEveryone = o.optBoolean("mention_everyone", false);
        m.nonce = User.str(o, "nonce");
        JSONArray men = o.optJSONArray("mentions");
        if (men != null) for (int i = 0; i < men.length(); i++) {
            JSONObject u = men.optJSONObject(i);
            if (u != null) { User uu = User.parse(u); m.mentions.add(uu); m.mentionIds.add(uu.id); }
        }
        JSONArray mr = o.optJSONArray("mention_roles");
        if (mr != null) for (int i = 0; i < mr.length(); i++) m.mentionRoles.add(mr.optString(i));
        JSONArray at = o.optJSONArray("attachments");
        if (at != null) for (int i = 0; i < at.length(); i++) {
            JSONObject a = at.optJSONObject(i);
            if (a != null) m.attachments.add(Attachment.parse(a));
        }
        // Image and GIF embeds (a pasted image/Tenor link) render like attachments; the rest are rich embeds.
        JSONArray em = o.optJSONArray("embeds");
        boolean hideLink = false;
        if (em != null) for (int i = 0; i < em.length(); i++) {
            JSONObject e = em.optJSONObject(i);
            if (e == null) continue;
            String et = e.optString("type");
            if ("image".equals(et) || "gifv".equals(et)) {
                Attachment a = Embed.img(e.optJSONObject("thumbnail"), m.id + "e" + i);
                if (a == null) a = Embed.img(e.optJSONObject("image"), m.id + "e" + i);
                if (a == null) continue;
                if ("gifv".equals(et)) {
                    a.contentType = "image/gifv";
                    JSONObject v = e.optJSONObject("video");
                    a.videoUrl = v != null ? (User.str(v, "proxy_url") != null ? User.str(v, "proxy_url") : User.str(v, "url")) : null;
                    a.filename = "GIF";
                }
                a.linkUrl = User.str(e, "url");
                m.attachments.add(a);
                // like Discord: a message that is only the GIF/image link shows just the picture
                if (a.linkUrl != null && m.content.trim().equals(a.linkUrl)) hideLink = true;
            } else {
                Embed x = Embed.parse(e, m.id + "e" + i);
                if (!x.isEmpty()) m.embeds.add(x);
            }
        }
        if (hideLink) m.content = "";
        JSONArray st = o.optJSONArray("sticker_items");
        if (st == null) st = o.optJSONArray("stickers");
        if (st != null) for (int i = 0; i < st.length(); i++) {
            Sticker sk = Sticker.parse(st.optJSONObject(i), null);
            if (sk != null) m.stickers.add(sk);
        }
        JSONArray re = o.optJSONArray("reactions");
        if (re != null) for (int i = 0; i < re.length(); i++) {
            JSONObject r = re.optJSONObject(i);
            if (r != null) Reaction.parseInto(r, m.reactions);
        }
        m.pinned = o.optBoolean("pinned", false);
        JSONObject th = o.optJSONObject("thread");
        if (th != null) m.threadId = User.str(th, "id");
        m.threadName = th != null ? User.str(th, "name") : null;
        JSONObject ref = o.optJSONObject("referenced_message");
        if (ref != null) m.referenced = parse(ref);
        if (m.type == 21 && m.referenced != null) {
            // first message of a thread started from a channel message: show that message
            Message r = m.referenced;
            m.content = r.content;
            m.attachments.addAll(r.attachments);
            m.embeds.addAll(r.embeds);
            m.stickers.addAll(r.stickers);
            if (r.author != null) m.author = r.author;
            m.referenced = null;
            m.type = 0;
        }
        return m;
    }

    public Reaction reaction(Emoji e) { return reaction(e, false); }

    public Reaction reaction(Emoji e, boolean burst) {
        for (Reaction r : reactions) if (r.burst == burst && r.emoji.sameAs(e)) return r;
        return null;
    }

    public boolean isSystem() { return type != 0 && type != 19 && type != 20 && type != 23; }
}
