package com.fivecord.model;

import org.json.JSONObject;

public final class Reaction {
    public Emoji emoji;
    public int count;
    public boolean me;

    public static Reaction parse(JSONObject o) {
        Reaction r = new Reaction();
        r.emoji = Emoji.parse(o.optJSONObject("emoji"), null);
        if (r.emoji == null) r.emoji = Emoji.unicode("?");
        JSONObject cd = o.optJSONObject("count_details");
        r.count = o.optInt("count", cd != null ? cd.optInt("normal", 0) + cd.optInt("burst", 0) : 0);
        r.me = o.optBoolean("me", false) || o.optBoolean("me_burst", false);
        return r;
    }
}
