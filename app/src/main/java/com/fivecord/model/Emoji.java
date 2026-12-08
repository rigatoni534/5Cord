package com.fivecord.model;

import org.json.JSONObject;

import java.net.URLEncoder;

/** A unicode emoji (id == null, name = the character) or a custom server emoji. */
public final class Emoji {
    public String id;        // null for unicode emoji
    public String name;      // unicode character(s), or the custom emoji's name
    public boolean animated;
    public boolean available = true;
    public String guildId;   // custom emoji: owning server (when known)

    public static Emoji parse(JSONObject o, String guildId) {
        if (o == null) return null;
        Emoji e = new Emoji();
        e.id = User.str(o, "id");
        e.name = o.optString("name", "");
        e.animated = o.optBoolean("animated", false);
        e.available = o.optBoolean("available", true);
        e.guildId = guildId;
        return e;
    }

    public static Emoji unicode(String ch) {
        Emoji e = new Emoji();
        e.name = ch;
        return e;
    }

    public static Emoji custom(String id, String name, boolean animated) {
        Emoji e = new Emoji();
        e.id = id;
        e.name = name;
        e.animated = animated;
        return e;
    }

    public boolean isCustom() { return id != null; }

    /** Static image (first frame for animated ones): old phones can't animate cheaply. */
    public String url(int size) {
        return User.cdn + "/emojis/" + id + ".png?size=" + size;
    }

    /** How the emoji goes into message content. */
    public String toMessage() {
        return isCustom() ? "<" + (animated ? "a" : "") + ":" + name + ":" + id + ">" : name;
    }

    /** Path segment for the reactions endpoints. */
    public String reactionKey() {
        try {
            return URLEncoder.encode(isCustom() ? name + ":" + id : name, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return name;
        }
    }

    public boolean sameAs(Emoji o) {
        if (o == null) return false;
        if (isCustom() || o.isCustom()) return id != null && id.equals(o.id);
        return name.equals(o.name);
    }
}
