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

    /** Every format can be shown now (Lottie through util.anim.Lottie). */
    public boolean drawable() { return true; }

    /**
     * The animated file: Lottie JSON or APNG from the CDN, GIF from the media proxy (GIF
     * stickers aren't on the CDN).
     */
    public String animUrl() {
        switch (format) {
            case LOTTIE: return User.cdn + "/stickers/" + id + ".json";
            case GIF: return (User.cdn.contains("cdn.discordapp.com") ? "https://media.discordapp.net" : User.cdn) + "/stickers/" + id + ".gif";
            default: return User.cdn + "/stickers/" + id + ".png";
        }
    }

    /** PNG (first frame for APNG/GIF), via the media proxy so it is resized server-side. */
    public String url(int size) {
        String host = User.cdn.contains("cdn.discordapp.com") ? "https://media.discordapp.net" : User.cdn;
        return host + "/stickers/" + id + ".png?size=" + size + (format == GIF ? "&passthrough=false" : "");
    }
}
