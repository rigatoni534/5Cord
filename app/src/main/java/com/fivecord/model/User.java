package com.fivecord.model;

import org.json.JSONObject;

public final class User {
    public String id;
    public String username;
    public String globalName;
    public String discriminator;
    public String avatar;
    public boolean bot;
    /** 0 none, 1 Nitro Classic, 2 Nitro, 3 Nitro Basic (only known for the current user). */
    public int premiumType;

    public static User parse(JSONObject o) {
        if (o == null) return null;
        User u = new User();
        u.id = o.optString("id");
        u.username = o.optString("username", "unknown");
        u.globalName = str(o, "global_name");
        u.discriminator = str(o, "discriminator");
        u.avatar = str(o, "avatar");
        u.bot = o.optBoolean("bot", false);
        u.premiumType = o.optInt("premium_type", 0);
        return u;
    }

    public String displayName() {
        return globalName != null && globalName.length() > 0 ? globalName : username;
    }

    /** CDN host; instrumentation tests point it at a local mock. */
    public static volatile String cdn = "https://cdn.discordapp.com";

    /** Custom avatar URL (static PNG even for animated ones) or null if none. */
    public String avatarUrl(int size) {
        if (avatar == null) return null;
        return cdn + "/avatars/" + id + "/" + avatar + ".png?size=" + size;
    }

    /** Custom avatar, or Discord's default coloured avatar for this user. */
    public String avatarOrDefault(int size) {
        String u = avatarUrl(size);
        if (u != null) return u;
        int index;
        try {
            if (discriminator != null && !discriminator.equals("0") && !discriminator.equals("0000")) {
                index = Integer.parseInt(discriminator) % 5;           // legacy username#1234
            } else {
                index = (int) ((Long.parseLong(id) >>> 22) % 6);       // new usernames
            }
        } catch (Exception e) {
            index = 0;
        }
        return cdn + "/embed/avatars/" + index + ".png";
    }

    public static String str(JSONObject o, String k) {
        if (o == null || o.isNull(k)) return null;
        String s = o.optString(k, null);
        return s == null || s.length() == 0 ? null : s;
    }
}
