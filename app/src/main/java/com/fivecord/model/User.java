package com.fivecord.model;

import org.json.JSONObject;

public final class User {
    public String id;
    public String username;
    public String globalName;
    public String discriminator;
    public String avatar;
    public boolean bot;

    public static User parse(JSONObject o) {
        if (o == null) return null;
        User u = new User();
        u.id = o.optString("id");
        u.username = o.optString("username", "unknown");
        u.globalName = str(o, "global_name");
        u.discriminator = str(o, "discriminator");
        u.avatar = str(o, "avatar");
        u.bot = o.optBoolean("bot", false);
        return u;
    }

    public String displayName() {
        return globalName != null && globalName.length() > 0 ? globalName : username;
    }

    /** 64px avatar URL or null if the user has no custom avatar. */
    public String avatarUrl(int size) {
        if (avatar == null) return null;
        return "https://cdn.discordapp.com/avatars/" + id + "/" + avatar + ".png?size=" + size;
    }

    public static String str(JSONObject o, String k) {
        if (o == null || o.isNull(k)) return null;
        String s = o.optString(k, null);
        return s == null || s.length() == 0 ? null : s;
    }
}
