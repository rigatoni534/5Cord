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
    public List<String> memberRoles;
    public String content;
    public String editedTimestamp;
    public boolean mentionEveryone;
    public final List<String> mentionIds = new ArrayList<>();
    public final List<String> mentionRoles = new ArrayList<>();
    public final List<User> mentions = new ArrayList<>();
    public final List<Attachment> attachments = new ArrayList<>();
    public Message referenced;     // replied-to message (shallow)
    public String nonce;
    public boolean pending;        // local echo while sending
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
            JSONArray r = mem.optJSONArray("roles");
            if (r != null) {
                m.memberRoles = new ArrayList<>();
                for (int i = 0; i < r.length(); i++) m.memberRoles.add(r.optString(i));
            }
        }
        m.content = o.optString("content", "");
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
        // Image embeds (e.g. a pasted image link) render like attachments.
        JSONArray em = o.optJSONArray("embeds");
        if (em != null) for (int i = 0; i < em.length(); i++) {
            JSONObject e = em.optJSONObject(i);
            if (e == null) continue;
            String et = e.optString("type");
            JSONObject img = "image".equals(et) ? e.optJSONObject("thumbnail") : e.optJSONObject("image");
            if (img == null && "gifv".equals(et)) img = e.optJSONObject("thumbnail");
            if (img != null && User.str(img, "url") != null) {
                Attachment a = new Attachment();
                a.id = m.id + "e" + i;
                a.filename = "image";
                a.url = User.str(img, "url");
                a.proxyUrl = User.str(img, "proxy_url");
                a.width = img.optInt("width", 0);
                a.height = img.optInt("height", 0);
                a.contentType = "image/embed";
                m.attachments.add(a);
            } else if (!"image".equals(et) && !"gifv".equals(et)) {
                // text embed: append title/description so bot/link content is readable
                String t = User.str(e, "title"), d = User.str(e, "description");
                if ((t != null || d != null) && !"link".equals(et) && !"article".equals(et) && !"video".equals(et)) {
                    StringBuilder sb = new StringBuilder(m.content);
                    if (sb.length() > 0) sb.append('\n');
                    if (t != null) sb.append("**").append(t).append("**");
                    if (t != null && d != null) sb.append('\n');
                    if (d != null) sb.append(d);
                    m.content = sb.toString();
                }
            }
        }
        JSONObject ref = o.optJSONObject("referenced_message");
        if (ref != null) m.referenced = parse(ref);
        return m;
    }

    public boolean isSystem() { return type != 0 && type != 19 && type != 20 && type != 23; }
}
