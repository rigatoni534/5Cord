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
    /** Avatar decoration asset (avatar_decoration_data.asset), or null. */
    public String decoration;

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
        u.decoration = decorationOf(o);
        return u;
    }

    public String displayName() {
        return globalName != null && globalName.length() > 0 ? globalName : username;
    }

    /** Friend nicknames (user id -> nickname), kept by Store: only you see them, in DMs and lists. */
    public static final java.util.Map<String, String> friendNicks = new java.util.concurrent.ConcurrentHashMap<>();

    /** The name to show outside servers: your friend nickname for them, or their display name. */
    public String shownName() {
        String n = id != null ? friendNicks.get(id) : null;
        return n != null ? n : displayName();
    }

    /** CDN host; instrumentation tests point it at a local mock. */
    public static volatile String cdn = "https://cdn.discordapp.com";

    public static String decorationOf(JSONObject o) {
        JSONObject d = o != null ? o.optJSONObject("avatar_decoration_data") : null;
        return d != null ? str(d, "asset") : null;
    }

    /** Avatar decoration picture: a frame 1.2x the avatar's size, drawn over it. Static PNG unless animated is asked. */
    public static String decorationUrl(String asset, int size, boolean animated) {
        return asset == null ? null : cdn + "/avatar-decoration-presets/" + asset + ".png?size=" + size + "&passthrough=" + animated;
    }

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
