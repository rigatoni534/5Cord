package com.fivecord.model;

import org.json.JSONObject;

public final class Sticker {
    public static final int PNG = 1, APNG = 2, LOTTIE = 3, GIF = 4;
    public String id;
    public String name;
    public int format;
    public String guildId;
    public String description;
    public boolean available = true;

    public static Sticker parse(JSONObject o, String guildId) {
        if (o == null) return null;
        Sticker s = new Sticker();
        s.id = o.optString("id");
        s.name = o.optString("name", "sticker");
        s.format = o.optInt("format_type", PNG);
        s.description = User.str(o, "description");
        s.available = o.optBoolean("available", true);
        s.guildId = guildId != null ? guildId : User.str(o, "guild_id");
        return s;
    }

    /** Lottie stickers (most built-in ones) are vector animations we can't draw. */
    public boolean drawable() { return format != LOTTIE; }

    /** PNG (first frame for APNG/GIF), via the media proxy so it is resized server-side. */
    public String url(int size) {
        String host = User.cdn.contains("cdn.discordapp.com") ? "https://media.discordapp.net" : User.cdn;
        return host + "/stickers/" + id + ".png?size=" + size + (format == GIF ? "&passthrough=false" : "");
    }
}
